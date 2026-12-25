package app.aisle.core.shelf

import app.aisle.core.OcrBox
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** A barcode found in a picture. [box] is in the same coordinates as the text recognized in that picture. */
data class SeenBarcode(val digits: String, val box: OcrBox)

/** Which barcode stands on which of [tags]. One that could be on two tags is on neither. */
fun barcodesOn(tags: List<ShelfTag>, barcodes: List<SeenBarcode>): Map<ShelfTag, SeenBarcode> =
    standing(tags.map { it.printOrBox }, barcodes).associate { tags[it.tag] to it.barcode }

internal val ShelfTag.printOrBox get() = print ?: TagPrint(box, listOf(box), null)

/** A barcode that stands on a tag [ShelfTracker] follows. */
class TagBarcode internal constructor(
    val digits: String,
    internal val frame: Int,
    internal val track: Int,
    /** The price that was read on the tag in the same picture. */
    internal val cents: Long,
    internal val apart: Double,
    /** Tags near enough to have been given it by mistake, while [track] could not be read. */
    internal val others: List<Int>,
)

/** Where the tags were in one frame. It does not change, so it can be used while newer frames come in. */
class TagsInView internal constructor(private val frame: Int, private val tags: List<Tag>) {
    /** One that was not read in this frame may be a little off, so it gets no barcode but can keep others from getting its own. */
    internal class Tag(val track: Int, val cents: Long, val print: TagPrint, val isRead: Boolean)

    val isEmpty: Boolean get() = tags.isEmpty()

    fun join(barcodes: List<SeenBarcode>): List<TagBarcode> {
        val shelf = Upright.of(tags.map { it.print }, barcodes)
        return standing(shelf).filter { tags[it.tag].isRead }.map { one ->
            val others = tags.indices.filter { i -> i != one.tag && (shelf.apart(i, one.barcode) ?: 2.0) <= 1 }
            TagBarcode(one.barcode.digits, frame, tags[one.tag].track, tags[one.tag].cents, one.apart, others.map { tags[it].track })
        }
    }
}

/** [apart] is 0 for a barcode inside the tag and 1 for one that is only just near enough. */
internal class Standing(val tag: Int, val barcode: SeenBarcode, val apart: Double)

/** Joins [barcodes] to [tags]. */
internal fun standing(tags: List<TagPrint>, barcodes: List<SeenBarcode>): List<Standing> = standing(Upright.of(tags, barcodes))

private fun standing(shelf: Upright): List<Standing> {
    val tags = shelf.tags.indices
    val near = tags.flatMap { tag -> shelf.barcodes.keys.mapNotNull { b -> shelf.apart(tag, b)?.takeIf { it <= 1 }?.let { Standing(tag, b, it) } } }
    return near.filter { one ->
        val gap = shelf.gap(one.tag, one.barcode)
        tags.none { it != one.tag && shelf.gap(it, one.barcode) < gap + CLEARLY } && near.none { other ->
            other.tag == one.tag && other.barcode.digits != one.barcode.digits && other.apart < one.apart + CLEARLY
        }
    }.sortedBy { it.apart }.distinctBy { it.tag }
}

/** Tags and barcodes with the tilt taken out: the boxes around tilted things reach over their neighbours. */
private class Upright(val tags: List<Spot>, val barcodes: Map<SeenBarcode, Place>) {
    class Spot(val price: Place, val print: Place, val isOneLabel: Boolean)

