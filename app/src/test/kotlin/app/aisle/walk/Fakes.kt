package app.aisle.walk

import android.database.sqlite.SQLiteFullException
import app.aisle.core.diet.DietProfile
import app.aisle.core.map.Sighting
import app.aisle.core.map.SightingSource
import app.aisle.core.map.TripTrace
import app.aisle.core.walk.MotionEvent
import app.aisle.core.walk.Orientation
import app.aisle.core.walk.WalkPoint
import app.aisle.data.ActiveTrip
import app.aisle.data.Settings
import app.aisle.data.SettingsRepository
import app.aisle.data.ShoppingRepository
import app.aisle.data.Store
import app.aisle.data.StoreMapRepository
import app.aisle.data.keyOf
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import java.lang.reflect.Proxy

private inline fun <reified T> unused(): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> error("${method.name} is not faked") } as T

/** One shopper in one or two shops. Everything they do goes through [scan], [check], [finish] and [switchTo]. */
internal class FakeShop(private val clock: () -> Long) {
    private val trips = MutableStateFlow(listOf<TripTrace>())
    private val active = MutableStateFlow<ActiveTrip?>(ActiveTrip(1, Store(1, "Corner Shop"), emptyList()))
    private val shopOf = MutableStateFlow(mapOf(1L to 1L))
    val steps = mutableListOf<Pair<Long, List<WalkPoint>>>()
    var walksStarted = 0
    var isFull = false

    /** As after its shop was deleted. */
    var isWalkGone = false
    var tripsStarted = 1L

    val shopping = object : ShoppingRepository by unused() {
        override val activeTrip = active
    }

    val storeMap = object : StoreMapRepository by unused() {
        override fun traces(storeId: Long): Flow<List<TripTrace>> =
            combine(trips, shopOf) { all, shopOf -> all.filter { shopOf[it.tripId] == storeId } }
        override suspend fun startWalk(): Long? {
            if (isFull) throw SQLiteFullException("database or disk is full")
            isWalkGone = false
            return active.value?.let { (++walksStarted).toLong() }
        }
        override suspend fun addSteps(walkId: Long, points: List<WalkPoint>): Boolean {
            if (isFull) throw SQLiteFullException("database or disk is full")
            if (isWalkGone) return false
            steps += walkId to points
            return true
        }
    }

    fun scan(name: String = "Thing ${clock()}") = notice(Sighting(keyOf(name), name, null, clock(), SightingSource.SHELF, viewId = clock()))

    /** Looks a barcode up, which can be done at home as well. */
    fun check(name: String = "Packet ${clock()}") = notice(Sighting(keyOf(name), name, null, clock(), SightingSource.PRODUCT_SCAN))

    private fun notice(sighting: Sighting) = trips.update { all ->
        val trip = active.value!!.id
        val last = all.lastOrNull()?.takeIf { it.tripId == trip }
        if (last == null) all + TripTrace(clock(), listOf(sighting), trip) else all.dropLast(1) + last.copy(sightings = last.sightings + sighting)
    }

    fun finish() {
        active.update { it!!.copy(id = ++tripsStarted) }
        shopOf.update { it + (tripsStarted to active.value!!.store.id) }
    }

    fun switchTo(store: Store) {
        active.update { it!!.copy(store = store) }
        shopOf.update { it + (active.value!!.id to store.id) }
    }

    fun leave() {
        active.value = null
    }

    fun savedPath(walk: Long): List<WalkPoint> =
        steps.filter { it.first == walk }.flatMap { it.second }.associateBy { it.atMillis }.values.sortedBy { it.atMillis }
}

internal class FakeSettings(stepTracking: Boolean = false) : SettingsRepository {
    val state = MutableStateFlow(Settings(stepTracking = stepTracking))
    override val settings = state
    override suspend fun setProfile(p: DietProfile) = state.update { it.copy(profile = p) }
    override suspend fun setLimit(cents: Long?) = state.update { it.copy(limitCents = cents) }
    override suspend fun setCurrencySymbol(s: String) = state.update { it.copy(currencySymbol = s) }
    override suspend fun setDietNoticeSeen() = state.update { it.copy(dietNoticeSeen = true) }
    override suspend fun setStepTracking(on: Boolean) = state.update { it.copy(stepTracking = on) }
}

internal class FakeSensors(override var arePresent: Boolean = true) : StepSensors {
    /** How many are listening. Has to be zero once nothing is tracked. */
    var listeners = 0
    var mayListen = true
    private var events = Channel<MotionEvent>(Channel.UNLIMITED)

    override fun events(): Flow<MotionEvent> = channelFlow {
        if (!mayListen) return@channelFlow
        listeners++
        events = Channel(Channel.UNLIMITED)
        try {
            for (event in events) send(event)
        } finally {
            listeners--
        }
    }

    fun step(atMillis: Long) {
        events.trySend(MotionEvent.Turned(atMillis, HELD))
        events.trySend(MotionEvent.Stepped(atMillis))
    }

    private companion object {
        /** Upright enough to read, pointing along y. */
        val HELD = Orientation(0.94, 0.342, 0.0, 0.0)
    }
}

internal class FakeStop(override var id: Long? = null) : StoppedTrip
