package app.aisle.data

import androidx.room.withTransaction
import app.aisle.core.map.Aisle
import app.aisle.data.db.AisleDatabase
import app.aisle.data.db.AisleEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class RoomAisleRepository(private val db: AisleDatabase) : AisleRepository {
    private val dao = db.aisles()

    override fun aisles(storeId: Long): Flow<List<Aisle>> =
        dao.aisles(storeId).map { list -> list.map { Aisle(it.id, it.name) } }.distinctUntilChanged()

    override suspend fun addAisle(storeId: Long, name: String): Long {
        val clean = cleanName(name)
        val key = keyOf(clean)
        return db.withTransaction {
            dao.idOf(storeId, key)
                ?: dao.insert(AisleEntity(storeId = storeId, name = clean, nameKey = key, position = dao.nextPosition(storeId)))
        }
    }

    override suspend fun renameAisle(id: Long, name: String): Boolean {
        val clean = cleanName(name)
        val key = keyOf(clean)
        return db.withTransaction {
            val aisle = dao.aisle(id) ?: return@withTransaction false
            val hasName = dao.idOf(aisle.storeId, key)
            if (hasName != null && hasName != id) return@withTransaction false
            dao.rename(id, clean, key)
            true
        }
    }

    override suspend fun removeAisle(id: Long) = dao.delete(id)

    override suspend fun arrangeAisles(ids: List<Long>) = db.withTransaction {
        val storeId = ids.firstNotNullOfOrNull { dao.aisle(it) }?.storeId ?: return@withTransaction
        val all = dao.ids(storeId)
        (ids.distinct().filter { it in all } + (all - ids.toSet())).forEachIndexed { i, id -> dao.move(id, i + 1) }
    }
}
