package app.aisle.aisles

import android.content.Context
import androidx.core.content.edit
import app.aisle.core.map.Aisle
import app.aisle.core.map.AisleHunch
import app.aisle.core.map.AisleStay
import app.aisle.data.AisleRepository
import app.aisle.data.SeenProduct
import app.aisle.data.ShoppingRepository
import app.aisle.data.StoreMapRepository
import app.aisle.data.keyOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId

/** The aisle someone is in. Has to outlive the app, which Android may close while the phone is in a pocket. */
interface RememberedStay {
    var stay: AisleStay?
}

/**
 * The aisle the user says they are in, one for every screen that notes down what stands on the shelves. It is forgotten 20
 * minutes after the last scan, on another day and in another shop.
 *
 * Record through [sawOnShelf] and [addAtShelf] and not through the repository, because every product also counts as a scan and
 * may show that the user has walked on. Like the repository, all of it throws when the phone is full, with nothing changed.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AisleNow(
    private val shopping: ShoppingRepository,
    private val aisles: AisleRepository,
    private val storeMap: StoreMapRepository,
    private val remembered: RememberedStay,
    private val clock: () -> Long,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val oneAtATime = Mutex()
    private val stay = MutableStateFlow(remembered.stay)
    private val elsewhere = MutableStateFlow<Long?>(null)
    private var hunch: AisleHunch? = null

    /** Null when the user has not said, or has to say it again. Then things are noted down without an aisle. */
    val aisle: Flow<Aisle?> = inStore { store, all -> stay.whileItCounts(store).map { id -> all.firstOrNull { it.id == id } } }

    /**
     * The aisle the user has probably walked on to, null while there is nothing to ask. Answer with [movedOn], [stillHere] or
     * [choose].
     */
    val question: Flow<Aisle?> = inStore { store, all ->
        combine(stay.whileItCounts(store), elsewhere) { here, other -> all.firstOrNull { it.id == other && here != null } }
    }

    private fun inStore(of: (storeId: Long, List<Aisle>) -> Flow<Aisle?>): Flow<Aisle?> =
        shopping.activeTrip.map { it?.store?.id }.distinctUntilChanged().flatMapLatest { store ->
            if (store == null) flowOf(null) else aisles.aisles(store).flatMapLatest { of(store, it) }
        }.distinctUntilChanged()

    /** Looks at the clock every minute, because waiting stands still while the phone sleeps. */
    private fun Flow<AisleStay?>.whileItCounts(store: Long): Flow<Long?> = transformLatest { stay ->
        while (stay != null && !stay.isOver(store, clock(), zone())) {
            emit(stay.aisleId)
            delay(stay.leftMillis(clock()).coerceIn(1, A_MINUTE))
        }
        emit(null)
    }.distinctUntilChanged()

    /** Null for when the user does not want to say. */
    suspend fun choose(aisleId: Long?) = oneAtATime.withLock {
        val store = storeId()
        begin(if (aisleId == null || store == null) null else AisleStay(store, aisleId, clock()))
    }

    /** As [StoreMapRepository.sawOnShelf], in the aisle the user is in. */
    suspend fun sawOnShelf(products: List<SeenProduct>, viewId: Long? = null): Long? =
        noting(products) { aisle -> storeMap.sawOnShelf(products, viewId, aisle) }

    /** As [StoreMapRepository.addAtShelf], in the aisle the user is in. */
    suspend fun addAtShelf(product: SeenProduct) = noting(listOf(product)) { aisle -> storeMap.addAtShelf(product, aisle) }

    /** "Yes, I am there now": the products that showed it were there already. */
    suspend fun movedOn() = oneAtATime.withLock {
        val from = stay.value ?: return@withLock
        val to = hunch?.elsewhere ?: return@withLock
        storeMap.moveToAisle(from.aisleId, to, hunch?.sinceMillis ?: clock())
        begin(AisleStay(from.storeId, to, clock()))
    }

    /** "No, I am still here": that aisle is not asked about again until another one is chosen. */
    suspend fun stillHere() = oneAtATime.withLock {
        hunch?.ruleOut()
        elsewhere.value = null
        stay.value?.let { keep(it.copy(lastScanAtMillis = clock())) }
    }

    private suspend fun <T> noting(products: List<SeenProduct>, write: suspend (aisleId: Long?) -> T): T = oneAtATime.withLock {
        val now = clock()
        val here = stay.value?.takeIf { stay -> storeId()?.let { !stay.isOver(it, now, zone()) } ?: false }
        val keys = products.map { keyOf(it.name) }.filter { it.isNotEmpty() }
        if (here == null || keys.isEmpty()) return@withLock write(here?.aisleId)
        val lastAisles = storeMap.lastAisles(here.storeId, keys)
        val written = write(here.aisleId)
        val hunch = hunch ?: AisleHunch(here.aisleId).also { hunch = it }
        for (key in keys) hunch.read(key, lastAisles[key], now)
        elsewhere.value = hunch.elsewhere
        keep(here.copy(lastScanAtMillis = now))
        written
    }

    private suspend fun storeId(): Long? = shopping.activeTrip.first()?.store?.id

    private fun begin(new: AisleStay?) {
        hunch = null
        elsewhere.value = null
        keep(new)
    }

    private fun keep(new: AisleStay?) {
        remembered.stay = new
        stay.value = new
    }

    private companion object {
        const val A_MINUTE = 60_000L
    }
}

internal class StayOnPhone(context: Context) : RememberedStay {
    private val saved = context.getSharedPreferences("aisle", Context.MODE_PRIVATE)

    override var stay: AisleStay?
        get() = if (!saved.contains(AISLE)) null else AisleStay(saved.getLong(STORE, 0), saved.getLong(AISLE, 0), saved.getLong(LAST_SCAN, 0))
        set(value) = saved.edit {
            if (value == null) {
                clear()
            } else {
                putLong(STORE, value.storeId)
                putLong(AISLE, value.aisleId)
                putLong(LAST_SCAN, value.lastScanAtMillis)
            }
        }

    private companion object {
        const val STORE = "store"
        const val AISLE = "aisle"
        const val LAST_SCAN = "lastScan"
    }
}
