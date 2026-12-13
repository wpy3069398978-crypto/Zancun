@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.stash.app.ui

import com.stash.app.i18n.tr
import com.stash.app.R

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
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
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val row = all.firstOrNull { it.item.id == id }
    val found = row != null
    LaunchedEffect(id, found) { if (found) vm.loadKeyFields(id) }
    val context = LocalContext.current
    var more by remember { mutableStateOf(false) }
    var extend by remember { mutableStateOf(false) }
    var restore by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    var enlarged by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Int?>(null) }
    var originalExpanded by rememberSaveable(id) { mutableStateOf(false) }
    val motion = LocalGlassMotion.current
    var entered by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id, found) { if (found) entered = true }
    val titleAlpha by animateFloatAsState(if (!motion || entered) 1f else 0f,
        tween(if (motion) 140 else 0, if (motion) 25 else 0), label = "detail-title")
    val bodyAlpha by animateFloatAsState(if (!motion || entered) 1f else 0f,
        tween(if (motion) 140 else 0, if (motion) 125 else 0), label = "detail-body")
    Box(Modifier.fillMaxSize()) {
    GlassPanel(Modifier.matchParentSize().glassSharedPlate(id), shape = StashDesign.cardShape) {}
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = {
        AppBar(tr(R.string.item_details_d232aa), back) {
            if(row != null && row.item.status != Storage.TRASHED) GlassIconButton(onClick = { vm.edit(id) }) { Icon(Icons.Outlined.Edit, tr(R.string.edit_item_9799c4)) }
            if(row != null) Box {
                GlassIconButton(onClick = { more = true }) { Icon(Icons.Outlined.MoreHoriz, tr(R.string.more_actions_77836d)) }
                GlassMenu(more, onDismissRequest = { more = false }) {
                    if(row.item.status != Storage.TRASHED) {
                        GlassMenuItem(text = { Text(tr(R.string.edit_item_9799c4)) }, onClick = { vm.edit(id); more = false })
                        GlassMenuItem(text = { Text(if(row.item.isPinned) tr(R.string.unpin_cfb5cd) else tr(R.string.pin_7bcf18)) }, onClick = { vm.change(listOf(id), "pin"); more = false })
                    }
                    GlassMenuItem(text = { Text(tr(R.string.share_content_965427)) }, onClick = { shareContent(context, row, vm); more = false })
                    if(row.item.status == Storage.ACTIVE) GlassMenuItem(text = { Text(tr(R.string.archive_ddfde7)) }, onClick = { vm.change(listOf(id), "archive"); more = false })
                    if(row.item.status != Storage.TRASHED) GlassMenuItem(text = { Text(tr(R.string.move_to_trash_b33b92), color = ExpiredColor) }, onClick = { vm.change(listOf(id), "trash"); more = false })
                }
            }
        }
    }) { padding ->
        if(row == null) Box(Modifier.fillMaxSize().padding(padding).readingWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) { EmptyState(tr(R.string.this_item_no_longer_exists_00ca1d), tr(R.string.it_may_have_been_permanently_deleted_43985a)) }
        else {
            val item = row.item
            val images = row.attachments.sortedBy { it.position }
            val fields = row.extractedFields.sortedBy { it.position }
            val displayContent = item.content.withoutRepeatedTitle(item.title)
            LazyColumn(Modifier.fillMaxSize().padding(padding).readingWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).testTag("detail-list"), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) { Icon(typeIcon(item.type), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(8.dp)); Text(typeLabel(item.type), color = MaterialTheme.colorScheme.onSurfaceVariant); if(item.isPinned) { Spacer(Modifier.width(12.dp)); Icon(Icons.Outlined.PushPin, tr(R.string.pinned_d7d970), Modifier.size(16.dp)) } }
                    SelectionContainer { Text(item.title, style = MaterialTheme.typography.headlineSmall.copy(lineBreak = LineBreak.Heading), modifier = Modifier.padding(top = 12.dp).graphicsLayer { alpha = titleAlpha }) }
                    Text(tr(R.string.created_nupdated_687ebe, dateLabel(item.createdAt), dateLabel(item.updatedAt)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
                }
                if (fields.isNotEmpty()) item { Column(Modifier.graphicsLayer { alpha = bodyAlpha }) { KeyInformationCard(fields) } }
                if (fields.isNotEmpty() && item.content.isNotBlank()) item {
                    GlassOutlineButton(onClick = { originalExpanded = !originalExpanded }, modifier = Modifier.fillMaxWidth()) {
                        Text(tr(if (originalExpanded) R.string.collapse_full_text else R.string.show_full_text))
                    }
                }
                if(item.content.isNotBlank() && (fields.isEmpty() || originalExpanded)) item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                        GlassOutlineButton(onClick = { copyContent(context, item.content, vm) }) { Icon(Icons.Outlined.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(tr(R.string.copy_content_3aeb16)) }
                        GlassTextButton(onClick = { enlarged = true }) { Icon(Icons.Outlined.ZoomIn, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(tr(R.string.larger_text_c5d7f8)) }
                    }
                    if (displayContent.isNotBlank()) GlassPanel(Modifier.graphicsLayer { alpha = bodyAlpha }, shape = StashDesign.cardShape) {
                        SelectionContainer { Text(displayContent, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth().padding(20.dp)) }
                    }
                }
                if (fields.isEmpty() && item.content.isNotBlank()) item {
                    GlassTextButton(onClick = { vm.loadKeyFields(id, retry = true) }) { Text(tr(R.string.retry_key_extraction)) }
                }
                if(item.type == ItemType.LINK) item {
                    GlassButton(onClick = {
                        val link = LinkParser.links(item.content).singleOrNull()
                        if(link == null) vm.message(tr(R.string.no_valid_web_link_to_open_42ab62))
                        else try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) } catch(_: Exception) { vm.message(tr(R.string.no_browser_found_to_open_this_link_f5fede)) }
                    }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Outlined.OpenInNew, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(tr(R.string.open_link_6d02ca)) }
                }
                images.forEachIndexed { index, image -> item(key = image.id) {
                    var failed by remember(image.localPath) { mutableStateOf(false) }
                    GlassPanel(shape = StashDesign.cardShape, onClick = { preview = index }) {
                        Column {
                            AsyncImage(model = vm.repository.files.file(image.localPath), contentDescription = tr(R.string.image_tap_for_full_screen_3ea614, index+1), modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 320.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit, onError = { failed = true })
                            if(failed) Text(tr(R.string.this_image_is_missing_or_cannot_be_displayed_try_res_ef4561), Modifier.padding(16.dp), color = ExpiredColor)
                            Text("${index+1}/${images.size} · ${sizeLabel(image.size)}", Modifier.padding(12.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if(item.status != Storage.TRASHED) GlassTextButton(onClick = { vm.selectOcrRegion(Uri.fromFile(vm.repository.files.file(image.localPath)), newItem = true) }) { Icon(Icons.Outlined.DocumentScanner, null); Spacer(Modifier.width(8.dp)); Text(tr(R.string.extract_image_text_293253)) }
                        }
                    }
                } }
                item {
                    GlassPanel(shape = StashDesign.cardShape) {
                        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            when(item.status) {
                                Storage.ACTIVE -> ExpiryLabel(item, prominent = true)
                                Storage.TRASHED -> { Text(tr(R.string.in_trash_a351bf), fontWeight = FontWeight.SemiBold); TrashRetentionLabel(item, vm) }
                                else -> Text(tr(R.string.archived_5cfbea), fontWeight = FontWeight.SemiBold)
                            }
                            Text(tr(R.string.expires_7457c8, dateLabel(item.expiresAt)), style = MaterialTheme.typography.bodyMedium)
                            Text(tr(R.string.reminder_70d901) + when { item.status != Storage.ACTIVE -> tr(R.string.stopped_75dddf); item.expiresAt == null -> tr(R.string.not_needed_069594); !item.isReminderEnabled -> tr(R.string.off_b9004e); !ReminderScheduler.permitted(context) -> tr(R.string.on_but_notifications_are_blocked_47b295); item.notifiedAt != null -> tr(R.string.this_expiry_has_already_been_handled_1fc1db); else -> tr(R.string.on_battery_settings_may_delay_delivery_e02e35) }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (item.status == Storage.ACTIVE) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(DesignTokens.rowSpacing),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    listOf(HALF_HOUR, HOUR, 6 * HOUR, 7 * DAY).forEach { duration ->
                                        GlassChip(selected = false, enabled = !busy,
                                            onClick = { vm.expiry(listOf(id), duration, quick = true) },
                                            label = { Text(tr(R.string.quick_extend_duration, durationLabel(duration))) })
                                    }
                                    GlassTextButton(onClick = { extend = true }, enabled = !busy) { Text(tr(R.string.custom_c49333)) }
                                }
                            }
                        }
                    }
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassOutlineButton(onClick = { shareContent(context, row, vm) }, modifier = Modifier.fillMaxWidth()) { Text(tr(R.string.share_7bbacf)) }
                        when(item.status) {
                            Storage.ACTIVE -> GlassOutlineButton(onClick = { vm.change(listOf(id), "archive") }, modifier = Modifier.fillMaxWidth()) { Text(tr(R.string.archive_ddfde7)) }
                            Storage.ARCHIVED -> GlassOutlineButton(onClick = { restore = true }, modifier = Modifier.fillMaxWidth()) { Text(tr(R.string.restore_to_stash_edc6e5)) }
                            Storage.TRASHED -> GlassOutlineButton(onClick = { vm.change(listOf(id), "restore") }, modifier = Modifier.fillMaxWidth()) { Text(tr(R.string.restore_to_its_previous_location_9d40e9)) }
                        }
                        if(item.status == Storage.TRASHED) GlassTextButton(onClick = { delete = true }, modifier = Modifier.fillMaxWidth()) { Text(tr(R.string.delete_permanently_a7fadb), color = ExpiredColor) }
                        else GlassTextButton(onClick = { vm.change(listOf(id), "trash") }, modifier = Modifier.fillMaxWidth()) { Text(tr(R.string.move_to_trash_b33b92), color = ExpiredColor) }
                    }
                }
            }
        }
    }
    }
    if(extend) GlassCalendar(onDismiss = { extend = false }) { date -> vm.expiry(listOf(id), 0, date); extend = false }
    if(restore) ExpiryDialog(tr(R.string.restore_to_stash_edc6e5), default = prefs.defaultDuration, onDismiss = { restore = false }) { d, c -> vm.expiry(listOf(id), d, c, true); restore = false }
    if(delete) PermanentDeleteDialog(1, { delete = false }) { vm.deleteForever(listOf(id), back); delete = false }
    if(enlarged && row != null) Dialog(onDismissRequest = { enlarged = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        GlassPanel(Modifier.fillMaxWidth().padding(20.dp), shape = RoundedCornerShape(24.dp)) {
            Column(Modifier.padding(24.dp)) {
                LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 500.dp)) { item { SelectionContainer { Text(row.item.content, fontSize = 30.sp, lineHeight = 44.sp) } } }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { GlassTextButton(onClick = { copyContent(context, row.item.content, vm) }) { Text(tr(R.string.copy_4edd1d)) }; GlassTextButton(onClick = { enlarged = false }) { Text(tr(R.string.close_6c14bd)) } }
            }
        }
    }
    preview?.let { index -> row?.let { ImagePreview(it.attachments.sortedBy { a -> a.position }, index, vm) { preview = null } } }
}

