package app.aisle.core.walk

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sin

/**
 * The stops of one trip as evidence about where sections are.
 *
 * The walker's true positions P are unknown. Between stops they move by the tracked displacement, turned and scaled for
 * this trip, with the leg's variance; at a stop they are at the section with variance PLACE². Summing P out leaves a
 * quadratic form in the section positions with matrix A = W - W (L + W)^-1 W, where W holds the weights of the stops and
 * L is the chain of 1 / variance of the legs. L + W is tridiagonal, so A times a vector takes one sweep.
 */
internal class TripEvidence(line: TripLine, sectionIndex: Map<String, Int>) {
    val sections = IntArray(line.stops.size) { sectionIndex.getValue(line.stops[it].sectionId) }
    private val x = DoubleArray(sections.size)
    private val y = DoubleArray(sections.size)
    val onGrid = line.onGrid
    private val legs = line.stops.drop(1).map { it.leg }

    /** Quarter turns by which the guessed part of each leg is turned back. */
    private val quarters = IntArray(legs.size)
    val size get() = sections.size

    /** 1 / variance between stop i and the one after it, as tracked. */
    private val tracked = DoubleArray(legs.size) { 1 / legs[it].variance }

    /** The same, lower for legs that went another way than the sections at their ends say. */
    private val links = tracked.copyOf()

    /** Weight of each stop, lower the further it is from where the others put its section. Zero when not in use. */
    val weights = DoubleArray(size) { 1.0 }

    var angle = 0.0
    var scale = 1.0

    class State(val angle: Double, val scale: Double, val weights: DoubleArray, val links: DoubleArray, val quarters: IntArray)

    var state: State
        get() = State(angle, scale, weights.copyOf(), links.copyOf(), quarters.copyOf())
        set(value) {
            angle = value.angle
            scale = value.scale
            value.weights.copyInto(weights)
            value.links.copyInto(links)
            value.quarters.copyInto(quarters)
            layOut()
        }

    init {
        layOut()
    }

    /** Puts the stops where the legs lead. */
    private fun layOut() {
        for (i in legs.indices) {
            x[i + 1] = x[i] + legX(i, quarters[i])
            y[i + 1] = y[i] + legY(i, quarters[i])
        }
    }

    private fun legX(i: Int, quarter: Int) = legs[i].run {
        dx - guessedX + when (quarter) { 0 -> guessedX; 1 -> -guessedY; 2 -> -guessedX; else -> guessedY }
    }

    private fun legY(i: Int, quarter: Int) = legs[i].run {
        dy - guessedY + when (quarter) { 0 -> guessedY; 1 -> guessedX; 2 -> -guessedY; else -> -guessedX }
    }

    /** Turns the guessed parts of the legs back where the sections at both ends say so. Returns the price of that. */
    private fun turnGuesses(placeX: DoubleArray, placeY: DoubleArray): Double {
        if (!onGrid) return 0.0
        val c = scale * cos(angle)
        val s = scale * sin(angle)
        var price = 0.0
        for (i in legs.indices) {
            quarters[i] = 0
            if (hypot(legs[i].guessedX, legs[i].guessedY) < 1 || weights[i] == 0.0 || weights[i + 1] == 0.0) continue
            val wantedX = placeX[sections[i + 1]] - placeX[sections[i]]
            val wantedY = placeY[sections[i + 1]] - placeY[sections[i]]
            fun misfit(quarter: Int): Double {
                val dx = legX(i, quarter)
                val dy = legY(i, quarter)
                val off = square(wantedX - c * dx + s * dy) + square(wantedY - s * dx - c * dy)
                return off / (legs[i].variance + 2 * PLACE_VARIANCE) + if (quarter == 0) 0.0 else TURNED_PRICE
            }
            quarters[i] = (0..3).minBy(::misfit)
            if (quarters[i] != 0) price += TURNED_PRICE
        }
        layOut()
        return price
    }

    private fun square(v: Double) = v * v

    /** [toFit] tells which sections have a place to compare with. */
    fun useOnly(toFit: BooleanArray) {
        for (i in weights.indices) weights[i] = if (toFit[sections[i]]) 1.0 else 0.0
        tracked.copyInto(links)
    }

    fun turnedX(i: Int) = scale * (cos(angle) * x[i] - sin(angle) * y[i])
    fun turnedY(i: Int) = scale * (sin(angle) * x[i] + cos(angle) * y[i])

    private val pivots = DoubleArray(size)

    /** Factors L + W. Without any weight it has no inverse, so callers check [isUsed] first. */
    private fun factor() {
        for (i in 0 until size) {
            var d = weights[i] / PLACE_VARIANCE + 1e-9
            if (i > 0) d += links[i - 1] - links[i - 1] * links[i - 1] / pivots[i - 1]
            if (i < size - 1) d += links[i]
            pivots[i] = d
        }
    }

    private fun solve(v: DoubleArray) {
        for (i in 1 until size) v[i] += links[i - 1] / pivots[i - 1] * v[i - 1]
        for (i in size - 1 downTo 0) v[i] = (v[i] + if (i < size - 1) links[i] * v[i + 1] else 0.0) / pivots[i]
    }

    /** A times [v]. Needs [factor]. */
    private fun apply(v: DoubleArray): DoubleArray {
        val inner = DoubleArray(size) { weights[it] / PLACE_VARIANCE * v[it] }
        solve(inner)
        return DoubleArray(size) { weights[it] / PLACE_VARIANCE * (v[it] - inner[it]) }
    }

