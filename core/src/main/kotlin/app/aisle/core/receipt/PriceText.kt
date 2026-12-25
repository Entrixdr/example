package app.aisle.core.receipt

import app.aisle.core.OcrBox
import app.aisle.core.OcrWord
import kotlin.math.abs

/** An amount printed at the end of a line. Negative [cents] is a discount. */
internal data class EndPrice(
    /** Null when a price clearly starts here but was cut off or garbled ("$2."). */
    val cents: Long?,
    val hasCurrencySign: Boolean,
    /** A letter stood where "$" or "£" would. Without other signs on the receipt it may be anything, even a digit. */
    val signReadAsLetter: Boolean,
    /** Read through a letter that stands in for a digit, or stuck to stray letters that may hide one. */
    val doubtful: Boolean,
    /** The words in front of the price. A word the price was stuck to is cut. */
    val before: List<OcrWord>,
    val box: OcrBox,
)

private const val MINUS = "[-\u2013\u2014]"
internal const val CURRENCY = "[$£€]"
private const val LETTERS_FOR_SIGN = "sSEfF"
private val END_PRICE = Regex(
    "^(.*?)($MINUS\\s?)?($CURRENCY\\s?)?($MINUS\\s?)?(\\d{1,4})\\s?[.,]\\s?(\\d{2})\\s?($MINUS)?\\s?([A-Za-z*<#]{1,2})?$",
)
private val CUT_OFF_PRICE = Regex("^(.*?\\s)?($CURRENCY\\s?\\d{0,4}[.,]?\\d?|\\d{1,3}[.,]\\d?)$")
private val DIGIT_LIKE_PRICE = Regex("^[$£€\\-\\dOoIl|]+[.,][\\dOoIl|]{2}-?( ?[A-Z]{1,2})?$")

internal fun endPrice(words: List<OcrWord>): EndPrice? {
    if (words.isEmpty()) return null
    readEndPrice(words, doubtful = false)?.let { return it }
    val last = words.last().text
    if (last.any { it.isDigit() } && DIGIT_LIKE_PRICE.matches(last)) {
        val fixed = last.map { if (it in "Oo") '0' else if (it in "Il|") '1' else it }.joinToString("")
        readEndPrice(words.dropLast(1) + words.last().copy(text = fixed), doubtful = true)?.let { return it }
    }
    val text = words.joinToString(" ") { it.text }
    val cut = CUT_OFF_PRICE.matchEntire(text) ?: return null
    val (before, rest) = splitWords(words, cut.groupValues[1].length)
    return EndPrice(null, text.any { it in "$£€" }, signReadAsLetter = false, doubtful = true, before, rest)
}

private fun readEndPrice(words: List<OcrWord>, doubtful: Boolean): EndPrice? {
    val text = words.joinToString(" ") { it.text }
    val m = END_PRICE.matchEntire(text) ?: return null
    var start = m.groupValues[1].length
    val stuckTo = text.getOrNull(start - 1)?.takeUnless { it.isWhitespace() }
    val misreadSign = stuckTo != null && stuckTo in LETTERS_FOR_SIGN && (start < 2 || text[start - 2].isWhitespace())
    if (misreadSign) start--
    val (before, rest) = splitWords(words, start)
    val sign = m.groupValues[3].isNotEmpty() || misreadSign
    // "1,234.56" or "12.34.56": some of the number would be lost.
    if (stuckTo != null && (stuckTo.isDigit() || stuckTo in ".,/")) return EndPrice(null, sign, misreadSign, true, before, rest)
    val amount = m.groupValues[5].toLong() * 100 + m.groupValues[6].toLong()
    val negative = listOf(2, 4, 7).any { m.groupValues[it].isNotEmpty() }
    return EndPrice(
        cents = if (negative) -amount else amount,
        hasCurrencySign = sign,
        signReadAsLetter = misreadSign,
        doubtful = doubtful || (stuckTo != null && !misreadSign),
        before = before,
        box = rest,
    )
}

/** Splits at a character of the space-joined text. A word that is cut has its box shared out by characters. */
private fun splitWords(words: List<OcrWord>, at: Int): Pair<List<OcrWord>, OcrBox> {
    val before = mutableListOf<OcrWord>()
    var rest: OcrBox? = null
    var offset = 0
    for (w in words) {
        val end = offset + w.text.length
        when {
            end <= at -> before += w
            offset >= at -> rest = rest?.let { union(it, w.box) } ?: w.box
            else -> {
                val cut = w.box.left + w.box.width * (at - offset) / w.text.length
                before += OcrWord(w.text.take(at - offset), w.box.copy(right = cut))
                rest = w.box.copy(left = cut)
            }
        }
        offset = end + 1
    }
    return before to checkNotNull(rest)
}

internal fun union(a: OcrBox, b: OcrBox) =
    OcrBox(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom))

private val LOOKALIKES = setOf("08", "06", "09", "14", "17", "27", "35", "38", "39", "56", "58", "59", "68", "89")

/** True when two amounts differ in exactly one digit that a recognizer or worn print could swap. */
internal fun looksAlike(a: Long, b: Long): Boolean {
    if (a == b || (a < 0) != (b < 0)) return false
    val x = abs(a).toString().padStart(3, '0')
    val y = abs(b).toString().padStart(3, '0')
    if (x.length != y.length) return false
    val different = x.indices.filter { x[it] != y[it] }
    return different.size == 1 && different.single().let { "${minOf(x[it], y[it])}${maxOf(x[it], y[it])}" in LOOKALIKES }
}
