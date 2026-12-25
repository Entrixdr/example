package app.aisle.core.map

import app.aisle.core.trip.Category
import app.aisle.core.trip.FinishedTrip
import app.aisle.core.trip.Tick
import app.aisle.core.trip.WalkingOrder
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sign

/** One visit to a stop on one trip. [weight] is how many products were noticed there. */
internal class Visit(val stop: Int, val weight: Int, val from: Long, val to: Long)

/**
 * The trips as routes past numbered stops, oldest first, each stop at most once per trip and every route pointing away
 * from the door. [visits] may repeat stops.
 */
internal class Routes(private val stopCount: Int, visits: List<List<Visit>>, private val categoryOf: (Int) -> Category?) {
    val routes: List<List<Visit>>

    init {
        val isBackwards = runBackwards(visits.map(::oncePerStop))
        val fromTheDoor = visits.mapIndexed { t, trip -> if (isBackwards[t]) trip.asReversed() else trip }
        val firstLooks = visits.mapIndexed { t, trip -> oncePerStop(trip).let { if (isBackwards[t]) it.asReversed() else it } }
        routes = withoutOldPlaces(onUsualVisits(fromTheDoor, firstLooks))
    }

    /** Position of every stop on every route, -1 when it was not passed. */
    private val positions: List<IntArray> = positions(routes)
    private val weights = DoubleArray(routes.size) { 0.5.pow((routes.size - 1 - it) / HALF_LIFE_TRIPS) }

    /** Stops in walking order. [keyOf] gives a different item key for every stop, one that belongs to the stop's category. */
    fun order(keyOf: (Int) -> String): List<Int> {
        val stopOf = (0 until stopCount).associateBy(keyOf)
        // The clock of the synthetic trips only has to run forwards, slowly enough for nothing to look like a till.
        val history = routes.mapIndexed { t, route ->
            FinishedTrip(t * TRIP_MILLIS, route.mapIndexed { i, visit -> Tick(keyOf(visit.stop), t * TRIP_MILLIS + i * STOP_MILLIS) })
        }
        val firstSeen = LinkedHashSet(routes.flatten().map { it.stop }).apply { addAll(0 until stopCount) }
        return WalkingOrder.order(firstSeen.map(keyOf), history, routes.size * TRIP_MILLIS).map(stopOf::getValue)
    }

    /** Above zero when trips, the recent ones counting more, passed [a] before [b]; zero when none passed both. */
    fun lead(a: Int, b: Int): Double {
        var lead = 0.0
        for (t in positions.indices) {
            val one = positions[t][a]
            val other = positions[t][b]
            if (one >= 0 && other >= 0) lead += if (one < other) weights[t] else -weights[t]
        }
        return lead
    }

    fun tripsPast(stop: Int): Int = positions.count { it[stop] >= 0 }

    fun wasPassed(trip: Int, stop: Int): Boolean = positions[trip][stop] >= 0

    /** Until more is known, the first proper look at a stop counts: people go back for what they forgot. */
    private fun oncePerStop(visits: List<Visit>): List<Visit> {
        val most = visits.groupBy { it.stop }.mapValues { (_, all) -> all.maxOf { it.weight } }
        val taken = HashSet<Int>()
        return visits.filter { it.weight * 2 >= most.getValue(it.stop) && taken.add(it.stop) }
    }

    /** True for each trip that runs against the others. It was walked from the other end, which says as much about the order as they do. */
    private fun runBackwards(routes: List<List<Visit>>): BooleanArray {
        val at = positions(routes)
        val pairs = Array(routes.size) { IntArray(routes.size) }
        val balance = Array(routes.size) { IntArray(routes.size) }
        val likeness = Array(routes.size) { DoubleArray(routes.size) }
        for (t in routes.indices) for (u in 0 until t) {
            val shared = routes[t].map { at[u][it.stop] }.filter { it >= 0 }
            if (shared.size < 2) continue
            var sameWay = 0
            for (i in shared.indices) for (j in i + 1 until shared.size) sameWay += if (shared[i] < shared[j]) 1 else -1
            pairs[t][u] = shared.size * (shared.size - 1) / 2
            pairs[u][t] = pairs[t][u]
            balance[t][u] = sameWay
            balance[u][t] = sameWay
            // Pairs grow with the square of the stops, but every stop is only one thing the trips agree on.
            likeness[t][u] = sameWay / (shared.size - 1.0)
            likeness[u][t] = likeness[t][u]
        }
        val forwards = DoubleArray(routes.size) { 1 + PRODUCE_FIRST * startsWithProduce(routes[it]) + OLDEST_DECIDES * (routes.size - it) / routes.size }
        val direction = Directions(likeness, forwards).best()
        return BooleanArray(routes.size) { t ->
            val agreeing = routes.indices.sumOf { balance[t][it] * direction[it] }
            // Going round the shop in another order also runs against the others, but in parts.
            direction[t] < 0 && agreeing < -REVERSED * pairs[t].sum()
        }
    }

