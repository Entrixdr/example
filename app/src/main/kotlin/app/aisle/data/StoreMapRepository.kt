package app.aisle.data

import app.aisle.core.map.Aisle
import app.aisle.core.map.EverSeen
import app.aisle.core.map.TripTrace
import app.aisle.core.walk.WalkPoint
import app.aisle.data.db.SightingEntity
import kotlinx.coroutines.flow.Flow

data class SeenProduct(val name: String, val priceCents: Long?)

/** A product in an aisle, or without one, on a walk along the shelves. */
data class Shelved(
    val itemKey: String,
    val name: String,
    val aisle: Aisle?,
    /** The map had it there before the walk. */
    val wasThere: Boolean,
    /** When it was first noted down there on this walk, null if it was not. */
    val notedAtMillis: Long?,
)

/** One unbroken stretch of step tracking on a trip. */
data class Walk(val id: Long, val startedAtMillis: Long, val path: List<WalkPoint>)

/**
 * What the store map is drawn from and what the search for a product looks through. Everything is noted down for the store of
 * the active trip and stays with it, whatever becomes of the trip and the list. Only [StoreMapRepository.takeOut] and deleting
 * the store remove it.
 *
 * Where an aisle can be given, null means that the user did not say. So does one that belongs to another store or is gone.
 */
interface StoreMapRepository {
    /**
     * Rounds on which something was noticed or ticked, the current one included, newest last. A trip is one round, unless
     * nothing happened on it for more than three hours. Only the newest rounds, enough to draw the store as it is.
     */
    fun traces(storeId: Long): Flow<List<TripTrace>>

    /** Newest last. */
    fun walks(storeId: Long): Flow<List<Walk>>

    /**
     * Everything ever noticed in the store, added up, for a [app.aisle.core.map.ProductSearch]. Collect it while the search is
     * open and make one search of each value, away from the main thread; what is typed then needs no database.
     */
    fun everSeen(storeId: Long): Flow<EverSeen>

    /**
     * Records products read together from one shelf and returns the id of that view, or null when there was nothing to
     * record. Pass the id back to add products that were read a moment later without moving on. Give only readings
     * the shelf reader has settled on; repeats within a view are ignored. A view is in one aisle: with another [aisleId] than
     * before a new one is started, and its id returned.
     */
    suspend fun sawOnShelf(products: List<SeenProduct>, viewId: Long? = null, aisleId: Long? = null): Long?

    /**
     * Records one product that the user stands in front of, by its barcode or by the name they typed. Unlike [scanned], which
     * is for checking a packet that may come from anywhere. [atMillis] is for one that was seen a while ago and only has its name now.
     */
    suspend fun addAtShelf(product: SeenProduct, aisleId: Long? = null, atMillis: Long? = null)

    /**
     * Everything that was seen at the shelves of the store, once for each aisle it was in, for a walk that began at
     * [sinceMillis]. Newest first.
     */
    fun shelved(storeId: Long, sinceMillis: Long): Flow<List<Shelved>>

    /**
     * Undo for what was only just noted down in the aisle, null for without one. What was known before [sinceMillis] stays, and so
     * does what is known from elsewhere. Null when there was nothing to take back, otherwise what [putBack] needs.
     */
    suspend fun takeBack(storeId: Long, itemKey: String, aisleId: Long?, sinceMillis: Long): TakenOut?

    /**
     * As [correctName], but only for what was seen in this aisle, null for without one, since then. Two labels that were read
     * badly can have the same name, and the other one may be anywhere.
     */
    suspend fun correctNameIn(storeId: Long, itemKey: String, aisleId: Long?, sinceMillis: Long, name: String)

    suspend fun scanned(product: SeenProduct)

    /**
     * "Not here any more": forgets that the product was seen in the aisle, null for where nobody said which. What was seen of it
     * without an aisle goes too, since that may have been the same shelf. In other aisles it stays, and so does what was bought.
     * Give all spellings of the product, as a search answer and a product on the map have them. Null when there was nothing to
     * take out, otherwise what [putBack] needs.
     */
    suspend fun takeOut(storeId: Long, itemKeys: Set<String>, aisleId: Long?): TakenOut?

    /** Undo for [takeOut]. */
    suspend fun putBack(taken: TakenOut)

    /** Gives the product this name wherever it was seen or bought in the store. Lists keep theirs. Throws [IllegalArgumentException] for a blank one. */
    suspend fun correctName(storeId: Long, itemKeys: Set<String>, name: String)

    /** The aisle each of these was last seen in, for those that were ever seen in one. */
    suspend fun lastAisles(storeId: Long, itemKeys: Collection<String>): Map<String, Long>

    /**
     * For someone who walked on without saying so: what was noted down in one aisle since then was in the other. Null for without
     * an aisle, which is where things wait while nobody can tell. Not both can be.
     */
    suspend fun moveToAisle(from: Long?, to: Long?, sinceMillis: Long)

    /** Call each time tracking starts, because the origin is new. Null when there is no trip yet. */
    suspend fun startWalk(): Long?

    /** False, with nothing kept, when the walk was deleted meanwhile. */
    suspend fun addSteps(walkId: Long, points: List<WalkPoint>): Boolean

    /** Removes the step data of every store. What was seen on shelves stays. */
    suspend fun deleteSteps()
}

/** What [StoreMapRepository.takeOut] removed. Only good for putting it back. */
class TakenOut internal constructor(internal val sightings: List<SightingEntity>, internal val ticks: List<Long>)
