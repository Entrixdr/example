package app.aisle.core.shelf

import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.core.OcrLine
import app.aisle.core.OcrWord
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** A rectangle after the shelf's slope has been taken out, so that things on one shelf share the same y. */
internal data class Place(val left: Double, val top: Double, val right: Double, val bottom: Double) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = (left + right) / 2
    val centerY get() = (top + bottom) / 2

    fun overlapX(o: Place) = min(right, o.right) - max(left, o.left)
    fun overlapY(o: Place) = min(bottom, o.bottom) - max(top, o.top)
    operator fun plus(o: Place) = Place(min(left, o.left), min(top, o.top), max(right, o.right), max(bottom, o.bottom))
}

internal operator fun OcrBox.plus(o: OcrBox) =
    OcrBox(min(left, o.left), min(top, o.top), max(right, o.right), max(bottom, o.bottom))

/** One recognized word. [line] and [index] say where it sits in the recognizer's own grouping. */
internal class Word(val text: String, val box: OcrBox, val place: Place, val line: Int, val index: Int) {
    val upper: String = text.uppercase()
    val digits: Int = text.count { it.isDigit() }
    val letters: Int = text.count { it.isLetter() }
}

/** Words of one recognized line that stand close enough together to belong to one phrase. */
internal class Phrase(val words: List<Word>) {
    val place: Place = words.map { it.place }.reduce(Place::plus)
    val text: String = words.joinToString(" ") { it.text }
    val height: Double = words.map { it.place.height }.median()
}

internal fun List<Double>.median(): Double = sorted().let { if (it.isEmpty()) 0.0 else it[it.size / 2] }

/** The frame's words with the shelf's slope removed. */
internal class TagPage(val frame: OcrFrame) {
    /** Null when no line is long enough to tell. */
    val printedSlope: Double? = shelfSlope(frame.lines)
    val slope: Double = (printedSlope ?: 0.0).coerceIn(-0.25, 0.25)
    val lines: List<List<Word>> = frame.lines.mapIndexed { i, line -> wordsOf(line, i) }.filter { it.isNotEmpty() }
    val words: List<Word> = lines.flatten()
    val phrases: List<Phrase> = lines.flatMap(::phrasesOf)

    /** What stands level with a row of prices. */
    class Band(val lines: List<List<Word>>, val phrases: List<Phrase>)

    private val bands = HashMap<Pair<Double, Double>, Band>()

    fun band(top: Double, bottom: Double): Band = bands.getOrPut(top to bottom) {
        Band(lines.filter { line -> line.any { it.place.centerY in top..bottom } }, phrases.filter { p -> p.words.any { it.place.centerY in top..bottom } })
    }

    /** Words with nothing close before them in their line. */
    private val starts: List<Place> by lazy {
        lines.flatMap { line -> line.filterIndexed { i, w -> i == 0 || w.place.left - line[i - 1].place.right > w.place.height * 1.2 } }.map { it.place }
    }

    /** Where labels begin. If that is not [isSure], their prices may as well stand at the left end. */
    class Starts(val lefts: List<Double>, val isSure: Boolean)

    /**
     * Where the labels of one [row] of prices begin, from left to right, if the prices stand at the right end of them, away from
     * the name and the small print: each has print well to the left of it, and none begins over it. What is right of the last one,
     * if anything, has to be another label: all print is then one column to each price, and the next one begins as high up.
     */
    fun startsLeftOf(row: List<Place>): Starts? {
        val prices = row.sortedBy { it.left }
        val columns = prices.mapIndexed { i, price ->
            val h = price.height
            val level = starts.filter { it.centerY in price.top - h * 1.5..price.bottom + h * 0.4 }
            if (level.any { it.left in price.left - h..price.right - h * 0.2 && it.bottom < price.top + h * 0.2 }) return null
            val from = prices.getOrNull(i - 1)?.let { it.right - h * 0.2 } ?: (price.left - h * 11)
            level.filter { it.left > from && it.left < price.left - h }.sortedByDescending { it.left }.ifEmpty { return null }
        }
        val own = columns.mapIndexed { i, column -> column.zipWithNext().takeWhile { (a, b) -> a.left - b.left < prices[i].height * 0.6 }.map { it.second } + column.first() }
        val last = prices.last()
        val h = last.height
        val beyond = starts.filter { it.left in last.right - h * 0.2..last.right + h * 3 && it.centerY in last.top - h * 1.5..last.bottom + h * 0.4 }
        val begins = own.map { column -> column.minOf { it.left } }
        val next = beyond.filter { it.bottom > last.top }.minOfOrNull { it.left }
        if (next != null && mayStandLeft(prices, begins, next)) return Starts(begins, isSure = false)
        val isNextLabel = next == null ||
            abs(beyond.minOf { it.centerY } - columns.last().minOf { it.centerY }) < h * 0.3 && prices.indices.all { own[it].size == columns[it].size }
        return if (isNextLabel) Starts(begins, isSure = true) else null
    }

