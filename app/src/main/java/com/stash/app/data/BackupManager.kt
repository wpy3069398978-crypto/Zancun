package com.stash.app.data

import com.stash.app.i18n.tr
import com.stash.app.R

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
        val reviewedIds = repo.dao.reviewedItemIds().toSet()
        val drafts = repo.dao.drafts().map { EditorDraft.fromJson(JSONObject(it.json)) }
        val paths = (rows.flatMap { it.attachments.map { a -> a.localPath } } + drafts.flatMap { it.images.map { a -> a.path } }).distinct()
        val assets = JSONArray()
        paths.forEach { path ->
            val file = repo.files.file(path)
            if(!file.isFile) throw UserError(tr(R.string.some_image_files_are_missing_check_the_affected_item_6e6c9e))
            assets.put(JSONObject().apply { put("path", path); put("size", file.length()); put("sha256", repo.files.sha256(file)) })
        }
        val manifest = JSONObject().apply {
            put("format", "stash-backup"); put("version", 1); put("exportedAt", System.currentTimeMillis())
            put("items", JSONArray().apply { rows.forEach { row ->
                put(rowJson(row).apply {
                    if (row.item.id in reviewedIds) put("extractedFields", fieldsJson(row.extractedFields))
                })
            } })
            put("drafts", JSONArray().apply { drafts.forEach { put(it.toJson()) } })
            put("assets", assets); put("preferences", preferencesJson(repo.preferences.flow.first()))
        }
        val manifestBytes = manifest.toString(2).toByteArray(Charsets.UTF_8)
        if(manifestBytes.size > 32L * 1024 * 1024 || paths.size >= 100_000) throw UserError(tr(R.string.the_backup_index_exceeds_the_safety_limit_reduce_its_91a3ed))
        repo.context.contentResolver.openOutputStream(uri, "wt")?.use { output -> ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json")); zip.write(manifestBytes); zip.closeEntry()
            paths.forEach { path -> zip.putNextEntry(ZipEntry(path)); repo.files.file(path).inputStream().use { it.copyTo(zip) }; zip.closeEntry() }
        } } ?: throw UserError(tr(R.string.cannot_write_to_the_selected_location_a1dc37))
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
                    if(entry.isDirectory) { if(name != "images/") throw UserError(tr(R.string.the_backup_contains_an_invalid_directory_e6151b)); continue }
                    if(name != "manifest.json" && !Regex("images/[a-zA-Z0-9._-]{1,100}").matches(name)) throw UserError(tr(R.string.the_backup_contains_an_unsafe_file_path_987645))
                    if(!names.add(name) || names.size > 100_000) throw UserError(tr(R.string.the_backup_contains_duplicate_files_or_too_many_entr_64c148))
                    val file = File(stage, name); file.parentFile!!.mkdirs()
                    file.outputStream().use { out ->
                        val buffer = ByteArray(32768); var size = 0L
                        while(true) {
                            val count = zip.read(buffer); if(count < 0) break
                            size += count; total += count
                            if(total > extractionBudget) throw UserError(tr(R.string.not_enough_space_to_safely_extract_and_save_this_bac_06b637))
                            if(size > if(name == "manifest.json") 32L * 1024 * 1024 else FileStore.MAX_IMAGE_BYTES) throw UserError(tr(R.string.a_file_in_the_backup_exceeds_the_safety_limit_d4fbd8))
                            if(stage.usableSpace < 5L * 1024 * 1024) throw UserError(tr(R.string.not_enough_space_to_safely_import_this_backup_b43145))
                            out.write(buffer, 0, count)
                        }
                    }
                }
            } } ?: throw UserError(tr(R.string.cannot_read_the_backup_file_702c1b))
            val manifestFile = File(stage, "manifest.json")
            if(!manifestFile.isFile) throw UserError(tr(R.string.this_is_not_a_stash_backup_ff97f6))
            val manifest = try { JSONObject(manifestFile.readText()) } catch(_: Exception) { throw UserError(tr(R.string.the_backup_manifest_is_damaged_a1fc58)) }
            if(manifest.optString("format") != "stash-backup" || manifest.optInt("version") != 1) throw UserError(tr(R.string.this_backup_format_or_version_is_not_supported_e207f0))
            val assets = manifest.getJSONArray("assets").objects().associateBy { it.getString("path") }
            if(assets.size != manifest.getJSONArray("assets").length()) throw UserError(tr(R.string.the_backup_contains_duplicate_resources_eeaaad))
            assets.forEach { (path, info) ->
                if(!Regex("images/[a-zA-Z0-9._-]{1,100}").matches(path)) throw UserError(tr(R.string.an_image_path_in_the_backup_is_invalid_b99e96))
                val file = File(stage, path)
                if(!file.isFile || file.length() != info.getLong("size") || repo.files.sha256(file) != info.getString("sha256")) throw UserError(tr(R.string.a_backup_image_is_missing_or_failed_verification_fc1d9a))
                repo.files.validateImage(file)
            }
            val records = manifest.getJSONArray("items").objects()
            val imported = records.map { parseRow(it) }
            val drafts = manifest.getJSONArray("drafts").objects().map { EditorDraft.fromJson(it) }
            if(imported.map { it.item.id }.distinct().size != imported.size || drafts.map { it.id }.distinct().size != drafts.size) throw UserError(tr(R.string.the_backup_contains_duplicate_item_ids_67574c))
            val fieldReviews = records.zip(imported).mapNotNull { (json, row) ->
                if (!json.has("extractedFields")) null
                else row.item.id to parseFields(json.getJSONArray("extractedFields"), row.item.id)
            }
            imported.forEach { validateRow(it, assets) }
            drafts.forEach { draft ->
                validateType(draft.type)
                if(draft.duration != -1L && draft.duration !in 1..(36500L * DAY)) throw UserError(tr(R.string.a_draft_has_an_invalid_expiry_setting_738233))
                validateImages(draft.images, assets)
            }
            val restoredPrefs = parsePreferences(manifest.getJSONObject("preferences"))
            val existing = repo.dao.all(); val existingDrafts = repo.dao.drafts().map { EditorDraft.fromJson(JSONObject(it.json)) }
            val fingerprints = mutableMapOf<String, String>()
            fun localHash(path: String): String {
                val file = repo.files.file(path)
                return if(file.isFile) repo.files.sha256(file) else "missing:${path}"
            }
            existing.forEach { fingerprints[fingerprint(it, ::localHash)] = it.item.id }
            val usedIds = existing.map { it.item.id }.toMutableSet()
            val idMap = mutableMapOf<String, String>(); var skipped = 0; var conflicts = 0
            val additions = mutableListOf<ItemWithAttachments>()
            imported.forEach { row ->
                val fp = fingerprint(row) { path -> assets[path]?.getString("sha256") ?: throw UserError(tr(R.string.an_image_index_is_missing_79018e)) }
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
                val newPath = "images/${UUID.randomUUID()}.${extension}"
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
                val fp = draftFingerprint(mapped) { path -> assets[path]?.getString("sha256") ?: throw UserError(tr(R.string.a_draft_image_is_missing_c93768)) }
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
                fieldReviews.forEach { (originalId, fields) ->
                    val mappedId = idMap.getValue(originalId)
                    // Preserve local edits and intentional removals on a duplicate.
                    if (!repo.dao.hasReview(mappedId)) {
                        repo.writeFieldReview(mappedId, fields.map {
                            it.copy(id = UUID.randomUUID().toString(), itemId = mappedId)
                        })
                    }
                }
                mappedDrafts.forEach { repo.dao.putDraft(DraftRecord(it.id, it.toJson().toString(), it.updatedAt)) }
            }
            committed = true
            // DataStore is separate from Room; content remains safe even if restoring preferences fails.
            val preferenceWarning = if(restorePreferences) runCatching { repo.preferences.update(restoredPrefs) }.exceptionOrNull()?.let { tr(R.string.preferences_could_not_be_restored_adjust_them_in_set_ead876) } else null
            mappedRows.forEach { ReminderScheduler.sync(repo.context, it.item) }
            ImportResult(mappedRows.size, skipped, conflicts, mappedDrafts.size, preferenceWarning)
        } catch(e: UserError) { throw e }
        catch(_: java.util.zip.ZipException) { throw UserError(tr(R.string.the_backup_archive_is_damaged_or_contains_an_unsafe_6fc65b)) }
        catch(e: SecurityException) { throw e }
        catch(e: java.io.IOException) { throw e }
        catch(_: Exception) { throw UserError(tr(R.string.the_backup_is_damaged_or_incomplete_your_existing_da_641256)) }
        finally { if(!committed) createdFiles.forEach { it.delete() }; stage.deleteRecursively() }
    } }

    private fun validateType(type: String) { if(type !in listOf(ItemType.TEXT, ItemType.LINK, ItemType.IMAGE)) throw UserError(tr(R.string.the_backup_contains_an_unknown_item_type_4aecf2)) }
    private fun validateImages(images: List<DraftImage>, assets: Map<String, JSONObject>) {
        if(images.size > FileStore.MAX_IMAGES || images.sumOf { it.size } > FileStore.MAX_ITEM_BYTES) throw UserError(tr(R.string.backup_images_exceed_the_count_or_size_limit_edcd77))
        images.forEach { image ->
            val asset = assets[image.path] ?: throw UserError(tr(R.string.the_backup_image_index_is_missing_1307d6))
            if(image.size <= 0 || image.size > FileStore.MAX_IMAGE_BYTES || asset.getLong("size") != image.size || !image.mime.startsWith("image/")) throw UserError(tr(R.string.backup_image_information_is_incomplete_e307ac))
        }
    }
    private fun validateRow(row: ItemWithAttachments, assets: Map<String, JSONObject>) {
        val i = row.item; validateType(i.type)
        if(i.id.isBlank() || i.title.isBlank() || i.status !in listOf(Storage.ACTIVE, Storage.ARCHIVED, Storage.TRASHED) || i.previousStatus !in listOf(null, Storage.ACTIVE, Storage.ARCHIVED)) throw UserError(tr(R.string.an_item_in_the_backup_has_an_invalid_status_3c1f2f))
        if(i.status == Storage.TRASHED && (i.previousStatus == null || i.deletedAt == null)) throw UserError(tr(R.string.a_trash_item_is_missing_its_restore_information_2b45f8))
        if(i.type == ItemType.IMAGE && row.attachments.isEmpty()) throw UserError(tr(R.string.an_image_item_has_no_attachments_d20eb1))
        if(i.type != ItemType.IMAGE && (i.content.isBlank() || row.attachments.isNotEmpty())) throw UserError(tr(R.string.the_backup_is_incomplete_c9e216))
        if(i.type == ItemType.LINK && LinkParser.links(i.content).size != 1) throw UserError(tr(R.string.the_backup_contains_an_invalid_web_link_a50ddc))
        if(row.attachments.map { it.id }.distinct().size != row.attachments.size || row.attachments.any { it.itemId != i.id }) throw UserError(tr(R.string.an_attachment_refers_to_an_invalid_item_049621))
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
        private fun fieldsJson(fields: List<StoredField>) = JSONArray().apply {
            fields.sortedBy { it.position }.forEach { field ->
                put(JSONObject().apply {
                    put("id", field.id); put("itemId", field.itemId); put("type", field.type.name)
                    put("label", field.label); put("value", field.value); put("confidence", field.confidence.name)
                    put("position", field.position); put("createdAt", field.createdAt)
                    put("sourceText", field.sourceText); put("fromImage", field.fromImage)
                })
            }
        }

        private fun parseFields(array: JSONArray, itemId: String): List<StoredField> {
            require(array.length() <= SmartExtract.MAX_FIELDS)
            val seen = mutableSetOf<String>()
            return array.objects().mapIndexed { position, json ->
                val type = FieldType.valueOf(json.getString("type"))
                val value = json.getString("value")
                val source = json.getString("sourceText")
                require(value.isNotBlank() && value == value.trim() && value.length <= SmartExtract.MAX_VALUE_LENGTH && seen.add(value))
                require(source.length <= 1000 && json.getString("itemId") == itemId && json.getInt("position") == position)
                StoredField(json.getString("id"), itemId, type, type.label, value,
                    FieldConfidence.valueOf(json.getString("confidence")), position, json.getLong("createdAt"),
                    source, json.getBoolean("fromImage"))
            }
        }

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
            if(p.theme !in listOf("system", "light", "dark") || p.sort !in listOf("expiry", "created", "updated") || EXPIRY_OPTIONS.none { it.first == p.defaultDuration }) throw UserError(tr(R.string.the_backup_contains_invalid_preferences_bf762d))
            return p
        }
    }
}
