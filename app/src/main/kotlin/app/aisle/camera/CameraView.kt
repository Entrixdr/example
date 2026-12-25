package app.aisle.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.util.Log
import android.util.Size
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** One frame of the live view. [toView] maps boxes of the upright image onto the view, in pixels. */
class LiveFrame internal constructor(val image: InputImage, val toView: Matrix, private val source: ImageProxy) {
    /** Without its colours. Unlike [image] it can still be read when the next frame has come. */
    fun copy(): InputImage {
        val light = source.planes[0]
        val picture = greyPicture(light.buffer, light.rowStride, source.width, source.height)
        return InputImage.fromByteArray(picture, source.width, source.height, source.imageInfo.rotationDegrees, InputImage.IMAGE_FORMAT_NV21)
    }
}

/** Handle on the camera of one [CameraView]. */
class CameraState internal constructor(private val context: Context) {
    internal val controller = LifecycleCameraController(context).apply {
        cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
        setEnabledUseCases(CameraController.IMAGE_CAPTURE or CameraController.IMAGE_ANALYSIS)
        imageCaptureMode = ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
        imageAnalysisBackpressureStrategy = ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
        // The default of 640 x 480 is too coarse for the small print on a tag.
        imageAnalysisResolutionSelector = ResolutionSelector.Builder()
            .setResolutionStrategy(ResolutionStrategy(Size(1920, 1440), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
            .build()
    }

    var torchIsOn by mutableStateOf(false)
        internal set

    /** False until the camera is open, and on phones that have none. */
    var hasTorch by mutableStateOf(false)
        private set

    var hasFailed by mutableStateOf(false)
        internal set

    internal fun opened() {
        hasFailed = !controller.hasCamera(controller.cameraSelector)
        // Not from the controller, which has no camera until the view has been laid out.
        hasTorch = !hasFailed && ProcessCameraProvider.getInstance(context).get().getCameraInfo(controller.cameraSelector).hasFlashUnit()
    }

    fun setTorch(on: Boolean) {
        if (controller.cameraInfo?.hasFlashUnit() != true) return
        controller.enableTorch(on)
        torchIsOn = on
    }

    /** A full-resolution photo of what the view shows, upright. It is only ever kept in memory. */
    suspend fun takePhoto(): Bitmap {
        val photo = suspendCancellableCoroutine<ImageProxy> { waiting ->
            controller.takePicture(
                ContextCompat.getMainExecutor(context),
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) =
                        if (waiting.isActive) waiting.resume(image) else image.close()

                    override fun onError(exception: ImageCaptureException) = waiting.resumeWithException(exception)
                },
            )
        }
        return withContext(Dispatchers.Default) { photo.use { upright(it.toBitmap(), it.cropRect, it.imageInfo.rotationDegrees) } }
    }
}

private fun upright(photo: Bitmap, crop: Rect, rotationDegrees: Int): Bitmap {
    val visible = Rect(crop).takeIf { it.intersect(0, 0, photo.width, photo.height) } ?: Rect(0, 0, photo.width, photo.height)
    val turn = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
    return Bitmap.createBitmap(photo, visible.left, visible.top, visible.width(), visible.height(), turn, true)
}

@Composable
fun rememberCameraState(): CameraState {
    val context = LocalContext.current
    return remember { CameraState(context) }
}

/**
 * The live view. [onFrame] gets the newest frame each time it has finished with the one before, on the main thread;
 * null stops reading frames while the picture stays live. Needs the camera permission: wrap it in [CameraGate].
 */
@Composable
fun CameraView(state: CameraState, modifier: Modifier = Modifier, onFrame: (suspend (LiveFrame) -> Unit)? = null) {
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val read by rememberUpdatedState(onFrame)
    val isReading = onFrame != null
    AndroidView(
        factory = { context ->
            PreviewView(context).apply {
                scaleType = PreviewView.ScaleType.FILL_CENTER
                controller = state.controller
            }
        },
        modifier = modifier,
    )
    DisposableEffect(owner) {
        state.controller.bindToLifecycle(owner)
        onDispose {
            state.setTorch(false)
            state.controller.unbind()
        }
    }
    // The camera switches its torch off when it stops, and leaves it off.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP, owner) { state.torchIsOn = false }
    LaunchedEffect(state) {
        try {
            state.controller.initializationFuture.let { f ->
                suspendCancellableCoroutine<Unit> { w -> f.addListener({ w.resume(Unit) }, Runnable::run) }
                f.get()
            }
            state.opened()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Aisle", "The camera could not be opened", e)
            state.hasFailed = true
        }
    }
    DisposableEffect(state, isReading) {
        if (isReading) {
            val analyzer = FrameAnalyzer(scope) { frame -> read?.invoke(frame) }
            state.controller.setImageAnalysisAnalyzer(Dispatchers.Default.asPlainExecutor(), analyzer)
        }
        onDispose { state.controller.clearImageAnalysisAnalyzer() }
    }
}

private fun kotlinx.coroutines.CoroutineDispatcher.asPlainExecutor() =
    java.util.concurrent.Executor { dispatch(kotlin.coroutines.EmptyCoroutineContext, it) }

private class FrameAnalyzer(
    private val scope: CoroutineScope,
    private val read: suspend (LiveFrame) -> Unit,
) : ImageAnalysis.Analyzer {
    @Volatile private var sensorToView: Matrix? = null

    override fun getTargetCoordinateSystem() = ImageAnalysis.COORDINATE_SYSTEM_VIEW_REFERENCED

    override fun updateTransform(matrix: Matrix?) {
        sensorToView = matrix?.let(::Matrix)
    }

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(proxy: ImageProxy) {
        val toView = sensorToView
        val image = proxy.image
        if (toView == null || image == null) return proxy.close()
        val degrees = proxy.imageInfo.rotationDegrees
        val upright = bufferToUpright(proxy.width, proxy.height, degrees)
        val frame = LiveFrame(
            InputImage.fromMediaImage(image, degrees),
            uprightToView(upright, proxy.imageInfo.sensorToBufferTransformMatrix, toView),
            proxy,
        )
        // Started even when the scope is already gone, or the camera would wait for this frame forever.
        scope.launch(start = CoroutineStart.ATOMIC) {
            try {
                read(frame)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Aisle", "A camera frame could not be read", e)
            } finally {
                proxy.close()
            }
        }
    }
}
