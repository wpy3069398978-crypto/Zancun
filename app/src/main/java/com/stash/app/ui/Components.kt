@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.stash.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.stash.app.StashViewModel
import com.stash.app.data.*
import java.text.SimpleDateFormat
import java.util.*

val SoonColor: Color @Composable get() = if(LocalGlassDark.current) Color(0xFFE6BC73) else Color(0xFF75500F)
val ExpiredColor: Color @Composable get() = MaterialTheme.colorScheme.error
val NormalColor: Color @Composable get() = if(LocalGlassDark.current) Color(0xFFA2DAC0) else Color(0xFF2C5A40)
val durations = EXPIRY_OPTIONS
fun durationLabel(value: Long) = durations.firstOrNull { it.first == value }?.second ?: "自定义"
fun dateLabel(time: Long?) = time?.let { SimpleDateFormat("yyyy年M月d日 HH:mm", Locale.CHINA).format(Date(it)) } ?: "永久保留"
fun sizeLabel(bytes: Long): String = when { bytes < 1000 -> "${bytes} B"; bytes < 1_000_000 -> String.format(Locale.CHINA, "%.1f KB", bytes / 1000.0); bytes < 1_000_000_000 -> String.format(Locale.CHINA, "%.1f MB", bytes / 1_000_000.0); else -> String.format(Locale.CHINA, "%.2f GB", bytes / 1_000_000_000.0) }
fun typeLabel(type: String) = when(type) { ItemType.LINK -> "链接"; ItemType.IMAGE -> "图片"; else -> "文字" }
fun typeIcon(type: String): ImageVector = when(type) { ItemType.LINK -> Icons.Outlined.Link; ItemType.IMAGE -> Icons.Outlined.Image; else -> Icons.Outlined.Notes }
@Composable fun expiryColor(state: ExpiryState) = when(state) { ExpiryState.EXPIRED -> ExpiredColor; ExpiryState.SOON -> SoonColor; else -> NormalColor }

@Composable fun AppBar(title: String, back: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        GlassIconButton(onClick = back) { Icon(Icons.Outlined.ArrowBack, "返回") }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 2)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, content = actions)
    }
}

@Composable fun EmptyState(title: String, subtitle: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 56.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(Icons.Outlined.Inventory2, null, Modifier.size(54.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .55f))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if(action != null) GlassOutlineButton(onClick = onAction) { Text(action) }
    }
}

@Composable fun ExpiryDialog(title: String = "选择有效期", extend: Boolean = false, default: Long? = null, allowCustom: Boolean = true,
    onDismiss: () -> Unit, onSelect: (Long, Long?) -> Unit) {
    var custom by remember { mutableStateOf(false) }
    val options = durations
    if(custom) GlassCalendar(onDismiss = { custom = false }, onSelect = { onSelect(0, it) })
    else GlassAlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if(extend) Text("从当前时间与原到期时间中较晚者起算。", style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                options.forEach { (duration, label) -> GlassOutlineButton(onClick = { onSelect(duration, null) }, border = BorderStroke(1.dp, if(default == duration) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
                    Text(label + if(default == duration) " · 默认" else "")
                } }
            }
            if(allowCustom) GlassTextButton(onClick = { custom = true }) { Icon(Icons.Outlined.CalendarMonth, null); Spacer(Modifier.width(8.dp)); Text("自定义日期与时间") }
        }
    }, confirmButton = { GlassTextButton(onClick = onDismiss) { Text("取消") } })
}

@Composable fun PermanentDeleteDialog(count: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    GlassAlertDialog(onDismissRequest = onDismiss, icon = { Icon(Icons.Outlined.DeleteForever, null, tint = ExpiredColor) },
        title = { Text("永久删除$count 条信息？") }, text = { Text("对应图片也会被删除，此操作无法撤销。") },
        confirmButton = { GlassTextButton(onClick = onConfirm) { Text("永久删除", color = ExpiredColor) } },
        dismissButton = { GlassTextButton(onClick = onDismiss) { Text("取消") } })
}

fun copyContent(context: Context, content: String, vm: StashViewModel) {
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("暂存", content))
    vm.message("已复制")
}
fun shareContent(context: Context, row: ItemWithAttachments, vm: StashViewModel) {
    val activity = generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<androidx.activity.ComponentActivity>().firstOrNull()
    if(activity == null) { vm.message("当前页面无法打开系统分享，请返回首页重试"); return }
    activity.lifecycleScope.launch { try {
        val intent = withContext(Dispatchers.IO) {
        val attachments = row.attachments.sortedBy { it.position }
        if(attachments.isEmpty()) Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, row.item.content) }
        else {
            val uris = ArrayList(attachments.map { FileProvider.getUriForFile(context, "${context.packageName}.files", vm.repository.files.file(it.localPath).also { f -> if(!f.isFile) throw UserError("图片文件不存在") }) })
            Intent(if(uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
                type = if(attachments.map { it.mimeType }.distinct().size == 1) attachments.first().mimeType else "image/*"
                if(uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris.first()) else putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                putExtra(Intent.EXTRA_TEXT, row.item.content)
                clipData = ClipData.newRawUri("暂存图片", uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        }
        context.startActivity(Intent.createChooser(intent, "分享暂存"))
    } catch(e: Exception) { vm.message(friendlyError(e)) }
    }
}
