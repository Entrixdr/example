package app.aisle.core.trip

import kotlin.math.abs

/** Sorts a shopping list into the order its owner walks one store. */
object WalkingOrder {
    /** Register ticks: this many different items, each ticked at most [BURST_GAP_MILLIS] after the one before. */
    private const val BURST_ITEMS = 4
    private const val BURST_GAP_MILLIS = 3_000L

    /** How far ahead of now a trip may be dated before its date is taken for a wrong clock. */
    private const val CLOCK_TOLERANCE_MILLIS = 24 * 60 * 60_000L

    private const val MAX_TRIPS = 200

    /**
     * Returns [items] (item keys in the order they were added) in walking order for the store that [history] is from.
     * The result has exactly the same entries, duplicates included. [history] may be in any order.
     *
     * Items ticked before at this store come in learned order. Others go next to their category, or after its place in
     * the store when the list has nothing else from it. What cannot be placed goes last, in added order.
     */
    fun order(items: List<String>, history: List<FinishedTrip>, nowMillis: Long): List<String> {
        val latestBelievable = nowMillis + CLOCK_TOLERANCE_MILLIS
        val walks = history
            .sortedWith(compareBy({ it.finishedAtMillis <= latestBelievable }, { it.finishedAtMillis }))
            .map { walkedOrder(it.ticks) }
            .filter { it.size >= 2 }
            .takeLast(MAX_TRIPS)
        if (items.isEmpty() || walks.isEmpty()) return items

        val layout = StoreLayout.learn(walks, items.toSet())
        val placeOf = layout.withIndex().associate { it.value to it.index }
        val placesOf = layout.indices.groupBy { Categories.of(layout[it]) }
        val listed = items.mapNotNull { placeOf[it] }.toSet()

        fun placeOfNew(item: String): Int? {
            val places = Categories.of(item)?.let { placesOf[it] } ?: return null
            val middle = places[places.size / 2]
            return places.filter { it in listed }.minByOrNull { abs(it - middle) } ?: middle
        }

        class Placed(val item: String, val place: Int, val isNew: Boolean)
        return items
            .map { item ->
                val known = placeOf[item]
                Placed(item, known ?: placeOfNew(item) ?: Int.MAX_VALUE, known == null)
            }
            .sortedWith(compareBy(Placed::place, Placed::isNew))
            .map { it.item }
    }

    /**
     * The items of one trip in the order they were really picked up: each at its last tick, without register bursts.
     * Goes by the order of [ticks] and not by their times, because the clock may change during a trip.
     */
    private fun walkedOrder(ticks: List<Tick>): List<String> {
        val inBurst = BooleanArray(ticks.size)
        var start = 0
        for (i in 1..ticks.size) {
            val gap = if (i < ticks.size) ticks[i].atMillis - ticks[i - 1].atMillis else Long.MAX_VALUE
            if (gap in -BURST_GAP_MILLIS..BURST_GAP_MILLIS) continue
            if (ticks.subList(start, i).distinctBy { it.itemKey }.size >= BURST_ITEMS) inBurst.fill(true, start, i)
            start = i
        }
        val lastTick = ticks.withIndex().associate { it.value.itemKey to it.index }
        return ticks.indices.filter { !inBurst[it] && lastTick[ticks[it].itemKey] == it }.map { ticks[it].itemKey }
    }
}
