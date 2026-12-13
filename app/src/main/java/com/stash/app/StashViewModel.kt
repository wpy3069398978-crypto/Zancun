package com.stash.app

import com.stash.app.i18n.tr
import com.stash.app.R

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.stash.app.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface UiEvent {
    data class Message(val text: String, val undo: List<StashItem> = emptyList()) : UiEvent
    data class Saved(val id: String, val editing: Boolean) : UiEvent
    data object QuickExpiry : UiEvent
    data object EditReady : UiEvent
    data object CloseShare : UiEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
class StashViewModel(application: Application, private val handle: SavedStateHandle) : AndroidViewModel(application) {
    val repository = (application as StashApplication).repository
    val readError = MutableStateFlow<String?>(null)
    private val reload = MutableStateFlow(0)
    val items = reload.flatMapLatest { repository.items.catch { readError.value = tr(R.string.cannot_read_local_items_right_now_50fbeb, friendlyError(it)) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val drafts = reload.flatMapLatest { repository.drafts.catch { readError.value = tr(R.string.cannot_read_drafts_right_now_6f2d59, friendlyError(it)) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val prefs = repository.preferences.flow.stateIn(viewModelScope, SharingStarted.Eagerly, AppPreferences())
    val editor = MutableStateFlow<EditorDraft?>(null)
    val busy = MutableStateFlow(false)
    val ocr = MutableStateFlow<OcrState?>(null)
    val ocrRequest = MutableStateFlow<OcrRequest?>(null)
    private var ocrJob: Job? = null
    private var ocrGeneration = 0L
    fun selectOcrRegion(uri: Uri, newItem: Boolean = false, mode: ExtractionMode = ExtractionMode.AUTO) {
        cancelOcr()
        ocrRequest.value = OcrRequest(uri, mode, newItem, if (newItem) null else editor.value?.id)
    }

    fun recognizeSelection(region: OcrRegion?) {
        val request = ocrRequest.value ?: return
        if (!request.newItem && editor.value?.id != request.draftId) { cancelOcr(); return }
        recognizeImage(request.uri, request.newItem, request.mode, region)
    }

    fun recognizeImage(uri: Uri, newItem: Boolean = false, mode: ExtractionMode = ExtractionMode.AUTO, region: OcrRegion? = null) {
        cancelOcr()
        val generation = ocrGeneration
        val state = OcrState(running = true, draftId = if(newItem) null else editor.value?.id, newItem = newItem)
        ocr.value = state
        ocrJob = viewModelScope.launch {
            try {
                val result = OcrEngine(getApplication()).recognize(uri, region) { part, parts -> if(ocrGeneration == generation) ocr.value = state.copy(part = part, parts = parts) }
                val fields = withContext(Dispatchers.Default) { SmartExtract.extract(result, mode) }
                ensureActive()
                ocr.value = state.copy(running = false, result = result, fields = fields)
            } catch(e: CancellationException) { throw e }
            catch(e: Exception) { ocr.value = state.copy(running = false, error = if(e is UserError) e.message else tr(R.string.text_recognition_failed_try_again_or_choose_another_78da11)) }
            catch(_: OutOfMemoryError) { ocr.value = state.copy(running = false, error = tr(R.string.this_image_is_too_large_crop_it_before_trying_again_bd08ed)) }
        }
    }
    fun cancelOcr() { ocrGeneration++; ocrJob?.cancel(); ocrJob = null; ocr.value = null; ocrRequest.value = null }
    private var lastLocale: String? = null
    fun localeChanged() {
        val next = com.stash.app.i18n.Strings.locale().toLanguageTag()
        if(lastLocale != null && next != lastLocale) {
            retryRead(); storageError.value = null; checkStorage(true); cancelOcr()
        }
        lastLocale = next
    }
    fun saveOcr(text: String, fields: List<ExtractedField>, replace: Boolean) {
        val state = ocr.value ?: return
        if (state.running || state.error != null || text.isBlank() || busy.value) return
        val normalized = fields.map { it.copy(value = it.value.trim()) }
        if (normalized.size > SmartExtract.MAX_FIELDS ||
            normalized.any { it.value.isEmpty() || it.value.length > SmartExtract.MAX_VALUE_LENGTH } ||
            normalized.map { it.value }.distinct().size != normalized.size) {
            ocr.value = state.copy(saveError = tr(R.string.ocr_fields_need_distinct_values))
            return
        }
        val current = if (state.newItem) EditorDraft(duration = prefs.value.defaultDuration, reminder = prefs.value.defaultReminder)
            else editor.value?.takeIf { it.id == state.draftId } ?: return
        val base = current.content.takeIf { !replace && it.isNotBlank() }
        val content = if (base == null) text.trim() else base.trimEnd() + "\n\n" + text.trim()
        if (!beginSave()) return
        perform {
            try {
                val type = if (current.type == ItemType.IMAGE && current.images.isEmpty() && current.editingItemId == null) ItemType.TEXT else current.type
                val id = repository.save(current.copy(content = content, type = type), normalized, base) { field ->
                    tr(R.string.field_title, com.stash.app.ui.fieldLabel(field.type), field.value.take(60))
                }
                if (!state.newItem) { editor.value = null; handle.remove<String>("draftId") }
                cancelOcr()
                channel.send(UiEvent.Saved(id, current.editingItemId != null))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ocr.value = state.copy(saveError = friendlyError(e))
            }
        }
    }
    val now = MutableStateFlow(System.currentTimeMillis())
    val homeTab = MutableStateFlow(Storage.ACTIVE)
    val homePeriod = MutableStateFlow("ALL")
    val maintenanceReady = MutableStateFlow(false)
    val maintenance = repository.maintenance.flow.onEach { maintenanceReady.value = true }.catch { readError.value = tr(R.string.cleanup_settings_cannot_be_read_automatic_cleanup_is_dc4762) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, MaintenanceState())
    val storage = MutableStateFlow<StorageUsage?>(null)
    val storageError = MutableStateFlow<String?>(null)
    val storageChecking = MutableStateFlow(false)
    val storageAlert = MutableStateFlow(false)
    private var storageJob: Job? = null
    private var storageRecheck = false
    private var lastStorageCheck = 0L
    private val channel = Channel<UiEvent>(Channel.BUFFERED)
    val events = channel.receiveAsFlow()
    val requestedItem = MutableStateFlow<String?>(null)
    private var shareStarted = false
    private val actionMutex = Mutex()
    private var pendingActions = 0
    private var lastSaveAt: Long? = null

    private fun beginSave(): Boolean {
        if (busy.value) return false
        val now = android.os.SystemClock.elapsedRealtime()
        if (lastSaveAt?.let { now - it < 500L } == true) return false
        lastSaveAt = now
        return true
    }

    init {
        // Structural list changes only at expiry/soon boundaries, not on every countdown tick.
        viewModelScope.launch { items.collectLatest { rows ->
            now.value = System.currentTimeMillis()
            while(isActive) {
            val time = System.currentTimeMillis()
            val boundary = rows.flatMap { listOfNotNull(it.item.expiresAt, it.item.expiresAt?.minus(DAY)) }.filter { it > time }.minOrNull()
            delay(minOf(60_000L, boundary?.minus(time) ?: 60_000L).coerceAtLeast(1))
            val after = System.currentTimeMillis()
            if((boundary != null && after >= boundary) || kotlin.math.abs(after - time) > 65_000) now.value = after
        } } }
        restoreEditor()
    }
    private fun restoreEditor() {
        handle.get<String>("draftId")?.let { id -> viewModelScope.launch { try {
            val p = repository.preferences.flow.first()
            editor.value = repository.getDraft(id) ?: EditorDraft(id = id, duration = p.defaultDuration, reminder = p.defaultReminder)
        } catch(e: CancellationException) { throw e } catch(e: Exception) { readError.value = tr(R.string.cannot_read_this_draft_right_now_0dc333, friendlyError(e)) } } }
    }
    fun retryRead() { readError.value = null; reload.value++; if(editor.value == null) restoreEditor() }
    fun refresh() { now.value = System.currentTimeMillis(); viewModelScope.launch(Dispatchers.IO) {
        runCatching { repository.autoCleanTrash() }.onFailure { readError.value = tr(R.string.trash_cleanup_could_not_finish_it_will_be_checked_ag_55d824) }
        runCatching { repository.dao.all().forEach { ReminderScheduler.sync(getApplication(), it.item) } }
    }; checkStorage() }
    fun checkStorage(force: Boolean = false) {
        if(storageJob?.isActive == true) { if(force) storageRecheck = true; return }
        if(!force && android.os.SystemClock.elapsedRealtime() - lastStorageCheck < 15_000 && storage.value != null) return
        storageJob = viewModelScope.launch {
            storageChecking.value = true
            try {
                val result = repository.storageUsage(); storage.value = result
                storageError.value = if(result.errors > 0) tr(R.string.some_files_could_not_be_measured_these_totals_are_in_40c2fc) else null
                if(result.errors == 0) {
                    repository.maintenance.observeStorage(result.total)
                    storageAlert.value = MaintenancePolicy.storageAlert(result.total, repository.maintenance.snapshot().nextStorageAlert, System.currentTimeMillis())
                }
                lastStorageCheck = android.os.SystemClock.elapsedRealtime()
            } catch(e: CancellationException) { throw e }
            catch(_: Exception) { storageError.value = tr(R.string.cannot_measure_storage_right_now_try_again_8af5eb) }
            finally {
                storageChecking.value = false; storageJob = null
                if(storageRecheck) { storageRecheck = false; checkStorage(true) }
            }
        }
    }
    fun dismissStorage(onDone: () -> Unit = {}) = perform {
        repository.maintenance.dismissStorage(System.currentTimeMillis()); storageAlert.value = false; onDone()
    }
    fun autoCleanup(enabled: Boolean) = perform { repository.setAutoCleanup(enabled); message(if(enabled) tr(R.string.automatic_cleanup_is_on_existing_trash_items_are_pro_11f991) else tr(R.string.automatic_cleanup_is_off_222551)) }
    fun message(text: String) { viewModelScope.launch { channel.send(UiEvent.Message(text)) } }
    fun loadKeyFields(id: String, retry: Boolean = false) {
        viewModelScope.launch {
            try {
                val found = repository.extractSavedFields(id, retry)
                if (retry && !found) message(tr(R.string.no_key_information))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message(friendlyError(e))
            }
        }
    }
    private fun perform(block: suspend () -> Unit) {
        pendingActions++
        busy.value = true
        viewModelScope.launch { actionMutex.withLock {
            try { block() } catch(e: CancellationException) { throw e }
            catch(e: Exception) { channel.send(UiEvent.Message(friendlyError(e))) }
            finally { pendingActions--; busy.value = pendingActions > 0 }
        } }
    }
    private var autoFocusId: String? = null

    fun takeInitialEditorFocus(id: String): Boolean {
        if (autoFocusId != id) return false
        autoFocusId = null
        return true
    }

    fun newDraft(focusBody: Boolean = false) {
        val value = EditorDraft(duration = prefs.value.defaultDuration, reminder = prefs.value.defaultReminder)
        autoFocusId = value.id.takeIf { focusBody }
        editor.value = value; handle["draftId"] = value.id
    }
    fun updateDraft(value: EditorDraft) {
        val next = value.copy(updatedAt = maxOf(System.currentTimeMillis(), (editor.value?.updatedAt ?: 0) + 1))
        editor.value = next; handle["draftId"] = next.id
        viewModelScope.launch { try { repository.persistDraft(next) } catch(e: Exception) { message(tr(R.string.this_draft_could_not_be_saved_cd6761, friendlyError(e))) } }
    }
    fun openDraft(id: String) = perform {
        editor.value = repository.getDraft(id) ?: throw UserError(tr(R.string.this_draft_has_already_been_saved_or_discarded_1d7d49))
        handle["draftId"] = id; channel.send(UiEvent.EditReady)
    }
    fun edit(id: String) = perform {
        editor.value = repository.beginEdit(id, prefs.value)
        handle["draftId"] = editor.value!!.id
        repository.persistDraft(editor.value!!); channel.send(UiEvent.EditReady)
    }
    fun discard(onDone: () -> Unit) = perform {
        editor.value?.let { repository.discardDraft(it.id) }; editor.value = null; handle.remove<String>("draftId"); onDone()
    }
    fun keepDraft(onDone: () -> Unit) = perform { editor.value?.let { repository.persistDraft(it) }; onDone() }
    fun dropDraft(id: String) = perform { repository.discardDraft(id); message(tr(R.string.draft_discarded_592450)) }
    fun addImages(uris: List<Uri>) {
        if(uris.isEmpty()) return
        perform {
            val current = editor.value ?: return@perform
            val (next, errors) = repository.images(uris, current)
            editor.value = next
            checkStorage(true)
            if(errors.isNotEmpty()) channel.send(UiEvent.Message(tr(R.string.could_not_add_images_49829a, errors.size, errors.distinct().joinToString("；"))))
        }
    }
    fun save() {
        val current = editor.value ?: return
        if (!beginSave()) return
        perform {
            val id = repository.save(current)
            editor.value = null; handle.remove<String>("draftId")
            channel.send(UiEvent.Saved(id, current.editingItemId != null))
        }
    }
    fun change(ids: Collection<String>, operation: String) = perform {
        val previous = repository.change(ids, operation)
        if (previous.isEmpty()) return@perform
        val label = when(operation) { "pin" -> tr(R.string.pin_updated_33e68b); "archive" -> tr(R.string.archived_5cfbea); "trash" -> tr(R.string.moved_to_trash_3cb7d2); "restore" -> tr(R.string.restored_6aa9ad); else -> tr(R.string.updated_112f98) }
        channel.send(UiEvent.Message(label, if(operation == "trash") previous else emptyList()))
    }
    fun undo(items: List<StashItem>) = perform { repository.undo(items); message(tr(R.string.undone_61063b)) }
    fun expiry(ids: Collection<String>, duration: Long, custom: Long? = null, restore: Boolean = false, quick: Boolean = false) = perform {
        repository.setExpiry(ids, duration, custom, restore)
        if (quick) channel.send(UiEvent.QuickExpiry)
        else message(if(restore) tr(R.string.restored_to_stash_03315a) else tr(R.string.expiry_updated_f637dc))
    }
    fun deleteForever(ids: Collection<String>, onDone: () -> Unit = {}) = perform { repository.permanentlyDelete(ids); checkStorage(true); message(tr(R.string.permanently_deleted_b2e5fd)); onDone() }
    fun preferences(value: AppPreferences) = perform { repository.preferences.update(value) }
    fun export(uri: Uri) = perform { BackupManager(repository).export(uri); message(tr(R.string.backup_exported_keep_the_file_in_a_safe_place_234138)) }
    fun import(uri: Uri, settings: Boolean) = perform {
        val result = BackupManager(repository).import(uri, settings)
        checkStorage(true)
        message(tr(R.string.import_complete_items_and_drafts_added_skipped_confl_d6c3a3, result.added, result.drafts, result.skipped, result.conflicts) + (result.preferenceWarning?.let { "。${it}" } ?: ""))
    }
    fun cleanCache(onDone: () -> Unit) = perform {
        val freed = repository.cleanCache(); checkStorage(true)
        message(tr(R.string.freed_your_items_and_drafts_have_been_preserved_4a8889, com.stash.app.ui.sizeLabel(freed))); onDone()
    }

    @Suppress("DEPRECATION")
    fun receiveShare(intent: Intent) {
        if(shareStarted) return
        shareStarted = true
        if(editor.value != null || handle.get<String>("draftId") != null) {
            perform {
                if(editor.value == null) editor.value = handle.get<String>("draftId")?.let { repository.getDraft(it) }
                if(editor.value == null) { newDraft(); message(tr(R.string.sharing_was_interrupted_select_the_content_again_d36403)) }
            }
            return
        }
        perform {
            val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
            val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
            val uris = mutableListOf<Uri>()
            if(intent.action == Intent.ACTION_SEND_MULTIPLE) uris.addAll(intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty())
            else intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris.add(it) }
            intent.clipData?.let { clip -> for(i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let { if(it !in uris) uris.add(it) } }
            if(text.isBlank() && uris.isEmpty()) { message(tr(R.string.nothing_to_save_share_text_a_web_link_or_images_agai_358d22)); channel.send(UiEvent.CloseShare); return@perform }
            val p = repository.preferences.flow.first()
            var draft = EditorDraft(title = subject, content = text, type = if(uris.isNotEmpty()) ItemType.IMAGE else LinkParser.infer(text), duration = p.defaultDuration, reminder = p.defaultReminder)
            editor.value = draft; handle["draftId"] = draft.id
            repository.persistDraft(draft)
            if(uris.isNotEmpty()) {
                val (next, errors) = repository.images(uris, draft); draft = next
                if(errors.isNotEmpty()) message(tr(R.string.could_not_add_images_49829a, errors.size, errors.distinct().joinToString("；")))
            }
            editor.value = draft
        }
    }
}
