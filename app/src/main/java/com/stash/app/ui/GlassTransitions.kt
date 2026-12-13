@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
package com.stash.app.ui

import com.stash.app.i18n.tr
import com.stash.app.R

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay

val LocalGlassSharedScope = staticCompositionLocalOf<SharedTransitionScope?> { null }
val LocalGlassVisibility = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

@Composable fun Modifier.glassSharedPlate(id: String): Modifier {
    if(!LocalGlassMotion.current) return this
    val shared = LocalGlassSharedScope.current ?: return this
    val visibility = LocalGlassVisibility.current ?: return this
    return with(shared) {
        this@glassSharedPlate.sharedElement(rememberSharedContentState("stash-card-${id}"), visibility,
            boundsTransform = { _, _ -> tween(DesignTokens.TRANSITION_MS) })
    }
}

@Composable
internal fun Modifier.firstCardEntry(rank: Int?): Modifier {
    if (rank == null || !LocalGlassMotion.current) return this
    var ready by remember(rank) { mutableStateOf(false) }
    LaunchedEffect(rank) {
        delay((rank * DesignTokens.STAGGER_MS).toLong())
        ready = true
    }
    val progress by animateFloatAsState(if (ready) 1f else 0f, tween(DesignTokens.TRANSITION_MS), label = "first-card-entry")
    return graphicsLayer { alpha = progress; translationY = (1f - progress) * DesignTokens.entranceOffset.toPx() }
}

@Composable fun AnimatedVisibilityScope.GlassRoute(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalGlassVisibility provides this, content = content)
}
