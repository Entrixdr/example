package app.aisle.ui.map

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln

/** Something with a name on the plan, most important first in a list of them. Sizes are in pixels. */
internal class PlanName(
    val x: Double,
    val y: Double,
    val whole: Size,
    /** Null when there is no shorter one. */
    val short: Size?,
    /** Something on the list is here. */
    val isWanted: Boolean = false,
)

/** Where a name goes, from the middle of its block. */
internal class PlacedName(val isShort: Boolean, val from: Offset)

/**
 * Finds room for the names on the plan. They never cover each other, and where there is no room for all, the less important
 * ones are cut short or left out until the user zooms in. Only a wanted one may lie over a block, as little as
 * can be, and only over one that is not wanted.
 */
internal class PlanLabels(private val names: List<PlanName>, private val gap: Float) {
    private var step = Int.MIN_VALUE
    private var within = Rect.Zero
    private var placed: List<PlacedName?> = emptyList()

    /**
     * One for each name, null where there is no room inside [reach], which is in metres with y down the screen. Only worked
     * out again when the scale has changed enough to matter.
     */
    fun at(scale: Float, block: Size, reach: Rect): List<PlacedName?> {
        // Rounded down, so that on screen there is never less room than was counted on.
        val now = floor(ln(scale) / STEP).toInt()
        if (now != step || reach != within) {
            step = now
            within = reach
            placed = place(exp(now * STEP), block)
        }
        return placed
    }

    private fun place(scale: Float, block: Size): List<PlacedName?> {
        val middles = names.map { Offset((it.x * scale).toFloat(), (-it.y * scale).toFloat()) }
        val edges = Rect(within.left * scale, within.top * scale, within.right * scale, within.bottom * scale)
        val blocks = middles.map { Rect(it - Offset(block.width / 2, block.height / 2), block) }
        val wanted = blocks.filterIndexed { i, _ -> names[i].isWanted }
        val taken = ArrayList<Rect>()

        fun find(i: Int, avoid: List<Rect>): PlacedName? {
            for ((cut, size) in listOfNotNull(names[i].whole, names[i].short).withIndex()) {
                val from = around(size, block).filter { from ->
                    val place = Rect(middles[i] + from, size)
                    place.left >= edges.left && place.top >= edges.top && place.right <= edges.right && place.bottom <= edges.bottom &&
                        place.inflate(gap).let { room -> taken.none(room::overlaps) && avoid.none(room::overlaps) }
                }.minByOrNull { from -> blocks.sumOf { shared(it, Rect(middles[i] + from, size)) } }
                if (from != null) {
                    taken += Rect(middles[i] + from, size)
                    return PlacedName(isShort = cut == 1, from)
                }
            }
            return null
        }
        return names.indices.map { i -> find(i, blocks) ?: if (names[i].isWanted) find(i, wanted) else null }
    }

    /** Below, above, right and left of a block, in the order they read best, and then the same a little to the side. */
    private fun around(size: Size, block: Size): List<Offset> {
        val down = block.height / 2 + gap * 1.5f
        val across = block.width / 2 + gap * 2f
        val straight = listOf(
            Offset(-size.width / 2, down), Offset(-size.width / 2, -down - size.height),
            Offset(across, -size.height / 2), Offset(-across - size.width, -size.height / 2),
        )
        val aside = Offset(size.width / 3, 0f)
        val up = Offset(0f, size.height / 3)
        return straight + straight.take(2).flatMap { listOf(it + aside, it - aside) } + straight.drop(2).flatMap { listOf(it - up, it + up) }
    }

    private fun shared(a: Rect, b: Rect): Double = if (a.overlaps(b)) a.intersect(b).run { width.toDouble() * height } else 0.0

    private companion object {
        const val STEP = 0.06f
    }
}

/** "Yogurts" for "Yogurts and desserts". Null when the name cannot be cut. */
internal fun shorter(label: String): String? =
    label.split(" and ", ", ", " (").first().trim().takeIf { it.isNotEmpty() && it != label }

/** A round number of metres that takes up a good part of [most] pixels. */
internal fun scaleBarMetres(pixelsPerMetre: Float, most: Float): Int =
    listOf(50, 20, 10, 5, 2, 1).firstOrNull { it * pixelsPerMetre <= most } ?: 1
