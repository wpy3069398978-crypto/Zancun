@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.stash.app.ui

import com.stash.app.i18n.tr
import com.stash.app.R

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

val SoonColor: Color @Composable get() = DesignTokens.soon(LocalGlassDark.current)
val ExpiredColor: Color @Composable get() = MaterialTheme.colorScheme.error
val NormalColor: Color @Composable get() = if(LocalGlassDark.current) Color(0xFFA2DAC0) else Color(0xFF2C5A40)
val durations get() = EXPIRY_OPTIONS
fun durationLabel(value: Long) = durations.firstOrNull { it.first == value }?.second ?: tr(R.string.custom_c49333)
fun dateLabel(time: Long?) = time?.let { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT, com.stash.app.i18n.Strings.locale()).format(Date(it)) } ?: tr(R.string.keep_forever_04f3ec)
fun sizeLabel(bytes: Long): String = when { bytes < 1000 -> "${bytes} B"; bytes < 1_000_000 -> String.format(com.stash.app.i18n.Strings.locale(), "%.1f KB", bytes / 1000.0); bytes < 1_000_000_000 -> String.format(com.stash.app.i18n.Strings.locale(), "%.1f MB", bytes / 1_000_000.0); else -> String.format(com.stash.app.i18n.Strings.locale(), "%.2f GB", bytes / 1_000_000_000.0) }
fun typeLabel(type: String) = when(type) { ItemType.LINK -> tr(R.string.link_715022); ItemType.IMAGE -> tr(R.string.image_be8da6); else -> tr(R.string.text_f4d3da) }
fun typeIcon(type: String): ImageVector = when(type) { ItemType.LINK -> Icons.Outlined.Link; ItemType.IMAGE -> Icons.Outlined.Image; else -> Icons.Outlined.Notes }
@Composable fun expiryColor(state: ExpiryState) = when(state) {
    ExpiryState.SOON -> SoonColor
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable fun AppBar(title: String, back: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.readingWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        GlassIconButton(onClick = back) { Icon(Icons.Outlined.ArrowBack, tr(R.string.back_11d024)) }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 2)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, content = actions)
    }
}

@Composable fun EmptyState(title: String, subtitle: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 56.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(Icons.Outlined.Inventory2, null, Modifier.size(DesignTokens.emptyIcon), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .75f))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if(action != null) GlassButton(onClick = onAction) { Text(action) }
    }
}

@Composable fun ExpiryDialog(title: String = tr(R.string.choose_expiry_d57079), extend: Boolean = false, default: Long? = null, allowCustom: Boolean = true,
    onDismiss: () -> Unit, onSelect: (Long, Long?) -> Unit) {
    var custom by remember { mutableStateOf(false) }
    val options = durations
    if(custom) GlassCalendar(onDismiss = { custom = false }, onSelect = { onSelect(0, it) })
    else GlassAlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, bottomSheet = true, text = {
        Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if(extend) Text(tr(R.string.starts_from_now_or_the_current_expiry_time_whichever_b65780), style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                options.forEach { (duration, label) -> GlassOutlineButton(onClick = { onSelect(duration, null) }, border = BorderStroke(1.dp, if(default == duration) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
                    Text(label + if(default == duration) tr(R.string.default_4eea27) else "")
                } }
            }
            if(allowCustom) GlassTextButton(onClick = { custom = true }) { Icon(Icons.Outlined.CalendarMonth, null); Spacer(Modifier.width(8.dp)); Text(tr(R.string.custom_date_and_time_490c2f)) }
        }
    }, confirmButton = { GlassTextButton(onClick = onDismiss) { Text(tr(R.string.cancel_4d0b46)) } })
}

@Composable fun PermanentDeleteDialog(count: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val haptics = rememberStashHaptics()
    GlassAlertDialog(onDismissRequest = onDismiss, icon = { Icon(Icons.Outlined.DeleteForever, null, tint = ExpiredColor) },
        title = { Text(tr(R.string.permanently_delete_items_dd2719, count)) }, text = { Text(tr(R.string.their_images_will_also_be_deleted_this_cannot_be_und_009262)) },
        confirmButton = { GlassTextButton(onClick = { haptics.destructive(); onConfirm() }) { Text(tr(R.string.delete_permanently_a7fadb), color = ExpiredColor) } },
        dismissButton = { GlassTextButton(onClick = onDismiss) { Text(tr(R.string.cancel_4d0b46)) } })
}

fun copyContent(context: Context, content: String, vm: StashViewModel) {
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(tr(R.string.stash_c4755b), content))
    vm.message(tr(R.string.copied_e381a5))
}
fun shareContent(context: Context, row: ItemWithAttachments, vm: StashViewModel) {
    val activity = generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<androidx.activity.ComponentActivity>().firstOrNull()
    if(activity == null) { vm.message(tr(R.string.cannot_open_sharing_from_this_screen_return_to_home_f54dd8)); return }
    activity.lifecycleScope.launch { try {
        val intent = withContext(Dispatchers.IO) {
        val attachments = row.attachments.sortedBy { it.position }
        if(attachments.isEmpty()) Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, row.item.content) }
        else {
            val uris = ArrayList(attachments.map { FileProvider.getUriForFile(context, "${context.packageName}.files", vm.repository.files.file(it.localPath).also { f -> if(!f.isFile) throw UserError(tr(R.string.the_image_file_is_missing_831f99)) }) })
            Intent(if(uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
                type = if(attachments.map { it.mimeType }.distinct().size == 1) attachments.first().mimeType else "image/*"
                if(uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris.first()) else putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                putExtra(Intent.EXTRA_TEXT, row.item.content)
                clipData = ClipData.newRawUri(tr(R.string.saved_images_53c2d5), uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        }
        context.startActivity(Intent.createChooser(intent, tr(R.string.share_from_stash_2ea731)))
    } catch(e: Exception) { vm.message(friendlyError(e)) }
    }
}
