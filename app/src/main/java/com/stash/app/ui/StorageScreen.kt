package com.stash.app.ui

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
        AppBar("存储空间", back) { GlassIconButton(onClick = { vm.checkStorage(true) }, enabled = !checking) { Icon(Icons.Outlined.Refresh, "刷新存储统计") } }
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).testTag("storage-list"), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                Text("本机占用", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(usage?.let { sizeLabel(it.total) } ?: "正在统计…", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(vertical = 10.dp))
                Text("1GB = 1,000,000,000 字节 · 不含安装包及应用外备份", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if(checking) item { GlassProgressIndicator(Modifier.fillMaxWidth()) }
            error?.let { message -> item { Text(message, color = ExpiredColor); GlassTextButton(onClick = { vm.checkStorage(true) }) { Text("重新统计") } } }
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
                item { Text("按实际文件去重统计。共享附件优先计入暂存、归档、草稿，再计入回收站；正文及草稿文字保存在数据库中，统一计入数据库开销。删除信息不一定立即缩小数据库文件。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            item { GlassPanel(shape = StashDesign.cardShape) { Column {
                SettingRow("清理无用缓存", "保留所有已保存附件和草稿", !busy) { vm.cleanCache {} }
                SettingRow("查看已到期信息", "到期仅改变状态，不会自动删除") { browse(Storage.ACTIVE, "EXPIRED") }
                SettingRow("管理归档信息", "检查以后可能不再需要的内容") { browse(Storage.ARCHIVED, "ALL") }
                SettingRow("管理回收站", "恢复或确认永久删除") { browse(Storage.TRASHED, "ALL") }
                SettingRow("导出数据备份", "保存到应用外的可信位置", !busy, export)
            } } }
        }
    }
}

@Composable fun CleanupRuleDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    GlassAlertDialog(onDismissRequest = onDismiss, title = { Text("回收站自动清理") },
        text = { Text("回收站中的信息将在删除365天后自动永久清除。暂存和归档内容不受影响。\n\n开启后，已有回收站内容至少再保留30天；导入备份中的回收站内容也有30天保护期。你可以随时在设置中关闭。", Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { GlassTextButton(onClick = onConfirm) { Text("同意并开启") } },
        dismissButton = { GlassTextButton(onClick = onDismiss) { Text("暂不开启") } })
}
