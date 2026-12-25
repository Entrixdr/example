package app.aisle.core.shelf

import app.aisle.core.Dimension
import app.aisle.core.OcrBox
import app.aisle.core.SizeUnit
import app.aisle.core.UnitPrice
import app.aisle.core.itemKey
import kotlin.math.min

/** Ranks tags by what a unit of the product costs, comparing only like with like. */
object ShelfComparer {
    /** Prices closer than this share the star: smaller differences are rounding on the tag. */
    private const val TIE = 0.005

    private val americanUnits = setOf(SizeUnit.OZ, SizeUnit.LB, SizeUnit.FL_OZ, SizeUnit.PT, SizeUnit.QT, SizeUnit.GAL)

    /** Grams, millilitres or pieces. Anything outside is a misread, and would win or lose every comparison. */
    private val possibleSizes = 0.01..100_000.0

    private class Priced(val tag: ShelfTag, val centsPerBase: Double, val unit: SizeUnit)

    fun rank(tags: List<ShelfTag>, useMemberPrices: Boolean): ShelfComparison {
        val products = withoutRepeats(tags)
        val priced = products.mapNotNull { priced(it, useMemberPrices) }
        val groups = priced.groupBy { it.unit.dimension }.values.sortedByDescending { it.size }
        val comparable = groups.flatMap(::rankAlike)
        val rest = inShelfOrder(products.filter { tag -> priced.none { it.tag === tag } }) { it.box }
        return ShelfComparison(comparable + rest.map { RankedTag(it, unitPrice = null, isBest = false) })
    }

    /** Several labels for one product are one choice. The one with the most on it stays. */
    private fun withoutRepeats(tags: List<ShelfTag>): List<ShelfTag> {
        fun detail(t: ShelfTag) = listOf(t.quality == ReadQuality.GOOD, t.size != null, t.printedUnitPrice != null).count { it }
        val kept = mutableListOf<ShelfTag>()
        for (tag in tags) {
            val at = kept.indexOfFirst { isRepeat(it, tag) }
            if (at < 0) kept += tag else if (detail(tag) > detail(kept[at])) kept[at] = tag
        }
        return kept
    }

    internal fun isRepeat(a: ShelfTag, b: ShelfTag): Boolean {
        // When only one of them has its name from the product list, what was read is what they have in common.
        val isListed = a.readAs != null && b.readAs != null
        fun name(tag: ShelfTag) = itemKey(if (isListed) tag.name else tag.readAs ?: tag.name)
        return name(a).isNotEmpty() && name(a) == name(b) && a.priceCents == b.priceCents && a.memberPriceCents == b.memberPriceCents &&
            a.multiBuy == b.multiBuy && (a.size == null || b.size == null || a.size == b.size)
    }

    private fun rankAlike(group: List<Priced>): List<RankedTag> {
        val american = group.count { it.unit in americanUnits } * 2 > group.size
        val common = when (group.first().unit.dimension) {
            Dimension.WEIGHT -> if (american) UnitPrice(0.0, SizeUnit.OZ) else UnitPrice(0.0, SizeUnit.G, 100.0)
            Dimension.VOLUME -> if (american) UnitPrice(0.0, SizeUnit.FL_OZ) else UnitPrice(0.0, SizeUnit.ML, 100.0)
            Dimension.COUNT -> UnitPrice(0.0, SizeUnit.COUNT)
        }
        val certain = group.filter { it.tag.quality == ReadQuality.GOOD }
        // One that is certain says nothing about a doubtful one that is cheaper.
        val best = certain.minOfOrNull { it.centsPerBase }?.takeIf { best -> group.size >= 2 && (certain.size >= 2 || group.none { it.centsPerBase < best }) }
        return group.sortedBy { it.centsPerBase }.map {
            RankedTag(
                tag = it.tag,
                unitPrice = common.copy(cents = it.centsPerBase * common.per * common.unit.toBase),
                isBest = best != null && it.tag.quality == ReadQuality.GOOD && it.centsPerBase <= best * (1 + TIE),
            )
        }
    }

    private fun priced(tag: ShelfTag, useMemberPrices: Boolean): Priced? {
        // Without the card, nobody knows what this costs.
        if (!useMemberPrices && tag.memberPriceCents == tag.priceCents) return null
        val share = tag.multiBuy?.takeIf { it.quantity > 0 && it.totalCents > 0 }?.let { it.totalCents.toDouble() / it.quantity }
        val anyone = min(tag.priceCents.toDouble(), share ?: Double.MAX_VALUE)
        val effective = min(anyone, tag.memberPriceCents?.takeIf { useMemberPrices }?.toDouble() ?: Double.MAX_VALUE)
        val printed = tag.printedUnitPrice
        val size = tag.size?.let { size -> printed?.let { matchDimension(size, it) } ?: size }
        return when {
            effective <= 0 -> null
            size != null && size.baseAmount in possibleSizes -> Priced(tag, effective / size.baseAmount, size.unit)
            // Unit prices are printed for a single pack. Whether they are for the card price cannot be told without a size.
            printed != null && printed.centsPerBase > 0 && printed.centsPerBase.isFinite() -> Priced(tag, printed.centsPerBase * anyone / tag.priceCents, printed.unit)
            else -> null
        }
    }
}

/** Row by row from the top, each from left to right. */
internal fun <T> inShelfOrder(things: List<T>, box: (T) -> OcrBox): List<T> {
    val rows = mutableListOf<MutableList<T>>()
    for (thing in things.sortedBy { box(it).centerY }) {
        val b = box(thing)
        val row = rows.lastOrNull()?.takeIf { row -> row.any { b.centerY < box(it).bottom && box(it).centerY > b.top } }
        if (row != null) row += thing else rows += mutableListOf(thing)
    }
    return rows.flatMap { row -> row.sortedBy { box(it).left } }
}
