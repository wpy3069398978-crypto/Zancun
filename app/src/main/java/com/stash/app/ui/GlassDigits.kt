package com.stash.app.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight

@Composable fun GlassRollingNumber(value: Int, color: Color) {
    val style = MaterialTheme.typography.headlineSmall.copy(fontSize = DesignTokens.statSize, fontWeight = FontWeight.Bold)
    if(!LocalGlassMotion.current) { Text(value.toString(), style = style, color = color); return }
    Row(Modifier.clearAndSetSemantics { text = AnnotatedString(value.toString()) }) {
        value.toString().forEachIndexed { index, digit -> key(index) {
            AnimatedContent(digit, modifier = Modifier.clipToBounds(), transitionSpec = {
                slideInVertically(tween(180)) { it } togetherWith slideOutVertically(tween(180)) { -it }
            }, label = "storage-count-digit") { character -> Text(character.toString(), style = style, color = color) }
        } }
    }
}
