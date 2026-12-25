package app.aisle.ui.list

import app.aisle.core.map.MappedOrder
import app.aisle.core.map.StoreMap
import app.aisle.core.trip.FinishedTrip
import app.aisle.data.ActiveTrip
import app.aisle.data.ListItem

/**
 * Where each item of a trip goes on the list. It sorts again only when something is added or renamed, or the trip, shop
 * or history changes, so rows never move under a thumb because something else was ticked or a shelf was scanned.
 */
internal class ListOrder private constructor(private val basis: Basis?, private val places: Map<Long, Int>) {
    constructor() : this(null, emptyMap())

    private data class Basis(val tripId: Long, val storeId: Long, val history: List<FinishedTrip>, val keys: Map<Long, String>)

    /** False when there is a reason to sort again. */
    fun isStillGood(trip: ActiveTrip, history: List<FinishedTrip>): Boolean = basis != null && basis.tripId == trip.id &&
        basis.storeId == trip.store.id && basis.history == history && trip.items.all { basis.keys[it.id] == it.key }

    /** [map] is only looked at when it sorts. A map that comes later waits for the next reason to sort. */
    fun next(trip: ActiveTrip, history: List<FinishedTrip>, map: StoreMap?, nowMillis: Long): ListOrder {
        if (isStillGood(trip, history)) return this
        val idsOf = trip.items.groupBy({ it.key }, { it.id }).mapValues { ArrayDeque(it.value) }
        val ids = MappedOrder.order(trip.items.map { it.key }, history, map, nowMillis).map { idsOf.getValue(it).removeFirst() }
        return ListOrder(
            Basis(trip.id, trip.store.id, history, trip.items.associate { it.id to it.key }),
            ids.withIndex().associate { it.value to it.index },
        )
    }

    fun sorted(items: List<ListItem>): List<ListItem> = items.sortedBy { places[it.id] ?: Int.MAX_VALUE }
}
