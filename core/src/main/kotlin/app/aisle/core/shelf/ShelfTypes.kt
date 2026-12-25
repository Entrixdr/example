package app.aisle.core.shelf

import app.aisle.core.MultiBuy
import app.aisle.core.OcrBox
import app.aisle.core.PackSize
import app.aisle.core.UnitPrice

enum class ReadQuality {
    /** Everything read agrees with everything else. */
    GOOD,

    /** Something disagrees (such as the printed unit price) or looks odd. Shown with a "check the tag" note. */
    DOUBTFUL,
}

/** One price tag as read from one frame. */
data class ShelfTag(
    /** Best guess at the product name; empty when none was readable. */
    val name: String,
    /**
     * What anyone pays for one package: the sale price if there is one, else the regular price. For "2 for $5" with
     * no single price, this is the per-package share, rounded up. When only a member price was readable, that price.
     */
    val priceCents: Long,
    val size: PackSize?,
    val printedUnitPrice: UnitPrice?,
    val multiBuy: MultiBuy?,
    val box: OcrBox,
    val quality: ReadQuality,
    /** Lower price that needs a store card or membership ("Member Price", "with Prime"), when it was printed. */
    val memberPriceCents: Long? = null,
    /** The price itself read clearly: it is [ReadQuality.DOUBTFUL] only because nothing else on the tag could be read. */
    val isBare: Boolean = false,
)

/** A tag with the price per unit used for ranking. */
data class RankedTag(
    val tag: ShelfTag,
    /** Effective unit price, best offer included. Null when neither a size nor a printed unit price was read. */
    val unitPrice: UnitPrice?,
    val isBest: Boolean,
)

/** Cheapest per unit first within the most common dimension; other dimensions, then tags without a unit price, follow. */
data class ShelfComparison(val ranked: List<RankedTag>)
