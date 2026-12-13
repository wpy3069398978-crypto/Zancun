package com.stash.app

import org.junit.Assert.*
import org.junit.Test

class OcrMergeTest {
    @Test fun overlappingTilesKeepTheirReadingOrder() {
        assertEquals("header\nline one\nline two\nfooter", mergeOcrSegments("header\nline one\nline two", "line one\nline two\nfooter"))
    }
    @Test fun repeatedContentOutsideTheBoundaryIsPreserved() {
        assertEquals("code\naddress\ncode\nother", mergeOcrSegments("code\naddress", "code\nother"))
        assertEquals("text",mergeOcrSegments("", " text "))
    }
}
