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
    /** Price of one package. For "2 for $5" with no single price, this is the per-package share, rounded up. */
    val priceCents: Long,
    val size: PackSize?,
    val printedUnitPrice: UnitPrice?,
    val multiBuy: MultiBuy?,
    val box: OcrBox,
    val quality: ReadQuality,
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
