@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.stash.app.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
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
    onClick: (() -> Unit)? = null, strong: Boolean = false, flat: Boolean = false,
    deepenOnPress: Boolean = false, content: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val motion = LocalGlassMotion.current
    val scale by animateFloatAsState(if (pressed && enabled && motion) DesignTokens.PRESS else 1f,
        if (motion) DesignTokens.springSpec() else snap(), label = "glass-press")
    val scene = LocalGlassScene.current
    var center by remember { mutableStateOf(Offset.Zero) }
    val click = if(onClick != null) Modifier.clickable(source, indication = ripple(), enabled = enabled, role = Role.Button) {
        scene?.lastTouch = center; onClick()
    } else Modifier
    val material = if(flat) Modifier else Modifier.glassMaterial(shape, color, strong = strong)
    val target = if (onClick != null) Modifier.sizeIn(minWidth = DesignTokens.touchTarget, minHeight = DesignTokens.touchTarget) else Modifier
    Box(modifier.then(target).onGloballyPositioned { center = it.positionOnScreen() - (scene?.origin ?: Offset.Zero) + Offset(it.size.width / 2f, it.size.height / 2f) }
        .graphicsLayer { scaleX = scale; scaleY = scale; alpha = if(enabled) 1f else DesignTokens.DISABLED }
        .then(material).then(if(border != null) Modifier.border(border, shape) else Modifier).clip(shape)
        .then(if (deepenOnPress && pressed && enabled) Modifier.background(Color.Black.copy(alpha = .08f)) else Modifier).then(click),
        contentAlignment = Alignment.Center) {
        CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
    }
}

@Composable private fun GlassButtonBody(onClick: () -> Unit, modifier: Modifier, enabled: Boolean, primary: Boolean,
    shape: Shape, contentPadding: PaddingValues, content: @Composable RowScope.() -> Unit) {
    GlassPanel(modifier.defaultMinSize(minHeight = DesignTokens.touchTarget), shape = shape, enabled = enabled, onClick = onClick,
        deepenOnPress = primary,
        color = if(primary) GlassMint.copy(alpha = .22f) else Color.Unspecified) {
        ProvideTextStyle(MaterialTheme.typography.labelLarge) {
            Row(Modifier.padding(contentPadding), horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically, content = content)
        }
    }
}
@Composable fun GlassButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    shape: Shape = CircleShape, contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    content: @Composable RowScope.() -> Unit) = GlassButtonBody(onClick, modifier, enabled, true, shape, contentPadding, content)

@Composable fun GlassOutlineButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    shape: Shape = CircleShape, border: BorderStroke? = null, content: @Composable RowScope.() -> Unit) =
    GlassButtonBody(onClick, modifier, enabled, false, shape, PaddingValues(horizontal = 16.dp, vertical = 12.dp), content)

