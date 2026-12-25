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
    val isAtShelf: Boolean,
    val aisleId: Long?,
    val aisleName: String?,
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

/** One spelling in one aisle, however often it was read there. */
data class EverSeenRow(
    val itemKey: String,
    val name: String,
    val priceCents: Long?,
    val aisleId: Long?,
    val aisleName: String?,
    val times: Int,
    val lastSeenAtMillis: Long,
    val viewId: Long?,
)

data class ShelvedRow(
    val itemKey: String,
    val name: String,
    val aisleId: Long?,
    val aisleName: String?,
    val wasThere: Boolean,
    val notedAtMillis: Long?,
)

data class ViewRow(val viewId: Long, val itemKey: String, val aisleId: Long?)

data class LastAisleRow(val itemKey: String, val aisleId: Long, val atMillis: Long)

@Dao
interface StoreMapDao {
    /** The hours in which something was noticed or ticked, newest first. */
    @Query(
        """
        SELECT DISTINCT atMillis / 3600000 FROM sightings WHERE storeId = :storeId
        UNION
        SELECT DISTINCT i.pickedAtMillis / 3600000 FROM trip_items i JOIN trips t ON t.id = i.tripId
        WHERE t.storeId = :storeId AND i.pickedAtMillis IS NOT NULL
        ORDER BY 1 DESC
        """,
    )
    fun busyHours(storeId: Long): Flow<List<Long>>

    /** A remembered price was not seen on that trip, so it is left out. */
    @Query(
        """
        SELECT s.tripId, COALESCE(t.startedAtMillis, s.atMillis) AS startedAtMillis, s.itemKey, s.name, s.priceCents, s.atMillis,
            s.viewId, 0 AS isTick, s.isAtShelf, s.aisleId, a.name AS aisleName
        FROM sightings s LEFT JOIN trips t ON t.id = s.tripId LEFT JOIN aisles a ON a.id = s.aisleId
        WHERE s.storeId = :storeId AND s.atMillis >= :since
        UNION ALL
        SELECT t.id, t.startedAtMillis, i.itemKey, i.name, CASE WHEN i.priceIsRemembered THEN NULL ELSE i.priceCents END,
            i.pickedAtMillis, NULL, 1, 0, NULL, NULL
        FROM trip_items i JOIN trips t ON t.id = i.tripId
        WHERE t.storeId = :storeId AND i.pickedAtMillis >= :since AND NOT i.isOffMap
        ORDER BY 1, 6, 8, 3
        """,
    )
    fun sightings(storeId: Long, since: Long): Flow<List<SightingRow>>

    /**
     * SQLite takes the name, the price and the view from the row that has the MAX. A packet that was looked up counts when
     * something at a shelf or a tick was within [near] of it, as in the traces.
     */
    @Query(
        """
        SELECT s.itemKey, s.name, s.priceCents, s.aisleId, a.name AS aisleName, COUNT(*) AS times, MAX(s.atMillis) AS lastSeenAtMillis,
            s.viewId
        FROM sightings s LEFT JOIN aisles a ON a.id = s.aisleId
        WHERE s.storeId = :storeId AND (
            s.isAtShelf
            OR EXISTS (
                SELECT 1 FROM sightings o WHERE o.storeId = s.storeId AND o.atMillis BETWEEN s.atMillis - :near AND s.atMillis + :near
                    AND o.isAtShelf AND o.tripId = s.tripId
            )
            OR EXISTS (
                SELECT 1 FROM trip_items i WHERE i.tripId = s.tripId AND i.pickedAtMillis BETWEEN s.atMillis - :near AND s.atMillis + :near
            )
        )
        GROUP BY s.itemKey, s.aisleId
        UNION ALL
        SELECT i.itemKey, i.name, NULL, NULL, NULL, COUNT(*), MAX(i.pickedAtMillis), NULL
        FROM trip_items i JOIN trips t ON t.id = i.tripId
        WHERE t.storeId = :storeId AND i.pickedAtMillis IS NOT NULL AND NOT i.isOffMap
        GROUP BY i.itemKey
        """,
    )
    fun everSeen(storeId: Long, near: Long): Flow<List<EverSeenRow>>

    /** What was read in the views that some product was last seen in. */
    @Query(
        """
        SELECT viewId, itemKey, aisleId FROM sightings WHERE viewId IN (
            SELECT viewId FROM (SELECT viewId, MAX(atMillis) FROM sightings WHERE storeId = :storeId GROUP BY itemKey, aisleId)
        ) ORDER BY id
        """,
    )
    suspend fun lastViews(storeId: Long): List<ViewRow>

    @Query(
        """
        SELECT itemKey, aisleId, MAX(atMillis) AS atMillis FROM sightings
        WHERE storeId = :storeId AND aisleId IS NOT NULL AND itemKey IN (:itemKeys) GROUP BY itemKey
        """,
    )
    suspend fun lastAisles(storeId: Long, itemKeys: List<String>): List<LastAisleRow>

    @Query(
        """
        SELECT w.id AS walkId, w.tripId, w.startedAtMillis, p.atMillis, p.x, p.y, p.driftMetres
        FROM walks w JOIN walk_points p ON p.walkId = w.id
        WHERE w.id IN (SELECT id FROM walks WHERE storeId = :storeId ORDER BY id DESC LIMIT :walks)
        ORDER BY w.id, p.atMillis
        """,
    )
    fun walks(storeId: Long, walks: Int): Flow<List<WalkRow>>

