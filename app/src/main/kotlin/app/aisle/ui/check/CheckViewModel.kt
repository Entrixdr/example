package app.aisle.ui.check

import android.database.sqlite.SQLiteException
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aisle.core.OcrFrame
import app.aisle.core.diet.DietChecker
import app.aisle.core.diet.DietProfile
import app.aisle.core.diet.FactsSource
import app.aisle.core.diet.LabelText
import app.aisle.core.diet.ProductFacts
import app.aisle.core.diet.SwapRanker
import app.aisle.core.diet.Verdict
import app.aisle.core.quality.HealthGrade
import app.aisle.core.quality.ProcessingLevel
import app.aisle.core.quality.ProductRanker
import app.aisle.core.quality.ProductRater
import app.aisle.core.quality.ProductRating
import app.aisle.core.quality.RankBy
import app.aisle.core.quality.RatedProduct
import app.aisle.data.Barcode
import app.aisle.data.CheckedProduct
import app.aisle.data.CompareRepository
import app.aisle.data.FailReason
import app.aisle.data.ListItem
import app.aisle.data.ProductRepository
import app.aisle.data.ProductResult
import app.aisle.data.SeenProduct
import app.aisle.data.SettingsRepository
import app.aisle.data.ShoppingRepository
import app.aisle.data.StoreMapRepository
import app.aisle.data.keyOf
import app.aisle.data.line
import app.aisle.data.putBack
import app.aisle.data.takeOneBack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.IdentityHashMap

