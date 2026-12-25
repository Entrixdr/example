package app.aisle.core.walk

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Draws a shop from the walks of several trips, and only when the trips agree on it. A wrong plan sends people the wrong
 * way, so in doubt there is none.
 */
object FloorPlanner {
    fun plan(trips: List<WalkedTrip>): FloorPlan {
        val lines = lines(trips)
        val draft = draftOf(lines)
        if (draft == null || !draft.isAgreed) return FloorPlan.NotYet(lines.size, moreTrips(lines.size, draft))

        val turn = turnFor(lines, draft)
        val places = draft.shown.map { draft.turned(it, turn) }
        val left = places.minOf { it.first }
        val bottom = places.minOf { it.second }
        val spots = draft.shown.zip(places) { section, (x, y) ->
            SectionSpot(draft.ids[section], x - left, y - bottom, draft.spread(section), draft.tripsTo(section))
        }
        return FloorPlan.Ready(spots, draft.solver.joined.size)
    }

    /**
     * Where the user of [current] is: the newest visit to a section on the [plan] plus the steps since. Null when there is
     * no such visit. The first visits say little about which way the trip is turned, and the uncertainty shows that.
     */
    fun locate(plan: FloorPlan.Ready, current: WalkedTrip): Here? {
        val spots = plan.spots.associateBy { it.sectionId }
        val visit = current.visits.filter { it.sectionId in spots }.maxWithOrNull(compareBy({ it.atMillis }, { it.sectionId }))
            ?: return null
        val spot = spots.getValue(visit.sectionId)
        val atSpot = Here(spot.xMetres, spot.yMetres, max(PLACE_METRES, spot.spreadMetres))
        val line = TripLine.of(current) ?: return atSpot
        val last = line.stops.indexOfLast { it.sectionId in spots }
        if (last < 0 || line.stops[last].sectionId != visit.sectionId) return atSpot

        val legs = line.stops.drop(last + 1).map { it.leg } + line.since
        val dx = legs.sumOf { it.dx }
        val dy = legs.sumOf { it.dy }
        val (turnX, turnY) = meanTurn(line, plan.spots)
        // Averaged over all the ways the trip may be turned. When any way is possible this is the section itself, and
        // the uncertainty is all of the distance walked.
        val sure = turnX * turnX + turnY * turnY
        val unsure = (dx * dx + dy * dy) * max(0.0, 1 - sure) + legs.sumOf { it.variance }
        return Here(
            xMetres = spot.xMetres + turnX * dx - turnY * dy,
            yMetres = spot.yMetres + turnY * dx + turnX * dy,
            uncertaintyMetres = sqrt(atSpot.uncertaintyMetres * atSpot.uncertaintyMetres + unsure),
        )
    }

    /** The mean cosine and sine of the angle between a trip and the plan, over the angles that fit its visits. */
    private fun meanTurn(line: TripLine, spots: List<SectionSpot>): Pair<Double, Double> {
        val ids = (spots.map { it.sectionId } + line.stops.map { it.sectionId }).distinct()
        val evidence = TripEvidence(line, ids.withIndex().associate { it.value to it.index })
        val x = DoubleArray(ids.size) { spots.getOrNull(it)?.xMetres ?: 0.0 }
        val y = DoubleArray(ids.size) { spots.getOrNull(it)?.yMetres ?: 0.0 }
        evidence.useOnly(BooleanArray(ids.size) { it < spots.size })
        val ways = evidence.waysToFit(x, y, planOnGrid = true)
        val least = ways.first().misfit
        var c = 0.0
        var s = 0.0
        var total = 0.0
        for (way in ways) {
            val odds = exp((least - way.misfit) / 2)
            c += odds * way.certainty * cos(way.state.angle)
            s += odds * way.certainty * sin(way.state.angle)
            total += odds
        }
        return c / total to s / total
    }

    /** A solved plan in no particular orientation, with what the trips say about it. */
    internal class Draft(val ids: List<String>, val solver: PlanSolver) {
        private val looseness = solver.looseness()

