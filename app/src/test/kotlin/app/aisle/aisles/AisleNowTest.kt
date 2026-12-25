package app.aisle.aisles

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.aisle.core.map.Aisle
import app.aisle.core.map.AisleStay
import app.aisle.data.AisleRepository
import app.aisle.data.RoomAisleRepository
import app.aisle.data.RoomShoppingRepository
import app.aisle.data.RoomStoreMapRepository
import app.aisle.data.SeenProduct
import app.aisle.data.ShoppingRepository
import app.aisle.data.StoreMapRepository
import app.aisle.data.db.AisleDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AisleNowTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val zone = ZoneId.of("Europe/London")
    private var now = at(25, 10, 0)
    private lateinit var db: AisleDatabase
    private lateinit var shopping: ShoppingRepository
    private lateinit var aisles: AisleRepository
    private lateinit var map: StoreMapRepository
    private lateinit var here: AisleNow
    private var shop = 0L
    private var four = 0L
    private var five = 0L

    private fun at(day: Int, hour: Int, minute: Int) = LocalDateTime.of(2026, 12, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(app, AisleDatabase::class.java).build()
        shopping = RoomShoppingRepository(db) { now }
        aisles = RoomAisleRepository(db)
        map = RoomStoreMapRepository(db) { now }
        shop = shopping.addStore("Market")
        four = aisles.addAisle(shop, "Aisle 4")
        five = aisles.addAisle(shop, "Aisle 5")
        start()
    }

    @After
    fun tearDown() = db.close()

    /** As after Android closed the app. */
    private fun start() {
        here = AisleNow(shopping, aisles, map, StayOnPhone(app), { now }, { zone })
    }

    private suspend fun aisle() = here.aisle.first()?.name
    private suspend fun question() = here.question.first()?.name
    private suspend fun see(vararg names: String) {
        now += 1_000
        here.sawOnShelf(names.map { SeenProduct(it, null) })
    }

    private suspend fun seen(store: Long = shop) =
        map.traces(store).first().flatMap { it.sightings }.groupBy({ it.aisle?.name }, { it.name }).mapValues { it.value.toSet() }

    @Test
    fun `what is read is noted down in the aisle the user is in`() = runBlocking {
        see("Bread")
        here.choose(four)
        assertEquals("Aisle 4", aisle())
        see("Jam", "Honey")
        here.addAtShelf(SeenProduct("Mustard", null))
        here.choose(null)
        assertNull(aisle())
        see("Crisps")
        assertEquals(mapOf(null to setOf("Bread", "Crisps"), "Aisle 4" to setOf("Jam", "Honey", "Mustard")), seen())
    }

    @Test
    fun `the aisle is forgotten twenty minutes after the last scan`() = runBlocking {
        here.choose(four)
        now += 19 * 60_000
        see("Jam")
        now += 19 * 60_000
        assertEquals("a scan starts the time again", "Aisle 4", aisle())
        now += 60_000
        assertNull(aisle())
        see("Tea")
        assertEquals(mapOf("Aisle 4" to setOf("Jam"), null to setOf("Tea")), seen())
    }

    @Test
    fun `the aisle outlives the app within those twenty minutes`() = runBlocking {
        here.choose(four)
        see("Jam")
        start()
        assertEquals("Aisle 4", aisle())
        now += 10 * 60_000
        see("Honey")
        now += 15 * 60_000
        start()
        assertEquals("a scan by the app that was started again counts too", "Aisle 4", aisle())
        now += 5 * 60_000
        start()
        assertNull(aisle())
        here.choose(null)
        start()
        assertNull(aisle())
    }

    @Test
    fun `the aisle is forgotten on another day and in another shop`() = runBlocking {
        now = at(25, 23, 55)
        here.choose(four)
        now = at(26, 0, 1)
        assertNull(aisle())
        here.choose(four)
        val corner = shopping.addStore("Corner shop")
        shopping.switchStore(corner)
        assertNull(aisle())
        see("Tea")
        assertEquals(mapOf(null to setOf("Tea")), seen(corner))
    }

    @Test
    fun `an aisle that is removed is not the one the user is in, and a new name shows at once`() = runBlocking {
        here.choose(four)
        aisles.renameAisle(four, "Aisle 4 left")
        assertEquals("Aisle 4 left", aisle())
        aisles.removeAisle(four)
        assertNull(aisle())
        see("Jam")
        assertEquals(mapOf(null to setOf("Jam")), seen())
    }

    private suspend fun mapped() {
        here.choose(five)
        see("Tea", "Coffee", "Oats", "Biscuits", "Cocoa")
        now += 24 * 3_600_000
        here.choose(four)
    }

    @Test
    fun `after several products of another aisle it asks whether the user has moved on, and puts them right`() = runBlocking {
        mapped()
        see("Jam", "Tea")
        see("Coffee", "A new thing")
        assertNull(question())
        see("Oats")
        assertEquals("Aisle 5", question())
        assertEquals("it does not decide", "Aisle 4", aisle())
        here.movedOn()
        assertEquals("Aisle 5", aisle())
        assertNull(question())
        assertEquals(setOf("Aisle 5"), map.traces(shop).first().last().sightings.filter { it.name in setOf("Coffee", "Oats", "A new thing") }.map { it.aisle?.name }.toSet())
        see("Cocoa")
        assertEquals(setOf("Aisle 5"), map.traces(shop).first().last().sightings.filter { it.name == "Cocoa" }.map { it.aisle?.name }.toSet())
    }

    @Test
    fun `whoever is still here is not asked again about that aisle`() = runBlocking {
        mapped()
        see("Tea", "Coffee", "Oats")
        assertEquals("Aisle 5", question())
        here.stillHere()
        assertNull(question())
        see("Biscuits", "Cocoa")
        assertNull(question())
        assertEquals("Aisle 4", aisle())
        assertEquals(setOf("Tea", "Coffee", "Oats", "Biscuits", "Cocoa"), seen()["Aisle 4"])
    }

    @Test
    fun `until the user answers, nothing is put in an aisle that is probably the wrong one`() = runBlocking {
        mapped()
        see("Jam", "Tea")
        see("Coffee", "A new thing")
        see("Oats")
        val three = setOf("Tea", "Coffee", "Oats")
        assertEquals("the first of them was read together with it", setOf<String>(), seen()["Aisle 4"].orEmpty())
        assertEquals(three + "Jam" + "A new thing", seen()[null])
        see("Biscuits", "Another new thing")
        here.addAtShelf(SeenProduct("Typed", null))
        assertEquals("Aisle 5", question())
        assertEquals(three + "Jam" + "A new thing" + "Biscuits" + "Another new thing" + "Typed", seen()[null])
        here.stillHere()
        assertEquals(three + "Jam" + "A new thing" + "Biscuits" + "Another new thing" + "Typed", seen()["Aisle 4"])
        assertNull(seen()[null])
    }

    @Test
    fun `a product of the first aisle does not answer the question`() = runBlocking {
        here.choose(four)
        see("Jam")
        mapped()
        see("Tea", "Coffee", "Oats")
        see("Jam")
        assertEquals("Aisle 5", question())
        here.movedOn()
        assertEquals(setOf("Tea", "Coffee", "Oats", "Biscuits", "Cocoa", "Jam"), seen()["Aisle 5"])
        assertEquals(setOf("Jam"), seen()["Aisle 4"])
    }

    @Test
    fun `the question is still there after Android closed the app`() = runBlocking {
        mapped()
        see("Tea", "Coffee", "Oats")
        start()
        assertEquals("Aisle 5", question())
        see("A new thing")
        assertEquals(setOf("Tea", "Coffee", "Oats", "A new thing"), seen()[null])
        here.stillHere()
        start()
        assertNull(question())
        assertEquals(setOf("Tea", "Coffee", "Oats", "A new thing"), seen()["Aisle 4"])
    }

    @Test
    fun `naming an aisle answers the question if it is one of the two, and leaves things without an aisle otherwise`() = runBlocking {
        mapped()
        see("Tea", "Coffee", "Oats")
        here.choose(five)
        assertNull(question())
        assertNull(seen()[null])
        here.choose(four)
        see("Biscuits", "Cocoa", "Tea")
        here.choose(aisles.addAisle(shop, "Aisle 6"))
        assertNull(question())
        assertEquals(setOf("Biscuits", "Cocoa", "Tea"), seen()[null])
        assertNull(seen()["Aisle 4"])
    }

    @Test
    fun `there is nothing to ask when the other aisle is gone`() = runBlocking {
        mapped()
        see("Tea", "Coffee", "Oats")
        aisles.removeAisle(five)
        assertNull(question())
        see("Eggs")
        assertEquals(setOf("Tea", "Coffee", "Oats", "Eggs"), seen()["Aisle 4"])
    }

    @Test
    fun `what gets its name later goes where it was seen`() = runBlocking {
        mapped()
        val before = now
        see("Tea", "Coffee", "Oats")
        here.addSeenBefore(SeenProduct("Eggs", null), four, before)
        here.addSeenBefore(SeenProduct("Rice", null), four, now)
        assertEquals(setOf("Eggs"), seen()["Aisle 4"])
        here.movedOn()
        here.addSeenBefore(SeenProduct("Soap", null), four, before)
        assertEquals(setOf("Eggs", "Soap"), seen()["Aisle 4"])
        assertEquals("Aisle 5", seen().entries.single { "Rice" in it.value }.key)
        assertEquals("Aisle 5", aisle())
    }

    @Test
    fun `it asks nothing once the aisle is forgotten`() = runBlocking {
        mapped()
        see("Tea", "Coffee", "Oats")
        now += 20 * 60_000
        assertNull(question())
    }

    @Test
    fun `a question that nobody answered in time moves nothing any more`() = runBlocking {
        mapped()
        see("Tea", "Coffee", "Oats")
        now += 25 * 60_000
        see("Sausages", "Ham")
        assertNull(question())
        here.choose(five)
        assertEquals("they were read somewhere else, by someone who did not say where", setOf("Tea", "Coffee", "Oats", "Sausages", "Ham"), seen()[null])
        see("Cocoa")
        assertEquals(setOf("Tea", "Coffee", "Oats", "Biscuits", "Cocoa"), seen()["Aisle 5"])
    }

    @Test
    fun `an answer that comes too late moves nothing either`() = runBlocking {
        mapped()
        see("Tea", "Coffee", "Oats")
        now += 25 * 60_000
        see("Sausages")
        here.movedOn()
        assertEquals(setOf("Tea", "Coffee", "Oats", "Sausages"), seen()[null])
        assertNull("nobody knows where they are now", aisle())
        here.stillHere()
        assertEquals(setOf("Tea", "Coffee", "Oats", "Sausages"), seen()[null])
        assertNull(aisle())
    }

    @Test
    fun `someone who watches sees it go`() = runBlocking {
        val began = System.nanoTime()
        val clock = { now + (System.nanoTime() - began) / 1_000_000 }
        assertNull(aisle())
        StayOnPhone(app).stay = AisleStay(shop, four, clock() - 20 * 60_000 + 2_000)
        val soon = AisleNow(shopping, aisles, map, StayOnPhone(app), clock) { zone }
        val shown = ArrayList<Aisle?>()
        withTimeout(20_000) { soon.aisle.first { shown += it; it == null } }
        assertEquals(listOf("Aisle 4", null), shown.map { it?.name })
    }
}
