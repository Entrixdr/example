package app.aisle.ui.list

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.aisle.core.MultiBuy
import app.aisle.core.map.MapSection
import app.aisle.core.map.StoreMap
import app.aisle.core.map.StoreMapper
import app.aisle.core.map.TripTrace
import app.aisle.core.diet.DietProfile
import app.aisle.data.RoomShoppingRepository
import app.aisle.data.RoomStoreMapRepository
import app.aisle.data.SeenProduct
import app.aisle.data.Settings
import app.aisle.data.SettingsRepository
import app.aisle.data.StoreMapRepository
import app.aisle.data.db.AisleDatabase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.util.Collections

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ListViewModelTest {
    private lateinit var db: AisleDatabase
    private lateinit var repo: RoomShoppingRepository
    private lateinit var shelves: RoomStoreMapRepository
    private val settings = FakeSettings()
    private val watching = CoroutineScope(Dispatchers.Unconfined + Job())
    private val models = mutableListOf<ListViewModel>()
    private var now = 1_000L
    private var uptime = 1_000L

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AisleDatabase::class.java).build()
        repo = RoomShoppingRepository(db) { now }
        shelves = RoomStoreMapRepository(db) { now }
    }

    @After
    fun tearDown() {
        // Whatever still reads when the storage closes would fail, and be blamed on the next test.
        runBlocking { for (scope in models.map { it.viewModelScope } + watching) scope.coroutineContext.job.cancelAndJoin() }
        db.close()
        Dispatchers.resetMain()
    }

    /** Patient, so that a slow machine still has the map in time. */
    private fun open(
        saved: SavedStateHandle = SavedStateHandle(),
        storeMap: StoreMapRepository = shelves,
        patienceMillis: Long = 3_000,
        buildMap: (List<TripTrace>, Long) -> StoreMap = StoreMapper::build,
    ) = ListViewModel(repo, storeMap, settings, saved, clock = { now }, uptime = { uptime }, patienceMillis = patienceMillis, buildMap = buildMap)
        .also { model ->
            models += model
            watching.launch { model.state.collect {} }
        }

    private fun ListViewModel.await(what: (ListState.Ready) -> Boolean): ListState.Ready = runBlocking {
        try {
            withTimeout(5_000) { state.filterIsInstance<ListState.Ready>().first(what) }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError("never happened, last was ${state.value}", e)
        }
    }

    private fun shopWith(vararg names: String) = runBlocking {
        repo.addStore("Corner Shop")
        for (name in names) {
            now += 1
            repo.addItem(name)
        }
    }

    private fun walk(vararg goods: Pair<String, Long?>) = runBlocking {
        for ((name, price) in goods) {
            now += 60_000
            repo.tick(repo.addItem(name), price)
        }
        now += 60_000
        repo.finishTrip(keepUnticked = true)
    }

    private fun ListViewModel.tickNamed(name: String) {
        uptime += 1_000
        now += 1_000
        tick(await { ready -> ready.toGet.any { it.name == name } }.toGet.first { it.name == name }.id)
        await { ready -> ready.trolley.any { it.name == name } }
    }

    private val ListState.Ready.names get() = toGet.map { it.name }

    @Test
    fun `before the first shop it asks for one, and the shop opens an empty list`() = runBlocking {
        val model = open()
        withTimeout(5_000) { model.state.first { it == ListState.NoShop } }
        model.addFirstShop("  ")
        model.addFirstShop("Corner Shop")
        model.addFirstShop("Corner Shop")
        assertEquals("Corner Shop", model.await { it.isEmpty }.shop.name)
        model.type("milk")
        model.add()
        assertEquals("a double tap does not make it twice", 1, model.await { it.toGet.size == 1 }.shops.size)
    }

    @Test
    fun `typed items are added with their quantity and the field is ready for the next`() {
        shopWith()
        val model = open()
        model.await { true }
        model.type("2 milk, bread")
        model.add()
        assertEquals("", model.draft)
        val ready = model.await { it.toGet.size == 2 && it.added.isNotEmpty() }
        assertEquals(listOf("Milk" to 2, "Bread" to 1), ready.toGet.map { it.name to it.quantity })
        assertEquals(ready.toGet.map { it.id }.toSet(), ready.added)
        model.type("eggs")
        model.type("eggs\n")
        assertEquals("", model.draft)
        model.await { it.toGet.size == 3 }
        model.addedShown()
        model.await { it.added.isEmpty() }
    }

    @Test
    fun `suggestions follow what is being typed and take its quantity`() {
        shopWith()
        walk("Milk" to 120, "Mince" to 400, "Bread" to 110)
        val model = open()
        model.await { it.suggestions.size == 3 }
        model.type("rice, 2 mi")
        assertEquals(setOf("Milk", "Mince"), model.await { it.suggestions.size == 2 }.suggestions.toSet())
        model.addSuggestion("Milk")
        val ready = model.await { it.toGet.size == 2 }
        assertEquals(setOf("Rice" to 1, "Milk" to 2), ready.toGet.map { it.name to it.quantity }.toSet())
        assertEquals("", model.draft)
        assertEquals(setOf("Mince", "Bread"), model.await { it.suggestions.size == 2 && "Milk" !in it.suggestions }.suggestions.toSet())
    }

    @Test
    fun `a suggestion that starts with the number that was typed is one thing`() {
        shopWith()
        walk("12 eggs" to 260)
        val model = open()
        model.await { it.suggestions.size == 1 }
        model.type("12 e")
        assertEquals(listOf("12 eggs"), model.await { it.suggestions.isNotEmpty() }.suggestions)
        model.addSuggestion("12 eggs")
        assertEquals("12 eggs" to 1, model.await { it.toGet.size == 1 }.toGet.single().let { it.name to it.quantity })
    }

    @Test
    fun `one tap puts an item in the trolley and offers last time's price`() {
        shopWith()
        walk("Milk" to 120)
        runBlocking { repo.addItem("Milk") }
        val model = open()
        model.tickNamed("Milk")
        val ready = model.await { it.pad != null }
        assertEquals(120L, ready.pad!!.pad.amount)
        assertTrue(ready.trolley.single().priceIsRemembered)
        assertEquals(120L, ready.totals.inCartCents)
        model.savePad()
        assertNull(model.await { !it.trolley.single().priceIsRemembered }.pad)
    }

    @Test
    fun `ticking one thing after another never needs the pad`() {
        shopWith("Milk", "Bread", "Eggs")
        val model = open()
        for (name in listOf("Milk", "Bread", "Eggs")) model.tickNamed(name)
        val ready = model.await { it.isAllPicked }
        assertEquals(listOf("Eggs", "Bread", "Milk"), ready.trolley.map { it.name })
        assertEquals(3, ready.totals.inCartWithoutPrice)
        assertEquals("Eggs", ready.pad!!.item.name)
    }

    @Test
    fun `a typed price is kept when the next thing is ticked`() {
        shopWith("Milk", "Bread")
        val model = open()
        model.tickNamed("Milk")
        for (digit in listOf(1, 3, 5)) model.changePad { it.digit(digit) }
        model.tickNamed("Bread")
        val milk = model.await { ready -> ready.trolley.any { it.priceCents == 135L } }.trolley.last()
        assertEquals("Milk", milk.name)
        assertEquals(false, milk.priceIsRemembered)
    }

    @Test
    fun `a typed price is kept without ticking again what was put back on the map meanwhile`() {
        shopWith("Milk", "Bread")
        val model = open()
        model.tickNamed("Milk")
        for (digit in listOf(1, 3, 5)) model.changePad { it.digit(digit) }
        val milk = model.await { it.trolley.isNotEmpty() }.trolley.single()
        runBlocking { repo.untick(milk.id) }
        model.await { it.trolley.isEmpty() }
        model.tickNamed("Bread")
        val after = model.await { ready -> (ready.toGet + ready.trolley).any { it.priceCents == 135L } }
        assertEquals(listOf("Milk") to listOf("Bread"), after.names to after.trolley.map { it.name })
    }

    @Test
    fun `the second tap of a double tap does not tick the row that moved up`() {
        shopWith("Milk", "Bread")
        val model = open()
        val (milk, bread) = model.await { it.toGet.size == 2 }.toGet
        model.tick(milk.id)
        uptime += 100
        model.tick(bread.id)
        assertEquals(listOf("Bread"), model.await { it.trolley.isNotEmpty() }.names)
        uptime += 400
        model.tick(bread.id)
        model.await { it.isAllPicked }
    }

    @Test
    fun `an offer is saved without turning last time's price into a fact`() {
        shopWith()
        walk("Milk" to 175)
        runBlocking { repo.addItem("Milk", quantity = 2) }
        val model = open()
        model.tickNamed("Milk")
        model.changePad { it.toggleOffer().digit(3).digit(0).digit(0) }
        model.savePad()
        val ready = model.await { it.trolley.single().multiBuy != null }
        assertEquals(MultiBuy(2, 300), ready.trolley.single().multiBuy)
        assertTrue(ready.trolley.single().priceIsRemembered)
        assertEquals(300L, ready.totals.inCartCents)
    }

    @Test
    fun `a single price typed before the offer is kept for the odd ones`() {
        shopWith("Milk")
        val model = open()
        model.tickNamed("Milk")
        model.changePad { it.digit(2).digit(0).digit(0).toggleOffer().moreForOffer().digit(5).digit(0).digit(0) }
        model.savePad()
        val milk = model.await { it.trolley.single().multiBuy != null }.trolley.single()
        assertEquals(MultiBuy(3, 500) to 200L, milk.multiBuy to milk.priceCents)
        assertEquals(false, milk.priceIsRemembered)
    }

    @Test
    fun `saving one price for something on offer ends the offer`() {
        shopWith()
        runBlocking { repo.addItem("Milk", 2, 175, MultiBuy(2, 300)) }
        val model = open()
        model.tickNamed("Milk")
        assertEquals(300L, model.await { it.pad != null }.totals.inCartCents)
        model.changePad { it.toggleOffer() }
        model.savePad()
        val ready = model.await { it.trolley.single().multiBuy == null }
        assertEquals(175L, ready.trolley.single().priceCents)
        assertEquals(350L, ready.totals.inCartCents)
    }

    @Test
    fun `removing an offer leaves last time's price`() {
        shopWith()
        walk("Milk" to 175)
        addAll("Milk")
        val model = open()
        model.tickNamed("Milk")
        model.changePad { it.toggleOffer().digit(3).digit(0).digit(0) }
        model.savePad()
        val milk = model.await { it.trolley.single().multiBuy != null }.trolley.single()
        model.openPad(milk.id)
        model.changePad { it.erase() }
        model.savePad()
        val after = model.await { it.trolley.single().multiBuy == null }.trolley.single()
        assertEquals(175L to true, after.priceCents to after.priceIsRemembered)
    }

    @Test
    fun `a typed price is kept when the receipt is checked, and the pad is closed`() {
        shopWith("Milk")
        val model = open()
        model.tickNamed("Milk")
        model.changePad { it.digit(1).digit(3).digit(5) }
        model.open(ListSheet.FinishTrip)
        model.checkReceipt()
        val ready = model.await { it.trolley.single().priceCents == 135L }
        assertNull(ready.pad)
        assertNull(ready.sheet)
    }

    @Test
    fun `a price can be fixed, removed, and the item put back where it was`() {
        shopWith()
        walk("Bananas" to 90, "Milk" to 120, "Ice cream" to 300)
        runBlocking { for (name in listOf("Ice cream", "Milk", "Bananas")) repo.addItem(name) }
        val model = open()
        assertEquals(listOf("Bananas", "Milk", "Ice cream"), model.await { it.toGet.size == 3 }.names)
        model.tickNamed("Milk")
        val milk = model.await { it.trolley.size == 1 }.trolley.single()
        model.openPad(milk.id)
        model.changePad { it.digit(9).digit(9) }
        model.savePad()
        model.await { it.trolley.single().priceCents == 99L }
        model.openPad(milk.id)
        model.changePad { it.erase() }
        model.savePad()
        model.await { it.trolley.single().priceCents == null }
        model.openPad(milk.id)
        model.putBack(milk.id)
        val ready = model.await { it.trolley.isEmpty() }
        assertEquals(listOf("Bananas", "Milk", "Ice cream"), ready.names)
        assertNull(ready.pad)
    }

    @Test
    fun `the order holds still while ticking and sorts again when something is added`() {
        shopWith()
        walk("Bananas" to 90, "Bread" to 110, "Milk" to 120, "Ice cream" to 300)
        runBlocking { for (name in listOf("Ice cream", "Milk", "Bananas")) repo.addItem(name) }
        val model = open()
        model.tickNamed("Ice cream")
        assertEquals(listOf("Bananas", "Milk"), model.await { it.toGet.size == 2 }.names)
        model.type("bread")
        model.add()
        assertEquals(listOf("Bananas", "Bread", "Milk"), model.await { it.toGet.size == 3 }.names)
    }

    private fun scan(vararg names: String) = runBlocking {
        now += 60_000
        shelves.sawOnShelf(names.map { SeenProduct(it, null) })
        Unit
    }

    /** One trip past bananas, milk and ice cream, with a look at the shelf in between that has the Krave. */
    private fun walkPastKrave() {
        shopWith()
        runBlocking { repo.tick(repo.addItem("Bananas"), null) }
        scan("Kelloggs Krave", "Shreddies")
        walk("Milk" to null, "Ice cream" to null)
    }

    private fun addAll(vararg names: String) = runBlocking { for (name in names) repo.addItem(name) }

    /** Every order the rows were shown in, without repeats. */
    private fun ListViewModel.ordersShown(): List<List<String>> {
        val shown = Collections.synchronizedList(mutableListOf<List<String>>())
        watching.launch { state.filterIsInstance<ListState.Ready>().map { it.names }.distinctUntilChanged().collect { shown += it } }
        return shown
    }

    /** Adds things until the map that is being drawn in the background has been used. */
    private fun ListViewModel.addUntil(what: (List<String>) -> Boolean) {
        for (i in 1..50) {
            addAll("Thing $i")
            if (what(await { "Thing $i" in it.names }.names)) return
            Thread.sleep(20)
        }
        throw AssertionError("never happened, last was ${state.value}")
    }

    private fun List<String>.known() = filter { !it.startsWith("Thing") }

    @Test
    fun `something never bought is listed where a shelf scan saw it`() {
        walkPastKrave()
        addAll("Ice cream", "Krave", "Milk", "Bananas")
        assertEquals(listOf("Bananas", "Krave", "Milk", "Ice cream"), open().await { it.toGet.size == 4 }.names)
    }

    @Test
    fun `a shelf scan moves nothing until something is added`() {
        shopWith()
        walk("Bananas" to null, "Milk" to null, "Ice cream" to null)
        addAll("Krave", "Bananas", "Ice cream")
        val model = open()
        val before = listOf("Bananas", "Ice cream", "Krave")
        assertEquals(before, model.await { it.toGet.size == 3 }.names)
        val shown = model.ordersShown()
        scan("Bananas", "Kelloggs Krave")
        // Long enough for the new map to be drawn; a slow machine can only make this miss a mistake, not see one.
        Thread.sleep(500)
        val after = listOf("Bananas", "Krave", "Ice cream")
        model.addUntil { it.known() == after }
        assertEquals(listOf(before), shown.toList().filter { names -> names.none { it.startsWith("Thing") } })
    }

    @Test
    fun `a map that takes long does not hold the list up and moves nothing when it is there`() {
        walkPastKrave()
        addAll("Ice cream", "Krave", "Bananas")
        val isReady = CompletableDeferred<Unit>()
        val slow = object : StoreMapRepository by shelves {
            override fun traces(storeId: Long) = shelves.traces(storeId).onStart { isReady.await() }
        }
        val model = open(storeMap = slow, patienceMillis = 100)
        val before = listOf("Bananas", "Ice cream", "Krave")
        assertEquals(before, model.await { it.toGet.size == 3 }.names)
        val shown = model.ordersShown()
        model.tickNamed("Bananas")
        isReady.complete(Unit)
        val after = listOf("Krave", "Ice cream")
        model.addUntil { it.known() == after }
        assertEquals(listOf(before, before.drop(1)), shown.toList().filter { names -> names.none { it.startsWith("Thing") } })
    }

    @Test
    fun `a map that cannot be drawn leaves the list in its ordinary order and is logged without names`() {
        walkPastKrave()
        addAll("Ice cream", "Krave", "Bananas")
        ShadowLog.clear()
        val model = open(buildMap = { _, _ -> throw NoSuchElementException("Krave is nowhere") })
        assertEquals(listOf("Bananas", "Ice cream", "Krave"), model.await { it.toGet.size == 3 }.names)
        model.tickNamed("Bananas")
        addAll("Milk")
        assertEquals("it goes on after that", listOf("Milk", "Ice cream", "Krave"), model.await { it.toGet.size == 3 && "Milk" in it.names }.names)
        val logged = ShadowLog.getLogsForTag("Aisle")
        assertTrue(logged.any { "NoSuchElementException" in it.msg })
        assertTrue(logged.none { "Krave" in it.msg || it.throwable != null })
    }

    @Test
    fun `a map that cannot be used to sort by leaves the list in its ordinary order`() {
        walkPastKrave()
        addAll("Ice cream", "Krave", "Bananas")
        val torn = object : AbstractList<MapSection>() {
            override val size get() = 1
            override fun get(index: Int) = error("torn")
        }
        val model = open(buildMap = { _, _ -> StoreMap(torn, null, 1) })
        assertEquals(listOf("Bananas", "Ice cream", "Krave"), model.await { it.toGet.size == 3 }.names)
    }

    @Test
    fun `each shop has its own map`() {
        walkPastKrave()
        addAll("Ice cream", "Krave", "Bananas")
        val model = open()
        val seen = listOf("Bananas", "Krave", "Ice cream")
        assertEquals(seen, model.await { it.toGet.size == 3 }.names)
        val corner = model.await { true }.shop.id
        model.addShop("Big Barn")
        assertEquals(listOf("Ice cream", "Krave", "Bananas"), model.await { it.shop.name == "Big Barn" }.names)
        model.switchShop(corner)
        assertEquals(seen, model.await { it.shop.id == corner }.names)
    }

    @Test
    fun `totals follow the limit and count what has no price`() {
        shopWith("Bread")
        walk("Milk" to 1_200)
        runBlocking { repo.addItem("Milk", quantity = 2) }
        settings.state.update { it.copy(limitCents = 2_000) }
        val model = open()
        val before = model.await { it.toGet.size == 2 && it.totals.limitCents != null }
        assertEquals(2_400L, before.totals.projectedCents)
        assertEquals(400L, before.totals.projectedOverLimitCents)
        assertEquals(1, before.withoutPrice)
        model.tickNamed("Milk")
        assertEquals(400L, model.await { it.trolley.size == 1 }.totals.overLimitCents)
    }

    @Test
    fun `a deleted item can be brought back to its place`() {
        shopWith("Milk", "Bread", "Eggs")
        val model = open()
        val bread = model.await { it.toGet.size == 3 }.toGet[1]
        model.open(ListSheet.EditItem(bread.id))
        model.deleteItem(bread.id)
        val gone = model.await { it.toGet.size == 2 && it.notice != null }
        assertNull(gone.sheet)
        assertEquals(Notice.Deleted(bread), gone.notice)
        model.undoDelete()
        assertEquals(listOf("Milk", "Bread", "Eggs"), model.await { it.toGet.size == 3 && it.notice == null }.names)
    }

    @Test
    fun `an item can be renamed and its quantity changed`() {
        shopWith("Mlik")
        val model = open()
        val id = model.await { it.toGet.size == 1 }.toGet.single().id
        model.open(ListSheet.EditItem(id))
        model.await { it.sheet != null }
        model.saveItem(id, " Milk ", 3)
        val ready = model.await { it.toGet.single().quantity == 3 }
        assertEquals("Milk", ready.toGet.single().name)
        assertNull(ready.sheet)
    }

    @Test
    fun `finishing keeps what was not ticked if asked and says what the trip came to`() {
        shopWith("Milk", "Bread")
        val model = open()
        model.tickNamed("Milk")
        model.changePad { it.digit(1).digit(2).digit(0) }
        model.finishTrip(keepUnticked = true)
        val ready = model.await { it.notice != null && it.trolley.isEmpty() }
        assertEquals(Notice.Finished(1, 120), ready.notice)
        assertEquals(listOf("Bread"), ready.names)
        model.tickNamed("Bread")
        model.finishTrip(keepUnticked = false)
        assertTrue(model.await { it.isEmpty }.isEmpty)
    }

    @Test
    fun `shops can be added, switched, renamed and deleted but never the last`() {
        shopWith("Milk")
        val model = open()
        val corner = model.await { true }.shop.id
        model.deleteShop(corner)
        model.addShop("Big Barn")
        val there = model.await { it.shop.name == "Big Barn" && it.shops.size == 2 }
        assertEquals("the list comes along", listOf("Milk"), there.names)
        model.renameShop(there.shop.id, "Bigger Barn")
        model.await { it.shop.name == "Bigger Barn" }
        model.switchShop(corner)
        model.await { it.shop.id == corner }
        model.open(ListSheet.DeleteShop(corner))
        model.await { it.sheet == ListSheet.DeleteShop(corner) }
        model.deleteShop(corner)
        val after = model.await { it.shops.size == 1 }
        assertEquals("Bigger Barn", after.shop.name)
        assertEquals(ListSheet.Shops, after.sheet)
        assertEquals(listOf("Milk"), after.names)
    }

    @Test
    fun `another shop in the middle of a trip asks first, and moving on ends the trip here`() {
        shopWith("Milk", "Bread")
        val (corner, barn) = runBlocking { repo.activeTrip.first()!!.store.id to repo.addStore("Big Barn") }
        val model = open()
        model.tickNamed("Milk")
        model.changePad { it.digit(1).digit(2).digit(0) }
        model.switchShop(corner)
        assertNull("this is where they are", model.await { it.sheet == null }.sheet)
        model.switchShop(barn)
        assertEquals("Corner Shop", model.await { it.sheet == ListSheet.ChangeShop(barn) }.shop.name)
        model.moveOn(barn)
        val there = model.await { it.shop.id == barn && it.notice != null }
        assertEquals(listOf("Bread"), there.names)
        assertEquals(Notice.Finished(1, 120), there.notice)
        assertNull(there.sheet)
        assertNull(there.pad)
        assertTrue(there.trolley.isEmpty())
        assertEquals(listOf("milk"), runBlocking { repo.history(corner).first() }.single().ticks.map { it.itemKey })
    }

    @Test
    fun `when the shop was wrong the whole trip goes to the right one`() {
        shopWith("Milk", "Bread")
        val (corner, barn) = runBlocking { repo.activeTrip.first()!!.store.id to repo.addStore("Big Barn") }
        scan("Custard")
        val model = open()
        model.await { it.toGet.size == 2 }
        model.switchShop(barn)
        model.await { it.sheet == ListSheet.ChangeShop(barn) }
        model.correctShop(barn)
        val there = model.await { it.shop.id == barn && it.sheet == null }
        assertEquals(setOf("Milk", "Bread"), there.names.toSet())
        assertEquals(0 to 1, runBlocking { shelves.traces(corner).first().size to shelves.traces(barn).first().size })
    }

    @Test
    fun `when the shop was wrong, the prices typed there count for the right one`() {
        shopWith()
        walk("Milk" to 145)
        addAll("Milk")
        val (corner, barn) = runBlocking { repo.activeTrip.first()!!.store.id to repo.addStore("Big Barn") }
        val model = open()
        model.tickNamed("Milk")
        model.changePad { it.erase().digit(1).digit(9).digit(9) }
        model.savePad()
        model.await { it.trolley.singleOrNull()?.priceCents == 199L }
        model.correctShop(barn)
        model.await { it.shop.id == barn }
        model.finishTrip(keepUnticked = false)
        model.await { it.trolley.isEmpty() }
        val prices = runBlocking {
            listOf(barn, corner).map { shop ->
                repo.switchStore(shop)
                repo.suggestions("Milk").single().lastPriceCents
            }
        }
        assertEquals(listOf(199L, 145L), prices)
    }

    @Test
    fun `a shop added in the middle of a trip asks the same and stays when the answer is neither`() {
        shopWith("Milk", "Bread")
        val model = open()
        model.tickNamed("Milk")
        model.addShop("Big Barn")
        val asked = model.await { it.sheet is ListSheet.ChangeShop }
        assertEquals("Corner Shop", asked.shop.name)
        assertEquals(asked.shops.last().id, (asked.sheet as ListSheet.ChangeShop).id)
        model.open(null)
        val after = model.await { it.sheet == null }
        assertEquals("Corner Shop", after.shop.name)
        assertEquals(listOf("Corner Shop", "Big Barn"), after.shops.map { it.name })
        assertEquals(listOf("Milk"), after.trolley.map { it.name })
    }

    @Test
    fun `a half typed item, price and open sheet survive the app being closed`() {
        shopWith("Milk", "Bread")
        val saved = SavedStateHandle()
        val first = open(saved)
        first.tickNamed("Milk")
        first.changePad { it.digit(1).digit(3) }
        first.type("2 egg")
        first.toggleTrolley()
        val again = open(saved)
        assertEquals("2 egg", again.draft)
        val ready = again.await { it.pad != null }
        assertEquals(13L, ready.pad!!.pad.amount)
        assertEquals("Milk", ready.pad!!.item.name)
        assertEquals(false, ready.isTrolleyOpen)
        first.closePad()
        first.open(ListSheet.FinishTrip)
        assertEquals(ListSheet.FinishTrip, open(saved).await { it.sheet != null }.sheet)
    }

    private fun mostPages(count: Int) = db.openHelper.writableDatabase.query("PRAGMA max_page_count = $count").use { it.moveToFirst() }

    @Test
    fun `a full phone is said when something cannot be saved, and the list goes on`() {
        shopWith("Milk")
        val model = open()
        model.await { it.toGet.size == 1 }
        mostPages(1)
        model.type("bread " + "x".repeat(50_000))
        model.add()
        assertEquals(Notice.NotSaved, model.await { it.notice != null }.notice)
        mostPages(100_000)
        model.type("eggs")
        model.add()
        assertEquals(setOf("Milk", "Eggs"), model.await { it.toGet.size == 2 }.names.toSet())
    }

    @Test
    fun `on a full phone all that was typed is added or none of it, and then it stays in the field`() {
        shopWith("Milk")
        val model = open()
        model.await { it.toGet.size == 1 }
        val typed = "2 eggs, bread " + "x".repeat(50_000)
        mostPages(1)
        model.type(typed)
        model.add()
        assertEquals(Notice.NotSaved, model.await { it.notice != null }.notice)
        assertEquals(listOf("Milk"), runBlocking { repo.activeTrip.first()!!.items.map { it.name } })
        assertEquals(typed, model.draft)
        mostPages(100_000)
        model.add()
        assertEquals(listOf(1, 2, 1), model.await { it.toGet.size == 3 }.toGet.map { it.quantity })
        assertEquals("", model.draft)
    }

    @Test
    fun `a tick that a full phone refused leaves no pad open`() {
        shopWith("Milk")
        val model = open()
        val milk = model.await { it.toGet.size == 1 }.toGet.single()
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER full BEFORE UPDATE ON trip_items BEGIN SELECT RAISE(FAIL, 'full'); END")
        uptime += 1_000
        model.tick(milk.id)
        assertNull(model.await { it.notice == Notice.NotSaved && it.pad == null }.pad)
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER full")
        model.tickNamed("Milk")
        assertEquals(milk.id, model.await { it.pad != null }.pad!!.item.id)
    }

    @Test
    fun `an offer counts for every pack in the trolley, whichever line it is on`() {
        shopWith()
        runBlocking {
            val offer = MultiBuy(3, 400)
            repo.tick(repo.addItem("Soup", 1), 150, offer)
            repo.tick(repo.addItem("Soup", 2), null)
        }
        val model = open()
        assertEquals(400L, model.await { it.trolley.size == 2 }.totals.inCartCents)
        model.finishTrip(keepUnticked = false)
        assertEquals(Notice.Finished(2, 400), model.await { it.notice != null }.notice)
    }

    @Test
    fun `a sheet about something that is gone does not open`() {
        shopWith("Milk")
        val saved = SavedStateHandle()
        val model = open(saved)
        model.open(ListSheet.EditItem(99))
        assertNull(model.await { it.toGet.size == 1 }.sheet)
        model.open(ListSheet.DeleteShop(model.await { true }.shop.id))
        assertNull("the last shop cannot go", model.await { true }.sheet)
    }

    private class FakeSettings : SettingsRepository {
        val state = MutableStateFlow(Settings())
        override val settings = state
        override suspend fun setProfile(p: DietProfile) = state.update { it.copy(profile = p) }
        override suspend fun setLimit(cents: Long?) = state.update { it.copy(limitCents = cents) }
        override suspend fun setCurrencySymbol(s: String) = state.update { it.copy(currencySymbol = s) }
        override suspend fun setDietNoticeSeen() = state.update { it.copy(dietNoticeSeen = true) }
        override suspend fun setStepTracking(on: Boolean) = state.update { it.copy(stepTracking = on) }
    }
}