        /** Sections that are held firmly enough to draw. */
        val shown = ids.indices.filter { solver.placed[it] && looseness[it] < LOOSE_METRES }
        private val misses = solver.disagreements.flatten()
        private val typicalMiss = median(misses.map { it.metres })

        /** The longer side of the shop. */
        private val size = if (shown.isEmpty()) 0.0 else max(
            shown.maxOf { solver.x[it] } - shown.minOf { solver.x[it] },
            shown.maxOf { solver.y[it] } - shown.minOf { solver.y[it] },
        )

        /** How far the trips are from agreeing: at most 1 when they do. */
        val strain = typicalMiss / max(1e-3, minOf(MISS_METRES, MISS_SHARE * size))
        val mostShared = solver.disagreements.maxOfOrNull { it.size } ?: 0
        val isAgreed = solver.joined.size >= 2 && mostShared >= SHARED_SECTIONS && shown.size >= SHARED_SECTIONS &&
            strain < (if (solver.joined.size < SEVERAL_TRIPS) FEW_TRIPS_STRAIN else 1.0) && againstChance() > BEYOND_CHANCE

        /**
         * How unlikely it is that trips with nothing in common would agree this well, as -ln of the probability. The best
         * fit of two random layouts of m points has a correlation of c or more with probability (1 - c²)^(m - 2).
         */
        fun againstChance(): Double {
            val trips = solver.disagreements.filter { it.size > 2 }
            val sum = trips.sumOf { misses ->
                val x = misses.map { solver.x[it.section] }
                val y = misses.map { solver.y[it.section] }
                val spread = x.sumOf { (it - x.average()).let { d -> d * d } } + y.sumOf { (it - y.average()).let { d -> d * d } }
                val c = (1 - misses.sumOf { it.metres * it.metres } / max(1e-6, 2 * spread)).coerceIn(0.0, 0.999)
                -(misses.size - 2) * ln(1 - c * c)
            }
            // Every trip was compared with the others, so with two trips it is the same comparison twice.
            return if (trips.isEmpty()) 0.0 else sum * (trips.size - 1) / trips.size
        }

        fun tripsTo(section: Int) = solver.joined.count { section in it.sections }

        fun spread(section: Int): Double {
            val own = misses.filter { it.section == section }.map { it.metres }
            if (own.isEmpty()) return max(looseness[section], typicalMiss)
            return sqrt(own.sumOf { it * it } / own.size)
        }

        fun turned(section: Int, angle: Double): Pair<Double, Double> {
            val x = solver.x[section]
            val y = solver.y[section]
            return cos(angle) * x - sin(angle) * y to sin(angle) * x + cos(angle) * y
        }
    }

    internal fun draft(trips: List<WalkedTrip>): Draft? = draftOf(lines(trips))

    private fun lines(trips: List<WalkedTrip>): List<TripLine> = trips
        .mapNotNull { TripLine.of(it) }
        .filter { it.stops.isNotEmpty() }
        .distinctBy { it.key }
        .sortedWith(compareBy({ it.startedAtMillis }, { it.key }))

    private fun draftOf(lines: List<TripLine>): Draft? {
        val ids = lines.flatMap { line -> line.stops.map { it.sectionId } }.distinct().sorted()
        val index = ids.withIndex().associate { it.value to it.index }
        val solver = PlanSolver(lines.map { TripEvidence(it, index) }, ids.size)
        return if (solver.solve()) Draft(ids, solver) else null
    }

    /** How many trips it took in simulated shops, by how far the trips so far are from agreeing. */
    private fun moreTrips(tracked: Int, draft: Draft?): Int {
        val usual = max(1, USUAL_TRIPS - tracked)
        if (draft == null || tracked < 2 || draft.mostShared < SHARED_SECTIONS) return usual
        return max(usual, ceil(draft.strain).toInt().coerceIn(1, 5))
    }

