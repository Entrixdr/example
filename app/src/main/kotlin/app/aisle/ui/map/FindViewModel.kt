package app.aisle.ui.map

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aisle.core.map.Aisle
import app.aisle.core.map.EverSeen
import app.aisle.core.map.Found
import app.aisle.core.map.ProductSearch
import app.aisle.core.map.StoreMap
import app.aisle.data.AisleRepository
import app.aisle.data.SeenProduct
import app.aisle.data.ShoppingRepository
import app.aisle.data.StoreMapRepository
import app.aisle.data.isStored
import app.aisle.data.keyOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Finds products in the shop of the current trip. [map] is only there to light up the answers, so nothing waits for it. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class FindViewModel(
    private val shopping: ShoppingRepository,
    private val storeMap: StoreMapRepository,
    private val aisles: AisleRepository,
    map: Flow<StoreMap>,
    private val saved: SavedStateHandle,
    private val read: (EverSeen) -> ProductSearch = ::ProductSearch,
    private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    /** What is open. Kept when the phone closes the app in the background. */
    @Serializable
    private data class Open(
        val isOpen: Boolean = false,
        val aisle: Long? = null,
        /** All spellings of the product that was tapped. */
        val chosen: Set<String> = emptySet(),
        val isChosenOpen: Boolean = false,
        val adding: String? = null,
    )

    /** [search] is null when what was seen could not be read. */
    private class Index(val storeId: Long, val search: ProductSearch?)

    private class Overview(val shelves: Shelves, val aisles: List<AisleRow>, val sections: Map<String, String>)
    private class Opened(val open: Open, val aisle: InAisle?, val chosen: Chosen?)

    /** What is in the field. Not part of [state]: a text field drops letters when its text arrives a moment late. */
    var query: String by mutableStateOf(saved.get<String>(QUERY).orEmpty())
        private set

    /** True from the moment the keyboard is wanted until the field has it. Turning the phone does not bring it back. */
    var isKeyboardWanted: Boolean by mutableStateOf(false)
        private set

    private val typed = MutableStateFlow(query)
    private val open = MutableStateFlow(saved.get<String>(OPEN)?.let { Json.decodeFromString<Open>(it) } ?: Open())
    private val taken = MutableStateFlow(emptyList<Taken>())
    private val notSaved = MutableStateFlow(false)
    private val writes = Mutex()

    private val storeId: Flow<Long?> = shopping.activeTrip.map { it?.store?.id }.distinctUntilChanged()

    /** The last search, and what it was made of. Making one for a big shop takes a phone seconds, and someone who comes back has a customer waiting. */
    private var made: Pair<EverSeen, ProductSearch>? = null

    private fun searchIn(seen: EverSeen): ProductSearch? = made?.takeIf { it.first == seen }?.second
        ?: orNull("The search could not start") { read(seen) }?.also { made = seen to it }

    /** Null until it was read. Made as soon as the tab opens, so that the first letters have their answer. */
    private val index: Flow<Index?> = storeId.flatMapLatest { store ->
        if (store == null) return@flatMapLatest flowOf(null)
        storeMap.everSeen(store).mapLatest<EverSeen, Index?> { Index(store, searchIn(it)) }.onStart { emit(null) }
    }.flowOn(Dispatchers.Default).shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, replayExpirationMillis = 0), replay = 1)

    private val drawing: Flow<StoreMap> = map.onStart { emit(NOT_DRAWN) }.distinctUntilChanged()
    private val named: Flow<List<Aisle>> = storeId.flatMapLatest { if (it == null) flowOf(emptyList()) else aisles.aisles(it) }

    private val overview: Flow<Overview> = combine(index, drawing, named) { index, map, aisles ->
        val search = index?.search
        val shelves = when {
            index == null -> Shelves.READING
            search == null -> Shelves.FAILED
            search.isEmpty -> Shelves.EMPTY
            else -> Shelves.THERE
        }
        val holds = map.sections.groupBy({ it.aisle?.id }, { it.label })
        Overview(shelves, aisles.map { AisleRow(it, holds[it.id].orEmpty().distinct(), search?.productsIn?.get(it.id) ?: 0) }, map.sections.associate { it.id to it.label })
    }

    private val answered: Flow<Answered?> = combine(index, drawing, typed, ::Triple).mapLatest { (index, map, query) ->
        if (query.count { !it.isWhitespace() } < FEWEST_LETTERS) return@mapLatest null
        val search = index?.search ?: return@mapLatest null
        Answered(query.trim(), orNull("The search failed") { search.find(query, map, clock()) })
    }

    private val opened: Flow<Opened> = combine(index, drawing, named, open, taken) { index, map, aisles, open, taken ->
        val search = index?.search
        val aisle = aisles.find { it.id == open.aisle }
        val found = open.chosen.firstNotNullOfOrNull { search?.about(it, map, clock()) }
        Opened(
            open,
            aisle?.let { InAisle(it, grouped(search?.inAisle(it.id, map, clock()).orEmpty(), it, map)) },
            Chosen(found, taken, open.isChosenOpen).takeIf { found != null || taken.isNotEmpty() },
        )
    }

    /** In the order of the sections on the map, and last what it leaves out. */
    private fun grouped(products: List<Found>, aisle: Aisle, map: StoreMap): List<Pair<String?, List<Found>>> {
        val bySection = products.groupBy { it.placeIn(aisle).sectionId }
        val drawn = map.sections.mapNotNull { section -> bySection[section.id]?.let { section.label to it } }
        val rest = bySection.filterKeys { id -> map.sections.none { it.id == id } }.values.flatten()
        return drawn + if (rest.isEmpty()) emptyList() else listOf(null to rest)
    }

    val state: StateFlow<FindState> = combine(shopping.activeTrip, overview, answered, opened, notSaved) { trip, overview, answered, opened, isNotSaved ->
        val keys = opened.chosen?.found?.itemKeys.orEmpty()
        FindState(
            trip != null, opened.open.isOpen, overview.shelves, overview.aisles, opened.aisle, answered, opened.chosen,
            trip?.items.orEmpty().filter { it.key in keys }, opened.open.adding, overview.sections, clock(), isNotSaved,
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FindState(isOpen = open.value.isOpen))

    /** What was asked last is still there to go back to, and is replaced by the next letter typed. */
    fun open() {
        setOpen { Open(isOpen = true) }
        isKeyboardWanted = true
    }

    /** For the next customer. */
    fun openAnew() {
        ask("")
        open()
    }

    fun keyboardShown() {
        isKeyboardWanted = false
    }

    fun close() {
        ask("")
        isKeyboardWanted = false
        setOpen { it.copy(isOpen = false, aisle = null) }
    }

    fun clear() {
        ask("")
        setOpen { it.copy(aisle = null, chosen = emptySet()) }
    }

    /** A text field says once more what is in it when it goes away, which would bring back the last customer’s words. */
    fun type(text: String) {
        if (open.value.isOpen) ask(text)
    }

    private fun ask(text: String) {
        query = text
        typed.value = text
        saved[QUERY] = text
        if (text.isNotEmpty() && open.value.aisle != null) setOpen { it.copy(aisle = null) }
    }

    fun openAisle(id: Long?) = setOpen { it.copy(aisle = id) }

    fun choose(itemKeys: Set<String>) {
        taken.value = emptyList()
        isKeyboardWanted = false
        setOpen { Open(chosen = itemKeys, isChosenOpen = true) }
    }

    fun closeChosen() {
        taken.value = emptyList()
        setOpen { it.copy(isChosenOpen = false) }
    }

    fun takeOut(found: Found, aisle: Aisle?) = write { store ->
        storeMap.takeOut(store, found.itemKeys, aisle?.id)?.let { undo -> taken.update { it + Taken(found.name, aisle, undo) } }
    }

    fun putBack(what: Taken) = write {
        if (what !in taken.value) return@write
        storeMap.putBack(what.undo)
        taken.update { it - what }
    }

    fun rename(found: Found, name: String) = write { store ->
        if (name.isBlank()) return@write
        storeMap.correctName(store, found.itemKeys, name)
        // Until the search has caught up, the product goes by its old name.
        setOpen { it.copy(chosen = setOf(keyOf(name.trim())) + it.chosen) }
    }

    fun startAdding(name: String?) = setOpen { it.copy(adding = name) }

    fun addTo(name: String, aisleId: Long?) = write { if (name.isNotBlank()) put(name, aisleId) }

    fun addToNew(name: String, aisleName: String) = write { store ->
        if (name.isNotBlank() && aisleName.isNotBlank()) put(name, aisles.addAisle(store, aisleName))
    }

    /** The user says where it is, not where they are, so this does not go through the aisle they are in. */
    private suspend fun put(name: String, aisleId: Long?) {
        storeMap.addAtShelf(SeenProduct(name.trim(), null), aisleId)
        ask(name.trim())
        startAdding(null)
    }

    fun notSavedSeen() {
        notSaved.value = false
    }

    private fun setOpen(change: (Open) -> Open) {
        open.update(change)
        saved[OPEN] = Json.encodeToString(open.value)
    }

    /** One after the other, and to the end even when the user leaves the screen. */
    private fun write(change: suspend (storeId: Long) -> Unit) {
        viewModelScope.launch {
            withContext(NonCancellable) {
                writes.withLock {
                    val isStored = isStored { storeId.first()?.let { change(it) } }
                    if (!isStored) notSaved.value = true
                }
            }
        }
    }

    private companion object {
        const val QUERY = "query"
        const val OPEN = "find"
        const val FEWEST_LETTERS = 2
        val NOT_DRAWN = StoreMap(emptyList(), null, 0)
    }
}
