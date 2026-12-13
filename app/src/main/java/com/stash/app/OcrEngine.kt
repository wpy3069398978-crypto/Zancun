package com.stash.app

import com.stash.app.i18n.tr
import com.stash.app.R
import com.stash.app.data.ExtractedField
import com.stash.app.data.ExtractionMode
import com.stash.app.data.OcrRegion

import android.content.Context
import android.graphics.*
import androidx.exifinterface.media.ExifInterface
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.stash.app.data.UserError
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.InputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

/** Bundled Chinese + Latin model. No image upload, model download, or URI persisted. */
class OcrEngine(private val context: Context) {
    private fun open(uri: Uri): InputStream {
        if(uri.scheme == "file") {
            val file = java.io.File(uri.path ?: "").canonicalFile
            if(!file.path.startsWith(context.filesDir.canonicalPath + "/")) throw UserError(tr(R.string.cannot_read_images_from_this_source_5bf133))
        } else if(uri.scheme !in listOf("content", "android.resource")) throw UserError(tr(R.string.cannot_read_images_from_this_source_5bf133))
        return context.contentResolver.openInputStream(uri) ?: throw UserError(tr(R.string.image_access_has_expired_select_it_again_47d78c))
    }

    private data class Source(val width: Int, val height: Int, val orientation: Int)

    private fun source(uri: Uri): Source {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
        val w = bounds.outWidth; val h = bounds.outHeight
        if(w <= 0 || h <= 0) throw UserError(tr(R.string.this_image_is_damaged_or_its_format_is_not_supported_cf1aec))
        if(w.toLong() * h > 80_000_000 || maxOf(w, h) > 50_000) throw UserError(tr(R.string.this_image_is_too_large_crop_it_before_trying_again_bd08ed))
        val orientation = runCatching { open(uri).use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) } }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        return Source(w, h, orientation)
    }

    suspend fun preview(uri: Uri): Bitmap = withContext(Dispatchers.IO) {
        val info = source(uri)
        orient(decode(uri, sampleFor(maxOf(info.width, info.height), 1200)), info.orientation)
    }

    private fun sampleFor(longest: Int, limit: Int): Int {
        var sample = 1
        while (longest / sample > limit) sample *= 2
        return sample
    }

    private fun options(sample: Int) = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }

    private fun invalidImage(): Nothing =
        throw UserError(tr(R.string.this_image_is_damaged_or_its_format_is_not_supported_cf1aec))

    private fun decode(uri: Uri, sample: Int): Bitmap =
        open(uri).use { BitmapFactory.decodeStream(it, null, options(sample)) } ?: invalidImage()

    private fun orient(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix().apply { when(orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(270f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(270f)
        } }
        if (matrix.isIdentity) return bitmap
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            .also { if (it !== bitmap) bitmap.recycle() }
    }

    private fun decodeSelection(uri: Uri, info: Source, region: OcrRegion): Bitmap {
        val raw = region.rawPixels(info.width, info.height, info.orientation)
        val rect = Rect(raw.left, raw.top, raw.right, raw.bottom)
        // Decode at crop resolution, independent of the downscaled preview.
        val decoder = try { open(uri).use { BitmapRegionDecoder.newInstance(it, false) } }
            catch (_: java.io.IOException) { null }
        if (decoder != null) {
            val selected = try { decoder.decodeRegion(rect, options(sampleFor(maxOf(rect.width(), rect.height()), 2560))) }
                catch (_: IllegalArgumentException) { null }
                finally { decoder.recycle() }
            if (selected != null) return orient(selected, info.orientation)
        }
        // Some codecs support full decoding but cannot supply regions.
        val bitmap = decode(uri, sampleFor(maxOf(info.width, info.height), 2560))
        val scaled = region.rawPixels(bitmap.width, bitmap.height, info.orientation)
        val selected = Bitmap.createBitmap(bitmap, scaled.left, scaled.top, scaled.right - scaled.left, scaled.bottom - scaled.top)
        if (selected !== bitmap) bitmap.recycle()
        return orient(selected, info.orientation)
    }

    suspend fun recognize(uri: Uri, region: OcrRegion? = null, progress: (Int, Int) -> Unit): String = withContext(Dispatchers.IO) { pipeline.withLock {
        val (w, h, orientation) = source(uri)
        val client = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        try {
            suspend fun read(bitmap: Bitmap): String {
                try {
                    currentCoroutineContext().ensureActive()
                    // Wait for the native task before recycling its input, even if the caller cancels.
                    val text = suspendCoroutine<String> { continuation ->
                        client.process(InputImage.fromBitmap(bitmap, 0))
                            .addOnSuccessListener { continuation.resume(it.text) }
                            .addOnFailureListener { continuation.resumeWithException(it) }
                    }
                    currentCoroutineContext().ensureActive()
                    return text
                } finally { bitmap.recycle() }
            }
            if (region != null) {
                progress(1, 1)
                read(decodeSelection(uri, Source(w, h, orientation), region))
            } else if(h > w * 4L && orientation == ExifInterface.ORIENTATION_NORMAL) {
                var sample = 1
                while(w / sample > 2048) sample *= 2
                val tileHeight = 1200 * sample
                val overlap = 96 * sample
                val steps = 1 + ((h - tileHeight).coerceAtLeast(0) + tileHeight - overlap - 1) / (tileHeight - overlap)
                val decoder = open(uri).use { BitmapRegionDecoder.newInstance(it, false) } ?: throw UserError(tr(R.string.this_image_is_damaged_or_its_format_is_not_supported_cf1aec))
                try {
                    var top = 0; var index = 0; var result = ""
                    while(top < h) {
                        ensureActive(); progress(++index, steps)
                        val bottom = minOf(h, top + tileHeight)
                        val bitmap = decoder.decodeRegion(Rect(0, top, w, bottom), BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }) ?: throw UserError(tr(R.string.this_image_is_damaged_or_its_format_is_not_supported_cf1aec))
                        result = mergeOcrSegments(result, read(bitmap))
                        if(bottom == h) break
                        top = bottom - overlap
                    }
                    result
                } finally { decoder.recycle() }
            } else {
                progress(1, 1)
                read(orient(decode(uri, sampleFor(maxOf(w, h), 2560)), orientation))
            }.trim().also { if(it.isBlank()) throw UserError(tr(R.string.ocr_no_readable_text)) }
        } finally { client.close() }
    } }
    companion object { private val pipeline = Mutex() }
}

/** Remove only the repeated boundary of adjacent tiles; repeated text elsewhere is retained. */
fun mergeOcrSegments(previous: String, next: String): String {
    if(previous.isBlank()) return next.trim()
    if(next.isBlank()) return previous.trimEnd()
    val a = previous.trimEnd().lines(); val b = next.trim().lines()
    val overlap = (minOf(12, a.size, b.size) downTo 1).firstOrNull { a.takeLast(it).map(String::trim) == b.take(it).map(String::trim) } ?: 0
    return (a + b.drop(overlap)).joinToString("\n")
}

data class OcrState(val running: Boolean = false, val part: Int = 1, val parts: Int = 1, val result: String? = null,
    val error: String? = null, val draftId: String? = null, val newItem: Boolean = false,
    val fields: List<ExtractedField> = emptyList(), val saveError: String? = null)

data class OcrRequest(val uri: Uri, val mode: ExtractionMode, val newItem: Boolean, val draftId: String?)
