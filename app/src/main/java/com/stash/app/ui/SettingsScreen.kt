package com.stash.app.ui

import com.stash.app.i18n.tr
import com.stash.app.R

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stash.app.ReminderScheduler
import com.stash.app.StashViewModel
import com.stash.app.data.*
import java.text.SimpleDateFormat
import java.util.*

@Composable fun SettingsScreen(vm: StashViewModel, back: () -> Unit, initialExport: Boolean = false, storage: () -> Unit) {
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val all by vm.items.collectAsStateWithLifecycle()
    val drafts by vm.drafts.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var dialog by remember { mutableStateOf<String?>(if(initialExport) "export" else null) }
    val space by vm.storage.collectAsStateWithLifecycle()
    val maintenance by vm.maintenance.collectAsStateWithLifecycle()
    var importUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var restoreSettings by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if(!it) vm.message(tr(R.string.default_reminders_are_on_but_notifications_are_block_c1b771)) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri -> uri?.let { vm.export(it) } }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if(uri != null) { restoreSettings = false; importUri = uri } }
    LaunchedEffect(Unit) { vm.checkStorage(true) }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { AppBar(tr(R.string.settings_7debf9), back) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).readingWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).testTag("settings-list"), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if(busy) item { GlassProgressIndicator(Modifier.fillMaxWidth()); Text(tr(R.string.processing_local_data_a5e69d), Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            item { SectionLabel(tr(R.string.general_1a0fdc)) }
            item {
                GlassPanel(shape = StashDesign.cardShape) { Column {
                    SettingRow(tr(R.string.language_b11ed8), when(androidx.appcompat.app.AppCompatDelegate.getApplicationLocales().toLanguageTags().substringBefore(',')) { "zh" -> tr(R.string.language_native_zh); "en" -> tr(R.string.language_native_en); else -> tr(R.string.follow_system_f4bbd9) }, enabled = !busy) { dialog = "language" }
                    SettingRow(tr(R.string.default_expiry_35cf25), durationLabel(prefs.defaultDuration), enabled = !busy) { dialog = "duration" }
                    SettingRow(tr(R.string.sort_within_groups_dd5412), when(prefs.sort) { "created" -> tr(R.string.created_newest_first_4f35bd); "updated" -> tr(R.string.updated_newest_first_8ddc48); else -> tr(R.string.expiry_soonest_first_5af9a8) }, enabled = !busy) { dialog = "sort" }
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(tr(R.string.remind_by_default_10bcbe), style = MaterialTheme.typography.bodyLarge); Text(tr(R.string.applies_only_to_new_items_existing_reminders_stay_un_e27d76), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        GlassSwitch(prefs.defaultReminder, enabled = !busy, onCheckedChange = { enabled ->
                            vm.preferences(prefs.copy(defaultReminder = enabled))
                            if(enabled && Build.VERSION.SDK_INT >= 33 && !ReminderScheduler.permitted(context)) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        })
                    }
                    SettingRow(tr(R.string.system_notifications_b7575d), if(ReminderScheduler.permitted(context)) tr(R.string.allowed_3dec7f) else tr(R.string.blocked_open_system_settings_6f6263)) { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(tr(R.string.show_titles_in_notifications_d254b3), style = MaterialTheme.typography.bodyLarge); Text(tr(R.string.hidden_by_default_content_is_never_shown_821c50), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        GlassSwitch(prefs.showNotificationTitle, enabled = !busy, onCheckedChange = { vm.preferences(prefs.copy(showNotificationTitle = it)) })
                    }
                } }
            }
            item { SectionLabel(tr(R.string.appearance_09b58a)) }
            item { GlassPanel(shape = StashDesign.cardShape) { Column {
                listOf("system" to tr(R.string.follow_system_f4bbd9), "light" to tr(R.string.light_a17555), "dark" to tr(R.string.dark_750642)).forEach { (key, label) ->
                    GlassPanel(flat = true, onClick = { if(!busy) vm.preferences(prefs.copy(theme = key)) }) { Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) { Text(label, Modifier.weight(1f)); GlassRadio(selected = prefs.theme == key, onClick = { if(!busy) vm.preferences(prefs.copy(theme = key)) }) } }
                }
            } } }
            item { SectionLabel(tr(R.string.data_d97701)) }
            item { GlassPanel(shape = StashDesign.cardShape) { Column {
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    listOf(Storage.ACTIVE to tr(R.string.stash_c4755b), Storage.ARCHIVED to tr(R.string.archive_ddfde7), Storage.TRASHED to tr(R.string.trash_64ea87)).forEach { (status, label) -> Column { Text(all.count { it.item.status == status }.toString(), style = MaterialTheme.typography.headlineSmall); Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) } }
                }
                SettingRow(tr(R.string.storage_89266e), tr(R.string.drafts_09254c, space?.let { sizeLabel(it.total) } ?: tr(R.string.measuring_a1778d), drafts.size), click = storage)
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(tr(R.string.automatic_trash_cleanup_06879e), style = MaterialTheme.typography.bodyLarge)
                        Text(if(!maintenance.confirmed) tr(R.string.approval_needed_delete_after_365_days_c85fcc) else if(maintenance.enabled) tr(R.string.on_keep_for_365_days_older_items_are_protected_53d180) else tr(R.string.off_delete_manually_only_74cbf4), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    GlassSwitch(maintenance.confirmed && maintenance.enabled, modifier = Modifier.testTag("auto-cleanup-switch"), enabled = !busy, onCheckedChange = { if(it) dialog = "cleanup" else vm.autoCleanup(false) })
                }
                SettingRow(tr(R.string.clear_unused_cache_830bac), tr(R.string.keep_all_items_images_and_unfinished_drafts_f88b85), enabled = !busy) { vm.cleanCache {} }
                SettingRow(tr(R.string.export_local_backup_69e899), tr(R.string.zip_all_items_images_drafts_and_preferences_14063b), enabled = !busy) { dialog = "export" }
                SettingRow(tr(R.string.import_local_backup_573c8c), tr(R.string.merge_safely_without_replacing_existing_content_30d1dd), enabled = !busy) { importer.launch(arrayOf("*/*")) }
            } } }
            item { SectionLabel(tr(R.string.about_6d749a)) }
            item { GlassPanel(shape = StashDesign.cardShape) { Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Outlined.Inventory2, null, Modifier.size(32.dp))
                Text(tr(R.string.stash_e64d08), style = MaterialTheme.typography.titleMedium)
                Text(tr(R.string.version_label, context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()), color = MaterialTheme.colorScheme.onSurfaceVariant)
                GlassTextButton(onClick = { dialog = "font" }) { Text(tr(R.string.open_font_license_noto_sans_sc_901383)) }
                Text(tr(R.string.save_for_now_clear_when_ready_f29c84))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(tr(R.string.no_account_ads_or_cloud_service_content_and_text_rec_54f311), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(tr(R.string.notification_permission_is_used_only_for_local_remin_a447b3), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(tr(R.string.uninstalling_deletes_local_data_export_a_backup_firs_5bc839), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } } }
        }
    }
    if(dialog == "language") GlassAlertDialog(onDismissRequest = { dialog = null }, title = { Text(tr(R.string.language_b11ed8)) }, text = { Column {
        listOf("" to tr(R.string.follow_system_f4bbd9), "zh" to tr(R.string.language_native_zh), "en" to tr(R.string.language_native_en)).forEach { (tag, label) ->
            GlassTextButton(onClick = { dialog = null; androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags(tag)) }) { Text(label) }
        }
        Text(tr(R.string.language_is_a_device_setting_importing_a_backup_does_f4c5f9), style = MaterialTheme.typography.bodySmall)
    } }, confirmButton = { GlassTextButton(onClick = { dialog = null }) { Text(tr(R.string.cancel_4d0b46)) } })
    if(dialog == "font") GlassAlertDialog(onDismissRequest = { dialog = null }, title = { Text(tr(R.string.font_license_title)) },
        text = { val license = remember { context.resources.openRawResource(com.stash.app.R.raw.noto_sans_sc_ofl).bufferedReader().use { it.readText() } }
            Text(license, Modifier) },
        confirmButton = { GlassTextButton(onClick = { dialog = null }) { Text(tr(R.string.close_6c14bd)) } })
    if(dialog == "cleanup") CleanupRuleDialog(onDismiss = { dialog = null }, onConfirm = { vm.autoCleanup(true); dialog = null })
    if(dialog == "duration") ExpiryDialog(tr(R.string.default_expiry_35cf25), default = prefs.defaultDuration, allowCustom = false, onDismiss = { dialog = null }) { duration, custom ->
        if(custom != null) vm.message(tr(R.string.choose_a_relative_duration_or_keep_forever_for_the_d_bcbbf5)) else { vm.preferences(prefs.copy(defaultDuration = duration)); dialog = null }
    }
    if(dialog == "sort") GlassAlertDialog(onDismissRequest = { dialog = null }, title = { Text(tr(R.string.sort_within_groups_dd5412)) }, text = { Column {
        listOf("expiry" to tr(R.string.expiry_soonest_first_5af9a8), "created" to tr(R.string.created_newest_first_4f35bd), "updated" to tr(R.string.updated_newest_first_8ddc48)).forEach { (key, label) -> GlassTextButton(onClick = { vm.preferences(prefs.copy(sort = key)); dialog = null }) { Text(label + if(key == prefs.sort) tr(R.string.selected_97408d) else "") } }
        Text(tr(R.string.the_order_of_home_groups_stays_unchanged_b28931), color = MaterialTheme.colorScheme.onSurfaceVariant)
    } }, confirmButton = { GlassTextButton(onClick = { dialog = null }) { Text(tr(R.string.cancel_4d0b46)) } })
    if(dialog == "export") GlassAlertDialog(onDismissRequest = { dialog = null }, title = { Text(tr(R.string.export_an_unencrypted_backup_75b8df)) },
        text = { Text(tr(R.string.the_backup_contains_all_items_trash_drafts_and_image_49250b)) },
        confirmButton = { GlassTextButton(onClick = { dialog = null; exporter.launch(tr(R.string.stash_backup_zip_49fbdd, SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT).format(Date()))) }) { Text(tr(R.string.choose_save_location_aadf72)) } },
        dismissButton = { GlassTextButton(onClick = { dialog = null }) { Text(tr(R.string.cancel_4d0b46)) } })
    importUri?.let { uri -> GlassAlertDialog(onDismissRequest = { importUri = null }, title = { Text(tr(R.string.merge_backup_4c328b)) }, text = { Column {
        Text(tr(R.string.existing_content_is_preserved_identical_content_is_s_7f8893))
        Row(verticalAlignment = Alignment.CenterVertically) { GlassCheckbox(restoreSettings, { restoreSettings = it }); Text(tr(R.string.also_restore_preferences_77e3ff)) }
    } }, confirmButton = { GlassTextButton(onClick = { vm.import(uri, restoreSettings); importUri = null }) { Text(tr(R.string.start_import_3d0488)) } }, dismissButton = { GlassTextButton(onClick = { importUri = null }) { Text(tr(R.string.cancel_4d0b46)) } }) }
}

@Composable private fun SectionLabel(text: String) { Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 10.dp, start = 4.dp)) }
@Composable fun SettingRow(title: String, subtitle: String, enabled: Boolean = true, click: (() -> Unit)? = null) {
    val body: @Composable () -> Unit = { Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.bodyLarge); Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp)) }
        if(click != null) Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    } }
    if(click == null) body() else GlassPanel(onClick = click, enabled = enabled, flat = true, content = body)
}
