@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.stash.app.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import kotlin.math.*

@Composable fun GlassPanel(modifier: Modifier = Modifier, shape: Shape = StashDesign.cardShape,
    color: Color = Color.Unspecified, contentColor: Color = MaterialTheme.colorScheme.onSurface,
    tonalElevation: Dp = 0.dp, border: BorderStroke? = null, enabled: Boolean = true,
    onClick: (() -> Unit)? = null, strong: Boolean = false, flat: Boolean = false, content: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if(pressed) .975f else 1f, spring(.62f, 700f), label = "glass-press")
    val scene = LocalGlassScene.current
    var center by remember { mutableStateOf(Offset.Zero) }
    val click = if(onClick != null) Modifier.clickable(source, indication = null, enabled = enabled, role = Role.Button) {
        scene?.lastTouch = center; onClick()
    } else Modifier
    val material = if(flat) Modifier else Modifier.glassMaterial(shape, color, strong = strong)
    Box(modifier.onGloballyPositioned { center = it.positionOnScreen() - (scene?.origin ?: Offset.Zero) + Offset(it.size.width / 2f, it.size.height / 2f) }
        .graphicsLayer { scaleX = scale; scaleY = scale; alpha = if(enabled) 1f else .45f }
        .then(material).then(if(border != null) Modifier.border(border, shape) else Modifier).clip(shape).then(click), contentAlignment = Alignment.Center) {
        CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
    }
}

@Composable private fun GlassButtonBody(onClick: () -> Unit, modifier: Modifier, enabled: Boolean, primary: Boolean,
    shape: Shape, contentPadding: PaddingValues, content: @Composable RowScope.() -> Unit) {
    GlassPanel(modifier.defaultMinSize(minHeight = 46.dp), shape = shape, enabled = enabled, onClick = onClick,
        color = if(primary) GlassMint.copy(alpha = .22f) else Color.Unspecified) {
        ProvideTextStyle(MaterialTheme.typography.labelLarge) {
            Row(Modifier.padding(contentPadding), horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically, content = content)
        }
    }
}
@Composable fun GlassButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(22.dp), contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    content: @Composable RowScope.() -> Unit) = GlassButtonBody(onClick, modifier, enabled, true, shape, contentPadding, content)

@Composable fun GlassOutlineButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(22.dp), border: BorderStroke? = null, content: @Composable RowScope.() -> Unit) =
    GlassButtonBody(onClick, modifier, enabled, false, shape, PaddingValues(horizontal = 16.dp, vertical = 12.dp), content)

@Composable fun GlassTextButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    GlassPanel(modifier.defaultMinSize(minHeight = 44.dp), shape = RoundedCornerShape(18.dp), onClick = onClick, enabled = enabled, flat = true) {
        ProvideTextStyle(MaterialTheme.typography.labelLarge) { Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, content = content) }
    }
}

@Composable fun GlassIconButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable () -> Unit) {
    GlassPanel(modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp), shape = RoundedCornerShape(18.dp), onClick = onClick, enabled = enabled) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { content() }
    }
}

@Composable fun GlassChip(selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    label: @Composable () -> Unit, leadingIcon: (@Composable () -> Unit)? = null) {
    GlassPanel(modifier.semantics { this.selected = selected }.padding(vertical = 3.dp), shape = RoundedCornerShape(20.dp),
        color = if(selected) GlassMint.copy(alpha = .24f) else Color.Unspecified, enabled = enabled, onClick = onClick) {
        ProvideTextStyle(MaterialTheme.typography.labelLarge) { Row(Modifier.heightIn(min = 44.dp).padding(horizontal = 15.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            leadingIcon?.invoke(); label()
        } }
    }
}

@Composable fun GlassSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val p by animateFloatAsState(if(checked) 1f else 0f, spring(.5f, 550f), label = "water-switch")
    val ink = MaterialTheme.colorScheme.onSurface
    Box(modifier.size(58.dp, 48.dp).toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(54.dp, 32.dp)) {
            drawRoundRect(Brush.linearGradient(listOf(GlassSky.copy(alpha = if(checked) .55f else .13f), GlassMint.copy(alpha = if(checked) .75f else .12f))), cornerRadius = CornerRadius(size.height / 2))
            drawRoundRect(Color.White.copy(alpha = .65f), cornerRadius = CornerRadius(size.height / 2), style = Stroke(1.dp.toPx()))
            val squash = 1 + abs(p - if(checked) 1f else 0f) * .35f
            val center = Offset(16.dp.toPx() + p * 22.dp.toPx(), size.height / 2)
            drawOval(Color.White.copy(alpha = if(enabled) .92f else .45f), center - Offset(12.dp.toPx() * squash, 12.dp.toPx() / sqrt(squash)), Size(24.dp.toPx() * squash, 24.dp.toPx() / sqrt(squash)))
            drawCircle(ink.copy(alpha = .20f), 2.dp.toPx(), center)
        }
    }
}

