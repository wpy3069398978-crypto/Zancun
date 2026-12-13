package com.stash.app.ui

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal object DesignTokens {
    val cardRadius = 20.dp
    val dialogRadius = 28.dp
    val pagePadding = 16.dp
    val cardSpacing = 12.dp
    val cardPadding = 12.dp
    val rowSpacing = 8.dp
    val touchTarget = 48.dp
    val emptyIcon = 64.dp
    val dueMarkerWidth = 3.dp
    val titleSize = 16.sp
    val bodySize = 14.sp
    val metadataSize = 12.sp
    val statSize = 28.sp
    val entranceOffset = 12.dp
    const val PRESS = .98f
    const val DISABLED = .38f
    const val TRANSITION_MS = 200
    const val SHEET_ENTER_MS = 240
    const val SHEET_EXIT_MS = 180
    const val STAGGER_MS = 40
    const val PARTIAL_SWIPE = .25f
    const val FULL_SWIPE = .50f
    const val COPY_CHECK_MS = 1_500L
    fun <T> springSpec(): SpringSpec<T> = spring(.56f, 600f)
    fun soon(dark: Boolean) = if (dark) Color(0xFFE6BC73) else Color(0xFF75500F)
    fun expiredSurface(dark: Boolean) = if (dark) Color(0x663D3C38) else Color(0x668F918B)
    fun copied(dark: Boolean) = if (dark) Color(0xFFA6E7B7) else Color(0xFF27623B)
}
