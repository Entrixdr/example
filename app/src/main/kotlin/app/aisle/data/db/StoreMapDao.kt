package app.aisle.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

data class SightingRow(
    val tripId: Long,
    val startedAtMillis: Long,
    val itemKey: String,
    val name: String,
    val priceCents: Long?,
    val atMillis: Long,
    val viewId: Long?,
    val isTick: Boolean,
)

data class WalkRow(
    val walkId: Long,
    val tripId: Long,
    val startedAtMillis: Long,
    val atMillis: Long,
    val x: Double,
    val y: Double,
    val driftMetres: Double,
)

@Dao
interface StoreMapDao {
    /** A remembered price was not seen on that trip, so it is left out. */
    @Query(
        """
        SELECT t.id AS tripId, t.startedAtMillis, s.itemKey, s.name, s.priceCents, s.atMillis, s.viewId, 0 AS isTick
        FROM sightings s JOIN trips t ON t.id = s.tripId
        WHERE t.id IN (SELECT id FROM trips WHERE storeId = :storeId ORDER BY id DESC LIMIT :trips)
        UNION ALL
        SELECT t.id, t.startedAtMillis, i.itemKey, i.name, CASE WHEN i.priceIsRemembered THEN NULL ELSE i.priceCents END,
            i.pickedAtMillis, NULL, 1
        FROM trip_items i JOIN trips t ON t.id = i.tripId
        WHERE i.pickedAtMillis IS NOT NULL
          AND t.id IN (SELECT id FROM trips WHERE storeId = :storeId ORDER BY id DESC LIMIT :trips)
        ORDER BY 1, 6, 8, 3
        """,
    )
    fun sightings(storeId: Long, trips: Int): Flow<List<SightingRow>>

    @Query(
        """
        SELECT w.id AS walkId, w.tripId, w.startedAtMillis, p.atMillis, p.x, p.y, p.driftMetres
        FROM walks w JOIN walk_points p ON p.walkId = w.id
        WHERE w.tripId IN (SELECT id FROM trips WHERE storeId = :storeId ORDER BY id DESC LIMIT :trips)
        ORDER BY w.id, p.atMillis
        """,
    )
    fun walks(storeId: Long, trips: Int): Flow<List<WalkRow>>

    @Query("SELECT COALESCE(MAX(viewId), 0) + 1 FROM sightings")
    suspend fun nextViewId(): Long

    /** The first time a product is seen in a view stands: the user may have walked on since. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSightings(sightings: List<SightingEntity>)

    @Insert
    suspend fun insertWalk(walk: WalkEntity): Long

    @Query("SELECT EXISTS (SELECT 1 FROM walks WHERE id = :id)")
    suspend fun walkExists(id: Long): Boolean

    @Upsert
    suspend fun savePoints(points: List<WalkPointEntity>)

    @Query("DELETE FROM walks")
    suspend fun deleteWalks()

    @Query("SELECT EXISTS (SELECT 1 FROM sightings WHERE tripId = :tripId) OR EXISTS (SELECT 1 FROM walks WHERE tripId = :tripId)")
    suspend fun hasMapData(tripId: Long): Boolean

    @Query("DELETE FROM sightings WHERE tripId = :tripId")
    suspend fun deleteSightings(tripId: Long)

    @Query("DELETE FROM walks WHERE tripId = :tripId")
    suspend fun deleteWalks(tripId: Long)
}
