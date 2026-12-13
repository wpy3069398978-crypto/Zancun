package com.stash.app.ui

import com.stash.app.i18n.tr
import com.stash.app.R

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stash.app.StashViewModel
import com.stash.app.data.*

@Composable fun StorageScreen(vm: StashViewModel, back: () -> Unit, browse: (String, String) -> Unit, export: () -> Unit) {
    val usage by vm.storage.collectAsStateWithLifecycle()
    val error by vm.storageError.collectAsStateWithLifecycle()
    val checking by vm.storageChecking.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.checkStorage(true) }
    val colors = listOf(MaterialTheme.colorScheme.onSurface, NormalColor, MaterialTheme.colorScheme.outline, ExpiredColor, SoonColor, MaterialTheme.colorScheme.surfaceVariant)
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = {
        AppBar(tr(R.string.storage_89266e), back) { GlassIconButton(onClick = { vm.checkStorage(true) }, enabled = !checking) { Icon(Icons.Outlined.Refresh, tr(R.string.refresh_storage_totals_6188ce)) } }
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).readingWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).testTag("storage-list"), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                Text(tr(R.string.on_device_storage_06727e), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(usage?.let { sizeLabel(it.total) } ?: tr(R.string.measuring_a1778d), style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(vertical = 10.dp))
                Text(tr(R.string.text_1_gb_1_000_000_000_bytes_excludes_the_app_package_an_34abec), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if(checking) item { GlassProgressIndicator(Modifier.fillMaxWidth()) }
            error?.let { message -> item { Text(message, color = ExpiredColor); GlassTextButton(onClick = { vm.checkStorage(true) }) { Text(tr(R.string.measure_again_25e15d)) } } }
            usage?.let { snapshot ->
                item {
                    Canvas(Modifier.fillMaxWidth().height(12.dp)) {
                        var x = 0f
                        StorageCategory.entries.forEachIndexed { index, category ->
                            val width = if(snapshot.total > 0) size.width * (snapshot.bytes.getValue(category).toDouble() / snapshot.total).toFloat() else 0f
                            drawRect(colors[index], Offset(x, 0f), Size(width, size.height)); x += width
                        }
                    }
                }
                item { GlassPanel(shape = StashDesign.cardShape) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    StorageCategory.entries.forEachIndexed { index, category -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Canvas(Modifier.size(8.dp)) { drawCircle(colors[index]) }
                        Spacer(Modifier.width(10.dp)); Text(category.label, Modifier.weight(1f)); Text(sizeLabel(snapshot.bytes.getValue(category)), style = MaterialTheme.typography.labelLarge)
                    } }
                } } }
                item { Text(tr(R.string.based_on_actual_file_sizes_counted_once_shared_image_06bb1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            item { GlassPanel(shape = StashDesign.cardShape) { Column {
                SettingRow(tr(R.string.clear_unused_cache_830bac), tr(R.string.keep_all_saved_images_and_drafts_696483), !busy) { vm.cleanCache {} }
                SettingRow(tr(R.string.view_expired_items_b53e9c), tr(R.string.expiry_changes_status_only_it_does_not_delete_items_f49b68)) { browse(Storage.ACTIVE, "EXPIRED") }
                SettingRow(tr(R.string.manage_archive_7d7b00), tr(R.string.review_content_you_may_no_longer_need_684656)) { browse(Storage.ARCHIVED, "ALL") }
                SettingRow(tr(R.string.manage_trash_84f3d1), tr(R.string.restore_items_or_confirm_permanent_deletion_a4c8be)) { browse(Storage.TRASHED, "ALL") }
                SettingRow(tr(R.string.export_a_backup_103592), tr(R.string.save_to_a_trusted_location_outside_the_app_331e33), !busy, export)
            } } }
        }
    }
}

@Composable fun CleanupRuleDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    GlassAlertDialog(onDismissRequest = onDismiss, title = { Text(tr(R.string.automatic_trash_cleanup_06879e)) },
        text = { Text(tr(R.string.trash_items_are_permanently_deleted_365_days_after_r_d8b81a), Modifier) },
        confirmButton = { GlassTextButton(onClick = onConfirm) { Text(tr(R.string.agree_and_enable_c5c9ce)) } },
        dismissButton = { GlassTextButton(onClick = onDismiss) { Text(tr(R.string.not_now_2dc8b3)) } })
}
