package app.aisle.core.shelf

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** A slanted line between two tags. Tags lean when the shelf is photographed from the side. */
internal data class Cut(val x: Double, val lean: Double, val level: Double, val width: Double, val crossed: Int) {
    fun xAt(y: Double) = x + lean * (y - level)
}

/**
 * Something that must be a tag of its own: a price, or a number cut off by a neighbour or the photo's edge.
 * [isExtra]: an offer or a card price, which may stand above or below the price on the same label.
 */
internal class Anchor(val place: Place, val amount: Amount?, val isExtra: Boolean = false) {
    val height: Double get() = place.height
}

/** The part of the page that belongs to one anchor. [endsLabel]: whether the price stands at the right end of its label, null if it may as well begin it. */
internal class Region(val anchor: Anchor, val left: Cut, val right: Cut, val top: Double, val bottom: Double, val endsLabel: Boolean?) {
    fun holds(place: Place): Boolean {
        val y = place.centerY
        return y in top..bottom && place.centerX > left.xAt(y) && place.centerX < right.xAt(y)
    }

    fun holds(words: List<Word>) = words.all { holds(it.place) }
}

/** Splits rows of prices into tags by looking for the empty strips between them. */
internal class TagRegions(private val page: TagPage, private val startsLabel: (Phrase) -> Boolean, private val score: (Region) -> Double) {

    /**
     * Splits every row, largest prices first. [walls] are things that already belong to another tag; [onRow] reports the
     * regions of one row and returns what they claimed.
     */
    fun split(anchors: List<Anchor>, walls: List<Place>, onRow: (List<Region>) -> List<Place>) {
        val claimed = walls.toMutableList()
        val rows = rowsOf(anchors).sortedByDescending { row -> row.map { it.height }.median() }
        for (row in rows) {
            val walled = claimed + rows.filter { it !== row }.flatten().map { it.place }
            val others = anchors - row.toSet()
            for (part in betweenWalls(row, walled)) claimed += onRow(splitRow(part, walled, others))
        }
    }

    /** Where the label of the [lower] of two prices above each other begins, if both have one: at the first name below the [upper] price. */
    private fun border(upper: Anchor, lower: Anchor): Double? {
        if (upper.isExtra || lower.isExtra || upper.place.overlapX(lower.place) <= 0 || min(upper.height, lower.height) < max(upper.height, lower.height) * ALIKE) return null
        return page.phrases.filter {
            it.place.centerY > upper.place.bottom && it.place.centerY < lower.place.centerY && it.place.left < lower.place.right &&
                it.place.right > lower.place.left - SIDE_REACH * lower.height && startsLabel(it)
        }.minOfOrNull { it.place.top }
    }

    /** Neighbours with another tag between them do not share a gap. */
    private fun betweenWalls(row: List<Anchor>, walls: List<Place>): List<List<Anchor>> {
        val parts = mutableListOf(mutableListOf(row.first()))
        for ((a, b) in row.zipWithNext()) {
            val h = max(a.height, b.height)
            val level = min(a.place.centerY, b.place.centerY) - h..max(a.place.centerY, b.place.centerY) + h
            if (walls.any { it.centerY in level && it.left >= a.place.right && it.right <= b.place.left }) parts += mutableListOf<Anchor>()
            parts.last() += b
        }
        return parts
    }

    private fun rowsOf(anchors: List<Anchor>): List<List<Anchor>> {
        val rows = mutableListOf<MutableList<Anchor>>()
        for (anchor in anchors.sortedBy { it.place.centerY }) {
            val row = rows.firstOrNull { row -> row.any { abs(it.place.centerY - anchor.place.centerY) < max(it.height, anchor.height) } }
            if (row != null) row += anchor else rows += mutableListOf(anchor)
        }
        return rows.map { row -> row.sortedBy { it.place.left } }
    }

