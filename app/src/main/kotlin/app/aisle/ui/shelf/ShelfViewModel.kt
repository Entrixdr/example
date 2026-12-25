package app.aisle.ui.shelf

import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aisle.core.CartMath
import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.core.PricedItem
import app.aisle.core.itemKey
import app.aisle.core.shelf.ReadQuality
import app.aisle.core.shelf.ShelfTag
import app.aisle.core.shelf.ShelfTagParser
import app.aisle.core.shelf.ShelfTracker
import app.aisle.data.ActiveTrip
import app.aisle.data.ListItem
import app.aisle.data.SeenProduct
import app.aisle.data.ShoppingRepository
import app.aisle.data.StoreMapRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** Everything but the work of recognizing text happens here. All calls come from the main thread. */
class ShelfViewModel(
    private val shopping: ShoppingRepository,
    storeMap: StoreMapRepository,
    private val saved: SavedStateHandle,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val worker: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel(), ShelfActions {
    private val _state = MutableStateFlow(ShelfState(choice = restoredChoice()))
    val state: StateFlow<ShelfState> = _state.asStateFlow()

    private val sightings = ShelfSightings(storeMap)

    /** What the results on show were made from. */
    private var tags: List<ShelfTag> = emptyList()
    private var reading = Reading.NOTHING
    private var place: (OcrBox) -> Rect = { Rect.Zero }

    /** A new one for each stretch of scanning, so a frame that comes in late cannot disturb the next. */
    private var tracker = ShelfTracker()
    private var lastReadAt = clock()
    private var lastFrameAt = clock()

    private var trip: ActiveTrip? = null
    private var tripIsKnown = false
    private var undo: (suspend () -> Unit)? = null
    private var addedSoFar = 0

    private val hasCard get() = trip?.store?.hasCard == true

    init {
        viewModelScope.launch {
            shopping.activeTrip.collect { now ->
                val before = trip
                if (before != null && (before.id != now?.id || before.store.id != now.store.id)) sightings.reset()
                trip = now
                tripIsKnown = true
                if (before?.store?.hasCard != now?.store?.hasCard && tags.isNotEmpty()) showAgain()
                setChoice { it }
            }
        }
    }

    // --- the live picture ------------------------------------------------------------------------------------------

    /** Takes one frame at a time: the next one only once this has returned. */
    suspend fun onFrame(text: OcrFrame, onScreen: OnScreen) {
        if (state.value.mode != ShelfMode.LIVE) return
        val now = clock()
        if (now - lastFrameAt >= ShelfSightings.AWAY_MILLIS) startScanning()
        lastFrameAt = now
        val current = tracker
        val card = hasCard
        val (settled, visible, read) = withContext(worker) {
            val inView = ShelfTagParser.parse(text).filter { onScreen.shows(it.box) }
            val settled = current.add(inView)
            Triple(settled, settled.filter { tag -> inView.any { it.box == tag.box } }, readingOf(settled, card))
        }
        if (current !== tracker || state.value.mode != ShelfMode.LIVE) return
        if (visible.isEmpty()) {
            // The phone is often lowered to tap the list, so the list outlasts the picture it came from.
            val waited = now - lastReadAt
            if (settled.isNotEmpty() && waited < GLANCE_MILLIS) return
            val help = if (waited >= PATIENCE_MILLIS) ShelfHelp.TRY_PHOTO else ShelfHelp.MOVE_CLOSER
            _state.update { it.copy(help = help, outlines = emptyList(), resultsAreOld = !it.results.isEmpty) }
            return
        }
        lastReadAt = now
        tags = settled
        reading = read
        place = onScreen::map
        _state.update { it.copy(results = read.results, resultsAreOld = false, outlines = read.outlines(place), help = null) }
        sightings.saw(visible.mapNotNull { it.seen() }, now)
        sightings.write(now)
    }

    fun onShown() {
        _state.update { it.copy(isTakingPhoto = false) }
        if (clock() - lastFrameAt < ShelfSightings.AWAY_MILLIS) return
        if (state.value.mode == ShelfMode.LIVE) {
            startScanning()
            tags = emptyList()
            reading = Reading.NOTHING
            _state.update { it.copy(results = ShelfResults(), resultsAreOld = false) }
        }
    }

    fun onHidden() = finishSightings()

    /** Keeps the list still, so that it can be tapped. */
    override fun hold() {
        if (state.value.mode != ShelfMode.LIVE || state.value.results.isEmpty) return
        _state.update { it.copy(mode = ShelfMode.HELD, outlines = emptyList(), help = null) }
        finishSightings()
    }

    override fun scanAgain() {
        _state.update { it.copy(mode = ShelfMode.LIVE, photo = null, resultsAreOld = !it.results.isEmpty) }
        startScanning()
    }

    private fun startScanning() {
        tracker = ShelfTracker()
        lastReadAt = clock()
        lastFrameAt = lastReadAt
        _state.update { it.copy(outlines = emptyList(), help = ShelfHelp.MOVE_CLOSER) }
    }

    /** Ranks the same tags again. */
    private fun showAgain() {
        reading = readingOf(tags, hasCard)
        _state.update { it.copy(results = reading.results, outlines = if (it.outlines.isEmpty()) emptyList() else reading.outlines(place)) }
    }

    private fun finishSightings() {
        val now = clock()
        viewModelScope.launch { withContext(NonCancellable) { sightings.write(now, isLast = true) } }
    }

    private fun ShelfTag.seen(): SeenProduct? =
        if (name.isBlank()) null else SeenProduct(name, priceFor(hasCard).takeIf { quality == ReadQuality.GOOD })

    // --- one photo -------------------------------------------------------------------------------------------------

    fun takingPhoto() = _state.update { it.copy(isTakingPhoto = true) }

    fun photoNotTaken() {
        lastReadAt = clock()
        _state.update { it.copy(isTakingPhoto = false, help = ShelfHelp.PHOTO_FAILED) }
    }

    fun photoTaken(image: ImageBitmap) {
        finishSightings()
        tags = emptyList()
        reading = Reading.NOTHING
        _state.update {
            it.copy(
                mode = ShelfMode.PHOTO, isTakingPhoto = false, photo = ShelfPhoto(image), results = ShelfResults(),
                resultsAreOld = false, outlines = emptyList(), help = null,
            )
        }
    }

    /** Can be started again for the same photo when it was cut off. */
    suspend fun readPhoto(photo: PhotoText) {
        val taken = state.value.photo?.image ?: return
        val card = hasCard
        val found = try {
            withContext(worker) { readTwice(photo).let { it to readingOf(it.all, card) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Aisle", "A photo could not be read", e)
            null
        }
        if (state.value.photo?.image !== taken) return
        val status = if (found == null || found.first.all.isEmpty()) PhotoStatus.FAILED else PhotoStatus.READ
        tags = found?.first?.all.orEmpty()
        reading = found?.second ?: Reading.NOTHING
        place = { Rect(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat()) }
        _state.update { it.copy(photo = ShelfPhoto(taken, status), results = reading.results, outlines = reading.outlines(place)) }
        val now = clock()
        sightings.saw(found?.first?.sure.orEmpty().mapNotNull { it.seen() }, now, isWhole = true)
        sightings.write(now, isLast = true)
    }

    override fun backToLive() {
        tags = emptyList()
        reading = Reading.NOTHING
        _state.update { it.copy(mode = ShelfMode.LIVE, photo = null, results = ShelfResults(), resultsAreOld = false) }
        startScanning()
    }

    // --- picking one -----------------------------------------------------------------------------------------------

    override fun choose(mark: String) {
        val tag = reading.tags[mark] ?: return
        hold()
        val price = tag.priceFor(hasCard)
        setChoice {
            Choice(
                name = tag.name,
                price = priceInput(price),
                isDoubtful = tag.quality == ReadQuality.DOUBTFUL,
                offerQuantity = tag.multiBuy?.quantity,
                offerCents = tag.multiBuy?.totalCents,
                isEditingName = tag.name.isBlank(),
                isEditingPrice = price == null,
            )
        }
    }

    override fun dismissChoice() = setChoice { null }
    override fun editName() = setChoice { it?.copy(isEditingName = true) }
    override fun editPrice() = setChoice { it?.copy(isEditingPrice = true) }
    override fun setName(name: String) = setChoice { it?.copy(name = name, nameIsMissing = false) }
    override fun setPrice(price: String) = setChoice { it?.copy(price = price, priceIsUnreadable = false) }
    override fun pickAnother() = setChoice { it?.copy(isAnother = true) }
    override fun showWholeList() = setChoice { it?.copy(showsWholeList = true) }

    /** Ticks [itemId] off with the price on the tag, or adds a new item when it is null. */
    override fun addToTrolley(itemId: Long?) = save { choice, price ->
        val item = onList(itemId) ?: waitingItem(choice.name)
        if (item != null) {
            shopping.tick(item.id, price, choice.offer)
            undo = { putBack(item) }
            item.name to AddedWhere.TROLLEY
        } else {
            val id = shopping.addItem(choice.name.trim(), 1, price, choice.offer)
            shopping.tick(id, null)
            undo = { forget(id) }
            choice.name.trim() to AddedWhere.TROLLEY
        }
    }

    /** For later: puts it on the list, or notes the price when it is there already. */
    override fun addToList() = save { choice, price ->
        val item = onList(choice.target?.id) ?: waitingItem(choice.name)
        if (item != null) {
            if (price != null || choice.offer != null) shopping.setPrice(item.id, price, choice.offer)
            undo = { putBack(item) }
            item.name to AddedWhere.PRICE_ON_LIST
        } else {
            val id = shopping.addItem(choice.name.trim(), 1, price, choice.offer)
            undo = { forget(id) }
            choice.name.trim() to AddedWhere.LIST
        }
    }

    private fun onList(id: Long?) = trip?.items?.find { it.id == id }

    private fun waitingItem(name: String) = trip?.items?.find { it.pickedAtMillis == null && it.key == itemKey(name) }

    private fun save(change: suspend (Choice, Long?) -> Pair<String, AddedWhere>) {
        val choice = state.value.choice ?: return
        if (choice.isSaving || !choice.hasShop) return
        val price = parsePrice(choice.price)
        if (price == null && choice.price.isNotBlank()) return setChoice { it?.copy(isEditingPrice = true, priceIsUnreadable = true) }
        if (choice.name.isBlank() && choice.target == null) return setChoice { it?.copy(isEditingName = true, nameIsMissing = true) }
        _state.update { it.copy(choice = choice.copy(isSaving = true)) }
        viewModelScope.launch {
            withContext(NonCancellable) {
                val (name, where) = change(choice, price)
                setChoice { null }
                if (state.value.mode == ShelfMode.HELD) scanAgain()
                tell(name, where)
            }
        }
    }

    private suspend fun tell(name: String, where: AddedWhere) {
        val items = shopping.activeTrip.first()?.items.orEmpty()
        val totals = CartMath.totals(items.map { PricedItem(it.quantity, it.priceCents, it.multiBuy, it.pickedAtMillis != null) }, null)
        _state.update { it.copy(added = Added(++addedSoFar, name, where, totals.inCartCents, totals.inCartWithoutPrice)) }
    }

    override fun undoAdding() {
        val back = undo ?: return
        val name = state.value.added?.name ?: return
        undo = null
        viewModelScope.launch {
            withContext(NonCancellable) {
                back()
                tell(name, AddedWhere.TAKEN_BACK)
            }
        }
    }

    override fun forgetAdded(id: Int) {
        if (state.value.added?.id != id) return
        undo = null
        _state.update { it.copy(added = null) }
    }

    /** Makes an item what it was before, which for a remembered price means that this trip never confirmed one. */
    private suspend fun putBack(before: ListItem) {
        shopping.untick(before.id)
        if (before.priceIsRemembered || before.priceCents == null && before.multiBuy == null) {
            shopping.setPrice(before.id, null)
            shopping.removeItem(before.id)
            shopping.restoreItem(before)
        } else {
            shopping.setPrice(before.id, before.priceCents, before.multiBuy)
        }
    }

    private suspend fun forget(id: Long) {
        shopping.setPrice(id, null)
        shopping.removeItem(id)
    }

    // --- keeping a half-made choice --------------------------------------------------------------------------------

    private fun setChoice(change: (Choice?) -> Choice?) {
        val choice = change(state.value.choice)?.let {
            it.copy(matches = matchesOnList(it.name, trip?.items.orEmpty()), hasShop = trip != null || !tripIsKnown)
        }
        saved[CHOICE] = choice?.let { Json.encodeToString(it) }
        _state.update { it.copy(choice = choice) }
    }

    private fun restoredChoice(): Choice? = saved.get<String>(CHOICE)?.let { text ->
        runCatching { Json.decodeFromString<Choice>(text) }.getOrNull()
    }

    private companion object {
        const val CHOICE = "choice"
        const val PATIENCE_MILLIS = 6_000L

        /** Tags drop out for a moment all the time. */
        const val GLANCE_MILLIS = 1_500L
    }
}
