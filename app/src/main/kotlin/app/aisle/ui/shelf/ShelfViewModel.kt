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
import app.aisle.core.shelf.ListedProduct
import app.aisle.core.shelf.ReadQuality
import app.aisle.core.shelf.SeenBarcode
import app.aisle.core.shelf.ShelfTag
import app.aisle.core.shelf.ShelfTagParser
import app.aisle.core.shelf.ShelfTracker
import app.aisle.core.shelf.TagsInView
import app.aisle.core.shelf.barcodesOn
import app.aisle.core.shelf.listedProduct
import app.aisle.data.ActiveTrip
import app.aisle.data.ListItem
import app.aisle.data.ProductsOnPhone
import app.aisle.data.SeenProduct
import app.aisle.data.ShoppingRepository
import app.aisle.data.StoreMapRepository
import app.aisle.data.asTheTillCounts
import app.aisle.data.isStored
import app.aisle.data.line
import app.aisle.data.mayCost
import app.aisle.data.putBack
import app.aisle.data.takeOneBack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
    private val products: ProductsOnPhone,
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
    private var photoFailedAt: Long? = null

    /** Frames and barcodes reach the tracker from two sides, and it takes one call at a time. */
    private val tracking = worker.limitedParallelism(1)
    private var barcodeSearch: Job? = null
    private var lastSearchAt: Long? = null

    /** By the digits of the barcode, null for one that is not in the list. */
    private val known = HashMap<String, ListedProduct?>()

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
                if (before != null && before.id != now?.id) state.value.added?.let { forgetAdded(it.id) }
                trip = now
                tripIsKnown = true
                if (before?.store?.hasCard != now?.store?.hasCard && tags.isNotEmpty()) showAgain()
                setChoice { it }
            }
        }
    }

    // --- the live picture ------------------------------------------------------------------------------------------

    /** What one frame added to what was known. Those of [settled] that are in the frame are [visible]. */
    private class Look(
        val settled: List<ShelfTag>, val visible: List<ShelfTag>, val reading: Reading, val inView: TagsInView, val renamed: Map<String, String>,
    )

    /** Takes one frame at a time: the next one only once this has returned. Never waits for barcodes. */
    suspend fun onFrame(text: OcrFrame, onScreen: OnScreen, picture: LivePicture? = null) {
        if (state.value.mode != ShelfMode.LIVE) return
        val now = clock()
        if (now - lastFrameAt >= ShelfSightings.AWAY_MILLIS) startScanning()
        lastFrameAt = now
        val current = tracker
        val card = hasCard
        val look = withContext(tracking) {
            val inView = ShelfTagParser.parse(text).filter { onScreen.shows(it.box) }
            val settled = current.add(inView)
            Look(settled, settled.filter { tag -> inView.any { it.box == tag.box } }, readingOf(settled, card), current.inView(), current.renamed())
        }
        if (!isScanning(current)) return
        show(look, onScreen, now)
        if (picture != null && !look.inView.isEmpty) lookForBarcodes(current, look.inView, picture, onScreen, now)
    }

    private suspend fun show(look: Look, onScreen: OnScreen, now: Long) {
        if (look.visible.isEmpty()) {
            // The phone is often lowered to tap the list, so the list outlasts the picture it came from.
            val waited = now - lastReadAt
            if (look.settled.isNotEmpty() && waited < GLANCE_MILLIS) return
            val help = if (waited >= PATIENCE_MILLIS) ShelfHelp.TRY_PHOTO else ShelfHelp.MOVE_CLOSER
            _state.update { it.copy(help = help.unlessPhotoFailed(now), outlines = emptyList(), resultsAreOld = !it.results.isEmpty) }
            return
        }
        lastReadAt = now
        tags = look.settled
        reading = look.reading
        place = onScreen::map
        _state.update { it.copy(results = reading.results, resultsAreOld = false, outlines = reading.outlines(place), help = null.unlessPhotoFailed(now)) }
        sightings.rename(look.renamed)
        sightings.saw(look.visible.mapNotNull { it.seen() }, now)
        sightings.write(now)
    }

    /** The next frame comes at once, and what it has to say would hide that the photo did not work. */
    private fun ShelfHelp?.unlessPhotoFailed(now: Long): ShelfHelp? =
        if (photoFailedAt?.let { now - it < PATIENCE_MILLIS } == true) ShelfHelp.PHOTO_FAILED else this

    private fun isScanning(with: ShelfTracker) = with === tracker && state.value.mode == ShelfMode.LIVE

    /** Reads them while the next frames come in, and only if the search before has finished. */
    private suspend fun lookForBarcodes(current: ShelfTracker, inView: TagsInView, picture: LivePicture, onScreen: OnScreen, now: Long) {
        val waited = lastSearchAt?.let { now - it } ?: Long.MAX_VALUE
        if (waited < if (barcodeSearch?.isActive == true) STUCK_MILLIS else SEARCH_MILLIS) return
        barcodeSearch?.cancel()
        lastSearchAt = now
        val kept = orNull("A frame could not be copied") { withContext(worker) { picture.keep() } } ?: return
        barcodeSearch = viewModelScope.launch {
            orNull("Barcodes could not be read") {
                val seen = kept.barcodes().filter { onScreen.shows(it.box) }
                val found = withContext(worker) { inView.join(seen) }.associateWith { listed(it.digits) }
                if (found.isNotEmpty() && isScanning(current)) {
                    val named = withContext(tracking) { current.learn(found) }
                    if (isScanning(current)) showNamed(named)
                }
            }
        }
    }

    /** The list may still show tags that have gone from view since. */
    private fun showNamed(named: List<ShelfTag>) {
        if (tags.isEmpty()) return
        tags = tags.map { old -> named.find { it.box == old.box && it.priceCents == old.priceCents } ?: old }
        showAgain()
    }

    private suspend fun listed(digits: String): ListedProduct? {
        if (digits !in known) known[digits] = products.find(digits)?.let(::listedProduct)
        return known[digits]
    }

    /** Barcodes only add to what the prices say, so nothing stops when they fail. A reader that is closed says "cancelled" too. */
    private suspend fun <T> orNull(failure: String, work: suspend () -> T): T? = try {
        work()
    } catch (e: Exception) {
        currentCoroutineContext().ensureActive()
        Log.w("Aisle", failure, e)
        null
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
        _state.update { it.copy(outlines = emptyList(), help = ShelfHelp.MOVE_CLOSER.unlessPhotoFailed(lastReadAt)) }
    }

    /** Ranks the same tags again. */
    private fun showAgain() {
        reading = readingOf(tags, hasCard)
        _state.update { it.copy(results = reading.results, outlines = if (it.outlines.isEmpty()) emptyList() else reading.outlines(place)) }
    }

    private fun finishSightings() {
        val now = clock()
        viewModelScope.launch { isStored { sightings.write(now, isLast = true) } }
    }

    private fun ShelfTag.seen(): SeenProduct? =
        if (name.isBlank()) null else SeenProduct(name, priceOfOne(hasCard).takeIf { quality == ReadQuality.GOOD })

    // --- one photo -------------------------------------------------------------------------------------------------

    fun takingPhoto() {
        photoFailedAt = null
        _state.update { it.copy(isTakingPhoto = true) }
    }

    fun photoNotTaken() {
        lastReadAt = clock()
        photoFailedAt = lastReadAt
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
    suspend fun readPhoto(picture: KeptPicture? = null, photo: PhotoText) {
        val taken = state.value.photo?.image ?: return
        val card = hasCard
        val found = try {
            coroutineScope {
                val barcodes = async { picture?.let { orNull("Barcodes in a photo could not be read") { it.barcodes() } }.orEmpty() }
                val read = withContext(worker) { readTwice(photo) }
                val named = named(read, barcodes.await())
                named to withContext(worker) { readingOf(named.all, card) }
            }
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
        isStored { sightings.write(now, isLast = true) }
    }

    private suspend fun named(read: PhotoTags, barcodes: List<SeenBarcode>): PhotoTags {
        val joined = withContext(worker) { barcodesOn(read.all, barcodes) }
        val found = orNull("The product list could not be read") { joined.mapValues { (_, barcode) -> listed(barcode.digits) } } ?: return read
        return withContext(worker) { read.with(found) }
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
        val price = tag.priceOfOne(hasCard)
        setChoice {
            Choice(
                name = tag.name,
                price = priceInput(price),
                isDoubtful = tag.quality == ReadQuality.DOUBTFUL,
                offerQuantity = tag.multiBuy?.quantity,
                offerCents = tag.multiBuy?.totalCents,
                paidFor = tag.paidFor.takeIf { price == tag.priceCents },
                soldPer = tag.soldPer,
                soldPerCents = if (tag.soldPer == null) null else tag.priceFor(hasCard),
                isEditingName = tag.name.isBlank(),
                isEditingPrice = price == null,
            )
        }
    }

    override fun dismissChoice() = setChoice { null }
    override fun editName() = setChoice { it?.copy(isEditingName = true) }
    override fun editPrice() = setChoice { it?.copy(isEditingPrice = true) }
    override fun setName(name: String) = setChoice { it?.copy(name = name, nameIsMissing = false, nameIsTaken = false) }
    override fun setPrice(price: String) = setChoice { it?.copy(price = price, priceIsUnreadable = false) }
    override fun pickAnother() = setChoice { it?.copy(isAnother = true) }
    override fun showWholeList() = setChoice { it?.copy(showsWholeList = true) }

    /** Ticks [itemId] off with the price on the tag, or adds a new item when it is null. */
    override fun addToTrolley(itemId: Long?) {
        if (itemId == null && needsOtherName()) return
        save(needsName = onList(itemId) == null) { choice, price ->
            val item = onList(itemId) ?: waitingItem(choice.name)
            val another = if (item == null) onePackOf(choice, price) else null
            if (item != null) {
                shopping.tick(item.id, price, choice.offer)
                undo = undoOf(item)
                item.name to AddedWhere.TROLLEY
            } else if (another != null) {
                shopping.atOnce {
                    // Today's price instead of last time's would drop an offer that was seen today.
                    shopping.notePrice(another.id, price, choice.offer ?: another.multiBuy)
                    shopping.updateItem(another.id, another.name, another.quantity + 1)
                }
                undo = undoOf(another)
                "${another.name} × ${another.quantity + 1}" to AddedWhere.TROLLEY
            } else {
                val id = shopping.atOnce { shopping.addItem(choice.name.trim(), 1, price, choice.offer).also { shopping.tick(it, null) } }
                undo = { takeBack(id) }
                choice.name.trim() to AddedWhere.TROLLEY
            }
        }
    }

    /** For later: puts it on the list, or notes the price when it is there already. */
    override fun addToList() {
        val shown = state.value.choice ?: return
        if (needsOtherName()) return
        val isThere = (onList(shown.target?.id) ?: waitingItem(shown.name)) != null
        if (isThere && shown.price.isBlank() && shown.offer == null) return setChoice { it?.copy(isEditingPrice = true, priceIsUnreadable = true) }
        save(needsName = true, ::noteOnList)
    }

    private suspend fun noteOnList(choice: Choice, price: Long?): Pair<String, AddedWhere> {
        val item = onList(choice.target?.id) ?: waitingItem(choice.name)
        return if (item != null) {
            shopping.notePrice(item.id, price, choice.offer)
            undo = undoOf(item)
            item.name to if (price == null) AddedWhere.OFFER_ON_LIST else AddedWhere.PRICE_ON_LIST
        } else {
            val id = shopping.addItem(choice.name.trim(), 1, price, choice.offer)
            undo = { takeBack(id) }
            choice.name.trim() to AddedWhere.LIST
        }
    }

    private fun onList(id: Long?) = trip?.items?.find { it.id == id }

    private fun waitingItem(name: String) = trip?.items?.find { it.pickedAtMillis == null && it.key == itemKey(name) }

    /** Under the name of something still to get, it would become one line with the thing that the user said it is not. */
    private fun needsOtherName(): Boolean {
        val choice = state.value.choice ?: return false
        if (!choice.isAnother || waitingItem(choice.name) == null) return false
        setChoice { it?.copy(isEditingName = true, nameIsTaken = true) }
        return true
    }

    /**
     * The line in the trolley that another pack of [choice] belongs to: an offer only counts within a line, and not every reading
     * of a tag has both price and offer. What it cost last time gives way to the price on the tag, except for bags that were
     * weighed, which each have a price of their own. A pack without any price may cost something else.
     */
    private fun onePackOf(choice: Choice, price: Long?): ListItem? {
        val offer = choice.offer
        if (price == null && (choice.soldPer != null || offer == null)) return null
        val same = sameInTrolley(choice.name, trip?.items.orEmpty()).filter { it.priceCents != null || it.multiBuy != null }
        return same.find { it.priceCents == price && it.multiBuy == offer }
            ?: same.find { it.mayCost(price, offer) && (choice.soldPer == null || it.priceCents == price) }
    }

    private fun save(needsName: Boolean, change: suspend (Choice, Long?) -> Pair<String, AddedWhere>) {
        val choice = state.value.choice ?: return
        if (choice.isSaving || !choice.hasShop) return
        val price = parsePrice(choice.price)
        if (price == null && choice.price.isNotBlank()) return setChoice { it?.copy(isEditingPrice = true, priceIsUnreadable = true) }
        if (needsName && choice.name.isBlank() && choice.target == null) return setChoice { it?.copy(isEditingName = true, nameIsMissing = true) }
        _state.update { it.copy(choice = choice.copy(isSaving = true)) }
        viewModelScope.launch {
            withContext(NonCancellable) {
                val isStored = isStored {
                    val (name, where) = change(choice, price)
                    setChoice { null }
                    if (state.value.mode == ShelfMode.HELD) scanAgain()
                    tell(name, where)
                }
                if (!isStored) _state.update { it.copy(choice = it.choice?.copy(isSaving = false), isNotSaved = true) }
            }
        }
    }

    private suspend fun tell(name: String, where: AddedWhere) {
        val items = shopping.activeTrip.first()?.items.orEmpty()
        val totals = CartMath.totals(items.asTheTillCounts().map { PricedItem(it.quantity, it.priceCents, it.multiBuy, it.pickedAtMillis != null) }, null)
        _state.update { it.copy(added = Added(++addedSoFar, name, where, totals.inCartCents, totals.inCartWithoutPrice)) }
    }

    override fun undoAdding() {
        val back = undo ?: return
        val name = state.value.added?.name ?: return
        undo = null
        viewModelScope.launch {
            withContext(NonCancellable) {
                val isStored = isStored {
                    back()
                    tell(name, AddedWhere.TAKEN_BACK)
                }
                if (!isStored) {
                    undo = back
                    _state.update { it.copy(isNotSaved = true) }
                }
            }
        }
    }

    override fun forgetAdded(id: Int) {
        if (state.value.added?.id != id) return
        undo = null
        _state.update { it.copy(added = null) }
    }

    override fun notSavedSeen() = _state.update { it.copy(isNotSaved = false) }

    /** Takes back what was just done to the line that was [before], and leaves alone what is changed on the list from now on. */
    private suspend fun undoOf(before: ListItem): suspend () -> Unit {
        val after = shopping.line(before.id)
        return {
            val now = shopping.line(before.id)
            if (now != null && after != null) shopping.atOnce {
                val isBackOnList = after.pickedAtMillis != null && before.pickedAtMillis == null
                // Packs that joined it since stay in the trolley at this price.
                val isShared = isBackOnList && now.pickedAtMillis != null && now.quantity > after.quantity
                if (!isShared && now.priceCents == after.priceCents && now.multiBuy == after.multiBuy) giveBackPrice(before)
                if (after.quantity > before.quantity && now.quantity > 1) shopping.takeOneBack(now)
                if (isBackOnList) shopping.putBack(now, after.quantity)
            }
        }
    }

    /** For a remembered price that means that this trip never confirmed one. */
    private suspend fun giveBackPrice(before: ListItem) {
        if (before.priceIsRemembered || before.priceCents == null && before.multiBuy == null) {
            shopping.setPrice(before.id, null)
            shopping.removeOffer(before.id)
            before.multiBuy?.let { shopping.notePrice(before.id, null, it) }
        } else {
            shopping.setPrice(before.id, before.priceCents, before.multiBuy)
        }
    }

    /** The pack that began a line. Others may have joined it on another screen. */
    private suspend fun takeBack(id: Long) {
        val now = shopping.line(id) ?: return
        shopping.atOnce {
            if (now.quantity == 1) shopping.setPrice(id, null)
            shopping.takeOneBack(now)
        }
    }

    // --- keeping a half-made choice --------------------------------------------------------------------------------

    private fun setChoice(change: (Choice?) -> Choice?) {
        val choice = change(state.value.choice)?.let {
            it.copy(matches = matchesOnList(it.name, trip?.items.orEmpty()), hasShop = trip != null || !tripIsKnown)
        }?.let { it.copy(isOneMore = it.target == null && onePackOf(it, parsePrice(it.price)) != null) }
        saved[CHOICE] = choice?.let { Json.encodeToString(it) }
        _state.update { it.copy(choice = choice) }
    }

    private fun restoredChoice(): Choice? = saved.get<String>(CHOICE)?.let { text ->
        runCatching { Json.decodeFromString<Choice>(text) }.getOrNull()
    }

    private companion object {
        const val CHOICE = "choice"
        const val PATIENCE_MILLIS = 6_000L

        /** Reading barcodes takes time from reading prices. */
        const val SEARCH_MILLIS = 500L

        /** A reader that was closed may never answer. */
        const val STUCK_MILLIS = 5_000L

        /** Tags drop out for a moment all the time. */
        const val GLANCE_MILLIS = 1_500L
    }
}
