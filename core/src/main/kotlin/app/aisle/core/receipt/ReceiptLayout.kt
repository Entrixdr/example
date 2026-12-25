package app.aisle.core.receipt

import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.core.OcrLine
import app.aisle.core.OcrWord
import kotlin.math.abs
import kotlin.math.max

/** One printed row: the words left of the price column, and the amount in it. */
internal data class PrintedRow(val words: List<OcrWord>, val price: EndPrice?) {
    val text: String get() = words.joinToString(" ") { it.text }
}

private class Piece(val words: List<OcrWord>, val box: OcrBox)

/** [y] is where the row would sit at the shared reference x if the paper were level. */
private class LevelRow(val pieces: MutableList<Piece>, var y: Double)

/**
 * Rebuilds printed rows from recognizer lines. Names and prices come back separately and paper slopes and curls, so
 * the two columns are aligned as sequences: order is kept and the vertical offset may only change slowly.
 */
internal class ReceiptLayout(frame: OcrFrame) {
    private val lines = frame.lines.map { it.copy(words = wordsOf(it)) }.filter { it.words.isNotEmpty() }
    private val textHeight = median(lines.map { it.box.height.toDouble() }) ?: 1.0
    private val slopes = lines.mapNotNull(::slopeOf).sortedBy { it.y }

    val rows: List<PrintedRow> = build()

    private fun build(): List<PrintedRow> {
        val candidates = lines.map { it to endPrice(it.words) }
        val read = candidates.mapNotNull { (_, p) -> p?.takeIf { it.cents != null } }
        val unitPrices = read.mapNotNull { p -> read.firstOrNull { isRightOf(it.box, p.box) }?.let { p to it } }
        val column = priceColumn(read, unitPrices)
        val pieces = mutableListOf<Piece>()
        val prices = mutableListOf<EndPrice>()
        for ((line, price) in candidates) {
            val inColumn = price != null && column != null && price.box.centerX >= column.first &&
                unitPrices.none { it.first === price }
            if (inColumn) prices += price
            val words = if (inColumn) price.before else line.words
            if (words.none { w -> w.text.any(Char::isLetterOrDigit) }) continue
            pieces += Piece(words, words.map { it.box }.reduce(::union))
        }
        val names = pieces.filter { column == null || it.box.centerX < column.second }
        if (names.isEmpty()) return prices.sortedBy { it.box.centerY }.map { PrintedRow(emptyList(), it) }

        val reference = median(names.map { it.box.centerX.toDouble() })!!
        val level = { box: OcrBox -> box.centerY + slopeAt(box.centerY) * (reference - box.centerX) }
        val sortedPrices = prices.sortedBy { level(it.box) }
        val priceYs = sortedPrices.map { level(it.box) }
        val pitch = pitchOf(priceYs)
        val rows = groupIntoRows(names, level, pitch)
            .filter { row -> column == null || startsAtLeft(row, names, column.second) }
        val partner = alignColumns(rows.map { it.y }, priceYs, pitch, rows.map(::costWithoutPrice))

        val placed = rows.indices.map { i ->
            rows[i].y to PrintedRow(rowWords(rows[i]), partner[i]?.let { sortedPrices[it] })
        }
        val used = partner.filterNotNull().toSet()
        val orphans = sortedPrices.indices.filter { it !in used }.map { priceYs[it] to PrintedRow(emptyList(), sortedPrices[it]) }
        return (placed + orphans).sortedBy { it.first }.map { it.second }
    }

    /** Leftmost centre a column price may have, and the centre beyond which loose letters are tax flags. */
    private fun priceColumn(prices: List<EndPrice>, unitPrices: List<Pair<EndPrice, EndPrice>>): Pair<Double, Double>? {
        if (prices.isEmpty()) return null
        if (unitPrices.size >= 2) {
            val unit = median(unitPrices.map { it.first.box.centerX.toDouble() })!!
            val amount = median(unitPrices.map { it.second.box.centerX.toDouble() })!!
            return (unit + amount) / 2 to median(unitPrices.map { it.second.box.left.toDouble() })!!
        }
        val centers = prices.map { it.box.centerX.toDouble() }.sorted()
        val center = median(centers.drop(centers.size / 2))!!
        val width = median(prices.map { it.box.width.toDouble() })!!
        val paper = lines.map { it.box.left }.sorted().let { it[it.size / 10] }..lines.maxOf { it.box.right }
        return (center - max(0.12 * (paper.last - paper.first), 1.7 * width)) to center - width / 2
    }

