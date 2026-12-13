package com.stash.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stash.app.OcrEngine
import com.stash.app.R
import com.stash.app.StashViewModel
import com.stash.app.data.OcrRegion
import com.stash.app.data.UserError
import com.stash.app.i18n.tr
import kotlinx.coroutines.CancellationException
import kotlin.math.abs

private val initialSelection = OcrRegion(.08f, .10f, .92f, .90f)
private val selectionSaver = listSaver<OcrRegion, Float>(
    save = { listOf(it.left, it.top, it.right, it.bottom) },
    restore = { OcrRegion(it[0], it[1], it[2], it[3]) }
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OcrCropDialog(vm: StashViewModel) {
    val request by vm.ocrRequest.collectAsStateWithLifecycle()
    val selected = request ?: return
    val context = LocalContext.current.applicationContext
    var crop by rememberSaveable(selected.uri.toString(), stateSaver = selectionSaver) { mutableStateOf(initialSelection) }
    var bitmap by remember(selected) { mutableStateOf<Bitmap?>(null) }
    var error by remember(selected) { mutableStateOf<String?>(null) }
    LaunchedEffect(selected) {
        try {
            bitmap = OcrEngine(context).preview(selected.uri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = (e as? UserError)?.message ?: tr(R.string.ocr_preview_error)
        } catch (_: OutOfMemoryError) {
            error = tr(R.string.ocr_preview_error)
        }
    }
    GlassAlertDialog(
        onDismissRequest = vm::cancelOcr,
        title = { Text(tr(R.string.ocr_crop_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr(R.string.ocr_crop_hint), style = MaterialTheme.typography.bodyMedium)
                when {
                    bitmap != null -> CropPreview(bitmap!!, crop) { crop = it }
                    error != null -> Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
                    else -> GlassProgressIndicator()
                }
            }
        },
        confirmButton = {
            GlassButton(onClick = { vm.recognizeSelection(crop) }, enabled = bitmap != null,
                modifier = Modifier.testTag("ocr-crop-confirm")) { Text(tr(R.string.ocr_scan_selection)) }
        },
        dismissButton = {
            GlassTextButton(onClick = vm::cancelOcr) { Text(tr(R.string.cancel_4d0b46)) }
            GlassTextButton(onClick = { vm.recognizeSelection(null) }, modifier = Modifier.testTag("ocr-scan-full")) {
                Text(tr(R.string.ocr_scan_whole))
            }
        }
    )
}

@Composable
private fun CropPreview(bitmap: Bitmap, region: OcrRegion, onRegion: (OcrRegion) -> Unit) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val current by rememberUpdatedState(region)
    val update by rememberUpdatedState(onRegion)
    val edge = MaterialTheme.colorScheme.primary
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val ratio = bitmap.width.toFloat() / bitmap.height
        val width = minOf(maxWidth, 260.dp * ratio)
        Box(Modifier.size(width, width / ratio).testTag("ocr-crop-image").pointerInput(bitmap) {
            val handle = 24.dp.toPx()
            var handleX = 0
            var handleY = 0
            var dragging = current
            detectDragGestures(
                onDragStart = { start ->
                    val area = current.also { dragging = it }
                    // Choose the nearest corner only when the gesture starts within its hit area.
                    val cornerX = if (abs(start.x - area.left * size.width) <= abs(start.x - area.right * size.width)) -1 else 1
                    val cornerY = if (abs(start.y - area.top * size.height) <= abs(start.y - area.bottom * size.height)) -1 else 1
                    val x = if (cornerX < 0) area.left else area.right
                    val y = if (cornerY < 0) area.top else area.bottom
                    val onCorner = abs(start.x - x * size.width) <= handle && abs(start.y - y * size.height) <= handle
                    handleX = if (onCorner) cornerX else 0
                    handleY = if (onCorner) cornerY else 0
                }
            ) { change, drag ->
                change.consume()
                val area = dragging
                val dx = drag.x / size.width
                val dy = drag.y / size.height
                val minSide = .06f
                dragging = if (handleX == 0) {
                    val x = dx.coerceIn(-area.left, 1f - area.right)
                    val y = dy.coerceIn(-area.top, 1f - area.bottom)
                    OcrRegion((area.left + x).coerceIn(0f, 1f), (area.top + y).coerceIn(0f, 1f),
                        (area.right + x).coerceIn(0f, 1f), (area.bottom + y).coerceIn(0f, 1f))
                } else {
                    OcrRegion(
                        if (handleX < 0) (area.left + dx).coerceIn(0f, area.right - minSide) else area.left,
                        if (handleY < 0) (area.top + dy).coerceIn(0f, area.bottom - minSide) else area.top,
                        if (handleX > 0) (area.right + dx).coerceIn(area.left + minSide, 1f) else area.right,
                        if (handleY > 0) (area.bottom + dy).coerceIn(area.top + minSide, 1f) else area.bottom
                    )
                }
                update(dragging)
            }
        }) {
            Image(image, tr(R.string.ocr_crop_title), Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
            Canvas(Modifier.matchParentSize()) {
                val l = region.left * size.width
                val t = region.top * size.height
                val r = region.right * size.width
                val b = region.bottom * size.height
                val shade = Color.Black.copy(alpha = .52f)
                drawRect(shade, size = Size(size.width, t))
                drawRect(shade, Offset(0f, b), Size(size.width, size.height - b))
                drawRect(shade, Offset(0f, t), Size(l, b - t))
                drawRect(shade, Offset(r, t), Size(size.width - r, b - t))
                drawRect(Color.White, Offset(l, t), Size(r - l, b - t), style = Stroke(2.dp.toPx()))
                for (x in listOf(l, r)) for (y in listOf(t, b)) {
                    drawCircle(Color.White, radius = 6.dp.toPx(), center = Offset(x, y))
                    drawCircle(edge, radius = 4.dp.toPx(), center = Offset(x, y))
                }
            }
        }
    }
}
