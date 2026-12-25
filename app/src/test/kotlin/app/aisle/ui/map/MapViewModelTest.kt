package app.aisle.ui.map

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.aisle.core.map.MapSection
import app.aisle.core.map.StoreMap
import app.aisle.core.map.StoreMapper
import app.aisle.core.map.TripTrace
import app.aisle.core.walk.FloorPlan
import app.aisle.core.walk.FloorPlanner
import app.aisle.core.walk.WalkedTrip
import app.aisle.data.ListItem
import app.aisle.data.RoomShoppingRepository
import app.aisle.data.ShoppingRepository
import app.aisle.ui.shelf.refusingWhenFull
import app.aisle.data.RoomStoreMapRepository
import app.aisle.data.SeenProduct
import app.aisle.data.db.AisleDatabase
import app.aisle.walk.FakeSensors
import app.aisle.walk.FakeSettings
import app.aisle.walk.FakeStop
import app.aisle.walk.WalkController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class MapViewModelTest {
    private lateinit var db: AisleDatabase
    private lateinit var shopping: RoomShoppingRepository
    private lateinit var storeMap: RoomStoreMapRepository
    private lateinit var walk: WalkController
    private val settings = FakeSettings()
    private val sensors = FakeSensors()
    private val watching = CoroutineScope(Dispatchers.Unconfined + Job())
    private val models = mutableListOf<MapViewModel>()
    private var isAllowed = false
    private var isFull = false
    private var now = MadeUpShop.NOW
    private var uptime = 1_000L

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AisleDatabase::class.java).build()
        shopping = RoomShoppingRepository(db) { now }
        storeMap = RoomStoreMapRepository(db) { now }
        walk = WalkController(shopping, storeMap, settings, sensors, FakeStop(), { isAllowed }, {}, { now })
    }

    @After
    fun tearDown() {
        // Whatever still reads when the storage closes would fail, and be blamed on the next test.
        runBlocking { for (scope in models.map { it.viewModelScope } + watching) scope.coroutineContext.job.cancelAndJoin() }
        db.close()
        Dispatchers.resetMain()
    }

    private fun open(
        saved: SavedStateHandle = SavedStateHandle(),
        draw: (List<TripTrace>, Long) -> StoreMap = StoreMapper::build,
        plan: (List<WalkedTrip>) -> FloorPlan = FloorPlanner::plan,
    ) = MapViewModel(refusingWhenFull<ShoppingRepository>(shopping) { isFull }, storeMap, settings, walk, saved, draw, plan, clock = { now }, uptime = { uptime })
            .also { model ->
                models += model
                watching.launch { model.state.collect {} }
            }

    private fun MapViewModel.await(what: (MapState.Ready) -> Boolean): MapState.Ready = runBlocking {
        try {
            withTimeout(10_000) { state.filterIsInstance<MapState.Ready>().first(what) }
        } catch (e: TimeoutCancellationException) {
            throw AssertionError("never happened, last was ${state.value}", e)
        }
    }

    private fun look(vararg names: String) = runBlocking {
        now += 60_000
        storeMap.sawOnShelf(names.map { SeenProduct(it, 150) })
    }

    private val fruit = arrayOf("Bananas", "Gala apples", "Red grapes")
    private val desserts = arrayOf("Avonmore custard", "Sherry trifle", "Chocolate mousse")
    private val household = arrayOf("Bleach", "Kitchen roll", "Bin bags")

    private fun shopWith(vararg wanted: String) = runBlocking {
        shopping.addStore("Corner Shop")
        for (name in wanted) {
            now += 1
            shopping.addItem(name)
        }
    }

    private fun tripPast(vararg shelves: Array<String>) {
        shelves.forEach { look(*it) }
        now += 60_000
        runBlocking { shopping.finishTrip(keepUnticked = true) }
        now += MadeUpShop.WEEK
    }

    private fun MapState.Ready.stopWith(name: String) = stops.single { stop -> stop.section.products.any { it.name == name } }

    @Test
    fun `a full phone is said instead of closing the app`() {
        shopWith("Bleach")
        val model = open()
        val bleach = model.await { it.missing.isNotEmpty() }.missing.single().item.id
        isFull = true
        model.tick(bleach)
        model.await { it.isNotSaved }
        model.notSavedSeen()
        model.await { !it.isNotSaved }
        isFull = false
        uptime += 1_000
        model.tick(bleach)
        model.await { it.missing.isEmpty() }
    }

    @Test
    fun `without a shop there is nothing to draw`() = runBlocking {
        val model = open()
        withTimeout(5_000) { model.state.first { it == MapState.NoShop } }
        shopWith("Milk")
        assertEquals(emptyList<Stop>(), model.await { true }.stops)
    }

    @Test
    fun `it appears from the first scan and says where the list is`() {
        shopWith("Custard", "Bleach", "Pears", "Nappies")
        val model = open()
        assertEquals(4, model.await { it.missing.size == 4 }.listSize)
        look(*fruit)
        look(*desserts)
        val ready = model.await { it.stops.size == 2 }
        assertEquals(listOf("Custard"), ready.stopWith("Sherry trifle").toGet.map { it.name })
        assertEquals(ready.stopWith("Sherry trifle").id, ready.map.lastHere)
        assertEquals(0, ready.next!!.stopsOn)
        assertEquals(
            mapOf("Bleach" to null, "Pears" to ready.stopWith("Bananas"), "Nappies" to null),
            ready.missing.associate { it.item.name to it.near },
        )
    }

    @Test
    fun `ticking on the map does what the list does, and a double tap ticks once`() {
        shopWith("Custard", "Trifle", "Bleach")
        look(*desserts)
        look(*household)
        val model = open()
        val before = model.await { ready -> ready.stops.sumOf { it.toGet.size } == 3 }
        val id = before.stopWith("Sherry trifle").toGet.first().id
        model.tick(id)
        model.tick(before.stopWith("Bleach").toGet.single().id)
        val after = model.await { ready -> ready.stops.any { it.picked.isNotEmpty() } }
        assertEquals(listOf(id), after.stops.flatMap { it.picked }.map { it.id })
        assertNotNull(runBlocking { shopping.activeTrip.first()!!.items.single { it.id == id }.pickedAtMillis })
        uptime += 1_000
        model.putBack(id)
        model.await { ready -> ready.stops.none { it.picked.isNotEmpty() } }
    }

    @Test
    fun `when everything is ticked it says so, and something can be added from a shelf`() {
        shopWith("Custard")
        look(*desserts)
        val model = open()
        model.tick(model.await { it.next != null }.next!!.stop.toGet.single().id)
        assertNull(model.await { it.isAllPicked }.next)
        model.add("Sherry trifle")
        assertEquals("Sherry trifle", model.await { it.next != null }.next!!.stop.toGet.single().name)
    }

    @Test
    fun `a double tap on add adds once, and not the next thing along`() {
        shopWith()
        look(*desserts)
        val model = open()
        model.await { it.stops.size == 1 }
        model.add("Sherry trifle")
        model.add("Sherry trifle")
        model.add("Chocolate mousse")
        uptime += 1_000
        model.add("Avonmore custard")
        val added = model.await { it.listSize > 1 }.stops.single().toGet
        assertEquals(listOf("Sherry trifle" to 1, "Avonmore custard" to 1), added.map { it.name to it.quantity })
    }

    @Test
    fun `a double tap on add does not tick what it has just added`() {
        shopWith()
        look(*desserts)
        val model = open()
        model.await { it.stops.size == 1 }
        model.add("Sherry trifle")
        val added = model.await { it.listSize == 1 }.stops.single().toGet.single()
        // It is under the thumb now, where the button was.
        model.tick(added.id)
        uptime += 1_000
        model.add("Chocolate mousse")
        assertEquals(emptyList<ListItem>(), model.await { it.listSize == 2 }.stops.single().picked)
        uptime += 1_000
        model.tick(added.id)
        assertEquals(listOf(added.id), model.await { it.stops.single().picked.isNotEmpty() }.stops.single().picked.map { it.id })
    }

    @Test
    fun `a new trip starts at the door, not where the last one ended`() {
        shopWith("Custard", "Bleach")
        look(*fruit)
        look(*desserts)
        look(*household)
        val model = open()
        assertEquals("Bleach", model.await { it.here != null }.next!!.stop.toGet.single().name)
        runBlocking { shopping.finishTrip(keepUnticked = true) }
        now += 20 * 60_000
        for (looking in listOf(model, open())) {
            val ready = looking.await { it.stops.size == 3 && it.here == null }
            assertEquals("Custard", ready.next!!.stop.toGet.single().name)
            assertNull(ready.next.stopsOn)
        }
        look(*fruit)
        assertEquals(1, model.await { it.here != null }.next!!.stopsOn)
    }

    @Test
    fun `a map that cannot be drawn leaves the screen standing until it can`() {
        val unreadable = object : AbstractList<MapSection>() {
            override val size = 1
            override fun get(index: Int): MapSection = error("a fault in the map")
        }
        var map: () -> StoreMap = { error("a fault in the mapper") }
        shopWith("Custard")
        look(*desserts)
        val model = open(draw = { trips, now -> if (trips.last().sightings.size > 3) StoreMapper.build(trips, now) else map() })
        val ready = model.await { it.hasFailed }
        assertEquals(emptyList<Stop>(), ready.stops)
        assertEquals(1, ready.listSize)
        model.show(MapView.SHAPE)
        val shape = model.await { it.shape.hasFailed }.shape
        assertNull(shape.plan)
        assertEquals("the rest goes on", Tracking.OFF, shape.tracking)

        map = { StoreMap(unreadable, null, 1) }
        assertEquals(emptyList<Stop>(), open(draw = { _, _ -> map() }).await { it.hasFailed }.stops)

        look(*household)
        assertEquals(2, model.await { !it.hasFailed }.stops.size)
    }

    @Test
    fun `a shape that cannot be drawn leaves the route standing`() {
        shopWith("Custard")
        look(*desserts)
        val model = open(plan = { error("a fault in the planner") })
        model.show(MapView.SHAPE)
        val ready = model.await { it.shape.hasFailed }
        assertEquals(false, ready.hasFailed)
        assertEquals("Custard", ready.next!!.stop.toGet.single().name)
    }

    @Test
    fun `another shop has another map`() {
        shopWith("Custard")
        look(*desserts)
        val model = open()
        model.await { it.stops.size == 1 }
        runBlocking { shopping.finishTrip(keepUnticked = true) }
        val barn = runBlocking { shopping.addStore("Big Barn").also { shopping.switchStore(it) } }
        val there = model.await { it.shop.id == barn }
        assertEquals(emptyList<Stop>(), there.stops)
        assertEquals(1, there.missing.size)
    }

    @Test
    fun `what is open is kept when the phone closes the app`() {
        shopWith("Custard")
        look(*desserts)
        val saved = SavedStateHandle()
        val model = open(saved)
        val id = model.await { it.stops.size == 1 }.stops.single().id
        model.show(MapView.SHAPE)
        model.open(MapSheet.Section(id))
        val again = open(saved).await { it.stops.size == 1 }
        assertEquals(MapView.SHAPE to MapSheet.Section(id), again.view to again.sheet)
        model.open(MapSheet.Section("gone"))
        assertNull("nothing opens for a section that is gone", model.await { it.sheet == null }.sheet)
    }

    @Test
    fun `the shape is only worked out for those who look`() {
        shopWith()
        look(*desserts)
        val model = open()
        assertNull(model.await { it.stops.isNotEmpty() }.shape.plan)
        model.show(MapView.SHAPE)
        val shape = model.await { it.shape.plan != null }.shape
        assertEquals(0, (shape.plan as FloorPlan.NotYet).trackedTrips)
        assertEquals(Tracking.OFF, shape.tracking)
    }

    @Test
    fun `turning tracking on takes the permission, and a refusal is remembered until then`() {
        shopWith()
        look(*desserts)
        val model = open()
        model.show(MapView.SHAPE)
        model.await { it.shape.plan != null }
        model.answered(canAskAgain = true)
        assertEquals(Refusal.CAN_ASK_AGAIN, model.await { it.shape.refusal != null }.shape.refusal)
        model.answered(canAskAgain = false)
        assertEquals(Refusal.ONLY_IN_SETTINGS, model.await { it.shape.refusal == Refusal.ONLY_IN_SETTINGS }.shape.refusal)
        assertEquals(false, settings.state.value.stepTracking)

        isAllowed = true
        model.lookAtPermission()
        val shape = model.await { it.shape.tracking == Tracking.WAITING }.shape
        assertNull(shape.refusal)
        assertTrue("coming back from the phone's settings is enough", settings.state.value.stepTracking)

        isAllowed = false
        model.lookAtPermission()
        model.await { it.shape.tracking == Tracking.OFF }
        isAllowed = true
        model.answered(canAskAgain = false)
        model.await { it.shape.tracking == Tracking.WAITING && it.shape.refusal == null }
    }

    @Test
    fun `allowing it in the phone's settings is enough after any refusal`() {
        shopWith()
        look(*desserts)
        val model = open()
        model.show(MapView.SHAPE)
        model.answered(canAskAgain = true)
        model.await { it.shape.refusal == Refusal.CAN_ASK_AGAIN }
        isAllowed = true
        model.lookAtPermission()
        assertNull(model.await { it.shape.tracking == Tracking.WAITING }.shape.refusal)
    }

    @Test
    fun `it follows the tracking that is going on`() {
        isAllowed = true
        settings.state.value = settings.state.value.copy(stepTracking = true)
        shopWith()
        look(*desserts)
        val model = open()
        model.show(MapView.SHAPE)
        model.await { it.shape.tracking == Tracking.WAITING }
        val service = watching.launch { walk.track() }
        model.await { it.shape.tracking == Tracking.RUNNING }
        model.stopTracking()
        model.await { it.shape.tracking == Tracking.STOPPED }
        runBlocking { service.join() }
        assertTrue("only this trip", settings.state.value.stepTracking)
        runBlocking { shopping.finishTrip(keepUnticked = true) }
        model.await { it.shape.tracking == Tracking.WAITING }
    }

    @Test
    fun `a phone without the sensors is told apart from one where it is off`() {
        sensors.arePresent = false
        shopWith()
        look(*desserts)
        val model = open()
        model.show(MapView.SHAPE)
        model.await { it.shape.tracking == Tracking.IMPOSSIBLE }
    }

    @Test
    fun `finished walks through the same shelves become a plan, with the user on it`() {
        isAllowed = true
        settings.state.value = settings.state.value.copy(stepTracking = true)
        shopWith("Custard")
        // The shop as the simulated walks see it, written through the app's own storage.
        val shop = MadeUpShop(MadeUpShop.shelves).trip(2, listOf(0, 1, 3, 5, 6, 8, 9, 11, 13)).trip(1, listOf(0, 1, 3, 5, 6, 8, 9, 11, 13))
        for ((trace, walked) in shop.traces.zip(shop.walks)) runBlocking {
            for (view in trace.sightings.groupBy { it.viewId }.values) {
                now = view.first().atMillis
                storeMap.sawOnShelf(view.map { SeenProduct(it.name, it.priceCents) })
            }
            storeMap.addSteps(storeMap.startWalk()!!, walked.path)
            shopping.finishTrip(keepUnticked = true)
        }
        now = MadeUpShop.NOW
        look(*fruit)
        val model = open()
        model.show(MapView.SHAPE)
        val plan = model.await { it.shape.plan is FloorPlan.Ready }.shape
        assertEquals(2, (plan.plan as FloorPlan.Ready).tripsUsed)
        assertNull(plan.here)
        watching.launch { walk.track() }
        val here = model.await { it.shape.here != null }.shape
        assertEquals("the plan holds still while someone walks", plan.plan, here.plan)
        walk.stop()
    }
}
