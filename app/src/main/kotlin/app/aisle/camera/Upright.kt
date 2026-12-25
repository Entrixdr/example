package app.aisle.camera

import android.graphics.Matrix
import android.graphics.RectF
import app.aisle.core.OcrBox

/** Maps the pixels of a [width] by [height] camera buffer to the same image turned upright. */
internal fun bufferToUpright(width: Int, height: Int, rotationDegrees: Int): Matrix = Matrix().apply {
    postRotate(rotationDegrees.toFloat())
    when (rotationDegrees) {
        90 -> postTranslate(height.toFloat(), 0f)
        180 -> postTranslate(width.toFloat(), height.toFloat())
        270 -> postTranslate(0f, width.toFloat())
    }
}

/** Maps a box in the upright image to the camera view, given how the sensor maps to each. */
internal fun uprightToView(bufferToUpright: Matrix, sensorToBuffer: Matrix, sensorToView: Matrix): Matrix {
    val result = Matrix()
    bufferToUpright.invert(result)
    val bufferToSensor = Matrix().also(sensorToBuffer::invert)
    result.postConcat(bufferToSensor)
    result.postConcat(sensorToView)
    return result
}

fun Matrix.map(box: OcrBox): RectF =
    RectF(box.left.toFloat(), box.top.toFloat(), box.right.toFloat(), box.bottom.toFloat()).also(::mapRect)
