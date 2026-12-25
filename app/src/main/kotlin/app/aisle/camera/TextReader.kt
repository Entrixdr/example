package app.aisle.camera

import android.graphics.Bitmap
import android.graphics.Rect
import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.core.OcrLine
import app.aisle.core.OcrWord
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

/** Reads printed text on the phone itself. Slow to create, so keep one per screen and close it after. */
class TextReader : AutoCloseable {
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    suspend fun read(photo: Bitmap): OcrFrame = read(InputImage.fromBitmap(photo, 0))

    /** The boxes in the result are those of the upright image. */
    suspend fun read(image: InputImage): OcrFrame {
        val sideways = image.rotationDegrees % 180 != 0
        val width = if (sideways) image.height else image.width
        val height = if (sideways) image.width else image.height
        return recognizer.process(image).await().toFrame(width, height)
    }

    override fun close() = recognizer.close()
}

private fun Text.toFrame(width: Int, height: Int) = OcrFrame(
    width, height,
    textBlocks.flatMap { it.lines }.mapNotNull { line ->
        val box = line.boundingBox ?: return@mapNotNull null
        OcrLine(line.text, box.toBox(), line.elements.mapNotNull { e -> e.boundingBox?.let { OcrWord(e.text, it.toBox()) } })
    },
)

internal fun Rect.toBox() = OcrBox(left, top, right, bottom)

/**
 * Waits for the end even when the caller was cancelled. A reader cannot be interrupted, and a picture whose memory is given
 * back while it is being read closes the app.
 */
internal suspend fun <T> Task<T>.await(): T {
    val result = suspendCoroutine { waiting ->
        addOnSuccessListener { waiting.resume(it) }
        addOnFailureListener { waiting.resumeWithException(it) }
        addOnCanceledListener { waiting.resumeWithException(CancellationException()) }
    }
    currentCoroutineContext().ensureActive()
    return result
}
