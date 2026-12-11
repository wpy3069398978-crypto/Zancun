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
    val pagePadding = 20.dp
    val cardRadius = 28.dp
    val cardShape = RoundedCornerShape(cardRadius)
    fun innerShape(padding: Dp) = RoundedCornerShape((cardRadius - padding).coerceAtLeast(0.dp))
}

private val LightInk = Color(0xFF183B48)
private val DarkInk = Color(0xFFEDF8F7)
private val Light = lightColorScheme(
    primary = LightInk, onPrimary = Color.White, background = Color.Transparent, onBackground = LightInk,
    surface = Color(0x40FFFFFF), onSurface = LightInk, onSurfaceVariant = Color(0xFF2B424C),
    surfaceVariant = Color(0x307CCCB7), outlineVariant = Color(0x70FFFFFF), outline = Color(0xFF64818A),
    secondary = Color(0xFF346C70), onSecondary = Color.White, secondaryContainer = Color(0x5570CBB2), onSecondaryContainer = LightInk,
    surfaceContainer = Color(0x40FFFFFF), surfaceContainerLow = Color(0x20FFFFFF), surfaceContainerHigh = Color(0x60FFFFFF), surfaceContainerHighest = Color(0x70FFFFFF),
    error = Color(0xFF982C35), errorContainer = Color(0x55FFBEAC), onErrorContainer = Color(0xFF752730))
private val Dark = darkColorScheme(
    primary = DarkInk, onPrimary = Color(0xFF102A35), background = Color.Transparent, onBackground = DarkInk,
    surface = Color(0x40254859), onSurface = DarkInk, onSurfaceVariant = Color(0xFFD0E0E2),
    surfaceVariant = Color(0x40428C82), outlineVariant = Color(0x60C5E5E4), outline = Color(0xFF8EB5BD),
    secondary = Color(0xFF91CDC5), onSecondary = Color(0xFF102A35), secondaryContainer = Color(0x60428C82), onSecondaryContainer = DarkInk,
    surfaceContainer = Color(0x40254859), surfaceContainerLow = Color(0x20254859), surfaceContainerHigh = Color(0x60254859), surfaceContainerHighest = Color(0x70254859),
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
        titleLarge = base.titleLarge.face(), titleMedium = TextStyle(fontFamily = font, fontSize = 17.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold), titleSmall = base.titleSmall.face(),
        bodyLarge = TextStyle(fontFamily = font, fontSize = 16.sp, lineHeight = 26.sp), bodyMedium = TextStyle(fontFamily = font, fontSize = 14.sp, lineHeight = 23.sp), bodySmall = base.bodySmall.face(),
        labelLarge = base.labelLarge.face(), labelMedium = base.labelMedium.face(), labelSmall = TextStyle(fontFamily = font, fontSize = 12.sp, lineHeight = 19.sp, fontFeatureSettings = "tnum"))
    val scheme = (if(dark) Dark else Light).let { it.copy(tertiary = it.secondary, onTertiary = it.onSecondary,
        tertiaryContainer = it.secondaryContainer, onTertiaryContainer = it.onSecondaryContainer, surfaceTint = Color.Transparent) }
    CompositionLocalProvider(LocalGlassDark provides dark) {
        MaterialTheme(colorScheme = scheme, typography = type,
            shapes = Shapes(small = RoundedCornerShape(14.dp), medium = RoundedCornerShape(22.dp), large = StashDesign.cardShape, extraLarge = RoundedCornerShape(32.dp)), content = content)
    }
}
