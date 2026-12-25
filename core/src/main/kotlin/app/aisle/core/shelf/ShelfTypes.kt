package app.aisle.core.shelf

import app.aisle.core.CartMath
import app.aisle.core.MultiBuy
import app.aisle.core.OcrBox
import app.aisle.core.PackSize
import app.aisle.core.SizeUnit
import app.aisle.core.UnitPrice

enum class ReadQuality {
    /** Everything read agrees with everything else. */
    GOOD,

    /** Something disagrees (such as the printed unit price) or looks odd. Shown with a "check the tag" note. */
    DOUBTFUL,
}

/** The [words] a tag was read from. [slope] is how much the shelf drops towards the right, null when the text did not tell. */
data class TagPrint(
    val price: OcrBox,
    val words: List<OcrBox>,
    val slope: Double?,
    /** False when it has two prices and nothing says why. One may be from the next label. */
    val isOneLabel: Boolean = true,
) {
    internal operator fun plus(other: TagPrint) = copy(words = words + other.words)
    fun map(change: (OcrBox) -> OcrBox) = copy(price = change(price), words = words.map(change))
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
    /** Null when only [box] is known. */
    val print: TagPrint? = null,
    /** What was read as the name, where [name] is from the product list instead. */
    val readAs: String? = null,
    /** A kilo or a pound when [priceCents] is for that much of something weighed at the till. */
    val soldPer: SizeUnit? = null,
    /** Of an offer like "3 for 2" the 2: how many are paid for, whatever one costs. [multiBuy] is what that comes to. */
    val paidFor: Int? = null,
) {
    /** False when [priceCents] does not tell what one costs: it is only the share of an offer, or for a kilo. */
    val isPriceOfOne: Boolean get() = soldPer == null && (multiBuy == null || priceCents != CartMath.lineCents(1, null, multiBuy))
}

/** A tag with the price per unit used for ranking. */
data class RankedTag(
    val tag: ShelfTag,
    /** Effective unit price, best offer included. Null when neither a size nor a printed unit price was read. */
    val unitPrice: UnitPrice?,
    val isBest: Boolean,
)

/** Cheapest per unit first within the most common dimension; other dimensions, then tags without a unit price, follow. */
data class ShelfComparison(val ranked: List<RankedTag>)
