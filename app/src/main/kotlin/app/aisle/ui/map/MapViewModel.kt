package app.aisle.ui.map

import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aisle.core.map.StoreMap
import app.aisle.core.map.StoreMapper
import app.aisle.core.map.TripTrace
import app.aisle.core.walk.FloorPlan
import app.aisle.core.walk.FloorPlanner
import app.aisle.core.walk.WalkedTrip
import app.aisle.data.SettingsRepository
import app.aisle.data.ShoppingRepository
import app.aisle.data.StoreMapRepository
import app.aisle.data.Walk
import app.aisle.data.isStored
import app.aisle.walk.SectionFinder
import app.aisle.walk.SectionVisits
import app.aisle.walk.WalkController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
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

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
internal class MapViewModel(
    private val shopping: ShoppingRepository,
    private val storeMap: StoreMapRepository,
    private val settings: SettingsRepository,
    private val walk: WalkController,
    private val saved: SavedStateHandle,
    private val draw: (List<TripTrace>, Long) -> StoreMap = StoreMapper::build,
    private val plan: (List<WalkedTrip>) -> FloorPlan = FloorPlanner::plan,
    private val clock: () -> Long = System::currentTimeMillis,
    private val uptime: () -> Long = SystemClock::uptimeMillis,
) : ViewModel() {
    /** What is open. Kept when the phone closes the app in the background. */
    @Serializable
    private data class Open(val view: MapView = MapView.ROUTE, val sheet: MapSheet? = null)

    /** [finder] is null when the map could not be drawn. */
    private class Drawn(val storeId: Long, val trips: List<TripTrace>, val finder: SectionFinder?, val atMillis: Long)

    /** [plan] is null when it could not be worked out. */
    private class Planned(val storeId: Long, val plan: FloorPlan?)

    private val open = MutableStateFlow(saved.get<String>(OPEN)?.let { Json.decodeFromString<Open>(it) } ?: Open())
    private val refusal = MutableStateFlow<Refusal?>(null)
    private val isAllowed = MutableStateFlow(walk.isAllowed)
    private val notSaved = MutableStateFlow(false)
    private val writes = Mutex()
    private var lastTickAt = Long.MIN_VALUE / 2
    private var lastAddAt = Long.MIN_VALUE / 2

    private val storeId: Flow<Long?> = shopping.activeTrip.map { it?.store?.id }.distinctUntilChanged()

    private val storeAndTrip: Flow<Pair<Long, Long>?> =
        shopping.activeTrip.map { trip -> trip?.let { it.store.id to it.id } }.distinctUntilChanged()

    private val drawn: Flow<Drawn?> = storeAndTrip.flatMapLatest { ids ->
        val (store, trip) = ids ?: return@flatMapLatest flowOf(null)
        storeMap.traces(store).settled(REDRAW_MILLIS).mapLatest { noticed ->
            val now = clock()
            // Not among them until something is noticed on it, but a new trip starts at the door, not where the last one ended.
            val trips = if (noticed.lastOrNull()?.tripId == trip) noticed else noticed + TripTrace(now, emptyList(), trip)
            Drawn(store, trips, orNull("The map could not be drawn") { SectionFinder(draw(trips, now)) }, now)
        }
    }.flowOn(Dispatchers.Default).shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    private val tracking: Flow<Tracking> = combine(
        settings.settings.map { it.stepTracking }.distinctUntilChanged(), isAllowed,
        walk.live.map { it != null }.distinctUntilChanged(), walk.stopped, shopping.activeTrip.map { it?.id }.distinctUntilChanged(),
    ) { isOn, isAllowed, isRunning, stopped, trip ->
        when {
            !walk.isPossible -> Tracking.IMPOSSIBLE
            !isOn || !isAllowed -> Tracking.OFF
            isRunning -> Tracking.RUNNING
            stopped != null && stopped == trip -> Tracking.STOPPED
            else -> Tracking.WAITING
        }
    }

    /** Worked out only for those who look, and without the walk that is going on, so the plan holds still meanwhile. */
    private val planned: Flow<Planned> = combine(drawn.filterNotNull(), storeId.flatMapLatest(::finishedWalks), ::Pair)
        .settled(REDRAW_MILLIS)
        .mapLatest { (drawn, walks) ->
            Planned(
                drawn.storeId,
                drawn.finder?.let { finder ->
                    orNull("The shape could not be drawn") { plan(walks.map { SectionVisits.of(it, drawn.trips, finder) }) }
                },
            )
        }
        .distinctUntilChanged { old, new -> old.storeId == new.storeId && old.plan == new.plan }
        .flowOn(Dispatchers.Default).shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    /** While a walk is written down every few seconds, it is not read back each time. */
    private fun finishedWalks(storeId: Long?): Flow<List<Walk>> {
        if (storeId == null) return flowOf(emptyList())
        return walk.live.map { it?.walkId }.distinctUntilChanged().flatMapLatest { live ->
            if (live == null) storeMap.walks(storeId)
            else flow { emit(storeMap.walks(storeId).first().filter { it.id != live }) }
        }
    }

    private val shape: Flow<Shape> = open.map { it.view }.distinctUntilChanged().flatMapLatest { view ->
        if (view == MapView.ROUTE) return@flatMapLatest flowOf(Shape())
        val shape = combine(planned, drawn, walk.live, ::Triple).mapLatest { (planned, drawn, live) ->
            if (planned.storeId != drawn?.storeId) return@mapLatest Shape()
            val plan = planned.plan
            val finder = drawn.finder
            val here = if (plan is FloorPlan.Ready && live != null && finder != null) {
                orNull("The user could not be placed") {
                    FloorPlanner.locate(plan, SectionVisits.of(live.startedAtMillis, live.path, drawn.trips, finder))
                }
            } else {
                null
            }
            Shape(plan, here, hasFailed = plan == null)
        }.onStart { emit(Shape()) }
        combine(shape, tracking, refusal) { shape, tracking, refusal ->
            shape.copy(tracking = tracking, refusal = refusal.takeIf { tracking == Tracking.OFF })
        }
    }.flowOn(Dispatchers.Default)

    val state: StateFlow<MapState> = combine(shopping.activeTrip, drawn, open, shape, notSaved) { trip, drawn, open, shape, isNotSaved ->
        when {
            trip == null -> MapState.NoShop
            // Right after a change of shop the map can still be the old one's.
            drawn == null || drawn.storeId != trip.store.id -> null
            else -> {
                val found = drawn.finder?.let { finder -> orNull("The map could not be read") { readyMap(trip, finder, drawn.atMillis) } }
                val ready = found ?: failedMap(trip, drawn.atMillis)
                ready.copy(view = open.view, shape = shape, sheet = open.sheet?.takeIf { it.isPossible(ready) }, isNotSaved = isNotSaved)
            }
        }
    }.flowOn(Dispatchers.Default).let { states ->
        flow {
            var last: MapState = MapState.Loading
            states.collect { state ->
                if (state != null) last = state
                emit(last)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MapState.Loading)

    private val ready: MapState.Ready? get() = state.value as? MapState.Ready

    fun show(view: MapView) = setOpen { it.copy(view = view) }

    fun open(sheet: MapSheet?) = setOpen { it.copy(sheet = sheet) }

    fun tick(id: Long) {
        // A second tap on the way out must not put it back or take the next one along.
        // The same goes for a second tap on Add: what it added comes up on the list under the thumb.
        if (uptime() - maxOf(lastTickAt, lastAddAt) < DOUBLE_TAP_MILLIS) return
        lastTickAt = uptime()
        write { shopping.tick(id, null) }
    }

    fun putBack(id: Long) {
        if (uptime() - lastTickAt < DOUBLE_TAP_MILLIS) return
        lastTickAt = uptime()
        write { shopping.untick(id) }
    }

    fun add(name: String) {
        // The row goes once the product is on the list, and the next one moves up under the thumb.
        if (name.isBlank() || uptime() - lastAddAt < DOUBLE_TAP_MILLIS) return
        lastAddAt = uptime()
        write { shopping.addItem(name) }
    }

    /** Call when the user has answered the phone's question, and with [canAskAgain] whether it would ask once more. */
    fun answered(canAskAgain: Boolean) {
        isAllowed.value = walk.isAllowed
        refusal.value = if (canAskAgain) Refusal.CAN_ASK_AGAIN else Refusal.ONLY_IN_SETTINGS
        if (walk.isAllowed) turnOn()
    }

    /** Call when the screen comes back: the phone's settings can have changed the permission either way. */
    fun lookAtPermission() {
        val wasRefused = refusal.value != null
        isAllowed.value = walk.isAllowed
        if (wasRefused && walk.isAllowed) turnOn()
    }

    fun notSavedSeen() {
        notSaved.value = false
    }

    /** For this trip only. */
    fun stopTracking() = walk.stop()

    private fun turnOn() {
        refusal.value = null
        write { settings.setStepTracking(true) }
    }

    private fun setOpen(change: (Open) -> Open) {
        open.update(change)
        saved[OPEN] = Json.encodeToString(open.value)
    }

    /** One after the other, and to the end even when the user leaves the screen. */
    private fun write(change: suspend () -> Unit) {
        viewModelScope.launch { withContext(NonCancellable) { writes.withLock { if (!isStored(change)) notSaved.value = true } } }
    }

    private companion object {
        const val OPEN = "open"
        const val REDRAW_MILLIS = 400L
        const val DOUBLE_TAP_MILLIS = 300L
    }
}

/** The list and the rest of the screen have to stay usable, whatever a fault in the drawing does. */
internal fun <T : Any> orNull(failure: String, work: () -> T?): T? = try {
    work()
} catch (e: Exception) {
    Log.w("Aisle", failure, e)
    null
}

/** The first one at once, and after that only what still holds [millis] later. */
@OptIn(FlowPreview::class)
private fun <T> Flow<T>.settled(millis: Long): Flow<T> = flow {
    var isFirst = true
    emitAll(debounce { if (isFirst) 0L.also { isFirst = false } else millis })
}

/** What a sheet is about may have gone while the app was closed. */
private fun MapSheet.isPossible(ready: MapState.Ready): Boolean = when (this) {
    is MapSheet.Section -> ready.stop(id) != null
    MapSheet.Sections -> ready.stops.isNotEmpty()
    MapSheet.NotFound -> ready.missing.isNotEmpty()
}
