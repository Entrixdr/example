package app.aisle.core.walk

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Puts the sections of a shop in one plane from the walks between them.
 *
 * Starts from the best-connected trip, adds the others one by one where they fit, then alternates between the best
 * section positions for the trips as they are turned and the best turn of each trip for those positions.
 */
internal class PlanSolver(private val trips: List<TripEvidence>, private val sectionCount: Int) {
    val x = DoubleArray(sectionCount)
    val y = DoubleArray(sectionCount)

    /** Sections that some joined trip stopped at. */
    val placed = BooleanArray(sectionCount)
    val joined = mutableListOf<TripEvidence>()
    private var onGrid = false

    /** Distances between where a trip puts a section and where the other trips put it, for each trip that shares some. */
    var disagreements: List<List<Disagreement>> = emptyList()
        private set

    class Disagreement(val section: Int, val metres: Double)

    fun solve(): Boolean {
        val start = bestConnected() ?: return false
        onGrid = start.onGrid
        start.angle = 0.0
        join(start)
        while (true) {
            val next = trips
                .filter { it !in joined }
                .map { it to sharedWith(it, placed) }
                .filter { it.second >= 2 }
                .sortedByDescending { it.second }
                .firstOrNull { (trip, _) -> settle(trip, placed) >= CONFIDENT } ?: break
            join(next.first)
        }
        refine(joined, 12)
        repeat(3) {
            if (!checkEachAgainstTheRest()) return true
            refine(joined, 8)
        }
        checkEachAgainstTheRest()
        return true
    }

    private fun join(trip: TripEvidence) {
        joined += trip
        trip.sections.forEach { placed[it] = true }
        trip.useOnly(placed)
        place(joined)
        if (joined.size > 1) refine(joined, 1)
    }

    private fun bestConnected(): TripEvidence? {
        val visited = trips.map { trip -> BooleanArray(sectionCount).also { seen -> trip.sections.forEach { seen[it] = true } } }
        fun links(trip: TripEvidence) = trips.indices.sumOf { other ->
            val shared = if (trips[other] === trip) 0 else sharedWith(trip, visited[other])
            if (shared >= 2) shared else 0
        }
        return trips.filter { it.sections.distinct().size >= 2 }.maxByOrNull { links(it) * if (it.onGrid) 2 else 1 }
    }

    private fun sharedWith(trip: TripEvidence, sections: BooleanArray) = trip.sections.distinct().count { sections[it] }

    /**
     * Turns [trip] the way that fits the places best. Returns how much worse the next best way is, as the log of the
     * odds between them times two.
     */
    private fun settle(trip: TripEvidence, known: BooleanArray): Double {
        trip.useOnly(known)
        val aligned = onGrid && trip.onGrid
        val ways = (0 until if (aligned) 4 else 8).map { n ->
            val from = n * if (aligned) TripEvidence.QUARTER else PI / 4
            trip.angle = from
            trip.scale = 1.0
            trip.fit(x, y, if (aligned) from else null, 4) to trip.state
        }.sortedBy { it.first }
        val (least, best) = ways.first()
        var runnerUp = ways.filter { TripEvidence.apart(it.second.angle, best.angle) > PI / 4 }.minOfOrNull { it.first }
            ?: Double.MAX_VALUE
        if (!aligned) {
            for (turn in listOf(-1, 1, 2)) {
                trip.state = best
                trip.angle += turn * PI / 3
                runnerUp = minOf(runnerUp, trip.fit(x, y, null, 0))
            }
        }
        trip.state = best
        return runnerUp - least
    }

    private fun refine(trips: List<TripEvidence>, rounds: Int) {
        repeat(rounds) {
            val beforeX = x.copyOf()
            val beforeY = y.copyOf()
            trips.forEach(::turnToFit)
            keepScale(trips)
            place(trips)
            if (x.indices.all { hypot(x[it] - beforeX[it], y[it] - beforeY[it]) < 0.01 }) return
        }
    }

    private fun turnToFit(trip: TripEvidence) {
        val quarter = if (onGrid && trip.onGrid) Math.rint(trip.angle / TripEvidence.QUARTER) * TripEvidence.QUARTER else null
        trip.fit(x, y, quarter, 1)
    }

    /** The trips can tell their scales from each other but not the scale of the shop: left alone it would shrink. */
    private fun keepScale(trips: List<TripEvidence>) {
        val mean = exp(trips.sumOf { ln(it.scale) } / trips.size)
        trips.forEach { it.scale /= mean }
    }