    /**
     * How far [barcode] is from [tag], as a share of how far the two can be apart on one label. Null when it cannot be on that label.
     *
     * Often only the price was recognized, so the print ends well inside the label, and what stands beside it may be the end of the
     * next label. Above the price it must stand between it and other print: the packs that stand on the shelf have barcodes too.
     */
    fun apart(tag: Int, barcode: SeenBarcode): Double? {
        val (price, print) = tags[tag].let { if (it.isOneLabel) it.price to it.print else return null }
        val place = barcodes.getValue(barcode)
        // The label's own number stands on end at its edge.
        if (place.height > place.width || place.height > price.height * TALLEST) return null
        if (place.centerY < price.top) return if (
            place.top >= print.top && place.overlapX(print) >= place.width / 2 && price.top - place.bottom <= price.height * REACH_ABOVE
        ) 0.0 else null
        // Print starts at the left edge of a label, so a barcode that sticks out there is the end of the label before.
        if (place.right < price.left + price.height * REACH_ASIDE && place.left < print.left - price.height * REACH_LEFT) return null
        val aside = max(0.0, place.left - print.right) / (price.height * REACH_ASIDE)
        val below = max(0.0, place.top - price.bottom) / (price.height * REACH_BELOW)
        return hypot(aside, below)
    }

    /** In heights of the price, 0 when the two overlap. */
    fun gap(tag: Int, barcode: SeenBarcode): Double {
        val print = tags[tag].print
        val place = barcodes.getValue(barcode)
        return hypot(max(0.0, -place.overlapX(print)), max(0.0, -place.overlapY(print))) / tags[tag].price.height
    }

    companion object {
        fun of(tags: List<TagPrint>, barcodes: List<SeenBarcode>): Upright {
            val angle = atan((tags.firstNotNullOfOrNull { it.slope } ?: rowSlope(tags) ?: 0.0).coerceIn(-STEEPEST, STEEPEST))
            fun turned(box: OcrBox) = turned(box, angle)
            return Upright(
                tags.map { tag -> turned(tag.price).let { Spot(it, around(it, tag.words.map(::turned)), tag.isOneLabel) } },
                barcodes.associateWith { turned(it.box) },
            )
        }

        /**
         * [price] with the print over, under and between that. Words of a neighbour whose own price could not be read are often
         * taken for this tag's, and they stand to the side of all that.
         */
        private fun around(price: Place, words: List<Place>): Place {
            var all = price
            var rest = words
            while (true) {
                val (near, far) = rest.partition {
                    all.top - it.bottom < price.height * SPACING && it.top - all.bottom < price.height * SPACING && it.overlapX(all) > -it.height * LETTER
                }
                if (near.isEmpty()) return all
                all = near.fold(all, Place::plus)
                rest = far
            }
        }

        /** From one price to the next on its right. */
        private fun rowSlope(tags: List<TagPrint>): Double? = tags.mapNotNull { a ->
            tags.map { b -> (b.price.centerX - a.price.centerX).toDouble() to (b.price.centerY - a.price.centerY).toDouble() }
                .filter { (across, down) -> across > 2 * a.price.height && abs(down) <= STEEPEST * across }.minByOrNull { it.first }
        }.map { (across, down) -> down / across }.ifEmpty { null }?.median()

        private fun turned(box: OcrBox, angle: Double): Place {
            val (across, down) = cos(angle) to sin(angle)
            val x = (box.left + box.right) / 2.0
            val y = (box.top + box.bottom) / 2.0
            val steep = abs(down)
            val width = ((box.width * across - box.height * steep) / (across * across - steep * steep)).coerceIn(box.width * 0.3, box.width.toDouble())
            val height = ((box.height * across - box.width * steep) / (across * across - steep * steep)).coerceIn(box.height * 0.3, box.height.toDouble())
            val (u, v) = x * across + y * down to y * across - x * down
            return Place(u - width / 2, v - height / 2, u + width / 2, v + height / 2)
        }
    }
}

/** In heights of the price. */
private const val REACH_ASIDE = 0.15
private const val REACH_LEFT = 0.3
private const val REACH_BELOW = 0.75
private const val REACH_ABOVE = 0.45
private const val SPACING = 0.85
private const val LETTER = 0.7

/** Barcodes on packs are taller than the print on a label. */
private const val TALLEST = 0.9

/** About 25 degrees. */
private const val STEEPEST = 0.47

/** Rivals less far apart than this cannot be told apart. */
internal const val CLEARLY = 0.2
