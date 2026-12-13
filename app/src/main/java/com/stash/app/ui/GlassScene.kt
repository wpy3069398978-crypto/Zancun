package com.stash.app.ui

import com.stash.app.i18n.tr
import com.stash.app.R

import android.os.Build
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.*
import androidx.compose.animation.EnterExitState
import androidx.compose.foundation.Canvas
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import java.util.UUID
import kotlin.math.*

val GlassSky = Color(0xFF74B9DA)
val GlassMint = Color(0xFF70CBB2)
val LocalGlassDark = staticCompositionLocalOf { false }
val LocalGlassLive = staticCompositionLocalOf { false }
val LocalGlassMotion = staticCompositionLocalOf { true }
// Kept as composition inputs so rendering is verifiable without shipping a demo or fake backdrop.
val LocalGlassFilter = staticCompositionLocalOf { true }
val LocalGlassRefraction = staticCompositionLocalOf { true }
val LocalGlassScene = staticCompositionLocalOf<GlassSceneState?> { null }

class GlassSceneState(val ambient: GraphicsLayer, val body: GraphicsLayer) {
    var origin by mutableStateOf(Offset.Zero)
    val portals = mutableStateMapOf<String, GlassPortalEntry>()
    val destinations = mutableMapOf<String, Offset>()
    var lastTouch = Offset.Zero
    var flight by mutableStateOf<GlassFlight?>(null)
    var introActive by mutableStateOf(false)
    fun transfer(target: String) {
        val end = destinations[target] ?: return
        if(portals.isEmpty() || lastTouch == Offset.Zero) return
        flight = GlassFlight(lastTouch, end)
    }
}
data class GlassFlight(val start: Offset, val end: Offset, val id: String = UUID.randomUUID().toString())
data class GlassPortalEntry(val bounds: Rect, val alpha: State<Float>, val content: @Composable () -> Unit)

@Composable fun rememberGlassScene(initialIntro: Boolean = false): GlassSceneState {
    val ambient = rememberGraphicsLayer(); val body = rememberGraphicsLayer()
    return remember(ambient, body) { GlassSceneState(ambient, body).apply { introActive = initialIntro } }
}

/** Two acyclic render trees: panels sample ambient; portals/dialogs sample the body tree. */
@Composable fun GlassScene(scene: GlassSceneState, showIntro: Boolean, overlay: @Composable BoxScope.() -> Unit = {}, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = LocalGlassDark.current
    val requestedMotion = LocalGlassMotion.current
    val motionSettings = remember { listOf(Settings.Global.ANIMATOR_DURATION_SCALE,
        Settings.Global.WINDOW_ANIMATION_SCALE, Settings.Global.TRANSITION_ANIMATION_SCALE) }
    fun systemMotion(): Boolean = runCatching {
        motionSettings.all { Settings.Global.getFloat(context.contentResolver, it, 1f) > 0 } &&
            !context.getSystemService(android.view.accessibility.AccessibilityManager::class.java).isTouchExplorationEnabled
    }.getOrDefault(true)
    var systemAllowsMotion by remember { mutableStateOf(systemMotion()) }
    DisposableEffect(context) {
        val observer = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { systemAllowsMotion = systemMotion() }
        }
        val manager = context.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
        val listener = android.view.accessibility.AccessibilityManager.TouchExplorationStateChangeListener { systemAllowsMotion = systemMotion() }
        motionSettings.forEach { context.contentResolver.registerContentObserver(Settings.Global.getUriFor(it), false, observer) }
        manager.addTouchExplorationStateChangeListener(listener)
        onDispose { context.contentResolver.unregisterContentObserver(observer);manager.removeTouchExplorationStateChangeListener(listener) }
    }
    val motion = requestedMotion && systemAllowsMotion
    var intro by remember { mutableStateOf(showIntro && motion) }
    LaunchedEffect(motion) { if(!motion) intro = false }
    SideEffect { scene.introActive = intro }
    CompositionLocalProvider(LocalGlassScene provides scene, LocalGlassMotion provides motion) {
        Box(Modifier.fillMaxSize().onGloballyPositioned { scene.origin = it.positionOnScreen() }) {
            Canvas(Modifier.fillMaxSize().drawWithContent {
                scene.ambient.record { this@drawWithContent.drawContent() }
                drawLayer(scene.ambient)
            }) { drawOpticalField(dark) }
            Box(Modifier.fillMaxSize().drawWithContent {
                scene.body.record {
                    drawLayer(scene.ambient)
                    this@drawWithContent.drawContent()
                }
                drawLayer(scene.body)
            }) { content() }
            scene.portals.values.toList().forEach { entry ->
                key(entry.content) {
                    Box(Modifier.offset { IntOffset(entry.bounds.left.roundToInt(), entry.bounds.top.roundToInt()) }
                        .requiredSize(with(LocalDensity.current) { entry.bounds.width.toDp() }, with(LocalDensity.current) { entry.bounds.height.toDp() })
                        .graphicsLayer { alpha = entry.alpha.value }) {
                        CompositionLocalProvider(LocalGlassLive provides true) { entry.content() }
                    }
                }
            }
            CompositionLocalProvider(LocalGlassLive provides true) { Box(Modifier.matchParentSize(), content = overlay) }
            FlightOverlay(scene, motion)
            if(intro) PrismIntro { intro = false }
        }
    }
}

