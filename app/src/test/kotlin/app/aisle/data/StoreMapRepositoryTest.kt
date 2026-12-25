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
    private val HOUR = 3_600_000L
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
        map.addSteps(map.startWalk()!!, listOf(point(1)))
        assertEquals(emptyList<Any>(), traces(corner))
        shopping.correctStore(corner)
        assertEquals(emptyList<Any>(), traces(market))
        assertEquals(listOf(listOf("Custard")), names(corner))
        assertEquals(listOf(0, 1), listOf(market, corner).map { map.walks(it).first().size })
    }

    @Test
    fun `shelves stay with the store they were read in when the user switches to another`() = runBlocking {
        val market = shopping.addStore("Market")
        val corner = shopping.addStore("Corner shop")
        map.sawOnShelf(listOf(SeenProduct("Custard", 200)))
        map.addSteps(map.startWalk()!!, listOf(point(1)))
        shopping.switchStore(corner)
        assertEquals(listOf(listOf("Custard")), names(market))
        assertEquals(emptyList<Any>(), traces(corner))
        assertEquals(listOf(1, 0), listOf(market, corner).map { map.walks(it).first().size })
        assertEquals("nothing was seen here", false, shopping.isTripUnderway())
        map.sawOnShelf(listOf(SeenProduct("Crisps", 100)))
        shopping.finishTrip(keepUnticked = false)
        shopping.deleteStore(corner)
        assertEquals("nor do they go with the other store", listOf(listOf("Custard")), names(market))
    }

    @Test
    fun `a corrected store gets the aisles of what moves there, by their names`() = runBlocking {
        val market = shopping.addStore("Market")
        val corner = shopping.addStore("Corner shop")
        val aisles = RoomAisleRepository(db)
        val (one, two) = listOf("Aisle 1", "Aisle 2").map { aisles.addAisle(market, it) }
        aisles.addAisle(market, "Aisle 3")
        val there = aisles.addAisle(corner, "aisle 2")
        map.sawOnShelf(listOf(SeenProduct("Custard", 200)), aisleId = one)
        map.sawOnShelf(listOf(SeenProduct("Crisps", 100)), aisleId = two)
        map.sawOnShelf(listOf(SeenProduct("Milk", 100)))
        shopping.correctStore(corner)
        assertEquals(listOf("aisle 2", "Aisle 1"), aisles.aisles(corner).first().map { it.name })
        assertEquals("the names given to the other store stay", 3, aisles.aisles(market).first().size)
        val seen = traces(corner).single().sightings.associate { it.name to it.aisle }
        assertEquals(mapOf("Custard" to "Aisle 1", "Crisps" to "aisle 2", "Milk" to null), seen.mapValues { it.value?.name })
        assertEquals(there, seen["Crisps"]?.id)
    }

    @Test
    fun `correcting the store leaves an earlier round of the same trip where it was`() = runBlocking {
        val market = shopping.addStore("Market")
        val corner = shopping.addStore("Corner shop")
        map.sawOnShelf(listOf(SeenProduct("Custard", 200)))
        now += 24 * HOUR
        shopping.tick(shopping.addItem("Milk"), 145)
        now += 60_000
        map.sawOnShelf(listOf(SeenProduct("Crisps", 100)))
        shopping.correctStore(corner)
        assertEquals(listOf(listOf("Custard")), names(market))
        assertEquals(listOf(listOf("Milk", "Crisps")), names(corner))
    }

    @Test
    fun `more than three hours without anything start a new round`() = runBlocking {
        val store = shopping.addStore("Market")
        map.sawOnShelf(listOf(SeenProduct("Custard", 200)))
        now += 3 * HOUR
        map.sawOnShelf(listOf(SeenProduct("Crisps", 100)))
        now += 3 * HOUR + 1
        map.scanned(SeenProduct("Digestives", null))
        map.sawOnShelf(listOf(SeenProduct("Jam", 100)))
        val rounds = traces(store)
        assertEquals(listOf(listOf("Custard", "Crisps"), listOf("Digestives", "Jam")), rounds.map { it.sightings.map { s -> s.name } })
        assertEquals("both belong to the trip that is going on", setOf(shopping.activeTrip.first()!!.id), rounds.map { it.tripId }.toSet())
    }

    @Test
    fun `the map is drawn from the last sixty rounds, however they came about`() = runBlocking {
        val store = shopping.addStore("Market")
        for (day in 1..70) {
            now += 24 * HOUR
            map.sawOnShelf(listOf(SeenProduct("Day $day", 100)))
            if (day % 3 == 0) shopping.finishTrip(keepUnticked = true)
        }
        assertEquals((11..70).map { listOf("Day $it") }, names(store))
        repeat(5) { map.sawOnShelf(listOf(SeenProduct("Later $it", 100))); shopping.finishTrip(keepUnticked = true) }
        assertEquals("trips that follow each other closely are rounds as well", (15..70).map { "Day $it" } + (1..4).map { "Later $it" }, names(store).map { it[0] })
    }

    @Test
    fun `a view that goes on in another aisle is a new one`() = runBlocking {
        val store = shopping.addStore("Market")
        val aisles = RoomAisleRepository(db)
        val (one, two) = listOf("Aisle 1", "Aisle 2").map { aisles.addAisle(store, it) }
        val first = map.sawOnShelf(listOf(SeenProduct("Custard", 200)), aisleId = one)
        assertEquals(first, map.sawOnShelf(listOf(SeenProduct("Trifle", 200)), first, one))
        val second = map.sawOnShelf(listOf(SeenProduct("Crisps", 200)), first, two)
        assertNotEquals(first, second)
        assertNotEquals(second, map.sawOnShelf(listOf(SeenProduct("Milk", 200)), second))
        val seen = traces(store).single().sightings.associate { it.name to it.aisle?.name }
        assertEquals(mapOf("Custard" to "Aisle 1", "Trifle" to "Aisle 1", "Crisps" to "Aisle 2", "Milk" to null), seen)
    }

    @Test
    fun `an aisle of another store is no aisle here`() = runBlocking {
        val market = shopping.addStore("Market")
        val corner = shopping.addStore("Corner shop")
        val there = RoomAisleRepository(db).addAisle(corner, "Aisle 1")
        map.sawOnShelf(listOf(SeenProduct("Custard", 200)), aisleId = there)
        map.addAtShelf(SeenProduct("Crisps", null), 99)
        assertEquals(listOf(null, null), traces(market).single().sightings.map { it.aisle })
    }

    @Test
    fun `a product that is not there any more is taken out of its aisle only, and can be put back`() = runBlocking {
        val store = shopping.addStore("Market")
        val aisles = RoomAisleRepository(db)
        val (one, two) = listOf("Aisle 1", "Aisle 2").map { aisles.addAisle(store, it) }
        map.sawOnShelf(listOf(SeenProduct("Custard", 200), SeenProduct("Trifle", 250)))
        now += 1_000
        val view = map.sawOnShelf(listOf(SeenProduct("Custard", 200), SeenProduct("Trifle", 250)), aisleId = one)
        now += 1_000
        map.sawOnShelf(listOf(SeenProduct("Custrd", 200)), aisleId = one)
        now += 1_000
        map.sawOnShelf(listOf(SeenProduct("Custard", 180)), aisleId = two)
        val before = traces(store)

        val taken = map.takeOut(store, setOf("custard", "custrd"), one)!!
        assertEquals(listOf("Trifle" to null, "Trifle" to "Aisle 1", "Custard" to "Aisle 2"), traces(store).single().sightings.map { it.name to it.aisle?.name })
        assertNull("nothing is left to take out", map.takeOut(store, setOf("custard", "custrd"), one))
        assertNotEquals("its view is not given to anything else", view, map.sawOnShelf(listOf(SeenProduct("Crisps", 100)), aisleId = two))
        map.takeOut(store, setOf("crisps"), two)

        map.putBack(taken)
        assertEquals(before, traces(store))
        map.putBack(taken)
        assertEquals("twice is no more than once", before, traces(store))
    }

    @Test
    fun `what is put back after its aisle or its store went is not lost or in the way`() = runBlocking {
        val market = shopping.addStore("Market")
        val corner = shopping.addStore("Corner shop")
        val aisles = RoomAisleRepository(db)
        val one = aisles.addAisle(market, "Aisle 1")
        map.sawOnShelf(listOf(SeenProduct("Custard", 200)), aisleId = one)
        val taken = map.takeOut(market, setOf("custard"), one)!!
        aisles.removeAisle(one)
        map.putBack(taken)
        assertEquals(listOf("Custard" to null), traces(market).single().sightings.map { it.name to it.aisle })
        val again = map.takeOut(market, setOf("custard"), null)!!
        shopping.deleteStore(market)
        map.putBack(again)
        assertEquals(emptyList<Any>(), traces(corner))
    }

    @Test
    fun `a ticked product can be taken off the map, and stays in the list and the history`() = runBlocking {
        val store = shopping.addStore("Market")
        val milk = shopping.addItem("Milk")
        shopping.tick(milk, 145)
        val taken = map.takeOut(store, setOf("milk"), null)!!
        assertEquals(emptyList<Any>(), traces(store))
        assertEquals(emptyList<Any>(), map.everSeen(store).first().lines)
        assertEquals(1_000L, shopping.activeTrip.first()!!.items.single().pickedAtMillis)
        map.putBack(taken)
        assertEquals(listOf(listOf("Milk")), names(store))
        map.takeOut(store, setOf("milk"), null)
        shopping.untick(milk)
        now += 5_000
        shopping.tick(milk, 145)
        assertEquals("it was there after all", listOf(listOf("Milk")), names(store))
        map.takeOut(store, setOf("milk"), null)
        shopping.finishTrip(keepUnticked = false)
        assertEquals(1, shopping.history(store).first().size)
    }

    @Test
    fun `a corrected name replaces every spelling, also where two were read together`() = runBlocking {
        val store = shopping.addStore("Market")
        val corner = shopping.addStore("Corner shop")
        val view = map.sawOnShelf(listOf(SeenProduct("Cornflcur", 100), SeenProduct("Comflour", 100), SeenProduct("Jam", 200)))
        now += 1_000
        map.scanned(SeenProduct("Cornflcur", 100))
        shopping.switchStore(corner)
        map.sawOnShelf(listOf(SeenProduct("Cornflcur", 100)))
        map.correctName(store, setOf("cornflcur", "comflour"), " Cornflour ")
        assertEquals(
            listOf(Triple("cornflour", "Cornflour", view), Triple("jam", "Jam", view), Triple("cornflour", "Cornflour", null)),
            traces(store).single().sightings.sortedWith(compareBy({ it.atMillis }, { it.itemKey })).map { Triple(it.itemKey, it.name, it.viewId) },
        )
        assertEquals("another store may write it differently", listOf(listOf("Cornflcur")), names(corner))
    }

    @Test
    fun `a corrected name also stands for what was bought under the old one, and past trips stay as they were`() = runBlocking {
        val store = shopping.addStore("Market")
        val aisle = RoomAisleRepository(db).addAisle(store, "Aisle 3")
        map.sawOnShelf(listOf(SeenProduct("Cornflcur", 100)), aisleId = aisle)
        shopping.tick(shopping.addItem("Cornflcur"), 100)
        shopping.tick(shopping.addItem("Limes"), 30)
        map.correctName(store, setOf("cornflcur"), "Brown Cornflour")
        map.correctName(store, setOf("limes"), "Lemons")
        val seen = map.everSeen(store).first().lines
        assertEquals(setOf("Brown Cornflour" to aisle, "Brown Cornflour" to null, "Lemons" to null), seen.map { it.name to it.aisle?.id }.toSet())
        assertEquals("nothing was seen more often for it", 3, seen.sumOf { it.times })
        assertEquals(listOf("Cornflcur", "Limes"), shopping.activeTrip.first()!!.items.map { it.name })
    }

    @Test
    fun `everything ever seen is there for the search, added up, long after the map has forgotten it`() = runBlocking {
        val store = shopping.addStore("Market")
        val one = RoomAisleRepository(db).addAisle(store, "Aisle 1")
        val old = map.sawOnShelf(listOf(SeenProduct("Custard", 200), SeenProduct("Trifle", 250)), aisleId = one)
        repeat(70) { now += 24 * HOUR; map.sawOnShelf(listOf(SeenProduct("Crisps", 100L + it))) }
        val last = traces(store).last().sightings.single()
        assertEquals(listOf("Crisps"), traces(store).flatMap { it.sightings }.map { it.name }.distinct())

        val ever = map.everSeen(store).first()
        val lines = ever.lines.associateBy { it.itemKey }
        assertEquals(setOf("custard", "trifle", "crisps"), lines.keys)
        assertEquals(listOf("Aisle 1", 1, 1_000L, old), lines.getValue("custard").let { listOf(it.aisle?.name, it.times, it.lastSeenAtMillis, it.viewId) })
        assertEquals(null to 70, lines.getValue("crisps").let { it.aisle to it.times })
        assertEquals(listOf(now, last.viewId, 169L), lines.getValue("crisps").let { listOf(it.lastSeenAtMillis, it.viewId, it.priceCents) })
        assertEquals("what stood next to it", listOf("custard", "trifle"), ever.inViews.filter { it.viewId == old }.map { it.itemKey })
        assertEquals(1, ever.inViews.count { it.viewId == last.viewId })
        assertEquals("one view of the seventy is enough", 3, ever.inViews.size)
    }

    @Test
    fun `a packet looked up at home was not seen in the shop, one looked up at the shelf was`() = runBlocking {
        val store = shopping.addStore("Market")
        map.scanned(SeenProduct("Kitchen cupboard", null))
        now += 2 * HOUR
        map.scanned(SeenProduct("Digestives", null))
        now += 60_000
        map.sawOnShelf(listOf(SeenProduct("Jam", 100)))
        shopping.tick(shopping.addItem("Milk"), 145)
        assertEquals(setOf("digestives", "jam", "milk"), map.everSeen(store).first().lines.map { it.itemKey }.toSet())
        assertEquals("as on the map", setOf("digestives", "jam", "milk"), traces(store).flatMap { it.inShop() }.map { it.itemKey }.toSet())
    }

    @Test
    fun `the last aisle of a product is the one it was seen in most recently`() = runBlocking {
        val store = shopping.addStore("Market")
        val (one, two) = listOf("Aisle 1", "Aisle 2").map { RoomAisleRepository(db).addAisle(store, it) }
        map.sawOnShelf(listOf(SeenProduct("Jam", null), SeenProduct("Tea", null)), aisleId = one)
        now += 1_000
        map.sawOnShelf(listOf(SeenProduct("Jam", null)), aisleId = two)
        now += 1_000
        map.sawOnShelf(listOf(SeenProduct("Jam", null), SeenProduct("Milk", null)))
        assertEquals(mapOf("jam" to two, "tea" to one), map.lastAisles(store, listOf("jam", "tea", "milk", "nothing")))
        assertEquals(1_200, (1..1_200).map { "p$it" }.also { map.lastAisles(store, it) }.size)
        map.moveToAisle(from = two, to = one, sinceMillis = 2_000)
        assertEquals(mapOf("jam" to one), map.lastAisles(store, listOf("jam")))
    }

    private suspend fun shelved(store: Long, since: Long) =
        map.shelved(store, since).first().map { listOf(it.name, it.aisle?.name, if (it.wasThere) "known" else "new", it.notedAtMillis) }

    @Test
    fun `a walk along the shelves tells what is new in an aisle from what was there before`() = runBlocking {
        val store = shopping.addStore("Market")
        val (one, two) = listOf("Aisle 1", "Aisle 2").map { RoomAisleRepository(db).addAisle(store, it) }
        map.sawOnShelf(listOf(SeenProduct("Jam", 100), SeenProduct("Tea", null)), aisleId = one)
        now = 5_000
        map.scanned(SeenProduct("From my own kitchen", null))
        map.sawOnShelf(listOf(SeenProduct("Jam", 100)), aisleId = one)
        now = 6_000
        map.sawOnShelf(listOf(SeenProduct("jam", 100)), aisleId = two)
        now = 7_000
        map.sawOnShelf(listOf(SeenProduct("jam", 100)), aisleId = two)
        map.addAtShelf(SeenProduct("Eggs", null))
        assertEquals(
            listOf(listOf("Eggs", null, "new", 7_000L), listOf("jam", "Aisle 2", "new", 6_000L), listOf("Jam", "Aisle 1", "known", 5_000L), listOf("Tea", "Aisle 1", "known", null)),
            shelved(store, 5_000),
        )
    }

    @Test
    fun `what was only just added can be taken back and put back, and what was known before stays`() = runBlocking {
        val store = shopping.addStore("Market")
        val one = RoomAisleRepository(db).addAisle(store, "Aisle 1")
        map.sawOnShelf(listOf(SeenProduct("Jam", 100)), aisleId = one)
        now = 5_000
        map.sawOnShelf(listOf(SeenProduct("Jam", 100), SeenProduct("Eggs", 200)), aisleId = one)
        map.sawOnShelf(listOf(SeenProduct("Eggs", 200)))
        val eggs = map.takeBack(store, "eggs", one, 5_000)!!
        map.takeBack(store, "jam", one, 5_000)
        assertNull(map.takeBack(store, "nothing", one, 5_000))
        assertEquals(listOf(listOf("Eggs", null, "new", 5_000L), listOf("Jam", "Aisle 1", "known", null)), shelved(store, 5_000))
        map.putBack(eggs)
        assertTrue(listOf("Eggs", "Aisle 1", "new", 5_000L) in shelved(store, 5_000))
    }

    @Test
    fun `a name can be put right in one aisle only`() = runBlocking {
        val store = shopping.addStore("Market")
        val (one, two) = listOf("Aisle 1", "Aisle 2").map { RoomAisleRepository(db).addAisle(store, it) }
        map.sawOnShelf(listOf(SeenProduct("Vanilla", null)), aisleId = two)
        now = 5_000
        map.sawOnShelf(listOf(SeenProduct("Vanilla", null)), aisleId = one)
        map.correctNameIn(store, "vanilla", one, 5_000, " Vanilla yogurt ")
        assertEquals(setOf("Vanilla yogurt" to "Aisle 1", "Vanilla" to "Aisle 2"), map.shelved(store, 0).first().map { it.name to it.aisle?.name }.toSet())
    }

    @Test
    fun `things can wait without an aisle until someone knows`() = runBlocking {
        val store = shopping.addStore("Market")
        val (one, two) = listOf("Aisle 1", "Aisle 2").map { RoomAisleRepository(db).addAisle(store, it) }
        map.sawOnShelf(listOf(SeenProduct("Jam", null)), aisleId = one)
        now = 5_000
        map.sawOnShelf(listOf(SeenProduct("Tea", null)), aisleId = one)
        map.scanned(SeenProduct("From my own kitchen", null))
        suspend fun places() = traces(store).flatMap { it.sightings }.associate { it.name to it.aisle?.name }
        map.moveToAisle(from = one, to = null, sinceMillis = 5_000)
        assertEquals(mapOf("Jam" to "Aisle 1", "Tea" to null, "From my own kitchen" to null), places())
        map.moveToAisle(from = null, to = two, sinceMillis = 5_000)
        assertEquals(mapOf("Jam" to "Aisle 1", "Tea" to "Aisle 2", "From my own kitchen" to null), places())
        map.moveToAisle(from = null, to = null, sinceMillis = 0)
        map.moveToAisle(from = null, to = 999, sinceMillis = 0)
        assertEquals("Aisle 2", places()["Tea"])
    }

    @Test
    fun `what gets its name later is noted down for when it was seen`() = runBlocking {
        val store = shopping.addStore("Market")
        now = 9_000
        map.addAtShelf(SeenProduct("Eggs", null), atMillis = 4_000)
        assertEquals(listOf(4_000L), traces(store).flatMap { it.sightings }.map { it.atMillis })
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
