package app.aisle.ui.map

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.aisle.core.map.EverSeen
import app.aisle.core.map.ProductSearch
import app.aisle.core.map.SeenPlace
import app.aisle.core.map.StoreMap
import app.aisle.core.map.StoreMapper
import app.aisle.data.ListItem
import app.aisle.data.RoomAisleRepository
import app.aisle.data.RoomShoppingRepository
import app.aisle.data.RoomStoreMapRepository
import app.aisle.data.SeenProduct
import app.aisle.data.StoreMapRepository
import app.aisle.data.db.AisleDatabase
import app.aisle.ui.shelf.refusingWhenFull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class FindViewModelTest {
    private lateinit var db: AisleDatabase
    private lateinit var shopping: RoomShoppingRepository
    private lateinit var storeMap: RoomStoreMapRepository
    private lateinit var aisles: RoomAisleRepository
    private val watching = CoroutineScope(Dispatchers.Unconfined + Job())
    private val models = mutableListOf<FindViewModel>()
    private var isFull = false
    private var now = MadeUpShop.NOW
    private var shop = 0L
    private var three = 0L
    private var offers = 0L

    @Before
    fun setUp() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AisleDatabase::class.java).build()
        shopping = RoomShoppingRepository(db) { now }
        storeMap = RoomStoreMapRepository(db) { now }
        aisles = RoomAisleRepository(db)
        shop = shopping.addStore("Corner Shop")
        three = aisles.addAisle(shop, "Aisle 3")
        offers = aisles.addAisle(shop, "Offers")
    }

    @After
    fun tearDown() {
        runBlocking { for (scope in models.map { it.viewModelScope } + watching) scope.coroutineContext.job.cancelAndJoin() }
        db.close()
        Dispatchers.resetMain()
    }

    private val drawn: Flow<StoreMap> get() = storeMap.traces(shop).map { StoreMapper.build(it, now) }

    private fun open(saved: SavedStateHandle = SavedStateHandle(), map: Flow<StoreMap> = drawn, read: (EverSeen) -> ProductSearch = ::ProductSearch) =
        FindViewModel(shopping, refusingWhenFull<StoreMapRepository>(storeMap) { isFull }, aisles, map, saved, read) { now }.also { model ->
            models += model
            watching.launch { model.state.collect {} }
        }

    private fun FindViewModel.await(what: (FindState) -> Boolean): FindState = runBlocking {
        try {
            withTimeout(10_000) { state.first(what) }
        } catch (e: TimeoutCancellationException) {
            throw AssertionError("never happened, last was ${state.value}", e)
        }
    }

    private fun FindViewModel.ask(query: String): FindState {
        open()
        type(query)
        return await { it.answered?.query == query && it.shelves == Shelves.THERE }
    }

    private val FindState.names get() = answered!!.answers!!.found.map { it.name }

    private fun look(aisle: Long?, vararg names: String) = runBlocking {
        now += 60_000
        storeMap.sawOnShelf(names.map { SeenProduct(it, 150) }, aisleId = aisle)
    }

    private fun nextRound(days: Int = 1) {
        now += days * 86_400_000L
    }

    private fun baking() = look(three, "Cornflour 250g", "Plain flour", "Baking powder", "Caster sugar")

    @Test
    fun `it answers from the second letter on, with the section to light up`() {
        baking()
        val model = open()
        model.open()
        model.type("c")
        assertNull(model.await { it.isOpen && it.shelves == Shelves.THERE }.answered)
        val state = model.ask("co")
        assertEquals(listOf("Cornflour 250g"), state.names)
        val place = model.await { it.sections.isNotEmpty() && it.answered?.answers?.found?.first()?.place?.sectionId != null }.answered!!.answers!!.found.first().place
        assertEquals("Aisle 3", place.aisle!!.name)
        assertEquals(setOf(place.sectionId), model.state.value.sections.keys)
    }

    @Test
    fun `it answers while the map is still being drawn, and when it never will be`() {
        baking()
        val model = open(map = flow { })
        val found = model.ask("cornflour").answered!!.answers!!.found.single()
        assertEquals("Aisle 3" to null, found.place.aisle!!.name to found.place.sectionId)
    }

    @Test
    fun `what was only seen a moment ago is found without asking again`() {
        baking()
        val model = open()
        assertEquals(emptyList<String>(), model.ask("mustard").names)
        look(offers, "Mustard")
        model.await { it.names == listOf("Mustard") }
    }

    @Test
    fun `before anything is typed there are the aisles, in their order, with what is in them`() {
        baking()
        look(offers, "Cola 2L", "Popcorn")
        runBlocking {
            aisles.addAisle(shop, "Freezers")
            aisles.arrangeAisles(listOf(offers, three))
        }
        val model = open()
        val rows = model.await { state -> state.aisles.size == 3 && state.aisles.any { it.holds.isNotEmpty() } && state.shelves == Shelves.THERE }.aisles
        assertEquals(listOf("Offers" to 2, "Aisle 3" to 4, "Freezers" to 0), rows.map { it.aisle.name to it.products })
        assertTrue("$rows", rows[1].holds.isNotEmpty() && rows[2].holds.isEmpty())

        model.open()
        model.openAisle(three)
        val inside = model.await { it.aisle?.groups?.isNotEmpty() == true }.aisle!!
        assertEquals(listOf("Baking powder", "Caster sugar", "Cornflour 250g", "Plain flour"), inside.groups.flatMap { it.second }.map { it.name }.sorted())
        model.type("co")
        assertNull("typing asks the whole shop", model.await { it.answered != null && it.aisle == null }.aisle)
    }

    @Test
    fun `a shop nothing was seen in says so`() {
        assertEquals(Shelves.EMPTY, open().await { it.shelves != Shelves.READING }.shelves)
    }

    @Test
    fun `a fault in the search is not taken for finding nothing`() {
        baking()
        val model = open(read = { error("a fault in the search") })
        model.open()
        model.type("cornflour")
        val state = model.await { it.shelves == Shelves.FAILED }
        assertNull(state.answered)
        assertTrue("the aisles are still there", state.aisles.isNotEmpty())
    }

    @Test
    fun `a tapped answer closes the search, keeps what was typed and stays lit until something else is asked for`() {
        baking()
        val model = open()
        model.open()
        model.choose(model.ask("cornfl").answered!!.answers!!.found.single().itemKeys)
        val state = model.await { !it.isOpen && it.lit != null }
        assertTrue(state.chosen!!.isOpen)
        assertEquals("Cornflour 250g", state.chosen.name)
        model.closeChosen()
        assertNotNull(model.await { it.chosen?.isOpen == false }.lit)
        assertEquals("cornfl", model.query)
        model.open()
        assertEquals(listOf("Cornflour 250g"), model.await { it.isOpen && it.lit == null }.names)
        assertEquals("cornfl", model.query)
    }

    @Test
    fun `back leaves nothing typed, and so does the shortcut`() {
        baking()
        val model = open()
        model.open()
        model.ask("cornfl")
        model.close()
        assertNull(model.await { !it.isOpen && it.answered == null }.chosen)
        assertEquals("", model.query)
        assertFalse(model.isKeyboardWanted)
        model.ask("cornfl")
        model.openAnew()
        assertEquals("", model.query)
        assertTrue(model.isKeyboardWanted)
        model.keyboardShown()
        assertFalse(model.isKeyboardWanted)
    }

    @Test
    fun `the field says once more what was in it as it goes away, and that is not typed`() {
        baking()
        val model = open()
        model.ask("cornfl")
        model.close()
        model.type("cornfl")
        assertEquals("", model.query)
        assertNull(model.await { !it.isOpen && it.answered == null }.answered)
    }

    @Test
    fun `what was typed and tapped is there again after the phone closed the app, without the keyboard`() {
        baking()
        val saved = SavedStateHandle()
        val model = open(saved)
        model.open()
        model.type("cornfl")
        val again = open(saved)
        assertTrue("at once", again.state.value.isOpen)
        assertEquals("cornfl", again.query)
        assertFalse(again.isKeyboardWanted)
        val found = again.await { it.answered?.answers?.found?.isNotEmpty() == true }.answered!!.answers!!.found.single()
        again.choose(found.itemKeys)
        assertEquals("Cornflour 250g", open(saved).await { it.chosen != null }.chosen!!.name)
    }

    @Test
    fun `not here any more takes it out of that aisle only, and undo puts it back`() {
        baking()
        nextRound()
        look(offers, "Cornflour 250g", "Cola 2L")
        val model = open()
        val found = model.ask("cornflour").answered!!.answers!!.found.single()
        model.choose(found.itemKeys)
        model.takeOut(found, found.place.aisle)
        val after = model.await { it.chosen?.found?.otherPlaces?.isEmpty() == true && it.chosen.taken.isNotEmpty() }.chosen!!
        assertEquals(listOf("Aisle 3"), after.places.map { it.aisle!!.name })
        assertEquals(listOf("Offers"), after.taken.map { it.aisle!!.name })

        model.takeOut(after.found!!, after.found.place.aisle)
        val gone = model.await { it.chosen?.found == null && it.chosen?.taken?.size == 2 }.chosen!!
        assertEquals("the sheet stays for the undo", "Cornflour 250g", gone.name)
        model.await { it.names.isEmpty() }

        model.putBack(gone.taken[1])
        model.putBack(gone.taken[1])
        val back = model.await { it.chosen?.taken?.size == 1 && it.chosen.found != null }.chosen!!
        assertEquals(listOf("Aisle 3"), back.places.map { it.aisle!!.name })
        model.closeChosen()
        assertEquals(emptyList<Taken>(), model.await { it.chosen?.taken?.isEmpty() == true }.chosen!!.taken)
    }

    @Test
    fun `what is seen again after it was taken out is there again, and a late undo does not make it doubtful`() {
        baking()
        val model = open()
        val found = model.ask("cornflour").answered!!.answers!!.found.single()
        model.choose(found.itemKeys)
        model.takeOut(found, found.place.aisle)
        val taken = model.await { it.chosen?.taken?.size == 1 && it.chosen.found == null }.chosen!!.taken.single()
        nextRound()
        baking()
        // The answer from before it was taken out may still be there for a moment.
        val again = model.await { it.answered?.answers?.found?.singleOrNull()?.place?.lastSeenAtMillis == now }.answered!!.answers!!.found.single()
        assertEquals("Aisle 3" to now, again.place.aisle!!.name to again.place.lastSeenAtMillis)
        assertFalse(again.place.mayHaveMoved)
        model.putBack(taken)
        val back = model.await { it.chosen?.taken?.isEmpty() == true && it.chosen.found != null }.chosen!!.found!!
        assertEquals(emptyList<SeenPlace>(), back.otherPlaces)
        assertEquals("the newest counts", now, back.place.lastSeenAtMillis)
        assertFalse(back.place.mayHaveMoved)
    }

    @Test
    fun `what was tapped is known to be on the list, also when it is there under a name it was read by`() {
        baking()
        val model = open()
        model.choose(model.ask("cornflour").answered!!.answers!!.found.single().itemKeys)
        assertEquals(emptyList<ListItem>(), model.await { it.chosen != null }.listed)
        runBlocking { shopping.addItem("cornflour 250g") }
        assertEquals("cornflour 250g", model.await { it.listed.isNotEmpty() }.listed.single().name)
        model.clear()
        model.await { it.chosen == null && it.listed.isEmpty() }
    }

    @Test
    fun `an answer comes at once in a shop with thousands of products`() {
        val names = listOf("Red", "Green", "Large", "Smooth", "Crunchy", "Fresh", "Salted", "Whole", "Dark", "Light").flatMap { a ->
            listOf("beans", "soup", "crisps", "bread", "cheese", "rice", "juice", "biscuits", "yogurt", "sauce").flatMap { b -> (1..30).map { "$a $b ${it * 50}g" } }
        }
        runBlocking { names.chunked(12).forEachIndexed { i, shelf -> storeMap.sawOnShelf(shelf.map { SeenProduct(it, 150) }, aisleId = if (i % 2 == 0) three else offers) } }
        var started = System.nanoTime()
        fun millis() = (System.nanoTime() - started) / 1_000_000
        val model = open()
        model.await { it.shelves == Shelves.THERE }
        val ready = millis()
        val asked = listOf("cr", "crunchy", "crunchy ri", "crunchy rice", "crunhcy rice").map { query ->
            started = System.nanoTime()
            assertEquals(query, 20, model.ask(query).names.size)
            millis()
        }
        println("${names.size} products: ready to ask after $ready ms, answers after $asked ms")
        assertTrue("$ready $asked", ready < 10_000 && asked.all { it < 2_000 })
    }

    @Test
    fun `a name that was put right stays on the sheet and is what the search finds`() {
        look(three, "Cornflcur 250g", "Plain flour")
        val model = open()
        val found = model.ask("cornflcur").answered!!.answers!!.found.single()
        model.choose(found.itemKeys)
        model.rename(found, "  ")
        model.rename(found, " Cornflour 250g ")
        val chosen = model.await { it.chosen?.name == "Cornflour 250g" }.chosen!!
        assertEquals("Aisle 3", chosen.places.single().aisle!!.name)
        model.open()
        model.type("cornflour")
        model.await { it.answered?.query == "cornflour" && it.names == listOf("Cornflour 250g") }
    }

    @Test
    fun `something never seen can be put on the map by hand, in an aisle there is or a new one`() {
        baking()
        val model = open()
        model.open()
        model.ask("mustard")
        model.startAdding("mustard")
        assertEquals("mustard", model.await { it.adding != null }.adding)
        model.addTo(" ", three)
        model.addTo("Mustard", offers)
        val found = model.await { it.adding == null && it.answered?.answers?.found?.isNotEmpty() == true }.answered!!.answers!!.found.single()
        assertEquals("Mustard" to "Offers", found.name to found.place.aisle!!.name)
        assertEquals("Mustard", model.query)

        model.addToNew("Pickled eggs", "Aisle 9")
        assertEquals("Aisle 9", model.await { it.names == listOf("Pickled eggs") }.answered!!.answers!!.found.single().place.aisle!!.name)
        model.addTo("Birthday candles", null)
        assertNull(model.await { it.names == listOf("Birthday candles") }.answered!!.answers!!.found.single().place.aisle)
    }

    @Test
    fun `a full phone is said, and nothing seems to have changed`() {
        baking()
        val model = open()
        val found = model.ask("cornflour").answered!!.answers!!.found.single()
        model.choose(found.itemKeys)
        isFull = true
        model.takeOut(found, found.place.aisle)
        assertEquals(emptyList<Taken>(), model.await { it.isNotSaved }.chosen!!.taken)
        model.notSavedSeen()
        model.await { !it.isNotSaved }
    }

    @Test
    fun `another shop has other products and no search without one`() {
        baking()
        val model = open()
        model.ask("cornflour")
        runBlocking { shopping.switchStore(shopping.addStore("Big Barn")) }
        val there = model.await { it.shelves == Shelves.EMPTY }
        assertEquals(emptyList<AisleRow>(), model.await { it.aisles.isEmpty() }.aisles)
        assertTrue(there.hasShop)
    }
}
