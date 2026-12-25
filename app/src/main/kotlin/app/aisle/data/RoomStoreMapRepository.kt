package app.aisle.data

import androidx.room.withTransaction
import app.aisle.core.map.Aisle
import app.aisle.core.map.EverSeen
import app.aisle.core.map.Rounds
import app.aisle.core.map.Sighting
import app.aisle.core.map.SightingSource
import app.aisle.core.map.TripTrace
import app.aisle.core.map.rounds
import app.aisle.core.walk.WalkPoint
import app.aisle.data.db.AisleDatabase
import app.aisle.data.db.EverSeenRow
import app.aisle.data.db.SightingEntity
import app.aisle.data.db.SightingRow
import app.aisle.data.db.TripEntity
import app.aisle.data.db.WalkEntity
import app.aisle.data.db.WalkPointEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

class RoomStoreMapRepository(
    private val db: AisleDatabase,
    private val clock: () -> Long,
) : StoreMapRepository {
    private val dao = db.storeMap()

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun traces(storeId: Long): Flow<List<TripTrace>> =
        dao.busyHours(storeId).map { Rounds.hourToStartFrom(it, MAX_ROUNDS) * HOUR_MILLIS }.distinctUntilChanged()
            .flatMapLatest { since -> dao.sightings(storeId, since) }.distinctUntilChanged()
            .map { rows ->
                rows.groupBy { it.tripId }.flatMap { (id, trip) ->
                    TripTrace(trip.first().startedAtMillis, trip.map { it.toSighting() }, id).rounds()
                }.takeLast(MAX_ROUNDS)
            }

    override fun walks(storeId: Long): Flow<List<Walk>> =
        dao.walks(storeId, MAX_ROUNDS).distinctUntilChanged().map { rows ->
            rows.groupBy { it.walkId }.map { (id, points) ->
                Walk(id, points.first().startedAtMillis, points.map { WalkPoint(it.atMillis, it.x, it.y, it.driftMetres) })
            }
        }

    override fun everSeen(storeId: Long): Flow<EverSeen> =
        dao.everSeen(storeId, TripTrace.IN_SHOP_MILLIS).distinctUntilChanged().map { rows ->
            EverSeen(rows.map { it.toLine() }, dao.lastViews(storeId).map { EverSeen.InView(it.viewId, it.itemKey, it.aisleId) })
        }

    override suspend fun sawOnShelf(products: List<SeenProduct>, viewId: Long?, aisleId: Long?): Long? = db.withTransaction {
        val readable = products.filter { keyOf(it.name).isNotEmpty() }
        val trip = db.shopping().activeTrip()
        if (trip == null || readable.isEmpty()) return@withTransaction viewId
        val aisle = aisleId?.takeIf { isIn(trip, it) }
        val view = viewId?.takeIf { dao.aisleOfView(it) == aisle } ?: dao.nextViewId()
        val now = clock()
        dao.insertSightings(readable.map { it.toEntity(trip, now, view, aisle) })
        view
    }

    override suspend fun addAtShelf(product: SeenProduct, aisleId: Long?, atMillis: Long?) =
        note(product, aisleId, isAtShelf = true, atMillis ?: clock())

    override suspend fun scanned(product: SeenProduct) = note(product, aisleId = null, isAtShelf = false, clock())

    private suspend fun note(product: SeenProduct, aisleId: Long?, isAtShelf: Boolean, atMillis: Long) = db.withTransaction {
        val trip = db.shopping().activeTrip()
        if (trip != null && keyOf(product.name).isNotEmpty()) {
            val aisle = aisleId?.takeIf { isIn(trip, it) }
            dao.insertSightings(listOf(product.toEntity(trip, atMillis, viewId = null, aisle, isAtShelf)))
        }
    }

    /** The user may have changed the shop or removed the aisle a moment ago. */
    private suspend fun isIn(trip: TripEntity, aisleId: Long) = db.aisles().aisle(aisleId)?.storeId == trip.storeId

    override suspend fun takeOut(storeId: Long, itemKeys: Set<String>, aisleId: Long?): TakenOut? = db.withTransaction {
        val sightings = dao.sightingsOf(storeId, itemKeys, aisleId)
        val ticks = dao.ticksOf(storeId, itemKeys).map { it.id }
        sightings.chunked(MOST_AT_ONCE) { some -> some.map { it.id } }.forEach { dao.deleteSightings(it) }
        ticks.chunked(MOST_AT_ONCE).forEach { dao.setOffMap(it, true) }
        if (sightings.isEmpty() && ticks.isEmpty()) null else TakenOut(sightings, ticks)
    }

    override suspend fun putBack(taken: TakenOut) = db.withTransaction {
        val back = taken.sightings.filter { db.shopping().store(it.storeId) != null }
            .map { seen -> seen.copy(aisleId = seen.aisleId?.takeIf { db.aisles().aisle(it) != null }) }
        dao.insertSightings(back)
        taken.ticks.chunked(MOST_AT_ONCE).forEach { dao.setOffMap(it, false) }
    }

    override suspend fun correctName(storeId: Long, itemKeys: Set<String>, name: String) {
        val clean = cleanName(name)
        val key = keyOf(clean)
        db.withTransaction {
            dao.rename(storeId, itemKeys, key, clean)
            // A list keeps the names it was shopped with, so for the map something seen takes the place of the tick.
            val ticks = dao.ticksOf(storeId, itemKeys - key)
            dao.insertSightings(
                ticks.map {
                    SightingEntity(
                        storeId = storeId, tripId = it.tripId, itemKey = key, name = clean, priceCents = null, atMillis = it.pickedAtMillis!!,
                        viewId = null, aisleId = null, isAtShelf = true,
                    )
                },
            )
            ticks.map { it.id }.chunked(MOST_AT_ONCE).forEach { dao.setOffMap(it, true) }
        }
    }

    override fun shelved(storeId: Long, sinceMillis: Long): Flow<List<Shelved>> =
        dao.shelved(storeId, sinceMillis).distinctUntilChanged().map { rows ->
            rows.map { Shelved(it.itemKey, it.name, aisle(it.aisleId, it.aisleName), it.wasThere, it.notedAtMillis) }
        }

    override suspend fun takeBack(storeId: Long, itemKey: String, aisleId: Long?, sinceMillis: Long): TakenOut? = db.withTransaction {
        val sightings = dao.notedIn(storeId, itemKey, aisleId, sinceMillis)
        sightings.chunked(MOST_AT_ONCE) { some -> some.map { it.id } }.forEach { dao.deleteSightings(it) }
        if (sightings.isEmpty()) null else TakenOut(sightings, emptyList())
    }

    override suspend fun correctNameIn(storeId: Long, itemKey: String, aisleId: Long?, sinceMillis: Long, name: String) {
        val clean = cleanName(name)
        dao.renameIn(storeId, itemKey, aisleId, sinceMillis, keyOf(clean), clean)
    }

    override suspend fun lastAisles(storeId: Long, itemKeys: Collection<String>): Map<String, Long> =
        itemKeys.distinct().chunked(MOST_AT_ONCE).flatMap { dao.lastAisles(storeId, it) }.associate { it.itemKey to it.aisleId }

    override suspend fun moveToAisle(from: Long?, to: Long?, sinceMillis: Long) = db.withTransaction {
        val store = listOfNotNull(from, to).map { db.aisles().aisle(it)?.storeId }.distinct().singleOrNull()
        if (store != null) dao.changeAisle(store, from, to, sinceMillis)
    }

    override suspend fun startWalk(): Long? = db.withTransaction {
        db.shopping().activeTrip()?.let { dao.insertWalk(WalkEntity(storeId = it.storeId, tripId = it.id, startedAtMillis = clock())) }
    }

    override suspend fun addSteps(walkId: Long, points: List<WalkPoint>) = db.withTransaction {
        val isThere = dao.walkExists(walkId)
        if (isThere) dao.savePoints(points.map { WalkPointEntity(walkId, it.atMillis, it.x, it.y, it.driftMetres) })
        isThere
    }

    override suspend fun deleteSteps() = dao.deleteWalks()

    private fun SeenProduct.toEntity(trip: TripEntity, atMillis: Long, viewId: Long?, aisleId: Long?, isAtShelf: Boolean = true) = SightingEntity(
        storeId = trip.storeId, tripId = trip.id, itemKey = keyOf(name), name = name.trim(), priceCents = priceCents,
        atMillis = atMillis, viewId = viewId, aisleId = aisleId, isAtShelf = isAtShelf,
    )

    private fun SightingRow.toSighting() = Sighting(
        itemKey = itemKey, name = name, priceCents = priceCents, atMillis = atMillis, viewId = viewId,
        source = when {
            isTick -> SightingSource.PICKED_UP
            isAtShelf -> SightingSource.SHELF
            else -> SightingSource.PRODUCT_SCAN
        },
        aisle = aisle(aisleId, aisleName),
    )

    private fun EverSeenRow.toLine() = EverSeen.Line(itemKey, name, priceCents, aisle(aisleId, aisleName), times, lastSeenAtMillis, viewId)

    private fun aisle(id: Long?, name: String?): Aisle? = if (id == null || name == null) null else Aisle(id, name)

    private companion object {
        const val MAX_ROUNDS = 60
        const val HOUR_MILLIS = 3_600_000L

        /** SQLite takes 999 values in one statement. */
        const val MOST_AT_ONCE = 500
    }
}