/** [barcode] is looked up straight away, in place of the camera. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class CheckViewModel(
    barcode: String?,
    private val products: ProductRepository,
    private val compare: CompareRepository,
    private val shopping: ShoppingRepository,
    private val storeMap: StoreMapRepository,
    settings: SettingsRepository,
    private val saved: SavedStateHandle,
    private val clock: () -> Long = System::currentTimeMillis,
    private val uptime: () -> Long = SystemClock::uptimeMillis,
) : ViewModel() {
    /** What is open. Kept when the phone closes the app in the background. */
    @Serializable
    private data class Open(
        val places: List<Place>,
        val isTyping: Boolean = false,
        val naming: Naming? = null,
        val sortBy: RankBy = RankBy.HEALTHIEST,
    ) {
        val here: Place get() = places.last()
    }

    private data class Passing(
        val trouble: Trouble? = null,
        val isReading: Boolean = false,
        val labelProblem: LabelProblem? = null,
        val notice: CheckNotice? = null,
    )

    private class Checked(val profile: DietProfile, val products: List<Pair<CheckedProduct, RatedProduct>>) {
        /** What was read from a packet, for products with a barcode. */
        val photographed: List<ProductFacts> = products.map { it.first.facts }.filter { it.source == FactsSource.LABEL_PHOTO && it.barcode != null }

        /** The barcodes whose own page does not say that nothing was found. */
        val doubted: List<String> = products.filter { (_, own) -> (own.diet?.overall ?: Verdict.NOTHING_FOUND) != Verdict.NOTHING_FOUND }.mapNotNull { it.first.facts.barcode }

        operator fun get(id: Long): Pair<CheckedProduct, RatedProduct>? = products.find { it.first.id == id }
    }

    private data class SwapsWanted(val product: RatedProduct, val profile: DietProfile, val photographed: List<ProductFacts>)

    private class SwapsFor(val facts: ProductFacts, val profile: DietProfile, val photographed: List<ProductFacts>, val swaps: Swaps)

    /** What is in the barcode field. Not part of [state]: a text field drops digits when its text arrives a moment late. */
    var typed: String by mutableStateOf(saved.get<String>(TYPED).orEmpty())
        private set
    var typedProblem: String? by mutableStateOf(null)
        private set

    private val open = MutableStateFlow(
        saved.get<String>(OPEN)?.let { Json.decodeFromString<Open>(it) }
            ?: Open(listOf(if (barcode == null) Place.Scan else Place.Lookup(barcode, isInHand = false))),
    )
    private val passing = MutableStateFlow(Passing())
    private val gate = BarcodeGate(uptime)
    private val writes = Mutex()
    private val added = HashSet<Long>()
    private var lookup: Job? = null
    private var labelReading: Job? = null
    private var lastAddAt = Long.MIN_VALUE / 2
    private var ratings: Map<ProductFacts, ProductRating> = emptyMap()
    private var lastSwaps: SwapsFor? = null

    private val checked: StateFlow<Checked?> =
        combine(compare.checked, settings.settings.map { it.profile }.distinctUntilChanged()) { products, profile ->
            ratings = products.associate { it.facts to (ratings[it.facts] ?: ProductRater.rate(it.facts)) }
            Checked(profile, products.map { it to rated(it.facts, profile, ratings.getValue(it.facts)) })
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val swaps: Flow<SwapsFor?> = combine(open, checked.filterNotNull()) { open, checked ->
        (open.here as? Place.Product)?.let { checked[it.id] }?.let { SwapsWanted(it.second, checked.profile, checked.photographed) }
    }.distinctUntilChanged().transformLatest { current ->
        if (current == null) return@transformLatest emit(null)
        val (product, profile, photographed) = current
        val known = lastSwaps?.takeIf { it.facts == product.facts && it.profile == profile && it.photographed == photographed }
        if (known != null) return@transformLatest emit(known)
        fun swapsFor(swaps: Swaps) = SwapsFor(product.facts, profile, photographed, swaps)
        if (!product.givesReasonToSwap) return@transformLatest emit(swapsFor(Swaps.NotNeeded))
        emit(swapsFor(Swaps.Looking))
        // What was read from the packet itself is worth more than what is listed.
        fun asPhotographed(listed: ProductFacts) = photographed.find { isSameBarcode(it.barcode, listed.barcode) }?.let(listed::withIngredientsOf) ?: listed
        val alike = products.swapCandidates(product.facts) { SwapRanker.rank(profile, product.facts, listOf(asPhotographed(it))).isNotEmpty() }
        val better = SwapRanker.rank(profile, product.facts, alike.map(::asPhotographed), MOST_SWAPS)
        emit(swapsFor(Swaps.Found(better.map { rated(it, profile) })).also { lastSwaps = it })
    }.flowOn(Dispatchers.Default)

    val state: StateFlow<CheckState> = combine(
        open, passing, checked.filterNotNull(), swaps, shopping.activeTrip.map { it?.items.orEmpty() },
    ) { open, passing, checked, swaps, items ->
        CheckState(view(open, passing, checked, swaps, items), hasBack = open.places.size > 1, passing.notice)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CheckState())

    init {
        (open.value.here as? Place.Lookup)?.let(::lookUp)
        viewModelScope.launch { leaveWhatIsGone() }
    }

    private fun view(open: Open, passing: Passing, checked: Checked, swaps: SwapsFor?, items: List<ListItem>): CheckView =
        when (val here = open.here) {
            Place.Scan -> CheckView.Scan(checked.products.size, open.isTyping)
            is Place.Lookup -> passing.trouble?.let { CheckView.NoResult(here.barcode, it) } ?: CheckView.LookingUp(here.barcode)
            is Place.Label -> CheckView.Label(
                here.productId?.let { checked[it] }?.second?.facts?.takeIf { it.isAlsoListed }?.title, passing.isReading, passing.labelProblem,
            )
            Place.Compare -> comparison(checked, open.sortBy)
            is Place.Product -> checked[here.id]?.let { (entry, product) ->
                CheckView.Result(
                    id = here.id,
                    product = product,
                    diet = product.diet?.inWords(),
                    swaps = swaps?.takeIf { it.facts == product.facts && it.profile == checked.profile && it.photographed == checked.photographed }?.swaps?.without(checked.doubted)
                        ?: if (product.givesReasonToSwap) Swaps.Looking else Swaps.NotNeeded,
                    source = sourceOf(product.facts, entry.asOfMillis, clock()),
                    listed = items.sameAs(product.facts),
                    others = checked.products.size - 1,
                    naming = open.naming,
                )
            } ?: CheckView.Loading
        }

    private fun comparison(checked: Checked, by: RankBy): CheckView.Compare {
        // Two photos of one label are equal but not the same.
        val ids = IdentityHashMap<RatedProduct, Long>()
        for ((entry, product) in checked.products) ids[product] = entry.id
        val best = ProductRanker.rank(checked.products.map { it.second }, by).map { ComparedProduct(ids.getValue(it), it) }
        fun part(vararg verdicts: Verdict?) = best.filter { it.product.diet?.overall in verdicts }
        return CheckView.Compare(
            by, part(null, Verdict.NOTHING_FOUND), part(Verdict.UNKNOWN), part(Verdict.MAY_CONTAIN), part(Verdict.CONFLICT),
        )
    }

    /** Finishing the trip, or removing a product, empties places the user could still go back to. */
    private suspend fun leaveWhatIsGone() {
        val seen = HashSet<Long>()
        checked.filterNotNull().collect { checked ->
            val ids = checked.products.map { it.first.id }.toSet()
            // One that was only just added may not have arrived here yet.
            fun isThere(id: Long) = id in ids || id in added && id !in seen
            fun isThere(place: Place) = when (place) {
                is Place.Product -> isThere(place.id)
                is Place.Label -> place.productId?.let(::isThere) ?: true
                Place.Scan, is Place.Lookup, Place.Compare -> true
            }
            if (!open.value.places.all(::isThere)) go { places -> places.filter(::isThere) }
            seen += ids
        }
    }

    /** Whether one of the barcodes in view counts, so that the phone can buzz. */
    fun see(barcodes: List<String>): Boolean {
        if (open.value.here != Place.Scan || open.value.isTyping) return false
        val barcode = gate.see(barcodes) ?: return false
        goTo(Place.Lookup(barcode, isInHand = true))
        return true
    }

    fun openTyping() = setOpen { it.copy(isTyping = true) }

    fun closeTyping() = setOpen { it.copy(isTyping = false) }

    fun type(text: String) {
        changeTyped(text.filter { it in '0'..'9' }.take(MOST_DIGITS))
        // Shorter ones may just not be finished.
        typedProblem = if (typed.length >= USUAL_DIGITS) problemWithBarcode(typed) else null
    }

    fun lookUpTyped() {
        typedProblem = problemWithBarcode(typed)
        if (typedProblem != null) return
        val barcode = typed
        changeTyped("")
        closeTyping()
        gate.show(barcode)
        goTo(Place.Lookup(barcode, isInHand = true))
    }

    fun openSwap(barcode: String) = goTo(Place.Lookup(barcode, isInHand = false))

    fun tryAgain() {
        (open.value.here as? Place.Lookup)?.let(::lookUp)
    }

    private fun lookUp(place: Place.Lookup) {
        lookup?.cancel()
        passing.update { it.copy(trouble = null) }
        lookup = launch({ it.copy(trouble = Trouble.PHONE_FULL) }) {
            val result = products.lookup(place.barcode)
            val photographed = compare.checked.first().find { it.facts.source == FactsSource.LABEL_PHOTO && isSameBarcode(it.facts.barcode, place.barcode) }
            val id = when (result) {
                is ProductResult.Found -> {
                    // What was read from the packet itself is worth more than what is listed.
                    val facts = photographed?.let { result.facts.withIngredientsOf(it.facts) } ?: result.facts
                    if (place.isInHand) storeMap.scanned(SeenProduct(facts.name, null))
                    add(facts, result.fetchedAtMillis)
                }
                else -> photographed?.id
            }
            if (id == null) {
                passing.update { it.copy(trouble = result.trouble()) }
            } else {
                go { places -> places.dropLastWhile { it is Place.Lookup } + Place.Product(id) }
            }
        }
    }

    private suspend fun add(facts: ProductFacts, asOfMillis: Long): Long = compare.add(facts, asOfMillis).also { added += it }

    fun photographLabel() {
        val label = when (val here = open.value.here) {
            is Place.Product -> Place.Label(productId = here.id)
            // The number of something packed in the shop belongs to that one pack.
            is Place.Lookup -> Place.Label(here.barcode.takeIf { passing.value.trouble != Trouble.PACKED_IN_SHOP })
            else -> Place.Label()
        }
        closeTyping()
        goTo(label)
    }

    fun readLabel(read: suspend () -> OcrFrame) {
        val place = open.value.here as? Place.Label ?: return
        if (passing.value.isReading) return
        passing.update { it.copy(isReading = true, labelProblem = null) }
        labelReading = launch({ it.copy(isReading = false, notice = CheckNotice.NotSaved) }) {
            val label = try {
                val frame = read()
                withContext(Dispatchers.Default) { LabelText.toFacts(frame) }
            } catch (e: Exception) {
                // Turning the phone closes the camera, which cancels the reading but not this, and the page stays.
                currentCoroutineContext().ensureActive()
                Log.w("Aisle", "The label could not be photographed", e)
                passing.update { it.copy(isReading = false, labelProblem = LabelProblem.NO_PICTURE) }
                return@launch
            }
            if (label == null) {
                passing.update { it.copy(isReading = false, labelProblem = LabelProblem.NO_LIST) }
                return@launch
            }
            val id = keep(label, place)
            val replaced = place.productId?.takeIf { it != id }
            go { places -> places.dropLastWhile { it is Place.Label || it is Place.Lookup || it == Place.Product(place.productId ?: id) } + Place.Product(id) }
            if (replaced != null) write { compare.remove(replaced) }
        }
    }

    /** Returns the id of what was read, which takes the place of what it was read for. */
    private suspend fun keep(label: ProductFacts, place: Place.Label): Long {
        val before = place.productId?.let { id -> compare.checked.first().find { it.id == id } }
            ?: return add(label.copy(name = "", barcode = place.barcode), clock())
        return add(before.facts.withIngredientsOf(label), if (before.facts.isAlsoListed) before.asOfMillis else clock())
    }

    fun openCompare() = goTo(Place.Compare)

    fun openProduct(id: Long) = goTo(Place.Product(id))

    fun sortBy(by: RankBy) = setOpen { it.copy(sortBy = by) }

    fun scanAnother() = go { places -> places.take(places.indexOf(Place.Scan) + 1).ifEmpty { places + Place.Scan } }

    fun back() = go { places -> places.dropLast(1).ifEmpty { places } }

    fun openNaming() = setOpen { it.copy(naming = Naming.NOTHING_ELSE) }

    fun closeNaming() = setOpen { it.copy(naming = null) }

    fun rename(name: String) {
        val (entry, product) = shown() ?: return
        val next = open.value.naming
        closeNaming()
        if (name.isBlank()) return
        val named = product.facts.copy(name = name.trim())
        write {
            compare.rename(entry.id, named.name)
            if (product.facts.name.isBlank()) storeMap.scanned(SeenProduct(named.name, null))
        }
        when (next) {
            Naming.ADD_TO_TROLLEY -> putInTrolley(named)
            Naming.ADD_TO_LIST -> putOnList(named)
            Naming.NOTHING_ELSE, null -> Unit
        }
    }

    fun addToTrolley() = addOnce(Naming.ADD_TO_TROLLEY, ::putInTrolley)

    fun addToList() = addOnce(Naming.ADD_TO_LIST, ::putOnList)

    /** The button changes under the thumb, so the second tap of a double tap would add another one. */
    private fun addOnce(needsName: Naming, add: (ProductFacts) -> Unit) {
        val facts = shown()?.second?.facts ?: return
        if (facts.name.isBlank()) return setOpen { it.copy(naming = needsName) }
        if (uptime() - lastAddAt < DOUBLE_TAP_MILLIS) return
        lastAddAt = uptime()
        add(facts)
    }

    private fun putInTrolley(facts: ProductFacts) = change(facts) { listed ->
        when {
            listed == null -> {
                val id = shopping.atOnce { shopping.addItem(facts.name, barcode = facts.barcode).also { shopping.tick(it, null) } }
                CheckNotice.Added("In the trolley", UndoAdd.Remove(id))
            }
            listed.pickedAtMillis == null -> {
                shopping.tick(listed.id, null)
                CheckNotice.Added("In the trolley, and ticked off your list", UndoAdd.PutBack(listed.id, listed.quantity))
            }
            else -> addAnother(listed, "in the trolley")
        }
    }

    private fun putOnList(facts: ProductFacts) = change(facts) { listed ->
        if (listed == null || listed.pickedAtMillis != null) {
            CheckNotice.Added("On your list", UndoAdd.Remove(shopping.addItem(facts.name, barcode = facts.barcode)))
        } else {
            addAnother(listed, "on your list")
        }
    }

    private suspend fun addAnother(listed: ListItem, where: String): CheckNotice {
        shopping.updateItem(listed.id, listed.name, listed.quantity + 1)
        return CheckNotice.Added("${listed.quantity + 1} $where", UndoAdd.OneLess(listed.id))
    }

    private fun change(facts: ProductFacts, change: suspend (ListItem?) -> CheckNotice) = write {
        val trip = shopping.activeTrip.first()
        val notice = if (trip == null) CheckNotice.NoShop else change(trip.items.sameAs(facts))
        passing.update { it.copy(notice = notice) }
    }

    fun remove(id: Long) = write { forget { it.id == id } }

    fun clear() {
        go { places -> places.filter { it == Place.Scan }.ifEmpty { listOf(Place.Scan) } }
        write { forget { true } }
    }

    private suspend fun forget(which: (CheckedProduct) -> Boolean) {
        val gone = compare.checked.first().filter(which)
        for (product in gone) compare.remove(product.id)
        if (gone.isNotEmpty()) passing.update { it.copy(notice = CheckNotice.Removed(gone)) }
    }

    fun undo() {
        val notice = passing.value.notice ?: return
        noticeSeen()
        write {
            when (notice) {
                is CheckNotice.Removed -> compare.restore(notice.products)
                is CheckNotice.Added -> when (val undo = notice.undo) {
                    is UndoAdd.Remove -> shopping.line(undo.itemId)?.let { shopping.takeOneBack(it) }
                    is UndoAdd.PutBack -> shopping.line(undo.itemId)?.let { shopping.putBack(it, undo.packs) }
                    // The list may have changed since.
                    is UndoAdd.OneLess -> shopping.line(undo.itemId)?.takeIf { it.quantity > 1 }?.let { shopping.takeOneBack(it) }
                }
                CheckNotice.NoShop, CheckNotice.NotSaved -> Unit
            }
        }
    }

    fun noticeSeen() = passing.update { it.copy(notice = null) }

    private fun shown(): Pair<CheckedProduct, RatedProduct>? =
        (open.value.here as? Place.Product)?.let { checked.value?.get(it.id) }

    private fun goTo(place: Place) = go { it + place }

    /** Whatever was going on at the place that is left is of no use any more. */
    private fun go(change: (List<Place>) -> List<Place>) {
        val before = open.value.here
        setOpen { it.copy(places = change(it.places).ifEmpty { listOf(Place.Scan) }, naming = null) }
        val here = open.value.here
        if (here == before) return
        // It would cover the buttons of a place it says nothing about.
        noticeSeen()
        if (before is Place.Lookup) lookup?.cancel()
        if (before is Place.Label) {
            labelReading?.cancel()
            passing.update { it.copy(isReading = false, labelProblem = null) }
        }
        // Coming back from the camera, the reason there is no result is still known.
        val isKnown = before is Place.Label && passing.value.trouble != null
        if (here is Place.Lookup && !isKnown) lookUp(here)
    }

    private fun changeTyped(digits: String) {
        typed = digits
        saved[TYPED] = digits
    }

    private fun setOpen(change: (Open) -> Open) {
        open.update(change)
        saved[OPEN] = Json.encodeToString(open.value)
    }

    /** One after the other, and to the end even when the user leaves the screen. */
    private fun write(change: suspend () -> Unit) {
        launch({ it.copy(notice = CheckNotice.NotSaved) }) { withContext(NonCancellable) { writes.withLock { change() } } }
    }

    /** What was checked is kept on the phone, and a full one must not close the app. */
    private fun launch(whenFull: (Passing) -> Passing, work: suspend () -> Unit): Job = viewModelScope.launch {
        try {
            work()
        } catch (e: SQLiteException) {
            Log.w("Aisle", "What was checked could not be saved", e)
            passing.update(whenFull)
        }
    }

    private companion object {
        const val OPEN = "open"
        const val TYPED = "typed"
        const val USUAL_DIGITS = 13
        const val MOST_SWAPS = 3
        const val DOUBLE_TAP_MILLIS = 500L
    }
}

