package com.stash.app.ui

import com.stash.app.i18n.tr
import com.stash.app.R

import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.*
import com.stash.app.data.Storage
import kotlin.math.*

@Composable fun GlassDock(tab: String, onSelect: (String) -> Unit) {
    val options = listOf(Triple(Storage.ACTIVE, tr(R.string.stash_c4755b), Icons.Outlined.Inventory2), Triple(Storage.ARCHIVED, tr(R.string.archive_ddfde7), Icons.Outlined.Archive), Triple(Storage.TRASHED, tr(R.string.trash_64ea87), Icons.Outlined.DeleteOutline))
    val index = options.indexOfFirst { it.first == tab }.coerceAtLeast(0)
    val motion = LocalGlassMotion.current
    val animatedPosition by animateFloatAsState(index.toFloat(), if(motion) spring(.56f, 600f) else snap(), label = "droplet-position")
    val position = if (motion) animatedPosition else index.toFloat()
    val stretch = (1f + abs(index - position) * .22f).coerceAtMost(1.30f)
    var previous by remember { mutableIntStateOf(index) }
    var departure by remember { mutableIntStateOf(index) }
    LaunchedEffect(index) { departure = previous; previous = index }
    val scene = LocalGlassScene.current
    val haptics = rememberStashHaptics()
    val height = 76.dp + (LocalDensity.current.fontScale - 1f).coerceAtLeast(0f) * 34.dp
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    GlassPortal(Modifier.fillMaxWidth().height(height + bottom + 18.dp)) {
        Box(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = bottom + 12.dp)) {
            GlassPanel(Modifier.fillMaxSize(), shape = RoundedCornerShape(29.dp), strong = false) {
                BoxWithConstraints(Modifier.fillMaxSize().padding(6.dp)) {
                    val slot = maxWidth / 3
                    Canvas(Modifier.fillMaxSize()) {
                        val from = (departure + .5f) * slot.toPx()
                        val to = (position + .5f) * slot.toPx()
                        val separation = abs(to - from)
                        val limit = 64.dp.toPx()
                        if(motion && separation > 1f && separation < limit) {
                            val thickness = 8.dp.toPx() * (1 - separation / limit)
                            val middle = (from + to) / 2
                            val y = size.height / 2
                            val bridge = Path().apply {
                                moveTo(from, y - thickness)
                                cubicTo(middle,y - thickness*.14f,middle,y - thickness*.14f,to,y - thickness)
                                lineTo(to,y + thickness)
                                cubicTo(middle,y + thickness*.14f,middle,y + thickness*.14f,from,y + thickness)
                                close()
                            }
                            drawPath(bridge, GlassMint.copy(alpha = .25f))
                            drawCircle(GlassMint.copy(alpha = .22f), thickness, Offset(from,y))
                        }
                    }
                    GlassPanel(Modifier.offset { IntOffset((slot.toPx() * position).roundToInt(), 0) }.width(slot).fillMaxHeight()
                        .graphicsLayer { scaleX = stretch; scaleY = 1f / sqrt(stretch) }, shape = RoundedCornerShape(23.dp), color = GlassMint.copy(alpha = .24f)) {}
                    Row(Modifier.fillMaxSize()) {
                        options.forEachIndexed { i, (key, label, icon) ->
                            val magnify = 1 + .055f * (1 - abs(position - i).coerceIn(0f, 1f))
                            Column(Modifier.weight(1f).fillMaxHeight().onGloballyPositioned {
                                scene?.destinations?.set(key, it.positionOnScreen() - scene.origin + Offset(it.size.width / 2f, it.size.height / 2f))
                            }.selectable(tab == key, interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Tab, onClick = {
                                haptics.light(); onSelect(key)
                            }).graphicsLayer { scaleX = magnify; scaleY = magnify }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                Icon(icon, label, Modifier.size(23.dp), tint = if(tab == key) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(label, style = MaterialTheme.typography.labelSmall, color = if(tab == key) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