@Composable fun ImagePreview(images: List<Attachment>, initial: Int, vm: StashViewModel, close: () -> Unit) {
    val pager = rememberPagerState(initialPage = initial.coerceIn(0, images.lastIndex), pageCount = { images.size })
    var zoom by remember { mutableFloatStateOf(1f) }
    var reset by remember { mutableIntStateOf(0) }
    LaunchedEffect(pager.currentPage) { zoom = 1f; reset++ }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        CompositionLocalProvider(LocalGlassDark provides true) {
        GlassScene(rememberGlassScene(), false) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
            val density = LocalDensity.current
            val width = with(density) { maxWidth.toPx() }; val height = with(density) { maxHeight.toPx() }
            HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = zoom == 1f) { index ->
                var scale by remember(reset, zoom) { mutableFloatStateOf(zoom) }
                var offset by remember(reset) { mutableStateOf(Offset.Zero) }
                LaunchedEffect(scale, width, height) { offset = Offset(
                    offset.x.coerceIn(-width * (scale - 1) / 2, width * (scale - 1) / 2),
                    offset.y.coerceIn(-height * (scale - 1) / 2, height * (scale - 1) / 2)) }
                val transform = rememberTransformableState { factor, pan, _ ->
                    scale = (scale * factor).coerceIn(1f, 5f)
                    offset = if(scale == 1f) Offset.Zero else Offset(
                        (offset.x + pan.x).coerceIn(-width * (scale - 1) / 2, width * (scale - 1) / 2),
                        (offset.y + pan.y).coerceIn(-height * (scale - 1) / 2, height * (scale - 1) / 2))
                    zoom = scale
                }
                var failed by remember { mutableStateOf(false) }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    AsyncImage(model = vm.repository.files.file(images[index].localPath), contentDescription = tr(R.string.full_screen_image_pinch_to_zoom_03e68e, index+1), modifier = Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y).transformable(transform), contentScale = androidx.compose.ui.layout.ContentScale.Fit, onError = { failed = true })
                    if(failed) Text(tr(R.string.this_image_is_missing_or_cannot_be_displayed_18968f), color = Color.White)
                }
            }
            GlassPortal(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(70.dp + WindowInsets.statusBars.asPaddingValues().calculateTopPadding())) {
            GlassPanel(Modifier.fillMaxSize(), strong = true) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${pager.currentPage+1} / ${images.size}", color = Color.White, modifier = Modifier.weight(1f))
                GlassIconButton(onClick = { zoom = (zoom - .5f).coerceAtLeast(1f) }) { Icon(Icons.Outlined.ZoomOut, tr(R.string.zoom_out_96c9ec), tint = Color.White) }
                GlassIconButton(onClick = { zoom = (zoom + .5f).coerceAtMost(5f) }) { Icon(Icons.Outlined.ZoomIn, tr(R.string.zoom_in_44253e), tint = Color.White) }
                GlassIconButton(onClick = { zoom = 1f; reset++ }) { Icon(Icons.Outlined.CenterFocusStrong, tr(R.string.reset_zoom_607baa), tint = Color.White) }
                GlassIconButton(onClick = close) { Icon(Icons.Outlined.Close, tr(R.string.close_preview_bf7630), tint = Color.White) }
            }
            } }
            Text(tr(R.string.pinch_to_zoom_swipe_between_images_when_fully_zoomed_750dc7), color = Color.White, modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = .72f)).navigationBarsPadding().padding(20.dp))
        }
    }
    } }
}
