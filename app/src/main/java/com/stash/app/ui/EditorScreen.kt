@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.stash.app.ui

import com.stash.app.i18n.tr
import com.stash.app.R

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.stash.app.ReminderScheduler
import com.stash.app.StashViewModel
import com.stash.app.data.*
import kotlinx.coroutines.launch

@Composable fun EditorScreen(vm: StashViewModel, back: () -> Unit) {
    val draft by vm.editor.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val listState = rememberLazyListState()
    val titleFocus = remember { FocusRequester() }
    val bodyFocus = remember { FocusRequester() }
    val expiryFocus = remember { FocusRequester() }
    val focusScope = rememberCoroutineScope()
    fun moveTo(requester: FocusRequester, index: Int, hideKeyboard: Boolean = false) {
        focusScope.launch {
            if (hideKeyboard) keyboard?.hide()
            if (!runCatching { requester.requestFocus() }.getOrDefault(false)) {
                listState.scrollToItem(index)
                withFrameNanos {}
                runCatching { requester.requestFocus() }
            }
        }
    }
    val draftId = draft?.id
    LaunchedEffect(draftId) {
        if (draftId != null && vm.takeInitialEditorFocus(draftId)) {
            withFrameNanos {}
            if (!runCatching { bodyFocus.requestFocus() }.getOrDefault(false)) {
                listState.scrollToItem(2)
                withFrameNanos {}
                runCatching { bodyFocus.requestFocus() }
            }
            keyboard?.show()
        }
    }
    var leave by remember { mutableStateOf(false) }
    var expiry by remember { mutableStateOf(false) }
    var pendingType by remember { mutableStateOf<String?>(null) }
    var systemAllowed by remember { mutableStateOf(ReminderScheduler.permitted(context)) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if(event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) systemAllowed = ReminderScheduler.permitted(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        systemAllowed = ReminderScheduler.permitted(context)
        if(!it) vm.message(tr(R.string.your_item_will_still_be_saved_reminders_need_notific_b2e694))
    }
    var ocrMode by rememberSaveable(draft?.id) { mutableStateOf(ExtractionMode.AUTO) }
    val ocrPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { vm.selectOcrRegion(it, mode = ocrMode) }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { vm.addImages(it) }
    val requestBack = { if(!busy) { if(draft?.hasContent == true) leave = true else back() } }
    BackHandler { requestBack() }
    Scaffold(containerColor = MaterialTheme.colorScheme.background,
        topBar = { AppBar(if(draft?.editingItemId != null) tr(R.string.edit_stash_item_b70863) else tr(R.string.new_stash_item_177618), requestBack) },
        bottomBar = {
            GlassPanel(color = MaterialTheme.colorScheme.background) {
                GlassButton(onClick = vm::save, enabled = !busy && draft != null, modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 20.dp, vertical = 12.dp).heightIn(min = 52.dp)) {
                    if(busy) { GlassBusyIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)) }
                    Text(if(busy) tr(R.string.processing_ce9fd5) else tr(R.string.save_item_cd53b4))
                }
            }
        }) { padding ->
        val value = draft
        if(value == null) Box(Modifier.fillMaxSize().padding(padding).readingWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)), contentAlignment = Alignment.Center) { GlassBusyIndicator() }
        else LazyColumn(Modifier.fillMaxSize().padding(padding).readingWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).testTag("editor-list"), state = listState, contentPadding = PaddingValues(DesignTokens.pagePadding), verticalArrangement = Arrangement.spacedBy(DesignTokens.cardSpacing)) {
            item {
                Text(tr(R.string.item_type_149ca4), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                    listOf(ItemType.TEXT, ItemType.LINK, ItemType.IMAGE).forEach { type ->
                        GlassChip(selected = value.type == type, enabled = !busy, onClick = {
                            if(type != value.type && value.images.isNotEmpty() && type != ItemType.IMAGE) pendingType = type
                            else vm.updateDraft(value.copy(type = type))
                        }, label = { Text(typeLabel(type)) }, leadingIcon = { Icon(typeIcon(type), null, Modifier.size(18.dp)) })
                    }
                }
                if (value.type == ItemType.IMAGE) {
                    Text(tr(R.string.ocr_mode_title), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ExtractionMode.entries.forEach { mode ->
                            GlassChip(selected = ocrMode == mode, enabled = !busy,
                                onClick = { ocrMode = mode }, label = { Text(ocrModeLabel(mode)) })
                        }
                    }
                }
            }
            item { GlassTextField(value.title, { vm.updateDraft(value.copy(title = it)) }, enabled = !busy,
                label = { Text(tr(R.string.title_optional_586e89)) }, placeholder = { Text(tr(R.string.leave_blank_to_generate_a_title_from_the_content_45edb7)) },
                modifier = Modifier.fillMaxWidth().focusRequester(titleFocus).onPreviewKeyEvent { event ->
                    val forward = event.type == KeyEventType.KeyDown && event.key == Key.Tab && !event.isShiftPressed
                    if (forward) moveTo(bodyFocus, 2)
                    forward
                }.testTag("editor-title"),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { moveTo(bodyFocus, 2) }),
                shape = RoundedCornerShape(12.dp), maxLines = 3) }
            item { GlassTextField(value.content, { vm.updateDraft(value.copy(content = it)) }, enabled = !busy,
                label = { Text(when(value.type) { ItemType.LINK -> tr(R.string.web_link_and_notes_749cd0); ItemType.IMAGE -> tr(R.string.image_notes_optional_65bb0d); else -> tr(R.string.content_d5db3a) }) },
                placeholder = { Text(when(value.type) { ItemType.LINK -> "https://…"; ItemType.IMAGE -> tr(R.string.add_a_note_about_these_images_8bc856); else -> tr(R.string.useful_now_save_it_for_a_while_3cbca9) }) },
                modifier = Modifier.fillMaxWidth().focusRequester(bodyFocus).onPreviewKeyEvent { event ->
                    val tab = event.type == KeyEventType.KeyDown && event.key == Key.Tab
                    if (tab) {
                        if (event.isShiftPressed) moveTo(titleFocus, 1)
                        else moveTo(expiryFocus, if (value.type == ItemType.IMAGE) 5 else 4, hideKeyboard = true)
                    }
                    tab
                }.testTag("editor-body").heightIn(min = if(value.type == ItemType.TEXT) 180.dp else 120.dp),
                minLines = if(value.type == ItemType.TEXT) 5 else 3, shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(keyboardType = if(value.type == ItemType.LINK) KeyboardType.Uri else KeyboardType.Text, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { keyboard?.hide(); focusManager.clearFocus() })) }
            item { GlassOutlineButton(onClick = { ocrPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("ocr-pick")) {
                Icon(Icons.Outlined.DocumentScanner, null); Spacer(Modifier.width(8.dp)); Text(tr(R.string.extract_text_from_an_image_e7ce3e))
            } }
            if(value.type == ItemType.IMAGE) item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(tr(R.string.images_20_9e70c3, value.images.size), style = MaterialTheme.typography.titleMedium)
                    value.images.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            pair.forEach { image -> Box(Modifier.weight(1f)) {
                                StashThumbnail(vm.repository.files.file(image.path), tr(R.string.added_image_46e860), Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(12.dp)))
                                GlassIconButton(onClick = { vm.selectOcrRegion(android.net.Uri.fromFile(vm.repository.files.file(image.path)), mode = ocrMode) }, enabled = !busy, modifier = Modifier.align(Alignment.BottomStart).padding(4.dp)) { Icon(Icons.Outlined.DocumentScanner, tr(R.string.extract_image_text_293253)) }
                                GlassIconButton(onClick = { vm.updateDraft(value.copy(images = value.images - image)) }, enabled = !busy, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(48.dp)) { Icon(Icons.Outlined.Close, tr(R.string.remove_image_089db3)) }
                            } }
                            if(pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    GlassOutlineButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, enabled = !busy && value.images.size < 20, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.AddPhotoAlternate, null); Spacer(Modifier.width(8.dp)); Text(tr(R.string.add_images_e53930))
                    }
                    Text(tr(R.string.original_files_up_to_25_mb_each_up_to_100_mb_per_ite_bc1019), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if(value.partialFailure) GlassPanel(color = SoonColor.copy(alpha = .12f), shape = RoundedCornerShape(12.dp)) {
                        Column(Modifier.padding(14.dp)) {
                            Text(tr(R.string.some_images_could_not_be_added_review_the_content_ab_d1245e), color = SoonColor)
                            GlassTextButton(onClick = { vm.updateDraft(value.copy(partialFailure = false)) }) { Text(tr(R.string.keep_only_the_images_that_were_added_ea0531)) }
                        }
                    }
                }
            }
            item {
                GlassPanel(modifier = Modifier.focusRequester(expiryFocus).onPreviewKeyEvent { event ->
                    val backward = event.type == KeyEventType.KeyDown && event.key == Key.Tab && event.isShiftPressed
                    if (backward) moveTo(bodyFocus, 2)
                    backward
                }.testTag("editor-expiry"),
                    onClick = { if(!busy) expiry = true }, shape = StashDesign.cardShape) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Schedule, null); Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(tr(R.string.expiry_222460), style = MaterialTheme.typography.titleMedium)
                            Text(if(value.expiresUnchanged) tr(R.string.keep_original_expiry_f11526, dateLabel(value.customExpiresAt)) else value.customExpiresAt?.let { dateLabel(it) } ?: durationLabel(value.duration), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                        }
                        Icon(Icons.Outlined.ChevronRight, null)
                    }
                }
            }
            item {
                GlassPanel(shape = StashDesign.cardShape) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.NotificationsNone, null); Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) { Text(tr(R.string.expiry_reminders_ce425c), style = MaterialTheme.typography.titleMedium); Text(if(value.duration == -1L && value.customExpiresAt == null) tr(R.string.items_kept_forever_do_not_need_reminders_258f08) else tr(R.string.battery_settings_may_delay_reminders_73088a), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            GlassSwitch(checked = value.reminder, enabled = !busy && !(value.duration == -1L && value.customExpiresAt == null), onCheckedChange = { enabled ->
                                vm.updateDraft(value.copy(reminder = enabled))
                                if(enabled && Build.VERSION.SDK_INT >= 33 && !ReminderScheduler.permitted(context)) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            })
                        }
                        if(value.reminder && !systemAllowed) {
                            Text(tr(R.string.reminders_are_on_but_notifications_are_blocked_you_c_191244), color = SoonColor, modifier = Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium)
                            GlassTextButton(onClick = { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }) { Text(tr(R.string.open_notification_settings_7c8467)) }
                        }
                    }
                }
            }
            item { Text(tr(R.string.unsaved_content_is_kept_in_local_drafts_d69dca), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
        }
    }
    if(expiry) ExpiryDialog(onDismiss = { expiry = false }) { d, c ->
        if(c != null && c <= System.currentTimeMillis()) vm.message(tr(R.string.choose_an_expiry_time_in_the_future_e51181))
        else { draft?.let { vm.updateDraft(it.copy(duration = d, customExpiresAt = c, expiresUnchanged = false)) }; expiry = false }
    }
    pendingType?.let { type -> GlassAlertDialog(onDismissRequest = { pendingType = null }, title = { Text(tr(R.string.change_item_type_2e00cb)) }, text = { Text(tr(R.string.images_will_not_be_saved_with_the_type_the_original_bb185f, typeLabel(type))) },
        confirmButton = { GlassTextButton(onClick = { draft?.let { vm.updateDraft(it.copy(type = type, images = emptyList(), partialFailure = false)) }; pendingType = null }) { Text(tr(R.string.change_type_9a0d4d)) } },
        dismissButton = { GlassTextButton(onClick = { pendingType = null }) { Text(tr(R.string.cancel_4d0b46)) } }) }
    if(leave) GlassAlertDialog(onDismissRequest = { leave = false }, title = { Text(tr(R.string.leave_the_editor_701953)) }, text = { Text(tr(R.string.keep_this_draft_for_later_or_discard_these_edits_82b6d3)) },
        confirmButton = { GlassTextButton(onClick = { leave = false; vm.keepDraft(back) }) { Text(tr(R.string.keep_draft_and_leave_6a93a2)) } },
        dismissButton = { FlowRow { GlassTextButton(onClick = { leave = false; vm.discard(back) }) { Text(tr(R.string.discard_b8a81b), color = ExpiredColor) }; GlassTextButton(onClick = { leave = false }) { Text(tr(R.string.keep_editing_3a481b)) } } })
}

private fun ocrModeLabel(mode: ExtractionMode): String = tr(when (mode) {
    ExtractionMode.AUTO -> R.string.ocr_mode_auto
    ExtractionMode.PARCEL -> R.string.ocr_mode_parcel
    ExtractionMode.VERIFICATION -> R.string.field_verification
    ExtractionMode.ORDER -> R.string.ocr_mode_order
    ExtractionMode.TODO -> R.string.field_task
})
