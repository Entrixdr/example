package app.aisle.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.aisle.data.db.AisleDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.random.Random

/** Does with lists, shops and aisles whatever comes to mind, and keeps a plain list of what must be on the map of each shop. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NothingMappedIsLostTest {
    private data class Seen(val shop: Long, val trip: Long, val name: String, val aisle: String?, val atMillis: Long)

    private class Book(val db: AisleDatabase, val random: Random) {
        var now = 1_000_000L
        val shopping = RoomShoppingRepository(db) { now }
        val aisles = RoomAisleRepository(db)
        val map = RoomStoreMapRepository(db) { now }
        var seen = listOf<Seen>()
        val named = LinkedHashMap<Long, Map<String, Long>>()
        val ticks = ArrayList<Pair<Long, Long>>()
        var things = 0

        suspend fun trip() = shopping.activeTrip.first()!!
        suspend fun otherShop() = trip().store.id.let { here -> named.keys.filter { it != here }.randomOrNull(random) }
        fun <T> List<T>.some() = this[random.nextInt(size)]

        suspend fun openShop() {
            named[shopping.addStore("Shop ${++things}")] = emptyMap()
        }

        suspend fun nameAisle(shop: Long) {
            val name = "Aisle ${random.nextInt(1, 7)}"
            named[shop] = named.getValue(shop) + (name to aisles.addAisle(shop, name))
        }

        suspend fun look() {
            val trip = trip()
            val aisle = (named.getValue(trip.store.id).toList() + (null to null)).some()
            val names = List(random.nextInt(1, 6)) { "Tin ${random.nextInt(40)}" }.distinct()
            if (random.nextInt(4) == 0) map.addAtShelf(SeenProduct(names[0], null), aisle.second)
            else map.sawOnShelf(names.map { SeenProduct(it, 100) }, aisleId = aisle.second).also { seen = seen + names.drop(1).map { Seen(trip.store.id, trip.id, it, aisle.first, now) } }
            seen = seen + Seen(trip.store.id, trip.id, names[0], aisle.first, now)
        }

        suspend fun buy() {
            shopping.tick(shopping.addItem("Bought ${++things}"), 100)
            ticks += trip().id to now
        }

        suspend fun correct(to: Long) {
            val trip = trip()
            val onTrip = seen.filter { it.trip == trip.id && it.shop == trip.store.id }
            val times = (onTrip.map { it.atMillis } + ticks.filter { it.first == trip.id }.map { it.second }).sortedDescending()
            val since = times.zipWithNext().firstOrNull { (later, earlier) -> later - earlier > 3 * HOUR }?.first ?: times.lastOrNull()
            shopping.correctStore(to)
            val moved = onTrip.filter { since != null && it.atMillis >= since }.toSet()
            seen = seen.map { if (it in moved) it.copy(shop = to) else it }
            named[to] = aisles.aisles(to).first().associate { it.name to it.id }.also { there ->
                assertEquals(named.getValue(to).keys + moved.mapNotNull { it.aisle }, there.keys)
            }
        }

        suspend fun removeAisle(shop: Long) {
            val (name, id) = named.getValue(shop).toList().randomOrNull(random) ?: return
            aisles.removeAisle(id)
            named[shop] = named.getValue(shop) - name
            seen = seen.map { if (it.shop == shop && it.aisle == name) it.copy(aisle = null) else it }
        }

        suspend fun closeShop(shop: Long) {
            shopping.deleteStore(shop)
            named -= shop
            seen = seen.filter { it.shop != shop }
        }

        suspend fun takeOutAndBack() {
            val one = seen.filter { it.shop in named }.randomOrNull(random) ?: return
            val taken = map.takeOut(one.shop, setOf(keyOf(one.name)), named.getValue(one.shop)[one.aisle])!!
            val left = map.everSeen(one.shop).first().lines.filter { it.name == one.name }.map { it.aisle?.name }.toSet()
            assertEquals(seen.filter { it.shop == one.shop && it.name == one.name }.map { it.aisle }.toSet() - one.aisle - null, left)
            map.putBack(taken)
        }

        suspend fun step(): String {
            now += if (random.nextInt(12) == 0) random.nextLong(3 * HOUR - 5, 30 * HOUR) else random.nextLong(1, HOUR / 2)
            when (random.nextInt(24)) {
                in 0..9 -> look().also { return "look" }
                10, 11 -> buy().also { return "buy" }
                12, 13 -> nameAisle(trip().store.id).also { return "name an aisle" }
                14 -> removeAisle(trip().store.id).also { return "remove an aisle" }
                15, 16 -> otherShop()?.let { shopping.switchStore(it) }.also { return "switch" }
                17, 18 -> otherShop()?.let { correct(it) }.also { return "correct" }
                19 -> otherShop()?.let { shopping.moveOn(it) }.also { return "move on" }
                20 -> shopping.finishTrip(keepUnticked = random.nextBoolean()).also { return "finish" }
                21 -> trip().items.forEach { shopping.removeItem(it.id) }.also { return "clear the list" }
                22 -> takeOutAndBack().also { return "take out and put back" }
                else -> if (named.size < 4) openShop().also { return "open a shop" } else closeShop(named.keys.toList().some()).also { return "delete a shop" }
            }
        }

        suspend fun check(done: List<String>) {
            for ((shop, names) in named) {
                val due = seen.filter { it.shop == shop }
                val steps = done.takeLast(12).joinToString()
                assertEquals(steps, names.keys, aisles.aisles(shop).first().map { it.name }.toSet())
                val lines = map.everSeen(shop).first().lines.filter { it.name.startsWith("Tin") }
                assertEquals("search: $steps", due.groupingBy { it.name to it.aisle }.eachCount(), lines.associate { (it.name to it.aisle?.name) to it.times })
                val drawn = map.traces(shop).first().flatMap { it.sightings }.filter { it.name.startsWith("Tin") }
                assertEquals("map: $steps", due.map { Triple(it.name, it.aisle, it.atMillis) }.sortedBy { "$it" }, drawn.map { Triple(it.name, it.aisle?.name, it.atMillis) }.sortedBy { "$it" })
            }
        }
    }

    @Test
    fun `what was read on shelves stays with its shop whatever is done with lists and shops`() = runBlocking {
        for (seed in 1..12) {
            val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AisleDatabase::class.java).build()
            val book = Book(db, Random(seed))
            repeat(2) { book.openShop() }
            val done = ArrayList<String>()
            repeat(70) {
                done += book.step()
                book.check(listOf("seed $seed") + done)
            }
            db.close()
        }
    }

    private fun inShops(test: suspend Book.(market: Long, corner: Long) -> Unit) = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AisleDatabase::class.java).build()
        val book = Book(db, Random(1))
        book.test(book.shopping.addStore("Market"), book.shopping.addStore("Corner Shop"))
        db.close()
    }

    private suspend fun Book.found(shop: Long): Map<String, Long> = map.everSeen(shop).first().lines.associate { it.name to it.lastSeenAtMillis }

    private suspend fun Book.drawn(shop: Long): Set<String> = map.traces(shop).first().flatMap { it.sightings }.map { it.name }.toSet()

    @Test
    fun `what was ticked in a shop that is deleted is not said to be in the shop the list moves to`() = inShops { market, corner ->
        val milk = shopping.addItem("Milk")
        shopping.tick(milk, 145)
        shopping.addItem("Eggs")
        shopping.deleteStore(market)
        assertEquals("the list moves as it is", listOf(true, false), trip().items.map { it.pickedAtMillis != null })
        assertEquals(emptySet<String>() to emptySet<String>(), found(corner).keys to drawn(corner))

        shopping.untick(milk)
        now += HOUR
        shopping.tick(milk, 150)
        assertEquals("this time it was here", mapOf("Milk" to now), found(corner))
    }

    @Test
    fun `what was ticked on an earlier day stays in its shop when only today was in another`() = inShops { market, corner ->
        val yesterday = now
        shopping.tick(shopping.addItem("Milk"), 145)
        now += 24 * HOUR
        shopping.tick(shopping.addItem("Bread"), 120)
        shopping.correctStore(corner)
        assertEquals(mapOf("Milk" to yesterday) to mapOf("Bread" to now), found(market) to found(corner))
        assertEquals(setOf("Milk") to setOf("Bread"), drawn(market) to drawn(corner))
        shopping.finishTrip(keepUnticked = true)
        assertEquals(mapOf("Milk" to yesterday), found(market))

        shopping.switchStore(market)
        shopping.deleteStore(corner)
        assertEquals(setOf("Milk"), found(market).keys)
    }

    private companion object {
        const val HOUR = 3_600_000L
    }
}
