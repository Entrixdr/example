package app.aisle.ui.shelf

import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.aisle.camera.BarcodeReader
import app.aisle.camera.CameraGate
import app.aisle.camera.CameraState
import app.aisle.camera.CameraView
import app.aisle.camera.LiveFrame
import app.aisle.camera.TextReader
import app.aisle.camera.map
import app.aisle.camera.rememberCameraState
import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.data.AppContainer
import app.aisle.ui.AisleNav
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun ShelfScreen(container: AppContainer, nav: AisleNav) {
    val model = viewModel {
        ShelfViewModel(container.shopping, container.aisles, container.aisleNow, container.productsOnPhone, createSavedStateHandle())
    }
    CameraGate("Compare the prices on a shelf", withoutCamera = "Go to my list" to nav::toList) { ShelfCamera(model, nav) }
}

@Composable
private fun ShelfCamera(model: ShelfViewModel, nav: AisleNav) {
    val state by model.state.collectAsStateWithLifecycle()
    val aisle by model.aisle.state.collectAsStateWithLifecycle()
    val camera = rememberCameraState()
    val reader = rememberTextReader()
    val barcodes = rememberBarcodeReader()
    val scope = rememberCoroutineScope()
    var view by remember { mutableStateOf(IntSize.Zero) }

    LifecycleStartEffect(model) {
        model.onShown()
        onStopOrDispose { model.onHidden() }
    }
    val unread = state.photo?.takeIf { it.status == PhotoStatus.READING }?.image
    LaunchedEffect(unread) {
        unread?.asAndroidBitmap()?.let { photo -> model.readPhoto({ barcodes.locate(photo) }, BitmapText(photo, reader)) }
    }
    suspend fun read(live: LiveFrame) = model.onFrame(reader.read(live.image), CameraWindow(live.toView, view), live.barcodesWith(barcodes))

    ShelfContent(
        state = state,
        actions = model,
        camera = CameraControls(
            torchIsOn = camera.torchIsOn,
            setTorch = camera::setTorch.takeIf { camera.hasTorch },
            takePhoto = {
                model.takingPhoto()
                scope.launch {
                    val photo = camera.photoOrNull()
                    if (photo == null) model.photoNotTaken() else model.photoTaken(photo.asImageBitmap())
                }
            },
            hasFailed = camera.hasFailed,
        ),
        onSetUpShop = nav::toList,
        aisle = aisle,
        aisleActions = model.aisle,
    ) {
        CameraView(
            camera,
            Modifier.fillMaxSize().keepScreenOn().onSizeChanged { view = it },
            onFrame = if (state.mode == ShelfMode.LIVE) ({ live -> read(live) }) else null,
        )
    }
}

/** The reader can still be busy with a frame when that has been given back, so it gets a copy. */
internal fun LiveFrame.barcodesWith(reader: BarcodeReader) = LivePicture {
    val copy = copy()
    KeptPicture { reader.locate(copy) }
}

/** Lives as long as the screen does. */
@Composable
fun rememberTextReader(): TextReader {
    val reader = remember { TextReader() }
    DisposableEffect(reader) { onDispose { reader.close() } }
    return reader
}

@Composable
internal fun rememberBarcodeReader(): BarcodeReader {
    val reader = remember { BarcodeReader() }
    DisposableEffect(reader) { onDispose { reader.close() } }
    return reader
}

/** A photo small enough to draw, or null when the camera would not take one. */
suspend fun CameraState.photoOrNull(): Bitmap? = try {
    val photo = takePhoto()
    val by = MAX_EDGE.toDouble() / max(photo.width, photo.height)
    if (by >= 1) photo else withContext(Dispatchers.Default) { photo.resized(by) }
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Log.w("Aisle", "No photo could be taken", e)
    null
}

/** What every phone can draw in one piece. */
private const val MAX_EDGE = 4096

private fun Bitmap.resized(by: Double) =
    Bitmap.createScaledBitmap(this, (width * by).roundToInt().coerceAtLeast(1), (height * by).roundToInt().coerceAtLeast(1), true)

internal class CameraWindow(private val toView: Matrix, private val size: IntSize) : OnScreen {
    override fun map(box: OcrBox): Rect = toView.map(box).let { Rect(it.left, it.top, it.right, it.bottom) }
    override fun shows(box: OcrBox) = Rect(0f, 0f, size.width.toFloat(), size.height.toFloat()).contains(map(box).center)
}

class BitmapText(private val photo: Bitmap, private val reader: TextReader) : PhotoText {
    override suspend fun read(scale: Double): OcrFrame =
        reader.read(if (scale == 1.0) photo else withContext(Dispatchers.Default) { photo.resized(scale) })
}
