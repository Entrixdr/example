package app.aisle.core.shelf

import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.core.OcrLine
import app.aisle.core.OcrWord
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Electronic labels photographed at an angle, as the two recognizers report them. Each is 320 by 160 in its own coordinates:
 * the hardware number stands on end at the left edge, the price is large, the product's barcode is under it on the right.
 */
internal class TiltedShelf(degrees: Double = 0.0) {
    private val across = cos(Math.toRadians(degrees))
    private val down = sin(Math.toRadians(degrees))
    private val lines = mutableListOf<OcrLine>()
    val products = mutableListOf<SeenBarcode>()
    private val hardware = mutableListOf<SeenBarcode>()

    /** All that are in the picture. The scanner is told to skip the kind that is used for hardware, but may not have to. */
    val barcodes get() = hardware + products

    /** [price] is null when glare hides it, [barcode] when it could not be read. [column] is the place on the shelf. */
    fun label(price: String?, barcode: String?, name: String = "", per: String = "", column: Int = 0, apart: Int = 60) = apply {
        val x = column * (320 + apart)
        text(x + 2, 20, "A107F3", size = 12, onEnd = true)
        hardware += SeenBarcode("A107F3", box(x + 2.0, 64.0, x + 16.0, 150.0))
        if (name.isNotEmpty()) text(x + 24, 14, name, size = 18)
        price?.let { text(x + 24, 42, it, size = 64) }
        if (per.isNotEmpty()) text(x + 24, 114, per, size = 14)
        barcode?.let {
            products += SeenBarcode(it, box(x + 180.0, 116.0, x + 304.0, 140.0))
            text(x + 184, 142, it, size = 12)
        }
    }

    private fun text(x: Int, y: Int, text: String, size: Int, onEnd: Boolean = false) {
        val letter = size * 0.55
        val words = Regex("\\S+").findAll(text).map { m ->
            val from = m.range.first * letter
            val to = (m.range.last + 1) * letter
            val (left, top) = x.toDouble() to y.toDouble()
            OcrWord(m.value, if (onEnd) box(left, top + from, left + size, top + to) else box(left + from, top, left + to, top + size))
        }.toList()
        lines += OcrLine(text, words.map { it.box }.reduce(OcrBox::plus), words)
    }

    /** The upright box around a turned rectangle. */
    private fun box(left: Double, top: Double, right: Double, bottom: Double): OcrBox {
        val corners = listOf(left to top, right to top, right to bottom, left to bottom)
            .map { (x, y) -> 300 + x * across - y * down to 500 + x * down + y * across }
        return OcrBox(
            corners.minOf { it.first }.roundToInt(), corners.minOf { it.second }.roundToInt(),
            corners.maxOf { it.first }.roundToInt(), corners.maxOf { it.second }.roundToInt(),
        )
    }

    fun frame() = OcrFrame(2000, 1500, lines.toList())

    fun tags(): List<ShelfTag> = ShelfTagParser.parse(frame())
}
