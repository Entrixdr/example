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
    private val slopes = lines.mapNotNull(::slopeOf).sortedBy { it.first }

    val rows: List<PrintedRow> = build(frame.width)

    private fun build(frameWidth: Int): List<PrintedRow> {
        val candidates = lines.map { it to endPrice(it.words) }
        val read = candidates.mapNotNull { (_, p) -> p?.takeIf { it.cents != null } }
        val unitPrices = read.mapNotNull { p -> read.firstOrNull { isRightOf(it.box, p.box) }?.let { p to it } }
        val column = priceColumn(read, unitPrices, frameWidth)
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
        val partner = alignColumns(rows.map { it.y }, priceYs, pitch)

        val placed = rows.indices.map { i ->
            rows[i].y to PrintedRow(rowWords(rows[i]), partner[i]?.let { sortedPrices[it] })
        }
        val used = partner.filterNotNull().toSet()
        val orphans = sortedPrices.indices.filter { it !in used }.map { priceYs[it] to PrintedRow(emptyList(), sortedPrices[it]) }
        return (placed + orphans).sortedBy { it.first }.map { it.second }
    }

    /** Leftmost centre a column price may have, and the centre beyond which loose letters are tax flags. */
    private fun priceColumn(
        prices: List<EndPrice>, unitPrices: List<Pair<EndPrice, EndPrice>>, frameWidth: Int,
    ): Pair<Double, Double>? {
        if (prices.isEmpty()) return null
        if (unitPrices.size >= 2) {
            val unit = median(unitPrices.map { it.first.box.centerX.toDouble() })!!
            val amount = median(unitPrices.map { it.second.box.centerX.toDouble() })!!
            return (unit + amount) / 2 to median(unitPrices.map { it.second.box.left.toDouble() })!!
        }
        val centers = prices.map { it.box.centerX.toDouble() }.sorted()
        val center = median(centers.drop(centers.size / 2))!!
        val width = median(prices.map { it.box.width.toDouble() })!!
        return (center - max(0.12 * frameWidth, 1.7 * width)) to center - width / 2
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

    private fun rowWords(row: LevelRow): List<OcrWord> = row.pieces.sortedBy { it.box.left }.flatMap { it.words }

    private fun pitchOf(priceYs: List<Double>): (Double) -> Double {
        val gaps = priceYs.zipWithNext { a, b -> (a + b) / 2 to b - a }.filter { it.second > 0.5 * textHeight }
        return { y -> median(gaps.sortedBy { abs(it.first - y) }.take(7).map { it.second }) ?: (1.15 * textHeight) }
    }

    private fun slopeOf(line: OcrLine): Pair<Int, Double>? {
        val first = line.words.first().box
        val last = line.words.last().box
        val run = last.centerX - first.centerX
        if (run < 3 * line.box.height) return null
        return line.box.centerY to ((last.centerY - first.centerY).toDouble() / run).coerceIn(-0.2, 0.2)
    }

    private fun slopeAt(y: Int): Double =
        median(slopes.sortedBy { abs(it.first - y) }.take(7).map { it.second }) ?: 0.0
}

/** Boxes for the words of a line that came without them, assuming evenly spaced characters. */
private fun wordsOf(line: OcrLine): List<OcrWord> {
    if (line.words.isNotEmpty()) return line.words.filter { it.text.isNotBlank() }
    val perCharacter = line.box.width.toDouble() / line.text.length.coerceAtLeast(1)
    return Regex("\\S+").findAll(line.text).map { m ->
        val left = line.box.left + (m.range.first * perCharacter).toInt()
        val right = line.box.left + ((m.range.last + 1) * perCharacter).toInt()
        OcrWord(m.value, line.box.copy(left = left, right = right))
    }.toList()
}

internal fun median(values: List<Double>): Double? = values.sorted().getOrNull(values.size / 2)

private const val SKIP_NAME = 0.25
private const val SKIP_PRICE = 0.9
private const val MAX_OFFSET = 0.8
private const val MAX_STRAY = 0.4

/**
 * For each row, the index of the price on it or null. Both lists are sorted. Costs are in row heights: being off,
 * and being off by a different amount than the row before.
 */
internal fun alignColumns(rows: List<Double>, prices: List<Double>, pitch: (Double) -> Double): List<Int?> {
    if (rows.isEmpty() || prices.isEmpty()) return rows.map { null }
    val cost = Array(rows.size) { DoubleArray(prices.size) { Double.POSITIVE_INFINITY } }
    val from = Array(rows.size) { arrayOfNulls<Pair<Int, Int>>(prices.size) }
    fun offset(i: Int, j: Int) = (prices[j] - rows[i]) / pitch(rows[i])
    for (i in rows.indices) for (j in prices.indices) {
        val here = offset(i, j)
        if (abs(here) > MAX_OFFSET) continue
        var best = i * SKIP_NAME + j * SKIP_PRICE
        for (pi in i - 1 downTo max(0, i - 15)) for (pj in j - 1 downTo max(0, j - 6)) {
            if (cost[pi][pj].isInfinite()) continue
            val c = cost[pi][pj] + (i - pi - 1) * SKIP_NAME + (j - pj - 1) * SKIP_PRICE + abs(here - offset(pi, pj))
            if (c < best) {
                best = c
                from[i][j] = pi to pj
            }
        }
        cost[i][j] = best + abs(here)
    }
    var end: Pair<Int, Int>? = null
    var least = Double.POSITIVE_INFINITY
    for (i in rows.indices) for (j in prices.indices) {
        val c = cost[i][j] + (rows.lastIndex - i) * SKIP_NAME + (prices.lastIndex - j) * SKIP_PRICE
        if (c < least) {
            least = c
            end = i to j
        }
    }
    val partner = arrayOfNulls<Int>(rows.size)
    while (end != null) {
        partner[end.first] = end.second
        end = from[end.first][end.second]
    }
    return dropStrays(partner.toList(), ::offset)
}

/** Unpairs a price that sits off the line its neighbours follow, or about as close to a row without a price. */
private fun dropStrays(partner: List<Int?>, offset: (Int, Int) -> Double): List<Int?> {
    val paired = partner.indices.filter { partner[it] != null }
    return partner.mapIndexed { i, j ->
        if (j == null) return@mapIndexed null
        val at = paired.indexOf(i)
        val around = (at - 3..at + 3).filter { it != at }.mapNotNull { paired.getOrNull(it) }
        val usual = median(around.map { offset(it, partner[it]!!) }) ?: 0.0
        val stray = abs(offset(i, j) - usual)
        val rival = listOf(i - 1, i + 1).filter { it in partner.indices && partner[it] == null }
            .minOfOrNull { abs(offset(it, j) - usual) } ?: Double.POSITIVE_INFINITY
        j.takeIf { stray <= MAX_STRAY && rival - stray > 0.2 }
    }
}
