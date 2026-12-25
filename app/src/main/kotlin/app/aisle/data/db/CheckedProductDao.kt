package app.aisle.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CheckedProductDao {
    @Query("SELECT * FROM checked_products ORDER BY checkedAtMillis DESC, id DESC")
    fun all(): Flow<List<CheckedProductEntity>>

    @Query("SELECT * FROM checked_products WHERE barcode = :barcode")
    suspend fun withBarcode(barcode: String): CheckedProductEntity?

    @Query("SELECT MAX(checkedAtMillis) FROM checked_products")
    suspend fun lastCheckedAt(): Long?

    @Insert
    suspend fun insert(product: CheckedProductEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfGone(product: CheckedProductEntity)

    @Update
    suspend fun update(product: CheckedProductEntity)

    @Query("UPDATE checked_products SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("DELETE FROM checked_products WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM checked_products")
    suspend fun deleteAll()
}
