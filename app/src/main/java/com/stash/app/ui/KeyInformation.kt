package com.stash.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.stash.app.R
import com.stash.app.data.FieldType
import com.stash.app.data.StoredField
import com.stash.app.i18n.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal fun fieldLabel(type: FieldType): String = tr(when (type) {
    FieldType.PICKUP_CODE -> R.string.field_pickup
    FieldType.VERIFY_CODE -> R.string.field_verification
    FieldType.ORDER_NO -> R.string.field_order
    FieldType.PHONE -> R.string.field_phone
    FieldType.DATE_TIME -> R.string.field_date_time
    FieldType.LINK -> R.string.field_link
    FieldType.AMOUNT -> R.string.field_amount
    FieldType.OTHER -> R.string.field_other
    FieldType.PICKUP_POINT -> R.string.field_pickup_point
    FieldType.TASK -> R.string.field_task
})

internal fun String.withoutRepeatedTitle(title: String): String {
    val first = lineSequence().firstOrNull().orEmpty()
    fun compareLabel(value: String) = value.filterNot { it.isWhitespace() || it == ':' || it == '：' }
    val line = compareLabel(first)
    return if (line.isNotEmpty() && line == compareLabel(title)) drop(first.length).trimStart('\r', '\n') else this
}

@Stable
internal class KeyCopyFeedback(
    private val context: Context,
    private val scope: CoroutineScope,
    private val haptics: StashHaptics
) {
    var copied by mutableStateOf(false)
        private set
    val shake = Animatable(0f)
    private var feedback: Job? = null

    fun copy(text: String, label: String, motion: Boolean) {
        val success = text.isNotBlank() && runCatching {
            val clipboard = checkNotNull(context.getSystemService(ClipboardManager::class.java))
            val clip = ClipData.newPlainText(label, text)
            clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
            clipboard.setPrimaryClip(clip)
        }.isSuccess
        feedback?.cancel()
        copied = success
        if (success) haptics.light()
        feedback = scope.launch {
            shake.snapTo(0f)
            if (success) {
                delay(DesignTokens.COPY_CHECK_MS)
                copied = false
            } else if (motion) {
                shake.animateTo(0f, keyframes {
                    durationMillis = 210
                    -4f at 35
                    4f at 80
                    -3f at 125
                    3f at 170
                })
            }
        }
    }
}

@Composable
private fun rememberKeyCopy(): KeyCopyFeedback {
    val context = LocalContext.current
    val haptics = rememberStashHaptics()
    val scope = rememberCoroutineScope()
    return remember(context, scope, haptics) { KeyCopyFeedback(context, scope, haptics) }
}

@Composable
private fun Modifier.copyFeedback(feedback: KeyCopyFeedback, label: String): Modifier {
    val copied = tr(R.string.field_copied, label)
    return graphicsLayer { translationX = feedback.shake.value.dp.toPx() }
        .semantics { if (feedback.copied) stateDescription = copied }
}

@Composable
private fun CopyIndicator(copied: Boolean, label: String) {
    val success = DesignTokens.copied(LocalGlassDark.current)
    Icon(if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
        tr(R.string.field_copy, label), modifier = Modifier.size(20.dp),
        tint = if (copied) success else androidx.compose.material3.LocalContentColor.current)
}

@Composable
internal fun KeyFieldSummary(field: StoredField, query: String = "", onCopy: () -> Unit) {
    val feedback = rememberKeyCopy()
    val motion = LocalGlassMotion.current
    val label = fieldLabel(field.type)
    val highlight = SpanStyle(background = MaterialTheme.colorScheme.tertiaryContainer,
        color = MaterialTheme.colorScheme.onTertiaryContainer)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(buildAnnotatedString {
            append(label)
            append(" · ")
            withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) {
                val start = length
                append(field.value)
                if (query.isNotEmpty()) {
                    var match = field.value.indexOf(query, ignoreCase = true)
                    while (match >= 0) {
                        addStyle(highlight, start + match, start + match + query.length)
                        match = field.value.indexOf(query, match + query.length, ignoreCase = true)
                    }
                }
            }
        }, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        GlassIconButton(onClick = {
            onCopy()
            feedback.copy(field.value, label, motion)
        }, modifier = Modifier.size(DesignTokens.touchTarget).testTag("card-copy-key").copyFeedback(feedback, label)) {
            CopyIndicator(feedback.copied, label)
        }
    }
}

@Composable
internal fun KeyInformationCard(fields: List<StoredField>) {
    val motion = LocalGlassMotion.current
    val allCopy = rememberKeyCopy()
    var sources by rememberSaveable { mutableStateOf(false) }
    GlassPanel(shape = StashDesign.cardShape) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr(R.string.key_information), style = MaterialTheme.typography.titleMedium)
            fields.forEach { field ->
                val label = fieldLabel(field.type)
                val feedback = rememberKeyCopy()
                val copy = { feedback.copy(field.value, label, motion) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val fontScale = LocalDensity.current.fontScale
                    BoxWithConstraints(Modifier.weight(1f).clickable(onClickLabel = tr(R.string.field_copy, label), onClick = copy)) {
                        if (maxWidth >= 218.dp * fontScale) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(label, modifier = Modifier.weight(.38f), style = MaterialTheme.typography.labelMedium)
                                KeyFieldValue(field.value, Modifier.weight(.62f))
                            }
                        } else {
                            Column {
                                Text(label, style = MaterialTheme.typography.labelMedium)
                                KeyFieldValue(field.value)
                            }
                        }
                    }
                    GlassIconButton(onClick = copy, modifier = Modifier.size(DesignTokens.touchTarget).testTag("detail-copy-key").copyFeedback(feedback, label)) {
                        CopyIndicator(feedback.copied, label)
                    }
                }
            }
            GlassTextButton(onClick = { sources = !sources }) {
                Text(tr(if (sources) R.string.hide_source else if (fields.any { it.fromImage }) R.string.ocr_field_source else R.string.text_field_source))
            }
            if (sources) fields.filter { it.sourceText.isNotEmpty() }.forEach {
                Text(tr(R.string.field_labeled_value, fieldLabel(it.type), it.sourceText),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    GlassOutlineButton(onClick = {
        val value = fields.joinToString("\n") { tr(R.string.field_labeled_value, fieldLabel(it.type), it.value) }
        allCopy.copy(value, tr(R.string.key_information), motion)
    }, modifier = Modifier.fillMaxWidth().copyFeedback(allCopy, tr(R.string.key_information))) {
        if (allCopy.copied) {
            CopyIndicator(true, tr(R.string.key_information))
            Spacer(Modifier.width(DesignTokens.rowSpacing))
        }
        Text(tr(R.string.copy_all_fields))
    }
}

@Composable
private fun KeyFieldValue(value: String, modifier: Modifier = Modifier) {
    Text(value, modifier = modifier.testTag("detail-key-value"),
        fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.headlineSmall)
}
