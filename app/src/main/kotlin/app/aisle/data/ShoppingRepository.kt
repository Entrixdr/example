package app.aisle.data

import app.aisle.core.MultiBuy
import app.aisle.core.trip.FinishedTrip
import kotlinx.coroutines.flow.Flow

/** [hasCard] is whether the user has this store's loyalty card, so its member prices apply to them. */
data class Store(val id: Long, val name: String, val hasCard: Boolean = false)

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
    val tripId: Long = 0,
)

data class ActiveTrip(val id: Long, val store: Store, val items: List<ListItem>)

data class Suggestion(val name: String, val lastPriceCents: Long?, val timesBought: Int)

/**
 * The shopping list, its stores and what was bought before.
 *
 * Ids that no longer exist, or that belong to a finished trip, are ignored: the screen may be a moment behind.
 * Blank names, quantities below one and negative prices throw [IllegalArgumentException].
 *
 * A remembered price is the most recent confirmed price for the item at this store, else at any store. What was paid
 * counts for the store the trip was finished at. Multi-buy offers are not remembered, because they expire; an offer
 * without a single price is remembered as its per-unit share.
 */
interface ShoppingRepository {
    /** Stores all of [changes] or, when one of them fails, as on a full phone, none. */
    suspend fun <T> atOnce(changes: suspend () -> T): T

    val stores: Flow<List<Store>>

    /** null until the first store exists; items in added order */
    val activeTrip: Flow<ActiveTrip?>

    /** Newest last. */
    fun history(storeId: Long): Flow<List<FinishedTrip>>

    /** Returns the new id. The first store becomes active. */
    suspend fun addStore(name: String): Long

    suspend fun renameStore(id: Long, name: String)

    suspend fun setStoreCard(id: Long, hasCard: Boolean)

    /**
     * Deletes the store with its history, prices and map. If it is active, the most recently visited other store becomes
     * active and takes over the current list. Throws [IllegalStateException] for the last store.
     */
    suspend fun deleteStore(id: Long)

    /**
     * Moves the current list, ticked and unticked, to the store and looks remembered prices up again there. What was seen on
     * shelves stays with the store it was seen in. Once something was ticked, use [correctStore] or [moveOn].
     */
    suspend fun switchStore(id: Long)

    /**
     * For someone who was at this store all along: as [switchStore], and the prices of the trip count for it alone. What was seen
     * goes with it too, with its aisles, back to the last time that nothing was noticed for more than three hours.
     */
    suspend fun correctStore(id: Long)

    /** Whether something was ticked, scanned or walked on the active trip, all of which belongs to its store. */
    suspend fun isTripUnderway(): Boolean

    /** Finishes the trip where it is, as [finishTrip] does, and takes the unticked items to a new one at the store. */
    suspend fun moveOn(storeId: Long)

    /**
     * Returns the item's id. When the same item is already on the list and unticked, adds to its quantity and takes
     * the given price and offer as [tick] does. Throws [IllegalStateException] when there is no store yet.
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

    /**
     * Undo for [removeItem], keeping the id. The result is what it would be had the item never been removed: when it
     * was added again meanwhile the two become one line, and when its trip was finished it is back on the list
     * unticked, at its remembered price.
     */
    suspend fun restoreItem(item: ListItem)

    /**
     * What is null stays as it is: a remembered price stays marked as remembered, and an offer is kept. Only a price
     * other than the one shown drops the offer that came with the old one. Ticks are always later than the one before.
     */
    suspend fun tick(id: Long, priceCents: Long?, multiBuy: MultiBuy? = null)

    /** Takes the price and offer as [tick] does, but leaves the item where it is. */
    suspend fun notePrice(id: Long, priceCents: Long?, multiBuy: MultiBuy? = null)

    /** Keeps the price and the offer: they were seen on this trip even if the item was put back. */
    suspend fun untick(id: Long)

    /** Sets exactly what is given: null for both clears the price and forgets what this trip recorded for it. */
    suspend fun setPrice(id: Long, priceCents: Long?, multiBuy: MultiBuy? = null)

    /**
     * Leaves the single price as it is, remembered or confirmed. Without one the offer's share was recorded as the price;
     * that is forgotten, and the remembered price comes back.
     */
    suspend fun removeOffer(id: Long)

    /**
     * Items bought on finished trips and not waiting on the list, most often bought first. [prefix] matches the start
     * of any word; blank gives the most bought overall.
     */
    suspend fun suggestions(prefix: String, limit: Int = 8): List<Suggestion>

    /**
     * Closes the trip and starts a new one at the same store. Unticked items carry over when [keepUnticked], with the
     * same ids. A trip with nothing ticked leaves no history entry, but what was seen on it stays on the map. The list
     * of products checked on the trip is emptied.
     */
    suspend fun finishTrip(keepUnticked: Boolean)
}
