package com.stash.app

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
    data object EditReady : UiEvent
    data object CloseShare : UiEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
class StashViewModel(application: Application, private val handle: SavedStateHandle) : AndroidViewModel(application) {
    val repository = (application as StashApplication).repository
    val readError = MutableStateFlow<String?>(null)
    private val reload = MutableStateFlow(0)
    val items = reload.flatMapLatest { repository.items.catch { readError.value = "暂时无法读取本地信息：${friendlyError(it)}" } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val drafts = reload.flatMapLatest { repository.drafts.catch { readError.value = "暂时无法读取草稿：${friendlyError(it)}" } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val prefs = repository.preferences.flow.stateIn(viewModelScope, SharingStarted.Eagerly, AppPreferences())
    val editor = MutableStateFlow<EditorDraft?>(null)
    val busy = MutableStateFlow(false)
    val now = MutableStateFlow(System.currentTimeMillis())
    val homeTab = MutableStateFlow(Storage.ACTIVE)
    val homePeriod = MutableStateFlow("ALL")
    val maintenanceReady = MutableStateFlow(false)
    val maintenance = repository.maintenance.flow.onEach { maintenanceReady.value = true }.catch { readError.value = "清理安全设置暂时无法读取，自动清理已暂停" }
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
        } catch(e: CancellationException) { throw e } catch(e: Exception) { readError.value = "草稿暂时无法读取：${friendlyError(e)}" } } }
    }
    fun retryRead() { readError.value = null; reload.value++; if(editor.value == null) restoreEditor() }
    fun refresh() { now.value = System.currentTimeMillis(); viewModelScope.launch(Dispatchers.IO) {
        runCatching { repository.autoCleanTrash() }.onFailure { readError.value = "回收站清理暂未完成，将在后续检查重试" }
        runCatching { repository.dao.all().forEach { ReminderScheduler.sync(getApplication(), it.item) } }
    }; checkStorage() }
    fun checkStorage(force: Boolean = false) {
        if(storageJob?.isActive == true) { if(force) storageRecheck = true; return }
        if(!force && android.os.SystemClock.elapsedRealtime() - lastStorageCheck < 15_000 && storage.value != null) return
        storageJob = viewModelScope.launch {
            storageChecking.value = true
            try {
                val result = repository.storageUsage(); storage.value = result
                storageError.value = if(result.errors > 0) "部分文件暂时无法统计，当前数值不完整，请重试" else null
                if(result.errors == 0) {
                    repository.maintenance.observeStorage(result.total)
                    storageAlert.value = MaintenancePolicy.storageAlert(result.total, repository.maintenance.snapshot().nextStorageAlert, System.currentTimeMillis())
                }
                lastStorageCheck = android.os.SystemClock.elapsedRealtime()
            } catch(e: CancellationException) { throw e }
            catch(_: Exception) { storageError.value = "暂时无法统计存储空间，请重试" }
            finally {
                storageChecking.value = false; storageJob = null
                if(storageRecheck) { storageRecheck = false; checkStorage(true) }
            }
        }
    }
    fun dismissStorage(onDone: () -> Unit = {}) = perform {
        repository.maintenance.dismissStorage(System.currentTimeMillis()); storageAlert.value = false; onDone()
    }
    fun autoCleanup(enabled: Boolean) = perform { repository.setAutoCleanup(enabled); message(if(enabled) "自动清理已开启，已有回收站内容至少再保留30天" else "自动清理已关闭") }
    fun message(text: String) { viewModelScope.launch { channel.send(UiEvent.Message(text)) } }
    private fun perform(block: suspend () -> Unit) {
        pendingActions++
        busy.value = true
        viewModelScope.launch { actionMutex.withLock {
            try { block() } catch(e: CancellationException) { throw e }
            catch(e: Exception) { channel.send(UiEvent.Message(friendlyError(e))) }
            finally { pendingActions--; busy.value = pendingActions > 0 }
        } }
    }
    fun newDraft() {
        val value = EditorDraft(duration = prefs.value.defaultDuration, reminder = prefs.value.defaultReminder)
        editor.value = value; handle["draftId"] = value.id
    }
    fun updateDraft(value: EditorDraft) {
        val next = value.copy(updatedAt = maxOf(System.currentTimeMillis(), (editor.value?.updatedAt ?: 0) + 1))
        editor.value = next; handle["draftId"] = next.id
        viewModelScope.launch { try { repository.persistDraft(next) } catch(e: Exception) { message("草稿暂未保存：${friendlyError(e)}") } }
    }
    fun openDraft(id: String) = perform {
        editor.value = repository.getDraft(id) ?: throw UserError("草稿已保存或放弃")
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
    fun dropDraft(id: String) = perform { repository.discardDraft(id); message("已放弃草稿") }
    fun addImages(uris: List<Uri>) {
        if(uris.isEmpty()) return
        perform {
            val current = editor.value ?: return@perform
            val (next, errors) = repository.images(uris, current)
            editor.value = next
            checkStorage(true)
            if(errors.isNotEmpty()) channel.send(UiEvent.Message("${errors.size}张图片未能添加：${errors.distinct().joinToString("；")}"))
        }
    }
    fun save() = perform {
        val current = editor.value ?: return@perform
        val id = repository.save(current)
        editor.value = null; handle.remove<String>("draftId")
        channel.send(UiEvent.Saved(id, current.editingItemId != null))
    }
    fun change(ids: Collection<String>, operation: String) = perform {
        val previous = repository.change(ids, operation)
        val label = when(operation) { "pin" -> "置顶状态已更新"; "archive" -> "已归档"; "trash" -> "已移至回收站"; "restore" -> "已恢复"; else -> "已更新" }
        channel.send(UiEvent.Message(label, if(operation == "trash") previous else emptyList()))
    }
    fun undo(items: List<StashItem>) = perform { repository.undo(items); message("已撤销") }
    fun expiry(ids: Collection<String>, duration: Long, custom: Long? = null, restore: Boolean = false) = perform {
        repository.setExpiry(ids, duration, custom, restore); message(if(restore) "已恢复至暂存" else "有效期已更新")
    }
    fun deleteForever(ids: Collection<String>, onDone: () -> Unit = {}) = perform { repository.permanentlyDelete(ids); checkStorage(true); message("已永久删除"); onDone() }
    fun preferences(value: AppPreferences) = perform { repository.preferences.update(value) }
    fun export(uri: Uri) = perform { BackupManager(repository).export(uri); message("备份已导出，请妥善保管") }
    fun import(uri: Uri, settings: Boolean) = perform {
        val result = BackupManager(repository).import(uri, settings)
        checkStorage(true)
        message("导入完成：新增${result.added}条、草稿${result.drafts}份，跳过${result.skipped}条，冲突另存${result.conflicts}条" + (result.preferenceWarning?.let { "。$it" } ?: ""))
    }
    fun cleanCache(onDone: () -> Unit) = perform {
        val freed = repository.cleanCache(); checkStorage(true)
        message("已释放${com.stash.app.ui.sizeLabel(freed)}，信息与草稿均已保留"); onDone()
    }

    @Suppress("DEPRECATION")
    fun receiveShare(intent: Intent) {
        if(shareStarted) return
        shareStarted = true
        if(editor.value != null || handle.get<String>("draftId") != null) {
            perform {
                if(editor.value == null) editor.value = handle.get<String>("draftId")?.let { repository.getDraft(it) }
                if(editor.value == null) { newDraft(); message("分享被中断，请重新选择需要保存的内容") }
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
            if(text.isBlank() && uris.isEmpty()) { message("没有可保存的分享内容，请重新分享文字、网页或图片"); channel.send(UiEvent.CloseShare); return@perform }
            val p = repository.preferences.flow.first()
            var draft = EditorDraft(title = subject, content = text, type = if(uris.isNotEmpty()) ItemType.IMAGE else LinkParser.infer(text), duration = p.defaultDuration, reminder = p.defaultReminder)
            editor.value = draft; handle["draftId"] = draft.id
            repository.persistDraft(draft)
            if(uris.isNotEmpty()) {
                val (next, errors) = repository.images(uris, draft); draft = next
                if(errors.isNotEmpty()) message("${errors.size}张图片未能添加：${errors.distinct().joinToString("；")}")
            }
            editor.value = draft
        }
    }
}
