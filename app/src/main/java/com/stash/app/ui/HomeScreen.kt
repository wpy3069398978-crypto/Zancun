@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.stash.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.interaction.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.stash.app.StashViewModel
import com.stash.app.data.*

@Composable fun HomeScreen(vm: StashViewModel, new: () -> Unit, detail: (String) -> Unit, search: (String) -> Unit, settings: () -> Unit, drafts: () -> Unit) {
    val scene = LocalGlassScene.current
    val all by vm.items.collectAsStateWithLifecycle()
    val draftList by vm.drafts.collectAsStateWithLifecycle()
    val tab by vm.homeTab.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val maintenance by vm.maintenance.collectAsStateWithLifecycle()
    val requestedPeriod by vm.homePeriod.collectAsStateWithLifecycle()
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
    LaunchedEffect(tab, requestedPeriod) {
        type = "ALL"; period = requestedPeriod; pinned = false; selection = emptySet()
        if(tab == Storage.TRASHED) vm.refresh()
    }
    LaunchedEffect(scope.map { it.item.id }) { selection = selection.intersect(scope.map { it.item.id }.toSet()) }
    Scaffold(containerColor = MaterialTheme.colorScheme.background,
        bottomBar = { GlassDock(tab) { vm.homePeriod.value = "ALL"; vm.homeTab.value = it } },
        floatingActionButton = {
            if(tab == Storage.ACTIVE && selection.isEmpty()) GlassPortal(Modifier.size(64.dp)) {
                GlassPanel(Modifier.fillMaxSize(), shape = CircleShape, color = GlassMint.copy(alpha = .24f), onClick = new) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Add, "新建暂存", Modifier.size(28.dp)) }
                }
            }
        }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()).testTag("home-list"), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = padding.calculateBottomPadding() + 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(when(tab) { Storage.ARCHIVED -> "归档."; Storage.TRASHED -> "回收站."; else -> "暂存." }, style = MaterialTheme.typography.headlineLarge)
                        Text(when(tab) { Storage.ARCHIVED -> "留给以后可能需要的你。"; Storage.TRASHED -> "再给重要信息一次机会。"; else -> "让临时信息井然有序。" }, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                    }
                    if(tab != Storage.TRASHED) GlassIconButton(onClick = { search(tab) }) { Icon(Icons.Outlined.Search, "搜索") }
                    if(tab == Storage.ACTIVE) GlassIconButton(onClick = settings) { Icon(Icons.Outlined.Settings, "设置") }
                    if(tab == Storage.TRASHED && scope.isNotEmpty()) GlassIconButton(onClick = { deleteIds = scope.map { it.item.id } }) { Icon(Icons.Outlined.DeleteSweep, "清空回收站") }
                }
            }
            if(tab == Storage.TRASHED) item {
                GlassPanel(shape = StashDesign.cardShape, color = MaterialTheme.colorScheme.surfaceVariant) {
                    Text(if(!maintenance.confirmed) "自动清理规则待确认，当前不会自动删除信息。" else if(!maintenance.enabled) "自动清理已关闭，信息仅在你确认永久删除后移除。" else "回收站中的信息将在删除365天后自动永久清除。历史及导入内容受30天保护期约束。",
                        Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if(tab == Storage.ACTIVE) {
                item {
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(Triple("ALL", "暂存总数", active.size), Triple("SOON", "即将到期", active.count { TimePolicy.state(it.item.expiresAt, now) == ExpiryState.SOON }), Triple("EXPIRED", "已到期", active.count { TimePolicy.state(it.item.expiresAt, now) == ExpiryState.EXPIRED })).forEach { (key, label, count) ->
                            GlassPanel(onClick = { period = if(period == key) "ALL" else key }, modifier = Modifier.weight(1f).onGloballyPositioned { if(key == "ALL") scene?.destinations?.set("saved", it.positionOnScreen() - scene.origin + androidx.compose.ui.geometry.Offset(it.size.width / 2f, it.size.height / 2f)) }, color = when(key) { "ALL" -> GlassMint.copy(alpha = .16f); "SOON" -> GlassSky.copy(alpha = .14f); else -> androidx.compose.ui.graphics.Color.Unspecified }, shape = RoundedCornerShape(23.dp)) {
                                Column(Modifier.padding(vertical = 12.dp, horizontal = 10.dp)) {
                                    GlassRollingNumber(count, color = when(key) { "SOON" -> SoonColor; "EXPIRED" -> ExpiredColor; else -> MaterialTheme.colorScheme.onBackground })
                                    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                                }
                            }
                        }
                    }
                }
                if(draftList.isNotEmpty()) item {
                    GlassPanel(onClick = drafts, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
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
                            GlassChip(selected = type == key, onClick = { type = key }, label = { Text(label) })
                        }
                    }
                    if(tab == Storage.ACTIVE) Box {
                        GlassIconButton(onClick = { showFilters = true }) { Icon(Icons.Outlined.Tune, "更多筛选") }
                        GlassMenu(expanded = showFilters, onDismissRequest = { showFilters = false }) {
                            GlassMenuItem(text = { Text(if(pinned) "取消仅看置顶" else "仅看置顶") }, onClick = { pinned = !pinned; showFilters = false })
                            listOf("ALL" to "全部有效期", "NORMAL" to "正常", "SOON" to "即将到期", "EXPIRED" to "已到期", "FOREVER" to "永久保留").forEach { (key, label) ->
                                GlassMenuItem(text = { Text(label + if(period == key) " · 当前" else "") }, onClick = { period = key; showFilters = false })
                            }
                        }
                    }
                }
                if(pinned || period != "ALL") GlassTextButton(onClick = { pinned = false; period = "ALL" }) { Text("清除筛选") }
            }
            if(selection.isNotEmpty()) item {
                GlassPanel(shape = StashDesign.cardShape, color = MaterialTheme.colorScheme.surfaceVariant) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("已选 ${selection.size} 条", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                            GlassTextButton(onClick = { selection = visible.map { it.item.id }.toSet() }) { Text("全选") }
                            GlassTextButton(onClick = { selection = emptySet() }) { Text("取消") }
                        }
                        FlowRow {
                            if(tab == Storage.ACTIVE) GlassTextButton(enabled = !busy, modifier = Modifier.testTag("batch-archive"), onClick = { vm.change(selection, "archive"); selection = emptySet() }) { Text("归档") }
                            if(tab == Storage.ARCHIVED) GlassTextButton(enabled = !busy, onClick = { restoreIds = selection.toList(); selection = emptySet() }) { Text("恢复至暂存") }
                            if(tab == Storage.TRASHED) {
                                GlassTextButton(enabled = !busy, onClick = { vm.change(selection, "restore"); selection = emptySet() }) { Text("恢复") }
                                GlassTextButton(enabled = !busy, onClick = { deleteIds = selection.toList(); selection = emptySet() }) { Text("永久删除", color = ExpiredColor) }
                            } else GlassTextButton(enabled = !busy, onClick = { vm.change(selection, "trash"); selection = emptySet() }) { Text("移至回收站", color = ExpiredColor) }
                        }
                    }
                }
            }
            if(visible.isEmpty()) item {
                EmptyState(if(scope.isEmpty()) when(tab) { Storage.ACTIVE -> "这里暂时空空的。"; Storage.ARCHIVED -> "还没有归档信息。"; else -> "回收站是空的。" } else "没有符合筛选条件的信息。",
                    when { scope.isNotEmpty() -> "试试调整筛选条件。"; tab == Storage.ACTIVE -> "把现在有用、以后可能不再需要的信息放在这里。"; tab == Storage.ARCHIVED -> "使用完的信息，可以归档留待以后。"; else -> "移除的信息会留在这里，可恢复或手动永久删除。" },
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
    val dragThreshold = with(LocalDensity.current) { 60.dp.toPx() }
    val haptic = LocalHapticFeedback.current
    val item = row.item
    var menu by remember { mutableStateOf(false) }
    var reveal by remember { mutableStateOf(false) }
    var extend by remember { mutableStateOf(false) }
    val status = TimePolicy.state(item.expiresAt, now)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(if(pressed) .975f else 1f, spring(.62f,700f), label = "card-pressure")
    Box(modifier = modifier.fillMaxWidth().graphicsLayer { scaleX = pressScale; scaleY = pressScale }) {
        GlassPanel(Modifier.matchParentSize().glassSharedPlate(item.id), shape = StashDesign.cardShape,
            color = if(selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface) {}
        Column(Modifier.clip(StashDesign.cardShape).combinedClickable(interactionSource = interaction, indication = null, onClick = onClick, onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onLongClick() }).pointerInput(item.id, dragThreshold) {
            var drag = 0f
            detectHorizontalDragGestures(onDragStart = { drag = 0f }, onHorizontalDrag = { _, amount -> drag += amount }, onDragEnd = { if(drag < -dragThreshold) reveal = true; if(drag > dragThreshold) reveal = false })
        }.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                if(selecting) GlassCheckbox(selected, onCheckedChange = { onClick() }, modifier = Modifier.size(48.dp))
                else Box(Modifier.size(36.dp).clip(StashDesign.innerShape(16.dp)).background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) { Icon(typeIcon(item.type), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(item.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if(item.isPinned) Icon(Icons.Outlined.PushPin, "已置顶", Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if(item.content.isNotBlank()) Text(item.content, modifier = Modifier.padding(top = 5.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if(item.status == Storage.ACTIVE) ExpiryLabel(item, Modifier.padding(top = 10.dp))
                    else {
                        Text(if(item.status == Storage.TRASHED) "删除于 ${dateLabel(item.deletedAt)}" else "归档于 ${dateLabel(item.archivedAt)}", modifier = Modifier.padding(top = 10.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if(item.status == Storage.TRASHED) TrashRetentionLabel(item, vm, Modifier.padding(top = 4.dp))
                    }
                }
                Box {
                    GlassIconButton(onClick = { menu = true }, Modifier.size(48.dp)) { Icon(Icons.Outlined.MoreHoriz, "${item.title}的更多操作") }
                    GlassMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if(item.content.isNotBlank()) GlassMenuItem(text = { Text("复制内容") }, onClick = { copyContent(context, item.content, vm); menu = false })
                        GlassMenuItem(text = { Text("分享内容") }, onClick = { shareContent(context, row, vm); menu = false })
                        if(item.status != Storage.TRASHED) {
                            GlassMenuItem(text = { Text("编辑信息") }, onClick = { vm.edit(item.id); menu = false })
                            GlassMenuItem(text = { Text(if(item.isPinned) "取消置顶" else "置顶") }, onClick = { vm.change(listOf(item.id), "pin"); menu = false })
                        }
                        if(item.status == Storage.ACTIVE) {
                            GlassMenuItem(text = { Text("延长有效期") }, onClick = { extend = true; menu = false })
                            GlassMenuItem(text = { Text("归档") }, onClick = { vm.change(listOf(item.id), "archive"); menu = false })
                        }
                        if(item.status == Storage.ARCHIVED) GlassMenuItem(text = { Text("恢复至暂存") }, onClick = { restore(); menu = false })
                        if(item.status == Storage.TRASHED) {
                            GlassMenuItem(text = { Text("恢复") }, onClick = { vm.change(listOf(item.id), "restore"); menu = false })
                            GlassMenuItem(text = { Text("永久删除", color = ExpiredColor) }, onClick = { delete(); menu = false })
                        } else GlassMenuItem(text = { Text("移至回收站", color = ExpiredColor) }, onClick = { vm.change(listOf(item.id), "trash"); menu = false })
                    }
                }
            }
            row.attachments.minByOrNull { it.position }?.let { image ->
                StashThumbnail(vm.repository.files.file(image.localPath), "图片缩略图，共${row.attachments.size}张", Modifier.padding(top = 12.dp).fillMaxWidth().height(120.dp).clip(StashDesign.innerShape(16.dp)))
            }
            AnimatedVisibility(reveal) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                    if(item.status == Storage.ACTIVE) GlassTextButton(onClick = { vm.change(listOf(item.id), "archive"); reveal = false }) { Text("归档") }
                    if(item.status == Storage.ARCHIVED) GlassTextButton(onClick = { restore(); reveal = false }) { Text("恢复至暂存") }
                    if(item.status == Storage.TRASHED) {
                        GlassTextButton(onClick = { vm.change(listOf(item.id), "restore"); reveal = false }) { Text("恢复") }
                        GlassTextButton(onClick = { delete(); reveal = false }) { Text("永久删除", color = ExpiredColor) }
                    } else GlassTextButton(onClick = { vm.change(listOf(item.id), "trash"); reveal = false }) { Text("移至回收站", color = ExpiredColor) }
                }
            }
        }
    }
    if(extend) ExpiryDialog("延长有效期", extend = true, onDismiss = { extend = false }) { d, c -> vm.expiry(listOf(item.id), d, c); extend = false }
}
