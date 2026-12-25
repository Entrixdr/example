package app.aisle.ui.shelves

import android.os.SystemClock
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aisle.aisles.AisleNow
import app.aisle.core.OcrFrame
import app.aisle.core.itemKey
import app.aisle.core.map.Aisle
import app.aisle.core.map.Spellings
import app.aisle.core.shelf.SeenBarcode
import app.aisle.core.shelf.ShelfTag
import app.aisle.core.shelf.barcodesOn
import app.aisle.core.shelf.isOf
import app.aisle.core.shelf.listedProduct
import app.aisle.data.AisleRepository
import app.aisle.data.ProductRepository
import app.aisle.data.ProductResult
import app.aisle.data.ProductsOnPhone
import app.aisle.data.SeenProduct
import app.aisle.data.Shelved
import app.aisle.data.ShoppingRepository
import app.aisle.data.StoreMapRepository
import app.aisle.data.TakenOut
import app.aisle.data.isStored
import app.aisle.ui.aisles.AisleActions
import app.aisle.ui.aisles.AislePicker
import app.aisle.ui.aisles.LeftAisle
import app.aisle.ui.shelf.KeptPicture
import app.aisle.ui.shelf.LivePicture
import app.aisle.ui.shelf.LiveShelf
import app.aisle.ui.shelf.OnScreen
import app.aisle.ui.shelf.PhotoText
import app.aisle.ui.shelf.ShelfSightings
import app.aisle.ui.shelf.seen
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json

