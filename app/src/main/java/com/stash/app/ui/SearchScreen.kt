@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.stash.app.ui

import com.stash.app.i18n.tr
import com.stash.app.R

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.animation.core.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stash.app.StashViewModel
import com.stash.app.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable fun SearchScreen(vm: StashViewModel, initialScope: String, back: () -> Unit, detail: (String) -> Unit) {
    val all by vm.items.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }; var scope by rememberSaveable { mutableStateOf(initialScope) }
    var restore by remember { mutableStateOf<String?>(null) }
    var delete by remember { mutableStateOf<String?>(null) }
    var selection by remember { mutableStateOf(setOf<String>()) }
    val swipes = LocalSwipeCoordinator.current
    LaunchedEffect(scope, query, selection.isNotEmpty()) { swipes.close() }
    androidx.activity.compose.BackHandler(enabled = swipes.openId != null || selection.isNotEmpty()) { swipes.close();selection = emptySet() }
    var searchReady by remember { mutableStateOf(false) }
    val searchReveal by animateFloatAsState(if(searchReady) 1f else 0f, if(LocalGlassMotion.current) tween(180) else snap(), label = "search-reveal")
    LaunchedEffect(Unit) { searchReady = true }
    val results by produceState(emptyList<ItemWithAttachments>(), all, query, scope) {
        value = withContext(Dispatchers.Default) {
            val q = query.trim()
            all.filter { row ->
                row.item.status != Storage.TRASHED && (scope == "ALL" || row.item.status == scope) &&
                    (q.isEmpty() || row.item.title.contains(q, true) || row.item.content.contains(q, true) ||
                        row.extractedFields.any { it.value.contains(q, ignoreCase = true) })
            }
        }
    }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { AppBar(tr(R.string.search_f04090), back) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).readingWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { GlassTextField(query, { query = it }, placeholder = { Text(tr(R.string.search_titles_content_links_or_image_notes_e9ba15)) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("stash-search-input").graphicsLayer { alpha = searchReveal;scaleX = .98f + .02f * searchReveal }, leadingIcon = { Icon(Icons.Outlined.Search, null) }, trailingIcon = { if(query.isNotEmpty()) GlassIconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, tr(R.string.clear_search_4c60ba)) } }) }
            item { FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(Storage.ACTIVE to tr(R.string.stash_c4755b), Storage.ARCHIVED to tr(R.string.archive_ddfde7), "ALL" to tr(R.string.all_778fc8)).forEach { (key, label) -> GlassChip(selected = scope == key, onClick = { scope = key }, label = { Text(label) }) } } }
            if(results.isEmpty()) item { EmptyState(tr(R.string.no_matching_items_262d58), tr(R.string.try_another_keyword_or_search_scope_1d2df8)) }
            if(selection.isNotEmpty()) item { FlowRow {
                GlassTextButton(onClick = { selection = emptySet() }) { Text(tr(R.string.clear_selection_ca78d5, selection.size)) }
                GlassTextButton(onClick = { vm.change(selection, "archive"); selection = emptySet() }) { Text(tr(R.string.archive_ddfde7)) }
                GlassTextButton(onClick = { vm.change(selection, "trash"); selection = emptySet() }) { Text(tr(R.string.move_to_trash_b33b92), color = ExpiredColor) }
            } }
            items(results, key = { it.item.id }) { row -> StashCard(row, now, vm, modifier = if(LocalGlassMotion.current) Modifier.animateItem() else Modifier, selected = row.item.id in selection, selecting = selection.isNotEmpty(), fieldQuery = query.trim(),
                onClick = { if(selection.isEmpty()) detail(row.item.id) else selection = if(row.item.id in selection) selection - row.item.id else selection + row.item.id },
                onLongClick = { selection = selection + row.item.id }, restore = { restore = row.item.id }, delete = { delete = row.item.id }) }
        }
    }
    restore?.let { id -> ExpiryDialog(tr(R.string.restore_to_stash_edc6e5), default = prefs.defaultDuration, onDismiss = { restore = null }) { d, c -> vm.expiry(listOf(id), d, c, true); restore = null } }
    delete?.let { id -> PermanentDeleteDialog(1, { delete = null }) { vm.deleteForever(listOf(id)); delete = null } }
}

@Composable fun DraftsScreen(vm: StashViewModel, back: () -> Unit) {
    val drafts by vm.drafts.collectAsStateWithLifecycle()
    var discard by remember { mutableStateOf<String?>(null) }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { AppBar(tr(R.string.drafts_67ca57), back) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).readingWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Text(tr(R.string.drafts_stay_on_this_device_they_do_not_count_as_save_bd8711), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if(drafts.isEmpty()) item { EmptyState(tr(R.string.no_unfinished_drafts_f4244a), tr(R.string.interrupted_edits_are_kept_here_97490d)) }
            items(drafts, key = { it.id }) { draft -> GlassPanel(modifier = if(LocalGlassMotion.current) Modifier.animateItem() else Modifier, onClick = { vm.openDraft(draft.id) }, shape = StashDesign.cardShape) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(draft.title.ifBlank { draft.content.lineSequence().firstOrNull()?.take(40).orEmpty().ifBlank { tr(R.string.saved_images_53c2d5) } }, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                        Text("${if(draft.editingItemId != null) tr(R.string.editing_draft_13bd30) else tr(R.string.new_draft_9b35b1)} · ${dateLabel(draft.updatedAt)}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 8.dp))
                    }
                    GlassIconButton(onClick = { discard = draft.id }) { Icon(Icons.Outlined.DeleteOutline, tr(R.string.discard_draft_feebf0)) }
                }
            } }
        }
    }
    discard?.let { id -> GlassAlertDialog(onDismissRequest = { discard = null }, title = { Text(tr(R.string.discard_this_draft_f5ad5d)) }, text = { Text(tr(R.string.unsaved_content_will_be_removed_the_original_saved_i_ba290f)) }, confirmButton = { GlassTextButton(onClick = { vm.dropDraft(id); discard = null }) { Text(tr(R.string.discard_draft_feebf0), color = ExpiredColor) } }, dismissButton = { GlassTextButton(onClick = { discard = null }) { Text(tr(R.string.cancel_4d0b46)) } }) }
}
