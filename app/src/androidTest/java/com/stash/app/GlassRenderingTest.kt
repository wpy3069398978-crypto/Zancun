package com.stash.app

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.material3.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.stash.app.ui.*
import org.junit.*
import org.junit.Assert.*
import java.io.File
import kotlin.math.abs

class GlassRenderingTest {
    @get:Rule val compose = createComposeRule()
    private fun capture(name: String): PixelMap {
        compose.waitForIdle()
        val image = compose.onNodeWithTag("test-lens").captureToImage()
        val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "glass-test-output").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it) }
        return image.toPixelMap()
    }
    @Test fun reducedMotionSkipsPrismIntro() {
        compose.setContent { StashTheme("light") {
            CompositionLocalProvider(LocalGlassMotion provides false) { GlassScene(rememberGlassScene(), true) { Text("内容已就绪") } }
        } }
        compose.onNodeWithText("内容已就绪").assertIsDisplayed()
        compose.onNodeWithTag("prism-intro").assertDoesNotExist()
    }
    @Test @SdkSuppress(minSdkVersion = 33)
    fun backdropActuallySamplesContentAndFiltersItSeparatelyFromForeground() {
        var phase by mutableFloatStateOf(0f)
        var filter by mutableStateOf(true)
        var refract by mutableStateOf(false)
        val expectedInk = Color(0xFF172A39)
        compose.setContent {
            StashTheme("light") {
                CompositionLocalProvider(LocalGlassFilter provides filter, LocalGlassRefraction provides refract) {
                    GlassScene(rememberGlassScene(), false) {
                        Box(Modifier.fillMaxSize()) {
                            Canvas(Modifier.fillMaxSize()) {
                                repeat((size.width / 14f).toInt() + 4) { i ->
                                    drawRect(if(i % 2 == 0) Color(0xFF16465E) else Color(0xFFEAFAF1), Offset(i*14f + phase - 28f,0f), Size(14f,size.height))
                                }
                            }
                            GlassPortal(Modifier.align(Alignment.Center).size(230.dp,150.dp)) {
                                GlassPanel(Modifier.fillMaxSize().testTag("test-lens")) { Text("清晰文字 TEXT", style = MaterialTheme.typography.titleMedium, color = expectedInk) }
                            }
                        }
                    }
                }
            }
        }
        val blurred = capture("blurred")
        compose.runOnUiThread { filter = false }
        val raw = capture("unfiltered")
        fun energy(map: PixelMap): Double {
            var total = 0.0; var count = 0
            for(y in map.height/3 until map.height*2/3 step 5) for(x in map.width/4 until map.width*3/4-1) {
                total += abs(map[x,y].luminance() - map[x+1,y].luminance()); count++
            }
            return total / count
        }
        val blurredEnergy = energy(blurred); val rawEnergy = energy(raw)
        assertTrue("Background detail must be softened by a real filter: $blurredEnergy vs $rawEnergy", blurredEnergy < rawEnergy * .70)
        fun opaqueInk(map: PixelMap): Int {
            var count = 0
            for(y in map.height/3 until map.height*2/3) for(x in map.width/6 until map.width*5/6) {
                val c = map[x,y]
                if(abs(c.red - expectedInk.red) < .01f && abs(c.green - expectedInk.green) < .01f && abs(c.blue - expectedInk.blue) < .01f) count++
            }
            return count
        }
        val inkBlurred = opaqueInk(blurred); val inkRaw = opaqueInk(raw)
        assertTrue("Foreground ink must remain opaque and sharp", inkBlurred > 100 && abs(inkBlurred-inkRaw) < inkRaw * .08)
        compose.runOnUiThread { filter = true; phase = 7f }
        val moved = capture("changed-backdrop")
        var movedPixels = 0
        for(y in 20 until moved.height-20 step 5) for(x in 20 until moved.width-20 step 5) if(moved[x,y] != blurred[x,y]) movedPixels++
        assertTrue("Updating only the captured background must update the glass", movedPixels > 100)
        compose.runOnUiThread { phase = 0f; refract = true }
        val lens = capture("refracted")
        var rimChanges = 0
        for(y in 3 until lens.height-3 step 2) for(x in 3 until lens.width-3 step 2) {
            if((x < 30 || x > lens.width-30 || y < 30 || y > lens.height-30) && lens[x,y] != blurred[x,y]) rimChanges++
        }
        assertTrue("AGSL must alter actual backdrop samples at the rim", rimChanges > 50)
        File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir,"glass-test-output/render-proof.json").writeText(
            "{\"api\":${Build.VERSION.SDK_INT},\"blurredEnergy\":$blurredEnergy,\"rawEnergy\":$rawEnergy,\"sharpForegroundPixels\":$inkBlurred,\"unfilteredForegroundPixels\":$inkRaw,\"changedBackdropPixels\":$movedPixels,\"refractedRimPixels\":$rimChanges}")
    }
}