    private fun splitRow(row: List<Anchor>, walls: List<Place>, others: List<Anchor>): List<Region> {
        val tops = row.map { a ->
            val top = a.place.top - TOP_REACH * a.height
            others.filter { it.place.bottom in top - BOTTOM_REACH * it.height..a.place.top }.mapNotNull { border(it, a) }.maxOrNull()?.coerceAtLeast(top) ?: top
        }
        val bottoms = row.map { a ->
            val bottom = a.place.bottom + BOTTOM_REACH * a.height
            others.filter { it.place.top in a.place.bottom..bottom + TOP_REACH * it.height }.mapNotNull { border(a, it) }.minOrNull()?.coerceAtMost(bottom) ?: bottom
        }
        val found = page.startsLeftOf(row.map { it.place })
        val endsLabel = if (found?.isSure == false) null else found != null
        val starts = found?.takeIf { it.isSure }?.lefts
        fun wall(i: Int, leftSide: Boolean): Double {
            val anchor = row[i]
            val reach = if (leftSide) min(anchor.place.left - SIDE_REACH * anchor.height, starts?.let { it[i] - anchor.height } ?: Double.MAX_VALUE)
            else anchor.place.right + SIDE_REACH * anchor.height
            val blocking = walls.filter { it.centerY in tops[i]..bottoms[i] }
            return if (leftSide) max(reach, blocking.filter { it.right <= anchor.place.left }.maxOfOrNull { it.right } ?: reach)
            else min(reach, blocking.filter { it.left >= anchor.place.right }.minOfOrNull { it.left } ?: reach)
        }

        // gaps[i] lies left of row[i]; the last one lies right of the last anchor.
        val gaps = (0..row.size).map { i ->
            val before = row.getOrNull(i - 1)
            val after = row.getOrNull(i)
            val from = before?.place?.right ?: wall(i, true)
            val to = after?.place?.left ?: wall(i - 1, false)
            val height = listOfNotNull(before, after).map { it.height }.average()
            val level = listOfNotNull(before, after).map { it.place.centerY }.average()
            val top = listOfNotNull(tops.getOrNull(i - 1), tops.getOrNull(i)).min()
            val bottom = listOfNotNull(bottoms.getOrNull(i - 1), bottoms.getOrNull(i)).max()
            cuts(from, to, level, top, bottom, height)
        }
        // What is right of a price that ends its label is on the next one.
        val ends = row.indices.map { i ->
            if (starts != null) gaps[i + 1].filter { it.crossed == 0 }.minOfOrNull { it.x + row[i].height * 0.3 } else null
        }

        // Best total over the row; best[r] is the best split so far whose last region ends at right cut r.
        var best: List<Pair<Double, List<Region>>> = gaps[0].map { 0.0 to emptyList() }
        for (i in row.indices) {
            val anchor = row[i]
            best = gaps[i + 1].map { right ->
                val isBeyond = ends[i]?.let { right.x > it } == true
                gaps[i].indices.flatMap { l ->
                    val left = gaps[i][l]
                    // The region may start right of where the previous one ended, leaving stray text to neither.
                    val previous = gaps[i].indices.filter { gaps[i][it].x <= left.x + 1e-6 }.maxBy { best[it].first }
                    val region = Region(anchor, left, right, tops[i], bottoms[i], endsLabel)
                    listOf(best[previous].first + total(region) - (if (isBeyond) 20.0 else 0.0) to best[previous].second + region)
                }.maxBy { it.first }
            }
        }
        return best.maxBy { it.first }.second
    }

    private fun total(region: Region): Double {
        val h = region.anchor.height
        fun edge(cut: Cut) = min(cut.width / h, 2.0) * 0.6 - cut.crossed * 2.5 - abs(cut.lean) * 0.5
        val width = region.right.x - region.left.x
        return score(region) + edge(region.left) + edge(region.right) - 0.05 * width / h
    }

    private fun cuts(from: Double, to: Double, level: Double, top: Double, bottom: Double, height: Double): List<Cut> {
        if (to <= from) return listOf(Cut((from + to) / 2, 0.0, level, 0.0, 0))
        val nearby = page.phrases.filter { it.place.centerY in top..bottom && it.height < height * 1.3 }
        val found = LEANS.flatMap { lean ->
            val spans = nearby.map { p ->
                val shift = lean * (p.place.centerY - level)
                (p.place.left - shift) to (p.place.right - shift)
            }.filter { it.second > from && it.first < to }
            val edges = (spans.flatMap { listOf(it.first, it.second) }.filter { it > from && it < to } + from + to).distinct().sorted()
            edges.zipWithNext().filter { (a, b) -> b - a > height * 0.12 }.map { (a, b) ->
                val middle = (a + b) / 2
                Cut(middle, lean, level, b - a, spans.count { it.first < middle && it.second > middle })
            }
        }
        val kept = mutableListOf<Cut>()
        for (cut in found.sortedByDescending { min(it.width / height, 2.0) - it.crossed * 3 - abs(it.lean) }) {
            if (kept.size >= MAX_CUTS) break
            if (kept.none { abs(it.x - cut.x) < max(it.width, cut.width) / 2 }) kept += cut
        }
        return kept.ifEmpty { listOf(Cut((from + to) / 2, 0.0, level, 0.0, 1)) }.sortedBy { it.x }
    }

    private companion object {
        const val TOP_REACH = 3.5
        const val BOTTOM_REACH = 1.7
        const val SIDE_REACH = 8.0

        /** Prices of two labels above each other are about this much alike in size. */
        const val ALIKE = 0.7
        const val MAX_CUTS = 8
        val LEANS = listOf(0.0, -0.1, 0.1, -0.2, 0.2, -0.3, 0.3)
    }
}
