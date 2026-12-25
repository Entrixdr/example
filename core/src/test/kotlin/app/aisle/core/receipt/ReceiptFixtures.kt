package app.aisle.core.receipt

import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.core.OcrLine
import app.aisle.core.OcrWord
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Recognizer output saved under core/src/test/resources/ocr/receipts. */
fun receiptFixture(name: String): OcrFrame {
    val stream = checkNotNull(ReceiptSketch::class.java.getResourceAsStream("/ocr/receipts/$name.json")) { "no fixture $name" }
    return frameOf(stream.use { TinyJson(it.reader(Charsets.UTF_8).readText()).value() } as Map<*, *>)
}

fun frameOf(root: Map<*, *>): OcrFrame =
    OcrFrame(
        width = int(root["width"]),
        height = int(root["height"]),
        lines = (root["lines"] as List<*>).map { line ->
            line as Map<*, *>
            OcrLine(
                text = line["text"] as String,
                box = box(line["box"]),
                words = (line["words"] as List<*>).map { w -> OcrWord((w as Map<*, *>)["text"] as String, box(w["box"])) },
            )
        },
    )

private fun int(v: Any?): Int = (v as Double).toInt()

private fun box(v: Any?): OcrBox = (v as List<*>).map { int(it) }.let { (l, t, r, b) -> OcrBox(l, t, r, b) }

/** Reads the subset of JSON the fixtures use: objects, arrays, strings and numbers. */
class TinyJson(private val s: String) {
    private var i = 0

    fun value(): Any? {
        skipSpace()
        return when (val c = s[i]) {
            '{' -> obj()
            '[' -> list()
            '"' -> string()
            else -> {
                check(c == '-' || c.isDigit()) { "unexpected '$c' at $i" }
                val start = i
                while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
                s.substring(start, i).toDouble()
            }
        }
    }

    private fun obj(): Map<String, Any?> = buildMap {
        members('}') {
            val key = string()
            skipSpace()
            check(s[i++] == ':') { "expected ':' at ${i - 1}" }
            put(key, value())
        }
    }

    private fun list(): List<Any?> = buildList { members(']') { add(value()) } }

    private inline fun members(close: Char, one: () -> Unit) {
        i++
        skipSpace()
        if (s[i] == close) {
            i++
            return
        }
        while (true) {
            skipSpace()
            one()
            skipSpace()
            when (val c = s[i++]) {
                ',' -> continue
                close -> return
                else -> error("unexpected '$c' at ${i - 1}")
            }
        }
    }

    private fun string(): String = buildString {
        check(s[i] == '"') { "expected a string at $i" }
        i++
        while (s[i] != '"') {
            if (s[i] != '\\') {
                append(s[i++])
                continue
            }
            when (val e = s[i + 1]) {
                'u' -> {
                    append(s.substring(i + 2, i + 6).toInt(16).toChar())
                    i += 4
                }
                'n' -> append('\n')
                't' -> append('\t')
                else -> append(e)
            }
            i += 2
        }
        i++
    }

    private fun skipSpace() {
        while (i < s.length && s[i].isWhitespace()) i++
    }
}

/**
 * Lays out text the way a receipt photo does, in a fixed-width font. Coordinates are in characters and rows;
 * [slope] tilts the paper and [curl] adds a vertical shift that depends on where on the paper a word is.
 */
class ReceiptSketch(
    private val slope: Double = 0.0,
    private val curl: (x: Int, y: Int) -> Double = { _, _ -> 0.0 },
    private val withWords: Boolean = true,
) {
    private val lines = mutableListOf<OcrLine>()
    private var row = 1.0

    /** One printed row. Each piece becomes its own recognizer line. */
    fun row(vararg pieces: Pair<Int, String>) = apply {
        for ((column, text) in pieces) if (text.isNotEmpty()) lines += piece(column, text)
        row += 1.0
    }

    /** Name at the left and price at the right, recognized separately. */
    fun item(name: String, price: String) = row(4 to name, PRICE_COLUMN to price)

    /** Like [row], but the box of the last piece covers [glyphs] characters because one in front was not read. */
    fun rowSpanning(vararg pieces: Pair<Int, String>, glyphs: Int) = apply {
        row(*pieces)
        val last = lines.removeAt(lines.lastIndex)
        val box = last.box.copy(right = last.box.left + glyphs * CHAR)
        lines += OcrLine(last.text, box, last.words.map { it.copy(box = box) })
    }

    fun blank(rows: Double = 1.0) = apply { row += rows }

    fun frame(): OcrFrame = OcrFrame(width = 900, height = ((row + 2) * PITCH).roundToInt(), lines = lines.reversed())

    fun parse(): Receipt? = ReceiptParser.parse(frame())

    private fun piece(column: Int, text: String): OcrLine {
        val words = Regex("\\S+").findAll(text).map { m ->
            OcrWord(m.value, place(column + m.range.first, m.value.length))
        }.toList()
        val box = words.map { it.box }.reduce { a, b ->
            OcrBox(min(a.left, b.left), min(a.top, b.top), max(a.right, b.right), max(a.bottom, b.bottom))
        }
        return OcrLine(words.joinToString(" ") { it.text }, box, if (withWords) words else emptyList())
    }

    private fun place(column: Int, length: Int): OcrBox {
        val left = column * CHAR
        val right = left + length * CHAR
        val x = (left + right) / 2
        val y = (row * PITCH).roundToInt()
        val shifted = (y + slope * x + curl(x, y)).roundToInt()
        return OcrBox(left, shifted - HEIGHT / 2, right, shifted + HEIGHT / 2)
    }

    companion object {
        const val CHAR = 20
        const val PITCH = 40
        const val HEIGHT = 34
        const val PRICE_COLUMN = 34
    }
}

fun line(name: String, totalCents: Long, quantity: Int = 1) = ReceiptLine(name, quantity, totalCents)
