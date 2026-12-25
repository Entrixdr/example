package app.aisle.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.aisle.core.MultiBuy
import app.aisle.core.trip.FinishedTrip
import app.aisle.core.trip.Tick
import app.aisle.data.db.AisleDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ShoppingRepositoryTest {
    private lateinit var db: AisleDatabase
    private lateinit var repo: ShoppingRepository
    private var now = 1_000L

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AisleDatabase::class.java)
            .build()
        repo = RoomShoppingRepository(db) { now }
    }

    @After
    fun tearDown() = db.close()

    private suspend fun trip() = checkNotNull(repo.activeTrip.first())
    private suspend fun items() = trip().items
    private suspend fun item(id: Long) = items().single { it.id == id }

    /** Buys each named item at the given price on a trip of its own at the active store. */
    private suspend fun buy(vararg goods: Pair<String, Long?>) {
        for ((name, price) in goods) {
            now += 1_000
            repo.tick(repo.addItem(name), price)
        }
        now += 1_000
        repo.finishTrip(keepUnticked = true)
    }

    private inline fun <reified T : Throwable> assertThrows(block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            assertTrue("expected ${T::class.simpleName} but was $e", e is T)
            return
        }
        fail("expected ${T::class.simpleName}")
    }

    // Stores

    @Test
    fun `when one of several changes fails, none of them is kept`() = runBlocking {
        repo.addStore("Shop")
        val milk = repo.addItem("Milk")
        val before = items()
        assertThrows<IllegalArgumentException> {
            repo.atOnce {
                repo.addItem("Bread")
                repo.tick(milk, 120)
                repo.updateItem(milk, "Milk", 0)
            }
        }
        assertEquals(before, items())
        assertEquals(2L, repo.atOnce { repo.addItem("Bread") })
        assertEquals(listOf("Milk", "Bread"), items().map { it.name })
    }

    @Test
    fun `there is no trip until the first store exists`() = runBlocking {
        assertNull(repo.activeTrip.first())
        assertThrows<IllegalStateException> { repo.addItem("Milk") }
    }

    @Test
    fun `the first store becomes active and later ones do not`() = runBlocking<Unit> {
        val first = repo.addStore("  Corner Market ")
        repo.addStore("Big Barn")
        assertEquals(Store(first, "Corner Market"), trip().store)
        assertEquals(listOf("Corner Market", "Big Barn"), repo.stores.first().map { it.name })
    }

    @Test
    fun `blank store names are refused`() = runBlocking {
        assertThrows<IllegalArgumentException> { repo.addStore("  ") }
        val id = repo.addStore("Market")
        assertThrows<IllegalArgumentException> { repo.renameStore(id, "") }
        assertEquals("Market", trip().store.name)
    }

    @Test
    fun `renaming the active store shows on the trip`() = runBlocking {
        val id = repo.addStore("Markt")
        repo.renameStore(id, "Market")
        assertEquals("Market", trip().store.name)
    }

    @Test
    fun `switching store moves ticked and unticked items`() = runBlocking {
        repo.addStore("A")
        val b = repo.addStore("B")
        val milk = repo.addItem("Milk")
        repo.addItem("Bread")
        repo.tick(milk, 399)
        repo.switchStore(b)
        assertEquals("B", trip().store.name)
        assertEquals(listOf("Milk", "Bread"), items().map { it.name })
        assertEquals(399L, item(milk).priceCents)
        assertFalse("a price confirmed on this trip stays confirmed", item(milk).priceIsRemembered)
        assertEquals(now, item(milk).pickedAtMillis)
    }

    @Test
    fun `switching store looks remembered prices up again`() = runBlocking {
        val a = repo.addStore("A")
        val b = repo.addStore("B")
        buy("Milk" to 300L)
        repo.switchStore(b)
        buy("Milk" to 450L)
        val milk = repo.addItem("Milk")
        assertEquals(450L, item(milk).priceCents)
        repo.switchStore(a)
        assertEquals(300L, item(milk).priceCents)
        assertTrue(item(milk).priceIsRemembered)
    }

    @Test
    fun `moving on ends the trip at the first store and takes only what is left to the next`() = runBlocking {
        val a = repo.addStore("A")
        val b = repo.addStore("B")
        repo.switchStore(b)
        buy("Bread" to 120L)
        repo.switchStore(a)
        val milk = repo.addItem("Milk", priceCents = 399)
        val bread = repo.addItem("Bread", 2, 150, MultiBuy(2, 250))
        repo.tick(milk, null)
        val old = trip().id
        repo.moveOn(b)
        assertEquals(b, trip().store.id)
        assertNotEquals(old, trip().id)
        assertEquals(listOf(bread), items().map { it.id })
        assertEquals("what it cost at the next store last time", 120L, item(bread).priceCents)
        assertTrue(item(bread).priceIsRemembered)
        assertNull("the offer was the first store's", item(bread).multiBuy)
        assertEquals(listOf("milk"), repo.history(a).first().single().ticks.map { it.itemKey })
        assertEquals(listOf("bread"), repo.history(b).first().flatMap { it.ticks }.map { it.itemKey })
        for (id in listOf(milk, bread)) assertNull(db.shopping().confirmedPrice(id, old, b))
        assertEquals(399L, db.shopping().confirmedPrice(milk, old, a))
    }

    @Test
    fun `moving on to the same store or to one that is gone changes nothing`() = runBlocking {
        val a = repo.addStore("A")
        repo.tick(repo.addItem("Milk"), 399)
        val before = trip()
        repo.moveOn(a)
        repo.moveOn(99)
        assertEquals(before, trip())
    }

    @Test
    fun `a trip is underway once something was ticked, until the next one starts`() = runBlocking {
        assertFalse(repo.isTripUnderway())
        repo.addStore("A")
        val milk = repo.addItem("Milk")
        assertFalse(repo.isTripUnderway())
        repo.tick(milk, null)
        assertTrue(repo.isTripUnderway())
        repo.finishTrip(keepUnticked = true)
        assertFalse(repo.isTripUnderway())
    }

    @Test
    fun `switching to a store that does not exist changes nothing`() = runBlocking {
        val a = repo.addStore("A")
        repo.switchStore(99)
        assertEquals(a, trip().store.id)
    }

    @Test
    fun `deleting the last store is refused`() = runBlocking {
        val a = repo.addStore("A")
        assertThrows<IllegalStateException> { repo.deleteStore(a) }
        assertEquals(a, trip().store.id)
    }

    @Test
    fun `deleting the active store hands the list to the most recently visited other store`() = runBlocking {
        val a = repo.addStore("A")
        repo.addStore("B")
        val c = repo.addStore("C")
        repo.switchStore(c)
        buy("Milk" to 500L)
        repo.switchStore(a)
        val eggs = repo.addItem("Eggs")
        repo.tick(eggs, 250)
        val milk = repo.addItem("Milk")
        repo.deleteStore(a)
        assertEquals(c, trip().store.id)
        assertEquals(listOf(eggs, milk), items().map { it.id })
        assertEquals(500L, item(milk).priceCents)
        assertEquals(listOf("B", "C"), repo.stores.first().map { it.name })
    }

    @Test
    fun `deleting another store leaves the current list alone and drops its history`() = runBlocking {
        val a = repo.addStore("A")
        val b = repo.addStore("B")
        buy("Milk" to 300L)
        repo.switchStore(b)
        repo.addItem("Milk")
        buy("Eggs" to 250L)
        val eggs = repo.addItem("Eggs")
        repo.setPrice(eggs, null)
        val before = items()
        repo.deleteStore(a)
        assertEquals(b, trip().store.id)
        assertEquals(before, items())
        assertEquals(emptyList<FinishedTrip>(), repo.history(a).first())
    }

    // Items

    @Test
    fun `items keep the order they were added`() = runBlocking {
        repo.addStore("A")
        for (n in listOf("Milk", "Bread", "Apples")) repo.addItem(n)
        repo.tick(items()[0].id, 100)
        assertEquals(listOf("Milk", "Bread", "Apples"), items().map { it.name })
    }

    @Test
    fun `an item is stored as given with its key`() = runBlocking {
        repo.addStore("A")
        now = 5_000
        val id = repo.addItem("  Whole  Milk ", 2, 399, MultiBuy(2, 700), "3017620422003")
        assertEquals(
            ListItem(id, "Whole  Milk", "whole milk", 2, 399, MultiBuy(2, 700), false, null, 5_000, "3017620422003", trip().id),
            item(id),
        )
    }

    @Test
    fun `names with nothing to see are refused`() = runBlocking {
        repo.addStore("A")
        for (name in listOf("", " ", "\n", "\u00a0", "\u200b", "\ufeff \u200e")) {
            assertThrows<IllegalArgumentException> { repo.addItem(name) }
        }
        assertEquals(emptyList<ListItem>(), items())
    }

    @Test
    fun `a huge quantity stops at the largest number instead of turning negative`() = runBlocking {
        repo.addStore("A")
        repo.addItem("Milk", Int.MAX_VALUE)
        repo.addItem("Milk", 2)
        assertEquals(Int.MAX_VALUE, items().single().quantity)
    }

    @Test
    fun `blank names, zero quantities and negative prices are refused`() = runBlocking {
        repo.addStore("A")
        assertThrows<IllegalArgumentException> { repo.addItem(" \t") }
        assertThrows<IllegalArgumentException> { repo.addItem("Milk", quantity = 0) }
        assertThrows<IllegalArgumentException> { repo.addItem("Milk", priceCents = -1) }
        val id = repo.addItem("Milk")
        assertThrows<IllegalArgumentException> { repo.updateItem(id, "", 1) }
        assertThrows<IllegalArgumentException> { repo.updateItem(id, "Milk", 0) }
        assertThrows<IllegalArgumentException> { repo.tick(id, -5) }
        assertThrows<IllegalArgumentException> { repo.setPrice(id, 100, MultiBuy(0, 100)) }
        assertEquals(listOf("Milk"), items().map { it.name })
        assertNull(item(id).pickedAtMillis)
    }

    @Test
    fun `adding the same item again adds to its quantity and takes the new price`() = runBlocking {
        repo.addStore("A")
        val id = repo.addItem("Whole milk", 2)
        assertEquals(id, repo.addItem("whole  MILK", 3, 450, barcode = "3017620422003"))
        val milk = items().single()
        assertEquals("Whole milk", milk.name)
        assertEquals(5, milk.quantity)
        assertEquals(450L, milk.priceCents)
        assertEquals("3017620422003", milk.barcode)
        repo.addItem("Whole milk")
        assertEquals(450L, items().single().priceCents)
        assertFalse(items().single().priceIsRemembered)
    }

    @Test
    fun `adding an item that is already in the cart makes a new line`() = runBlocking {
        repo.addStore("A")
        val first = repo.addItem("Milk")
        repo.tick(first, 399)
        val second = repo.addItem("Milk")
        assertNotEquals(first, second)
        assertEquals(1, item(first).quantity)
        assertEquals(399L, item(second).priceCents)
        assertTrue(item(second).priceIsRemembered)
    }

    @Test
    fun `names made only of symbols are different items`() = runBlocking {
        repo.addStore("A")
        repo.addItem("\uD83E\uDD5B")
        repo.addItem("\uD83C\uDF5E")
        assertEquals(2, items().size)
    }

    @Test
    fun `items added at the same moment from several places are not lost`() = runBlocking {
        repo.addStore("A")
        (1..20).map { async(Dispatchers.Default) { repo.addItem("Milk") } }.awaitAll()
        assertEquals(20, items().single().quantity)
    }

    @Test
    fun `renaming an item looks its remembered price up again`() = runBlocking {
        repo.addStore("A")
        buy("Milk" to 300L, "Oat milk" to 520L)
        val id = repo.addItem("Milk", 1)
        repo.updateItem(id, "Oat milk", 2)
        assertEquals("oat milk", item(id).key)
        assertEquals(2, item(id).quantity)
        assertEquals(520L, item(id).priceCents)
        assertTrue(item(id).priceIsRemembered)
    }

    @Test
    fun `renaming an item takes its confirmed price along`() = runBlocking {
        repo.addStore("A")
        val id = repo.addItem("Mlk", priceCents = 399)
        repo.updateItem(id, "Milk", 1)
        assertEquals(399L, item(id).priceCents)
        assertFalse(item(id).priceIsRemembered)
        repo.tick(id, null)
        repo.finishTrip(keepUnticked = true)
        assertEquals(399L, item(repo.addItem("Milk")).priceCents)
        assertNull(item(repo.addItem("Mlk")).priceCents)
    }

    @Test
    fun `a removed item can be put back exactly as it was`() = runBlocking {
        repo.addStore("A")
        val milk = repo.addItem("Milk", 2, 399, MultiBuy(2, 700), "3017620422003")
        repo.addItem("Bread")
        now += 10
        repo.tick(milk, null)
        val before = items()
        repo.removeItem(milk)
        assertEquals(listOf("Bread"), items().map { it.name })
        repo.restoreItem(before.first())
        repo.restoreItem(before.first())
        assertEquals(before, items())
    }

    @Test
    fun `putting an item back after adding it again gives one line with both quantities`() = runBlocking {
        repo.addStore("A")
        val milk = repo.addItem("Milk", 2, barcode = "3017620422003")
        repo.addItem("Bread")
        val removed = item(milk)
        repo.removeItem(milk)
        repo.addItem("milk", 1, 450)
        repo.restoreItem(removed)
        val back = items().single { it.key == "milk" }
        assertEquals(milk, back.id)
        assertEquals(3, back.quantity)
        assertEquals(450L, back.priceCents)
        assertFalse(back.priceIsRemembered)
        assertEquals("3017620422003", back.barcode)
        assertEquals(listOf("Milk", "Bread"), items().map { it.name })
        repo.setPrice(milk, null)
        repo.removeItem(milk)
        assertNull("the cleared price belonged to the merged line", item(repo.addItem("Milk")).priceCents)
    }

    @Test
    fun `putting an item back in the cart leaves a new line for the same thing alone`() = runBlocking {
        repo.addStore("A")
        val milk = repo.addItem("Milk")
        repo.tick(milk, 399)
        val removed = item(milk)
        repo.removeItem(milk)
        val again = repo.addItem("Milk")
        repo.restoreItem(removed)
        assertEquals(removed, item(milk))
        assertNull(item(again).pickedAtMillis)
    }

    @Test
    fun `an item put back after its trip was finished is not in the new cart`() = runBlocking {
        val a = repo.addStore("A")
        repo.tick(repo.addItem("Bread"), 250)
        val milk = repo.addItem("Milk", 1, 399, MultiBuy(2, 700))
        val eggs = repo.addItem("Eggs", priceCents = 300)
        repo.tick(milk, null)
        val removed = listOf(item(milk), item(eggs))
        removed.forEach { repo.removeItem(it.id) }
        now += 1_000
        repo.finishTrip(keepUnticked = true)
        removed.forEach { repo.restoreItem(it) }
        assertEquals(listOf(milk, eggs), items().map { it.id })
        assertEquals(listOf(null, null), items().map { it.pickedAtMillis })
        assertEquals(listOf(399L, 300L), items().map { it.priceCents })
        assertEquals("last trip's prices", listOf(true, true), items().map { it.priceIsRemembered })
        assertNull("offers expire", item(milk).multiBuy)
        assertEquals(listOf("bread"), repo.history(a).first().single().ticks.map { it.itemKey })
    }

    @Test
    fun `an item put back after its trip was finished brings no offer, not even one next to last time's price`() = runBlocking {
        repo.addStore("A")
        buy("Milk" to 300L)
        val milk = repo.addItem("Milk")
        repo.tick(milk, null, MultiBuy(2, 500))
        repo.untick(milk)
        val removed = item(milk)
        repo.removeItem(milk)
        repo.finishTrip(keepUnticked = true)
        repo.restoreItem(removed)
        assertEquals(300L, item(milk).priceCents)
        assertNull(item(milk).multiBuy)
    }

    @Test
    fun `an item put back after its trip was finished is not in the new cart even when the clock was set back`() = runBlocking {
        repo.addStore("A")
        val milk = repo.addItem("Milk")
        repo.tick(milk, null)
        val removed = item(milk)
        repo.removeItem(milk)
        now -= 500
        repo.finishTrip(keepUnticked = true)
        repo.restoreItem(removed)
        assertNull(item(milk).pickedAtMillis)
    }

    @Test
    fun `an item put back after the store of its price was deleted is still in the cart at that price`() = runBlocking {
        val a = repo.addStore("A")
        val b = repo.addStore("B")
        repo.switchStore(b)
        val milk = repo.addItem("Milk")
        repo.tick(milk, 370, MultiBuy(2, 700))
        repo.switchStore(a)
        repo.deleteStore(b)
        val removed = item(milk)
        repo.removeItem(milk)
        repo.restoreItem(removed)
        assertEquals(removed, item(milk))
        assertEquals(370L, removed.priceCents)
    }

    @Test
    fun `an item put back after switching store gets that store's remembered price`() = runBlocking {
        val a = repo.addStore("A")
        val b = repo.addStore("B")
        buy("Milk" to 300L)
        repo.switchStore(b)
        buy("Milk" to 450L)
        repo.switchStore(a)
        val milk = repo.addItem("Milk")
        val removed = item(milk)
        assertEquals(300L, removed.priceCents)
        repo.removeItem(milk)
        repo.switchStore(b)
        repo.restoreItem(removed)
        assertEquals(450L, item(milk).priceCents)
        assertTrue(item(milk).priceIsRemembered)
    }

    // Prices and ticking

    @Test
    fun `a price and an offer can be noted without picking the item up`() = runBlocking {
        repo.addStore("A")
        val id = repo.addItem("Milk", 1, 399)
        repo.notePrice(id, null, MultiBuy(2, 700))
        assertEquals("an offer alone keeps the price", 399L, item(id).priceCents)
        assertEquals(MultiBuy(2, 700), item(id).multiBuy)
        repo.notePrice(id, 350)
        assertEquals(350L, item(id).priceCents)
        assertNull("the offer belonged to the old price", item(id).multiBuy)
        assertNull(item(id).pickedAtMillis)
        assertThrows<IllegalArgumentException> { repo.notePrice(id, -1) }
    }

    @Test
    fun `ticking records the time and the price`() = runBlocking {
        repo.addStore("A")
        val id = repo.addItem("Milk")
        now = 9_000
        repo.tick(id, 399, MultiBuy(2, 700))
        assertEquals(9_000L, item(id).pickedAtMillis)
        assertEquals(399L, item(id).priceCents)
        assertEquals(MultiBuy(2, 700), item(id).multiBuy)
        assertFalse(item(id).priceIsRemembered)
    }

    @Test
    fun `ticking again corrects the price but not the time`() = runBlocking {
        repo.addStore("A")
        val id = repo.addItem("Milk")
        repo.tick(id, 399)
        val pickedAt = now
        now += 60_000
        repo.tick(id, 299)
        assertEquals(pickedAt, item(id).pickedAtMillis)
        assertEquals(299L, item(id).priceCents)
    }

    @Test
    fun `ticking without a price keeps a remembered price as remembered`() = runBlocking {
        repo.addStore("A")
        buy("Milk" to 300L)
        val id = repo.addItem("Milk")
        repo.tick(id, null)
        assertEquals(300L, item(id).priceCents)
        assertTrue(item(id).priceIsRemembered)
        repo.tick(id, 300)
        assertFalse("accepting the last price confirms it", item(id).priceIsRemembered)
    }

    @Test
    fun `unticking leaves a skipped price remembered`() = runBlocking {
        repo.addStore("A")
        buy("Milk" to 300L)
        val id = repo.addItem("Milk")
        val before = item(id)
        repo.tick(id, null)
        repo.untick(id)
        assertEquals(before, item(id))
    }

    @Test
    fun `accepting the filled-in price keeps the offer`() = runBlocking {
        repo.addStore("A")
        val soda = repo.addItem("Soda", 2, 299, MultiBuy(2, 500))
        repo.tick(soda, 299)
        assertEquals(MultiBuy(2, 500), item(soda).multiBuy)
        val chips = repo.addItem("Chips", 3, null, MultiBuy(3, 1000))
        repo.tick(chips, 334)
        assertEquals(334L, item(chips).priceCents)
        assertEquals("a first single price does not contradict the offer", MultiBuy(3, 1000), item(chips).multiBuy)
        repo.untick(soda)
        assertEquals(MultiBuy(2, 500), item(soda).multiBuy)
    }

    @Test
    fun `typing another price drops the offer that came with the old one`() = runBlocking {
        repo.addStore("A")
        val soda = repo.addItem("Soda", 2, 299, MultiBuy(2, 500))
        repo.tick(soda, 349)
        assertNull(item(soda).multiBuy)
        assertEquals(349L, item(soda).priceCents)
    }

    @Test
    fun `adding more at the same price keeps the offer`() = runBlocking {
        repo.addStore("A")
        val soda = repo.addItem("Soda", 1, 299, MultiBuy(2, 500))
        repo.addItem("Soda", 1, 299)
        repo.addItem("Soda", 1)
        assertEquals(MultiBuy(2, 500), item(soda).multiBuy)
        assertEquals(3, item(soda).quantity)
    }

    @Test
    fun `an offer without a single price leaves the remembered price for odd ones`() = runBlocking {
        repo.addStore("A")
        buy("Soda" to 299L)
        val soda = item(repo.addItem("Soda", 3, multiBuy = MultiBuy(2, 500)))
        assertEquals(299L, soda.priceCents)
        assertTrue(soda.priceIsRemembered)
        assertEquals(MultiBuy(2, 500), soda.multiBuy)
        repo.removeItem(soda.id)
        assertEquals("half the offer is not what one costs", 299L, item(repo.addItem("Soda")).priceCents)
    }

    @Test
    fun `an offer seen on this trip survives switching store and renaming`() = runBlocking {
        val a = repo.addStore("A")
        val b = repo.addStore("B")
        buy("Soda" to 299L, "Cola" to 199L)
        repo.switchStore(b)
        buy("Soda" to 350L)
        repo.switchStore(a)
        val soda = repo.addItem("Soda", 2)
        repo.tick(soda, null, MultiBuy(2, 500))
        repo.switchStore(b)
        assertEquals(350L to MultiBuy(2, 500), item(soda).priceCents to item(soda).multiBuy)
        repo.updateItem(soda, "Cola", 2)
        assertEquals(199L to MultiBuy(2, 500), item(soda).priceCents to item(soda).multiBuy)
        assertTrue(item(soda).priceIsRemembered)
    }

    @Test
    fun `the price paid is remembered at the store where the trip was finished`() = runBlocking {
        val a = repo.addStore("A")
        val b = repo.addStore("B")
        repo.switchStore(b)
        buy("Milk" to 350L, "Chips" to 100L)
        repo.switchStore(a)
        now += 1_000
        repo.tick(repo.addItem("Milk"), 399)
        repo.tick(repo.addItem("Chips"), null, MultiBuy(2, 500))
        repo.setPrice(items().last().id, null, MultiBuy(2, 500))
        repo.switchStore(b)
        repo.finishTrip(keepUnticked = true)
        assertEquals(399L, item(repo.addItem("Milk")).priceCents)
        assertEquals(250L, item(repo.addItem("Chips")).priceCents)
    }

    @Test
    fun `a price paid is remembered even when the store it was typed at is deleted`() = runBlocking {
        val a = repo.addStore("A")
        repo.addStore("B")
        repo.tick(repo.addItem("Milk"), 399)
        repo.deleteStore(a)
        repo.finishTrip(keepUnticked = true)
        assertEquals(399L, item(repo.addItem("Milk")).priceCents)
    }

    @Test
    fun `a price never bought stays with the store it was seen at`() = runBlocking {
        val a = repo.addStore("A")
        val b = repo.addStore("B")
        repo.switchStore(b)
        buy("Milk" to 350L)
        repo.switchStore(a)
        repo.addItem("Milk", priceCents = 399)
        repo.switchStore(b)
        repo.finishTrip(keepUnticked = true)
        assertEquals(350L, items().single().priceCents)
        repo.switchStore(a)
        assertEquals(399L, items().single().priceCents)
    }

    @Test
    fun `when the store was wrong all along, the prices of the trip count for the right one and for no other`() = runBlocking {
        val a = repo.addStore("A")
        val b = repo.addStore("B")
        buy("Milk" to 145L, "Jam" to 180L)
        repo.switchStore(b)
        buy("Jam" to 210L)
        repo.switchStore(a)
        repo.tick(repo.addItem("Milk"), 199)
        repo.addItem("Jam", priceCents = 250)
        repo.addItem("Tea")
        repo.correctStore(b)
        assertEquals(mapOf("Milk" to 199L, "Jam" to 250L, "Tea" to null), items().associate { it.name to it.priceCents })
        repo.finishTrip(keepUnticked = false)
        assertEquals(listOf(199L, 250L), listOf("Milk", "Jam").map { item(repo.addItem(it)).priceCents })
        repo.switchStore(a)
        assertEquals(mapOf("Milk" to 145L, "Jam" to 180L), items().associate { it.name to it.priceCents })
    }

    @Test
    fun `correcting to a store that is not there or already chosen changes nothing`() = runBlocking {
        val a = repo.addStore("A")
        repo.tick(repo.addItem("Milk"), 199)
        repo.correctStore(99)
        repo.correctStore(a)
        assertEquals(a, repo.activeTrip.first()!!.store.id)
        repo.finishTrip(keepUnticked = false)
        assertEquals(199L, item(repo.addItem("Milk")).priceCents)
    }

    @Test
    fun `clearing a price forgets the mistake at every store it was carried to`() = runBlocking {
        repo.addStore("A")
        val b = repo.addStore("B")
        buy("Milk" to 300L)
        val id = repo.addItem("Milk")
        repo.setPrice(id, 39_900)
        repo.switchStore(b)
        repo.setPrice(id, null)
        repo.removeItem(id)
        assertEquals(300L, item(repo.addItem("Milk")).priceCents)
    }

    @Test
    fun `the newest price wins even when the clock was set back`() = runBlocking {
        repo.addStore("A")
        buy("Milk" to 300L)
        now -= 100_000
        buy("Milk" to 350L)
        assertEquals(350L, item(repo.addItem("Milk")).priceCents)
    }

    @Test
    fun `a price that moves with a corrected name is no newer than it was, even when the clock was set back`() = runBlocking {
        repo.addStore("A")
        val id = repo.addItem("Tea")
        repo.tick(id, 447)
        now -= 500
        repo.tick(repo.addItem("Tea bags"), 59)
        repo.updateItem(id, "Tea bags", 1)
        assertEquals(59L, item(repo.addItem("Tea bags")).priceCents)
    }

    @Test
    fun `unticking keeps the price`() = runBlocking {
        repo.addStore("A")
        val id = repo.addItem("Milk")
        repo.tick(id, 399)
        repo.untick(id)
        assertNull(item(id).pickedAtMillis)
        assertEquals(399L, item(id).priceCents)
    }

    @Test
    fun `clearing a price also forgets the mistake`() = runBlocking {
        repo.addStore("A")
        buy("Milk" to 300L)
        val id = repo.addItem("Milk")
        repo.setPrice(id, 39_900)
        repo.setPrice(id, null)
        assertNull(item(id).priceCents)
        assertFalse(item(id).priceIsRemembered)
        repo.removeItem(id)
        assertEquals(300L, item(repo.addItem("Milk")).priceCents)
    }

    @Test
    fun `removing an offer leaves the single price as it was`() = runBlocking {
        repo.addStore("A")
        buy("Milk" to 175L)
        val milk = repo.addItem("Milk", 2, multiBuy = MultiBuy(2, 300))
        repo.removeOffer(milk)
        assertEquals(175L, item(milk).priceCents)
        assertTrue("last time's price was not confirmed", item(milk).priceIsRemembered)
        assertNull(item(milk).multiBuy)
        repo.setPrice(milk, 180, MultiBuy(2, 300))
        repo.removeOffer(milk)
        assertEquals(180L to false, item(milk).priceCents to item(milk).priceIsRemembered)
        assertNull(item(milk).multiBuy)
    }

    @Test
    fun `removing an offer without a single price forgets its share and brings last time's price back`() = runBlocking {
        repo.addStore("A")
        buy("Milk" to 175L)
        val milk = repo.addItem("Milk", 2)
        repo.setPrice(milk, null, MultiBuy(2, 300))
        assertNull(item(milk).priceCents)
        repo.removeOffer(milk)
        assertEquals(175L to true, item(milk).priceCents to item(milk).priceIsRemembered)
        assertNull(item(milk).multiBuy)
        val bread = repo.addItem("Bread", 2, multiBuy = MultiBuy(2, 300))
        repo.removeOffer(bread)
        assertNull(item(bread).priceCents)
        assertFalse(item(bread).priceIsRemembered)
    }

    @Test
    fun `the remembered price is the newest at this store, else the newest anywhere`() = runBlocking {
        val a = repo.addStore("A")
        val b = repo.addStore("B")
        val c = repo.addStore("C")
        buy("Milk" to 300L)
        buy("Milk" to 310L)
        repo.switchStore(b)
        buy("Milk" to 450L)
        assertEquals(450L, item(repo.addItem("Milk")).priceCents)
        repo.switchStore(a)
        assertEquals(310L, items().single().priceCents)
        repo.switchStore(c)
        assertEquals(450L, items().single().priceCents)
    }

    @Test
    fun `a price confirmed on an item that was never bought is still remembered`() = runBlocking {
        repo.addStore("A")
        repo.addItem("Milk", priceCents = 399)
        repo.finishTrip(keepUnticked = false)
        val id = repo.addItem("Milk")
        assertEquals(399L, item(id).priceCents)
        assertTrue(item(id).priceIsRemembered)
    }

    @Test
    fun `an offer is not carried to the next trip`() = runBlocking {
        repo.addStore("A")
        repo.tick(repo.addItem("Soda"), 299, MultiBuy(2, 500))
        repo.setPrice(repo.addItem("Chips"), null, MultiBuy(3, 1000))
        repo.finishTrip(keepUnticked = true)
        val soda = item(repo.addItem("Soda"))
        assertEquals(299L, soda.priceCents)
        assertNull(soda.multiBuy)
        val chips = items().single { it.name == "Chips" }
        assertEquals("a third of the offer, rounded up", 334L, chips.priceCents)
        assertNull(chips.multiBuy)
        assertTrue(chips.priceIsRemembered)
    }

    // Finishing

    @Test
    fun `finishing keeps unticked items for next time when asked`() = runBlocking {
        val a = repo.addStore("A")
        val milk = repo.addItem("Milk")
        repo.addItem("Bread", 3, 250, barcode = "3017620422003")
        repo.tick(milk, 399)
        val old = trip().id
        repo.finishTrip(keepUnticked = true)
        assertNotEquals(old, trip().id)
        assertEquals(a, trip().store.id)
        val bread = items().single()
        assertEquals("Bread", bread.name)
        assertEquals(3, bread.quantity)
        assertEquals("3017620422003", bread.barcode)
        assertEquals(250L, bread.priceCents)
        assertTrue("last trip's price is not confirmed on this one", bread.priceIsRemembered)
    }

    @Test
    fun `finishing can drop unticked items`() = runBlocking {
        repo.addStore("A")
        repo.tick(repo.addItem("Milk"), 399)
        repo.addItem("Bread")
        repo.finishTrip(keepUnticked = false)
        assertEquals(emptyList<ListItem>(), items())
    }

    @Test
    fun `history holds ticks in the order they happened, newest trip last`() = runBlocking {
        val a = repo.addStore("A")
        val ids = listOf("Milk", "Bread", "Apples").map { repo.addItem(it) }
        for ((at, id) in listOf(10L to ids[2], 20L to ids[0], 30L to ids[1])) {
            now = at
            repo.tick(id, null)
        }
        now = 40
        repo.finishTrip(keepUnticked = true)
        now = 50
        repo.tick(repo.addItem("Eggs"), null)
        now = 60
        repo.finishTrip(keepUnticked = true)
        assertEquals(
            listOf(
                FinishedTrip(40, listOf(Tick("apples", 10), Tick("milk", 20), Tick("bread", 30))),
                FinishedTrip(60, listOf(Tick("eggs", 50))),
            ),
            repo.history(a).first(),
        )
    }

    @Test
    fun `ticks keep their order in a burst and when the clock is set back`() = runBlocking {
        val a = repo.addStore("A")
        val ids = listOf("Milk", "Bread", "Apples", "Eggs").map { repo.addItem(it) }
        repo.tick(ids[2], null)
        repo.tick(ids[0], null)
        now -= 500
        repo.tick(ids[3], null)
        repo.tick(ids[1], null)
        repo.finishTrip(keepUnticked = true)
        val ticks = repo.history(a).first().single().ticks
        assertEquals(listOf("apples", "milk", "eggs", "bread"), ticks.map { it.itemKey })
        assertEquals(ticks.map { it.atMillis }.sorted().distinct(), ticks.map { it.atMillis })
    }

    @Test
    fun `the newest trip is last even when the clock was set back`() = runBlocking {
        val a = repo.addStore("A")
        val b = repo.addStore("B")
        val c = repo.addStore("C")
        buy("Milk" to null)
        repo.switchStore(b)
        buy("Tea" to null)
        now -= 100_000
        repo.switchStore(a)
        buy("Bread" to null)
        assertEquals(listOf("milk", "bread"), repo.history(a).first().map { it.ticks.single().itemKey })
        repo.switchStore(c)
        repo.deleteStore(c)
        assertEquals("the store visited last takes over", a, trip().store.id)
    }

    @Test
    fun `a trip with nothing ticked leaves no history`() = runBlocking {
        val a = repo.addStore("A")
        repo.addItem("Milk")
        repo.finishTrip(keepUnticked = true)
        assertEquals(emptyList<FinishedTrip>(), repo.history(a).first())
        assertEquals(listOf("Milk"), items().map { it.name })
    }

    @Test
    fun `history belongs to its store`() = runBlocking {
        val a = repo.addStore("A")
        val b = repo.addStore("B")
        buy("Milk" to 300L)
        repo.switchStore(b)
        buy("Bread" to 200L)
        assertEquals(listOf("milk"), repo.history(a).first().single().ticks.map { it.itemKey })
        assertEquals(listOf("bread"), repo.history(b).first().single().ticks.map { it.itemKey })
    }

    @Test
    fun `items of a finished trip can no longer be changed`() = runBlocking {
        val a = repo.addStore("A")
        val milk = repo.addItem("Milk")
        repo.tick(milk, 399)
        repo.finishTrip(keepUnticked = true)
        val before = repo.history(a).first()
        repo.untick(milk)
        repo.updateItem(milk, "Bread", 4)
        repo.setPrice(milk, 1)
        repo.removeItem(milk)
        assertEquals(before, repo.history(a).first())
        assertEquals(399L, item(repo.addItem("Milk")).priceCents)
    }

    @Test
    fun `finishing that fails half way changes nothing`() = runBlocking {
        val a = repo.addStore("A")
        repo.tick(repo.addItem("Milk"), 399)
        repo.addItem("Bread")
        val before = trip()
        val broken = RoomShoppingRepository(db) { error("no clock") }
        assertThrows<IllegalStateException> { broken.finishTrip(keepUnticked = false) }
        assertEquals(before, trip())
        assertEquals(emptyList<FinishedTrip>(), repo.history(a).first())
    }

    // Suggestions

    @Test
    fun `suggestions match the start of any word, most often bought first`() = runBlocking {
        repo.addStore("A")
        buy("Whole milk" to 399L, "Milk chocolate" to 250L, "Buttermilk" to 199L)
        buy("Milk chocolate" to 275L)
        assertEquals(
            listOf(Suggestion("Milk chocolate", 275, 2), Suggestion("Whole milk", 399, 1)),
            repo.suggestions("MIL"),
        )
        assertEquals(listOf("Whole milk"), repo.suggestions("whole mi").map { it.name })
        assertEquals(emptyList<Suggestion>(), repo.suggestions("ilk"))
        assertEquals(emptyList<Suggestion>(), repo.suggestions("%"))
    }

    @Test
    fun `suggestions treat every character as itself and work in any script`() = runBlocking {
        repo.addStore("A")
        buy("Ben & Jerry's" to null, "2% milk" to null, "100_juice" to null, "Crème brûlée" to null)
        buy("牛乳" to null, "חלב טרי" to null, "Молоко" to null, "\uD83E\uDD5B" to null)
        val expected = mapOf(
            "ben & j" to listOf("Ben & Jerry's"), "jerry's" to listOf("Ben & Jerry's"), "2%" to listOf("2% milk"),
            "juice" to listOf("100_juice"), "BRÛ" to listOf("Crème brûlée"), "牛" to listOf("牛乳"),
            "טרי" to listOf("חלב טרי"), "МОЛ" to listOf("Молоко"), "\uD83E\uDD5B" to listOf("\uD83E\uDD5B"),
            "_" to emptyList(), "%" to emptyList(), "2_" to listOf("2% milk"), "m%k" to emptyList(), "'" to emptyList(),
        )
        assertEquals(expected, expected.mapValues { (prefix, _) -> repo.suggestions(prefix).map { it.name } })
        assertEquals(emptyList<Suggestion>(), repo.suggestions("", limit = 0))
    }

    @Test
    fun `a blank prefix suggests the most bought overall`() = runBlocking {
        repo.addStore("A")
        buy("Milk" to null, "Bread" to null, "Eggs" to null)
        buy("Eggs" to null, "Bread" to null)
        buy("Eggs" to null)
        assertEquals(listOf("Eggs", "Bread", "Milk"), repo.suggestions(" ").map { it.name })
        assertEquals(listOf("Eggs", "Bread"), repo.suggestions("", limit = 2).map { it.name })
        assertNull(repo.suggestions("").first().lastPriceCents)
    }

    @Test
    fun `items waiting on the list are not suggested but ones in the cart are`() = runBlocking {
        repo.addStore("A")
        buy("Milk" to 300L, "Bread" to 200L)
        repo.addItem("milk")
        val bread = repo.addItem("Bread")
        assertEquals(emptyList<Suggestion>(), repo.suggestions(""))
        repo.tick(bread, null)
        assertEquals(listOf("Bread"), repo.suggestions("").map { it.name })
    }

    @Test
    fun `buying two lines of the same thing on one trip counts once`() = runBlocking {
        repo.addStore("A")
        buy("Milk" to 300L, "Milk" to 310L)
        assertEquals(listOf(Suggestion("Milk", 310, 1)), repo.suggestions("milk"))
    }
}
