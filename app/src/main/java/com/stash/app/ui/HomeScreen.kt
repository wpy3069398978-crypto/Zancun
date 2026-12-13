@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.stash.app.ui

import com.stash.app.i18n.tr
import com.stash.app.R

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.interaction.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.stash.app.StashViewModel
import com.stash.app.data.*

@Composable fun HomeScreen(vm: StashViewModel, new: () -> Unit, detail: (String) -> Unit, search: (String) -> Unit, settings: () -> Unit, drafts: () -> Unit) {
    val scene = LocalGlassScene.current
    val haptics = rememberStashHaptics()
    val openNew = { haptics.light(); new() }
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
    val active = remember(all) { all.filter { it.item.status == Storage.ACTIVE } }
    val scope = remember(all, tab) { all.filter { it.item.status == tab } }
    val soonCount = remember(active, now) { active.count { TimePolicy.state(it.item.expiresAt, now) == ExpiryState.SOON } }
    val expiredCount = remember(active, now) { active.count { TimePolicy.state(it.item.expiresAt, now) == ExpiryState.EXPIRED } }
    val visible = remember(scope, type, period, pinned, tab, now, prefs.sort) { scope.filter {
        (type == "ALL" || it.item.type == type) && (!pinned || it.item.isPinned) &&
            (tab != Storage.ACTIVE || when(period) { "EXPIRED" -> TimePolicy.state(it.item.expiresAt, now) == ExpiryState.EXPIRED; "SOON" -> TimePolicy.state(it.item.expiresAt, now) == ExpiryState.SOON; "NORMAL" -> TimePolicy.state(it.item.expiresAt, now) == ExpiryState.NORMAL; "FOREVER" -> it.item.expiresAt == null; else -> true })
    }.let { list ->
        if(tab == Storage.TRASHED) list.sortedByDescending { it.item.deletedAt }
        else list.sortedWith(compareBy<ItemWithAttachments> { if(tab == Storage.ACTIVE) TimePolicy.group(it.item, now) else 0 }.thenComparator { a, b ->
            when(prefs.sort) { "created" -> b.item.createdAt.compareTo(a.item.createdAt); "updated" -> b.item.updatedAt.compareTo(a.item.updatedAt)
                else -> (a.item.expiresAt ?: Long.MAX_VALUE).compareTo(b.item.expiresAt ?: Long.MAX_VALUE) }.takeUnless { it == 0 } ?: b.item.createdAt.compareTo(a.item.createdAt)
        })
    } }
    var firstEntranceDone by rememberSaveable { mutableStateOf(false) }
    var entranceRanks by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    val motion = LocalGlassMotion.current
    LaunchedEffect(visible.isNotEmpty(), tab, type, period, pinned, motion) {
        if (!firstEntranceDone && visible.isNotEmpty() && tab == Storage.ACTIVE) {
            firstEntranceDone = true
            if (motion && type == "ALL" && period == "ALL" && !pinned) {
                entranceRanks = visible.take(6).mapIndexed { index, row -> row.item.id to index }.toMap()
            }
        }
        try { if (entranceRanks.isNotEmpty()) kotlinx.coroutines.delay(450) }
        finally { entranceRanks = emptyMap() }
    }
    LaunchedEffect(tab, requestedPeriod) {
        type = "ALL"; period = requestedPeriod; pinned = false; selection = emptySet()
        if(tab == Storage.TRASHED) vm.refresh()
    }
    LaunchedEffect(scope.map { it.item.id }) { selection = selection.intersect(scope.map { it.item.id }.toSet()) }
    val swipes = LocalSwipeCoordinator.current
    LaunchedEffect(tab, type, period, pinned, selection.isNotEmpty()) { swipes.close() }
    androidx.activity.compose.BackHandler(enabled = swipes.openId != null || selection.isNotEmpty()) { swipes.close(); selection = emptySet() }
    Scaffold(containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Row(Modifier.readingWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(when(tab) { Storage.ARCHIVED -> tr(R.string.archive_ddfde7); Storage.TRASHED -> tr(R.string.trash_64ea87); else -> tr(R.string.stash_c4755b) }, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                if(tab != Storage.TRASHED) GlassIconButton(onClick = { search(tab) }) { Icon(Icons.Outlined.Search, tr(R.string.search_f04090)) }
                if(tab == Storage.ACTIVE) GlassIconButton(onClick = settings) { Icon(Icons.Outlined.Settings, tr(R.string.settings_7debf9)) }
                if(tab == Storage.TRASHED && scope.isNotEmpty()) GlassIconButton(onClick = { deleteIds = scope.map { it.item.id } }) { Icon(Icons.Outlined.DeleteSweep, tr(R.string.empty_trash_4833ca)) }
            }
        },
        bottomBar = { Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            if(tab == Storage.ACTIVE && selection.isEmpty()) Box(Modifier.readingWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
                GlassButton(onClick = openNew, modifier = Modifier.fillMaxWidth().shadow(4.dp, CircleShape).testTag("new-item").semantics { contentDescription = tr(R.string.new_stash_item_177618) }) {
                    Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(8.dp)); Text(tr(R.string.new_stash_item_177618))
                }
            }
            Box(Modifier.readingWidth()) { GlassDock(tab) { vm.homePeriod.value = "ALL"; vm.homeTab.value = it } }
        } }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).readingWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).testTag("home-list").pointerInput(swipes) { detectTapGestures { swipes.close() } }, contentPadding = PaddingValues(DesignTokens.pagePadding), verticalArrangement = Arrangement.spacedBy(DesignTokens.cardSpacing)) {
            item { Text(when(tab) { Storage.ARCHIVED -> tr(R.string.for_something_you_might_need_later_8e9559); Storage.TRASHED -> tr(R.string.a_second_chance_for_your_information_263ee2); else -> tr(R.string.a_place_for_the_things_you_need_right_now_be93f5) }, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if(tab == Storage.TRASHED) item {
                GlassPanel(shape = StashDesign.cardShape, color = MaterialTheme.colorScheme.surfaceVariant) {
                    Text(if(!maintenance.confirmed) tr(R.string.automatic_cleanup_awaits_your_approval_nothing_will_baeebb) else if(!maintenance.enabled) tr(R.string.automatic_cleanup_is_off_items_remain_until_you_conf_d65130) else tr(R.string.trash_items_are_permanently_deleted_365_days_after_r_6c3ffa),
                        Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if(tab == Storage.ACTIVE) {
                item {
                    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    val columns = (maxWidth.value / (100f * LocalDensity.current.fontScale)).toInt().coerceIn(1, 3)
                    FlowRow(maxItemsInEachRow = columns, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(Triple("ALL", tr(R.string.in_stash_c3acea), active.size), Triple("SOON", tr(R.string.due_soon_810ab2), soonCount), Triple("EXPIRED", tr(R.string.expired_75e6c9), expiredCount)).forEach { (key, label, count) ->
                            val neutral = MaterialTheme.colorScheme.onSurfaceVariant
                            val numberColor = when {
                                key == "ALL" -> MaterialTheme.colorScheme.onBackground
                                count == 0 -> neutral
                                key == "SOON" -> SoonColor
                                else -> ExpiredColor
                            }
                            GlassPanel(onClick = { period = if(period == key) "ALL" else key }, modifier = Modifier.weight(1f).onGloballyPositioned { if(key == "ALL") scene?.destinations?.set("saved", it.positionOnScreen() - scene.origin + androidx.compose.ui.geometry.Offset(it.size.width / 2f, it.size.height / 2f)) }, color = if (key == "ALL") GlassMint.copy(alpha = .16f) else androidx.compose.ui.graphics.Color.Unspecified, shape = RoundedCornerShape(23.dp)) {
                                Column(Modifier.padding(vertical = 12.dp, horizontal = 10.dp)) {
                                    GlassRollingNumber(count, color = numberColor)
                                    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                                }
                            }
                        }
                    }
                }
                }
                draftList.firstOrNull()?.let { recent -> item(key = "recent-draft") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        GlassPanel(onClick = drafts, shape = RoundedCornerShape(12.dp), flat = true) {
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.EditNote, null); Spacer(Modifier.width(10.dp))
                                Text(tr(R.string.drafts_500898, draftList.size), Modifier.weight(1f))
                                Icon(Icons.Outlined.ChevronRight, null)
                            }
                        }
                        GlassPanel(onClick = { vm.openDraft(recent.id) }, modifier = Modifier.fillMaxWidth().testTag("recent-draft-preview"),
                            shape = StashDesign.cardShape, color = MaterialTheme.colorScheme.surfaceVariant) {
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text(recent.title.ifBlank {
                                        recent.content.lineSequence().firstOrNull { it.isNotBlank() }
                                            ?: tr(R.string.saved_images_53c2d5)
                                    }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(tr(R.string.recent_draft_continue), style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(Icons.Outlined.ArrowForward, null)
                            }
                        }
                    }
                } }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("ALL" to tr(R.string.all_778fc8), ItemType.TEXT to tr(R.string.text_f4d3da), ItemType.LINK to tr(R.string.link_715022), ItemType.IMAGE to tr(R.string.image_be8da6)).forEach { (key, label) ->
                            GlassChip(selected = type == key, onClick = { type = key }, label = { Text(label) })
                        }
                    }
                    if(tab == Storage.ACTIVE) Box(Modifier.padding(start = 8.dp)) {
                        GlassIconButton(onClick = { showFilters = true }) { Icon(Icons.Outlined.Tune, tr(R.string.more_filters_194b82)) }
                        GlassMenu(expanded = showFilters, onDismissRequest = { showFilters = false }) {
                            GlassMenuItem(text = { Text(if(pinned) tr(R.string.show_all_pins_78f06a) else tr(R.string.pinned_only_26977c)) }, onClick = { pinned = !pinned; showFilters = false })
                            listOf("ALL" to tr(R.string.any_expiry_1d4f54), "NORMAL" to tr(R.string.active_f78d03), "SOON" to tr(R.string.due_soon_810ab2), "EXPIRED" to tr(R.string.expired_75e6c9), "FOREVER" to tr(R.string.keep_forever_04f3ec)).forEach { (key, label) ->
                                GlassMenuItem(text = { Text(label + if(period == key) tr(R.string.selected_97408d) else "") }, onClick = { period = key; showFilters = false })
                            }
                        }
                    }
                }
                if(pinned || period != "ALL") GlassTextButton(onClick = { pinned = false; period = "ALL" }) { Text(tr(R.string.clear_filters_4bbc4e)) }
            }
            if(selection.isNotEmpty()) item {
                GlassPanel(shape = StashDesign.cardShape, color = MaterialTheme.colorScheme.surfaceVariant) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(tr(R.string.selected_c321a5, selection.size), Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                            GlassTextButton(onClick = { selection = visible.map { it.item.id }.toSet() }) { Text(tr(R.string.select_all_3e44b2)) }
                            GlassTextButton(onClick = { selection = emptySet() }) { Text(tr(R.string.cancel_4d0b46)) }
                        }
                        FlowRow {
                            if(tab == Storage.ACTIVE) GlassTextButton(enabled = !busy, modifier = Modifier.testTag("batch-archive"), onClick = { vm.change(selection, "archive"); selection = emptySet() }) { Text(tr(R.string.archive_ddfde7)) }
                            if(tab == Storage.ARCHIVED) GlassTextButton(enabled = !busy, onClick = { restoreIds = selection.toList(); selection = emptySet() }) { Text(tr(R.string.restore_to_stash_edc6e5)) }
                            if(tab == Storage.TRASHED) {
                                GlassTextButton(enabled = !busy, onClick = { vm.change(selection, "restore"); selection = emptySet() }) { Text(tr(R.string.restore_79748c)) }
                                GlassTextButton(enabled = !busy, onClick = { deleteIds = selection.toList(); selection = emptySet() }) { Text(tr(R.string.delete_permanently_a7fadb), color = ExpiredColor) }
                            } else GlassTextButton(enabled = !busy, onClick = { vm.change(selection, "trash"); selection = emptySet() }) { Text(tr(R.string.move_to_trash_b33b92), color = ExpiredColor) }
                        }
                    }
                }
            }
            if(visible.isEmpty()) item {
                EmptyState(if(scope.isEmpty()) when(tab) { Storage.ACTIVE -> tr(R.string.nothing_here_yet_89a904); Storage.ARCHIVED -> tr(R.string.no_archived_items_yet_2455f8); else -> tr(R.string.trash_is_empty_8c1269) } else tr(R.string.no_items_match_these_filters_865aae),
                    when { scope.isNotEmpty() -> tr(R.string.try_changing_the_filters_9de27b); tab == Storage.ACTIVE -> tr(R.string.keep_information_here_while_it_is_useful_7619a8); tab == Storage.ARCHIVED -> tr(R.string.archive_items_you_might_need_again_later_726e9f); else -> tr(R.string.removed_items_stay_here_until_you_restore_or_permane_d53409) },
                    if(tab != Storage.ACTIVE && scope.isEmpty()) tr(R.string.return_to_stash) else null,
                    { haptics.light(); vm.homeTab.value = Storage.ACTIVE })
            }
            visible.groupBy { if(tab == Storage.ACTIVE) TimePolicy.group(it.item, now) else 0 }.forEach { (group, rows) ->
                if(tab == Storage.ACTIVE) item(key = "group-${group}", contentType = "group") { Text(listOf(tr(R.string.pinned_d7d970), tr(R.string.expired_75e6c9), tr(R.string.due_soon_810ab2), tr(R.string.other_items_afc2bc))[group], color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)) }
                items(rows, key = { it.item.id }, contentType = { it.item.type }) { row ->
                    StashCard(row, now, vm, selected = row.item.id in selection, selecting = selection.isNotEmpty(), modifier = (if(LocalGlassMotion.current) Modifier.animateItem() else Modifier).firstCardEntry(entranceRanks[row.item.id]),
                        onClick = { if(selection.isNotEmpty()) selection = if(row.item.id in selection) selection - row.item.id else selection + row.item.id else detail(row.item.id) },
                        onLongClick = { selection = selection + row.item.id },
                        restore = { restoreIds = listOf(row.item.id) }, delete = { deleteIds = listOf(row.item.id) })
                }
            }
        }
    }
    restoreIds?.let { ids -> ExpiryDialog(tr(R.string.restore_to_stash_edc6e5), default = prefs.defaultDuration, onDismiss = { restoreIds = null }) { d, c -> vm.expiry(ids, d, c, true); restoreIds = null } }
    deleteIds?.let { ids -> PermanentDeleteDialog(ids.size, { deleteIds = null }) { vm.deleteForever(ids); deleteIds = null } }
}

