package com.stash.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val Light = lightColorScheme(primary = Color(0xFF222222), onPrimary = Color.White,
    background = Color(0xFFF7F7F8), onBackground = Color(0xFF18181B), surface = Color.White,
    onSurface = Color(0xFF18181B), onSurfaceVariant = Color(0xFF71717A), surfaceVariant = Color(0xFFF0F0F2),
    outlineVariant = Color(0xFFE8E8EB), outline = Color(0xFFA1A1AA), secondary = Color(0xFF71717A), onSecondary = Color.White,
    surfaceContainer = Color.White, surfaceContainerLow = Color(0xFFF7F7F8), surfaceContainerHigh = Color.White, surfaceContainerHighest = Color(0xFFF0F0F2),
    secondaryContainer = Color(0xFFE9E9EB), onSecondaryContainer = Color(0xFF18181B))
private val Dark = darkColorScheme(primary = Color(0xFFF5F5F5), onPrimary = Color(0xFF18181B),
    background = Color(0xFF121212), onBackground = Color(0xFFF5F5F5), surface = Color(0xFF1E1E20),
    onSurface = Color(0xFFF5F5F5), onSurfaceVariant = Color(0xFFA1A1AA), surfaceVariant = Color(0xFF29292C),
    outlineVariant = Color(0xFF303034), outline = Color(0xFF71717A), secondary = Color(0xFFA1A1AA), onSecondary = Color(0xFF18181B),
    surfaceContainer = Color(0xFF1E1E20), surfaceContainerLow = Color(0xFF18181B), surfaceContainerHigh = Color(0xFF1E1E20), surfaceContainerHighest = Color(0xFF29292C),
    secondaryContainer = Color(0xFF353538), onSecondaryContainer = Color(0xFFF5F5F5))

@Composable fun StashTheme(theme: String, content: @Composable () -> Unit) {
    val dark = theme == "dark" || (theme == "system" && isSystemInDarkTheme())
    MaterialTheme(colorScheme = if(dark) Dark else Light, typography = Typography(
        headlineLarge = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp),
        headlineSmall = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 26.sp),
        bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
        labelSmall = TextStyle(fontSize = 12.sp)
    ), content = content)
}