    /** The section positions that fit [trips] best as they are turned now. */
    private fun place(trips: List<TripEvidence>) {
        val matrix = Array(sectionCount) { DoubleArray(sectionCount) }
        x.fill(0.0)
        y.fill(0.0)
        trips.forEach { it.addTo(matrix, x, y) }
        // Only displacements are known, so the plan as a whole could be anywhere: hold it near the origin.
        for (i in 0 until sectionCount) matrix[i][i] += LOOSE
        Cholesky(matrix).run {
            solve(x)
            solve(y)
        }
    }

    /**
     * Lets the other trips predict where each trip went. Fills [disagreements], and turns trips that the others put
     * another way round. Returns whether there were any.
     */
    private fun checkEachAgainstTheRest(): Boolean {
        val states = joined.map { it.state }
        val turned = mutableListOf<Pair<TripEvidence, TripEvidence.State>>()
        val wholeX = x.copyOf()
        val wholeY = y.copyOf()
        disagreements = joined.map { trip ->
            val rest = joined.filter { it !== trip }
            val known = largestKnownTo(trip, rest)
            if (sharedWith(trip, known) < 2) return@map emptyList()
            wholeX.copyInto(x)
            wholeY.copyInto(y)
            place(rest)
            if (rest.size in 2 until FEW) refine(rest, 3)
            val margin = settle(trip, known)
            val state = trip.state
            val at = trip.laidOver(x, y)
            val found = trip.sections.indices.filter { known[trip.sections[it]] }
                .groupBy { trip.sections[it] }
                .map { (section, stops) ->
                    val px = stops.sumOf { at[it].first } / stops.size
                    val py = stops.sumOf { at[it].second } / stops.size
                    Disagreement(section, hypot(px - x[section], py - y[section]))
                }
            joined.forEachIndexed { i, it -> it.state = states[i] }
            if (margin > CONFIDENT && TripEvidence.apart(state.angle, trip.angle) > PI / 4) turned += trip to state
            found
        }
        wholeX.copyInto(x)
        wholeY.copyInto(y)
        // With two trips each would turn to where the other one was.
        if (joined.size > 2) turned.firstOrNull()?.let { (trip, state) ->
            trip.state = state
            trip.useOnly(placed)
            return true
        }
        return false
    }

    /** The sections that [rest] tie together, of the group that [trip] has most stops in. */
    private fun largestKnownTo(trip: TripEvidence, rest: List<TripEvidence>): BooleanArray {
        val group = IntArray(sectionCount) { it }
        fun root(i: Int): Int {
            var r = i
            while (group[r] != r) r = group[r]
            group[i] = r
            return r
        }
        val seen = BooleanArray(sectionCount)
        for (other in rest) for (section in other.sections) {
            seen[section] = true
            group[root(section)] = root(other.sections[0])
        }
        val shared = trip.sections.distinct().filter { seen[it] }
        val main = shared.groupingBy { root(it) }.eachCount().maxByOrNull { it.value }?.key
        return BooleanArray(sectionCount) { seen[it] && root(it) == main }
    }

    /** One standard deviation of each section's place, as a distance, from how firmly the trips hold it. */
    fun looseness(): DoubleArray {
        val matrix = Array(sectionCount) { DoubleArray(sectionCount) }
        val unused = DoubleArray(sectionCount)
        joined.forEach { it.addTo(matrix, unused, unused) }
        val used = placed.indices.filter { placed[it] }
        val pull = 1.0 / max(1, used.size)
        for (i in used) for (j in used) matrix[i][j] += pull
        for (i in 0 until sectionCount) matrix[i][i] += LOOSE
        val factored = Cholesky(matrix)
        return DoubleArray(sectionCount) { i ->
            val unit = DoubleArray(sectionCount)
            unit[i] = 1.0
            factored.solve(unit)
            sqrt(2 * max(0.0, unit[i] - pull))
        }
    }

    private companion object {
        /** Odds of about 1 to 50 against the next best way to turn a trip. */
        const val CONFIDENT = 8.0
        const val FEW = 8
        const val LOOSE = 1e-7
    }
}

/** Solves for a symmetric positive definite [matrix], which it overwrites. */
internal class Cholesky(private val matrix: Array<DoubleArray>) {
    init {
        for (i in matrix.indices) for (j in 0..i) {
            var sum = matrix[i][j]
            for (k in 0 until j) sum -= matrix[i][k] * matrix[j][k]
            matrix[i][j] = if (i == j) sqrt(max(sum, 1e-12)) else sum / matrix[j][j]
        }
    }

    fun solve(v: DoubleArray) {
        for (i in v.indices) {
            for (k in 0 until i) v[i] -= matrix[i][k] * v[k]
            v[i] /= matrix[i][i]
        }
        for (i in v.indices.reversed()) {
            for (k in i + 1 until v.size) v[i] -= matrix[k][i] * v[k]
            v[i] /= matrix[i][i]
        }
    }
}
