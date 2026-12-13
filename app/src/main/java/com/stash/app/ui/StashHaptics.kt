package com.stash.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

/** Compose forwards these two legacy feedback types on API 26 and newer, honoring system settings. */
internal class StashHaptics(private val feedback: HapticFeedback) {
    fun light() = feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    fun destructive() = feedback.performHapticFeedback(HapticFeedbackType.LongPress)
}

@Composable
internal fun rememberStashHaptics(): StashHaptics {
    val feedback = LocalHapticFeedback.current
    return remember(feedback) { StashHaptics(feedback) }
}
