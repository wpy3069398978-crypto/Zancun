package com.stash.app.data

import com.stash.app.i18n.tr
import com.stash.app.R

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
            val row = dao.find(id) ?: throw UserError(tr(R.string.this_item_no_longer_exists_50c8b7))
            val item = row.item
            if (item.status == Storage.TRASHED) throw UserError(tr(R.string.restore_this_item_first_a316b2))
            EditorDraft(editingItemId = id, originalUpdatedAt = item.updatedAt, title = item.title, content = item.content,
                type = item.type, duration = if (item.expiresAt == null) -1 else prefs.defaultDuration,
                customExpiresAt = item.expiresAt, reminder = item.isReminderEnabled,
                images = row.attachments.sortedBy { it.position }.map { DraftImage(it.localPath, it.mimeType, it.size) }, expiresUnchanged = true)
        }
    }
    suspend fun save(draft: EditorDraft, reviewed: List<ExtractedField>? = null, appendedTo: String? = null,
        formatFieldTitle: ((ExtractedField) -> String)? = null): String = withContext(Dispatchers.IO) { mutex.withLock {
        if (draft.id in finishedDrafts) throw UserError(tr(R.string.this_draft_has_already_been_saved_or_discarded_d560f6))
        val now = System.currentTimeMillis()
        val content = draft.content.trim()
        if (draft.partialFailure) throw UserError(tr(R.string.review_the_images_that_could_not_be_added_first_6de843))
        if (draft.type == ItemType.IMAGE) {
            if (draft.images.isEmpty()) throw UserError(tr(R.string.add_at_least_one_image_1c90c6))
            if (draft.images.size > FileStore.MAX_IMAGES || draft.images.any { it.size > FileStore.MAX_IMAGE_BYTES } || draft.images.sumOf { it.size } > FileStore.MAX_ITEM_BYTES) throw UserError(tr(R.string.the_images_exceed_the_size_limit_67f4f7))
            draft.images.forEach { if (!files.file(it.path).isFile) throw UserError(tr(R.string.an_image_file_is_missing_add_it_again_178f2e)) }
        } else if (content.isBlank()) throw UserError(tr(R.string.enter_some_content_3bf2ff))
        if (draft.type == ItemType.LINK && LinkParser.links(content).size != 1) throw UserError(tr(R.string.a_link_item_must_contain_one_valid_http_or_https_url_56e4a8))
        val oldRow = draft.editingItemId?.let { dao.find(it) }
        val old = oldRow?.item
        // A stale editing draft becomes a new item, preserving both versions.
        val updateOriginal = old != null && old.updatedAt == draft.originalUpdatedAt && old.status != Storage.TRASHED
        val expiry = when {
            draft.expiresUnchanged && updateOriginal -> old!!.expiresAt
            draft.duration == -1L -> null
            draft.customExpiresAt != null -> draft.customExpiresAt.also { if (it <= now) throw UserError(tr(R.string.choose_an_expiry_time_in_the_future_e51181)) }
            draft.duration > 0 -> Math.addExact(now, draft.duration)
            else -> throw UserError(tr(R.string.choose_an_expiry_period_e5053f))
        }
        val id = if (updateOriginal) old!!.id else UUID.randomUUID().toString()
        val title = draft.title.trim().ifBlank {
            reviewed?.firstOrNull()?.let { formatFieldTitle?.invoke(it) }
                ?: content.lineSequence().firstOrNull { it.isNotBlank() }?.take(60)
                ?: tr(R.string.saved_images_53c2d5)
        }
        val item = StashItem(id, title, content, draft.type, if (updateOriginal) old!!.createdAt else now,
            if(updateOriginal) maxOf(now, old!!.updatedAt + 1) else now, expiry,
            old?.isPinned ?: false, draft.reminder, if (updateOriginal) old!!.status else Storage.ACTIVE,
            archivedAt = if (updateOriginal) old!!.archivedAt else null,
            notifiedAt = if (updateOriginal && expiry == old!!.expiresAt && draft.reminder == old.isReminderEnabled) old.notifiedAt else null)
        val attachments = if (draft.type == ItemType.IMAGE) draft.images.mapIndexed { index, image ->
            Attachment(UUID.randomUUID().toString(), id, image.path, image.mime, image.size, index, now)
        } else emptyList()
        database.withTransaction {
            dao.put(item)
            dao.clearAttachments(id)
            dao.putAttachments(attachments)
            when {
                reviewed != null -> {
                    val preserved = when {
                        appendedTo == null -> emptyList()
                        oldRow != null && old?.content == appendedTo.trim() && dao.hasReview(old.id) ->
                            oldRow.extractedFields.sortedBy { it.position }.map { field ->
                                if (updateOriginal) field else field.copy(id = UUID.randomUUID().toString(), itemId = id)
                            }
                        else -> SmartExtract.extract(appendedTo).map { storedField(id, it, now, false) }
                    }
                    val combined = (reviewed.map { storedField(id, it, now, true) } + preserved)
                        .distinctBy { it.value }.sortedBy { it.type.ordinal }.take(SmartExtract.MAX_FIELDS)
                    writeFieldReview(id, combined)
                }
                !updateOriginal || old!!.content != content ->
                    writeFieldReview(id, SmartExtract.extract(content).map { storedField(id, it, now, false) })
            }
            dao.deleteDraft(draft.id)
        }
        finishedDrafts.add(draft.id)
        ReminderScheduler.sync(context, item)
        cleanOrphansLocked(false)
        id
    } }

    suspend fun extractSavedFields(id: String, retry: Boolean = false): Boolean = withContext(Dispatchers.IO) { mutex.withLock {
        val row = dao.find(id) ?: return@withLock false
        if (!retry && dao.hasReview(id)) return@withLock row.extractedFields.isNotEmpty()
        if (row.extractedFields.isNotEmpty()) return@withLock true
        val fields = SmartExtract.extract(row.item.content)
        database.withTransaction {
            writeFieldReview(id, fields.map { storedField(id, it, System.currentTimeMillis(), false) })
        }
        fields.isNotEmpty()
    } }

    // Caller holds the repository mutex and a Room transaction.
    internal suspend fun writeFieldReview(id: String, fields: List<StoredField>) {
        dao.clearFields(id)
        dao.putFields(fields.mapIndexed { position, field -> field.copy(position = position) })
        dao.putReview(ExtractionReview(id))
    }

    private fun storedField(id: String, field: ExtractedField, now: Long, fromImage: Boolean) =
        StoredField(UUID.randomUUID().toString(), id, field.type, field.label, field.value,
            field.confidence, 0, now, field.sourceText, fromImage)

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
        if(custom != null && custom <= now) throw UserError(tr(R.string.choose_an_expiry_time_in_the_future_e51181))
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
            if(it.delete()) freed += size else throw java.io.IOException(tr(R.string.cannot_clean_up_unreferenced_files_70a55e))
        } }
        return freed
    }
    suspend fun storageUsage(): StorageUsage = withContext(Dispatchers.IO) { mutex.withLock {
        StorageScanner.measure(context, dao.all(), dao.drafts().map { EditorDraft.fromJson(JSONObject(it.json)) }, files)
    } }
    suspend fun storageBytes(): Long = storageUsage().total
}

fun friendlyError(e: Throwable): String = when(e) {
    is UserError -> e.message ?: tr(R.string.something_went_wrong_try_again_51d3cb)
    is SecurityException -> tr(R.string.file_access_has_expired_select_the_file_again_09453e)
    is java.io.FileNotFoundException -> tr(R.string.the_file_is_missing_or_can_no_longer_be_read_02816d)
    is java.io.IOException -> tr(R.string.cannot_read_or_write_the_file_check_available_storag_59360e)
    else -> tr(R.string.something_went_wrong_try_again_your_existing_content_6f3b53)
}
