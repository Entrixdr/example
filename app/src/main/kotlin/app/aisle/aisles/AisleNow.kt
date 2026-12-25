package app.aisle.aisles

import android.content.Context
import androidx.core.content.edit
import app.aisle.core.map.Aisle
import app.aisle.core.map.AisleDoubt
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

    /** What was asked and is not answered yet. */
    var doubt: AisleDoubt?
}

/**
 * The aisle the user says they are in, one for every screen that notes down what stands on the shelves. It is forgotten 20
 * minutes after the last scan, on another day and in another shop.
 *
 * Record through [sawOnShelf] and [addAtShelf] and not through the repository, because every product also counts as a scan and
 * may show that the user has walked on. From then until they answer, nothing is put in an aisle that is probably the wrong one:
 * what was read since is noted down without one, and gets the right one with the answer. Without an answer it stays that way.
 *
 * Like the repository, all of it throws when the phone is full, with nothing changed.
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
    private val doubt = MutableStateFlow(remembered.doubt)
    private var hunch: AisleHunch? = null

    /** Null when the user has not said, or has to say it again. Then things are noted down without an aisle. */
    val aisle: Flow<Aisle?> = inStore { store, all -> stay.whileItCounts(store).map { id -> all.firstOrNull { it.id == id } } }

    /**
     * The aisle the user has probably walked on to, null while there is nothing to ask. Answer with [movedOn], [stillHere] or
     * [choose].
     */
    val question: Flow<Aisle?> = inStore { store, all ->
        combine(stay.whileItCounts(store), doubt) { here, doubt -> all.firstOrNull { it.id == doubt?.elsewhere && here != null } }
    }

    /** From when on it is not certain what was seen where, while there is something to ask. */
    val unsureSinceMillis: Long? get() = doubt.value?.sinceMillis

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

    /**
     * Null for when the user does not want to say. It answers [question] as well if it is one of the two aisles that is about.
     */
    suspend fun choose(aisleId: Long?) = oneAtATime.withLock {
        val store = storeId()
        val here = stayAt(clock())
        val open = doubt.value
        if (here != null && open != null && aisleId != null && (aisleId == open.elsewhere || aisleId == here.aisleId)) {
            storeMap.moveToAisle(null, aisleId, open.sinceMillis)
        }
        begin(if (aisleId == null || store == null) null else AisleStay(store, aisleId, clock()))
    }

    /** As [StoreMapRepository.sawOnShelf], in the aisle the user is in. */
    suspend fun sawOnShelf(products: List<SeenProduct>, viewId: Long? = null): Long? =
        noting(products) { aisle -> storeMap.sawOnShelf(products, viewId, aisle) }

    /** As [StoreMapRepository.addAtShelf], in the aisle the user is in. */
    suspend fun addAtShelf(product: SeenProduct) = noting(listOf(product)) { aisle -> storeMap.addAtShelf(product, aisle) }

    /**
     * For something that was seen in [aisleId] a while ago and only has its name now. It says nothing about where the user is.
     */
    suspend fun addSeenBefore(product: SeenProduct, aisleId: Long?, atMillis: Long = clock()) = oneAtATime.withLock {
        val isUnsure = aisleId == stay.value?.aisleId && doubt.value.let { it != null && atMillis >= it.sinceMillis }
        storeMap.addAtShelf(product, aisleId.takeUnless { isUnsure }, atMillis)
    }

    /** "Yes, I am there now": the products that showed it were there already. */
    suspend fun movedOn() = oneAtATime.withLock {
        val from = stayAt(clock()) ?: return@withLock
        val open = doubt.value ?: return@withLock
        storeMap.moveToAisle(null, open.elsewhere, open.sinceMillis)
        begin(AisleStay(from.storeId, open.elsewhere, clock()))
    }

    /** "No, I am still here": that aisle is not asked about again until another one is chosen. */
    suspend fun stillHere() = oneAtATime.withLock {
        val here = stayAt(clock()) ?: return@withLock
        val open = doubt.value ?: return@withLock
        storeMap.moveToAisle(null, here.aisleId, open.sinceMillis)
        hunch = (hunch ?: AisleHunch(here.aisleId)).also { it.ruleOut(open.elsewhere) }
        keep(here.copy(lastScanAtMillis = clock()), null)
    }

    private suspend fun <T> noting(products: List<SeenProduct>, write: suspend (aisleId: Long?) -> T): T = oneAtATime.withLock {
        val now = clock()
        val here = stayAt(now)
        val keys = products.map { keyOf(it.name) }.filter { it.isNotEmpty() }
        if (here == null || keys.isEmpty()) return@withLock write(here?.aisleId)
        val open = openDoubt(here) ?: newDoubt(here, keys, now)
        val written = write(here.aisleId.takeIf { open == null })
        keep(here.copy(lastScanAtMillis = now), open)
        written
    }

    /** Null as well when the aisle that was asked about is gone, because then nobody can answer. */
    private suspend fun openDoubt(here: AisleStay): AisleDoubt? {
        val open = doubt.value ?: return null
        if (aisles.aisles(here.storeId).first().any { it.id == open.elsewhere }) return open
        storeMap.moveToAisle(null, here.aisleId, open.sinceMillis)
        hunch?.ruleOut(open.elsewhere)
        return null
    }

    private suspend fun newDoubt(here: AisleStay, keys: List<String>, now: Long): AisleDoubt? {
        val lastAisles = storeMap.lastAisles(here.storeId, keys)
        val hunch = hunch ?: AisleHunch(here.aisleId).also { hunch = it }
        for (key in keys) hunch.read(key, lastAisles[key], now)
        val elsewhere = hunch.elsewhere ?: return null
        storeMap.moveToAisle(here.aisleId, null, hunch.sinceMillis)
        return AisleDoubt(elsewhere, hunch.sinceMillis)
    }

    /** Null once it is over. What was read since then without an aisle was read somewhere else, so no answer moves it. */
    private suspend fun stayAt(now: Long): AisleStay? = stay.value?.takeIf { stay -> storeId()?.let { !stay.isOver(it, now, zone()) } ?: false }

    private suspend fun storeId(): Long? = shopping.activeTrip.first()?.store?.id

    private fun begin(new: AisleStay?) {
        hunch = null
        keep(new, null)
    }

    private fun keep(new: AisleStay?, open: AisleDoubt?) {
        remembered.stay = new
        remembered.doubt = open
        stay.value = new
        doubt.value = open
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

    override var doubt: AisleDoubt?
        get() = if (!saved.contains(ELSEWHERE)) null else AisleDoubt(saved.getLong(ELSEWHERE, 0), saved.getLong(SINCE, 0))
        set(value) = saved.edit {
            if (value == null) {
                remove(ELSEWHERE)
            } else {
                putLong(ELSEWHERE, value.elsewhere)
                putLong(SINCE, value.sinceMillis)
            }
        }

    private companion object {
        const val STORE = "store"
        const val AISLE = "aisle"
        const val LAST_SCAN = "lastScan"
        const val ELSEWHERE = "elsewhere"
        const val SINCE = "since"
    }
}
