package app.aisle.core.map

import app.aisle.core.trip.FinishedTrip
import app.aisle.core.trip.Tick
import app.aisle.core.trip.WalkingOrder
import kotlin.math.pow

/** One visit to a stop on one trip. [weight] is how many products were noticed there. */
internal class Visit(val stop: Int, val weight: Int, val from: Long, val to: Long)

/**
 * The trips as routes past numbered stops, oldest first, each stop at most once per trip and every route pointing away
 * from the door. [visits] may repeat stops.
 */
internal class Routes(private val stopCount: Int, visits: List<List<Visit>>) {
    val routes: List<List<Visit>> = pointingFromTheDoor(visits.map(::oncePerStop))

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

    /** Where a stop was passed more than once, the first proper look counts: people go back for what they forgot. */
    private fun oncePerStop(visits: List<Visit>): List<Visit> {
        val most = visits.groupBy { it.stop }.mapValues { (_, all) -> all.maxOf { it.weight } }
        val taken = HashSet<Int>()
        return visits.filter { it.weight * 2 >= most.getValue(it.stop) && taken.add(it.stop) }
    }

    /** A trip that runs against the others was walked from the other end, which says as much about the order as they do. */
    private fun pointingFromTheDoor(routes: List<List<Visit>>): List<List<Visit>> {
        val at = positions(routes)
        val agreement = Array(routes.size) { IntArray(routes.size) }
        val pairs = Array(routes.size) { IntArray(routes.size) }
        for (t in routes.indices) for (u in 0 until t) {
            val shared = routes[t].map { at[u][it.stop] }.filter { it >= 0 }
            var balance = 0
            for (i in shared.indices) for (j in i + 1 until shared.size) balance += if (shared[i] < shared[j]) 1 else -1
            agreement[t][u] = balance
            agreement[u][t] = balance
            pairs[t][u] = shared.size * (shared.size - 1) / 2
            pairs[u][t] = pairs[t][u]
        }
        val direction = IntArray(routes.size) { 1 }
        fun runsBackwards(trip: Int, among: IntRange): Boolean {
            var balance = 0
            var total = 0
            for (u in among) {
                balance += agreement[trip][u] * direction[u]
                total += pairs[trip][u]
            }
            return total >= FEWEST_PAIRS && balance * direction[trip] < -REVERSED * total
        }
        for (t in routes.indices) if (runsBackwards(t, 0 until t)) direction[t] = -1
        repeat(3) { for (t in routes.indices) if (runsBackwards(t, routes.indices)) direction[t] = -direction[t] }
        val comparable = routes.indices.filter { t -> pairs[t].any { it > 0 } }
        val balance = comparable.sumOf { direction[it] }
        val turn = if (balance != 0) balance < 0 else comparable.isNotEmpty() && direction[comparable[0]] < 0
        return routes.mapIndexed { t, route ->
            val backwards = t in comparable && (direction[t] < 0) != turn
            if (backwards) route.asReversed() else route
        }
    }

    private fun positions(routes: List<List<Visit>>): List<IntArray> = routes.map { route ->
        IntArray(stopCount) { -1 }.also { at -> route.forEachIndexed { i, visit -> at[visit.stop] = i } }
    }

    private companion object {
        const val HALF_LIFE_TRIPS = 5.0
        const val FEWEST_PAIRS = 3
        const val REVERSED = 0.5
        const val STOP_MILLIS = 60_000L
        const val TRIP_MILLIS = 7 * 24 * 60 * 60_000L
    }
}