/** The placeholder reserves layout space; actual floating content is outside the captured body. */
@Composable fun GlassPortal(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val scene = LocalGlassScene.current
    if(scene == null) { Box(modifier) { content() }; return }
    val id = remember { UUID.randomUUID().toString() }
    val latest = rememberUpdatedState(content)
    val renderer: @Composable () -> Unit = remember { { latest.value() } }
    val visibility = LocalGlassVisibility.current
    val motion = LocalGlassMotion.current
    val opacity: State<Float> = if(visibility != null) visibility.transition.animateFloat(
        transitionSpec = { if(!motion) snap() else if(targetState == EnterExitState.Visible) tween(100, delayMillis = 100) else tween(60) }, label = "floating-page-visibility") {
        if(it == EnterExitState.Visible) 1f else 0f
    } else remember { mutableFloatStateOf(1f) }
    DisposableEffect(scene, id) { onDispose { scene.portals.remove(id) } }
    Box(modifier.onGloballyPositioned {
        val point = it.positionOnScreen() - scene.origin
        val bounds = Rect(point, Size(it.size.width.toFloat(), it.size.height.toFloat()))
        if(scene.portals[id]?.bounds != bounds || scene.portals[id]?.alpha !== opacity) scene.portals[id] = GlassPortalEntry(bounds, opacity, renderer)
    })
}

fun DrawScope.drawOpticalField(dark: Boolean) {
    drawRect(if(dark) Color(0xFF181817) else Color(0xFFF7F5EF))
}

private class GlassPosition { var offset by mutableStateOf(Offset.Zero) }

/** Foreground is drawn AFTER the sampled/filtered background, so text is never blurred. */
@Composable fun Modifier.glassMaterial(shape: Shape, tint: Color = Color.Unspecified, live: Boolean = LocalGlassLive.current, strong: Boolean = false): Modifier {
    val scene = LocalGlassScene.current
    val dark = LocalGlassDark.current
    val filter = LocalGlassFilter.current
    val refraction = LocalGlassRefraction.current
    val sample = rememberGraphicsLayer()
    val position = remember { GlassPosition() }
    val lens = remember { if(Build.VERSION.SDK_INT >= 33) GlassLens33() else null }
    return this.onGloballyPositioned { position.offset = it.positionOnScreen() }
        .drawWithContent {
            val outline = shape.createOutline(size, layoutDirection, this)
            val radius = (outline as? Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x ?: 24.dp.toPx()
            val accent = if(tint != Color.Unspecified && tint.alpha > .01f) tint else Color(0xFFB3AA94)
            // Low-frequency colored caustic, no black drop-shadow stack.
            val causticCenter = Offset(size.width * .5f, size.height + 5.dp.toPx())
            val causticRadius = size.width * .70f
            withTransform({ scale(1f, .32f, causticCenter) }) {
                drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = if(dark) .04f else .045f), Color.Transparent), causticCenter, causticRadius), causticRadius, causticCenter)
            }
            clipPath(Path().apply { addOutline(outline) }) {
                if(scene != null && scene.ambient.size.width > 0) {
                    val padding = if(live && Build.VERSION.SDK_INT >= 31) 20.dp.toPx() else 0f
                    val viewport = IntSize((size.width + 2 * padding).roundToInt().coerceAtLeast(1), (size.height + 2 * padding).roundToInt().coerceAtLeast(1))
                    val point = position.offset - scene.origin
                    val source = if(live && Build.VERSION.SDK_INT >= 31 && scene.body.size.width > 0) scene.body else scene.ambient
                    sample.record(size = viewport) {
                        translate(-point.x + padding, -point.y + padding) { drawLayer(source) }
                    }
                    sample.renderEffect = when {
                        !filter -> null
                        live && refraction && Build.VERSION.SDK_INT >= 33 -> lens!!.effect(size, radius, padding)
                        live && Build.VERSION.SDK_INT >= 31 -> android.graphics.RenderEffect.createBlurEffect(16.dp.toPx(), 16.dp.toPx(), Shader.TileMode.CLAMP).asComposeRenderEffect()
                        else -> null
                    }
                    translate(-padding, -padding) { drawLayer(sample) }
                }
                drawRect(if(dark) Color(0xFF262623).copy(alpha = if(strong) .90f else .23f) else Color.White.copy(alpha = if(strong) .90f else .18f))
                if(tint != Color.Unspecified && tint.alpha > 0) drawRect(tint.copy(alpha = tint.alpha.coerceAtMost(.22f)))
                drawRect(Brush.linearGradient(listOf(Color.White.copy(alpha = if(dark) .06f else .19f), Color.Transparent, accent.copy(alpha = .035f))))
            }
            drawOutline(outline, Brush.linearGradient(listOf(Color.White.copy(alpha = if(dark) .52f else .96f), Color.White.copy(alpha = .08f), accent.copy(alpha = .20f))), style = Stroke(1.3f))
            drawContent()
        }
}

