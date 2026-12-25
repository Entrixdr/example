package app.aisle.data

import androidx.room.withTransaction
import app.aisle.core.CartMath
import app.aisle.core.MultiBuy
import app.aisle.core.itemKey
import app.aisle.core.trip.FinishedTrip
import app.aisle.core.trip.Tick
import app.aisle.data.db.AisleDatabase
import app.aisle.data.db.ConfirmedPriceEntity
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
            if (dao.activeTrip() == null) dao.insertTrip(TripEntity(storeId = id))
            id
        }
    }

    override suspend fun renameStore(id: Long, name: String) = dao.renameStore(id, cleanName(name))

    override suspend fun deleteStore(id: Long) = db.withTransaction {
        if (dao.store(id) == null) return@withTransaction
        val heir = checkNotNull(dao.lastVisitedStoreId(exceptId = id)) { "the last store cannot be deleted" }
        val trip = dao.activeTrip()
        if (trip?.storeId == id) {
            moveTrip(trip, heir)
            dao.deleteStore(id)
            refreshRememberedPrices()
        } else {
            dao.deleteStore(id)
        }
    }

    override suspend fun switchStore(id: Long) = db.withTransaction {
        val trip = dao.activeTrip()
        if (trip == null || trip.storeId == id || dao.store(id) == null) return@withTransaction
        moveTrip(trip, id)
        refreshRememberedPrices()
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
                waiting.copy(quantity = waiting.quantity + quantity, barcode = barcode ?: waiting.barcode)
                    .also { dao.updateItem(it) }
            } else {
                val new = TripItemEntity(
                    tripId = trip.id, name = clean, itemKey = key, quantity = quantity,
                    priceCents = null, multiBuyQuantity = null, multiBuyTotalCents = null, priceIsRemembered = false,
                    pickedAtMillis = null, addedAtMillis = clock(), barcode = barcode,
                ).withRememberedPrice(trip.storeId)
                new.copy(id = dao.insertItem(new))
            }
            if (priceCents != null || multiBuy != null) dao.updateItem(item.confirm(trip.storeId, priceCents, multiBuy))
            item.id
        }
    }

    override suspend fun updateItem(id: Long, name: String, quantity: Int) {
        val clean = cleanName(name)
        requireQuantity(quantity)
        changeItem(id) { item, storeId ->
            val renamed = item.copy(name = clean, itemKey = keyOf(clean), quantity = quantity)
            if (renamed.itemKey == item.itemKey) return@changeItem renamed
            dao.rekeyPrices(id, renamed.itemKey)
            if (item.hasConfirmedPrice) renamed else renamed.withRememberedPrice(storeId)
        }
    }

    override suspend fun removeItem(id: Long) = db.withTransaction {
        dao.activeTrip()?.let { dao.deleteItem(id, it.id) } ?: Unit
    }

    override suspend fun restoreItem(item: ListItem) = db.withTransaction {
        val trip = dao.activeTrip() ?: return@withTransaction
        dao.insertItemIfAbsent(
            TripItemEntity(
                id = item.id, tripId = trip.id, name = item.name, itemKey = item.key, quantity = item.quantity,
                priceCents = item.priceCents, multiBuyQuantity = item.multiBuy?.quantity,
                multiBuyTotalCents = item.multiBuy?.totalCents, priceIsRemembered = item.priceIsRemembered,
                pickedAtMillis = item.pickedAtMillis, addedAtMillis = item.addedAtMillis, barcode = item.barcode,
            ),
        )
        Unit
    }

    override suspend fun tick(id: Long, priceCents: Long?, multiBuy: MultiBuy?) {
        requirePrice(priceCents, multiBuy)
        changeItem(id) { item, storeId ->
            val ticked = item.copy(pickedAtMillis = item.pickedAtMillis ?: clock())
            when {
                priceCents != null -> ticked.confirm(storeId, priceCents, multiBuy)
                multiBuy == null -> ticked
                item.priceCents == null -> ticked.confirm(storeId, null, multiBuy)
                else -> ticked.copy(multiBuyQuantity = multiBuy.quantity, multiBuyTotalCents = multiBuy.totalCents)
            }
        }
    }

    override suspend fun untick(id: Long) = changeItem(id) { item, _ -> item.copy(pickedAtMillis = null) }

    override suspend fun setPrice(id: Long, priceCents: Long?, multiBuy: MultiBuy?) {
        requirePrice(priceCents, multiBuy)
        changeItem(id) { item, storeId ->
            if (priceCents == null && multiBuy == null) dao.deletePrice(id, storeId)
            item.confirm(storeId, priceCents, multiBuy)
        }
    }

    override suspend fun suggestions(prefix: String, limit: Int): List<Suggestion> = db.withTransaction {
        val storeId = dao.activeTrip()?.storeId ?: return@withTransaction emptyList()
        dao.bought(keyOf(prefix), limit.coerceAtLeast(0)).map {
            Suggestion(it.name, dao.rememberedPrice(it.itemKey, storeId), it.timesBought)
        }
    }

    override suspend fun finishTrip(keepUnticked: Boolean) = db.withTransaction {
        val trip = dao.activeTrip() ?: return@withTransaction
        val (ticked, unticked) = dao.items(trip.id).partition { it.pickedAtMillis != null }
        dao.deleteUntickedItems(trip.id)
        if (ticked.isEmpty()) dao.deleteTrip(trip.id) else dao.updateTrip(trip.copy(finishedAtMillis = clock()))
        val next = dao.insertTrip(TripEntity(storeId = trip.storeId))
        if (keepUnticked) {
            for (item in unticked) dao.insertItem(item.copy(id = 0, tripId = next).withRememberedPrice(trip.storeId))
        }
    }

    /** Runs [change] on an item of the active trip; it gets the item and the store's id. */
    private suspend fun changeItem(id: Long, change: suspend (TripItemEntity, Long) -> TripItemEntity) =
        db.withTransaction {
            val trip = dao.activeTrip() ?: return@withTransaction
            val item = dao.item(id, trip.id) ?: return@withTransaction
            dao.updateItem(change(item, trip.storeId))
        }

    private suspend fun moveTrip(trip: TripEntity, storeId: Long) = dao.updateTrip(trip.copy(storeId = storeId))

    private suspend fun refreshRememberedPrices() {
        val trip = dao.activeTrip() ?: return
        for (item in dao.items(trip.id)) {
            if (item.priceIsRemembered || !item.hasPrice) dao.updateItem(item.withRememberedPrice(trip.storeId))
        }
    }

    private suspend fun TripItemEntity.withRememberedPrice(storeId: Long): TripItemEntity {
        val price = dao.rememberedPrice(itemKey, storeId)
        return copy(
            priceCents = price, multiBuyQuantity = null, multiBuyTotalCents = null, priceIsRemembered = price != null,
        )
    }

    private suspend fun TripItemEntity.confirm(storeId: Long, price: Long?, offer: MultiBuy?): TripItemEntity {
        val single = price ?: CartMath.lineCents(1, null, offer)
        if (single != null) dao.upsertPrice(ConfirmedPriceEntity(id, storeId, itemKey, single, clock()))
        return copy(
            priceCents = price, multiBuyQuantity = offer?.quantity, multiBuyTotalCents = offer?.totalCents,
            priceIsRemembered = false,
        )
    }
}