private fun rated(facts: ProductFacts, profile: DietProfile, rating: ProductRating = ProductRater.rate(facts)) =
    RatedProduct(facts, rating, if (profile.isEmpty) null else DietChecker.check(profile, facts))

private val RatedProduct.givesReasonToSwap: Boolean
    get() = diet?.overall.let { it == Verdict.CONFLICT || it == Verdict.MAY_CONTAIN } ||
        rating.health.grade.let { it == HealthGrade.D || it == HealthGrade.E } ||
        rating.artificial.level == ProcessingLevel.HIGHLY_PROCESSED

/** Looking at a swap can bring newer facts than those it was offered for. */
private fun Swaps.without(doubted: List<String>): Swaps =
    if (this is Swaps.Found) Swaps.Found(products.filter { swap -> doubted.none { isSameBarcode(it, swap.facts.barcode) } }) else this

private fun ProductFacts.withIngredientsOf(label: ProductFacts) =
    copy(
        ingredientsText = label.ingredientsText, ingredientsLanguage = label.ingredientsLanguage,
        // The photo before may have caught the mark of the packet next to it.
        labelTags = (if (source == FactsSource.LABEL_PHOTO) labelTags - LabelText.MARKS else labelTags) + label.labelTags,
        source = FactsSource.LABEL_PHOTO,
    )

private fun ProductResult.trouble(): Trouble = when (this) {
    is ProductResult.Found, ProductResult.NotFound -> Trouble.NOT_LISTED
    ProductResult.PackedInShop -> Trouble.PACKED_IN_SHOP
    is ProductResult.Failed -> when (reason) {
        FailReason.OFFLINE -> Trouble.NO_SIGNAL
        FailReason.NO_ROOM -> Trouble.NO_ROOM
        FailReason.BUSY -> Trouble.BUSY
        FailReason.SERVER -> Trouble.SERVER
    }
}

private fun isSameBarcode(a: String?, b: String?): Boolean {
    if (a == null || b == null) return false
    return a == b || Barcode.readings(a).any { x -> Barcode.readings(b).any { it.cacheKey == x.cacheKey } }
}

/** The line for this product, the one still to get first. */
private fun List<ListItem>.sameAs(facts: ProductFacts): ListItem? =
    filter { isSameBarcode(it.barcode, facts.barcode) || facts.name.isNotBlank() && it.key == keyOf(facts.name) }
        .minByOrNull { if (it.pickedAtMillis == null) 0 else 1 }
