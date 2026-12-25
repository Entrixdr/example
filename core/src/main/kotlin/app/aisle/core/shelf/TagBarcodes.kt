package app.aisle.core.shelf

import app.aisle.core.OcrBox
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** A barcode found in a picture. [box] is in the same coordinates as the text recognized in that picture. */
data class SeenBarcode(val digits: String, val box: OcrBox)

/** Which barcode stands on which of [tags]. One that could be on two tags is on neither. */
fun barcodesOn(tags: List<ShelfTag>, barcodes: List<SeenBarcode>): Map<ShelfTag, SeenBarcode> =
    standing(tags.map { it.box }, barcodes).associate { tags[it.tag] to it.barcode }

/** A barcode that stands on a tag [ShelfTracker] follows. */
class TagBarcode internal constructor(
    val digits: String,
    internal val frame: Int,
    internal val track: Int,
    internal val apart: Double,
    /** Tags near enough to have been given it by mistake, while [track] could not be read. */
    internal val others: List<Int>,
)

/** Where the tags were in one frame. It does not change, so it can be used while newer frames come in. */
class TagsInView internal constructor(private val frame: Int, private val tags: List<Pair<Int, OcrBox>>) {
    val isEmpty: Boolean get() = tags.isEmpty()

    fun join(barcodes: List<SeenBarcode>): List<TagBarcode> = standing(tags.map { it.second }, barcodes).map { one ->
        val others = tags.filterIndexed { i, (_, box) -> i != one.tag && (apart(box, one.barcode.box) ?: 2.0) <= 1 }
        TagBarcode(one.barcode.digits, frame, tags[one.tag].first, one.apart, others.map { it.first })
    }
}

/** [apart] is 0 for a barcode inside the tag and 1 for one that is only just near enough. */
internal class Standing(val tag: Int, val barcode: SeenBarcode, val apart: Double)

/** Joins [barcodes] to the tags whose recognized text fills [boxes]. */
internal fun standing(boxes: List<OcrBox>, barcodes: List<SeenBarcode>): List<Standing> {
    val near = boxes.indices.flatMap { tag ->
        barcodes.mapNotNull { barcode -> apart(boxes[tag], barcode.box)?.takeIf { it <= 1 }?.let { Standing(tag, barcode, it) } }
    }
    return near.filter { one ->
        val gap = gap(boxes[one.tag], one.barcode.box)
        boxes.indices.none { it != one.tag && gap(boxes[it], one.barcode.box) <= gap } && near.none { other ->
            val isRival = if (other.tag == one.tag) other.barcode.digits != one.barcode.digits else other.barcode === one.barcode
            isRival && other.apart < one.apart + CLEARLY
        }
    }.sortedBy { it.apart }.distinctBy { it.tag }
}

/**
 * How far [barcode] is from [tag], as a share of how far the two can be apart on one label. Null when it cannot be on that label.
 *
 * Often only the price was recognized, so the box ends well inside the label. Labels are read from the left: the price starts near
 * the left edge and the barcode ends near the right one, so what stands left of a price is mostly the end of the label next to it.
 */
private fun apart(tag: OcrBox, barcode: OcrBox): Double? {
    // The label's own number stands on end at its edge. Barcodes above a tag are on the packs that stand on the shelf.
    if (barcode.height > barcode.width || barcode.centerY < tag.top) return null
    val unit = max(1.0, min(tag.height.toDouble(), tag.width / 2.0))
    val right = max(0, barcode.left - tag.right) / (unit * REACH_RIGHT)
    val left = max(0, tag.left - barcode.right) / (unit * REACH_LEFT)
    val below = max(0, barcode.top - tag.bottom) / (unit * REACH_BELOW)
    return hypot(right + left, below)
}

/** In pixels, 0 when the two overlap. */
private fun gap(a: OcrBox, b: OcrBox): Double =
    hypot(max(0, max(a.left, b.left) - min(a.right, b.right)).toDouble(), max(0, max(a.top, b.top) - min(a.bottom, b.bottom)).toDouble())

/** In heights of the tag, which for a bare price is the height of its digits. */
private const val REACH_RIGHT = 1.2
private const val REACH_LEFT = 0.3
private const val REACH_BELOW = 1.3

/** Rivals less far apart than this cannot be told apart. */
internal const val CLEARLY = 0.2
