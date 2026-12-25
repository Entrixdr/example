package app.aisle.camera

import java.nio.ByteBuffer

/**
 * A picture without its colours in the NV21 layout, which is what ML Kit takes from memory. The camera gives the [light] of each
 * pixel in rows that start [rowStride] bytes apart, often more than the [width], and the last row may end early.
 */
internal fun greyPicture(light: ByteBuffer, rowStride: Int, width: Int, height: Int): ByteArray {
    val picture = ByteArray(width * height + (width + 1) / 2 * ((height + 1) / 2) * 2)
    val from = light.duplicate()
    for (row in 0 until height) {
        from.position(row * rowStride)
        from.get(picture, row * width, width)
    }
    picture.fill(NO_COLOUR, fromIndex = width * height)
    return picture
}

private const val NO_COLOUR: Byte = -128
