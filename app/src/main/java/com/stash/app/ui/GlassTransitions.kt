@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
package com.stash.app.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier

val LocalGlassSharedScope = staticCompositionLocalOf<SharedTransitionScope?> { null }
val LocalGlassVisibility = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

@Composable fun Modifier.glassSharedPlate(id: String): Modifier {
    val shared = LocalGlassSharedScope.current ?: return this
    val visibility = LocalGlassVisibility.current ?: return this
    return with(shared) {
        this@glassSharedPlate.sharedElement(rememberSharedContentState("stash-card-$id"), visibility,
            boundsTransform = { _, _ -> tween(200) })
    }
}

@Composable fun AnimatedVisibilityScope.GlassRoute(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalGlassVisibility provides this, content = content)
}