@RequiresApi(33)
private class GlassLens33 {
    private val shader = RuntimeShader("""
        uniform shader backdrop;
        uniform float2 extent;
        uniform float2 inset;
        uniform float radius;
        half4 main(float2 xy) {
            float2 p = xy - inset;
            float2 halfSize = extent * 0.5;
            float2 q = abs(p - halfSize) - (halfSize - float2(radius));
            float dist = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
            float rim = 1.0 - smoothstep(0.0, 22.0, -dist);
            float2 n = normalize((p - halfSize) / max(halfSize, float2(1.0)) + float2(0.0001));
            float2 warped = xy - n * rim * 7.0;
            float2 limit = extent + inset * 2.0 - 1.0;
            half4 color = backdrop.eval(clamp(warped, float2(0.0), limit));
            half red = backdrop.eval(clamp(warped + n * rim * 0.8, float2(0.0), limit)).r;
            half blue = backdrop.eval(clamp(warped - n * rim * 0.8, float2(0.0), limit)).b;
            return half4(red, color.g, blue, color.a);
        }
    """.trimIndent())
    fun effect(size: Size, radius: Float, padding: Float): RenderEffect {
        shader.setFloatUniform("extent", size.width, size.height)
        shader.setFloatUniform("inset", padding, padding)
        shader.setFloatUniform("radius", radius)
        val blur = android.graphics.RenderEffect.createBlurEffect(14f, 14f, Shader.TileMode.CLAMP)
        val refract = android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "backdrop")
        return android.graphics.RenderEffect.createChainEffect(refract, blur).asComposeRenderEffect()
    }
}

@Composable private fun FlightOverlay(scene: GlassSceneState, motion: Boolean) {
    val flight = scene.flight ?: return
    val progress = remember(flight.id) { Animatable(0f) }
    LaunchedEffect(flight.id) {
        if(motion) progress.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
        scene.flight = null
    }
    Canvas(Modifier.fillMaxSize()) {
        val control = Offset((flight.start.x + flight.end.x) / 2, min(flight.start.y, flight.end.y) - 100.dp.toPx())
        fun point(t: Float) = flight.start * ((1-t)*(1-t)) + control * (2*t*(1-t)) + flight.end * (t*t)
        repeat(12) { index ->
            val t = (progress.value - index * .016f).coerceAtLeast(0f)
            val fade = (1 - index / 12f) * (1 - progress.value.pow(8))
            drawCircle(GlassMint.copy(alpha = fade * .8f), (7 - index * .35f).dp.toPx(), point(t))
        }
        drawCircle(Color.White.copy(alpha = 1 - progress.value.pow(8)), 2.6.dp.toPx(), point(progress.value))
        if(progress.value > .78f) {
            val impact = ((progress.value - .78f) / .22f).coerceIn(0f,1f)
            drawCircle(GlassMint.copy(alpha = (1-impact)*.65f), (8+24*impact).dp.toPx(), flight.end, style = Stroke(1.5f))
        }
    }
}

@Composable private fun PrismIntro(done: () -> Unit) {
    val progress = remember { Animatable(0f) }
    val dark = LocalGlassDark.current
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(800, easing = LinearEasing)); done() }
    Box(Modifier.fillMaxSize().testTag("prism-intro")) {
    Canvas(Modifier.fillMaxSize()) {
        val alpha = (1 - ((progress.value - .78f) / .22f).coerceIn(0f, 1f))
        drawRect((if(dark) Color(0xFF181817) else Color(0xFFF7F5EF)).copy(alpha = alpha))
        val center = Offset(size.width / 2, size.height * .45f)
        val r = 54.dp.toPx() * (.84f + .16f * progress.value)
        val top = center - Offset(0f, r); val left = center + Offset(-r * .82f, r * .50f); val right = center + Offset(r * .82f, r * .50f)
        listOf(Triple(top, left, GlassSky), Triple(top, right, Color.White), Triple(left, right, GlassMint)).forEach { (a,b,c) ->
            val path = Path().apply { moveTo(center.x, center.y); lineTo(a.x,a.y); lineTo(b.x,b.y); close() }
            drawPath(path, Brush.linearGradient(listOf(c.copy(alpha = .25f * alpha), Color.White.copy(alpha = .85f * alpha)), a, b))
            drawPath(path, Color.White.copy(alpha = .9f * alpha), style = Stroke(1.dp.toPx()))
        }
    }
        Column(Modifier.align(Alignment.Center).offset(y = 36.dp).graphicsLayer { alpha = 1 - ((progress.value - .78f) / .22f).coerceIn(0f,1f) }, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(tr(R.string.stash_c4755b), style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.onSurface)
            Text(tr(R.string.save_for_now_clear_when_ready_f29c84), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
        }
    }
}
