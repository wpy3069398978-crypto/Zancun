@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.stash.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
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
    val results by produceState(emptyList<ItemWithAttachments>(), all, query, scope) {
        value = withContext(Dispatchers.Default) { val q = query.trim(); all.filter { it.item.status != Storage.TRASHED && (scope == "ALL" || it.item.status == scope) && (q.isEmpty() || it.item.title.contains(q, true) || it.item.content.contains(q, true)) } }
    }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { AppBar("搜索", back) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { GlassTextField(query, { query = it }, placeholder = { Text("搜索标题、正文、链接或图片说明") }, singleLine = true, modifier = Modifier.fillMaxWidth(), leadingIcon = { Icon(Icons.Outlined.Search, null) }, trailingIcon = { if(query.isNotEmpty()) GlassIconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, "清除搜索内容") } }) }
            item { FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(Storage.ACTIVE to "暂存", Storage.ARCHIVED to "归档", "ALL" to "全部").forEach { (key, label) -> GlassChip(selected = scope == key, onClick = { scope = key }, label = { Text(label) }) } } }
            if(results.isEmpty()) item { EmptyState("没有找到相关暂存。", "试试其他关键词或搜索范围。") }
            if(selection.isNotEmpty()) item { FlowRow {
                GlassTextButton(onClick = { selection = emptySet() }) { Text("取消选择 · ${selection.size}") }
                GlassTextButton(onClick = { vm.change(selection, "archive"); selection = emptySet() }) { Text("归档") }
                GlassTextButton(onClick = { vm.change(selection, "trash"); selection = emptySet() }) { Text("移至回收站", color = ExpiredColor) }
            } }
            items(results, key = { it.item.id }) { row -> StashCard(row, now, vm, selected = row.item.id in selection, selecting = selection.isNotEmpty(),
                onClick = { if(selection.isEmpty()) detail(row.item.id) else selection = if(row.item.id in selection) selection - row.item.id else selection + row.item.id },
                onLongClick = { selection = selection + row.item.id }, restore = { restore = row.item.id }, delete = { delete = row.item.id }) }
        }
    }
    restore?.let { id -> ExpiryDialog("恢复至暂存", default = prefs.defaultDuration, onDismiss = { restore = null }) { d, c -> vm.expiry(listOf(id), d, c, true); restore = null } }
    delete?.let { id -> PermanentDeleteDialog(1, { delete = null }) { vm.deleteForever(listOf(id)); delete = null } }
}

@Composable fun DraftsScreen(vm: StashViewModel, back: () -> Unit) {
    val drafts by vm.drafts.collectAsStateWithLifecycle()
    var discard by remember { mutableStateOf<String?>(null) }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { AppBar("未完成草稿", back) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Text("草稿仅保存在本机，不计入暂存数量，也不会触发提醒。", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if(drafts.isEmpty()) item { EmptyState("没有未完成的草稿。", "被打断的编辑会保留在这里。") }
            items(drafts, key = { it.id }) { draft -> GlassPanel(onClick = { vm.openDraft(draft.id) }, shape = StashDesign.cardShape) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(draft.title.ifBlank { draft.content.lineSequence().firstOrNull()?.take(40).orEmpty().ifBlank { "暂存图片" } }, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                        Text("${if(draft.editingItemId != null) "编辑草稿" else "新建草稿"} · ${dateLabel(draft.updatedAt)}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 8.dp))
                    }
                    GlassIconButton(onClick = { discard = draft.id }) { Icon(Icons.Outlined.DeleteOutline, "放弃草稿") }
                }
            } }
        }
    }
    discard?.let { id -> GlassAlertDialog(onDismissRequest = { discard = null }, title = { Text("放弃这份草稿？") }, text = { Text("尚未保存的内容会被移除，已保存的原记录不受影响。") }, confirmButton = { GlassTextButton(onClick = { vm.dropDraft(id); discard = null }) { Text("放弃草稿", color = ExpiredColor) } }, dismissButton = { GlassTextButton(onClick = { discard = null }) { Text("取消") } }) }
}
