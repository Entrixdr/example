package app.aisle.ui.map

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aisle.core.map.Aisle
import app.aisle.data.AisleRepository
import app.aisle.data.ShoppingRepository
import app.aisle.data.isStored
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Immutable
internal data class AislesState(
    val aisles: List<Aisle>,
    val renaming: Renaming? = null,
    /** The last change could not be stored, which only happens when the phone has no space left. */
    val isNotSaved: Boolean = false,
)

/** [isTaken] when another aisle has the name that was given. */
@Immutable
internal data class Renaming(val id: Long, val isTaken: Boolean = false)

/** Everything the page can ask for. */
internal class AislesActions(
    val add: (name: String) -> Unit = {},
    /** Up is -1, down is 1. */
    val move: (id: Long, by: Int) -> Unit = { _, _ -> },
    val startRenaming: (id: Long?) -> Unit = {},
    val rename: (name: String) -> Unit = {},
    val remove: (id: Long) -> Unit = {},
    val notSavedSeen: () -> Unit = {},
)

/** The aisles of the shop that the current trip is in. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class AislesViewModel(shopping: ShoppingRepository, private val aisles: AisleRepository) : ViewModel() {
    private val storeId: Flow<Long?> = shopping.activeTrip.map { it?.store?.id }.distinctUntilChanged()
    private val named: Flow<List<Aisle>> = storeId.flatMapLatest { if (it == null) flowOf(emptyList()) else aisles.aisles(it) }
    private val renaming = MutableStateFlow<Renaming?>(null)
    private val notSaved = MutableStateFlow(false)
    private val writes = Mutex()

    /** Null before the first read. */
    val state: StateFlow<AislesState?> = combine(named, renaming, notSaved, ::AislesState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun add(name: String) = write { store -> if (name.isNotBlank()) aisles.addAisle(store, name) }

    /** Taken from what is stored and not from the screen, so that quick taps each move it on by one. */
    fun move(id: Long, by: Int) = write { store ->
        val ids = aisles.aisles(store).first().map { it.id }.toMutableList()
        val from = ids.indexOf(id)
        if (from < 0 || from + by !in ids.indices) return@write
        ids.add(from + by, ids.removeAt(from))
        aisles.arrangeAisles(ids)
    }

    fun startRenaming(id: Long?) {
        renaming.value = id?.let(::Renaming)
    }

    fun rename(name: String) = write {
        val id = renaming.value?.id ?: return@write
        if (name.isBlank()) return@write
        renaming.value = if (aisles.renameAisle(id, name)) null else Renaming(id, isTaken = true)
    }

    fun remove(id: Long) = write { aisles.removeAisle(id) }

    fun notSavedSeen() {
        notSaved.value = false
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
}
