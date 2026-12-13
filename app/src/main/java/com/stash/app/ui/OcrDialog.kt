package com.stash.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stash.app.R
import com.stash.app.StashViewModel
import com.stash.app.data.SmartExtract
import com.stash.app.i18n.tr

@Composable
fun OcrDialog(vm: StashViewModel) {
    val state by vm.ocr.collectAsStateWithLifecycle()
    val result = state ?: return
    val draft by vm.editor.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var text by remember(result.result) { mutableStateOf(result.result.orEmpty()) }
    var fields by remember(result.result) { mutableStateOf(result.fields.mapIndexed { index, field -> index to field }) }
    var replace by remember(result.result) { mutableStateOf(false) }
    var editing by remember(result.result) { mutableStateOf<Int?>(null) }
    var editedValue by remember(editing) { mutableStateOf(fields.firstOrNull { it.first == editing }?.second?.value.orEmpty()) }
    val dismiss = { if (!busy) vm.cancelOcr() }

    GlassAlertDialog(
        onDismissRequest = dismiss,
        title = { Text(tr(if (result.running) R.string.recognizing_text_e4a747 else R.string.recognition_result_569255)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    result.running -> {
                        GlassProgressIndicator()
                        Text(tr(R.string.processing_on_this_device_6284d4, result.part, result.parts))
                    }
                    result.error != null -> Text(result.error.orEmpty(), color = ExpiredColor)
                    else -> {
                        if (fields.isNotEmpty()) {
                            Text(tr(R.string.key_information), style = MaterialTheme.typography.titleMedium)
                            Text(tr(R.string.review_recognized_text), style = MaterialTheme.typography.bodySmall)
                        } else Text(tr(R.string.no_key_information), style = MaterialTheme.typography.bodySmall)
                        fields.forEach { (key, field) -> key(key) {
                            val label = fieldLabel(field.type)
                            val remove = { if (!busy) fields = fields.filterNot { it.first == key } }
                            val swipeState = rememberSwipeToDismissBoxState()
                            SwipeToDismissBox(
                                state = swipeState, enableDismissFromStartToEnd = false, gesturesEnabled = !busy,
                                modifier = Modifier.testTag("ocr-field-row-$key"),
                                onDismiss = { direction -> if (direction == SwipeToDismissBoxValue.EndToStart) remove() },
                                backgroundContent = {
                                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 16.dp),
                                        contentAlignment = Alignment.CenterEnd) { Icon(Icons.Outlined.DeleteOutline, null) }
                                }
                            ) {
                                Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f).clickable(enabled = !busy,
                                        onClickLabel = tr(R.string.edit_recognized_field, label), onClick = { editing = key }).padding(8.dp)) {
                                        Text(label, style = MaterialTheme.typography.labelMedium)
                                        Text(field.value, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium)
                                    }
                                    GlassIconButton(onClick = remove, modifier = Modifier.size(48.dp)) {
                                        Icon(Icons.Outlined.Close, tr(R.string.remove_recognized_field, label))
                                    }
                                }
                            }
                        } }
                        GlassTextField(text, { text = it }, Modifier.fillMaxWidth().testTag("ocr-result"),
                            enabled = !busy, minLines = 4, maxLines = 8,
                            label = { Text(tr(R.string.recognized_text_2c7d89)) })
                        if (!result.newItem && draft?.content?.isNotBlank() == true) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                GlassRadio(!replace, { if (!busy) replace = false })
                                Text(tr(R.string.append_to_existing_content_c019e2), Modifier.weight(1f))
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                GlassRadio(replace, { if (!busy) replace = true }, Modifier.testTag("ocr-replace"))
                                Text(tr(R.string.replace_existing_content_b74bd9), Modifier.weight(1f))
                            }
                        }
                        result.saveError?.let { Text(it, color = ExpiredColor) }
                    }
                }
            }
        },
        confirmButton = {
            if (!result.running && result.error == null) {
                GlassButton(onClick = { vm.saveOcr(text, fields.map { it.second }, replace) },
                    enabled = text.isNotBlank() && !busy,
                    modifier = Modifier.testTag("ocr-apply")) { Text(tr(R.string.save_item_cd53b4)) }
            }
        },
        dismissButton = {
            GlassTextButton(onClick = dismiss, enabled = !busy) {
                Text(tr(if (result.running) R.string.cancel_recognition_0e4d58 else R.string.cancel_4d0b46))
            }
        }
    )

    fields.firstOrNull { it.first == editing }?.let { (key, field) ->
        GlassAlertDialog(onDismissRequest = { editing = null },
            title = { Text(tr(R.string.edit_recognized_field, fieldLabel(field.type))) },
            text = {
                GlassTextField(editedValue, { if (it.length <= SmartExtract.MAX_VALUE_LENGTH) editedValue = it },
                    Modifier.fillMaxWidth().testTag("ocr-field-value"), singleLine = true,
                    valueFont = FontFamily.Monospace,
                    label = { Text(fieldLabel(field.type)) })
            },
            confirmButton = {
                GlassButton(onClick = {
                    fields = fields.map { if (it.first == key) key to field.copy(value = editedValue.trim()) else it }
                    editing = null
                }, enabled = editedValue.isNotBlank()) { Text(tr(R.string.ocr_keep_field_edit)) }
            },
            dismissButton = { GlassTextButton(onClick = { editing = null }) { Text(tr(R.string.cancel_4d0b46)) } })
    }
}
