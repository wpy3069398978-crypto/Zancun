package com.stash.app

import com.stash.app.data.OcrRegion
import org.junit.Assert.assertEquals
import org.junit.Test

class OcrRegionTest {
    @Test fun mapsEveryExifOrientationToRawPixels() {
        val crop = OcrRegion(.125f, .25f, .5f, .625f)
        val expected = listOf(
            OcrRegion.Pixels(100, 100, 400, 250),
            OcrRegion.Pixels(400, 100, 700, 250),
            OcrRegion.Pixels(400, 150, 700, 300),
            OcrRegion.Pixels(100, 150, 400, 300),
            OcrRegion.Pixels(200, 50, 500, 200),
            OcrRegion.Pixels(200, 200, 500, 350),
            OcrRegion.Pixels(300, 200, 600, 350),
            OcrRegion.Pixels(300, 50, 600, 200)
        )
        expected.forEachIndexed { index, bounds -> assertEquals(bounds, crop.rawPixels(800, 400, index + 1)) }
    }

    @Test fun verySmallSelectionStillHasPixels() {
        assertEquals(OcrRegion.Pixels(0, 0, 1, 1), OcrRegion(.9f, .9f, 1f, 1f).rawPixels(1, 1, 6))
    }
}
