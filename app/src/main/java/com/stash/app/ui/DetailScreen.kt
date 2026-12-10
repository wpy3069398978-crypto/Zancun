@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.stash.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.stash.app.ReminderScheduler
import com.stash.app.StashViewModel
import com.stash.app.data.*

@Composable fun DetailScreen(vm: StashViewModel, id: String, back: () -> Unit) {
    val all by vm.items.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val row = all.firstOrNull { it.item.id == id }
    val context = LocalContext.current
    var more by remember { mutableStateOf(false) }
    var extend by remember { mutableStateOf(false) }
    var restore by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    var enlarged by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Int?>(null) }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = {
        AppBar("信息详情", back) {
            if(row != null) Box {
                IconButton(onClick = { more = true }) { Icon(Icons.Outlined.MoreHoriz, "更多操作") }
                DropdownMenu(more, onDismissRequest = { more = false }) {
                    if(row.item.status != Storage.TRASHED) {
                        DropdownMenuItem(text = { Text("编辑信息") }, onClick = { vm.edit(id); more = false })
                        DropdownMenuItem(text = { Text(if(row.item.isPinned) "取消置顶" else "置顶") }, onClick = { vm.change(listOf(id), "pin"); more = false })
                    }
                    DropdownMenuItem(text = { Text("分享内容") }, onClick = { shareContent(context, row, vm); more = false })
                }
            }
        }
    }) { padding ->
        if(row == null) Box(Modifier.fillMaxSize().padding(padding)) { EmptyState("这条信息已不存在。", "它可能已被永久删除。") }
        else {
            val item = row.item
            val images = row.attachments.sortedBy { it.position }
            LazyColumn(Modifier.fillMaxSize().padding(padding).testTag("detail-list"), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) { Icon(typeIcon(item.type), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(8.dp)); Text(typeLabel(item.type), color = MaterialTheme.colorScheme.onSurfaceVariant); if(item.isPinned) { Spacer(Modifier.width(12.dp)); Icon(Icons.Outlined.PushPin, "已置顶", Modifier.size(16.dp)) } }
                    SelectionContainer { Text(item.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 12.dp)) }
                    Text("创建于 ${dateLabel(item.createdAt)}\n修改于 ${dateLabel(item.updatedAt)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
                }
                if(item.content.isNotBlank()) item {
                    Surface(shape = RoundedCornerShape(16.dp)) { SelectionContainer { Text(item.content, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth().padding(20.dp)) } }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        OutlinedButton(onClick = { copyContent(context, item.content, vm) }) { Icon(Icons.Outlined.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("复制内容") }
                        TextButton(onClick = { enlarged = true }) { Icon(Icons.Outlined.ZoomIn, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("放大查看") }
                    }
                }
                if(item.type == ItemType.LINK) item {
                    Button(onClick = {
                        val link = LinkParser.links(item.content).singleOrNull()
                        if(link == null) vm.message("没有可打开的有效网页链接")
                        else try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) } catch(_: Exception) { vm.message("未找到可打开此链接的浏览器") }
                    }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Outlined.OpenInNew, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("打开链接") }
                }
                images.forEachIndexed { index, image -> item(key = image.id) {
                    var failed by remember(image.localPath) { mutableStateOf(false) }
                    Surface(shape = RoundedCornerShape(16.dp), onClick = { preview = index }) {
                        Column {
                            AsyncImage(model = vm.repository.files.file(image.localPath), contentDescription = "图片${index+1}，点击全屏预览", modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 320.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit, onError = { failed = true })
                            if(failed) Text("图片不存在或无法预览，可尝试从备份恢复。", Modifier.padding(16.dp), color = ExpiredColor)
                            Text("${index+1}/${images.size} · ${sizeLabel(image.size)}", Modifier.padding(12.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } }
                item {
                    Surface(shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(when(item.status) { Storage.ARCHIVED -> "已归档"; Storage.TRASHED -> "已在回收站"; else -> TimePolicy.remaining(item.expiresAt, now) }, color = if(item.status == Storage.ACTIVE) expiryColor(TimePolicy.state(item.expiresAt, now)) else MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
                            Text("到期时间：${dateLabel(item.expiresAt)}", style = MaterialTheme.typography.bodyMedium)
                            Text("到期提醒：" + when { item.status != Storage.ACTIVE -> "已停止"; item.expiresAt == null -> "无需提醒"; !item.isReminderEnabled -> "未开启"; !ReminderScheduler.permitted(context) -> "已开启，但系统通知未允许"; item.notifiedAt != null -> "本次到期已处理"; else -> "已开启，可能受系统省电影响而延迟" }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if(item.status == Storage.ACTIVE) TextButton(onClick = { extend = true }) { Text("延长有效期") }
                        }
                    }
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { shareContent(context, row, vm) }, modifier = Modifier.fillMaxWidth()) { Text("系统分享") }
                        when(item.status) {
                            Storage.ACTIVE -> OutlinedButton(onClick = { vm.change(listOf(id), "archive") }, modifier = Modifier.fillMaxWidth()) { Text("归档") }
                            Storage.ARCHIVED -> OutlinedButton(onClick = { restore = true }, modifier = Modifier.fillMaxWidth()) { Text("恢复至暂存") }
                            Storage.TRASHED -> OutlinedButton(onClick = { vm.change(listOf(id), "restore") }, modifier = Modifier.fillMaxWidth()) { Text("恢复到删除前的位置") }
                        }
                        if(item.status == Storage.TRASHED) TextButton(onClick = { delete = true }, modifier = Modifier.fillMaxWidth()) { Text("永久删除", color = ExpiredColor) }
                        else TextButton(onClick = { vm.change(listOf(id), "trash") }, modifier = Modifier.fillMaxWidth()) { Text("移至回收站", color = ExpiredColor) }
                    }
                }
            }
        }
    }
    if(extend) ExpiryDialog("延长有效期", extend = true, onDismiss = { extend = false }) { d, c -> vm.expiry(listOf(id), d, c); extend = false }
    if(restore) ExpiryDialog("恢复至暂存", default = prefs.defaultDuration, onDismiss = { restore = false }) { d, c -> vm.expiry(listOf(id), d, c, true); restore = false }
    if(delete) PermanentDeleteDialog(1, { delete = false }) { vm.deleteForever(listOf(id), back); delete = false }
    if(enlarged && row != null) Dialog(onDismissRequest = { enlarged = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth().padding(20.dp), shape = RoundedCornerShape(24.dp)) {
            Column(Modifier.padding(24.dp)) {
                LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 500.dp)) { item { SelectionContainer { Text(row.item.content, fontSize = 30.sp, lineHeight = 44.sp) } } }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { TextButton(onClick = { copyContent(context, row.item.content, vm) }) { Text("复制") }; TextButton(onClick = { enlarged = false }) { Text("关闭") } }
            }
        }
    }
    preview?.let { index -> row?.let { ImagePreview(it.attachments.sortedBy { a -> a.position }, index, vm) { preview = null } } }
}

