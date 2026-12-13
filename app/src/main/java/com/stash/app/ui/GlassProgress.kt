package com.stash.app.ui

import com.stash.app.i18n.tr
import com.stash.app.R

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import kotlin.math.*

@Composable private fun glassProgressPhase(): State<Float> {
    if(!LocalGlassMotion.current) return remember { mutableFloatStateOf(.5f) }
    return rememberInfiniteTransition(label = "local-work").animateFloat(0f,1f,infiniteRepeatable(tween(1200,easing = LinearEasing)), label = "prism-progress")
}

@Composable fun GlassBusyIndicator(modifier: Modifier = Modifier.size(32.dp), strokeWidth: Dp = 2.dp) {
    val phase = glassProgressPhase()
    val ink = MaterialTheme.colorScheme.onSurface
    Canvas(modifier.semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate; contentDescription = tr(R.string.processing_656aa6) }) {
        val center = Offset(size.width/2,size.height/2)
        val radius = size.minDimension * .40f
        val points = (0..2).map { i ->
            val angle = (-PI/2 + i*2*PI/3 + sin(phase.value*2*PI)*.12).toFloat()
            center + Offset(cos(angle)*radius,sin(angle)*radius)
        }
        val colors = listOf(GlassSky, GlassMint, ink)
        repeat(3) { i ->
            val path = Path().apply { moveTo(center.x,center.y); lineTo(points[i].x,points[i].y); lineTo(points[(i+1)%3].x,points[(i+1)%3].y); close() }
            drawPath(path,colors[i].copy(alpha = .25f + .35f * ((phase.value + i/3f)%1f)))
            drawPath(path,Color.White.copy(alpha = .7f), style = Stroke(strokeWidth.toPx().coerceAtMost(1.5f)))
        }
    }
}

@Composable fun GlassProgressIndicator(modifier: Modifier = Modifier) {
    val phase = glassProgressPhase()
    Canvas(modifier.fillMaxWidth().height(6.dp).semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate }) {
        drawRoundRect(Color.White.copy(alpha = .25f),cornerRadius = CornerRadius(size.height/2))
        val width = size.width * .34f
        drawRoundRect(Brush.horizontalGradient(listOf(GlassSky.copy(alpha = .15f),GlassMint,Color.White.copy(alpha = .4f))),
            Offset((size.width-width)*phase.value,0f), Size(width,size.height), CornerRadius(size.height/2))
    }
}
