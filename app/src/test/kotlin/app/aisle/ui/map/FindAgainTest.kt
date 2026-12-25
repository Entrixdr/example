package app.aisle.ui.map

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.aisle.core.map.EverSeen
import app.aisle.core.map.ProductSearch
import app.aisle.data.RoomAisleRepository
import app.aisle.data.RoomShoppingRepository
import app.aisle.data.RoomStoreMapRepository
import app.aisle.data.SeenProduct
import app.aisle.data.StoreMapRepository
import app.aisle.data.db.AisleDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

/** The phone comes out of a pocket because a customer asks something. In a big shop the search takes seconds to make. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class FindAgainTest {
    private val main = UnconfinedTestDispatcher()
    private val searchesMade = AtomicInteger()
    private val watching = AtomicInteger()
    private var now = MadeUpShop.NOW
    private lateinit var db: AisleDatabase
    private lateinit var shopping: RoomShoppingRepository
    private lateinit var storeMap: RoomStoreMapRepository
    private lateinit var model: FindViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(main)
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AisleDatabase::class.java).build()
        shopping = RoomShoppingRepository(db) { now }
        storeMap = RoomStoreMapRepository(db) { now }
        runBlocking { shopping.addStore("Corner Shop") }
        see("Cornflour 250g")
        val watched = object : StoreMapRepository by storeMap {
            override fun everSeen(storeId: Long) = storeMap.everSeen(storeId).onStart { watching.incrementAndGet() }.onCompletion { watching.decrementAndGet() }
        }
        val make = { seen: EverSeen -> ProductSearch(seen).also { searchesMade.incrementAndGet() } }
        model = FindViewModel(shopping, watched, RoomAisleRepository(db), flow { }, SavedStateHandle(), make) { now }
    }

    @After
    fun tearDown() {
        runBlocking { model.viewModelScope.coroutineContext.job.cancelAndJoin() }
        db.close()
        Dispatchers.resetMain()
    }

    private fun see(name: String) = runBlocking {
        now += 60_000
        storeMap.sawOnShelf(listOf(SeenProduct(name, 150)))
    }

    /** What someone who opens the tab is told first. Then the phone goes back into the pocket for as long as it takes. */
    private fun ask(query: String): List<String> = runBlocking {
        val looking = CoroutineScope(Dispatchers.Unconfined).launch { model.state.collect {} }
        model.openAnew()
        model.type(query)
        val state = withTimeout(10_000) { model.state.first { it.answered?.query == query && it.shelves == Shelves.THERE } }
        looking.cancelAndJoin()
        withTimeout(10_000) {
            while (watching.get() > 0) {
                main.scheduler.advanceTimeBy(6_000)
                delay(1)
            }
        }
        state.answered!!.answers!!.found.map { it.name }
    }

    @Test
    fun `whoever comes back is not kept waiting for a search that is still right`() {
        for (query in listOf("corn", "cornfl", "cornflour")) assertEquals(listOf("Cornflour 250g"), ask(query))
        assertEquals(1, searchesMade.get())
    }

    @Test
    fun `what was seen or changed meanwhile is in the answer`() {
        assertEquals(listOf("Cornflour 250g"), ask("corn"))
        see("Corned Beef")
        assertEquals(setOf("Cornflour 250g", "Corned Beef"), ask("cor").toSet())
        runBlocking { shopping.switchStore(shopping.addStore("Big Barn")) }
        see("Corn Flakes")
        assertEquals(listOf("Corn Flakes"), ask("corn fl"))
    }
}