private val TripItemEntity.hasPrice get() = priceCents != null || multiBuyQuantity != null
private val TripItemEntity.hasConfirmedPrice get() = hasPrice && !priceIsRemembered

private fun StoreEntity.toStore() = Store(id, name)

private fun TripWithItems.toActiveTrip() = ActiveTrip(
    id = trip.id,
    store = store.toStore(),
    items = items.sortedWith(compareBy({ it.addedAtMillis }, { it.id })).map { it.toListItem() },
)

private fun TripItemEntity.toListItem() = ListItem(
    id = id, name = name, key = itemKey, quantity = quantity, priceCents = priceCents,
    multiBuy = if (multiBuyQuantity != null && multiBuyTotalCents != null) {
        MultiBuy(multiBuyQuantity, multiBuyTotalCents)
    } else {
        null
    },
    priceIsRemembered = priceIsRemembered, pickedAtMillis = pickedAtMillis, addedAtMillis = addedAtMillis,
    barcode = barcode,
)

/** An emoji-only name has an empty [itemKey], which would make all such items the same one. */
private fun keyOf(name: String): String = itemKey(name).ifEmpty { name.trim().lowercase() }

private fun cleanName(name: String): String = name.trim().also { require(it.isNotEmpty()) { "name must not be blank" } }

private fun requireQuantity(quantity: Int) = require(quantity >= 1) { "quantity must be at least 1" }

private fun requirePrice(priceCents: Long?, multiBuy: MultiBuy?) {
    require(priceCents == null || priceCents >= 0) { "price must not be negative" }
    require(multiBuy == null || (multiBuy.quantity >= 1 && multiBuy.totalCents >= 0)) { "offer must be valid" }
}
