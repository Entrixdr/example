package app.aisle.ui.aisles

import androidx.compose.runtime.Immutable
import app.aisle.aisles.AisleNow
import app.aisle.core.map.Aisle
import app.aisle.core.map.AisleNames
import app.aisle.data.AisleRepository
import app.aisle.data.ShoppingRepository
import app.aisle.data.isStored
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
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
import kotlinx.coroutines.withContext

@Immutable
data class AisleChoice(
    /** Null when the user has not said where they are, or does not want to. */
    val aisle: Aisle? = null,
    val aisles: List<Aisle> = emptyList(),
    /** Where someone who is done here goes. It may be a place that the shop does not have yet. */
    val next: String = AisleNames.after(emptyList(), null),
    /** The aisle the user has probably walked on to. */
    val question: Aisle? = null,
    /** Whether the aisles are on show, to pick one. */
    val isOpen: Boolean = false,
    /** Without a shop there is nothing to have aisles. */
    val hasShop: Boolean = false,
    /** False until the phone's storage has answered. */
    val isKnown: Boolean = false,
)

/** An aisle the user has left, with a null [id] for when it was not certain which one that was. */
class LeftAisle(val id: Long?)

interface AisleActions {
    fun open()
    fun close()
    fun choose(aisle: Aisle)

    /** A place by its name, which the shop may have already. */
    fun goTo(name: String)
    fun leaveOut()
    fun movedOn()
    fun stillHere()
}

/**
 * Which aisle the user is in, for the screens that note down what stands on shelves. [onNotSaved] is for a full phone.
 * [onLeaving] comes before another aisle is set because the user said so, and has the one they were in and the new one, null for
 * none.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AislePicker(
    private val scope: CoroutineScope,
    private val shopping: ShoppingRepository,
    private val aisles: AisleRepository,
    private val aisleNow: AisleNow,
    private val onNotSaved: () -> Unit,
    private val onLeaving: (from: Long?, to: Long?) -> Unit,
) : AisleActions {
    private val isOpen = MutableStateFlow(false)
    private val oneAtATime = Mutex()

    val state: StateFlow<AisleChoice> = combine(
        shopping.activeTrip.map { it?.store?.id }.distinctUntilChanged().flatMapLatest { store ->
            if (store == null) flowOf(null) else aisles.aisles(store)
        },
        aisleNow.aisle, aisleNow.question, isOpen,
    ) { all, aisle, question, isOpen ->
        AisleChoice(aisle, all.orEmpty(), AisleNames.after(all.orEmpty().map { it.name }, aisle?.name), question, isOpen, all != null, isKnown = true)
    }.stateIn(scope, SharingStarted.Eagerly, AisleChoice())

    override fun open() {
        isOpen.value = true
    }

    override fun close() {
        isOpen.value = false
    }

    override fun choose(aisle: Aisle) = go { aisle.id }

    override fun goTo(name: String) {
        if (name.isBlank()) return
        go { shopping.activeTrip.first()?.store?.id?.let { aisles.addAisle(it, name) } }
    }

    override fun leaveOut() = go { null }

    private fun go(where: suspend () -> Long?) = save {
        val from = aisleNow.aisle.first()?.id
        val to = where()
        if (to != from) onLeaving(from, to)
        aisleNow.choose(to)
        close()
    }

    /** For [onLeaving]: where something is that was seen before and is still being read. Null when [to] answers where that was. */
    fun left(from: Long, to: Long?): LeftAisle? = when {
        aisleNow.unsureSinceMillis == null -> LeftAisle(from)
        to == state.value.question?.id -> null
        else -> LeftAisle(null)
    }

    override fun movedOn() = save { aisleNow.movedOn() }
    override fun stillHere() = save { aisleNow.stillHere() }

    /** A second tap right after the first would go one aisle too far. */
    private fun save(change: suspend () -> Unit) {
        if (!oneAtATime.tryLock()) return
        scope.launch {
            try {
                withContext(NonCancellable) { if (!isStored(change)) onNotSaved() }
                delay(TWO_TAPS_MILLIS)
            } finally {
                oneAtATime.unlock()
            }
        }
    }

    private companion object {
        const val TWO_TAPS_MILLIS = 500L
    }
}
