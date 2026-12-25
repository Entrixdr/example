package app.aisle.core.walk

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Finds how the aisles of a shop lie in the axes of one trip, and how that turns as the motion sensors drift.
 *
 * Directions are compared modulo a quarter turn by multiplying them by four: all four directions of a right-angled shop
 * then point the same way. Only the slow turning is measured here. A step that goes diagonally stays diagonal.
 */
internal object GridPull {
    /** A walk of a few steps in one direction. */
    private class Stretch(val minutes: Double, val angle: Double, val metres: Double)

    /** The direction of the aisles at each step. Null when the walk has no clear pair of directions. */
    fun aisleAngles(dx: DoubleArray, dy: DoubleArray, minutes: DoubleArray): DoubleArray? {
        val stretches = stretches(dx, dy, minutes)
        val total = stretches.sumOf { it.metres }
        if (stretches.isEmpty() || total < LEAST_METRES) return null

        val middle = (minutes.first() + minutes.last()) / 2
        var best = -1.0
        var rate = 0.0
        var angle = 0.0
        for (n in -RATE_STEPS..RATE_STEPS) {
            val tried = n * RATE_STEP
            var c = 0.0
            var s = 0.0
            for (stretch in stretches) {
                val a = 4 * (stretch.angle - tried * (stretch.minutes - middle))
                c += stretch.metres * cos(a)
                s += stretch.metres * sin(a)
            }
            // Of two rates that fit as well the smaller is the likelier one.
            val fit = hypot(c, s) / total - 0.002 * abs(n)
            if (fit > best) {
                best = fit
                rate = tried
                angle = atan2(s, c) / 4
            }
        }
        // How long the sum of this many random directions would be, against how long it is.
        val count = total * total / stretches.sumOf { it.metres * it.metres }
        if (best < CLEAR || best * sqrt(count) < CLEAR_OF_CHANCE) return null

        val steady = { at: Double -> angle + rate * (at - middle) }
        var offsets = DoubleArray(stretches.size)
        repeat(2) { offsets = smoothed(stretches, steady, offsets) }
        return DoubleArray(minutes.size) { steady(minutes[it]) + between(stretches, offsets, minutes[it]) }
    }

    private fun stretches(dx: DoubleArray, dy: DoubleArray, minutes: DoubleArray): List<Stretch> {
        val found = mutableListOf<Stretch>()
        var from = 0
        while (from < dx.size) {
            var x = 0.0
            var y = 0.0
            var walked = 0.0
            var to = from
            while (to < dx.size && walked < STRETCH_METRES) {
                x += dx[to]
                y += dy[to]
                walked += hypot(dx[to], dy[to])
                to++
            }
            if (walked < STRETCH_METRES) break
            val length = hypot(x, y)
            if (length > STRAIGHT * walked) {
                found += Stretch((minutes[from] + minutes[to - 1]) / 2, atan2(y, x), length)
                from = to
            } else {
                from++
            }
        }
        return found
    }

    /** How far the aisles are from [steady] around each stretch. Stretches that are far off are not along an aisle. */
    private fun smoothed(stretches: List<Stretch>, steady: (Double) -> Double, now: DoubleArray): DoubleArray {
        val off = DoubleArray(stretches.size) { foldAngle(4 * (stretches[it].angle - steady(stretches[it].minutes))) / 4 }
        return DoubleArray(stretches.size) { i ->
            var sum = 0.0
            var weight = HOLD_METRES
            for (j in stretches.indices) {
                val apart = (stretches[j].minutes - stretches[i].minutes) / SMOOTH_MINUTES
                if (abs(apart) > 3) continue
                val away = foldAngle(4 * (off[j] - now[i])) / 4 / ALONG
                val w = stretches[j].metres * exp(-(apart * apart + away * away) / 2)
                sum += w * (now[i] + away * ALONG)
                weight += w
            }
            sum / weight
        }
    }

    private fun between(stretches: List<Stretch>, offsets: DoubleArray, at: Double): Double {
        var next = 0
        var high = stretches.size
        while (next < high) {
            val half = (next + high) / 2
            if (stretches[half].minutes < at) next = half + 1 else high = half
        }
        if (next == 0) return offsets.first()
        if (next == stretches.size) return offsets.last()
        val a = stretches[next - 1].minutes
        val b = stretches[next].minutes
        val share = if (b > a) (at - a) / (b - a) else 0.5
        return offsets[next - 1] + share * (offsets[next] - offsets[next - 1])
    }

    private const val STRETCH_METRES = 2.5
    private const val STRAIGHT = 0.96
    private const val LEAST_METRES = 15.0

    /** Radians a minute. The steps are fine enough for a trip of an hour. */
    private const val RATE_STEP = 0.2 * PI / 180
    private const val RATE_STEPS = 35

    private const val CLEAR = 0.5
    private const val CLEAR_OF_CHANCE = 2.3

    private const val SMOOTH_MINUTES = 1.5
    private const val HOLD_METRES = 4.0
    private const val ALONG = 12 * PI / 180
}