    /** Never one that was used before, not even by products that were taken out: they can be put back. */
    @Query("SELECT COALESCE((SELECT seq FROM sqlite_sequence WHERE name = 'sightings'), 0) + 1")
    suspend fun nextViewId(): Long

    @Query("SELECT aisleId FROM sightings WHERE viewId = :viewId ORDER BY id DESC LIMIT 1")
    suspend fun aisleOfView(viewId: Long): Long?

    /** The first time a product is seen in a view stands: the user may have walked on since. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSightings(sightings: List<SightingEntity>)

    @Query("SELECT * FROM sightings WHERE storeId = :storeId AND itemKey IN (:itemKeys) AND (aisleId IS NULL OR aisleId = :aisleId)")
    suspend fun sightingsOf(storeId: Long, itemKeys: Set<String>, aisleId: Long?): List<SightingEntity>

    @Query("DELETE FROM sightings WHERE id IN (:ids)")
    suspend fun deleteSightings(ids: List<Long>)

    @Query(
        """
        SELECT i.* FROM trip_items i JOIN trips t ON t.id = i.tripId
        WHERE t.storeId = :storeId AND i.itemKey IN (:itemKeys) AND i.pickedAtMillis IS NOT NULL AND NOT i.isOffMap
        """,
    )
    suspend fun ticksOf(storeId: Long, itemKeys: Set<String>): List<TripItemEntity>

    @Query("UPDATE trip_items SET isOffMap = :isOffMap WHERE id IN (:ids)")
    suspend fun setOffMap(ids: List<Long>, isOffMap: Boolean)

    /** Two spellings of one product that were read in the same view become one. */
    @Query("UPDATE OR REPLACE sightings SET itemKey = :newKey, name = :name WHERE storeId = :storeId AND itemKey IN (:itemKeys)")
    suspend fun rename(storeId: Long, itemKeys: Set<String>, newKey: String, name: String)

    /** A packet that was looked up has no aisle for another reason. */
    @Query("UPDATE sightings SET aisleId = :to WHERE storeId = :storeId AND aisleId IS :from AND atMillis >= :since AND isAtShelf")
    suspend fun changeAisle(storeId: Long, from: Long?, to: Long?, since: Long)

    @Query(
        """
        SELECT s.itemKey, s.name, s.aisleId, a.name AS aisleName, MIN(s.atMillis) < :since AS wasThere,
            MIN(CASE WHEN s.atMillis >= :since THEN s.atMillis END) AS notedAtMillis
        FROM sightings s LEFT JOIN aisles a ON a.id = s.aisleId
        WHERE s.storeId = :storeId AND s.isAtShelf
        GROUP BY s.itemKey, s.aisleId ORDER BY notedAtMillis DESC, MAX(s.id) DESC
        """,
    )
    fun shelved(storeId: Long, since: Long): Flow<List<ShelvedRow>>

    @Query(
        """
        SELECT * FROM sightings
        WHERE storeId = :storeId AND itemKey = :itemKey AND aisleId IS :aisleId AND atMillis >= :since AND isAtShelf
        """,
    )
    suspend fun notedIn(storeId: Long, itemKey: String, aisleId: Long?, since: Long): List<SightingEntity>

    /** As [rename]. */
    @Query(
        """
        UPDATE OR REPLACE sightings SET itemKey = :newKey, name = :name
        WHERE storeId = :storeId AND itemKey = :itemKey AND aisleId IS :aisleId AND atMillis >= :since AND isAtShelf
        """,
    )
    suspend fun renameIn(storeId: Long, itemKey: String, aisleId: Long?, since: Long, newKey: String, name: String)

    /** When something was noticed on the trip in the store, ticks included. */
    @Query(
        """
        SELECT atMillis FROM sightings WHERE tripId = :tripId AND storeId = :storeId
        UNION SELECT pickedAtMillis FROM trip_items WHERE tripId = :tripId AND pickedAtMillis IS NOT NULL
        """,
    )
    suspend fun noticedAt(tripId: Long, storeId: Long): List<Long>

    @Query(
        """
        SELECT * FROM aisles WHERE id IN (
            SELECT aisleId FROM sightings WHERE tripId = :tripId AND storeId = :storeId AND atMillis >= :since
        ) ORDER BY position, id
        """,
    )
    suspend fun aislesSeenIn(tripId: Long, storeId: Long, since: Long): List<AisleEntity>

    @Query(
        """
        UPDATE sightings SET storeId = :to, aisleId = (
            SELECT there.id FROM aisles here JOIN aisles there ON there.nameKey = here.nameKey AND there.storeId = :to
            WHERE here.id = sightings.aisleId
        ) WHERE tripId = :tripId AND storeId = :from AND atMillis >= :since
        """,
    )
    suspend fun moveSightings(tripId: Long, from: Long, to: Long, since: Long)

    @Query("UPDATE walks SET storeId = :to WHERE tripId = :tripId AND storeId = :from AND startedAtMillis >= :since")
    suspend fun moveWalks(tripId: Long, from: Long, to: Long, since: Long)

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

    @Query(
        """
        SELECT EXISTS (SELECT 1 FROM sightings WHERE tripId = :tripId AND storeId = :storeId)
            OR EXISTS (SELECT 1 FROM walks WHERE tripId = :tripId AND storeId = :storeId)
        """,
    )
    suspend fun hasMapData(tripId: Long, storeId: Long): Boolean
}