    private fun isRightOf(right: OcrBox, left: OcrBox): Boolean {
        if (right.left < left.right) return false
        val rise = slopeAt(left.centerY) * (right.centerX - left.centerX)
        return abs(right.centerY - left.centerY - rise) < 0.5 * textHeight
    }

    private fun startsAtLeft(row: LevelRow, names: List<Piece>, priceLeft: Double): Boolean {
        val nameLeft = median(names.map { it.box.left.toDouble() })!!
        return row.pieces.minOf { it.box.left } <= nameLeft + (priceLeft - nameLeft) / 2
    }

    private fun groupIntoRows(names: List<Piece>, level: (OcrBox) -> Double, pitch: (Double) -> Double): List<LevelRow> {
        val rows = mutableListOf<LevelRow>()
        for (piece in names.sortedBy { level(it.box) }) {
            val y = level(piece.box)
            val row = rows.takeLast(3)
                .filter { r -> abs(r.y - y) < 0.4 * pitch(y) && r.pieces.none { overlaps(it.box, piece.box) } }
                .minByOrNull { abs(it.y - y) }
            if (row == null) {
                rows += LevelRow(mutableListOf(piece), y)
            } else {
                row.pieces += piece
                val widest = row.pieces.maxBy { it.box.width }
                row.y = level(widest.box)
            }
        }
        return rows.sortedBy { it.y }
    }

    private fun overlaps(a: OcrBox, b: OcrBox): Boolean =
        minOf(a.right, b.right) - maxOf(a.left, b.left) > 0.2 * minOf(a.width, b.width)

    /** Totals always have an amount, quantity rows hardly ever. */
    private fun costWithoutPrice(row: LevelRow): Double {
        val text = rowWords(row).joinToString(" ") { it.text }
        return when (kindOf(text)) {
            RowKind.SUBTOTAL, RowKind.TAX, RowKind.TOTAL, RowKind.TENDER -> SKIP_TOTAL
            else -> if (quantityRow(text) != null) SKIP_QUANTITY else SKIP_NAME
        }
    }

    private fun rowWords(row: LevelRow): List<OcrWord> = row.pieces.sortedBy { it.box.left }.flatMap { it.words }

    private fun pitchOf(priceYs: List<Double>): (Double) -> Double {
        val gaps = priceYs.zipWithNext { a, b -> (a + b) / 2 to b - a }.filter { it.second > 0.5 * textHeight }
        // Rows without a price leave double gaps, so the middle gap can be too wide.
        return { y ->
            val near = gaps.sortedBy { abs(it.first - y) }.take(7).map { it.second }.sorted()
            near.getOrNull(near.size / PITCH_RANK) ?: (1.15 * textHeight)
        }
    }

    private class Slope(val y: Int, val rise: Double, val run: Int)

    private fun slopeOf(line: OcrLine): Slope? {
        val first = line.words.first().box
        val last = line.words.last().box
        val run = last.centerX - first.centerX
        if (run < 1.2 * line.box.height) return null
        return Slope(line.box.centerY, ((last.centerY - first.centerY).toDouble() / run).coerceIn(-0.2, 0.2), run)
    }

    /** Longer lines say more: over a short one a descender alone looks like a slope. */
    private fun slopeAt(y: Int): Double {
        val near = slopes.sortedBy { abs(it.y - y) }.take(9).sortedBy { it.rise }
        var left = near.sumOf { it.run } / 2.0
        return near.firstOrNull { s -> left -= s.run; left <= 0 }?.rise ?: 0.0
    }
}

/**
 * The words of a line. The recognizer leaves some marks out of its words that are in its line, the minus of "4.00-"
 * among them, so the line decides what was read and the words where. Without words, characters are taken as evenly spaced.
 */
private fun wordsOf(line: OcrLine): List<OcrWord> {
    val words = line.words.filter { it.text.isNotBlank() }
    val texts = line.text.split(' ').filter { it.isNotBlank() }
    if (words.isNotEmpty() && (texts == words.map { it.text } || texts.none { t -> t.any { it in "-\u2013\u2014" } })) return words
    if (words.isNotEmpty() && texts.size == words.size) return words.zip(texts) { word, text -> word.copy(text = text) }
    val perCharacter = line.box.width.toDouble() / line.text.length.coerceAtLeast(1)
    return Regex("\\S+").findAll(line.text).map { m ->
        val left = line.box.left + (m.range.first * perCharacter).toInt()
        val right = line.box.left + ((m.range.last + 1) * perCharacter).toInt()
        OcrWord(m.value, line.box.copy(left = left, right = right))
    }.toList()
}

