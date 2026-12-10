@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.stash.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.stash.app.StashViewModel
import com.stash.app.data.*

@Composable fun HomeScreen(vm: StashViewModel, new: () -> Unit, detail: (String) -> Unit, search: (String) -> Unit, settings: () -> Unit, drafts: () -> Unit) {
    val all by vm.items.collectAsStateWithLifecycle()
    val draftList by vm.drafts.collectAsStateWithLifecycle()
    val tab by vm.homeTab.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var type by remember { mutableStateOf("ALL") }
    var period by remember { mutableStateOf("ALL") }
    var pinned by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf(setOf<String>()) }
    var restoreIds by remember { mutableStateOf<List<String>?>(null) }
    var deleteIds by remember { mutableStateOf<List<String>?>(null) }
    var showFilters by remember { mutableStateOf(false) }
    val active = all.filter { it.item.status == Storage.ACTIVE }
    val scope = all.filter { it.item.status == tab }
    val visible = scope.filter {
        (type == "ALL" || it.item.type == type) && (!pinned || it.item.isPinned) &&
            (tab != Storage.ACTIVE || when(period) { "EXPIRED" -> TimePolicy.state(it.item.expiresAt, now) == ExpiryState.EXPIRED; "SOON" -> TimePolicy.state(it.item.expiresAt, now) == ExpiryState.SOON; "NORMAL" -> TimePolicy.state(it.item.expiresAt, now) == ExpiryState.NORMAL; "FOREVER" -> it.item.expiresAt == null; else -> true })
    }.let { list ->
        if(tab == Storage.TRASHED) list.sortedByDescending { it.item.deletedAt }
        else list.sortedWith(compareBy<ItemWithAttachments> { if(tab == Storage.ACTIVE) TimePolicy.group(it.item, now) else 0 }.thenComparator { a, b ->
            when(prefs.sort) { "created" -> b.item.createdAt.compareTo(a.item.createdAt); "updated" -> b.item.updatedAt.compareTo(a.item.updatedAt)
                else -> (a.item.expiresAt ?: Long.MAX_VALUE).compareTo(b.item.expiresAt ?: Long.MAX_VALUE) }.takeUnless { it == 0 } ?: b.item.createdAt.compareTo(a.item.createdAt)
        })
    }
    LaunchedEffect(tab) { type = "ALL"; period = "ALL"; pinned = false; selection = emptySet() }
    LaunchedEffect(scope.map { it.item.id }) { selection = selection.intersect(scope.map { it.item.id }.toSet()) }
    Scaffold(containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                listOf(Triple(Storage.ACTIVE, "暂存", Icons.Outlined.Inventory2), Triple(Storage.ARCHIVED, "归档", Icons.Outlined.Archive), Triple(Storage.TRASHED, "回收站", Icons.Outlined.DeleteOutline)).forEach { (key, label, icon) ->
                    NavigationBarItem(selected = tab == key, onClick = { vm.homeTab.value = key }, icon = { Icon(icon, label) }, label = { Text(label) })
                }
            }
        }, floatingActionButton = {
            if(tab == Storage.ACTIVE && selection.isEmpty()) FloatingActionButton(onClick = new, shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
                elevation = FloatingActionButtonDefaults.elevation(0.dp)) { Icon(Icons.Outlined.Add, "新建暂存") }
        }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(when(tab) { Storage.ARCHIVED -> "归档."; Storage.TRASHED -> "回收站."; else -> "暂存." }, style = MaterialTheme.typography.headlineLarge)
                        Text(when(tab) { Storage.ARCHIVED -> "留给以后可能需要的你。"; Storage.TRASHED -> "再给重要信息一次机会。"; else -> "让临时信息井然有序。" }, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                    }
                    if(tab != Storage.TRASHED) IconButton(onClick = { search(tab) }) { Icon(Icons.Outlined.Search, "搜索") }
                    if(tab == Storage.ACTIVE) IconButton(onClick = settings) { Icon(Icons.Outlined.Settings, "设置") }
                    if(tab == Storage.TRASHED && scope.isNotEmpty()) IconButton(onClick = { deleteIds = scope.map { it.item.id } }) { Icon(Icons.Outlined.DeleteSweep, "清空回收站") }
                }
            }
            if(tab == Storage.ACTIVE) {
                item {
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                        listOf(Triple("ALL", "暂存总数", active.size), Triple("SOON", "即将到期", active.count { TimePolicy.state(it.item.expiresAt, now) == ExpiryState.SOON }), Triple("EXPIRED", "已到期", active.count { TimePolicy.state(it.item.expiresAt, now) == ExpiryState.EXPIRED })).forEach { (key, label, count) ->
                            Surface(onClick = { period = if(period == key) "ALL" else key }, modifier = Modifier.weight(1f), color = if(period == key && key != "ALL") MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.background, shape = RoundedCornerShape(12.dp)) {
                                Column(Modifier.padding(vertical = 12.dp, horizontal = 10.dp)) {
                                    Text(count.toString(), style = MaterialTheme.typography.headlineSmall, color = when(key) { "SOON" -> SoonColor; "EXPIRED" -> ExpiredColor; else -> MaterialTheme.colorScheme.onBackground })
                                    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                                }
                            }
                        }
                    }
                }
                if(draftList.isNotEmpty()) item {
                    Surface(onClick = drafts, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.EditNote, null); Spacer(Modifier.width(10.dp)); Text("未完成草稿 · ${draftList.size}", Modifier.weight(1f)); Icon(Icons.Outlined.ChevronRight, null)
                        }
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.lazy.LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf("ALL" to "全部", ItemType.TEXT to "文字", ItemType.LINK to "链接", ItemType.IMAGE to "图片")) { (key, label) ->
                            FilterChip(selected = type == key, onClick = { type = key }, label = { Text(label) })
                        }
                    }
                    if(tab == Storage.ACTIVE) Box {
                        IconButton(onClick = { showFilters = true }) { Icon(Icons.Outlined.Tune, "更多筛选") }
                        DropdownMenu(expanded = showFilters, onDismissRequest = { showFilters = false }) {
                            DropdownMenuItem(text = { Text(if(pinned) "取消仅看置顶" else "仅看置顶") }, onClick = { pinned = !pinned; showFilters = false })
                            listOf("ALL" to "全部有效期", "NORMAL" to "正常", "SOON" to "即将到期", "EXPIRED" to "已到期", "FOREVER" to "永久保留").forEach { (key, label) ->
                                DropdownMenuItem(text = { Text(label + if(period == key) " ✓" else "") }, onClick = { period = key; showFilters = false })
                            }
                        }
                    }
                }
                if(pinned || period != "ALL") TextButton(onClick = { pinned = false; period = "ALL" }) { Text("清除筛选") }
            }
            if(selection.isNotEmpty()) item {
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("已选 ${selection.size} 条", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                            TextButton(onClick = { selection = visible.map { it.item.id }.toSet() }) { Text("全选") }
                            TextButton(onClick = { selection = emptySet() }) { Text("取消") }
                        }
                        FlowRow {
                            if(tab == Storage.ACTIVE) TextButton(enabled = !busy, modifier = Modifier.testTag("batch-archive"), onClick = { vm.change(selection, "archive"); selection = emptySet() }) { Text("归档") }
                            if(tab == Storage.ARCHIVED) TextButton(enabled = !busy, onClick = { restoreIds = selection.toList(); selection = emptySet() }) { Text("恢复至暂存") }
                            if(tab == Storage.TRASHED) {
                                TextButton(enabled = !busy, onClick = { vm.change(selection, "restore"); selection = emptySet() }) { Text("恢复") }
                                TextButton(enabled = !busy, onClick = { deleteIds = selection.toList(); selection = emptySet() }) { Text("永久删除", color = ExpiredColor) }
                            } else TextButton(enabled = !busy, onClick = { vm.change(selection, "trash"); selection = emptySet() }) { Text("移至回收站", color = ExpiredColor) }
                        }
                    }
                }
            }
            if(visible.isEmpty()) item {
                EmptyState(if(scope.isEmpty()) when(tab) { Storage.ACTIVE -> "这里暂时空空的。"; Storage.ARCHIVED -> "还没有归档信息。"; else -> "回收站是空的。" } else "没有符合筛选条件的信息。",
                    when { scope.isNotEmpty() -> "试试调整筛选条件。"; tab == Storage.ACTIVE -> "把现在有用、以后可能不再需要的信息放在这里。"; tab == Storage.ARCHIVED -> "使用完的信息，可以归档留待以后。"; else -> "移除的信息会留在这里，不会自动清空。" },
                    if(tab == Storage.ACTIVE && scope.isEmpty()) "添加第一条暂存" else null, new)
            }
            visible.groupBy { if(tab == Storage.ACTIVE) TimePolicy.group(it.item, now) else 0 }.forEach { (group, rows) ->
                if(tab == Storage.ACTIVE) item(key = "group-$group") { Text(listOf("已置顶", "已到期", "即将到期", "其他暂存")[group], color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)) }
                items(rows, key = { it.item.id }) { row ->
                    StashCard(row, now, vm, selected = row.item.id in selection, selecting = selection.isNotEmpty(), modifier = Modifier.animateItem(),
                        onClick = { if(selection.isNotEmpty()) selection = if(row.item.id in selection) selection - row.item.id else selection + row.item.id else detail(row.item.id) },
                        onLongClick = { selection = selection + row.item.id },
                        restore = { restoreIds = listOf(row.item.id) }, delete = { deleteIds = listOf(row.item.id) })
                }
            }
        }
    }
    restoreIds?.let { ids -> ExpiryDialog("恢复至暂存", default = prefs.defaultDuration, onDismiss = { restoreIds = null }) { d, c -> vm.expiry(ids, d, c, true); restoreIds = null } }
    deleteIds?.let { ids -> PermanentDeleteDialog(ids.size, { deleteIds = null }) { vm.deleteForever(ids); deleteIds = null } }
}

