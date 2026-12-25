package app.aisle.core.shelf

import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.core.OcrLine
import app.aisle.core.OcrWord

/** Lays out recognized text by hand. Letters are half as wide as they are tall. */
internal class Sheet(private val width: Int = 1000, private val height: Int = 700) {
    private val lines = mutableListOf<OcrLine>()

    fun text(text: String, left: Int, top: Int, size: Int): Sheet = apply {
        val letter = size / 2.0
        val words = Regex("\\S+").findAll(text).map { m ->
            OcrWord(m.value, OcrBox(left + (m.range.first * letter).toInt(), top, left + ((m.range.last + 1) * letter).toInt(), top + size))
        }.toList()
        lines += OcrLine(text, OcrBox(words.first().box.left, top, words.last().box.right, top + size), words)
    }

    fun frame() = OcrFrame(width, height, lines.toList())

    fun read(): List<ShelfTag> = ShelfTagParser.parse(frame())
}
