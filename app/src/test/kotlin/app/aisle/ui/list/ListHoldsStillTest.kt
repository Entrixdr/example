package app.aisle.ui.list

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.aisle.core.diet.DietProfile
import app.aisle.data.RoomShoppingRepository
import app.aisle.data.RoomStoreMapRepository
import app.aisle.data.SeenProduct
import app.aisle.data.Settings
import app.aisle.data.SettingsRepository
import app.aisle.data.StoreMapRepository
import app.aisle.data.db.AisleDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Collections
import kotlin.random.Random

/** Rows only change places when something is added or renamed, or with another trip or shop, and then once. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ListHoldsStillTest {
    private lateinit var db: AisleDatabase
    private lateinit var repo: RoomShoppingRepository
    private lateinit var shelves: RoomStoreMapRepository
    private val main = UnconfinedTestDispatcher()
    private val screen = CoroutineScope(Dispatchers.Unconfined + Job())
    private var now = 1_000L
    private var uptime = 1_000L

    @Before
    fun setUp() {
        Dispatchers.setMain(main)
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AisleDatabase::class.java).build()
        repo = RoomShoppingRepository(db) { now }
        shelves = RoomStoreMapRepository(db) { now }
        runBlocking { repo.addStore("Corner Shop") }
        // The first trip: bananas, bread, cereals on a shelf that was only looked at, milk and ice cream.
        add("Bananas", "Bread", "Milk", "Ice cream")
        tick("Bananas", "Bread")
        scan("Kelloggs Krave", "Shreddies", "Weetabix")
        tick("Milk", "Ice cream")
        runBlocking { repo.finishTrip(keepUnticked = false) }
    }

    @After
    fun tearDown() {
        screen.cancel()
        db.close()
        Dispatchers.resetMain()
    }

    private fun add(vararg names: String) = runBlocking { for (name in names) repo.addItem(name).also { now += 1 } }

    private fun tick(vararg names: String) = runBlocking {
        for (name in names) {
            now += 60_000
            repo.tick(repo.activeTrip.first()!!.items.first { it.name == name && it.pickedAtMillis == null }.id, null)
        }
    }

    private fun scan(vararg names: String) = runBlocking {
        now += 60_000
        shelves.sawOnShelf(names.map { SeenProduct(it, null) })
        Unit
    }

    /** Patient, so that a slow machine still has the map in time. */
    private fun model(saved: SavedStateHandle = SavedStateHandle(), storeMap: StoreMapRepository = shelves, clock: () -> Long = { now }) =
        ListViewModel(repo, storeMap, NoSettings, saved, clock, uptime = { uptime }, patienceMillis = 3_000)

    /** The list on the screen, and every order it was in. */
    private inner class Shown(val model: ListViewModel) {
        val states: MutableList<ListState.Ready> = Collections.synchronizedList(mutableListOf())
        private val watching = screen.launch { model.state.collect { state -> if (state is ListState.Ready) states += state } }

        val rows get() = states.last().toGet
        val names get() = rows.map { it.name }
        /** Without repeats. */
        val orders get() = states.toList().map { ready -> ready.toGet.map { it.name } }.let { all -> all.take(1) + all.zipWithNext().filter { (a, b) -> a != b }.map { it.second } }

        fun await(what: (ListState.Ready) -> Boolean): Shown {
            repeat(500) {
                if (states.lastOrNull()?.let(what) == true) return this
                Thread.sleep(10)
            }
            throw AssertionError("never happened, last was ${model.state.value}")
        }

        fun await(vararg names: String) = await { ready -> ready.toGet.map { it.name }.toSet() == names.toSet() }

        /** Goes to another screen for long enough that nothing is followed any more. */
        fun leave() {
            watching.cancel()
            main.scheduler.advanceTimeBy(6_000)
        }
    }

    private fun show(model: ListViewModel = model()) = Shown(model)

    /** Long enough for a map to be drawn; a slow machine can only make a test miss a mistake, not see one. */
    private fun drawMap() = Thread.sleep(400)

    @Test
    fun `what is added from a shelf that was just scanned stands where it was scanned`() {
        add("Bananas", "Bread", "Milk", "Ice cream")
        val model = model()
        show(model).await("Bananas", "Bread", "Milk", "Ice cream").leave()
        tick("Bananas", "Bread")
        scan("Bisto Granules", "Oxo Cubes")
        add("Bisto Granules")
        tick("Milk")
        val back = show(model).await("Bisto Granules", "Ice cream")
        assertEquals(listOf("Bisto Granules", "Ice cream"), back.names)
        drawMap()
        assertEquals("it has not moved since", listOf("Bisto Granules", "Ice cream"), back.names)
    }

    @Test
    fun `coming back does not wait for a map that never comes`() {
        add("Ice cream", "Krave", "Milk", "Bananas")
        var isStuck = false
        val sticky = object : StoreMapRepository by shelves {
            override fun traces(storeId: Long) = if (isStuck) flow { awaitCancellation() } else shelves.traces(storeId)
        }
        val model = model(storeMap = sticky)
        show(model).await("Ice cream", "Krave", "Milk", "Bananas").leave()
        isStuck = true
        tick("Bananas")
        add("Shreddies")
        val back = show(model).await("Ice cream", "Krave", "Milk", "Shreddies")
        assertEquals("it goes by the map from before", listOf("Krave", "Shreddies", "Milk", "Ice cream"), back.names)
    }

    @Test
    fun `finishing a trip sorts what is kept once`() {
        for (round in 1..4) {
            add("Ice cream", "Krave", "Milk", "Bananas", "Bread")
            val shown = show().await("Ice cream", "Krave", "Milk", "Bananas", "Bread")
            // Learned the other way round this time.
            for (name in listOf("Bread", "Bananas")) {
                now += 60_000
                uptime += 1_000
                shown.model.tick(shown.rows.first { it.name == name }.id)
                shown.await { ready -> ready.trolley.any { it.name == name } }
            }
            add("Bananas", "Bread")
            shown.await("Ice cream", "Krave", "Milk", "Bananas", "Bread")
            val from = shown.states.size - 1
            shown.model.finishTrip(keepUnticked = true)
            shown.await { it.notice != null }
            drawMap()
            val orders = shown.states.toList().drop(from).map { ready -> ready.toGet.map { it.name } }.distinct()
            assertTrue("round $round: $orders", orders.size <= 2)
            shown.leave()
            runBlocking { repo.finishTrip(keepUnticked = false) }
        }
    }

    @Test
    fun `an app that was closed shows the list in one order only`() {
        add("Ice cream", "Krave", "Milk", "Bananas")
        val saved = SavedStateHandle()
        val first = show(model(saved)).await("Ice cream", "Krave", "Milk", "Bananas")
        assertEquals(listOf("Bananas", "Krave", "Milk", "Ice cream"), first.names)
        first.leave()
        val again = show(model(saved)).await("Ice cream", "Krave", "Milk", "Bananas")
        drawMap()
        assertEquals(listOf(first.names), again.orders)
    }

    @Test
    fun `leaving and coming back moves nothing, whatever was scanned and ticked meanwhile`() {
        add("Ice cream", "Vimto", "Milk", "Bananas")
        val model = model()
        val first = show(model).await("Ice cream", "Vimto", "Milk", "Bananas")
        val before = first.names
        first.leave()
        scan("Bananas", "Vimto")
        tick("Bananas")
        val back = show(model).await("Ice cream", "Vimto", "Milk")
        drawMap()
        assertEquals(listOf(before, before - "Bananas"), back.orders)
    }

    @Test
    fun `another shop shows its own order at once and only that`() {
        add("Ice cream", "Krave", "Milk", "Bananas")
        val shown = show().await("Ice cream", "Krave", "Milk", "Bananas")
        val here = shown.names
        val corner = shown.states.last().shop.id
        shown.model.addShop("Big Barn")
        shown.await { it.shop.name == "Big Barn" }
        drawMap()
        shown.model.switchShop(corner)
        shown.await { it.shop.id == corner }
        drawMap()
        assertEquals(listOf(here, listOf("Ice cream", "Krave", "Milk", "Bananas"), here), shown.orders)
    }

    @Test
    fun `nothing is sorted or drawn on the main thread`() {
        add("Ice cream", "Krave", "Milk", "Bananas")
        val threads = Collections.synchronizedSet(mutableSetOf<String>())
        val shown = show(model(clock = { threads += Thread.currentThread().name; now })).await("Ice cream", "Krave", "Milk", "Bananas")
        scan("Bananas", "Vimto")
        drawMap()
        add("Vimto")
        shown.await("Ice cream", "Krave", "Milk", "Bananas", "Vimto")
        assertTrue("$threads", threads.isNotEmpty() && threads.all { "DefaultDispatcher" in it })
    }

    @Test
    fun `any mix of scanning, ticking, putting back, deleting and bringing back leaves the rows in their order`() {
        val goods = listOf("Bananas", "Bread", "Milk", "Ice cream", "Krave", "Vimto", "Shreddies", "Porridge", "Bisto Granules", "Butter", "Tea bags")
        for (seed in 1..2) {
            val random = Random(seed)
            add(*goods.shuffled(random).toTypedArray())
            val shown = show().await(*goods.toTypedArray())
            repeat(60) { step ->
                val before = shown.states.last()
                val from = shown.states.size - 1
                uptime += 1_000
                now += 20_000
                val what = random.nextInt(9)
                when (what) {
                    0, 1 -> scan(*goods.shuffled(random).take(4).toTypedArray())
                    2, 3 -> before.toGet.randomOrNull(random)?.let { item ->
                        shown.model.tick(item.id)
                        shown.await { ready -> ready.trolley.any { it.id == item.id } }
                    }
                    4 -> before.trolley.randomOrNull(random)?.let { item ->
                        shown.model.putBack(item.id)
                        shown.await { ready -> ready.toGet.any { it.id == item.id } }
                    }
                    5 -> before.toGet.randomOrNull(random)?.let { item ->
                        shown.model.saveItem(item.id, item.name.uppercase(), item.quantity + 1)
                        shown.await { ready -> ready.toGet.any { it.id == item.id && it.quantity == item.quantity + 1 } }
                    }
                    6 -> before.toGet.randomOrNull(random)?.let { item ->
                        shown.model.deleteItem(item.id)
                        shown.await { ready -> ready.toGet.none { it.id == item.id } && ready.notice != null }
                        shown.model.undoDelete()
                        shown.await { ready -> ready.toGet.any { it.id == item.id } }
                    }
                    7 -> {
                        shown.model.type("Thing $step")
                        shown.model.add()
                        shown.await { ready -> ready.toGet.any { it.name == "Thing $step" } }
                    }
                    8 -> before.toGet.randomOrNull(random)?.let { item ->
                        shown.model.saveItem(item.id, "Other $step", 1)
                        shown.await { ready -> ready.toGet.any { it.name == "Other $step" } }
                    }
                }
                if (random.nextInt(5) == 0) drawMap()
                val orders = shown.states.toList().drop(from).map { ready -> ready.toGet.map { it.id } }
                val kept = orders.first().filter { it in orders.last() }
                val moves = orders.map { ids -> ids.filter { it in kept } }.filter { it.size == kept.size }.distinct().size - 1
                assertTrue("seed $seed, step $step, $what: $orders", moves <= if (what in 7..8) 1 else 0)
            }
            shown.leave()
            runBlocking { repo.finishTrip(keepUnticked = false) }
        }
    }

    private object NoSettings : SettingsRepository {
        override val settings = flowOf(Settings())
        override suspend fun setProfile(p: DietProfile) = Unit
        override suspend fun setLimit(cents: Long?) = Unit
        override suspend fun setCurrencySymbol(s: String) = Unit
        override suspend fun setDietNoticeSeen() = Unit
        override suspend fun setStepTracking(on: Boolean) = Unit
    }
}
