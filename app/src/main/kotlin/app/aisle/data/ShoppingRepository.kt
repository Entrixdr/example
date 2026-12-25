package app.aisle.data

import app.aisle.core.MultiBuy
import app.aisle.core.trip.FinishedTrip
import kotlinx.coroutines.flow.Flow

data class Store(val id: Long, val name: String)

data class ListItem(
    val id: Long,
    val name: String,
    val key: String,
    val quantity: Int,
    val priceCents: Long?,
    val multiBuy: MultiBuy?,
    /** true when the price is what was paid last time, not confirmed on this trip */
    val priceIsRemembered: Boolean,
    val pickedAtMillis: Long?,
    val addedAtMillis: Long,
    val barcode: String?,
)

data class ActiveTrip(val id: Long, val store: Store, val items: List<ListItem>)

data class Suggestion(val name: String, val lastPriceCents: Long?, val timesBought: Int)

/**
 * The shopping list, its stores and what was bought before.
 *
 * Ids that no longer exist, or that belong to a finished trip, are ignored: the screen may be a moment behind.
 * Blank names, quantities below one and negative prices throw [IllegalArgumentException].
 *
 * A remembered price is the most recent confirmed price for the item at this store, else at any store. Multi-buy
 * offers are not remembered, because they expire; an offer without a single price is remembered as its per-unit share.
 */
interface ShoppingRepository {
    val stores: Flow<List<Store>>

    /** null until the first store exists; items in added order */
    val activeTrip: Flow<ActiveTrip?>

    /** Newest last. */
    fun history(storeId: Long): Flow<List<FinishedTrip>>

    /** Returns the new id. The first store becomes active. */
    suspend fun addStore(name: String): Long

    suspend fun renameStore(id: Long, name: String)

    /**
     * Deletes the store with its history and prices. If it is active, the most recently visited other store becomes
     * active and takes over the current list. Throws [IllegalStateException] for the last store.
     */
    suspend fun deleteStore(id: Long)

    /** Moves the current list, ticked and unticked, to the store and looks remembered prices up again there. */
    suspend fun switchStore(id: Long)

    /**
     * Returns the item's id. When the same item is already on the list and unticked, adds to its quantity and takes
     * the given price. Throws [IllegalStateException] when there is no store yet.
     */
    suspend fun addItem(
        name: String,
        quantity: Int = 1,
        priceCents: Long? = null,
        multiBuy: MultiBuy? = null,
        barcode: String? = null,
    ): Long

    suspend fun updateItem(id: Long, name: String, quantity: Int)

    suspend fun removeItem(id: Long)

    /** Undo for [removeItem], keeping the id. */
    suspend fun restoreItem(item: ListItem)

    /** A null price leaves the price as it is, so a remembered one stays marked as remembered. */
    suspend fun tick(id: Long, priceCents: Long?, multiBuy: MultiBuy? = null)

    suspend fun untick(id: Long)

    /** Sets exactly what is given: null for both clears the price. */
    suspend fun setPrice(id: Long, priceCents: Long?, multiBuy: MultiBuy? = null)

    /**
     * Items bought on finished trips and not waiting on the list, most often bought first. [prefix] matches the start
     * of any word; blank gives the most bought overall.
     */
    suspend fun suggestions(prefix: String, limit: Int = 8): List<Suggestion>

    /**
     * Closes the trip and starts a new one at the same store. Unticked items carry over when [keepUnticked], with new
     * ids. A trip with nothing ticked leaves no history entry.
     */
    suspend fun finishTrip(keepUnticked: Boolean)
}