/**
 * Adds what stands on the shelves of an aisle to the map. What the list shows is what the phone has stored, so a product that
 * could not be stored is never shown as added. All calls come from the main thread.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ShelvesViewModel(
    private val shopping: ShoppingRepository,
    aisles: AisleRepository,
    private val aisleNow: AisleNow,
    private val storeMap: StoreMapRepository,
    private val products: ProductRepository,
    productsOnPhone: ProductsOnPhone,
    private val saved: SavedStateHandle,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val timeOfDay: () -> Long = System::currentTimeMillis,
    private val worker: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel(), ShelvesActions {
    /** What is gone when Android closes the app. */
    private data class Passing(
        val hint: ShelvesHint? = ShelvesHint.MOVE_CLOSER, val isTakingPhoto: Boolean = false, val photo: ImageBitmap? = null,
        val isFull: Boolean = false, val isNotSaved: Boolean = false, val lookUps: Map<String, LookUp> = emptyMap(),
    )

    private val walk = MutableStateFlow(restoredWalk())
    private val passing = MutableStateFlow(Passing())
    private val live = LiveShelf(viewModelScope, productsOnPhone, worker)
    private val sightings = ShelfSightings(aisleNow::sawOnShelf, priceMillis = ShelfSightings.NAME_MILLIS)
    private val spellings = Spellings()

    private val picker = AislePicker(viewModelScope, shopping, aisles, aisleNow, onNotSaved = ::notSaved, onLeaving = ::leave)

    val aisleActions: AisleActions = object : AisleActions by picker {
        override fun choose(aisle: Aisle) = picker.choose(aisle).also { change { it.copy(isLeftOut = false) } }
        override fun goTo(name: String) = picker.goTo(name).also { change { it.copy(isLeftOut = false) } }
        override fun leaveOut() = picker.leaveOut().also { change { it.copy(isLeftOut = true) } }

        override fun movedOn() {
            val question = picker.state.value.question
            moveUnsure(picker.state.value.aisle?.id, question?.id)
            aisleNow.unsureSinceMillis?.let { since -> change { it.copy(aisleSinceMillis = since, question = null) } }
            picker.movedOn()
        }
    }

    private val trip = shopping.activeTrip.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val shelved: Flow<List<Shelved>> = shopping.activeTrip.map { it?.store?.id }.distinctUntilChanged().flatMapLatest { store ->
        if (store == null) flowOf(emptyList()) else storeMap.shelved(store, walk.value.sinceMillis)
    }

    private val startedAtMillis = timeOfDay()

    private val now: StateFlow<ShelvesNow> = combine(walk, shelved, picker.state) { walk, shelved, aisle ->
        ShelvesNow(walk, shelved, aisle, aisleNow.unsureSinceMillis)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ShelvesNow(walk.value, emptyList(), picker.state.value, null))

    val state: StateFlow<ShelvesState> = combine(now, passing) { now, passing ->
        val finds = withContext(worker) { now.finds(passing.lookUps) }
        ShelvesState(
            page = when {
                !now.aisle.isKnown -> ShelvesPage.LOADING
                !now.aisle.hasShop -> ShelvesPage.WHICH_SHOP
                now.aisle.aisle == null && !now.walk.isLeftOut -> ShelvesPage.WHICH_AISLE
                else -> ShelvesPage.SHELVES
            },
            aisle = now.aisle, finds = finds, together = now.together(),
            addedHere = finds.count { it is Find.Product && it.status == FindStatus.NEW && !it.isWaiting && it.aisleId == now.here },
            hint = passing.hint, isTypingOnly = now.walk.isTypingOnly, isTakingPhoto = passing.isTakingPhoto, photo = passing.photo,
            isFull = passing.isFull, sheet = now.walk.sheet, isNotSaved = passing.isNotSaved,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ShelvesState())

    private val found = Channel<Unit>(Channel.CONFLATED)

    /** Once for each new product or barcode. */
    val newFinds: Flow<Unit> = found.receiveAsFlow()

    /** By the key of the product, for those that were told already. */
    private val told = HashSet<String>()

    private var lastFrameAt = clock()
    private var lastReadAt = clock()

    /** When a photo came to nothing. The next frame comes at once, and what it has to say would hide that. */
    private var photoFailedAt: Long? = null
    private var timesRead = HashMap<String, Int>()
    private val barcodesInView = HashMap<String, Long>()

    /** Barcodes that were in view when the user said that they are in another aisle, and when each was last seen there. */
    private val behind = HashMap<String, Long>()

    /** Where the photo that is being read was taken, once the user has gone on. */
    private var photoIsFrom: LeftAisle? = null
    private val renamed = HashSet<Pair<String, String>>()
    private val takenOut = HashMap<Pair<String, Long?>, TakenOut>()

    init {
        viewModelScope.launch {
            now.collect { now ->
                val new = now.shelved.filter { it.notedAtMillis != null && !it.wasThere && told.add(it.itemKey) }
                if (new.any { it.notedAtMillis!! >= startedAtMillis }) found.trySend(Unit)
            }
        }
    }

    // --- the live picture ------------------------------------------------------------------------------------------

    /** Takes one frame at a time: the next one only once this has returned. */
    suspend fun onFrame(text: OcrFrame, onScreen: OnScreen, picture: LivePicture? = null) {
        if (!state.value.isReading) return
        val at = clock()
        if (at - lastFrameAt >= ShelfSightings.AWAY_MILLIS) startAgain(at)
        lastFrameAt = at
        val look = live.read(text, onScreen)
        if (!isReading(look)) return
        if (look.visible.isNotEmpty()) readSomething(at) else hintAt(at)
        noteLabels(look, at)
        if (picture != null) live.lookForBarcodes(look, picture, onScreen, at) { seen, named ->
            if (!isReading(look)) return@lookForBarcodes
            val labels = look.visible.map { old -> named?.find { it.box == old.box && it.priceCents == old.priceCents } ?: old }
            noteBarcodes(seen, labels, at, needed = SURE)
        }
    }

    private fun isReading(look: LiveShelf.Look) = live.isCurrent(look) && state.value.isReading

    private fun startAgain(at: Long) {
        live.startAgain()
        timesRead.clear()
        lastReadAt = at
        hint(ShelvesHint.MOVE_CLOSER, at)
    }

    private fun readSomething(at: Long) {
        lastReadAt = at
        hint(null, at)
    }

    private fun hintAt(at: Long) {
        val waited = at - lastReadAt
        if (waited >= GLANCE_MILLIS) hint(if (waited >= PATIENCE_MILLIS) ShelvesHint.TRY_PHOTO else ShelvesHint.MOVE_CLOSER, at)
    }

    private fun hint(hint: ShelvesHint?, at: Long) {
        if (photoFailedAt.let { it == null || at - it >= PATIENCE_MILLIS }) passing.update { it.copy(hint = hint) }
    }

    private suspend fun noteLabels(look: LiveShelf.Look, at: Long) {
        fromCamera {
            for ((before, name) in look.renamed) if (renamed.add(before to name)) rename(before, name)
            val seen = look.visible.toNotes()
            // The user may have gone to another aisle in the meantime.
            if (!isReading(look)) return@fromCamera
            sightings.rename(look.renamed)
            sightings.saw(seen, at)
            sightings.write(at)
        }
    }

    private suspend fun List<ShelfTag>.toNotes(at: ShelvesNow = now.value): List<SeenProduct> {
        val hasCard = trip.value?.store?.hasCard == true
        return mapNotNull { label -> label.seen(hasCard)?.let { product -> nameFor(product.name, at)?.let { product.copy(name = it) } } }
    }

    private suspend fun nameFor(name: String, at: ShelvesNow = now.value): String? = withContext(worker) { at.nameFor(name, spellings) }

    /** For a label that got a better name after it was added under another. */
    private suspend fun rename(before: String, name: String) {
        val product = now.value.newHere(before) ?: return
        told += itemKey(name)
        storeMap.correctNameIn(storeId() ?: return, product.itemKey, product.aisle?.id, walk.value.sinceMillis, name)
    }

    /** What could not be stored is shown as not added, and tried again when the user says so. */
    private suspend fun fromCamera(write: suspend () -> Unit) {
        if (!isStored(write)) passing.update { it.copy(isFull = true) }
    }

    // --- barcodes --------------------------------------------------------------------------------------------------

    /** The barcode of a label belongs to what the label says. Any other stands for a product by itself. */
    private suspend fun noteBarcodes(seen: List<SeenBarcode>, labels: List<ShelfTag>, at: Long, needed: Int) {
        val labelOf = withContext(worker) { barcodesOn(labels, seen) }.entries.associate { (label, barcode) -> barcode to label }
        val codes = seen.mapNotNull { barcode -> ShelfWalk.codeOf(barcode.digits)?.let { it to barcode } }
        for ((code, _) in codes) barcodesInView[code] = at
        if (isStillBehind(codes.map { it.first }, at)) return
        for ((code, barcode) in codes) {
            val times = (timesRead[code] ?: 0) + 1
            timesRead[code] = times
            if (times < needed) continue
            readSomething(at)
            fromCamera { noteBarcode(barcode.digits, code, labelOf[barcode], at) }
        }
    }

    private suspend fun noteBarcode(digits: String, code: String, label: ShelfTag?, at: Long) {
        val listed = live.listed(digits)
        val name = walk.value.barcodes[code] ?: listed?.name
        val onLabel = label?.name?.takeIf { it.isNotBlank() }
        when {
            name == null -> if (onLabel == null) addUnnamed(digits, code) else change { walk ->
                walk.copy(unnamed = walk.unnamed.filterNot { it.code == code && it.aisleId == now.value.here })
            }
            onLabel != null && (listed == null || label.isOf(listed)) -> makeOne(onLabel, name)
            // The user may have gone to another aisle in the meantime.
            else -> nameFor(name)?.takeUnless { isStillBehind(listOf(code), at) }?.let { sightings.writeNow(SeenProduct(it, null), at) }
        }
    }

    /** A product goes by the name on its label, unless it was added by its barcode before. */
    private suspend fun makeOne(onLabel: String, listed: String) {
        if (itemKey(onLabel) == itemKey(listed)) return
        val byBarcode = now.value.newHere(listed)
        if (byBarcode != null && now.value.newHere(onLabel) == null) {
            change { it.copy(names = it.names + (itemKey(onLabel) to byBarcode.name)) }
        } else {
            change { it.copy(names = it.names + (itemKey(listed) to onLabel)) }
            if (byBarcode != null) rename(listed, onLabel)
        }
    }

    private fun addUnnamed(digits: String, code: String, here: Long? = now.value.here) {
        if (code in walk.value.dropped || walk.value.unnamed.any { it.code == code && it.aisleId == here }) return
        change { it.copy(unnamed = it.unnamed + ShelfWalk.Unnamed(digits, here, timeOfDay())) }
        found.trySend(Unit)
    }

    /** Whether the phone still points at the aisle before, by the barcodes or the labels in view. Then none of [codes] counts. */
    private fun isStillBehind(codes: List<String>, at: Long): Boolean {
        behind.values.removeAll { at - it >= ShelfSightings.AWAY_MILLIS }
        for (code in codes) if (code in behind) behind[code] = at
        return behind.isNotEmpty() || sightings.isBehind(at)
    }

    /** The user goes to another aisle. Until they get there, the phone may still point at the one before. */
    private fun leave(from: Long?, to: Long?) {
        val at = clock()
        val since = walk.value.aisleSinceMillis
        live.startAgain()
        behind.clear()
        if (from == null) {
            sightings.reset()
        } else {
            sightings.leaveAisle(at)
            behind += barcodesInView.filterValues { at - it < ShelfSightings.AWAY_MILLIS }
            if (photoIsFrom == null) photoIsFrom = picker.left(from, to)
        }
        moveUnsure(from, to)
        timesRead.clear()
        val added = now.value.shelved.count { it.aisle?.id == from && !it.wasThere && it.notedAtMillis.let { at -> at != null && at >= since } }
        // "Next aisle" says clearly that the user walked on.
        val isPicked = picker.state.value.isOpen && from != null && to != null && added > 0
        change {
            it.copy(aisleSinceMillis = timeOfDay(), question = if (isPicked) ShelfWalk.Together(from!!, to!!, added, since) else null)
        }
    }

    /**
     * Barcodes without a name have to go the same way as the products that wait for an answer. When the aisle was forgotten before
     * there was one, nobody can tell any more.
     */
    private fun moveUnsure(from: Long?, to: Long?) {
        val since = aisleNow.unsureSinceMillis ?: return
        val isKnown = from != null && to == picker.state.value.question?.id
        change { it.moved(from, to.takeIf { isKnown }, since) }
    }

    override fun moveTogether(isYes: Boolean) = save {
        val question = walk.value.question ?: return@save
        if (isYes) storeMap.moveToAisle(question.from, question.to, question.sinceMillis)
        change { walk -> (if (isYes) walk.moved(question.from, question.to, question.sinceMillis) else walk).copy(question = null) }
    }

    // --- one photo -------------------------------------------------------------------------------------------------

    fun takingPhoto() {
        photoFailedAt = null
        passing.update { it.copy(isTakingPhoto = true) }
    }

    fun photoNotTaken() {
        photoFailedAt = clock()
        passing.update { it.copy(isTakingPhoto = false, hint = ShelvesHint.PHOTO_FAILED) }
    }

    fun photoTaken(image: ImageBitmap) {
        finishSightings()
        photoIsFrom = null
        passing.update { it.copy(isTakingPhoto = false, photo = image) }
    }

    /** Can be started again for the same photo when it was cut off. */
    suspend fun readPhoto(picture: KeptPicture? = null, text: PhotoText) {
        val taken = passing.value.photo ?: return
        val read = live.readPhoto(picture, text)
        if (passing.value.photo !== taken) return
        val at = clock()
        val labels = read?.tags?.sure.orEmpty().filter { it.name.isNotBlank() }
        val barcodes = read?.barcodes.orEmpty()
        val seen = labels.toNotes()
        val left = photoIsFrom
        if (left != null) {
            fromCamera { addWhereItWas(left.id, labels, read?.tags?.all.orEmpty(), barcodes) }
        } else {
            behind.clear()
            fromCamera {
                sightings.saw(seen, at, isWhole = true)
                sightings.write(at, isLast = true)
            }
            noteBarcodes(barcodes, read?.tags?.all.orEmpty(), at, needed = 1)
        }
        val hasRead = labels.isNotEmpty() || barcodes.any { ShelfWalk.codeOf(it.digits) != null }
        startAgain(at)
        photoFailedAt = if (hasRead) null else at
        passing.update { it.copy(photo = null, hint = if (hasRead) null else ShelvesHint.NOTHING_IN_PHOTO) }
    }

    private suspend fun addWhereItWas(aisleId: Long?, labels: List<ShelfTag>, all: List<ShelfTag>, barcodes: List<SeenBarcode>) {
        val there = now.value.whereAisleIs(aisleId)
        for (product in labels.toNotes(there)) aisleNow.addSeenBefore(product, aisleId, timeOfDay())
        val onLabels = withContext(worker) { barcodesOn(all, barcodes) }.filterKeys { it.name.isNotBlank() }.values
        for (barcode in barcodes) {
            val code = ShelfWalk.codeOf(barcode.digits)
            if (code == null || barcode in onLabels) continue
            val name = walk.value.barcodes[code] ?: live.listed(barcode.digits)?.name
            if (name == null) addUnnamed(barcode.digits, code, aisleId)
            else nameFor(name, there)?.let { aisleNow.addSeenBefore(SeenProduct(it, null), aisleId, timeOfDay()) }
        }
    }

    // --- coming and going ------------------------------------------------------------------------------------------

    fun onShown() = passing.update { it.copy(isTakingPhoto = false) }
    fun onHidden() = finishSightings()

    private fun finishSightings() {
        val at = clock()
        viewModelScope.launch { withContext(NonCancellable) { fromCamera { sightings.write(at, isLast = true) } } }
    }

    // --- what the user does ----------------------------------------------------------------------------------------

    override fun nameShop(name: String) = save { if (name.isNotBlank() && shopping.stores.first().isEmpty()) shopping.addStore(name) }

    override fun open(sheet: ShelvesSheet?) = change { it.copy(sheet = sheet) }
    override fun typeOnly(isTypingOnly: Boolean) = change { it.copy(isTypingOnly = isTypingOnly) }

    /** Taken at their word, so nothing that only looks like it stands in the way. */
    override fun type(name: String) {
        val typed = name.trim()
        val key = itemKey(typed)
        if (key.isEmpty()) return
        save {
            val here = now.value.here
            aisleNow.addAtShelf(SeenProduct(typed, null))
            change { walk ->
                walk.copy(
                    sheet = ShelvesSheet.Type(typed),
                    takenBack = walk.takenBack.filterNot { it.itemKey == key && it.aisleId == here },
                    names = walk.names - key,
                )
            }
        }
    }

    override fun changeName(sheet: ShelvesSheet.ChangeName, name: String) {
        val right = name.trim()
        if (itemKey(right).isEmpty()) return
        save {
            val product = now.value.shelved.find { it.itemKey == sheet.itemKey && it.aisle?.id == sheet.aisleId }
            if (product != null && right != product.name) {
                told += itemKey(right)
                storeMap.correctNameIn(
                    storeId() ?: return@save, sheet.itemKey, sheet.aisleId, if (product.wasThere) 0 else walk.value.sinceMillis, right,
                )
                change { it.copy(names = it.names - itemKey(right) + (sheet.itemKey to right)) }
            }
            open(null)
        }
    }

    override fun nameBarcode(digits: String, name: String) {
        if (itemKey(name).isEmpty()) return
        save {
            giveName(digits, name.trim())
            open(null)
        }
    }

    /** It goes to where the barcode was seen, wherever the user is by now. */
    private suspend fun giveName(digits: String, name: String) {
        val code = ShelfWalk.codeOf(digits) ?: return
        for (one in walk.value.unnamed.filter { it.code == code }) {
            aisleNow.addSeenBefore(SeenProduct(name, null), one.aisleId, one.atMillis)
            change { it.copy(unnamed = it.unnamed - one) }
        }
        change { it.copy(barcodes = it.barcodes + (code to name)) }
    }

    override fun lookUp(digits: String) {
        val code = ShelfWalk.codeOf(digits) ?: return
        if (passing.value.lookUps.values.any { it.isRunning }) return
        fun show(lookUp: LookUp) = passing.update { it.copy(lookUps = it.lookUps + (code to lookUp)) }
        show(LookUp(isRunning = true))
        save {
            var after = LookUp()
            try {
                after = when (val result = products.lookup(digits)) {
                    is ProductResult.Found -> {
                        val name = listedProduct(result.facts)?.name
                        if (name != null) giveName(digits, name)
                        LookUp(isNotListed = name == null)
                    }
                    is ProductResult.Failed -> LookUp(failure = result.reason)
                    ProductResult.NotFound, ProductResult.PackedInShop -> LookUp(isNotListed = true)
                }
            } finally {
                show(after)
            }
        }
    }

    override fun takeBack(find: Find) = when (find) {
        is Find.Unnamed -> change { walk ->
            walk.copy(
                unnamed = walk.unnamed.filterNot { it.digits == find.digits && it.aisleId == find.aisleId },
                dropped = walk.dropped + listOfNotNull(ShelfWalk.codeOf(find.digits)),
            )
        }
        is Find.Product -> save {
            val store = storeId() ?: return@save
            val aisle = if (find.isWaiting) now.value.here else find.aisleId
            val back = ShelfWalk.TakenBack(find.itemKey, find.name, aisle, find.atMillis)
            // First, or the camera could add it again in between.
            change { it.copy(takenBack = it.takenBack + back) }
            var isDone = false
            try {
                val taken = storeMap.takeBack(store, find.itemKey, find.aisleId, walk.value.sinceMillis)
                if (taken != null && !find.isWaiting) takenOut[find.itemKey to aisle] = taken
                isDone = true
            } finally {
                if (!isDone) change { it.copy(takenBack = it.takenBack - back) }
            }
        }
    }

    override fun putBack(find: Find.Product) = save {
        val taken = takenOut[find.itemKey to find.aisleId]
        if (taken != null) storeMap.putBack(taken)
        else aisleNow.addSeenBefore(SeenProduct(find.name, null), find.aisleId, find.atMillis)
        takenOut -= find.itemKey to find.aisleId
        // The list is told a moment later, and the product must not be missing from it until then.
        withTimeoutOrNull(MOMENT_MILLIS) { now.first { now -> now.shelved.any { it.itemKey == find.itemKey && it.notedAtMillis != null } } }
        change { walk -> walk.copy(takenBack = walk.takenBack.filterNot { it.itemKey == find.itemKey && it.aisleId == find.aisleId }) }
    }

    override fun tryAgain() = passing.update { it.copy(isFull = false) }
    override fun notSavedSeen() = passing.update { it.copy(isNotSaved = false) }
    private fun notSaved() = passing.update { it.copy(isNotSaved = true) }

    private fun save(write: suspend () -> Unit) {
        viewModelScope.launch { withContext(NonCancellable) { if (!isStored(write)) notSaved() } }
    }

    private suspend fun storeId(): Long? = shopping.activeTrip.first()?.store?.id

    // --- keeping the walk ------------------------------------------------------------------------------------------

    private fun change(how: (ShelfWalk) -> ShelfWalk) {
        walk.update(how)
        saved[WALK] = Json.encodeToString(walk.value)
    }

    private fun restoredWalk(): ShelfWalk {
        val before = saved.get<String>(WALK)?.let { runCatching { Json.decodeFromString<ShelfWalk>(it) }.getOrNull() }
        return before ?: ShelfWalk(timeOfDay()).also { saved[WALK] = Json.encodeToString(it) }
    }

    private companion object {
        const val WALK = "walk"

        /** A barcode is misread now and then with a check digit that is right. */
        const val SURE = 2
        const val PATIENCE_MILLIS = 6_000L
        const val MOMENT_MILLIS = 1_000L

        /** Labels drop out for a moment all the time. */
        const val GLANCE_MILLIS = 1_500L
    }
}
