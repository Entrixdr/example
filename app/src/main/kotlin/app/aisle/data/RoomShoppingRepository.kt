package app.aisle.data

import androidx.room.withTransaction
import app.aisle.core.CartMath
import app.aisle.core.MultiBuy
import app.aisle.core.itemKey
import app.aisle.core.map.Rounds
import app.aisle.core.trip.FinishedTrip
import app.aisle.core.trip.Tick
import app.aisle.data.db.AisleDatabase
import app.aisle.data.db.ConfirmedPriceEntity
import app.aisle.data.db.SightingEntity
import app.aisle.data.db.StoreEntity
import app.aisle.data.db.TripEntity
import app.aisle.data.db.TripItemEntity
import app.aisle.data.db.TripWithItems
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class RoomShoppingRepository(
    private val db: AisleDatabase,
    private val clock: () -> Long,
) : ShoppingRepository {
    private val dao = db.shopping()

    override suspend fun <T> atOnce(changes: suspend () -> T): T = db.withTransaction { changes() }

    override val stores: Flow<List<Store>> =
        dao.stores().map { list -> list.map { it.toStore() } }.distinctUntilChanged()

    override val activeTrip: Flow<ActiveTrip?> =
        dao.activeTripWithItems().map { it?.toActiveTrip() }.distinctUntilChanged()

    override fun history(storeId: Long): Flow<List<FinishedTrip>> =
        dao.history(storeId).map { rows ->
            rows.groupBy { it.tripId }.values.map { trip ->
                FinishedTrip(trip.first().finishedAtMillis, trip.map { Tick(it.itemKey, it.pickedAtMillis) })
            }
        }.distinctUntilChanged()

    override suspend fun addStore(name: String): Long {
        val clean = cleanName(name)
        return db.withTransaction {
            val id = dao.insertStore(StoreEntity(name = clean))
            if (dao.activeTrip() == null) dao.insertTrip(TripEntity(storeId = id, startedAtMillis = clock()))
            id
        }
    }

    override suspend fun renameStore(id: Long, name: String) = dao.renameStore(id, cleanName(name))

    override suspend fun setStoreCard(id: Long, hasCard: Boolean) = dao.setStoreCard(id, hasCard)

    override suspend fun deleteStore(id: Long) = db.withTransaction {
        if (dao.store(id) == null) return@withTransaction
        val heir = checkNotNull(dao.lastVisitedStoreId(exceptId = id)) { "the last store cannot be deleted" }
        val trip = dao.activeTrip()
        if (trip?.storeId == id) {
            leaveOffMap(ticked(trip))
            dao.updateTrip(trip.copy(storeId = heir))
            dao.deleteStore(id)
            refreshRememberedPrices()
        } else {
            dao.deleteStore(id)
        }
    }

    override suspend fun switchStore(id: Long) = db.withTransaction {
        val trip = dao.activeTrip()
        if (trip == null || trip.storeId == id || dao.store(id) == null) return@withTransaction
        dao.updateTrip(trip.copy(storeId = id))
        refreshRememberedPrices()
    }

    override suspend fun correctStore(id: Long) = db.withTransaction {
        val trip = dao.activeTrip()
        if (trip == null || trip.storeId == id || dao.store(id) == null) return@withTransaction
        dao.movePrices(from = trip.storeId, to = id, tripId = trip.id)
        moveNewestRound(trip, to = id)
        switchStore(id)
    }

    /** Someone who never finishes a trip may have mapped the store they were in the day before, which was the right one. */
    private suspend fun moveNewestRound(trip: TripEntity, to: Long) {
        val map = db.storeMap()
        val since = Rounds.newestStart(map.noticedAt(trip.id, trip.storeId)) ?: return
        for (aisle in map.aislesSeenIn(trip.id, trip.storeId, since)) {
            val isThere = db.aisles().idOf(to, aisle.nameKey) != null
            if (!isThere) db.aisles().insert(aisle.copy(id = 0, storeId = to, position = db.aisles().nextPosition(to)))
        }
        map.moveSightings(trip.id, from = trip.storeId, to = to, since)
        map.moveWalks(trip.id, from = trip.storeId, to = to, since)
        val before = ticked(trip).filter { it.pickedAtMillis!! < since }
        map.insertSightings(
            before.map {
                SightingEntity(
                    storeId = trip.storeId, tripId = trip.id, itemKey = it.itemKey, name = it.name, priceCents = null, atMillis = it.pickedAtMillis!!,
                    viewId = null, aisleId = null, isAtShelf = true,
                )
            },
        )
        leaveOffMap(before)
    }

    /** Those that say where something is. */
    private suspend fun ticked(trip: TripEntity) = dao.items(trip.id).filter { it.pickedAtMillis != null && !it.isOffMap }

    /** Ticks go with the trip wherever it goes, and must not say that something is in a shop it was not seen in. */
    private suspend fun leaveOffMap(ticks: List<TripItemEntity>) = ticks.forEach { dao.updateItem(it.copy(isOffMap = true)) }

    override suspend fun isTripUnderway(): Boolean = db.withTransaction {
        dao.activeTrip()?.let { dao.lastPickedAt(it.id) != null || db.storeMap().hasMapData(it.id, it.storeId) } ?: false
    }

    override suspend fun moveOn(storeId: Long) = db.withTransaction {
        val trip = dao.activeTrip()
        if (trip == null || trip.storeId == storeId || dao.store(storeId) == null) return@withTransaction
        finishTrip(keepUnticked = true)
        switchStore(storeId)
    }

    override suspend fun addItem(
        name: String,
        quantity: Int,
        priceCents: Long?,
        multiBuy: MultiBuy?,
        barcode: String?,
    ): Long {
        val clean = cleanName(name)
        requireQuantity(quantity)
        requirePrice(priceCents, multiBuy)
        val key = keyOf(clean)
        return db.withTransaction {
            val trip = checkNotNull(dao.activeTrip()) { "add a store first" }
            val waiting = dao.untickedItem(trip.id, key)
            val item = if (waiting != null) {
                waiting.copy(quantity = plus(waiting.quantity, quantity), barcode = barcode ?: waiting.barcode)
            } else {
                val new = TripItemEntity(
                    tripId = trip.id, name = clean, itemKey = key, quantity = quantity,
                    priceCents = null, multiBuyQuantity = null, multiBuyTotalCents = null, priceIsRemembered = false,
                    pickedAtMillis = null, addedAtMillis = clock(), barcode = barcode,
                ).withRememberedPrice(trip.storeId)
                new.copy(id = dao.insertItem(new))
            }
            dao.updateItem(item.withPrice(trip, priceCents, multiBuy))
            item.id
        }
    }

    override suspend fun updateItem(id: Long, name: String, quantity: Int) {
        val clean = cleanName(name)
        requireQuantity(quantity)
        changeItem(id) { item, trip ->
            val renamed = item.copy(name = clean, itemKey = keyOf(clean), quantity = quantity)
            if (renamed.itemKey == item.itemKey) return@changeItem renamed
            dao.rekeyPrices(id, trip.id, renamed.itemKey)
            if (item.hasConfirmedPrice) renamed else renamed.withRememberedPrice(trip.storeId)
        }
    }

    override suspend fun removeItem(id: Long) = db.withTransaction {
        dao.activeTrip()?.let { dao.deleteItem(id, it.id) } ?: Unit
    }

    override suspend fun restoreItem(item: ListItem) = db.withTransaction {
        val trip = dao.activeTrip()
        if (trip == null || dao.itemExists(item.id)) return@withTransaction
        val removed = item.toEntity(trip.id)
        val restored = when {
            item.tripId != trip.id -> removed.copy(pickedAtMillis = null).withoutOffer().withRememberedPrice(trip.storeId)
            removed.priceIsRemembered -> removed.withRememberedPrice(trip.storeId)
            else -> removed
        }
        val again = if (restored.pickedAtMillis == null) dao.untickedItem(trip.id, restored.itemKey) else null
        dao.insertItem(if (again == null) restored else restored.absorb(again))
        Unit
    }

    override suspend fun tick(id: Long, priceCents: Long?, multiBuy: MultiBuy?) {
        requirePrice(priceCents, multiBuy)
        changeItem(id) { item, trip ->
            val pickedAt = item.pickedAtMillis
                ?: maxOf(clock(), dao.lastPickedAt(trip.id)?.plus(1) ?: Long.MIN_VALUE)
            item.copy(pickedAtMillis = pickedAt).withPrice(trip, priceCents, multiBuy)
        }
    }

    override suspend fun notePrice(id: Long, priceCents: Long?, multiBuy: MultiBuy?) {
        requirePrice(priceCents, multiBuy)
        changeItem(id) { item, trip -> item.withPrice(trip, priceCents, multiBuy) }
    }

    override suspend fun untick(id: Long) = changeItem(id) { item, _ -> item.copy(pickedAtMillis = null, isOffMap = false) }

    override suspend fun setPrice(id: Long, priceCents: Long?, multiBuy: MultiBuy?) {
        requirePrice(priceCents, multiBuy)
        changeItem(id) { item, trip ->
            if (priceCents == null && multiBuy == null) dao.deletePrices(id, trip.id)
            item.confirm(trip, priceCents, multiBuy)
        }
    }

    override suspend fun removeOffer(id: Long) = changeItem(id) { item, trip ->
        if (item.priceCents != null) return@changeItem item.withoutOffer()
        dao.deletePrices(id, trip.id)
        item.withoutOffer().withRememberedPrice(trip.storeId)
    }

    override suspend fun suggestions(prefix: String, limit: Int): List<Suggestion> = db.withTransaction {
        val storeId = dao.activeTrip()?.storeId ?: return@withTransaction emptyList()
        dao.bought(keyOf(prefix), limit.coerceAtLeast(0)).map {
            Suggestion(it.name, dao.rememberedPrice(it.itemKey, storeId), it.timesBought)
        }
    }

    override suspend fun finishTrip(keepUnticked: Boolean) = db.withTransaction {
        val trip = dao.activeTrip() ?: return@withTransaction
        val now = clock()
        val next = dao.insertTrip(TripEntity(storeId = trip.storeId, startedAtMillis = now))
        val (ticked, unticked) = dao.items(trip.id).partition { it.pickedAtMillis != null }
        for (item in ticked.sortedBy { it.pickedAtMillis }) {
            if (item.hasConfirmedPrice && dao.confirmedPrice(item.id, trip.id, trip.storeId) != item.singlePrice) {
                item.recordPrice(trip)
            }
        }
        if (keepUnticked) {
            for (item in unticked) {
                dao.updateItem(item.copy(tripId = next).withoutOffer().withRememberedPrice(trip.storeId))
            }
        }
        dao.deleteUntickedItems(trip.id)
        db.checked().deleteAll()
        val isWorthKeeping = ticked.isNotEmpty() || db.storeMap().hasMapData(trip.id)
        if (isWorthKeeping) dao.updateTrip(trip.copy(finishedAtMillis = now)) else dao.deleteTrip(trip.id)
    }

    /** Runs [change] on an item of the active trip. */
    private suspend fun changeItem(id: Long, change: suspend (TripItemEntity, TripEntity) -> TripItemEntity) =
        db.withTransaction {
            val trip = dao.activeTrip() ?: return@withTransaction
            val item = dao.item(id, trip.id) ?: return@withTransaction
            dao.updateItem(change(item, trip))
        }

    private suspend fun refreshRememberedPrices() {
        val trip = dao.activeTrip() ?: return
        for (item in dao.items(trip.id)) {
            if (item.priceIsRemembered || !item.hasPrice) dao.updateItem(item.withRememberedPrice(trip.storeId))
        }
    }

    /** Leaves the offer alone: remembered prices never bring one, so it was seen on this trip. */
    private suspend fun TripItemEntity.withRememberedPrice(storeId: Long): TripItemEntity {
        val price = dao.rememberedPrice(itemKey, storeId)
        return copy(priceCents = price, priceIsRemembered = price != null)
    }

    /** Takes over what [again], a line for the same thing, has, and removes that line. */
    private suspend fun TripItemEntity.absorb(again: TripItemEntity): TripItemEntity {
        dao.handPricesOver(from = again.id, to = id, tripId = again.tripId)
        dao.deleteItem(again.id, again.tripId)
        val newer = if (again.hasConfirmedPrice || again.multiBuyQuantity != null) again else this
        return copy(
            quantity = plus(quantity, again.quantity), barcode = again.barcode ?: barcode,
            priceCents = newer.priceCents, multiBuyQuantity = newer.multiBuyQuantity,
            multiBuyTotalCents = newer.multiBuyTotalCents, priceIsRemembered = newer.priceIsRemembered,
        )
    }

    /** Takes what is given and keeps the rest, except that another price drops the offer that came with the old one. */
    private suspend fun TripItemEntity.withPrice(trip: TripEntity, price: Long?, offer: MultiBuy?): TripItemEntity =
        when {
            price != null -> confirm(trip, price, offer ?: multiBuy.takeIf { priceCents == null || priceCents == price })
            offer == null -> this
            priceCents == null -> confirm(trip, null, offer)
            else -> copy(multiBuyQuantity = offer.quantity, multiBuyTotalCents = offer.totalCents)
        }

    private suspend fun TripItemEntity.confirm(trip: TripEntity, price: Long?, offer: MultiBuy?): TripItemEntity =
        copy(
            priceCents = price, multiBuyQuantity = offer?.quantity, multiBuyTotalCents = offer?.totalCents,
            priceIsRemembered = false,
        ).also { it.recordPrice(trip) }

    /** The time is only used to find the newest price, so it always moves forward even when the clock does not. */
    private suspend fun TripItemEntity.recordPrice(trip: TripEntity) {
        val price = singlePrice ?: return
        val at = maxOf(clock(), dao.lastConfirmedAt()?.plus(1) ?: Long.MIN_VALUE)
        dao.upsertPrice(ConfirmedPriceEntity(id, trip.id, trip.storeId, itemKey, price, at))
    }
}