    /** Adds A to [matrix] and A times the turned stops to [right]. */
    fun addTo(matrix: Array<DoubleArray>, rightX: DoubleArray, rightY: DoubleArray, sign: Double = 1.0) {
        factor()
        val unit = DoubleArray(size)
        for (j in 0 until size) {
            if (weights[j] == 0.0) continue
            unit.fill(0.0)
            unit[j] = 1.0
            val column = apply(unit)
            val px = turnedX(j)
            val py = turnedY(j)
            for (i in 0 until size) {
                if (weights[i] == 0.0) continue
                matrix[sections[i]][sections[j]] += sign * column[i]
                rightX[sections[i]] += sign * column[i] * px
                rightY[sections[i]] += sign * column[i] * py
            }
        }
    }

    /**
     * Turns and scales the trip to fit [placeX], [placeY] and weighs its stops, starting from the angle it has.
     * [grid] is the quarter turn it should stay close to when both are on a grid. Returns the misfit.
     */
    fun fit(placeX: DoubleArray, placeY: DoubleArray, grid: Double?, rounds: Int): Double {
        for (i in weights.indices) if (weights[i] > 0) weights[i] = 1.0
        tracked.copyInto(links)
        quarters.fill(0)
        layOut()
        var price = 0.0
        val wantedX = DoubleArray(size) { if (weights[it] > 0) placeX[sections[it]] else 0.0 }
        val wantedY = DoubleArray(size) { if (weights[it] > 0) placeY[sections[it]] else 0.0 }
        var misfit = weigh(wantedX, wantedY)
        repeat(rounds) {
            factor()
            val ax = apply(x)
            val ay = apply(y)
            var c = 0.0
            var s = 0.0
            var own = 0.0
            for (i in 0 until size) {
                c += wantedX[i] * ax[i] + wantedY[i] * ay[i]
                s += wantedY[i] * ax[i] - wantedX[i] * ay[i]
                own += x[i] * ax[i] + y[i] * ay[i]
            }
            angle = if (grid == null) atan2(s, c) else atan2(s + ON_GRID * sin(grid), c + ON_GRID * cos(grid))
            scale = ((c * cos(angle) + s * sin(angle) + SAME_SCALE) / (own + SAME_SCALE)).coerceIn(0.6, 1.6)
            price = turnGuesses(placeX, placeY)
            misfit = weigh(wantedX, wantedY)
        }
        if (grid != null) misfit += ON_GRID * 2 * (1 - cos(angle - grid))
        return misfit + price + SAME_SCALE * ln(scale) * ln(scale)
    }

    /** Sets the weights from how far each stop is from its section after smoothing the walk through all of them. */
    private fun weigh(wantedX: DoubleArray, wantedY: DoubleArray): Double {
        factor()
        val offX = DoubleArray(size) { if (weights[it] > 0) wantedX[it] - turnedX(it) else 0.0 }
        val offY = DoubleArray(size) { if (weights[it] > 0) wantedY[it] - turnedY(it) else 0.0 }
        val smoothX = DoubleArray(size) { weights[it] / PLACE_VARIANCE * offX[it] }.also(::solve)
        val smoothY = DoubleArray(size) { weights[it] / PLACE_VARIANCE * offY[it] }.also(::solve)
        var misfit = 0.0
        for (i in 0 until size) {
            if (i > 0) {
                val dx = smoothX[i] - smoothX[i - 1]
                val dy = smoothY[i] - smoothY[i - 1]
                val off = tracked[i - 1] * (dx * dx + dy * dy) / WRONG_LEG
                misfit += WRONG_LEG * ln(1 + off)
                links[i - 1] = tracked[i - 1] / (1 + off)
            }
            if (weights[i] == 0.0) continue
            val off = hypot(offX[i] - smoothX[i], offY[i] - smoothY[i]) / WRONG_METRES
            // A Cauchy weight: close to 1 within a few metres, and a wrong visit far away hardly pulls at all.
            misfit += WRONG_METRES * WRONG_METRES / PLACE_VARIANCE * ln(1 + off * off)
            weights[i] = 1 / (1 + off * off)
        }
        return misfit
    }

    /** How strongly the stops hold the angle: 1 / variance in square radians. */
    fun grip(): Double {
        factor()
        val ax = apply(x)
        val ay = apply(y)
        return scale * scale * x.indices.sumOf { x[it] * ax[it] + y[it] * ay[it] }
    }

    /** Where this trip by itself puts each of its stops, moved to lie over [placeX], [placeY]. */
    fun laidOver(placeX: DoubleArray, placeY: DoubleArray): List<Pair<Double, Double>> {
        val used = (0 until size).filter { weights[it] > 0 }
        val total = used.sumOf { weights[it] }
        val moveX = used.sumOf { weights[it] * (placeX[sections[it]] - turnedX(it)) } / total
        val moveY = used.sumOf { weights[it] * (placeY[sections[it]] - turnedY(it)) } / total
        return (0 until size).map { turnedX(it) + moveX to turnedY(it) + moveY }
    }

    companion object {
        /** People stop anywhere along a section, a metre or so from its middle. */
        const val PLACE_VARIANCE = 1.2 * 1.2
        private const val WRONG_METRES = 3.0

        /** Odds of about 1 to 12 that someone turned while they put the phone away. */
        private const val TURNED_PRICE = 5.0

        /** Variances a leg may be off before it counts as a wrong one. */
        private const val WRONG_LEG = 4.0

        /** 1 / variance of the angle between two trips that both follow the aisles: about 5 degrees. */
        private const val ON_GRID = 130.0

        /** 1 / variance of the scale between trips of one person: missed steps make about 12 percent. */
        private const val SAME_SCALE = 70.0

        const val QUARTER = PI / 2

        fun apart(a: Double, b: Double) = abs(foldAngle(a - b))
    }
}