    /**
     * Whether [prices] may as well stand left of their own words: the row then begins with the end of a label whose price is outside
     * the picture. If not, it is the price of the label that begins at [next], right of the last one, that has to be outside.
     */
    private fun mayStandLeft(prices: List<Place>, begins: List<Double>, next: Double): Boolean {
        val h = prices.last().height
        val halfWidth = prices.map { it.width }.median() / 2
        val gap = prices.zip(begins.drop(1) + next) { price, begin -> begin - price.right }.min()
        return gap in h * 0.15..h * 1.2 &&
            (begins.first() - gap - halfWidth < 0 || next + prices.zip(begins) { price, begin -> price.left - begin }.median() + halfWidth < frame.width)
    }

    private fun wordsOf(line: OcrLine, number: Int): List<Word> =
        (line.words.ifEmpty { splitEvenly(line) })
            .filter { it.text.isNotBlank() && !isVertical(it) }
            .sortedBy { it.box.left }
            .mapIndexed { i, w -> Word(w.text.trim(), w.box, straighten(w.box), number, i) }

    private fun straighten(box: OcrBox): Place {
        val lift = slope * box.centerX
        val center = (box.top + box.bottom) / 2.0 - lift
        val height = max(box.height - abs(slope) * box.width, box.height * 0.5)
        return Place(box.left.toDouble(), center - height / 2, box.right.toDouble(), center + height / 2)
    }

    private fun isVertical(word: OcrWord) = word.text.length >= 3 && word.box.height > word.box.width * (if (word.text.length == 3) 2.2 else 1.5)

    private fun splitEvenly(line: OcrLine): List<OcrWord> {
        val perChar = line.box.width.toDouble() / max(1, line.text.length)
        return wordPattern.findAll(line.text).map { m ->
            val left = line.box.left + (m.range.first * perChar).toInt()
            val right = line.box.left + ((m.range.last + 1) * perChar).toInt()
            OcrWord(m.value, OcrBox(left, line.box.top, right, line.box.bottom))
        }.toList()
    }

    private fun phrasesOf(line: List<Word>): List<Phrase> {
        // Letter width, not height: when the recognizer runs neighbouring tags together, every word gets the height of
        // the whole sloping line.
        val letter = line.map { it.place.width / it.text.length }.median()
        val out = mutableListOf(mutableListOf(line.first()))
        for (word in line.drop(1)) {
            if (word.place.left - out.last().last().place.right > letter * 1.25) out += mutableListOf<Word>()
            out.last() += word
        }
        return out.map(::Phrase)
    }

    private companion object {
        private val wordPattern = Regex("\\S+")
        fun shelfSlope(lines: List<OcrLine>): Double? {
            val slopes = lines.mapNotNull { line ->
                val first = line.words.minByOrNull { it.box.left }?.box ?: return@mapNotNull null
                val last = line.words.maxByOrNull { it.box.left }?.box ?: return@mapNotNull null
                if (last.centerX - first.centerX < 3 * line.words.map { it.box.height.toDouble() }.median()) return@mapNotNull null
                // Baselines: word heights differ within a line, bottoms mostly do not. The box around a tilted word
                // reaches lowest at the word's lower end.
                val run = if (last.bottom > first.bottom) last.right - first.right else last.left - first.left
                if (run <= 0) null else Slope((last.bottom - first.bottom).toDouble() / run, run)
            }.sortedBy { it.value }
            // Long lines count for more: a pixel of rounding matters less on them.
            var left = slopes.sumOf { it.run } / 2
            return slopes.firstOrNull { left -= it.run; left < 0 }?.value
        }

        class Slope(val value: Double, val run: Int)
    }
}
