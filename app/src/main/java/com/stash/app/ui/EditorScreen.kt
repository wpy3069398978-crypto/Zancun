@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.stash.app.ui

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.stash.app.ReminderScheduler
import com.stash.app.StashViewModel
import com.stash.app.data.*

@Composable fun EditorScreen(vm: StashViewModel, back: () -> Unit) {
    val draft by vm.editor.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val context = LocalContext.current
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
        if(!it) vm.message("信息仍会保存；系统通知未允许时无法发送提醒")
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { vm.addImages(it) }
    val requestBack = { if(!busy) { if(draft?.hasContent == true) leave = true else back() } }
    BackHandler { requestBack() }
    Scaffold(containerColor = MaterialTheme.colorScheme.background,
        topBar = { AppBar(if(draft?.editingItemId != null) "编辑暂存" else "新建暂存", requestBack) },
        bottomBar = {
            GlassPanel(color = MaterialTheme.colorScheme.background) {
                GlassButton(onClick = vm::save, enabled = !busy && draft != null, shape = StashDesign.cardShape, modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 20.dp, vertical = 12.dp).heightIn(min = 52.dp)) {
                    if(busy) { GlassBusyIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)) }
                    Text(if(busy) "正在处理…" else "保存暂存")
                }
            }
        }) { padding ->
        val value = draft
        if(value == null) Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { GlassBusyIndicator() }
        else LazyColumn(Modifier.fillMaxSize().padding(padding).testTag("editor-list"), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            item {
                Text("信息类型", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                    listOf(ItemType.TEXT, ItemType.LINK, ItemType.IMAGE).forEach { type ->
                        GlassChip(selected = value.type == type, enabled = !busy, onClick = {
                            if(type != value.type && value.images.isNotEmpty() && type != ItemType.IMAGE) pendingType = type
                            else vm.updateDraft(value.copy(type = type))
                        }, label = { Text(typeLabel(type)) }, leadingIcon = { Icon(typeIcon(type), null, Modifier.size(18.dp)) })
                    }
                }
            }
            item { GlassTextField(value.title, { vm.updateDraft(value.copy(title = it)) }, enabled = !busy,
                label = { Text("标题（选填）") }, placeholder = { Text("留空则根据内容自动生成") }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), maxLines = 3) }
            item { GlassTextField(value.content, { vm.updateDraft(value.copy(content = it)) }, enabled = !busy,
                label = { Text(when(value.type) { ItemType.LINK -> "网页链接与说明"; ItemType.IMAGE -> "图片说明（选填）"; else -> "正文内容" }) },
                placeholder = { Text(when(value.type) { ItemType.LINK -> "https://…"; ItemType.IMAGE -> "为图片留一点说明"; else -> "现在需要，暂时存下。" }) },
                modifier = Modifier.fillMaxWidth().heightIn(min = if(value.type == ItemType.TEXT) 180.dp else 120.dp), minLines = if(value.type == ItemType.TEXT) 5 else 3,
                shape = RoundedCornerShape(12.dp), keyboardOptions = KeyboardOptions(keyboardType = if(value.type == ItemType.LINK) KeyboardType.Uri else KeyboardType.Text)) }
            if(value.type == ItemType.IMAGE) item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("图片 · ${value.images.size}/20", style = MaterialTheme.typography.titleMedium)
                    value.images.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            pair.forEach { image -> Box(Modifier.weight(1f)) {
                                StashThumbnail(vm.repository.files.file(image.path), "已添加的图片", Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(12.dp)))
                                GlassIconButton(onClick = { vm.updateDraft(value.copy(images = value.images - image)) }, enabled = !busy, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(48.dp)) { Icon(Icons.Outlined.Close, "移除图片") }
                            } }
                            if(pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    GlassOutlineButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, enabled = !busy && value.images.size < 20, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.AddPhotoAlternate, null); Spacer(Modifier.width(8.dp)); Text("添加图片")
                    }
                    Text("保留原文件 · 单张最多25MB · 每条合计100MB", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if(value.partialFailure) GlassPanel(color = SoonColor.copy(alpha = .12f), shape = RoundedCornerShape(12.dp)) {
                        Column(Modifier.padding(14.dp)) {
                            Text("部分图片未能添加，请检查上方内容。", color = SoonColor)
                            GlassTextButton(onClick = { vm.updateDraft(value.copy(partialFailure = false)) }) { Text("我已知晓，只保留已添加的图片") }
                        }
                    }
                }
            }
            item {
                GlassPanel(onClick = { if(!busy) expiry = true }, shape = StashDesign.cardShape) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Schedule, null); Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("有效期", style = MaterialTheme.typography.titleMedium)
                            Text(if(value.expiresUnchanged) "保持原到期时间：${dateLabel(value.customExpiresAt)}" else value.customExpiresAt?.let { dateLabel(it) } ?: durationLabel(value.duration), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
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
                            Column(Modifier.weight(1f)) { Text("到期提醒", style = MaterialTheme.typography.titleMedium); Text(if(value.duration == -1L && value.customExpiresAt == null) "永久保留的信息无需提醒" else "系统省电策略可能导致提醒延迟", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            GlassSwitch(checked = value.reminder, enabled = !busy && !(value.duration == -1L && value.customExpiresAt == null), onCheckedChange = { enabled ->
                                vm.updateDraft(value.copy(reminder = enabled))
                                if(enabled && Build.VERSION.SDK_INT >= 33 && !ReminderScheduler.permitted(context)) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            })
                        }
                        if(value.reminder && !systemAllowed) {
                            Text("已开启提醒，但系统通知未允许。保存不受影响。", color = SoonColor, modifier = Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium)
                            GlassTextButton(onClick = { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }) { Text("前往系统通知设置") }
                        }
                    }
                }
            }
            item { Text("未保存的内容会保留在本机草稿中。", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
        }
    }
    if(expiry) ExpiryDialog(onDismiss = { expiry = false }) { d, c ->
        if(c != null && c <= System.currentTimeMillis()) vm.message("请选择未来的到期时间")
        else { draft?.let { vm.updateDraft(it.copy(duration = d, customExpiresAt = c, expiresUnchanged = false)) }; expiry = false }
    }
    pendingType?.let { type -> GlassAlertDialog(onDismissRequest = { pendingType = null }, title = { Text("更改信息类型？") }, text = { Text("图片不会随${typeLabel(type)}类型保存。原记录会在你点击保存后才被修改。") },
        confirmButton = { GlassTextButton(onClick = { draft?.let { vm.updateDraft(it.copy(type = type, images = emptyList(), partialFailure = false)) }; pendingType = null }) { Text("更改类型") } },
        dismissButton = { GlassTextButton(onClick = { pendingType = null }) { Text("取消") } }) }
    if(leave) GlassAlertDialog(onDismissRequest = { leave = false }, title = { Text("离开编辑？") }, text = { Text("可以保留草稿稍后继续，也可以明确放弃这次编辑。") },
        confirmButton = { GlassTextButton(onClick = { leave = false; vm.keepDraft(back) }) { Text("保留草稿并离开") } },
        dismissButton = { FlowRow { GlassTextButton(onClick = { leave = false; vm.discard(back) }) { Text("放弃", color = ExpiredColor) }; GlassTextButton(onClick = { leave = false }) { Text("继续编辑") } } })
}
