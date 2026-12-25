package app.aisle.data

import app.aisle.core.map.Aisle
import kotlinx.coroutines.flow.Flow

/** The names a shop has for its places, given by the user. Deleted with the shop. */
interface AisleRepository {
    /** In the order they were added or arranged. Empty for a shop that has none, and for one that is gone. */
    fun aisles(storeId: Long): Flow<List<Aisle>>

    /**
     * Puts it last. "aisle 4" is the same place as "Aisle 4", so the id of an aisle that is there already is returned as it is.
     * Throws [IllegalArgumentException] for a blank name.
     */
    suspend fun addAisle(storeId: Long, name: String): Long

    /**
     * False, with nothing changed, when another aisle of the shop has that name. Throws [IllegalArgumentException] for a blank
     * name.
     */
    suspend fun renameAisle(id: Long, name: String): Boolean

    /** What was seen there stays on the map and in the search, without an aisle. */
    suspend fun removeAisle(id: Long)

    /** Puts the aisles of a shop in the order of [ids]. Any that are left out stay behind the others. */
    suspend fun arrangeAisles(ids: List<Long>)
}
