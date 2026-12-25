package app.aisle.data

import app.aisle.core.map.TripTrace
import app.aisle.core.walk.WalkPoint
import kotlinx.coroutines.flow.Flow

data class SeenProduct(val name: String, val priceCents: Long?)

/** One unbroken stretch of step tracking on a trip. */
data class Walk(val id: Long, val startedAtMillis: Long, val path: List<WalkPoint>)

/** What the store map is drawn from. Everything goes with the active trip, and is deleted with its store. */
interface StoreMapRepository {
    /** Trips on which something was noticed or ticked, the current one included, newest last. */
    fun traces(storeId: Long): Flow<List<TripTrace>>

    /** Newest last. */
    fun walks(storeId: Long): Flow<List<Walk>>

    /**
     * Records products read together from one shelf and returns the id of that view, or null when there was nothing to
     * record. Pass the id back to add products that were read a moment later without moving on. Give only readings
     * the shelf reader has settled on; repeats within a view are ignored.
     */
    suspend fun sawOnShelf(products: List<SeenProduct>, viewId: Long? = null): Long?

    suspend fun scanned(product: SeenProduct)

    /** Call each time tracking starts, because the origin is new. Null when there is no trip yet. */
    suspend fun startWalk(): Long?

    /** False, with nothing kept, when the walk was deleted meanwhile. */
    suspend fun addSteps(walkId: Long, points: List<WalkPoint>): Boolean

    /** Removes the step data of every store. What was seen on shelves stays. */
    suspend fun deleteSteps()
}
