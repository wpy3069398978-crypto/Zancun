@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.stash.app.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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

val SoonColor = Color(0xFFC18A39)
val ExpiredColor = Color(0xFFC65B58)
val NormalColor = Color(0xFF56816B)
val durations = listOf(HOUR to "1小时", 6*HOUR to "6小时", DAY to "1天", 3*DAY to "3天", 7*DAY to "7天", 30*DAY to "30天", -1L to "永久保留")
fun durationLabel(value: Long) = durations.firstOrNull { it.first == value }?.second ?: "自定义"
fun dateLabel(time: Long?) = time?.let { SimpleDateFormat("yyyy年M月d日 HH:mm", Locale.CHINA).format(Date(it)) } ?: "永久保留"
fun sizeLabel(bytes: Long): String = when { bytes < 1024 -> "${bytes} B"; bytes < 1024*1024 -> "${bytes/1024} KB"; else -> String.format(Locale.CHINA, "%.1f MB", bytes / 1048576.0) }
fun typeLabel(type: String) = when(type) { ItemType.LINK -> "链接"; ItemType.IMAGE -> "图片"; else -> "文字" }
fun typeIcon(type: String): ImageVector = when(type) { ItemType.LINK -> Icons.Outlined.Link; ItemType.IMAGE -> Icons.Outlined.Image; else -> Icons.Outlined.Notes }
fun expiryColor(state: ExpiryState) = when(state) { ExpiryState.EXPIRED -> ExpiredColor; ExpiryState.SOON -> SoonColor; else -> NormalColor }

@Composable fun AppBar(title: String, back: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(title = { Text(title, style = MaterialTheme.typography.titleMedium) }, navigationIcon = {
        IconButton(onClick = back) { Icon(Icons.Outlined.ArrowBack, "返回") }
    }, actions = actions, colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background))
}

@Composable fun EmptyState(title: String, subtitle: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 56.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(Icons.Outlined.Inventory2, null, Modifier.size(54.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .55f))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if(action != null) OutlinedButton(onClick = onAction) { Text(action) }
    }
}

@Composable fun ExpiryDialog(title: String = "选择有效期", extend: Boolean = false, default: Long? = null, allowCustom: Boolean = true,
    onDismiss: () -> Unit, onSelect: (Long, Long?) -> Unit) {
    val context = LocalContext.current
    val options = if(extend) durations.filter { it.first == -1L || it.first >= DAY } else durations
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if(extend) Text("从当前时间与原到期时间中较晚者起算。", style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                options.forEach { (duration, label) -> OutlinedButton(onClick = { onSelect(duration, null) }, border = BorderStroke(1.dp, if(default == duration) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
                    Text(label + if(default == duration) " · 默认" else "")
                } }
            }
            if(allowCustom) TextButton(onClick = { chooseDateTime(context) { onSelect(0, it) } }) { Icon(Icons.Outlined.CalendarMonth, null); Spacer(Modifier.width(8.dp)); Text("自定义日期与时间") }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

fun chooseDateTime(context: Context, selected: (Long) -> Unit) {
    val now = Calendar.getInstance()
    DatePickerDialog(context, { _, year, month, day ->
        TimePickerDialog(context, { _, hour, minute ->
            val value = Calendar.getInstance().apply { set(year, month, day, hour, minute, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
            selected(value)
        }, now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), true).show()
    }, now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH)).apply { datePicker.minDate = System.currentTimeMillis() }.show()
}

@Composable fun PermanentDeleteDialog(count: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, icon = { Icon(Icons.Outlined.DeleteForever, null, tint = ExpiredColor) },
        title = { Text("永久删除$count 条信息？") }, text = { Text("对应图片也会被删除，此操作无法撤销。") },
        confirmButton = { TextButton(onClick = onConfirm) { Text("永久删除", color = ExpiredColor) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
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
