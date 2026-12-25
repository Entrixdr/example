package app.aisle.core.walk

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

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

    /** Off while the trip is a witness for or against a plan: then it has to count as it was tracked. */
    var mayTurnGuesses = true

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
        if (!onGrid || !mayTurnGuesses) return 0.0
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

    /** The diagonal of (L + W)^-1: the variance of each position of the walker. Needs [factor]. */
    private fun slack(): DoubleArray {
        // The inverse of a tridiagonal matrix has d(i) = 1 / pivot(i) + (link(i) / pivot(i))² d(i + 1).
        val d = DoubleArray(size)
        for (i in size - 1 downTo 0) {
            d[i] = 1 / pivots[i]
            if (i < size - 1) d[i] += square(links[i] / pivots[i]) * d[i + 1]
        }
        return d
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

    class Way(val misfit: Double, val state: State, /** The mean cosine of the error of the angle. */ val certainty: Double)

    /**
     * The different angles at which the trip fits the places, best first. When both are on a grid ([planOnGrid]) only
     * quarter turns are possible, and all four are returned.
     */
    fun waysToFit(placeX: DoubleArray, placeY: DoubleArray, planOnGrid: Boolean): List<Way> {
        val aligned = planOnGrid && onGrid
        val ways = mutableListOf<Way>()
        for (n in 0 until if (aligned) 4 else 8) {
            val from = n * if (aligned) QUARTER else PI / 4
            angle = from
            scale = 1.0
            val misfit = fit(placeX, placeY, if (aligned) from else null, 4)
            ways += Way(misfit, state, exp(-1 / (2 * (grip() + if (aligned) ON_GRID else 1e-6))))
        }
        ways.sortBy { it.misfit }
        return if (aligned) ways else ways.filterIndexed { i, way -> (0 until i).none { apart(ways[it].state.angle, way.state.angle) < 0.3 } }
    }

    /**
     * The straight pieces of the walk as they lie on a plan with its sections at [placeX], [placeY]. Each leg is turned to
     * lead from the one section to the other, which takes out the drift of the motion sensors and wrong guesses. That
     * drift is slow, so where nothing was guessed the legs around a leg help to tell how far.
     */
    fun piecesOn(placeX: DoubleArray, placeY: DoubleArray): List<GridPull.Piece> {
        val c = DoubleArray(legs.size)
        val s = DoubleArray(legs.size)
        val guessed = BooleanArray(legs.size) { hypot(legs[it].guessedX, legs[it].guessedY) > 1 }
        for (i in legs.indices) {
            val dx = placeX[sections[i + 1]] - placeX[sections[i]]
            val dy = placeY[sections[i + 1]] - placeY[sections[i]]
            if (weights[i] < 0.5 || weights[i + 1] < 0.5) continue
            c[i] = legs[i].dx * dx + legs[i].dy * dy
            s[i] = legs[i].dx * dy - legs[i].dy * dx
        }
        return legs.indices.flatMap { i ->
            val near = if (guessed[i]) listOf(i) else legs.indices.filter { !guessed[it] && abs(it - i) <= 3 * NEAR_LEGS }
            fun around(v: DoubleArray) = near.sumOf { v[it] * exp(-square((it - i) / NEAR_LEGS) / 2) }
            val (x, y) = around(c) to around(s)
            if (hypot(x, y) < TELLING) emptyList() else legs[i].pieces.map { GridPull.Piece(it.angle + atan2(y, x), it.metres) }
        }
    }

    /** Sets the weights from how far each stop is from its section after smoothing the walk through all of them. */
    private fun weigh(wantedX: DoubleArray, wantedY: DoubleArray): Double {
        factor()
        val offX = DoubleArray(size) { if (weights[it] > 0) wantedX[it] - turnedX(it) else 0.0 }
        val offY = DoubleArray(size) { if (weights[it] > 0) wantedY[it] - turnedY(it) else 0.0 }
        val smoothX = DoubleArray(size) { weights[it] / PLACE_VARIANCE * offX[it] }.also(::solve)
        val smoothY = DoubleArray(size) { weights[it] / PLACE_VARIANCE * offY[it] }.also(::solve)
        val loose = slack()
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
            // A wrong visit bends the walk towards itself and so looks better than it is. What tells is how far it is from
            // where the rest of the walk goes by.
            val own = weights[i] / PLACE_VARIANCE
            val rest = 1 / max(1e-9, 1 / loose[i] - own)
            val off = (square(offX[i] - smoothX[i]) + square(offY[i] - smoothY[i])) / square(max(1e-9, 1 - own * loose[i]))
            val weight = 1 / square(1 + off / (PLACE_VARIANCE + rest) / WRONG_VISIT)
            misfit += own * (square(offX[i] - smoothX[i]) + square(offY[i] - smoothY[i])) + WRONG_VISIT * square(1 - sqrt(weight))
            weights[i] = weight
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
        /** Variances a stop may be off before it counts as a visit to somewhere else. */
        private const val WRONG_VISIT = 4.0

        /** Odds of about 1 to 12 that someone turned while they put the phone away. */
        private const val TURNED_PRICE = 5.0

        /** Square metres. Legs between closer sections say more about where people stood than about how the trip is turned. */
        private const val TELLING = 16.0
        private const val NEAR_LEGS = 3.0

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