@Composable fun GlassCheckbox(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val ink = MaterialTheme.colorScheme.onSurface
    Box(modifier.size(48.dp).then(if(onCheckedChange != null) Modifier.toggleable(checked, interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = enabled, role = Role.Checkbox, onValueChange = onCheckedChange) else Modifier), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(24.dp)) {
            drawRoundRect(if(checked) GlassMint.copy(alpha = .5f) else Color.White.copy(alpha = .15f), cornerRadius = CornerRadius(7.dp.toPx()))
            drawRoundRect(Color.White.copy(alpha = .8f), cornerRadius = CornerRadius(7.dp.toPx()), style = Stroke(1.dp.toPx()))
            if(checked) drawPath(Path().apply { moveTo(size.width * .23f, size.height * .50f); lineTo(size.width * .43f, size.height * .70f); lineTo(size.width * .79f, size.height * .30f) }, ink, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable fun GlassRadio(selected: Boolean, onClick: (() -> Unit)?, modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface
    Box(modifier.size(48.dp).then(if(onClick != null) Modifier.selectable(selected, interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.RadioButton, onClick = onClick) else Modifier), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(23.dp)) {
            drawCircle(Color.White.copy(alpha = .35f)); drawCircle(ink.copy(alpha = .35f), style = Stroke(1.dp.toPx()))
            if(selected) { drawCircle(GlassMint, size.minDimension * .31f); drawCircle(ink, size.minDimension * .16f) }
        }
    }
}

@Composable fun GlassTextField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    label: (@Composable () -> Unit)? = null, placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null, trailingIcon: (@Composable () -> Unit)? = null,
    singleLine: Boolean = false, minLines: Int = 1, maxLines: Int = if(singleLine) 1 else Int.MAX_VALUE,
    shape: Shape = RoundedCornerShape(22.dp), keyboardOptions: KeyboardOptions = KeyboardOptions.Default) {
    val ink = MaterialTheme.colorScheme.onSurface
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    BasicTextField(value, onValueChange, enabled = enabled, singleLine = singleLine, minLines = minLines, maxLines = maxLines,
        keyboardOptions = keyboardOptions, interactionSource = interaction, textStyle = MaterialTheme.typography.bodyLarge.copy(color = ink),
        cursorBrush = SolidColor(ink), modifier = modifier.glassMaterial(shape, if(focused) GlassSky.copy(alpha = .09f) else Color.Unspecified).padding(17.dp),
        decorationBox = { inner -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if(label != null) ProvideTextStyle(MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)) { label() }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                leadingIcon?.invoke()
                Box(Modifier.weight(1f)) {
                    if(value.isEmpty() && placeholder != null) ProvideTextStyle(MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)) { placeholder() }
                    inner()
                }
                trailingIcon?.invoke()
            }
        } })
}

@Composable fun GlassAlertDialog(onDismissRequest: () -> Unit, confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier, dismissButton: (@Composable () -> Unit)? = null, icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null, text: (@Composable () -> Unit)? = null) {
    Dialog(onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val view = LocalView.current
        SideEffect { (view.parent as? DialogWindowProvider)?.window?.let { window -> window.attributes = window.attributes.apply { dimAmount = .12f } } }
        CompositionLocalProvider(LocalGlassLive provides true) {
            GlassPanel(modifier.padding(24.dp).widthIn(max = 420.dp).fillMaxWidth(), strong = true, shape = RoundedCornerShape(30.dp)) {
                Column(Modifier.padding(23.dp).heightIn(max = (LocalConfiguration.current.screenHeightDp.dp - 120.dp).coerceAtLeast(240.dp)), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    icon?.let { Box(Modifier.align(Alignment.CenterHorizontally)) { it() } }
                    title?.let { ProvideTextStyle(MaterialTheme.typography.headlineSmall) { it() } }
                    if(text != null) Box(Modifier.weight(1f, fill = false)) { ProvideTextStyle(MaterialTheme.typography.bodyMedium) { text() } }
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalArrangement = Arrangement.spacedBy(6.dp)) { dismissButton?.invoke(); confirmButton() }
                }
            }
        }
    }
}

private object GlassMenuPosition : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = (anchorBounds.right - popupContentSize.width).coerceIn(12, (windowSize.width - popupContentSize.width - 12).coerceAtLeast(12))
        val proposed = if(anchorBounds.bottom + popupContentSize.height + 12 <= windowSize.height) anchorBounds.bottom + 8 else anchorBounds.top - popupContentSize.height - 8
        return IntOffset(x, proposed.coerceIn(12, (windowSize.height - popupContentSize.height - 12).coerceAtLeast(12)))
    }
}

@Composable fun GlassMenu(expanded: Boolean, onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    if(expanded) Popup(popupPositionProvider = GlassMenuPosition, onDismissRequest = onDismissRequest, properties = PopupProperties(focusable = true)) {
        CompositionLocalProvider(LocalGlassLive provides true) {
            GlassPanel(Modifier.width(244.dp), shape = RoundedCornerShape(24.dp), strong = true) {
                Column(Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * .75f).dp).verticalScroll(rememberScrollState()).padding(8.dp), content = content)
            }
        }
    }
}

@Composable fun GlassMenuItem(text: @Composable () -> Unit, onClick: () -> Unit) {
    GlassPanel(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), onClick = onClick, flat = true) {
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp), contentAlignment = Alignment.CenterStart) { text() }
    }
}
