package app.aisle.data

import androidx.room.withTransaction
import app.aisle.core.map.Sighting
import app.aisle.core.map.SightingSource
import app.aisle.core.map.TripTrace
import app.aisle.core.walk.WalkPoint
import app.aisle.data.db.AisleDatabase
import app.aisle.data.db.SightingEntity
import app.aisle.data.db.SightingRow
import app.aisle.data.db.WalkEntity
import app.aisle.data.db.WalkPointEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class RoomStoreMapRepository(
    private val db: AisleDatabase,
    private val clock: () -> Long,
) : StoreMapRepository {
    private val dao = db.storeMap()

    override fun traces(storeId: Long): Flow<List<TripTrace>> =
        dao.sightings(storeId, MAX_TRIPS).distinctUntilChanged().map { rows ->
            rows.groupBy { it.tripId }.map { (id, trip) -> TripTrace(trip.first().startedAtMillis, trip.map { it.toSighting() }, id) }
        }

    override fun walks(storeId: Long): Flow<List<Walk>> =
        dao.walks(storeId, MAX_TRIPS).distinctUntilChanged().map { rows ->
            rows.groupBy { it.walkId }.map { (id, points) ->
                Walk(id, points.first().startedAtMillis, points.map { WalkPoint(it.atMillis, it.x, it.y, it.driftMetres) })
            }
        }

    override suspend fun sawOnShelf(products: List<SeenProduct>, viewId: Long?): Long? = db.withTransaction {
        val readable = products.filter { keyOf(it.name).isNotEmpty() }
        val trip = db.shopping().activeTrip()
        if (trip == null || readable.isEmpty()) return@withTransaction viewId
        val view = viewId ?: dao.nextViewId()
        val now = clock()
        dao.insertSightings(readable.map { it.toEntity(trip.id, now, view) })
        view
    }

    override suspend fun scanned(product: SeenProduct) = db.withTransaction {
        val trip = db.shopping().activeTrip()
        if (trip != null && keyOf(product.name).isNotEmpty()) {
            dao.insertSightings(listOf(product.toEntity(trip.id, clock(), viewId = null)))
        }
    }

    override suspend fun startWalk(): Long? = db.withTransaction {
        db.shopping().activeTrip()?.let { dao.insertWalk(WalkEntity(tripId = it.id, startedAtMillis = clock())) }
    }

    override suspend fun addSteps(walkId: Long, points: List<WalkPoint>) = db.withTransaction {
        val isThere = dao.walkExists(walkId)
        if (isThere) dao.savePoints(points.map { WalkPointEntity(walkId, it.atMillis, it.x, it.y, it.driftMetres) })
        isThere
    }

    override suspend fun deleteSteps() = dao.deleteWalks()

    private fun SeenProduct.toEntity(tripId: Long, atMillis: Long, viewId: Long?) = SightingEntity(
        tripId = tripId, itemKey = keyOf(name), name = name.trim(), priceCents = priceCents, atMillis = atMillis, viewId = viewId,
    )

    private fun SightingRow.toSighting() = Sighting(
        itemKey = itemKey, name = name, priceCents = priceCents, atMillis = atMillis, viewId = viewId,
        source = when {
            isTick -> SightingSource.PICKED_UP
            viewId != null -> SightingSource.SHELF
            else -> SightingSource.PRODUCT_SCAN
        },
    )

    private companion object {
        const val MAX_TRIPS = 60
    }
}