@Composable fun StashCard(row: ItemWithAttachments, now: Long, vm: StashViewModel, selected: Boolean = false, selecting: Boolean = false,
    modifier: Modifier = Modifier, fieldQuery: String = "", onClick: () -> Unit, onLongClick: () -> Unit = {}, restore: () -> Unit, delete: () -> Unit) {
    val context = LocalContext.current
    val item = row.item
    var menu by remember { mutableStateOf(false) }
    var extend by remember { mutableStateOf(false) }
    val status = TimePolicy.state(item.expiresAt, now)
    val expired = item.status == Storage.ACTIVE && status == ExpiryState.EXPIRED
    val soon = item.status == Storage.ACTIVE && status == ExpiryState.SOON
    val soonColor = SoonColor
    val muted = DesignTokens.expiredSurface(LocalGlassDark.current)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val motion = LocalGlassMotion.current
    val pressScale by animateFloatAsState(if (pressed && motion) DesignTokens.PRESS else 1f,
        if (motion) DesignTokens.springSpec() else snap(), label = "card-pressure")
    val coordinator = LocalSwipeCoordinator.current
    val actions = if(item.status == Storage.TRASHED) listOf(
        TrailingAction(tr(R.string.restore_79748c), Icons.Outlined.Restore) { vm.change(listOf(item.id), "restore") },
        TrailingAction(tr(R.string.delete_permanently_a7fadb), Icons.Outlined.DeleteForever, true, delete)
    ) else listOf(
        TrailingAction(tr(R.string.edit_a7f814), Icons.Outlined.Edit) { vm.edit(item.id) },
        TrailingAction(tr(R.string.more_9b0c6c), Icons.Outlined.MoreHoriz) { menu = true },
        TrailingAction(if(item.status == Storage.ACTIVE) tr(R.string.archive_ddfde7) else tr(R.string.restore_79748c), Icons.Outlined.Archive) { if(item.status == Storage.ACTIVE) vm.change(listOf(item.id), "archive") else restore() }
    )
    val archiveOnSwipe: (() -> Unit)? = if (item.status == Storage.ACTIVE) ({ vm.change(listOf(item.id), "archive") }) else null
    TrailingActions(item.id, modifier, !selecting, actions, primary = archiveOnSwipe) { slide ->
    Box(modifier = slide.fillMaxWidth().graphicsLayer { scaleX = pressScale; scaleY = pressScale }) {
        GlassPanel(Modifier.matchParentSize().glassSharedPlate(item.id), shape = StashDesign.cardShape,
            color = when {
                selected -> MaterialTheme.colorScheme.secondaryContainer
                expired -> muted
                else -> MaterialTheme.colorScheme.surface
            }) {}
        if (soon) Canvas(Modifier.matchParentSize().clip(StashDesign.cardShape)) {
            drawRect(soonColor, size = Size(DesignTokens.dueMarkerWidth.toPx(), size.height))
        }
        Column(Modifier.clip(StashDesign.cardShape).combinedClickable(interactionSource = interaction, indication = ripple(),
            onClick = { if(!coordinator.consumeTap()) onClick() },
            onLongClick = { coordinator.close(); onLongClick() }).padding(DesignTokens.cardPadding)) {
            if (expired) Text(tr(R.string.expired_75e6c9), Modifier.align(Alignment.End)
                .background(MaterialTheme.colorScheme.errorContainer, CircleShape).padding(horizontal = 9.dp, vertical = 4.dp),
                color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.labelSmall)
            Row(verticalAlignment = Alignment.Top) {
                if(selecting) GlassCheckbox(selected, onCheckedChange = { onClick() }, modifier = Modifier.size(48.dp))
                else Box(Modifier.size(36.dp).clip(StashDesign.innerShape(16.dp)).background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) { Icon(typeIcon(item.type), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(item.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium.copy(lineBreak = LineBreak.Heading), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if(item.isPinned) Icon(Icons.Outlined.PushPin, tr(R.string.pinned_d7d970), Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val fields = row.extractedFields
                    val matchedField = if (fieldQuery.isBlank()) null else fields
                        .filter { it.value.contains(fieldQuery, ignoreCase = true) }.minByOrNull { it.position }
                    if (!selecting) (matchedField ?: fields.minByOrNull { it.position })?.let { field ->
                        KeyFieldSummary(field, fieldQuery) { coordinator.close() }
                    }
                    val summary = item.content.withoutRepeatedTitle(item.title)
                    if(summary.isNotBlank()) Text(summary, modifier = Modifier.padding(top = DesignTokens.rowSpacing),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if(item.status == Storage.ACTIVE) ExpiryLabel(item, Modifier.padding(top = 10.dp))
                    else {
                        Text(if(item.status == Storage.TRASHED) tr(R.string.removed_fa5bfc, dateLabel(item.deletedAt)) else tr(R.string.archived_b093e8, dateLabel(item.archivedAt)), modifier = Modifier.padding(top = 10.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if(item.status == Storage.TRASHED) TrashRetentionLabel(item, vm, Modifier.padding(top = 4.dp))
                    }
                }
                Box {
                    GlassIconButton(onClick = { menu = true }, Modifier.size(48.dp)) { Icon(Icons.Outlined.MoreHoriz, tr(R.string.more_actions_for_d58ce9, item.title)) }
                    GlassMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if(item.content.isNotBlank()) GlassMenuItem(text = { Text(tr(R.string.copy_content_3aeb16)) }, onClick = { copyContent(context, item.content, vm); menu = false })
                        GlassMenuItem(text = { Text(tr(R.string.share_content_965427)) }, onClick = { shareContent(context, row, vm); menu = false })
                        if(item.status != Storage.TRASHED) {
                            GlassMenuItem(text = { Text(tr(R.string.edit_item_9799c4)) }, onClick = { vm.edit(item.id); menu = false })
                            GlassMenuItem(text = { Text(if(item.isPinned) tr(R.string.unpin_cfb5cd) else tr(R.string.pin_7bcf18)) }, onClick = { vm.change(listOf(item.id), "pin"); menu = false })
                        }
                        if(item.status == Storage.ACTIVE) {
                            GlassMenuItem(text = { Text(tr(R.string.extend_expiry_890c1d)) }, onClick = { extend = true; menu = false })
                            GlassMenuItem(text = { Text(tr(R.string.archive_ddfde7)) }, onClick = { vm.change(listOf(item.id), "archive"); menu = false })
                        }
                        if(item.status == Storage.ARCHIVED) GlassMenuItem(text = { Text(tr(R.string.restore_to_stash_edc6e5)) }, onClick = { restore(); menu = false })
                        if(item.status == Storage.TRASHED) {
                            GlassMenuItem(text = { Text(tr(R.string.restore_79748c)) }, onClick = { vm.change(listOf(item.id), "restore"); menu = false })
                            GlassMenuItem(text = { Text(tr(R.string.delete_permanently_a7fadb), color = ExpiredColor) }, onClick = { delete(); menu = false })
                        } else GlassMenuItem(text = { Text(tr(R.string.move_to_trash_b33b92), color = ExpiredColor) }, onClick = { vm.change(listOf(item.id), "trash"); menu = false })
                    }
                }
            }
            row.attachments.minByOrNull { it.position }?.let { image ->
                StashThumbnail(vm.repository.files.file(image.localPath), tr(R.string.image_thumbnail_images_in_total_5ca3e9, row.attachments.size), Modifier.padding(top = 12.dp).fillMaxWidth().height(120.dp).clip(StashDesign.innerShape(16.dp)))
            }
        }
    }
    }
    if(extend) ExpiryDialog(tr(R.string.extend_expiry_890c1d), extend = true, onDismiss = { extend = false }) { d, c -> vm.expiry(listOf(item.id), d, c); extend = false }
}
