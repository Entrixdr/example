package app.aisle.walk

import app.aisle.core.walk.StepTracker
import app.aisle.core.walk.WalkPoint
import app.aisle.data.SettingsRepository
import app.aisle.data.ShoppingRepository
import app.aisle.data.StoreMapRepository
import app.aisle.data.isStored
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.withContext

/** The walk being tracked right now, as far as it goes. */
data class LiveWalk(val walkId: Long, val tripId: Long, val startedAtMillis: Long, val path: List<WalkPoint>)

/** The trip on which the user pressed Stop. Has to outlive the app, or the next scan would start tracking again. */
interface StoppedTrip {
    var id: Long?
}

/**
 * Decides when steps are tracked, and writes them down. Something has to keep the app alive meanwhile: [startService]
 * asks for that, and what it starts calls [track].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WalkController(
    private val shopping: ShoppingRepository,
    private val storeMap: StoreMapRepository,
    private val settings: SettingsRepository,
    private val sensors: StepSensors,
    private val stoppedTrip: StoppedTrip,
    private val hasPermission: () -> Boolean,
    private val startService: () -> Unit,
    private val clock: () -> Long,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    /** The step tracker is not made for several threads. */
    private val oneAtATime = dispatcher.limitedParallelism(1)

    private val _live = MutableStateFlow<LiveWalk?>(null)
    private val _stopped = MutableStateFlow(stoppedTrip.id)

    /** Null while nothing is tracked. Brought up to date every two seconds or so. */
    val live: StateFlow<LiveWalk?> = _live.asStateFlow()

    /** The id of the trip on which the user stopped tracking. */
    val stopped: StateFlow<Long?> = _stopped.asStateFlow()

    val isPossible: Boolean get() = sensors.arePresent
    val isAllowed: Boolean get() = hasPermission()

    private val isSwitchedOn: Flow<Boolean> = settings.settings.map { it.stepTracking }.distinctUntilChanged()

    /** Run this only while the app is in front, because Android lets nothing start from the background. */
    suspend fun startWhenShopping() = isSwitchedOn.collectLatest { isOn ->
        if (isOn) scansAndTicks().collect { trip -> if (_live.value == null && canTrack(trip)) startService() }
    }

    /** The id of the trip each time something is scanned or ticked from now on. */
    private fun scansAndTicks(): Flow<Long> = shopping.activeTrip.map { trip -> trip?.let { it.id to it.store.id } }
        .distinctUntilChanged()
        .flatMapLatest { ids ->
            val (trip, store) = ids ?: return@flatMapLatest emptyFlow()
            // Until something happens on a new trip, the newest thing known is from the one before.
            val since = clock()
            lastNoticed(store).filter { it != null && it > since }.map { trip }
        }

    private fun lastNoticed(store: Long): Flow<Long?> =
        storeMap.traces(store).map { trips -> trips.lastOrNull()?.inShop()?.maxOfOrNull { it.atMillis } }.distinctUntilChanged()

    private fun canTrack(trip: Long) = isPossible && isAllowed && trip != _stopped.value

    /**
     * Tracks until the trip is finished, tracking is stopped or switched off, or nothing was scanned or ticked for a
     * while. Returns at once when there is no reason to track.
     */
    suspend fun track() = withContext(oneAtATime) {
        val trip = shopping.activeTrip.first() ?: return@withContext
        val idle = lastNoticed(trip.store.id).first()?.let { (clock() - it).coerceAtLeast(0) } ?: return@withContext
        if (idle >= IDLE_MILLIS || !isSwitchedOn.first() || !canTrack(trip.id)) return@withContext
        var walkId: Long? = null
        isStored { walkId = storeMap.startWalk() }
        val walk = Recording(walkId ?: return@withContext, trip.id)
        try {
            merge(
                isSwitchedOn.filter { isOn -> !isOn },
                shopping.activeTrip.filter { it?.id != trip.id },
                // A shop that is deleted takes the walk with it, and the next scan or tick has to find none running.
                shopping.activeTrip.map { it?.store?.id }.distinctUntilChanged().drop(1).filter { !walk.isThere() },
                _stopped.filter { it == trip.id },
                nothingNoticed(idle),
                flow {
                    sensors.events().collect(walk.tracker::add)
                    emit(Unit)
                },
                flow {
                    walk.keepUpToDate()
                    emit(Unit)
                },
            ).first()
        } finally {
            withContext(NonCancellable) { walk.save() }
            _live.value = null
        }
    }

    /** Follows the trip to another shop, because what is noticed from then on belongs to that one. */
    private fun nothingNoticed(idleSoFar: Long): Flow<Unit> {
        var wait = IDLE_MILLIS - idleSoFar
        val shop = shopping.activeTrip.mapNotNull { it?.store?.id }.distinctUntilChanged()
        return shop.flatMapLatest(::lastNoticed).transformLatest {
            delay(wait.also { wait = IDLE_MILLIS })
            emit(Unit)
        }
    }

    /** Stops [trip] only: the next one is tracked again. */
    fun stop(trip: Long? = _live.value?.tripId) {
        if (trip == null) return
        stoppedTrip.id = trip
        _stopped.value = trip
    }

    private inner class Recording(private val walkId: Long, tripId: Long) {
        val tracker = StepTracker()

        /** The tracker corrects points it gave before, so it is not enough to write the new ones. */
        private val saved = HashMap<Long, WalkPoint>()

        init {
            _live.value = LiveWalk(walkId, tripId, clock(), emptyList())
        }

        /** Returns once the walk is gone, as when its shop was deleted. */
        suspend fun keepUpToDate() {
            do {
                repeat((SAVE_MILLIS / LIVE_MILLIS).toInt()) {
                    delay(LIVE_MILLIS)
                    _live.value = _live.value?.copy(path = tracker.path)
                }
            } while (save())
        }

        /** Not once its shop was deleted. */
        suspend fun isThere(): Boolean {
            var isThere = true
            isStored { isThere = storeMap.addSteps(walkId, emptyList()) }
            return isThere
        }

        /** False when the walk is gone. What does not fit on the phone is tried again the next time. */
        suspend fun save(): Boolean {
            val changed = tracker.path.filter { saved[it.atMillis] != it }
            if (changed.isEmpty()) return true
            var isThere = true
            if (isStored { isThere = storeMap.addSteps(walkId, changed) }) changed.associateByTo(saved) { it.atMillis }
            return isThere
        }
    }

    internal companion object {
        const val IDLE_MILLIS = 45 * 60_000L
        const val SAVE_MILLIS = 10_000L
        const val LIVE_MILLIS = 2_000L
    }
}
