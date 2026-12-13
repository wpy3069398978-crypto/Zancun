package com.stash.app.ui

import com.stash.app.i18n.tr
import com.stash.app.R

import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.*
import kotlin.math.roundToInt

class SwipeCoordinator {
    var openId by mutableStateOf<String?>(null)
    var stage by mutableIntStateOf(0)
    fun close() { openId = null; stage = 0 }
    fun consumeTap(): Boolean = (openId != null).also { if(it) close() }
}
val LocalSwipeCoordinator = staticCompositionLocalOf { SwipeCoordinator() }
data class TrailingAction(val title: String, val icon: ImageVector, val destructive: Boolean = false, val run: () -> Unit)

/** Only a reversible primary action is eligible for a full swipe or fling. */
@Composable fun TrailingActions(id: String, modifier: Modifier, enabled: Boolean, actions: List<TrailingAction>,
    primary: (() -> Unit)? = null, content: @Composable (Modifier) -> Unit) {
    val coordinator = LocalSwipeCoordinator.current
    val density = LocalDensity.current
    val motion = LocalGlassMotion.current
    val haptics = rememberStashHaptics()
    val runPrimary by rememberUpdatedState(primary)
    BoxWithConstraints(modifier.fillMaxWidth().clip(StashDesign.cardShape)) {
        val cardWidth = with(density) { maxWidth.toPx() }
        val full = cardWidth * .72f
        val partial = full / actions.size
        val thresholdOne = cardWidth * DesignTokens.PARTIAL_SWIPE
        val thresholdTwo = cardWidth * DesignTokens.FULL_SWIPE
        val flingSpeed = with(density) { 850.dp.toPx() }
        var dragging by remember { mutableStateOf(false) }
        var offset by remember { mutableFloatStateOf(0f) }
        val target = if(coordinator.openId == id && enabled) when(coordinator.stage) { 2 -> -full; 1 -> -partial; else -> 0f } else 0f
        val settled by animateFloatAsState(if(dragging) offset else target, if(motion && !dragging) DesignTokens.springSpec() else snap(), label = "trailing-settle")
        val x = if(dragging) offset else settled
        LaunchedEffect(enabled) { if(!enabled && coordinator.openId == id) coordinator.close() }
        val gestures = Modifier.pointerInput(id, enabled, full, partial) {
            if(enabled) {
                val tracker = VelocityTracker()
                var crossedOne = false
                var crossedTwo = false
                fun cross(distance: Float) {
                    if (!crossedOne && distance >= thresholdOne) { crossedOne = true; haptics.light() }
                    if (!crossedTwo && distance >= thresholdTwo) { crossedTwo = true; haptics.light() }
                }
                detectHorizontalDragGestures(onDragStart = {
                    offset = if(coordinator.openId == id) settled else 0f
                    crossedOne = coordinator.openId == id && coordinator.stage >= 1
                    crossedTwo = coordinator.openId == id && coordinator.stage >= 2
                    dragging = true
                    tracker.resetTracking()
                    coordinator.openId = id
                }, onHorizontalDrag = { change, amount ->
                    change.consume()
                    offset = (offset + amount).coerceIn(-full, 0f)
                    tracker.addPosition(change.uptimeMillis, androidx.compose.ui.geometry.Offset(offset, 0f))
                    cross(-offset)
                }, onDragCancel = { dragging = false; coordinator.close() }, onDragEnd = {
                    val speed = tracker.calculateVelocity().x
                    val distance = -offset
                    val fling = speed < -flingSpeed && distance >= thresholdOne * .5f &&
                        distance - speed * .12f >= thresholdTwo
                    val fullSwipe = distance >= thresholdTwo || fling
                    if (fullSwipe) cross(thresholdTwo)
                    val action = runPrimary
                    if (fullSwipe && action != null) {
                        coordinator.close()
                        action()
                    } else {
                        coordinator.stage = when {
                            fullSwipe -> 2
                            distance >= thresholdOne || (crossedOne && distance >= partial * .8f) -> 1
                            else -> 0
                        }
                        if(coordinator.stage == 0) coordinator.close()
                    }
                    dragging = false
                })
            }
        }
        Box(Modifier.fillMaxWidth().testTag("swipe-card-$id").then(gestures)) {
        if(x < -.5f) Box(Modifier.matchParentSize()) {
        Row(Modifier.align(Alignment.CenterEnd).width(with(density) { full.toDp() }).fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            actions.forEachIndexed { index, action ->
                GlassPanel(Modifier.weight(1f).fillMaxHeight().testTag("trailing-${id}-${index}"), onClick = { coordinator.close(); action.run() },
                    enabled = enabled && coordinator.openId == id && -x + with(density) { 1.dp.toPx() } >= full - partial * index,
                    color = if(action.destructive) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant) {
                    Column(Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(action.icon, null, Modifier.size(22.dp), tint = if(action.destructive) ExpiredColor else LocalContentColor.current)
                        Text(action.title, style = MaterialTheme.typography.labelSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
        }
        }
        content(Modifier.offset { IntOffset(x.roundToInt(), 0) })
        }
    }
}