@Composable fun GlassTextButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    GlassPanel(modifier.defaultMinSize(minHeight = DesignTokens.touchTarget), shape = CircleShape, onClick = onClick, enabled = enabled, flat = true) {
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
    val haptics = rememberStashHaptics()
    Switch(checked = checked, enabled = enabled, modifier = modifier.sizeIn(minHeight = DesignTokens.touchTarget)
        .graphicsLayer { alpha = if (enabled) 1f else DesignTokens.DISABLED },
        onCheckedChange = { haptics.light(); onCheckedChange(it) },
        colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.secondary,
            checkedThumbColor = MaterialTheme.colorScheme.onSecondary, uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant))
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
    shape: Shape = RoundedCornerShape(22.dp), keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    valueFont: androidx.compose.ui.text.font.FontFamily? = null, keyboardActions: KeyboardActions = KeyboardActions.Default) {
    val ink = MaterialTheme.colorScheme.onSurface
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focusTint by animateFloatAsState(if (focused) .08f else 0f,
        if (LocalGlassMotion.current) tween(120) else snap(), label = "input-focus")
    val requester = remember { BringIntoViewRequester() }
    val ime = WindowInsets.ime.getBottom(LocalDensity.current)
    LaunchedEffect(focused, ime) {
        if(focused) { kotlinx.coroutines.delay(220);requester.bringIntoView() }
    }
    BasicTextField(value, onValueChange, enabled = enabled, singleLine = singleLine, minLines = minLines, maxLines = maxLines,
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions, interactionSource = interaction, textStyle = MaterialTheme.typography.bodyLarge.let {
            if (valueFont == null) it.copy(color = ink) else it.copy(color = ink, fontFamily = valueFont)
        },
        cursorBrush = SolidColor(ink), modifier = modifier.bringIntoViewRequester(requester).glassMaterial(shape)
            .background(Color.Black.copy(alpha = focusTint), shape).padding(17.dp),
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
    title: (@Composable () -> Unit)? = null, text: (@Composable () -> Unit)? = null, bottomSheet: Boolean = false) {
    Dialog(onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        val motion = LocalGlassMotion.current
        SideEffect { (view.parent as? DialogWindowProvider)?.window?.let { window ->
            window.attributes = window.attributes.apply { dimAmount = .14f }
            window.setWindowAnimations(when {
                !motion -> 0
                bottomSheet -> com.stash.app.R.style.GlassSheetAnimation
                else -> com.stash.app.R.style.GlassDialogAnimation
            })
        } }
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.ime)).padding(DesignTokens.cardPadding),
            contentAlignment = if (bottomSheet) Alignment.BottomCenter else Alignment.Center) {
            val available = maxHeight
            CompositionLocalProvider(LocalGlassLive provides true) {
                GlassPanel(modifier.widthIn(max = 420.dp).fillMaxWidth().heightIn(max = available), strong = true, shape = RoundedCornerShape(DesignTokens.dialogRadius)) {
                    Column(Modifier.heightIn(max = available).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        icon?.let { Box(Modifier.align(Alignment.CenterHorizontally)) { it() } }
                        title?.let { ProvideTextStyle(MaterialTheme.typography.headlineSmall) { it() } }
                        if(text != null) Box(Modifier.heightIn(max = (available * .60f).coerceAtLeast(48.dp)).verticalScroll(rememberScrollState())) { ProvideTextStyle(MaterialTheme.typography.bodyMedium) { text() } }
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalArrangement = Arrangement.spacedBy(6.dp)) { dismissButton?.invoke(); confirmButton() }
                    }
                }
            }
        }
    }
}

private class GlassMenuPosition(val left: Int, val top: Int, val right: Int, val bottom: Int, val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = (anchorBounds.right - popupContentSize.width).coerceIn(left, (windowSize.width - popupContentSize.width - right).coerceAtLeast(left))
        val proposed = if(anchorBounds.bottom + popupContentSize.height + gap <= windowSize.height - bottom) anchorBounds.bottom + gap else anchorBounds.top - popupContentSize.height - gap
        return IntOffset(x, proposed.coerceIn(top, (windowSize.height - popupContentSize.height - bottom).coerceAtLeast(top)))
    }
}

@Composable fun GlassMenu(expanded: Boolean, onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val motion = LocalGlassMotion.current
    val transition = updateTransition(expanded, label = "glass-menu")
    val alpha by transition.animateFloat(transitionSpec = { if(motion) tween(140) else snap() }, label = "menu-opacity") { if(it) 1f else 0f }
    val scale by transition.animateFloat(transitionSpec = { if(motion) tween(160) else snap() }, label = "menu-scale") { if(it) 1f else .96f }
    val density = LocalDensity.current
    val insets = WindowInsets.safeDrawing
    val direction = LocalLayoutDirection.current
    val position = GlassMenuPosition(insets.getLeft(density, direction) + with(density) { 12.dp.roundToPx() }, insets.getTop(density) + with(density) { 8.dp.roundToPx() }, insets.getRight(density, direction) + with(density) { 12.dp.roundToPx() }, insets.getBottom(density) + with(density) { 8.dp.roundToPx() }, with(density) { 6.dp.roundToPx() })
    val maxWidth = (LocalConfiguration.current.screenWidthDp.dp - with(density) { (position.left + position.right).toDp() }).coerceAtLeast(80.dp)
    if(transition.currentState || transition.targetState) Popup(popupPositionProvider = position, onDismissRequest = onDismissRequest, properties = PopupProperties(focusable = expanded)) {
        CompositionLocalProvider(LocalGlassLive provides true) {
            GlassPanel(Modifier.widthIn(max = maxWidth).width(280.dp).graphicsLayer { this.alpha = alpha; scaleX = scale; scaleY = scale }, shape = RoundedCornerShape(24.dp), strong = true) {
                Column(Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * .70f).dp).verticalScroll(rememberScrollState()).padding(8.dp), content = content)
            }
        }
    }
}

@Composable fun GlassMenuItem(text: @Composable () -> Unit, onClick: () -> Unit) {
    GlassPanel(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), onClick = onClick, flat = true) {
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp), contentAlignment = Alignment.CenterStart) { text() }
    }
}
