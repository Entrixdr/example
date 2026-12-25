package app.aisle.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.aisle.data.db.AisleDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AisleRepositoryTest {
    private lateinit var db: AisleDatabase
    private lateinit var shopping: ShoppingRepository
    private lateinit var aisles: AisleRepository
    private lateinit var map: StoreMapRepository
    private var market = 0L
    private var corner = 0L

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AisleDatabase::class.java).build()
        shopping = RoomShoppingRepository(db) { 1_000 }
        aisles = RoomAisleRepository(db)
        map = RoomStoreMapRepository(db) { 1_000 }
        market = shopping.addStore("Market")
        corner = shopping.addStore("Corner shop")
    }

    @After
    fun tearDown() = db.close()

    private suspend fun names(store: Long) = aisles.aisles(store).first().map { it.name }

    @Test
    fun `every shop has its own aisles, in the order they were added`() = runBlocking {
        for (name in listOf("Aisle 2", " Aisle 1 ", "Freezers")) aisles.addAisle(market, name)
        aisles.addAisle(corner, "Aisle 1")
        assertEquals(listOf("Aisle 2", "Aisle 1", "Freezers"), names(market))
        assertEquals(listOf("Aisle 1"), names(corner))
        assertEquals(emptyList<String>(), names(99))
    }

    @Test
    fun `no two aisles of a shop have the same name`() = runBlocking {
        val four = aisles.addAisle(market, "Aisle 4")
        assertEquals(four, aisles.addAisle(market, " aisle  4"))
        assertEquals(listOf("Aisle 4"), names(market))
        val five = aisles.addAisle(market, "Aisle 5")
        assertFalse(aisles.renameAisle(five, "AISLE 4"))
        assertEquals(listOf("Aisle 4", "Aisle 5"), names(market))
        assertTrue("another way to write its own name is fine", aisles.renameAisle(five, "aisle 5"))
        assertTrue(aisles.renameAisle(four, "Bakery"))
        assertEquals(listOf("Bakery", "aisle 5"), names(market))
        assertNotEquals("the old name is free again", four, aisles.addAisle(market, "Aisle 4"))
        assertFalse(aisles.renameAisle(99, "Aisle 9"))
    }

    @Test
    fun `an aisle has a name`() {
        for (blank in listOf("", "  ", "\u200b")) {
            assertThrows(IllegalArgumentException::class.java) { runBlocking { aisles.addAisle(market, blank) } }
            assertThrows(IllegalArgumentException::class.java) { runBlocking { aisles.renameAisle(1, blank) } }
        }
    }

    @Test
    fun `aisles stay in the order the user puts them in`() = runBlocking {
        val (one, two, three) = listOf("One", "Two", "Three").map { aisles.addAisle(market, it) }
        aisles.arrangeAisles(listOf(three, one, two))
        assertEquals(listOf("Three", "One", "Two"), names(market))
        aisles.addAisle(market, "Four")
        assertEquals(listOf("Three", "One", "Two", "Four"), names(market))
        aisles.arrangeAisles(listOf(two, 99))
        assertEquals("what was added meanwhile is kept", listOf("Two", "Three", "One", "Four"), names(market))
        aisles.arrangeAisles(emptyList())
    }

    @Test
    fun `removing an aisle leaves what was seen there, without one`() = runBlocking {
        val four = aisles.addAisle(market, "Aisle 4")
        map.sawOnShelf(listOf(SeenProduct("Jam", null)), aisleId = four)
        map.addAtShelf(SeenProduct("Mustard", null), four)
        aisles.removeAisle(four)
        assertEquals(emptyList<String>(), names(market))
        val round = map.traces(market).first().single()
        assertEquals(listOf("Jam" to null, "Mustard" to null), round.inShop().map { it.name to it.aisle })
    }

    @Test
    fun `aisles go with their shop`() = runBlocking {
        aisles.addAisle(market, "Aisle 4")
        aisles.addAisle(corner, "Aisle 4")
        shopping.deleteStore(market)
        assertEquals(emptyList<String>(), names(market))
        assertEquals(listOf("Aisle 4"), names(corner))
    }
}
