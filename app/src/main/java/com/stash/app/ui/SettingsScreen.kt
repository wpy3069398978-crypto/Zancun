package com.stash.app.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stash.app.ReminderScheduler
import com.stash.app.StashViewModel
import com.stash.app.data.*
import java.text.SimpleDateFormat
import java.util.*

@Composable fun SettingsScreen(vm: StashViewModel, back: () -> Unit) {
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val all by vm.items.collectAsStateWithLifecycle()
    val drafts by vm.drafts.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var dialog by remember { mutableStateOf<String?>(null) }
    var space by remember { mutableLongStateOf(0) }
    var spaceRevision by remember { mutableIntStateOf(0) }
    var importUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var restoreSettings by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if(!it) vm.message("默认提醒已开启，但系统通知未允许；保存不受影响") }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri -> uri?.let { vm.export(it) } }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if(uri != null) { restoreSettings = false; importUri = uri } }
    LaunchedEffect(all, drafts, spaceRevision) { space = vm.repository.storageBytes() }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { AppBar("设置", back) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if(busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("正在处理本地数据…", Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            item { SectionLabel("通用") }
            item {
                Surface(shape = RoundedCornerShape(16.dp)) { Column {
                    SettingRow("默认有效期", durationLabel(prefs.defaultDuration), enabled = !busy) { dialog = "duration" }
                    SettingRow("组内默认排序", when(prefs.sort) { "created" -> "创建时间 · 新到旧"; "updated" -> "修改时间 · 新到旧"; else -> "到期时间 · 近到远" }, enabled = !busy) { dialog = "sort" }
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text("新建时默认提醒", style = MaterialTheme.typography.bodyLarge); Text("只影响新建信息，已有提醒保持不变", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Switch(prefs.defaultReminder, enabled = !busy, onCheckedChange = { enabled ->
                            vm.preferences(prefs.copy(defaultReminder = enabled))
                            if(enabled && Build.VERSION.SDK_INT >= 33 && !ReminderScheduler.permitted(context)) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        })
                    }
                    SettingRow("系统通知", if(ReminderScheduler.permitted(context)) "已允许" else "未允许，点击前往系统设置") { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text("通知中显示标题", style = MaterialTheme.typography.bodyLarge); Text("默认隐藏；正文始终不显示", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Switch(prefs.showNotificationTitle, enabled = !busy, onCheckedChange = { vm.preferences(prefs.copy(showNotificationTitle = it)) })
                    }
                } }
            }
            item { SectionLabel("外观") }
            item { Surface(shape = RoundedCornerShape(16.dp)) { Column {
                listOf("system" to "跟随系统", "light" to "浅色模式", "dark" to "深色模式").forEach { (key, label) ->
                    Surface(onClick = { if(!busy) vm.preferences(prefs.copy(theme = key)) }) { Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) { Text(label, Modifier.weight(1f)); RadioButton(selected = prefs.theme == key, onClick = { if(!busy) vm.preferences(prefs.copy(theme = key)) }) } }
                }
            } } }
            item { SectionLabel("数据管理") }
            item { Surface(shape = RoundedCornerShape(16.dp)) { Column {
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    listOf(Storage.ACTIVE to "暂存", Storage.ARCHIVED to "归档", Storage.TRASHED to "回收站").forEach { (status, label) -> Column { Text(all.count { it.item.status == status }.toString(), style = MaterialTheme.typography.headlineSmall); Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) } }
                }
                SettingRow("应用数据", "${sizeLabel(space)} · 草稿${drafts.size}份", false)
                SettingRow("清理无用缓存", "保留所有信息、图片与未完成草稿", enabled = !busy) { vm.cleanCache { spaceRevision++ } }
                SettingRow("导出本地备份", "ZIP：全部信息、图片、草稿和设置", enabled = !busy) { dialog = "export" }
                SettingRow("导入本地备份", "安全合并，不覆盖已有内容", enabled = !busy) { importer.launch(arrayOf("*/*")) }
            } } }
            item { SectionLabel("关于应用") }
            item { Surface(shape = RoundedCornerShape(16.dp)) { Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Outlined.Inventory2, null, Modifier.size(32.dp))
                Text("暂存 Stash", style = MaterialTheme.typography.titleMedium)
                Text("Version 1.0.0", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("暂时保存，及时清理。")
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text("无需账号，没有广告、统计和云端服务。内容保存在本机，应用不申请网络权限，不后台读取剪贴板或相册。系统自动备份已关闭。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("通知权限仅用于你主动开启的本地到期提醒，系统省电策略可能导致延迟。到期不会自动删除信息，回收站不会自动清空。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("卸载应用会删除本地数据，请自行导出备份。普通ZIP备份未加密，应保存在可信位置。永久删除不等于专业安全擦除。", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } } }
        }
    }
    if(dialog == "duration") ExpiryDialog("默认有效期", default = prefs.defaultDuration, allowCustom = false, onDismiss = { dialog = null }) { duration, custom ->
        if(custom != null) vm.message("默认有效期请选择相对时长或永久保留") else { vm.preferences(prefs.copy(defaultDuration = duration)); dialog = null }
    }
    if(dialog == "sort") AlertDialog(onDismissRequest = { dialog = null }, title = { Text("组内默认排序") }, text = { Column {
        listOf("expiry" to "到期时间 · 近到远", "created" to "创建时间 · 新到旧", "updated" to "修改时间 · 新到旧").forEach { (key, label) -> TextButton(onClick = { vm.preferences(prefs.copy(sort = key)); dialog = null }) { Text(label + if(key == prefs.sort) " ✓" else "") } }
        Text("首页分组顺序保持不变。", color = MaterialTheme.colorScheme.onSurfaceVariant)
    } }, confirmButton = { TextButton(onClick = { dialog = null }) { Text("取消") } })
    if(dialog == "export") AlertDialog(onDismissRequest = { dialog = null }, title = { Text("导出未加密备份") },
        text = { Text("备份含全部信息、回收站、草稿和图片。拿到文件的人可以读取内容，请选择可信的保存位置。") },
        confirmButton = { TextButton(onClick = { dialog = null; exporter.launch("暂存备份-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.CHINA).format(Date())}.zip") }) { Text("选择保存位置") } },
        dismissButton = { TextButton(onClick = { dialog = null }) { Text("取消") } })
    importUri?.let { uri -> AlertDialog(onDismissRequest = { importUri = null }, title = { Text("合并导入备份") }, text = { Column {
        Text("不清空、不覆盖现有信息。相同内容跳过，冲突内容另存；验证失败不会覆盖原有数据。")
        Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(restoreSettings, { restoreSettings = it }); Text("同时恢复偏好设置") }
    } }, confirmButton = { TextButton(onClick = { vm.import(uri, restoreSettings); importUri = null }) { Text("开始导入") } }, dismissButton = { TextButton(onClick = { importUri = null }) { Text("取消") } }) }
}

@Composable private fun SectionLabel(text: String) { Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 10.dp, start = 4.dp)) }
@Composable private fun SettingRow(title: String, subtitle: String, enabled: Boolean = true, click: (() -> Unit)? = null) {
    val body: @Composable () -> Unit = { Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.bodyLarge); Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp)) }
        if(click != null) Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    } }
    if(click == null) body() else Surface(onClick = { if(enabled) click() }, content = body)
}