internal fun median(values: List<Double>): Double? = values.sorted().getOrNull(values.size / 2)

private const val PITCH_RANK = 3
private const val SKIP_NAME = 0.25
private const val SKIP_TOTAL = 0.8
private const val SKIP_QUANTITY = 0.05
private const val SKIP_PRICE = 0.6
private const val MAX_OFFSET = 1.6
private const val OFFSET = 0.2
private const val SHORT_LIST = 3.0
private const val MAX_STRAY = 0.6
private const val RIVAL = 0.7

/**
 * For each row, the index of the price on it or null. Both lists are sorted. Costs are in row heights: being off,
 * and being off by a different amount than the row before. A price that another alignment of about the same cost
 * would put on a different row is left out, because where the paper folds a whole run of prices can slip by one.
 */
internal fun alignColumns(
    rows: List<Double>, prices: List<Double>, pitch: (Double) -> Double, withoutPrice: List<Double>,
): List<Int?> {
    if (rows.isEmpty() || prices.isEmpty()) return rows.map { null }
    val pitches = rows.map(pitch)
    val skipped = withoutPrice.runningFold(0.0) { sum, c -> sum + c }
    // Few rows weigh little together, yet must not slip any more easily than many.
    val away = max(OFFSET, SHORT_LIST / prices.size)
    fun offset(i: Int, j: Int) = (prices[j] - rows[i]) / pitches[i]
    fun step(i: Int, j: Int, ni: Int, nj: Int) =
        skipped[ni] - skipped[i + 1] + (nj - j - 1) * SKIP_PRICE + abs(offset(ni, nj) - offset(i, j))

    val pairs = rows.indices.flatMap { i -> prices.indices.filter { j -> abs(offset(i, j)) <= MAX_OFFSET }.map { i to it } }
    val until = Array(rows.size) { DoubleArray(prices.size) { Double.POSITIVE_INFINITY } }
    val after = Array(rows.size) { DoubleArray(prices.size) { Double.POSITIVE_INFINITY } }
    val from = Array(rows.size) { arrayOfNulls<Pair<Int, Int>>(prices.size) }
    for ((i, j) in pairs) {
        var best = skipped[i] + j * SKIP_PRICE
        for (pi in i - 1 downTo max(0, i - 15)) for (pj in j - 1 downTo max(0, j - 6)) {
            if (until[pi][pj].isInfinite()) continue
            val c = until[pi][pj] + step(pi, pj, i, j)
            if (c < best) {
                best = c
                from[i][j] = pi to pj
            }
        }
        until[i][j] = best + away * abs(offset(i, j))
    }
    for ((i, j) in pairs.asReversed()) {
        var best = skipped.last() - skipped[i + 1] + (prices.lastIndex - j) * SKIP_PRICE
        for (ni in i + 1..minOf(rows.lastIndex, i + 15)) for (nj in j + 1..minOf(prices.lastIndex, j + 6)) {
            if (after[ni][nj].isInfinite()) continue
            best = minOf(best, after[ni][nj] + away * abs(offset(ni, nj)) + step(i, j, ni, nj))
        }
        after[i][j] = best
    }
    fun through(i: Int, j: Int) = until[i][j] + after[i][j]
    var end = pairs.minByOrNull { (i, j) ->
        until[i][j] + skipped.last() - skipped[i + 1] + (prices.lastIndex - j) * SKIP_PRICE
    }
    val partner = arrayOfNulls<Int>(rows.size)
    while (end != null) {
        partner[end.first] = end.second
        end = from[end.first][end.second]
    }
    val paired = partner.indices.filter { partner[it] != null }
    return partner.mapIndexed { i, j ->
        if (j == null) return@mapIndexed null
        val least = through(i, j)
        val rival = rows.indices.filter { it != i }.minOfOrNull { through(it, j) } ?: Double.POSITIVE_INFINITY
        val at = paired.indexOf(i)
        val around = (at - 3..at + 3).filter { it != at }.mapNotNull { paired.getOrNull(it) }
        val usual = median(around.map { offset(it, partner[it]!!) }) ?: 0.0
        j.takeIf { rival - least > RIVAL && abs(offset(i, j) - usual) <= MAX_STRAY }
    }
}