    /**
     * The angle that puts the aisles along x and y and the door at the bottom.
     *
     * Which of the four ways is up can be close, for example with the door in a corner, and must not change with every
     * trip. So the first trips that made a plan decide it for good, unless later trips clearly start somewhere else.
     */
    private fun turnFor(lines: List<TripLine>, draft: Draft): Double {
        val aisles = aisleAngle(draft)
        val scores = (0 until 4).map { height(lines, draft, aisles + it * QUARTER) }
        val first = (2 until lines.size).firstNotNullOfOrNull { count ->
            if (count > 8 && count % 8 != 0) return@firstNotNullOfOrNull null
            draftOf(lines.take(count))?.takeIf { it.isAgreed }?.let { lines.take(count) to it }
        }
        val best = scores.indices.minBy { scores[it] }
        if (first == null) return aisles + best * QUARTER

        val (firstLines, firstDraft) = first
        val firstAisles = aisleAngle(firstDraft)
        val up = firstAisles + QUARTER * (0 until 4).minBy { height(firstLines, firstDraft, firstAisles + it * QUARTER) }
        val between = angleBetween(firstDraft, up, draft)
        val kept = Math.floorMod(Math.round((between - aisles) / QUARTER), 4)
        return aisles + QUARTER * if (scores[kept] - scores[best] > CLEARLY_ELSEWHERE) best else kept
    }

    /** How far up the plan the trips start on average, 0 at the bottom and 1 at the top, when it is turned by [angle]. */
    private fun height(lines: List<TripLine>, draft: Draft, angle: Double): Double {
        val up = draft.shown.associate { draft.ids[it] to draft.turned(it, angle).second }
        val bottom = up.values.min()
        val range = max(1.0, up.values.max() - bottom)
        val starts = lines.mapNotNull { up[it.stops.first().sectionId] }
        return if (starts.isEmpty()) 0.0 else starts.sumOf { (it - bottom) / range } / starts.size
    }

    /** The angle by which [to] has to be turned to lie like [from] does when that is turned by [fromAngle]. */
    private fun angleBetween(from: Draft, fromAngle: Double, to: Draft): Double {
        val placeInTo = to.shown.associateBy { to.ids[it] }
        val pairs = from.shown.mapNotNull { a -> placeInTo[from.ids[a]]?.let { b -> from.turned(a, fromAngle) to to.turned(b, 0.0) } }
        if (pairs.isEmpty()) return fromAngle
        val ax = pairs.sumOf { it.first.first } / pairs.size
        val ay = pairs.sumOf { it.first.second } / pairs.size
        val bx = pairs.sumOf { it.second.first } / pairs.size
        val by = pairs.sumOf { it.second.second } / pairs.size
        val c = pairs.sumOf { (a, b) -> (a.first - ax) * (b.first - bx) + (a.second - ay) * (b.second - by) }
        val s = pairs.sumOf { (a, b) -> (a.second - ay) * (b.first - bx) - (a.first - ax) * (b.second - by) }
        return atan2(s, c)
    }

    /** The angle that turns the aisles onto the axes, from the trips that show them or else from the ways between sections. */
    private fun aisleAngle(draft: Draft): Double {
        val onGrid = draft.solver.joined.filter { it.onGrid }
        val angles = if (onGrid.isNotEmpty()) onGrid.map { it.angle to 1.0 } else draft.solver.joined.flatMap { it.directions() }
        val c = angles.sumOf { (angle, weight) -> weight * cos(4 * angle) }
        val s = angles.sumOf { (angle, weight) -> weight * sin(4 * angle) }
        return -atan2(s, c) / 4
    }

    private fun median(values: List<Double>) = if (values.isEmpty()) Double.MAX_VALUE else values.sorted()[values.size / 2]

    private const val QUARTER = PI / 2
    private const val PLACE_METRES = 1.2
    private const val SHARED_SECTIONS = 4
    private const val MISS_METRES = 4.0
    private const val MISS_SHARE = 0.2

    /** One standard deviation. Above it one section in four was more than 5 metres off in simulated shops. */
    private const val LOOSE_METRES = 4.0
    private const val BEYOND_CHANCE = 7.0

    /** With few trips the typical miss rests on few comparisons and can look good by luck, so it has to be better. */
    private const val SEVERAL_TRIPS = 5
    private const val FEW_TRIPS_STRAIN = 0.75
    private const val USUAL_TRIPS = 3
    private const val CLEARLY_ELSEWHERE = 0.35
}