    /** Where a trip passed a stop more than once, takes the visit that fits best with where the other trips passed it. */
    private fun onUsualVisits(walks: List<List<Visit>>, routes: List<List<Visit>>): List<List<Visit>> {
        val at = positions(routes)
        val sidesOf = HashMap<Int, IntArray>()
        /** On how many more trips [stop] came after each other stop than before it. */
        fun sides(stop: Int) = sidesOf.getOrPut(stop) {
            IntArray(stopCount).also { sides ->
                for (u in routes.indices) if (at[u][stop] >= 0) for (other in routes[u]) sides[other.stop] += (at[u][stop] - at[u][other.stop]).sign
            }
        }
        return walks.mapIndexed { t, walk ->
            val visitsOf = walk.indices.groupBy { walk[it].stop }
            if (visitsOf.values.all { it.size == 1 }) return@mapIndexed routes[t]
            val first = routes[t].associate { visit -> visit.stop to walk.indexOfFirst { it === visit } }
            val usual = visitsOf.map { (stop, visits) ->
                if (visits.size == 1) return@map visits[0]
                val sides = sides(stop)
                fun elsewhere(other: Int) = sides[other] - (at[t][stop] - at[t][other]).sign
                fun fit(visit: Int) = first.entries.sumOf { (other, place) -> (visit - place).sign * elsewhere(other).sign }
                visits.maxWith(compareBy({ fit(it) }, { it == first[stop] }))
            }
            usual.sorted().map(walk::get)
        }
    }

    /** 1 when fruit and veg came before the departments at the far end of nearly every shop, -1 when after, 0 when it can't be told. */
    private fun startsWithProduce(route: List<Visit>): Int {
        var balance = 0
        var produce = 0
        var farEnd = 0
        for (visit in route) when (categoryOf(visit.stop)) {
            Category.PRODUCE -> { balance -= farEnd; produce++ }
            Category.FROZEN, Category.ALCOHOL, Category.HOUSEHOLD -> { balance += produce; farEnd++ }
            else -> {}
        }
        return balance.sign
    }

    /**
     * The directions that make the trips agree best, all looked at together: one by one, an early mistake or a few short
     * trips that fit either way can turn the whole map round. [forwards] is how much each trip leans towards having been
     * walked from the door, which decides what the trips themselves cannot.
     */
    private class Directions(private val likeness: Array<DoubleArray>, private val forwards: DoubleArray) {
        private val trips = likeness.indices

        fun best(): IntArray {
            val asWalked = IntArray(likeness.size) { 1 }
            val grown = grown()
            return listOf(asWalked, grown, turned(grown)).map(::improved).flatMap { listOf(it, improved(turned(it))) }.maxByOrNull(::score) ?: asWalked
        }

        private fun turned(direction: IntArray) = IntArray(direction.size) { -direction[it] }

        private fun score(direction: IntArray): Double =
            trips.sumOf { t -> direction[t] * (forwards[t] + (0 until t).sumOf { likeness[t][it] * direction[it] }) }

        /** Starts with one trip and always adds the one that the trips so far say most about. */
        private fun grown(): IntArray {
            val direction = IntArray(likeness.size)
            val say = DoubleArray(likeness.size)
            repeat(likeness.size) {
                val next = trips.filter { direction[it] == 0 }.maxBy { abs(say[it]) }
                direction[next] = if (say[next] < 0) -1 else 1
                for (t in trips) say[t] += likeness[next][t] * direction[next]
            }
            return direction
        }

        private fun improved(start: IntArray): IntArray {
            val direction = start.copyOf()
            repeat(3 * direction.size) {
                val worst = trips.minByOrNull { fit(it, direction) } ?: return direction
                if (fit(worst, direction) >= 0) return direction
                direction[worst] = -direction[worst]
            }
            return direction
        }

