package app.aisle.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.aisle.core.map.SightingSource
import app.aisle.core.walk.WalkPoint
import app.aisle.data.db.AisleDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StoreMapRepositoryTest {
    private lateinit var db: AisleDatabase
    private lateinit var shopping: ShoppingRepository
    private lateinit var map: StoreMapRepository
    private var now = 1_000L

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AisleDatabase::class.java).build()
        shopping = RoomShoppingRepository(db) { now }
        map = RoomStoreMapRepository(db) { now }
    }

    @After
    fun tearDown() = db.close()

    private suspend fun traces(store: Long) = map.traces(store).first()
    private suspend fun names(store: Long) = traces(store).map { t -> t.sightings.map { it.name } }
    private fun point(at: Long) = WalkPoint(at, at * 0.5, -1.0, 0.1)

    @Test
    fun `products read together share a view and separate looks do not`() = runBlocking {
        val store = shopping.addStore("Market")
        val first = map.sawOnShelf(listOf(SeenProduct("Avonmore Custard", 200), SeenProduct("Trifle", 250)))
        now += 5_000
        val second = map.sawOnShelf(listOf(SeenProduct("Crisps", null)))
        assertNotEquals(first, second)
        val seen = traces(store).single().sightings
        assertEquals(listOf(first, first, second), seen.map { it.viewId })
        assertEquals(setOf(SightingSource.SHELF), seen.map { it.source }.toSet())
        assertEquals(setOf(200L, 250L), seen.take(2).map { it.priceCents }.toSet())
    }

    @Test
    fun `a view can grow, and reading the same product in it again changes nothing`() = runBlocking {
        val store = shopping.addStore("Market")
        val view = map.sawOnShelf(listOf(SeenProduct("Custard", 200)))
        now += 700
        assertEquals(view, map.sawOnShelf(listOf(SeenProduct("custard", 210), SeenProduct("Trifle", 250)), view))
        val seen = traces(store).single().sightings
        assertEquals(listOf("Custard" to 1_000L, "Trifle" to 1_700L), seen.map { it.name to it.atMillis })
        assertEquals(setOf(view), seen.map { it.viewId }.toSet())
    }

    @Test
    fun `ticks and product scans are part of the trace, in the order they happened`() = runBlocking {
        val store = shopping.addStore("Market")
        val milk = shopping.addItem("Milk")
        val eggs = shopping.addItem("Eggs")
        now = 2_000; shopping.tick(milk, 145)
        now = 3_000; map.scanned(SeenProduct("Digestives", null))
        now = 4_000; shopping.tick(eggs, null)
        val seen = traces(store).single().sightings
        assertEquals(listOf("Milk", "Digestives", "Eggs"), seen.map { it.name })
        assertEquals(
            listOf(SightingSource.PICKED_UP, SightingSource.PRODUCT_SCAN, SightingSource.PICKED_UP),
            seen.map { it.source },
        )
        assertEquals(listOf(145L, null, null), seen.map { it.priceCents })
    }

    @Test
    fun `a price remembered from an earlier trip is not passed off as seen`() = runBlocking {
        val store = shopping.addStore("Market")
        shopping.tick(shopping.addItem("Milk"), 145)
        shopping.finishTrip(keepUnticked = true)
        now += 60_000
        shopping.tick(shopping.addItem("Milk"), null)
        assertEquals(listOf<Long?>(145, null), traces(store).map { it.sightings.single().priceCents })
    }

    @Test
    fun `a trip on which shelves were scanned but nothing was bought stays on the map and out of the history`() = runBlocking {
        val store = shopping.addStore("Market")
        map.sawOnShelf(listOf(SeenProduct("Custard", 200)))
        shopping.finishTrip(keepUnticked = true)
        shopping.finishTrip(keepUnticked = true)
        map.sawOnShelf(listOf(SeenProduct("Crisps", 100)))
        assertEquals(listOf(listOf("Custard"), listOf("Crisps")), names(store))
        assertEquals(0, shopping.history(store).first().size)
    }

    @Test
    fun `each store has its own map, and what was seen moves with the trip when the store is corrected`() = runBlocking {
        val market = shopping.addStore("Market")
        val corner = shopping.addStore("Corner shop")
        map.sawOnShelf(listOf(SeenProduct("Custard", 200)))
        assertEquals(emptyList<Any>(), traces(corner))
        shopping.switchStore(corner)
        assertEquals(emptyList<Any>(), traces(market))
        assertEquals(listOf(listOf("Custard")), names(corner))
    }

    @Test
    fun `what was seen stays with the first store when the user moves on to another`() = runBlocking {
        val market = shopping.addStore("Market")
        val corner = shopping.addStore("Corner shop")
        assertEquals(false, shopping.isTripUnderway())
        map.sawOnShelf(listOf(SeenProduct("Custard", 200)))
        assertEquals("a scan is enough", true, shopping.isTripUnderway())
        map.addSteps(map.startWalk()!!, listOf(point(1)))
        now += 1_000
        shopping.moveOn(corner)
        assertEquals(false, shopping.isTripUnderway())
        map.scanned(SeenProduct("Crisps", null))
        assertEquals(listOf(listOf("Custard")), names(market))
        assertEquals(1, map.walks(market).first().size)
        assertEquals(listOf(listOf("Crisps")), names(corner))
        assertEquals(emptyList<Any>(), map.walks(corner).first())
    }

    @Test
    fun `deleting a store deletes its map even in the middle of a trip there`() = runBlocking {
        val market = shopping.addStore("Market")
        val corner = shopping.addStore("Corner shop")
        map.sawOnShelf(listOf(SeenProduct("Custard", 200)))
        map.addSteps(map.startWalk()!!, listOf(point(1)))
        shopping.deleteStore(market)
        assertEquals(emptyList<Any>(), traces(corner))
        assertEquals(emptyList<Any>(), map.walks(corner).first())
    }

    @Test
    fun `walks keep their points in order and start afresh each time tracking starts`() = runBlocking {
        val store = shopping.addStore("Market")
        val first = map.startWalk()!!
        map.addSteps(first, listOf(point(20), point(10)))
        map.addSteps(first, listOf(point(20), point(30)))
        now += 1_000
        val second = map.startWalk()!!
        map.addSteps(second, listOf(point(5)))
        assertEquals(
            listOf(Walk(first, 1_000, listOf(point(10), point(20), point(30))), Walk(second, 2_000, listOf(point(5)))),
            map.walks(store).first(),
        )
    }

    @Test
    fun `deleting step data keeps what was seen, and late steps of a deleted walk are ignored`() = runBlocking {
        val store = shopping.addStore("Market")
        map.sawOnShelf(listOf(SeenProduct("Custard", 200)))
        val walk = map.startWalk()!!
        assertTrue(map.addSteps(walk, listOf(point(1))))
        map.deleteSteps()
        assertFalse(map.addSteps(walk, listOf(point(2))))
        assertEquals(emptyList<Any>(), map.walks(store).first())
        assertEquals(listOf(listOf("Custard")), names(store))
    }

    @Test
    fun `nothing is recorded before there is a store or when nothing could be read`() = runBlocking {
        assertNull(map.sawOnShelf(listOf(SeenProduct("Custard", 200))))
        map.scanned(SeenProduct("Custard", 200))
        assertNull(map.startWalk())
        val store = shopping.addStore("Market")
        assertNull(map.sawOnShelf(emptyList()))
        assertNull(map.sawOnShelf(listOf(SeenProduct("  ", 200))))
        assertEquals(emptyList<Any>(), traces(store))
    }

    @Test
    fun `the store card is off until switched on, for that store only`() = runBlocking {
        val market = shopping.addStore("Market")
        shopping.addStore("Corner shop")
        shopping.setStoreCard(market, true)
        assertEquals(listOf(true, false), shopping.stores.first().map { it.hasCard })
        assertEquals(true, shopping.activeTrip.first()!!.store.hasCard)
    }
}
