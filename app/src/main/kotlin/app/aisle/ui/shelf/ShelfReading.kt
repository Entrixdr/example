package app.aisle.ui.shelf

import androidx.compose.ui.geometry.Rect
import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.core.shelf.ListedProduct
import app.aisle.core.shelf.ReadQuality
import app.aisle.core.shelf.SeenBarcode
import app.aisle.core.shelf.ShelfComparer
import app.aisle.core.shelf.ShelfTag
import app.aisle.core.shelf.ShelfTagParser
import app.aisle.core.shelf.ShelfTracker
import app.aisle.core.shelf.withProducts
import app.aisle.data.SeenProduct
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Where a box of the picture that was read is on the screen. */
interface OnScreen {
    fun map(box: OcrBox): Rect

    /** False for what the camera sees beyond the edges of the view. */
    fun shows(box: OcrBox): Boolean
}

/** A photo as text. [scale] is how much larger or smaller to make it before reading; boxes come back in that size. */
fun interface PhotoText {
    suspend fun read(scale: Double): OcrFrame
}

/** The picture a frame of text came from. */
fun interface LivePicture {
    /** Copies it, since it is gone once the frame has been dealt with. */
    fun keep(): KeptPicture
}

/** A picture to find barcodes in, with their boxes in the same pixels as the text. */
fun interface KeptPicture {
    suspend fun barcodes(): List<SeenBarcode>
}

/** What a set of tags looks like in the list and on the picture. [tags] has the tag behind each mark. */
class Reading(val results: ShelfResults, val tags: Map<String, ShelfTag>) {
    fun outlines(where: (OcrBox) -> Rect): List<Outline> =
        results.rows.map { row -> Outline(row.mark, where(tags.getValue(row.mark).box), row.note.isBest) }

    companion object {
        val NOTHING = Reading(ShelfResults(), emptyMap())
    }
}

fun readingOf(tags: List<ShelfTag>, hasCard: Boolean): Reading {
    val ranked = ShelfComparer.rank(tags, useMemberPrices = hasCard).ranked
    val (compared, rest) = ranked.partition { it.unitPrice != null }
    val byMark = mutableMapOf<String, ShelfTag>()
    val groups = compared.groupBy { it.unitPrice!!.dimension }.map { (dimension, group) ->
        // The one to beat, whether or not it got the star.
        val sure = group.indexOfFirst { it.tag.quality == ReadQuality.GOOD }
        ShelfGroup(
            dimension,
            group.mapIndexed { i, r ->
                val doubtful = r.tag.quality == ReadQuality.DOUBTFUL
                val note = when {
                    r.isBest -> if (sure > 0) RowNote.BEST_OF_CLEAR else RowNote.BEST
                    !doubtful -> RowNote.NONE
                    i < sure -> RowNote.CHECK_TAG_MAYBE_BEST
                    else -> RowNote.CHECK_TAG
                }
                val mark = (byMark.size + 1).toString()
                byMark[mark] = r.tag
                rowOf(mark, r.tag, hasCard, note).copy(unitPrice = r.unitPrice)
            },
        )
    }
    val notCompared = rest.mapIndexed { i, r ->
        val mark = letters(i)
        byMark[mark] = r.tag
        rowOf(mark, r.tag, hasCard, if (r.tag.quality == ReadQuality.DOUBTFUL) RowNote.CHECK_TAG else RowNote.NONE)
    }
    return Reading(ShelfResults(groups, notCompared), byMark)
}

private fun rowOf(mark: String, tag: ShelfTag, hasCard: Boolean, note: RowNote) = ShelfRow(
    mark = mark,
    name = tag.name,
    priceCents = tag.priceFor(hasCard),
    size = tag.size,
    unitPrice = null,
    offer = tag.multiBuy,
    card = tag.memberPriceCents?.let { CardPrice(it, tag.priceCents.takeIf { p -> p != it }, hasCard) },
    note = note,
    paidFor = tag.paidFor,
    soldPer = tag.soldPer,
)

/** A, B, ... Z, AA, AB. */
private fun letters(i: Int): String = (if (i >= 26) letters(i / 26 - 1) else "") + ('A' + i % 26)

/** Null when the price is only for card holders and this shopper is not one. */
fun ShelfTag.priceFor(hasCard: Boolean): Long? = when {
    hasCard && memberPriceCents != null -> memberPriceCents
    memberPriceCents == priceCents -> null
    else -> priceCents
}

/** What one costs this shopper. Null as well when the tag only gives the share of an offer or a price per kilo. */
fun ShelfTag.priceOfOne(hasCard: Boolean): Long? = priceFor(hasCard)?.takeIf { isPriceOfOne || soldPer == null && it != priceCents }

/** What the map notes down of it, null for one without a name. A price that is not certain is left out. */
fun ShelfTag.seen(hasCard: Boolean): SeenProduct? =
    if (name.isBlank()) null else SeenProduct(name, priceOfOne(hasCard).takeIf { quality == ReadQuality.GOOD })

/** What a photo says. [sure] holds the tags that read the same at both sizes; the others are marked as doubtful. */
class PhotoTags(val sure: List<ShelfTag>, val others: List<ShelfTag>) {
    val all = sure + others

    fun with(products: Map<ShelfTag, ListedProduct?>): PhotoTags {
        val named = withProducts(all, products)
        return PhotoTags(named.take(sure.size), named.drop(sure.size))
    }
}

suspend fun readTwice(photo: PhotoText): PhotoTags {
    val full = photo.read(1.0)
    val scale = secondScale(full)
    val tags = ShelfTagParser.parse(full)
    val again = ShelfTagParser.parse(photo.read(scale)).map { tag ->
        tag.copy(box = tag.box.dividedBy(scale), print = tag.print?.map { it.dividedBy(scale) })
    }
    val tracker = ShelfTracker(needed = 2, window = 2)
    tracker.add(again)
    val sure = tracker.add(tags)
    val once = mutableListOf<ShelfTag>()
    for (tag in tags + again) {
        if ((sure + once).none { it.box.isSamePlaceAs(tag.box) }) once += tag.copy(quality = ReadQuality.DOUBTFUL, isBare = false)
    }
    return PhotoTags(sure, once)
}

/** Letters lower than this are hard to recognize. */
private const val READABLE_HEIGHT = 18.0

/** A larger copy takes too much memory. */
private const val MAX_PIXELS = 24e6

/** Half size gives a second opinion on large print; small print has to be made larger for one. */
internal fun secondScale(full: OcrFrame): Double {
    val heights = full.lines.map { it.box.height }.sorted()
    val typical = heights.getOrNull(heights.size / 2)
    if (typical != null && typical * 0.5 >= READABLE_HEIGHT) return 0.5
    val room = sqrt(MAX_PIXELS / max(1.0, full.width.toDouble() * full.height))
    return if (room >= 1.2) minOf(1.6, room) else 0.75
}

private fun OcrBox.dividedBy(scale: Double) =
    OcrBox((left / scale).roundToInt(), (top / scale).roundToInt(), (right / scale).roundToInt(), (bottom / scale).roundToInt())

private fun OcrBox.isSamePlaceAs(other: OcrBox): Boolean =
    abs(centerX - other.centerX) < max(width, other.width) / 2 && abs(centerY - other.centerY) < max(height, other.height) / 2