        private fun fit(trip: Int, direction: IntArray): Double =
            direction[trip] * (forwards[trip] + trips.sumOf { likeness[trip][it] * direction[it] })
    }

    /**
     * Leaves out where a stop used to be, once two trips in a row found it on the other side of much of what it was before or
     * after. The stops it moved past see the same thing from the other side, so the clearest move is settled first.
     */
    private fun withoutOldPlaces(routes: List<List<Visit>>): List<List<Visit>> {
        val at = positions(routes)
        val passes = List(stopCount) { stop -> routes.indices.filter { at[it][stop] >= 0 } }
        val since = IntArray(stopCount)
        val moves = arrayOfNulls<Move>(stopCount)
        fun look(stop: Int) {
            moves[stop] = if (since[stop] == 0) moveOf(stop, passes[stop], at, routes, since) else null
        }
        for (stop in 0 until stopCount) look(stop)
        while (true) {
            val stop = moves.indices.filter { moves[it] != null }.maxByOrNull { moves[it]!!.clarity } ?: break
            since[stop] = moves[stop]!!.since
            for (other in 0 until stopCount) if (moves[other] != null) look(other)
        }
        return routes.mapIndexed { t, route -> if (route.any { t < since[it.stop] }) route.filter { t >= since[it.stop] } else route }
    }

    private class Move(val since: Int, val clarity: Double)

    /** The trip since when the ones past [stop] contradict the ones before, or null when they never clearly do. */
    private fun moveOf(stop: Int, passes: List<Int>, at: List<IntArray>, routes: List<List<Visit>>, since: IntArray): Move? {
        if (passes.size < 3) return null
        fun side(trip: Int, visit: Visit): Int = if (trip < since[visit.stop]) 0 else (at[trip][stop] - at[trip][visit.stop]).sign
        val before = IntArray(stopCount)
        for (trip in passes) for (visit in routes[trip]) before[visit.stop] += side(trip, visit)
        val after = IntArray(stopCount)

        fun saysSo(trip: Int): Boolean {
            var passed = 0
            var told = 0
            for (visit in routes[trip]) {
                val side = side(trip, visit) * before[visit.stop].sign
                if (side < 0) passed++
                if (side != 0) told++
            }
            return passed >= FEWEST_PASSED && passed * 4 >= told
        }
        /** A single tick may just have come late, so two of those are not enough. */
        fun isWitnessed(trips: List<Int>): Boolean {
            val saying = trips.filter(::saysSo)
            return saying.size >= 2 && saying.size * 4 >= trips.size * 3 && saying.sumOf { minOf(2, routes[it][at[it][stop]].weight) } >= 3
        }

        var best: Move? = null
        for (i in passes.indices.reversed()) {
            if (i == 0) break
            for (visit in routes[passes[i]]) {
                before[visit.stop] -= side(passes[i], visit)
                after[visit.stop] += side(passes[i], visit)
            }
            if (i > passes.size - 2) continue
            var against = 0
            var likewise = 0
            for (other in 0 until stopCount) {
                val said = minOf(abs(before[other]), abs(after[other]))
                if (before[other].sign == after[other].sign) likewise += said else against += said
            }
            val clarity = against / (against + likewise + 2.0)
            if (clarity >= maxOf(CLEARLY_MOVED, best?.clarity ?: 0.0) && isWitnessed(passes.drop(i))) best = Move(passes[i], clarity)
        }
        return best
    }

    private fun positions(routes: List<List<Visit>>): List<IntArray> = routes.map { route ->
        IntArray(stopCount) { -1 }.also { at -> route.forEachIndexed { i, visit -> at[visit.stop] = i } }
    }

    private companion object {
        const val HALF_LIFE_TRIPS = 5.0
        const val REVERSED = 0.33

        /** Worth a third of a trip: enough when the trips are evenly split, not enough to argue with them. */
        const val PRODUCE_FIRST = 0.3

        /** Only for a tie, so that the map does not turn round when the second trip goes the other way. */
        const val OLDEST_DECIDES = 0.01
        const val FEWEST_PASSED = 2
        const val CLEARLY_MOVED = 0.25
        const val STOP_MILLIS = 60_000L
        const val TRIP_MILLIS = 7 * 24 * 60 * 60_000L
    }
}