@Composable fun StashCard(row: ItemWithAttachments, now: Long, vm: StashViewModel, selected: Boolean = false, selecting: Boolean = false,
    modifier: Modifier = Modifier, onClick: () -> Unit, onLongClick: () -> Unit = {}, restore: () -> Unit, delete: () -> Unit) {
    val context = LocalContext.current
    val item = row.item
    var menu by remember { mutableStateOf(false) }
    var reveal by remember { mutableStateOf(false) }
    var extend by remember { mutableStateOf(false) }
    val status = TimePolicy.state(item.expiresAt, now)
    Surface(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = if(selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface) {
        Column(Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick).pointerInput(item.id) {
            var drag = 0f
            detectHorizontalDragGestures(onDragStart = { drag = 0f }, onHorizontalDrag = { _, amount -> drag += amount }, onDragEnd = { if(drag < -60) reveal = true; if(drag > 60) reveal = false })
        }.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                if(selecting) Checkbox(selected, onCheckedChange = { onClick() }, modifier = Modifier.size(48.dp))
                else Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) { Icon(typeIcon(item.type), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(item.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if(item.isPinned) Icon(Icons.Outlined.PushPin, "已置顶", Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if(item.content.isNotBlank()) Text(item.content, modifier = Modifier.padding(top = 5.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(if(item.status == Storage.TRASHED) "删除于 ${dateLabel(item.deletedAt)}" else if(item.status == Storage.ARCHIVED) "归档于 ${dateLabel(item.archivedAt)}" else TimePolicy.remaining(item.expiresAt, now),
                        modifier = Modifier.padding(top = 10.dp), style = MaterialTheme.typography.labelSmall,
                        color = if(item.status == Storage.ACTIVE) expiryColor(status) else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Box {
                    IconButton(onClick = { menu = true }, Modifier.size(48.dp)) { Icon(Icons.Outlined.MoreHoriz, "${item.title}的更多操作") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if(item.content.isNotBlank()) DropdownMenuItem(text = { Text("复制内容") }, onClick = { copyContent(context, item.content, vm); menu = false })
                        DropdownMenuItem(text = { Text("分享内容") }, onClick = { shareContent(context, row, vm); menu = false })
                        if(item.status != Storage.TRASHED) {
                            DropdownMenuItem(text = { Text("编辑信息") }, onClick = { vm.edit(item.id); menu = false })
                            DropdownMenuItem(text = { Text(if(item.isPinned) "取消置顶" else "置顶") }, onClick = { vm.change(listOf(item.id), "pin"); menu = false })
                        }
                        if(item.status == Storage.ACTIVE) {
                            DropdownMenuItem(text = { Text("延长有效期") }, onClick = { extend = true; menu = false })
                            DropdownMenuItem(text = { Text("归档") }, onClick = { vm.change(listOf(item.id), "archive"); menu = false })
                        }
                        if(item.status == Storage.ARCHIVED) DropdownMenuItem(text = { Text("恢复至暂存") }, onClick = { restore(); menu = false })
                        if(item.status == Storage.TRASHED) {
                            DropdownMenuItem(text = { Text("恢复") }, onClick = { vm.change(listOf(item.id), "restore"); menu = false })
                            DropdownMenuItem(text = { Text("永久删除", color = ExpiredColor) }, onClick = { delete(); menu = false })
                        } else DropdownMenuItem(text = { Text("移至回收站", color = ExpiredColor) }, onClick = { vm.change(listOf(item.id), "trash"); menu = false })
                    }
                }
            }
            row.attachments.minByOrNull { it.position }?.let { image ->
                AsyncImage(model = vm.repository.files.file(image.localPath), contentDescription = "图片缩略图，共${row.attachments.size}张", modifier = Modifier.padding(top = 12.dp).fillMaxWidth().height(120.dp).clip(RoundedCornerShape(10.dp)), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            }
            AnimatedVisibility(reveal) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                    if(item.status == Storage.ACTIVE) TextButton(onClick = { vm.change(listOf(item.id), "archive"); reveal = false }) { Text("归档") }
                    if(item.status == Storage.ARCHIVED) TextButton(onClick = { restore(); reveal = false }) { Text("恢复至暂存") }
                    if(item.status == Storage.TRASHED) {
                        TextButton(onClick = { vm.change(listOf(item.id), "restore"); reveal = false }) { Text("恢复") }
                        TextButton(onClick = { delete(); reveal = false }) { Text("永久删除", color = ExpiredColor) }
                    } else TextButton(onClick = { vm.change(listOf(item.id), "trash"); reveal = false }) { Text("移至回收站", color = ExpiredColor) }
                }
            }
        }
    }
    if(extend) ExpiryDialog("延长有效期", extend = true, onDismiss = { extend = false }) { d, c -> vm.expiry(listOf(item.id), d, c); extend = false }
}
