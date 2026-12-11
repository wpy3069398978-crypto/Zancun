package com.stash.app.data

import android.net.Uri
import androidx.room.withTransaction
import com.stash.app.ReminderScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ImportResult(val added: Int, val skipped: Int, val conflicts: Int, val drafts: Int, val preferenceWarning: String? = null)

class BackupManager(private val repo: StashRepository) {
    suspend fun export(uri: Uri) = withContext(Dispatchers.IO) { repo.mutex.withLock {
        val rows = repo.dao.all()
        val drafts = repo.dao.drafts().map { EditorDraft.fromJson(JSONObject(it.json)) }
        val paths = (rows.flatMap { it.attachments.map { a -> a.localPath } } + drafts.flatMap { it.images.map { a -> a.path } }).distinct()
        val assets = JSONArray()
        paths.forEach { path ->
            val file = repo.files.file(path)
            if(!file.isFile) throw UserError("有图片文件缺失，备份未完成，请先检查对应信息")
            assets.put(JSONObject().apply { put("path", path); put("size", file.length()); put("sha256", repo.files.sha256(file)) })
        }
        val manifest = JSONObject().apply {
            put("format", "stash-backup"); put("version", 1); put("exportedAt", System.currentTimeMillis())
            put("items", JSONArray().apply { rows.forEach { put(rowJson(it)) } })
            put("drafts", JSONArray().apply { drafts.forEach { put(it.toJson()) } })
            put("assets", assets); put("preferences", preferencesJson(repo.preferences.flow.first()))
        }
        val manifestBytes = manifest.toString(2).toByteArray(Charsets.UTF_8)
        if(manifestBytes.size > 32L * 1024 * 1024 || paths.size >= 100_000) throw UserError("备份记录索引超过安全限制，请先减少内容后重试")
        repo.context.contentResolver.openOutputStream(uri, "wt")?.use { output -> ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json")); zip.write(manifestBytes); zip.closeEntry()
            paths.forEach { path -> zip.putNextEntry(ZipEntry(path)); repo.files.file(path).inputStream().use { it.copyTo(zip) }; zip.closeEntry() }
        } } ?: throw UserError("无法写入所选位置")
    } }

    suspend fun import(uri: Uri, restorePreferences: Boolean): ImportResult = withContext(Dispatchers.IO) { repo.mutex.withLock {
        val stage = File(repo.context.cacheDir, "import-${UUID.randomUUID()}").apply { mkdirs() }
        val createdFiles = mutableListOf<File>()
        var committed = false
        try {
            // Streaming import may exceed 1GB. Reserve room for BOTH staging and copied assets,
            // and leave a 32MiB margin instead of exhausting storage with an expanding ZIP.
            val extractionBudget = ((stage.usableSpace - 32L * 1024 * 1024) / 2).coerceAtLeast(0)
            val names = mutableSetOf<String>(); var total = 0L
            repo.context.contentResolver.openInputStream(uri)?.use { stream -> ZipInputStream(stream).use { zip ->
                while(true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    if(entry.isDirectory) { if(name != "images/") throw UserError("备份包含无效目录"); continue }
                    if(name != "manifest.json" && !Regex("images/[a-zA-Z0-9._-]{1,100}").matches(name)) throw UserError("备份包含不安全的文件路径")
                    if(!names.add(name) || names.size > 100_000) throw UserError("备份文件重复或数量过多")
                    val file = File(stage, name); file.parentFile!!.mkdirs()
                    file.outputStream().use { out ->
                        val buffer = ByteArray(32768); var size = 0L
                        while(true) {
                            val count = zip.read(buffer); if(count < 0) break
                            size += count; total += count
                            if(total > extractionBudget) throw UserError("可用空间不足以安全解压并保存此备份，请先释放空间")
                            if(size > if(name == "manifest.json") 32L * 1024 * 1024 else FileStore.MAX_IMAGE_BYTES) throw UserError("备份单个文件超过安全限制")
                            if(stage.usableSpace < 5L * 1024 * 1024) throw UserError("可用空间不足，无法安全导入")
                            out.write(buffer, 0, count)
                        }
                    }
                }
            } } ?: throw UserError("无法读取备份文件")
            val manifestFile = File(stage, "manifest.json")
            if(!manifestFile.isFile) throw UserError("这不是暂存备份文件")
            val manifest = try { JSONObject(manifestFile.readText()) } catch(_: Exception) { throw UserError("备份说明文件损坏") }
            if(manifest.optString("format") != "stash-backup" || manifest.optInt("version") != 1) throw UserError("不支持此备份格式或版本")
            val assets = manifest.getJSONArray("assets").objects().associateBy { it.getString("path") }
            if(assets.size != manifest.getJSONArray("assets").length()) throw UserError("备份资源存在重复")
            assets.forEach { (path, info) ->
                if(!Regex("images/[a-zA-Z0-9._-]{1,100}").matches(path)) throw UserError("备份图片路径无效")
                val file = File(stage, path)
                if(!file.isFile || file.length() != info.getLong("size") || repo.files.sha256(file) != info.getString("sha256")) throw UserError("备份图片缺失或校验失败")
                repo.files.validateImage(file)
            }
            val imported = manifest.getJSONArray("items").objects().map { parseRow(it) }
            val drafts = manifest.getJSONArray("drafts").objects().map { EditorDraft.fromJson(it) }
            if(imported.map { it.item.id }.distinct().size != imported.size || drafts.map { it.id }.distinct().size != drafts.size) throw UserError("备份记录标识重复")
            imported.forEach { validateRow(it, assets) }
            drafts.forEach { draft ->
                validateType(draft.type)
                if(draft.duration != -1L && draft.duration !in 1..(36500L * DAY)) throw UserError("草稿有效期无效")
                validateImages(draft.images, assets)
            }
            val restoredPrefs = parsePreferences(manifest.getJSONObject("preferences"))
            val existing = repo.dao.all(); val existingDrafts = repo.dao.drafts().map { EditorDraft.fromJson(JSONObject(it.json)) }
            val fingerprints = mutableMapOf<String, String>()
            fun localHash(path: String): String {
                val file = repo.files.file(path)
                return if(file.isFile) repo.files.sha256(file) else "missing:$path"
            }
            existing.forEach { fingerprints[fingerprint(it, ::localHash)] = it.item.id }
            val usedIds = existing.map { it.item.id }.toMutableSet()
            val idMap = mutableMapOf<String, String>(); var skipped = 0; var conflicts = 0
            val additions = mutableListOf<ItemWithAttachments>()
            imported.forEach { row ->
                val fp = fingerprint(row) { path -> assets[path]?.getString("sha256") ?: throw UserError("图片索引缺失") }
                val duplicate = fingerprints[fp]
                if(duplicate != null) { skipped++; idMap[row.item.id] = duplicate }
                else {
                    val conflict = row.item.id in usedIds
                    val id = if(conflict) UUID.randomUUID().toString() else row.item.id
                    if(conflict) conflicts++
                    idMap[row.item.id] = id; usedIds.add(id); fingerprints[fp] = id
                    val item = row.item.copy(id = id, notifiedAt = if(row.item.expiresAt != null && row.item.expiresAt <= System.currentTimeMillis()) System.currentTimeMillis() else null)
                    additions.add(ItemWithAttachments(item, row.attachments))
                }
            }
            val pathMap = mutableMapOf<String, String>()
            fun copyAsset(path: String): String = pathMap.getOrPut(path) {
                val extension = path.substringAfterLast('.', "img").take(8)
                val newPath = "images/${UUID.randomUUID()}.$extension"
                repo.files.root.mkdirs()
                val target = repo.files.file(newPath); createdFiles.add(target)
                File(stage, path).copyTo(target); newPath
            }
            val mappedRows = additions.map { row -> ItemWithAttachments(row.item, row.attachments.map { a ->
                a.copy(id = UUID.randomUUID().toString(), itemId = row.item.id, localPath = copyAsset(a.localPath))
            }) }
            val draftFingerprints = existingDrafts.map { draftFingerprint(it, ::localHash) }.toMutableSet()
            val draftIds = existingDrafts.map { it.id }.toMutableSet()
            val mappedDrafts = mutableListOf<EditorDraft>()
            drafts.forEach { draft ->
                val mapped = draft.copy(editingItemId = draft.editingItemId?.let { idMap[it] ?: it })
                val fp = draftFingerprint(mapped) { path -> assets[path]?.getString("sha256") ?: throw UserError("草稿图片缺失") }
                if(!draftFingerprints.add(fp)) { skipped++; return@forEach }
                val id = if(draft.id in draftIds) UUID.randomUUID().toString() else draft.id
                draftIds.add(id)
                mappedDrafts.add(mapped.copy(id = id, images = mapped.images.map { it.copy(path = copyAsset(it.path)) }))
            }
            // Persist protection BEFORE inserting rows. A crash can leave harmless extra guards,
            // never newly imported historical trash without its 30-day grace period.
            repo.maintenance.protectImported(mappedRows.map { it.item }, System.currentTimeMillis())
            repo.database.withTransaction {
                mappedRows.forEach { repo.dao.put(it.item); repo.dao.putAttachments(it.attachments) }
                mappedDrafts.forEach { repo.dao.putDraft(DraftRecord(it.id, it.toJson().toString(), it.updatedAt)) }
            }
            committed = true
            // DataStore is separate from Room; content remains safe even if restoring preferences fails.
            val preferenceWarning = if(restorePreferences) runCatching { repo.preferences.update(restoredPrefs) }.exceptionOrNull()?.let { "偏好设置未能恢复，请在设置中重新调整" } else null
            mappedRows.forEach { ReminderScheduler.sync(repo.context, it.item) }
            ImportResult(mappedRows.size, skipped, conflicts, mappedDrafts.size, preferenceWarning)
        } catch(e: UserError) { throw e }
        catch(_: java.util.zip.ZipException) { throw UserError("备份压缩包损坏或包含不安全的路径") }
        catch(e: SecurityException) { throw e }
        catch(e: java.io.IOException) { throw e }
        catch(_: Exception) { throw UserError("备份内容损坏或格式不完整，未覆盖原有数据") }
        finally { if(!committed) createdFiles.forEach { it.delete() }; stage.deleteRecursively() }
    } }

    private fun validateType(type: String) { if(type !in listOf(ItemType.TEXT, ItemType.LINK, ItemType.IMAGE)) throw UserError("备份包含未知信息类型") }
    private fun validateImages(images: List<DraftImage>, assets: Map<String, JSONObject>) {
        if(images.size > FileStore.MAX_IMAGES || images.sumOf { it.size } > FileStore.MAX_ITEM_BYTES) throw UserError("备份图片数量或大小超过限制")
        images.forEach { image ->
            val asset = assets[image.path] ?: throw UserError("备份图片索引缺失")
            if(image.size <= 0 || image.size > FileStore.MAX_IMAGE_BYTES || asset.getLong("size") != image.size || !image.mime.startsWith("image/")) throw UserError("备份图片信息不完整")
        }
    }
    private fun validateRow(row: ItemWithAttachments, assets: Map<String, JSONObject>) {
        val i = row.item; validateType(i.type)
        if(i.id.isBlank() || i.title.isBlank() || i.status !in listOf(Storage.ACTIVE, Storage.ARCHIVED, Storage.TRASHED) || i.previousStatus !in listOf(null, Storage.ACTIVE, Storage.ARCHIVED)) throw UserError("备份记录状态无效")
        if(i.status == Storage.TRASHED && (i.previousStatus == null || i.deletedAt == null)) throw UserError("回收站记录缺少恢复信息")
        if(i.type == ItemType.IMAGE && row.attachments.isEmpty()) throw UserError("图片记录没有附件")
        if(i.type != ItemType.IMAGE && (i.content.isBlank() || row.attachments.isNotEmpty())) throw UserError("备份内容不完整")
        if(i.type == ItemType.LINK && LinkParser.links(i.content).size != 1) throw UserError("备份包含无效网页链接")
        if(row.attachments.map { it.id }.distinct().size != row.attachments.size || row.attachments.any { it.itemId != i.id }) throw UserError("附件所属记录无效")
        validateImages(row.attachments.map { DraftImage(it.localPath, it.mimeType, it.size) }, assets)
    }
    private fun fingerprint(row: ItemWithAttachments, hash: (String) -> String): String {
        val item = itemJson(row.item).apply { remove("id"); remove("notifiedAt") }
        val ordered = row.attachments.sortedBy { it.position }.map { listOf(it.mimeType, it.size, it.position, hash(it.localPath)) }
        return digest(item.toString() + ordered.toString())
    }
    private fun draftFingerprint(draft: EditorDraft, hash: (String) -> String): String {
        val o = draft.toJson().apply { remove("id"); remove("images") }
        return digest(o.toString() + draft.images.map { listOf(it.mime, it.size, hash(it.path)) }.toString())
    }
    private fun digest(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        fun itemJson(i: StashItem) = JSONObject().apply {
            put("id", i.id); put("title", i.title); put("content", i.content); put("type", i.type)
            put("createdAt", i.createdAt); put("updatedAt", i.updatedAt); put("expiresAt", i.expiresAt)
            put("isPinned", i.isPinned); put("isReminderEnabled", i.isReminderEnabled); put("status", i.status)
            put("previousStatus", i.previousStatus); put("archivedAt", i.archivedAt); put("deletedAt", i.deletedAt); put("notifiedAt", i.notifiedAt)
        }
        fun rowJson(row: ItemWithAttachments) = JSONObject().apply {
            put("item", itemJson(row.item)); put("attachments", JSONArray().apply { row.attachments.sortedBy { it.position }.forEach { a -> put(JSONObject().apply {
                put("id", a.id); put("itemId", a.itemId); put("path", a.localPath); put("mime", a.mimeType); put("size", a.size); put("position", a.position); put("createdAt", a.createdAt)
            }) } })
        }
        fun parseRow(o: JSONObject): ItemWithAttachments {
            val i = o.getJSONObject("item")
            return ItemWithAttachments(StashItem(i.getString("id"), i.getString("title"), i.getString("content"), i.getString("type"),
                i.getLong("createdAt"), i.getLong("updatedAt"), i.nullLong("expiresAt"), i.getBoolean("isPinned"), i.getBoolean("isReminderEnabled"),
                i.getString("status"), i.nullString("previousStatus"), i.nullLong("archivedAt"), i.nullLong("deletedAt"), i.nullLong("notifiedAt")),
                o.getJSONArray("attachments").objects().map { Attachment(it.getString("id"), it.getString("itemId"), it.getString("path"), it.getString("mime"), it.getLong("size"), it.getInt("position"), it.getLong("createdAt")) })
        }
        fun preferencesJson(p: AppPreferences) = JSONObject().apply {
            put("defaultDuration", p.defaultDuration); put("defaultReminder", p.defaultReminder); put("theme", p.theme); put("sort", p.sort); put("showNotificationTitle", p.showNotificationTitle)
        }
        fun parsePreferences(o: JSONObject): AppPreferences {
            val p = AppPreferences(o.getLong("defaultDuration"), o.getBoolean("defaultReminder"), o.getString("theme"), o.getString("sort"), o.getBoolean("showNotificationTitle"))
            if(p.theme !in listOf("system", "light", "dark") || p.sort !in listOf("expiry", "created", "updated") || EXPIRY_OPTIONS.none { it.first == p.defaultDuration }) throw UserError("备份偏好设置无效")
            return p
        }
    }
}
