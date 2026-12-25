package app.aisle.core

/** Pixel rectangle in the coordinate space of the frame it came from. Origin is top-left. */
data class OcrBox(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
}

/** One word or token as recognized. */
data class OcrWord(val text: String, val box: OcrBox)

/** One line of text as the recognizer grouped it. [words] may be empty if the source has no word boxes. */
data class OcrLine(val text: String, val box: OcrBox, val words: List<OcrWord> = emptyList())

/** Everything recognized in one upright image. Lines arrive in no guaranteed order. */
data class OcrFrame(val width: Int, val height: Int, val lines: List<OcrLine>)
