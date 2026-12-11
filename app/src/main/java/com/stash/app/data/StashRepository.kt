package com.stash.app.data

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.stash.app.ReminderScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class StashRepository(val context: Context, val database: StashDatabase, val preferences: PreferencesStore,
    val maintenance: MaintenanceStore = MaintenanceStore(context)) {
    val dao = database.dao()
    val files = FileStore(context)
    internal val mutex = Mutex()
    private val finishedDrafts = ConcurrentHashMap.newKeySet<String>()
    val items = dao.observeItems()
    val drafts = dao.observeDrafts().map { list -> list.map { EditorDraft.fromJson(JSONObject(it.json)) } }

    suspend fun persistDraft(draft: EditorDraft) = withContext(Dispatchers.IO) { mutex.withLock {
        if (draft.id !in finishedDrafts && draft.hasContent) {
            val old = dao.draft(draft.id)
            if (old == null || old.updatedAt <= draft.updatedAt) dao.putDraft(DraftRecord(draft.id, draft.toJson().toString(), draft.updatedAt))
        }
    } }
    suspend fun getDraft(id: String) = withContext(Dispatchers.IO) { dao.draft(id)?.let { EditorDraft.fromJson(JSONObject(it.json)) } }
    suspend fun discardDraft(id: String) = withContext(Dispatchers.IO) { mutex.withLock {
        finishedDrafts.add(id); dao.deleteDraft(id); cleanOrphansLocked(true)
    } }
    suspend fun images(uris: List<Uri>, draft: EditorDraft): Pair<EditorDraft, List<String>> = withContext(Dispatchers.IO) { mutex.withLock {
        val images = draft.images.toMutableList(); val errors = mutableListOf<String>()
        uris.forEach { uri ->
            try { images.add(files.copy(uri, images)) } catch(e: Exception) { errors.add(friendlyError(e)) }
            // Persist progress so a killed import can recover completed copies.
            // Interrupted batches require explicit acknowledgement of missing images.
            if(images.isNotEmpty() && draft.id !in finishedDrafts) {
                val progress = draft.copy(images = images.toList(), type = ItemType.IMAGE, partialFailure = true, updatedAt = System.currentTimeMillis())
                dao.putDraft(DraftRecord(progress.id, progress.toJson().toString(), progress.updatedAt))
            }
        }
        val updated = draft.copy(images = images, type = ItemType.IMAGE,
            partialFailure = draft.partialFailure || errors.isNotEmpty(), updatedAt = System.currentTimeMillis())
        if (updated.hasContent && updated.id !in finishedDrafts) dao.putDraft(DraftRecord(updated.id, updated.toJson().toString(), updated.updatedAt))
        updated to errors
    } }
    suspend fun beginEdit(id: String, prefs: AppPreferences): EditorDraft = withContext(Dispatchers.IO) {
        val existing = dao.drafts().map { EditorDraft.fromJson(JSONObject(it.json)) }.firstOrNull { it.editingItemId == id }
        existing ?: run {
            val row = dao.find(id) ?: throw UserError("这条信息已不存在")
            val item = row.item
            if (item.status == Storage.TRASHED) throw UserError("请先恢复这条信息")
            EditorDraft(editingItemId = id, originalUpdatedAt = item.updatedAt, title = item.title, content = item.content,
                type = item.type, duration = if (item.expiresAt == null) -1 else prefs.defaultDuration,
                customExpiresAt = item.expiresAt, reminder = item.isReminderEnabled,
                images = row.attachments.sortedBy { it.position }.map { DraftImage(it.localPath, it.mimeType, it.size) }, expiresUnchanged = true)
        }
    }
    suspend fun save(draft: EditorDraft): String = withContext(Dispatchers.IO) { mutex.withLock {
        if (draft.id in finishedDrafts) throw UserError("此草稿已保存或放弃")
        val now = System.currentTimeMillis()
        val content = draft.content.trim()
        if (draft.partialFailure) throw UserError("请先确认未能读取的图片")
        if (draft.type == ItemType.IMAGE) {
            if (draft.images.isEmpty()) throw UserError("请至少添加一张图片")
            if (draft.images.size > FileStore.MAX_IMAGES || draft.images.any { it.size > FileStore.MAX_IMAGE_BYTES } || draft.images.sumOf { it.size } > FileStore.MAX_ITEM_BYTES) throw UserError("图片超过容量限制")
            draft.images.forEach { if (!files.file(it.path).isFile) throw UserError("图片文件不存在，请重新添加") }
        } else if (content.isBlank()) throw UserError("请填写正文内容")
        if (draft.type == ItemType.LINK && LinkParser.links(content).size != 1) throw UserError("链接类型需包含一个有效的 HTTP 或 HTTPS 网址")
        val old = draft.editingItemId?.let { dao.find(it)?.item }
        // A stale editing draft becomes a new item, preserving both versions.
        val updateOriginal = old != null && old.updatedAt == draft.originalUpdatedAt && old.status != Storage.TRASHED
        val expiry = when {
            draft.expiresUnchanged && updateOriginal -> old!!.expiresAt
            draft.duration == -1L -> null
            draft.customExpiresAt != null -> draft.customExpiresAt.also { if (it <= now) throw UserError("请选择未来的到期时间") }
            draft.duration > 0 -> Math.addExact(now, draft.duration)
            else -> throw UserError("请选择有效期")
        }
        val id = if (updateOriginal) old!!.id else UUID.randomUUID().toString()
        val title = draft.title.trim().ifBlank {
            content.lineSequence().firstOrNull { it.isNotBlank() }?.take(60) ?: "暂存图片"
        }
        val item = StashItem(id, title, content, draft.type, if (updateOriginal) old!!.createdAt else now,
            if(updateOriginal) maxOf(now, old!!.updatedAt + 1) else now, expiry,
            old?.isPinned ?: false, draft.reminder, if (updateOriginal) old!!.status else Storage.ACTIVE,
            archivedAt = if (updateOriginal) old!!.archivedAt else null,
            notifiedAt = if (updateOriginal && expiry == old!!.expiresAt && draft.reminder == old.isReminderEnabled) old.notifiedAt else null)
        val attachments = if (draft.type == ItemType.IMAGE) draft.images.mapIndexed { index, image ->
            Attachment(UUID.randomUUID().toString(), id, image.path, image.mime, image.size, index, now)
        } else emptyList()
        database.withTransaction { dao.put(item); dao.clearAttachments(id); dao.putAttachments(attachments); dao.deleteDraft(draft.id) }
        finishedDrafts.add(draft.id)
        ReminderScheduler.sync(context, item)
        cleanOrphansLocked(false)
        id
    } }

    suspend fun change(ids: Collection<String>, operation: String): List<StashItem> = withContext(Dispatchers.IO) { mutex.withLock {
        val before = mutableListOf<StashItem>(); val changed = mutableListOf<StashItem>(); val now = System.currentTimeMillis()
        database.withTransaction { ids.distinct().forEach { id ->
            val item = dao.find(id)?.item ?: return@forEach
            val next = when(operation) {
                "pin" -> if(item.status != Storage.TRASHED) item.copy(isPinned = !item.isPinned) else null
                "archive" -> if(item.status == Storage.ACTIVE) item.copy(status = Storage.ARCHIVED, archivedAt = now) else null
                "trash" -> if(item.status != Storage.TRASHED) item.copy(status = Storage.TRASHED, previousStatus = item.status, deletedAt = now) else null
                "restore" -> if(item.status == Storage.TRASHED) item.copy(status = item.previousStatus ?: Storage.ACTIVE, previousStatus = null, deletedAt = null,
                    notifiedAt = if(item.expiresAt != null && item.expiresAt <= now) now else item.notifiedAt) else null
                else -> null
            }
            if (next != null) { before.add(item); val update = next.copy(updatedAt = maxOf(now, item.updatedAt + 1)); dao.put(update); changed.add(update) }
        } }
        changed.forEach { ReminderScheduler.sync(context, it) }; before
    } }
    suspend fun undo(items: List<StashItem>) = withContext(Dispatchers.IO) { mutex.withLock {
        val restored = mutableListOf<StashItem>()
        database.withTransaction { items.forEach { old ->
            val current = dao.find(old.id)?.item
            if(current?.status == Storage.TRASHED && current.previousStatus == old.status) {
                val item = old.copy(updatedAt = System.currentTimeMillis(), notifiedAt = if(old.expiresAt != null && old.expiresAt <= System.currentTimeMillis()) System.currentTimeMillis() else old.notifiedAt)
                dao.put(item); restored.add(item)
            }
        } }
        restored.forEach { ReminderScheduler.sync(context, it) }
    } }
    suspend fun setExpiry(ids: Collection<String>, duration: Long, custom: Long? = null, restore: Boolean = false) = withContext(Dispatchers.IO) { mutex.withLock {
        val now = System.currentTimeMillis(); val changed = mutableListOf<StashItem>()
        if(custom != null && custom <= now) throw UserError("请选择未来的到期时间")
        database.withTransaction { ids.forEach { id ->
            val old = dao.find(id)?.item ?: return@forEach
            if(old.status == Storage.TRASHED || (restore && old.status != Storage.ARCHIVED)) return@forEach
            val expiry = if(duration == -1L) null else custom ?: if(restore) now + duration else TimePolicy.extend(old.expiresAt, duration, now)
            val next = old.copy(expiresAt = expiry, updatedAt = maxOf(now, old.updatedAt + 1), notifiedAt = null,
                status = if(restore) Storage.ACTIVE else old.status, archivedAt = if(restore) null else old.archivedAt)
            dao.put(next); changed.add(next)
        } }
        changed.forEach { ReminderScheduler.sync(context, it) }
    } }
    suspend fun permanentlyDelete(ids: Collection<String>) = withContext(Dispatchers.IO) { mutex.withLock {
        database.withTransaction { ids.distinct().forEach { id -> if(dao.find(id)?.item?.status == Storage.TRASHED) dao.delete(id) } }
        ids.forEach { ReminderScheduler.cancel(context, it) }; cleanOrphansLocked(true)
    } }
    suspend fun setAutoCleanup(enabled: Boolean, now: Long = System.currentTimeMillis()) = withContext(Dispatchers.IO) { mutex.withLock {
        maintenance.setCleanup(enabled, now)
    } }
    suspend fun autoCleanTrash(now: Long = System.currentTimeMillis()): Int = withContext(Dispatchers.IO) { mutex.withLock {
        val state = maintenance.snapshot()
        if(!state.confirmed || !state.enabled) return@withLock 0
        val ids = dao.all().map { it.item }.filter { MaintenancePolicy.eligible(it, state, now) }.map { it.id }
        database.withTransaction { ids.forEach { id ->
            // Recheck under the same lock used by restore, import, and settings changes.
            dao.find(id)?.item?.takeIf { MaintenancePolicy.eligible(it, state, now) }?.let { dao.delete(id) }
        } }
        ids.forEach { ReminderScheduler.cancel(context, it) }
        cleanOrphansLocked(true)
        maintenance.pruneProtections(dao.all().map { it.item })
        ids.size
    } }
    suspend fun cleanCache(): Long = withContext(Dispatchers.IO) { mutex.withLock {
        // Never remove an active backup staging directory; backup operations share this mutex.
        var freed = 0L
        val roots = listOf(context.cacheDir, context.codeCacheDir) + context.externalCacheDirs.filterNotNull()
        roots.distinctBy { it.canonicalPath }.forEach { root -> root.walkBottomUp().forEach { file ->
            if(file.isFile) { val size = file.length(); if(file.delete()) freed += size }
            else if(file != root) file.delete()
        } }
        freed + cleanOrphansLocked(true)
    } }
    internal suspend fun cleanOrphansLocked(immediate: Boolean): Long {
        val referenced = dao.all().flatMap { it.attachments.map { a -> a.localPath } }.toMutableSet()
        dao.drafts().forEach { referenced.addAll(EditorDraft.fromJson(JSONObject(it.json)).images.map { image -> image.path }) }
        val cutoff = System.currentTimeMillis() - DAY
        var freed = 0L
        files.root.listFiles()?.forEach { if(it.isFile && "images/${it.name}" !in referenced && (immediate || it.lastModified() < cutoff)) {
            val size = it.length()
            if(it.delete()) freed += size else throw java.io.IOException("无法清理未引用文件")
        } }
        return freed
    }
    suspend fun storageUsage(): StorageUsage = withContext(Dispatchers.IO) { mutex.withLock {
        StorageScanner.measure(context, dao.all(), dao.drafts().map { EditorDraft.fromJson(JSONObject(it.json)) }, files)
    } }
    suspend fun storageBytes(): Long = storageUsage().total
}

fun friendlyError(e: Throwable): String = when(e) {
    is UserError -> e.message ?: "操作失败，请重试"
    is SecurityException -> "读取权限已失效，请重新选择文件"
    is java.io.FileNotFoundException -> "文件不存在或已无法读取"
    is java.io.IOException -> "读写失败，请检查可用空间后重试"
    else -> "操作失败，请重试；原有内容已保留"
}
