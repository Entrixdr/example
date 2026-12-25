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
    /** The aisle of all its products that have one. */
    val aisle: Long?,
)

/**
 * All trips cleaned up, oldest first: misreadings resolved, till ticks and packets checked at home dropped, views gathered.
 * Trips left empty are gone. A product is only in the aisle it was last seen in: what was seen of it in others is left out.
 */
internal class Walks(
    val products: List<ProductNames.Product>,
    /** The aisle of each product, null when none was ever given. */
    val aisles: List<Aisle?>,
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

        private class Draft(val isView: Boolean, val firstKey: String) {
            val sightings = ArrayList<Sighting>()
        }

        /** [trips] are oldest first. */
        fun of(trips: List<TripTrace>, names: ProductNames): Walks {
            val all = trips.map { trip -> drafts(trip.inShop().mapNotNull(::usable)) }
            val seen = all.flatten().flatMapIndexed { view, draft ->
                draft.sightings.map { ProductNames.Seen(it.itemKey, it.name, view.toLong(), it.priceCents) }
            }
            val grouped = names.group(seen)
            fun productOf(sighting: Sighting) = grouped.indexOfKey.getValue(sighting.itemKey)
            val aisles = arrayOfNulls<Aisle>(grouped.products.size)
            for (trip in all) for (draft in trip) for (sighting in draft.sightings) sighting.aisle?.let { aisles[productOf(sighting)] = it }
            val drafts = all.map { trip -> trip.flatMap { inOneAisle(it, aisles, ::productOf) } }.filter { it.isNotEmpty() }
            var index = 0
            val walks = drafts.mapIndexed { t, trip ->
                trip.map { draft ->
                    val products = draft.sightings.map(::productOf).distinct().toIntArray()
                    val times = draft.sightings.map { it.atMillis }
                    Moment(
                        index++, t, draft.isView, products, times.min(), times.max(), draft.firstKey,
                        products.asList().firstNotNullOfOrNull { aisles[it] }?.id,
                    )
                }
            }
            return Walks(grouped.products, aisles.toList(), walks, all.lastOrNull().orEmpty().isNotEmpty()).also { it.count(drafts.flatten(), grouped) }
        }

        /**
         * Leaves out what has since been seen in another aisle. What was read without saying where can turn out to stand in several
         * aisles, and is taken apart; the products without an aisle stay with most of the others.
         */
        private fun inOneAisle(draft: Draft, aisles: Array<Aisle?>, productOf: (Sighting) -> Int): List<Draft> {
            fun aisleOf(sighting: Sighting) = aisles[productOf(sighting)]?.id
            val there = draft.sightings.filter { it.aisle == null || it.aisle.id == aisleOf(it) }
            val byAisle = there.groupBy(::aisleOf)
            if (there.size == draft.sightings.size && (byAisle.keys - null).size < 2) return listOf(draft)
            val most = byAisle.filterKeys { it != null }.maxByOrNull { it.value.size }?.key
            return there.groupBy { aisleOf(it) ?: most }.map { (aisle, some) ->
                Draft(draft.isView, if (aisle == most) draft.firstKey else some[0].itemKey).apply { sightings += some }
            }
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
            val views = HashMap<Pair<Long, Long?>, Draft>()
            val drafts = ArrayList<Draft>()
            for ((i, sighting) in sightings.withIndex()) {
                if (i in dropped) continue
                val view = sighting.viewId?.let { it to sighting.aisle?.id }
                val draft = view?.let(views::get) ?: Draft(view != null, sighting.itemKey).also { drafts += it }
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
