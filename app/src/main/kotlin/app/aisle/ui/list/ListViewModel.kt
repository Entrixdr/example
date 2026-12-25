package app.aisle.ui.list

import android.database.sqlite.SQLiteException
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aisle.core.CartMath
import app.aisle.core.CartTotals
import app.aisle.core.PricedItem
import app.aisle.core.map.StoreMap
import app.aisle.core.map.StoreMapper
import app.aisle.core.map.TripTrace
import app.aisle.core.trip.FinishedTrip
import app.aisle.data.ActiveTrip
import app.aisle.data.ListItem
import app.aisle.data.SettingsRepository
import app.aisle.data.ShoppingRepository
import app.aisle.data.Store
import app.aisle.data.StoreMapRepository
import app.aisle.data.asTheTillCounts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@OptIn(ExperimentalCoroutinesApi::class)
internal class ListViewModel(
    private val shopping: ShoppingRepository,
    private val storeMap: StoreMapRepository,
    settings: SettingsRepository,
    private val saved: SavedStateHandle,
    private val clock: () -> Long = System::currentTimeMillis,
    private val uptime: () -> Long = SystemClock::uptimeMillis,
    /** How long the list may stay away for the sake of a better order. */
    private val patienceMillis: Long = 300L,
    /** Only different in tests. */
    private val buildMap: (List<TripTrace>, Long) -> StoreMap = StoreMapper::build,
) : ViewModel() {
    /** What is open. Kept when the phone closes the app in the background. */
    @Serializable
    private data class Open(val pad: PricePad? = null, val sheet: ListSheet? = null, val isTrolleyOpen: Boolean = true)

    /** [isOld] when what was seen on another screen may be missing from it. */
    private class Drawn(val shop: Long?, val map: StoreMap?, val isOld: Boolean = false)

    private data class Passing(val added: Set<Long> = emptySet(), val notice: Notice? = null)

    /** What is in the add field. Not part of [state]: a text field drops letters when its text arrives a moment late. */
    var draft: String by mutableStateOf(saved.get<String>(DRAFT).orEmpty())
        private set

    private val typed = MutableStateFlow(draft)
    private val open = MutableStateFlow(saved.get<String>(OPEN)?.let { Json.decodeFromString<Open>(it) } ?: Open())
    private val passing = MutableStateFlow(Passing())
    private val writes = Mutex()
    private var lastTickAt = Long.MIN_VALUE / 2
    private var order = ListOrder()

    private var lastDrawn: Drawn? = null

    private val shopId: Flow<Long?> = shopping.activeTrip.map { it?.store?.id }.distinctUntilChanged()

    private val history: Flow<Pair<Long?, List<FinishedTrip>>> =
        shopId.flatMapLatest { id -> if (id == null) flowOf(null to emptyList()) else shopping.history(id).map { id to it } }

    private val map: Flow<Drawn> = shopId.flatMapLatest { id -> if (id == null) flowOf(Drawn(null, null)) else mapsOf(id) }

    /** Null while there is no shop. */
    private val trip: Flow<SortedTrip?> = combine(shopping.activeTrip, history, map) { trip, history, map -> Triple(trip, history, map) }
        // Right after a change of shop the history and the map can still be the old one's.
        .filter { (trip, history, map) -> trip?.store?.id == history.first && trip?.store?.id == map.shop }
        .filter { (trip, history, map) -> !map.isOld || trip == null || order.isStillGood(trip, history.second) }
        .map { (trip, history, map) ->
            if (trip == null) return@map null
            order = unlessMapFails { order.next(trip, history.second, map.map, clock()) } ?: order.next(trip, history.second, null, clock())
            SortedTrip(trip, order.sorted(trip.items))
        }
        .flowOn(Dispatchers.Default)

    /**
     * The map of a shop, drawn again after every scan and tick. To sort, the list waits a moment for one with everything on
     * it and then makes do. Whenever a map arrives, [ListOrder] only looks at it the next time it has a reason to sort.
     */
    private fun mapsOf(shop: Long): Flow<Drawn> = channelFlow {
        val meanwhile = launch {
            val last = lastDrawn?.takeIf { it.shop == shop }
            if (last != null) send(Drawn(shop, last.map, isOld = true))
            delay(patienceMillis)
            send(Drawn(shop, last?.map))
        }
        storeMap.traces(shop).conflate().collect { traces ->
            val now = Drawn(shop, unlessMapFails { buildMap(traces, clock()) } ?: lastDrawn?.takeIf { it.shop == shop }?.map)
            lastDrawn = now
            // Otherwise an older map could arrive after this one.
            meanwhile.cancelAndJoin()
            send(now)
        }
    }

    private val suggestions: Flow<List<String>> =
        combine(typed, shopping.activeTrip.map { it?.id to it?.waitingKeys() }.distinctUntilChanged()) { text, _ -> text }
            .mapLatest { text -> shopping.suggestions(ItemEntry.current(text).name).map { it.name } }

    private val limit = settings.settings.map { it.limitCents }.distinctUntilChanged()

    val state: StateFlow<ListState> = combine(
        combine(trip, shopping.stores, limit) { trip, shops, limit -> Triple(trip, shops, limit) }
            // A renamed or deleted shop reaches one of the two a moment before the other.
            .filter { (trip, shops) -> trip == null || trip.trip.store in shops }
            .map { (trip, shops, limit) -> ready(trip, shops, limit) },
        suggestions, open, passing,
    ) { ready, suggestions, open, passing ->
        if (ready !is ListState.Ready) return@combine ready
        val items = ready.toGet + ready.trolley
        ready.copy(
            isTrolleyOpen = open.isTrolleyOpen,
            pad = open.pad?.let { pad -> items.find { it.id == pad.itemId }?.let { OpenPad(it, pad) } },
            sheet = open.sheet?.takeIf { it.isPossible(items, ready.shops) },
            suggestions = suggestions,
            added = passing.added,
            notice = passing.notice,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ListState.Loading)

    private val ready: ListState.Ready? get() = state.value as? ListState.Ready

    private fun item(id: Long): ListItem? = ready?.run { toGet + trolley }?.find { it.id == id }

    fun type(text: String) {
        // A real keyboard puts a new line in the field where the one on screen has an "add" key.
        if (text == draft + "\n") return add()
        changeDraft(text)
    }

    fun add() {
        val entries = ItemEntry.read(draft)
        if (entries.isEmpty()) return
        add(entries)
    }

    /** Takes the quantity that was typed, and adds what was typed before a comma as well. */
    fun addSuggestion(name: String) {
        add(ItemEntry.beforeCurrent(draft) + ItemEntry.completed(draft, name))
    }

    private fun add(entries: List<Entry>) {
        val text = draft
        changeDraft("")
        write(onRefused = { if (draft.isEmpty()) changeDraft(text) }) {
            val ids = shopping.atOnce { entries.map { shopping.addItem(it.name, it.quantity) } }.toSet()
            passing.update { it.copy(added = ids) }
        }
    }

    fun addedShown() = passing.update { it.copy(added = emptySet()) }

    fun tick(id: Long) {
        val item = ready?.toGet?.find { it.id == id } ?: return
        // The next row moves up under the thumb, so the second tap of a double tap would put that in the trolley too.
        if (uptime() - lastTickAt < DOUBLE_TAP_MILLIS) return
        lastTickAt = uptime()
        showPad(item)
        // A price saved on the pad would not put it in the trolley.
        write(onRefused = { if (open.value.pad?.itemId == id) closePad() }) { shopping.tick(id, null) }
    }

    fun openPad(id: Long) {
        showPad(ready?.trolley?.find { it.id == id } ?: return)
    }

    fun putBack(id: Long) {
        if (open.value.pad?.itemId == id) closePad() else saveTyped()
        write { shopping.untick(id) }
    }

    fun changePad(change: (PricePad) -> PricePad) = setOpen { it.copy(pad = it.pad?.let(change)) }

    fun savePad() {
        val pad = open.value.pad ?: return
        val item = item(pad.itemId) ?: return
        val result = pad.result(item) ?: return
        closePad()
        save(item, result)
    }

    fun closePad() = setOpen { it.copy(pad = null) }

    private fun showPad(item: ListItem) {
        saveTyped()
        setOpen { it.copy(pad = PricePad.of(item)) }
    }

    private fun saveTyped() {
        val pad = open.value.pad ?: return
        val item = item(pad.itemId) ?: return
        pad.typedResult(item)?.let { save(item, it) }
    }

    private fun save(item: ListItem, result: PadResult) = write {
        when (result) {
            // Noting keeps the offer, but the pad opens on the offer, so whoever saves one price has turned that down.
            is PadResult.Price ->
                if (item.multiBuy == null) shopping.notePrice(item.id, result.cents) else shopping.setPrice(item.id, result.cents)
            is PadResult.Offer -> shopping.notePrice(item.id, result.price, result.offer)
            PadResult.RemovePrice -> shopping.setPrice(item.id, null)
            PadResult.RemoveOffer -> shopping.removeOffer(item.id)
        }
    }

    fun toggleTrolley() = setOpen { it.copy(isTrolleyOpen = !it.isTrolleyOpen) }

    fun open(sheet: ListSheet?) = setOpen { it.copy(sheet = sheet) }

    fun saveItem(id: Long, name: String, quantity: Int) {
        open(null)
        if (name.isBlank()) return
        write { shopping.updateItem(id, name, quantity) }
    }

    fun deleteItem(id: Long) {
        val item = item(id) ?: return
        setOpen { open -> open.copy(sheet = null, pad = open.pad?.takeIf { it.itemId != id }) }
        write {
            shopping.removeItem(id)
            passing.update { it.copy(notice = Notice.Deleted(item)) }
        }
    }

    fun undoDelete() {
        val notice = passing.value.notice as? Notice.Deleted ?: return
        noticeSeen()
        write { shopping.restoreItem(notice.item) }
    }

    fun noticeSeen() = passing.update { it.copy(notice = null) }

    fun addFirstShop(name: String) = write {
        if (name.isNotBlank() && shopping.stores.first().isEmpty()) shopping.addStore(name)
    }

    /** Someone who adds a shop is on the way there, so the list goes with them. */
    fun addShop(name: String) {
        open(null)
        write { if (name.isNotBlank()) goTo(shopping.addStore(name)) }
    }

    fun renameShop(id: Long, name: String) {
        open(ListSheet.Shops)
        write { if (name.isNotBlank()) shopping.renameStore(id, name) }
    }

    fun deleteShop(id: Long) {
        open(ListSheet.Shops)
        if ((ready?.shops?.size ?: 0) > 1) write { shopping.deleteStore(id) }
    }

    fun switchShop(id: Long) {
        open(null)
        write { goTo(id) }
    }

    /** What was ticked and scanned so far belongs to one shop, and only the user knows to which. */
    private suspend fun goTo(shop: Long) {
        val isHere = shopping.activeTrip.first()?.store?.id == shop
        if (!isHere && shopping.isTripUnderway()) open(ListSheet.ChangeShop(shop)) else shopping.switchStore(shop)
    }

    fun correctShop(id: Long) {
        open(null)
        write { shopping.correctStore(id) }
    }

    fun moveOn(id: Long) {
        // The second tap of a double tap would say that a trip without anything in it was finished.
        if (open.value.sheet is ListSheet.ChangeShop) finish { shopping.moveOn(id) }
    }

    fun finishTrip(keepUnticked: Boolean) = finish { shopping.finishTrip(keepUnticked) }

    fun checkReceipt() = leavePad()

    private fun leavePad() {
        saveTyped()
        setOpen { it.copy(sheet = null, pad = null) }
    }

    private fun finish(how: suspend () -> Unit) {
        leavePad()
        write {
            val trolley = shopping.activeTrip.first()?.items.orEmpty().filter { it.pickedAtMillis != null }
            how()
            passing.update { it.copy(notice = Notice.Finished(trolley.size, totals(trolley, null).inCartCents)) }
        }
    }

    private fun changeDraft(text: String) {
        draft = text
        typed.value = text
        saved[DRAFT] = text
    }

    private fun setOpen(change: (Open) -> Open) {
        open.update(change)
        saved[OPEN] = Json.encodeToString(open.value)
    }

    /** One after the other, and to the end even when the user leaves the screen. */
    private fun write(onRefused: () -> Unit = {}, change: suspend () -> Unit) {
        viewModelScope.launch {
            withContext(NonCancellable) {
                writes.withLock {
                    try {
                        change()
                    } catch (e: SQLiteException) {
                        Log.w("Aisle", "The list could not be saved", e)
                        onRefused()
                        passing.update { it.copy(notice = Notice.NotSaved) }
                    }
                }
            }
        }
    }

    private companion object {
        const val DRAFT = "draft"
        const val OPEN = "open"
        const val DOUBLE_TAP_MILLIS = 300L
    }
}

/** The list has to open whatever is wrong with the map. The log leaves the message out, because it can name what was bought. */
private fun <T : Any> unlessMapFails(work: () -> T): T? = runCatching(work).getOrElse { failure ->
    Log.w("Aisle", (listOf("The map failed: ${failure.javaClass.name}") + failure.stackTrace.take(5)).joinToString("\n    at "))
    null
}

private class SortedTrip(val trip: ActiveTrip, val items: List<ListItem>)

private fun ready(trip: SortedTrip?, shops: List<Store>, limitCents: Long?): ListState {
    if (trip == null) return ListState.NoShop
    val (trolley, toGet) = trip.items.partition { it.pickedAtMillis != null }
    return ListState.Ready(
        shop = trip.trip.store,
        shops = shops,
        toGet = toGet,
        trolley = trolley.sortedByDescending { it.pickedAtMillis },
        totals = totals(trip.items, limitCents),
    )
}

private fun totals(items: List<ListItem>, limitCents: Long?): CartTotals =
    CartMath.totals(items.asTheTillCounts().map { PricedItem(it.quantity, it.priceCents, it.multiBuy, it.pickedAtMillis != null) }, limitCents)

private fun ActiveTrip.waitingKeys(): Set<String> = items.filter { it.pickedAtMillis == null }.mapTo(mutableSetOf()) { it.key }

/** What a sheet is about may have gone while the app was closed. */
private fun ListSheet.isPossible(items: List<ListItem>, shops: List<Store>): Boolean = when (this) {
    is ListSheet.EditItem -> items.any { it.id == id }
    is ListSheet.RenameShop -> shops.any { it.id == id }
    is ListSheet.ChangeShop -> shops.any { it.id == id }
    is ListSheet.DeleteShop -> shops.size > 1 && shops.any { it.id == id }
    ListSheet.FinishTrip -> items.isNotEmpty()
    ListSheet.Shops, ListSheet.AddShop -> true
}
