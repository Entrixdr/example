package app.aisle.data.db

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

data class TripWithItems(
    @Embedded val trip: TripEntity,
    @Relation(parentColumn = "storeId", entityColumn = "id") val store: StoreEntity,
    @Relation(parentColumn = "id", entityColumn = "tripId") val items: List<TripItemEntity>,
)

data class HistoryRow(val tripId: Long, val finishedAtMillis: Long, val itemKey: String, val pickedAtMillis: Long)

data class BoughtRow(val itemKey: String, val name: String, val timesBought: Int, val lastPickedAtMillis: Long)

@Dao
interface ShoppingDao {
    @Query("SELECT * FROM stores ORDER BY id")
    fun stores(): Flow<List<StoreEntity>>

    @Query("SELECT * FROM stores WHERE id = :id")
    suspend fun store(id: Long): StoreEntity?

    @Query(
        """
        SELECT s.id FROM stores s LEFT JOIN trips t ON t.storeId = s.id AND t.finishedAtMillis IS NOT NULL
        WHERE s.id != :exceptId GROUP BY s.id ORDER BY MAX(t.id) DESC, s.id LIMIT 1
        """,
    )
    suspend fun lastVisitedStoreId(exceptId: Long): Long?

    @Insert
    suspend fun insertStore(store: StoreEntity): Long

    @Query("UPDATE stores SET name = :name WHERE id = :id")
    suspend fun renameStore(id: Long, name: String)

    @Query("UPDATE stores SET hasCard = :hasCard WHERE id = :id")
    suspend fun setStoreCard(id: Long, hasCard: Boolean)

    @Query("DELETE FROM stores WHERE id = :id")
    suspend fun deleteStore(id: Long)

    @Transaction
    @Query("SELECT * FROM trips WHERE finishedAtMillis IS NULL LIMIT 1")
    fun activeTripWithItems(): Flow<TripWithItems?>

    @Query("SELECT * FROM trips WHERE finishedAtMillis IS NULL LIMIT 1")
    suspend fun activeTrip(): TripEntity?

    @Insert
    suspend fun insertTrip(trip: TripEntity): Long

    @Update
    suspend fun updateTrip(trip: TripEntity)

    @Query("DELETE FROM trips WHERE id = :id")
    suspend fun deleteTrip(id: Long)

    @Query("SELECT * FROM trip_items WHERE tripId = :tripId ORDER BY addedAtMillis, id")
    suspend fun items(tripId: Long): List<TripItemEntity>

    @Query("SELECT * FROM trip_items WHERE id = :id AND tripId = :tripId")
    suspend fun item(id: Long, tripId: Long): TripItemEntity?

    @Query(
        """
        SELECT * FROM trip_items WHERE tripId = :tripId AND itemKey = :key AND pickedAtMillis IS NULL
        ORDER BY addedAtMillis, id LIMIT 1
        """,
    )
    suspend fun untickedItem(tripId: Long, key: String): TripItemEntity?

    @Query("SELECT EXISTS (SELECT 1 FROM trip_items WHERE id = :id)")
    suspend fun itemExists(id: Long): Boolean

    @Query("SELECT MAX(pickedAtMillis) FROM trip_items WHERE tripId = :tripId")
    suspend fun lastPickedAt(tripId: Long): Long?

    @Insert
    suspend fun insertItem(item: TripItemEntity): Long

    @Update
    suspend fun updateItem(item: TripItemEntity)

    @Query("DELETE FROM trip_items WHERE id = :id AND tripId = :tripId")
    suspend fun deleteItem(id: Long, tripId: Long)

    @Query("DELETE FROM trip_items WHERE tripId = :tripId AND pickedAtMillis IS NULL")
    suspend fun deleteUntickedItems(tripId: Long)

    @Upsert
    suspend fun upsertPrice(price: ConfirmedPriceEntity)

    @Query("SELECT priceCents FROM confirmed_prices WHERE itemId = :itemId AND tripId = :tripId AND storeId = :storeId")
    suspend fun confirmedPrice(itemId: Long, tripId: Long, storeId: Long): Long?

    /** Of all prices, because a corrected name can move one to another item. */
    @Query("SELECT MAX(confirmedAtMillis) FROM confirmed_prices")
    suspend fun lastConfirmedAt(): Long?

    @Query("DELETE FROM confirmed_prices WHERE itemId = :itemId AND tripId = :tripId")
    suspend fun deletePrices(itemId: Long, tripId: Long)

    @Query("UPDATE confirmed_prices SET itemKey = :key WHERE itemId = :itemId AND tripId = :tripId")
    suspend fun rekeyPrices(itemId: Long, tripId: Long, key: String)

    @Query("UPDATE OR REPLACE confirmed_prices SET itemId = :to WHERE itemId = :from AND tripId = :tripId")
    suspend fun handPricesOver(from: Long, to: Long, tripId: Long)

    @Query("UPDATE OR REPLACE confirmed_prices SET storeId = :to WHERE storeId = :from AND tripId = :tripId")
    suspend fun movePrices(from: Long, to: Long, tripId: Long)

    @Query(
        """
        SELECT priceCents FROM confirmed_prices WHERE itemKey = :key
        ORDER BY storeId = :storeId DESC, confirmedAtMillis DESC, itemId DESC LIMIT 1
        """,
    )
    suspend fun rememberedPrice(key: String, storeId: Long): Long?

    @Query(
        """
        SELECT t.id AS tripId, t.finishedAtMillis, i.itemKey, i.pickedAtMillis
        FROM trips t JOIN trip_items i ON i.tripId = t.id
        WHERE t.storeId = :storeId AND t.finishedAtMillis IS NOT NULL AND i.pickedAtMillis IS NOT NULL
        ORDER BY t.id, i.pickedAtMillis, i.id
        """,
    )
    fun history(storeId: Long): Flow<List<HistoryRow>>

    /** SQLite takes [BoughtRow.name] from the row that has the MAX, so it is the latest spelling. */
    @Query(
        """
        SELECT i.itemKey, i.name, COUNT(DISTINCT i.tripId) AS timesBought, MAX(i.pickedAtMillis) AS lastPickedAtMillis
        FROM trip_items i JOIN trips t ON t.id = i.tripId
        WHERE t.finishedAtMillis IS NOT NULL AND i.pickedAtMillis IS NOT NULL
          AND instr(' ' || i.itemKey, ' ' || :keyPrefix) > 0
          AND i.itemKey NOT IN (
            SELECT a.itemKey FROM trip_items a JOIN trips at ON at.id = a.tripId
            WHERE at.finishedAtMillis IS NULL AND a.pickedAtMillis IS NULL
          )
        GROUP BY i.itemKey ORDER BY timesBought DESC, lastPickedAtMillis DESC, i.itemKey LIMIT :limit
        """,
    )
    suspend fun bought(keyPrefix: String, limit: Int): List<BoughtRow>
}
