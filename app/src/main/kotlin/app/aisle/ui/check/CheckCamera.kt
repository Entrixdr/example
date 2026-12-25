package app.aisle.ui.check

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import app.aisle.camera.BarcodeReader
import app.aisle.camera.CameraState
import app.aisle.camera.CameraView
import app.aisle.camera.TextReader
import app.aisle.camera.rememberCameraState
import app.aisle.core.OcrFrame

/** Where barcodes and the text of labels come from. */
@Stable
internal interface CheckCamera {
    val torchIsOn: Boolean
    val hasFailed: Boolean
    fun setTorch(on: Boolean)

    /** The live picture. [onBarcodes] gets what is in view, biggest first, after every frame; null only shows the picture. */
    @Composable
    fun View(modifier: Modifier, onBarcodes: ((List<String>) -> Unit)?)

    /** Takes a photo and reads it. Throws when the camera gives none. */
    suspend fun readText(): OcrFrame
}

@Composable
internal fun rememberPhoneCamera(): CheckCamera {
    val state = rememberCameraState()
    val camera = remember(state) { PhoneCamera(state) }
    DisposableEffect(camera) { onDispose { camera.close() } }
    return camera
}

private class PhoneCamera(private val state: CameraState) : CheckCamera, AutoCloseable {
    private val barcodes = BarcodeReader()
    private val text = TextReader()

    override val torchIsOn get() = state.torchIsOn
    override val hasFailed get() = state.hasFailed
    override fun setTorch(on: Boolean) = state.setTorch(on)

    @Composable
    override fun View(modifier: Modifier, onBarcodes: ((List<String>) -> Unit)?) =
        CameraView(state, modifier, onBarcodes?.let { { frame -> it(barcodes.read(frame.image)) } })

    override suspend fun readText(): OcrFrame = text.read(state.takePhoto())

    override fun close() {
        barcodes.close()
        text.close()
    }
}
