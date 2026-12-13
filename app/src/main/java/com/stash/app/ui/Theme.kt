package com.stash.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import com.stash.app.R

object StashDesign {
    val pagePadding = DesignTokens.pagePadding
    val cardRadius = DesignTokens.cardRadius
    val cardShape = RoundedCornerShape(cardRadius)
    fun innerShape(padding: Dp) = RoundedCornerShape((cardRadius - padding).coerceAtLeast(0.dp))
}

private val LightInk = Color(0xFF292C28)
private val DarkInk = Color(0xFFF2F0E9)
private val Light = lightColorScheme(
    primary = LightInk, onPrimary = Color.White, background = Color.Transparent, onBackground = LightInk,
    surface = Color(0x40FFFFFF), onSurface = LightInk, onSurfaceVariant = Color(0xFF575B53),
    surfaceVariant = Color(0x307CCCB7), outlineVariant = Color(0x70FFFFFF), outline = Color(0xFF64818A),
    secondary = Color(0xFF346C70), onSecondary = Color.White, secondaryContainer = Color(0x5570CBB2), onSecondaryContainer = LightInk,
    surfaceContainer = Color(0x40FFFFFF), surfaceContainerLow = Color(0x20FFFFFF), surfaceContainerHigh = Color(0x60FFFFFF), surfaceContainerHighest = Color(0x70FFFFFF),
    error = Color(0xFF982C35), errorContainer = Color(0x55FFBEAC), onErrorContainer = Color(0xFF752730))
private val Dark = darkColorScheme(
    primary = DarkInk, onPrimary = Color(0xFF102A35), background = Color.Transparent, onBackground = DarkInk,
    surface = Color(0x4033322D), onSurface = DarkInk, onSurfaceVariant = Color(0xFFCBC9C0),
    surfaceVariant = Color(0x40428C82), outlineVariant = Color(0x60C5E5E4), outline = Color(0xFF8EB5BD),
    secondary = Color(0xFF91CDC5), onSecondary = Color(0xFF102A35), secondaryContainer = Color(0x60428C82), onSecondaryContainer = DarkInk,
    surfaceContainer = Color(0x4033322D), surfaceContainerLow = Color(0x20254859), surfaceContainerHigh = Color(0x60254859), surfaceContainerHighest = Color(0x70254859),
    error = Color(0xFFFFBCB7), errorContainer = Color(0x604A3035), onErrorContainer = Color(0xFFFFD9D4))

@OptIn(ExperimentalTextApi::class)
@Composable fun StashTheme(theme: String, content: @Composable () -> Unit) {
    val dark = theme == "dark" || (theme == "system" && isSystemInDarkTheme())
    val font = remember { FontFamily(
        Font(R.font.noto_sans_sc, weight = FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
        Font(R.font.noto_sans_sc, weight = FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
        Font(R.font.noto_sans_sc, weight = FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
        Font(R.font.noto_sans_sc, weight = FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700)))) }
    val base = Typography()
    fun TextStyle.face() = copy(fontFamily = font, fontFeatureSettings = "tnum")
    val type = base.copy(
        displayLarge = base.displayLarge.face(), displayMedium = base.displayMedium.face(), displaySmall = base.displaySmall.face(),
        headlineLarge = TextStyle(fontFamily = font, fontSize = 32.sp, lineHeight = 43.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-.5).sp),
        headlineMedium = base.headlineMedium.face(), headlineSmall = TextStyle(fontFamily = font, fontSize = 23.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
        titleLarge = base.titleLarge.face(), titleMedium = TextStyle(fontFamily = font, fontSize = DesignTokens.titleSize, lineHeight = 25.sp, fontWeight = FontWeight.Medium), titleSmall = base.titleSmall.face(),
        bodyLarge = TextStyle(fontFamily = font, fontSize = 16.sp, lineHeight = 26.sp), bodyMedium = TextStyle(fontFamily = font, fontSize = DesignTokens.bodySize, lineHeight = 23.sp), bodySmall = base.bodySmall.face(),
        labelLarge = base.labelLarge.face(), labelMedium = base.labelMedium.face(), labelSmall = TextStyle(fontFamily = font, fontSize = DesignTokens.metadataSize, lineHeight = 19.sp, fontFeatureSettings = "tnum"))
    val scheme = (if(dark) Dark else Light).let { it.copy(tertiary = it.secondary, onTertiary = it.onSecondary,
        tertiaryContainer = it.secondaryContainer, onTertiaryContainer = it.onSecondaryContainer, surfaceTint = Color.Transparent) }
    CompositionLocalProvider(LocalGlassDark provides dark) {
        MaterialTheme(colorScheme = scheme, typography = type,
            shapes = Shapes(small = RoundedCornerShape(14.dp), medium = RoundedCornerShape(22.dp), large = StashDesign.cardShape, extraLarge = RoundedCornerShape(32.dp)), content = content)
    }
}