private val TripItemEntity.hasPrice get() = priceCents != null || multiBuyQuantity != null
private val TripItemEntity.hasConfirmedPrice get() = hasPrice && !priceIsRemembered
private val TripItemEntity.multiBuy
    get() = multiBuyQuantity?.let { quantity -> multiBuyTotalCents?.let { MultiBuy(quantity, it) } }
private val TripItemEntity.singlePrice get() = priceCents ?: CartMath.lineCents(1, null, multiBuy)

private fun TripItemEntity.withoutOffer() = copy(multiBuyQuantity = null, multiBuyTotalCents = null)

private fun StoreEntity.toStore() = Store(id, name, hasCard)

private fun TripWithItems.toActiveTrip() = ActiveTrip(
    id = trip.id,
    store = store.toStore(),
    items = items.sortedWith(compareBy({ it.addedAtMillis }, { it.id })).map { it.toListItem() },
)

private fun TripItemEntity.toListItem() = ListItem(
    id = id, name = name, key = itemKey, quantity = quantity, priceCents = priceCents,
    multiBuy = multiBuy, priceIsRemembered = priceIsRemembered, pickedAtMillis = pickedAtMillis,
    addedAtMillis = addedAtMillis, barcode = barcode, tripId = tripId,
)

private fun ListItem.toEntity(tripId: Long) = TripItemEntity(
    id = id, tripId = tripId, name = name, itemKey = key, quantity = quantity, priceCents = priceCents,
    multiBuyQuantity = multiBuy?.quantity, multiBuyTotalCents = multiBuy?.totalCents,
    priceIsRemembered = priceIsRemembered, pickedAtMillis = pickedAtMillis, addedAtMillis = addedAtMillis,
    barcode = barcode,
)

/** An emoji-only name has an empty [itemKey], which would make all such items the same one. */
internal fun keyOf(name: String): String = itemKey(name).ifEmpty { name.trim().lowercase() }

/** Pasted text can hold characters that take no space on screen, so a name of only those counts as blank. */
internal fun cleanName(name: String): String = name.trim().also {
    require(it.any { c -> !c.isWhitespace() && c.category !in invisible }) { "name must not be blank" }
}

private val invisible = setOf(CharCategory.FORMAT, CharCategory.CONTROL)

internal fun plus(a: Int, b: Int): Int = (a.toLong() + b).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

private fun requireQuantity(quantity: Int) = require(quantity >= 1) { "quantity must be at least 1" }

private fun requirePrice(priceCents: Long?, multiBuy: MultiBuy?) {
    require(priceCents == null || priceCents >= 0) { "price must not be negative" }
    require(multiBuy == null || (multiBuy.quantity >= 1 && multiBuy.totalCents >= 0)) { "offer must be valid" }
}
