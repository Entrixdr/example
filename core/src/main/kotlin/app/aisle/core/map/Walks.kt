package app.aisle.core.map

import app.aisle.core.itemKey

/** Products noticed together: one shelf view, one tick or one product scan. [products] are numbers in [Walks.products]. */
internal class Moment(
    val index: Int,
    val trip: Int,
    val isView: Boolean,
    val products: IntArray,
    val from: Long,
    val to: Long,
    /** What was noticed first, as it was read. */
    val firstKey: String,
)

/**
 * All trips cleaned up, oldest first: misreadings resolved, till ticks and packets checked at home dropped, views gathered.
 * Trips left empty are gone.
 */
internal class Walks(
    val products: List<ProductNames.Product>,
    val trips: List<List<Moment>>,
    /** False when nothing usable was noticed on the newest trip yet. */
    val hasNewestTrip: Boolean,
) {
    val moments: List<Moment> = trips.flatten()
    val timesSeen = IntArray(products.size)
    val lastSeen = LongArray(products.size)
    val lastPrice = arrayOfNulls<Long>(products.size)
    val lastPriceAt = arrayOfNulls<Long>(products.size)

    companion object {
        /** Till ticks: this many different items, each ticked at most [BURST_GAP_MILLIS] after the one before. */
        private const val BURST_ITEMS = 4
        private const val BURST_GAP_MILLIS = 3_000L

        private class Draft(val isView: Boolean) {
            val sightings = ArrayList<Sighting>()
        }

        /** [trips] are oldest first. */
        fun of(trips: List<TripTrace>, names: ProductNames): Walks {
            val all = trips.map { trip -> drafts(trip.inShop().mapNotNull(::usable)) }
            val drafts = all.filter { it.isNotEmpty() }
            val seen = drafts.flatten().flatMapIndexed { view, draft ->
                draft.sightings.map { ProductNames.Seen(it.itemKey, it.name, view.toLong(), it.priceCents) }
            }
            val grouped = names.group(seen)
            var index = 0
            val walks = drafts.mapIndexed { t, trip ->
                trip.map { draft ->
                    val products = draft.sightings.map { grouped.indexOfKey.getValue(it.itemKey) }.distinct().toIntArray()
                    val times = draft.sightings.map { it.atMillis }
                    Moment(index++, t, draft.isView, products, times.min(), times.max(), draft.sightings[0].itemKey)
                }
            }
            return Walks(grouped.products, walks, all.lastOrNull().orEmpty().isNotEmpty()).also { it.count(drafts.flatten(), grouped) }
        }

        private fun usable(sighting: Sighting): Sighting? {
            val key = sighting.itemKey.trim().ifEmpty { itemKey(sighting.name) }
            val name = sighting.name.trim().ifEmpty { key }
            return when {
                key.isEmpty() -> null
                key == sighting.itemKey && name == sighting.name -> sighting
                else -> sighting.copy(itemKey = key, name = name)
            }
        }

        private fun drafts(sightings: List<Sighting>): List<Draft> {
            val dropped = tillTicksAndRepeats(sightings)
            val views = HashMap<Long, Draft>()
            val drafts = ArrayList<Draft>()
            for ((i, sighting) in sightings.withIndex()) {
                if (i in dropped) continue
                val view = sighting.viewId
                val draft = view?.let(views::get) ?: Draft(view != null).also { drafts += it }
                if (view != null) views[view] = draft
                draft.sightings += sighting
            }
            return drafts
        }

        /**
         * Like the walking order: a burst of ticks is someone at the till, and of several ticks of one item only the last
         * was the real one. Goes by the order of the sightings, because the clock may change during a trip.
         */
        private fun tillTicksAndRepeats(sightings: List<Sighting>): Set<Int> {
            val ticks = sightings.indices.filter { sightings[it].source == SightingSource.PICKED_UP && sightings[it].viewId == null }
            val dropped = HashSet<Int>()
            var start = 0
            for (i in 1..ticks.size) {
                if (i < ticks.size && gap(sightings[ticks[i - 1]].atMillis, sightings[ticks[i]].atMillis) <= BURST_GAP_MILLIS) continue
                val run = ticks.subList(start, i)
                if (run.distinctBy { sightings[it].itemKey }.size >= BURST_ITEMS) dropped += run
                start = i
            }
            val lastTick = ticks.associateBy { sightings[it].itemKey }
            return dropped.apply { addAll(ticks.filter { lastTick[sightings[it].itemKey] != it }) }
        }

        /** Time between two moments, never negative and never overflowing. */
        fun gap(a: Long, b: Long): Long {
            val gap = if (a > b) a - b else b - a
            return if (gap < 0) Long.MAX_VALUE else gap
        }
    }

    private fun count(drafts: List<Draft>, grouped: ProductNames.Grouped) {
        for ((draft, moment) in drafts.zip(moments)) {
            for (product in moment.products) timesSeen[product]++
            for (sighting in draft.sightings) {
                val product = grouped.indexOfKey.getValue(sighting.itemKey)
                lastSeen[product] = sighting.atMillis
                if (sighting.priceCents == null) continue
                lastPrice[product] = sighting.priceCents
                lastPriceAt[product] = sighting.atMillis
            }
        }
    }
}