@Composable fun ImagePreview(images: List<Attachment>, initial: Int, vm: StashViewModel, close: () -> Unit) {
    val pager = rememberPagerState(initialPage = initial, pageCount = { images.size })
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(pager, Modifier.fillMaxSize()) { index ->
                var scale by remember { mutableFloatStateOf(1f) }; var offset by remember { mutableStateOf(Offset.Zero) }
                val transform = rememberTransformableState { zoom, pan, _ -> scale = (scale * zoom).coerceIn(1f, 5f); offset = if(scale == 1f) Offset.Zero else offset + pan }
                var failed by remember { mutableStateOf(false) }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    AsyncImage(model = vm.repository.files.file(images[index].localPath), contentDescription = "全屏图片${index+1}，可双指缩放", modifier = Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y).transformable(transform), contentScale = androidx.compose.ui.layout.ContentScale.Fit, onError = { failed = true })
                    if(failed) Text("图片不存在或无法预览", color = Color.White)
                }
            }
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${pager.currentPage+1} / ${images.size}", color = Color.White, modifier = Modifier.weight(1f))
                IconButton(onClick = close) { Icon(Icons.Outlined.Close, "关闭预览", tint = Color.White) }
            }
            Text("双指缩放 · 左右切换图片", color = Color.LightGray, modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(20.dp))
        }
    }
}
