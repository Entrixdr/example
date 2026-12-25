package app.aisle.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AisleDao {
    @Query("SELECT * FROM aisles WHERE storeId = :storeId ORDER BY position, id")
    fun aisles(storeId: Long): Flow<List<AisleEntity>>

    @Query("SELECT id FROM aisles WHERE storeId = :storeId ORDER BY position, id")
    suspend fun ids(storeId: Long): List<Long>

    @Query("SELECT * FROM aisles WHERE id = :id")
    suspend fun aisle(id: Long): AisleEntity?

    @Query("SELECT id FROM aisles WHERE storeId = :storeId AND nameKey = :nameKey")
    suspend fun idOf(storeId: Long, nameKey: String): Long?

    @Query("SELECT COALESCE(MAX(position), 0) + 1 FROM aisles WHERE storeId = :storeId")
    suspend fun nextPosition(storeId: Long): Int

    @Insert
    suspend fun insert(aisle: AisleEntity): Long

    @Query("UPDATE aisles SET name = :name, nameKey = :nameKey WHERE id = :id")
    suspend fun rename(id: Long, name: String, nameKey: String)

    @Query("UPDATE aisles SET position = :position WHERE id = :id")
    suspend fun move(id: Long, position: Int)

    @Query("DELETE FROM aisles WHERE id = :id")
    suspend fun delete(id: Long)
}
