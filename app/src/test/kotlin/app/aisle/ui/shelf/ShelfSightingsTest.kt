package app.aisle.ui.shelf

import app.aisle.core.map.EverSeen
import app.aisle.core.map.TripTrace
import app.aisle.core.walk.WalkPoint
import app.aisle.data.SeenProduct
import app.aisle.data.Shelved
import app.aisle.data.StoreMapRepository
import app.aisle.data.TakenOut
import app.aisle.data.Walk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Remembers each write as the view it went to and what was in it. */
class FakeStoreMap : StoreMapRepository {
    val writes = mutableListOf<Pair<Long, List<SeenProduct>>>()
    private var views = 0L

    val byView get() = writes.groupBy({ it.first }, { it.second }).mapValues { (_, w) -> w.flatten().map { it.name } }

    override suspend fun sawOnShelf(products: List<SeenProduct>, viewId: Long?, aisleId: Long?): Long {
        val id = viewId ?: ++views
        writes += id to products
        return id
    }

    override fun traces(storeId: Long): Flow<List<TripTrace>> = emptyFlow()
    override fun walks(storeId: Long): Flow<List<Walk>> = emptyFlow()
    override fun everSeen(storeId: Long): Flow<EverSeen> = emptyFlow()
    override suspend fun addAtShelf(product: SeenProduct, aisleId: Long?, atMillis: Long?) = Unit
    override fun shelved(storeId: Long, sinceMillis: Long): Flow<List<Shelved>> = emptyFlow()
    override suspend fun takeBack(storeId: Long, itemKey: String, aisleId: Long?, sinceMillis: Long): TakenOut? = null
    override suspend fun correctNameIn(storeId: Long, itemKey: String, aisleId: Long?, sinceMillis: Long, name: String) = Unit
    override suspend fun takeOut(storeId: Long, itemKeys: Set<String>, aisleId: Long?): TakenOut? = null
    override suspend fun putBack(taken: TakenOut) = Unit
    override suspend fun correctName(storeId: Long, itemKeys: Set<String>, name: String) = Unit
    override suspend fun lastAisles(storeId: Long, itemKeys: Collection<String>): Map<String, Long> = emptyMap()
    override suspend fun moveToAisle(from: Long?, to: Long?, sinceMillis: Long) = Unit
    override suspend fun scanned(product: SeenProduct) = Unit
    override suspend fun startWalk(): Long? = null
    override suspend fun addSteps(walkId: Long, points: List<WalkPoint>) = true
    override suspend fun deleteSteps() = Unit
}

class ShelfSightingsTest {
    private val map = FakeStoreMap()
    private val sightings = ShelfSightings({ products, view -> map.sawOnShelf(products, view) })

    private fun products(vararg names: String) = names.map { SeenProduct(it, 100L + it.length) }

    /** Four frames a second from [from] until [to], in milliseconds. */
    private suspend fun look(from: Long, to: Long, vararg names: String) {
        for (at in from until to step 250) {
            sightings.saw(products(*names), at)
            sightings.write(at)
        }
    }

    @Test fun `one shelf is one view however long the phone stays`() = runBlocking {
        look(0, 1000, "Jam")
        look(1000, 9000, "Jam", "Honey", "Marmalade")
        assertEquals(mapOf(1L to listOf("Jam", "Honey", "Marmalade")), map.byView)
    }

    @Test fun `what is being written is not lost when the screen closes`() = runBlocking {
        val goOn = CompletableDeferred<Unit>()
        val sightings = ShelfSightings({ products, viewId ->
            goOn.await()
            map.sawOnShelf(products, viewId)
        })
        sightings.saw(products("Jam"), 0)
        val screen = launch(start = CoroutineStart.UNDISPATCHED) { sightings.write(1_000) }
        screen.cancel()
        goOn.complete(Unit)
        screen.join()
        assertEquals(mapOf(1L to listOf("Jam")), map.byView)
    }

    @Test fun `writes are at most one a second`() = runBlocking {
        val shelf = arrayOf("Jam", "Honey", "Marmalade", "Syrup", "Treacle", "Lemon curd", "Peanut butter", "Nutella", "Tahini", "Biscoff")
        for (i in shelf.indices) look(i * 300L, i * 300L + 300, *shelf.take(i + 1).toTypedArray())
        assertTrue("${map.writes.size}", map.writes.size <= 4)
        sightings.write(3000, isLast = true)
        assertEquals(shelf.toSet(), map.byView.getValue(1).toSet())
    }

    @Test fun `a tag that drops out for a moment does not start a new view`() = runBlocking {
        look(0, 3000, "Jam", "Honey")
        look(3000, 3500, "Marmalade")
        look(3500, 5000, "Honey", "Marmalade")
        assertEquals(mapOf(1L to listOf("Jam", "Honey", "Marmalade")), map.byView)
    }

    @Test fun `another shelf is another view`() = runBlocking {
        look(0, 3000, "Jam", "Honey")
        look(3000, 6000, "Bleach", "Soap")
        assertEquals(mapOf(1L to listOf("Jam", "Honey"), 2L to listOf("Bleach", "Soap")), map.byView)
    }

    @Test fun `walking along an aisle gives several views although each picture overlaps the last`() = runBlocking {
        val aisle = listOf("Jam", "Honey", "Syrup", "Flour", "Sugar", "Yeast", "Raisins", "Almonds", "Vanilla", "Cocoa")
        for (i in 0..7) look(i * 1500L, i * 1500L + 1500, *aisle.subList(i, i + 3).toTypedArray())
        sightings.write(20_000, isLast = true)
        assertTrue("${map.byView}", map.byView.size >= 2)
        assertEquals("nothing is lost", aisle.toSet(), map.byView.values.flatten().toSet())
        assertTrue("one view does not span the aisle", map.byView.values.none { "Jam" in it && "Raisins" in it })
    }

    @Test fun `the same shelf after a few seconds away is a new view`() = runBlocking {
        look(0, 2000, "Jam")
        look(9000, 11_000, "Jam")
        assertEquals(mapOf(1L to listOf("Jam"), 2L to listOf("Jam")), map.byView)
    }

    @Test fun `a misread letter does not make it another shelf`() = runBlocking {
        look(0, 3000, "Avonmore Custard")
        sightings.saw(listOf(SeenProduct("Avonmre Custard", 116)), 3000)
        sightings.saw(listOf(SeenProduct("Avonmre Custard", 116)), 4500)
        sightings.write(5000, isLast = true)
        assertEquals(setOf(1L), map.byView.keys)
    }

    @Test fun `an uncertain price waits for a certain one, then goes without`() = runBlocking {
        fun uncertain(name: String) = SeenProduct(name, null)
        sightings.saw(listOf(uncertain("Jam"), uncertain("Honey")), 0)
        sightings.write(0)
        sightings.saw(listOf(SeenProduct("Jam", 200), uncertain("Honey")), 1000)
        sightings.write(1000)
        assertEquals(listOf(listOf(SeenProduct("Jam", 200))), map.writes.map { it.second })
        sightings.saw(listOf(uncertain("Honey")), 3500)
        sightings.write(3500)
        assertEquals(listOf(uncertain("Honey")), map.writes.last().second)
    }

    @Test fun `a photo of another shelf needs no second look`() = runBlocking {
        look(0, 2000, "Jam")
        sightings.saw(products("Bleach"), 2500, isWhole = true)
        sightings.write(2500, isLast = true)
        assertEquals(mapOf(1L to listOf("Jam"), 2L to listOf("Bleach")), map.byView)
    }

    @Test fun `leaving right after moving on loses nothing`() = runBlocking {
        look(0, 2000, "Jam")
        sightings.saw(products("Bleach"), 2100)
        sightings.write(2200, isLast = true)
        assertEquals(mapOf(1L to listOf("Jam"), 2L to listOf("Bleach")), map.byView)
    }

    @Test fun `a tag that gets a better name before it is written is one product`() = runBlocking {
        look(0, 750, "HARTLEYS", "Honey")
        assertTrue("there is time for a better name", map.writes.isEmpty())
        sightings.rename(mapOf("HARTLEYS" to "Hartley's Raspberry Jam"))
        sightings.saw(listOf(SeenProduct("Hartley's Raspberry Jam", 108)), 1000)
        sightings.write(1000)
        assertEquals(mapOf(1L to listOf("Honey", "Hartley's Raspberry Jam")), map.byView)
    }

    @Test fun `a better name does not make it another shelf`() = runBlocking {
        look(0, 3000, "XK ZR")
        sightings.rename(mapOf("XK ZR" to "Hartley's Raspberry Jam"))
        for (at in 3000L until 6000 step 250) {
            sightings.saw(listOf(SeenProduct("Hartley's Raspberry Jam", 170)), at)
            sightings.write(at)
        }
        assertEquals(setOf(1L), map.byView.keys)
    }

    @Test fun `a better name that was written already is not written again`() = runBlocking {
        look(0, 2000, "Custard")
        look(2000, 2250, "Custard", "CUSTD")
        sightings.rename(mapOf("CUSTD" to "Custard"))
        sightings.write(9000, isLast = true)
        assertEquals(mapOf(1L to listOf("Custard")), map.byView)
    }

    @Test fun `tags without a name are not for the map`() = runBlocking {
        look(0, 2000, "", " - ")
        assertTrue(map.writes.isEmpty())
    }

    // --- from one aisle to the next ---

    @Test fun `what is still in view when the user goes to another aisle does not go there`() = runBlocking {
        look(0, 3000, "Jam", "Honey")
        sightings.leaveAisle(3000)
        look(3000, 6000, "Jam", "Honey", "Marmalade")
        assertEquals(listOf("Jam", "Honey"), map.byView.values.flatten())
        look(6250, 9000, "Tea", "Coffee")
        assertEquals(mapOf(1L to listOf("Jam", "Honey"), 2L to listOf("Tea", "Coffee")), map.byView)
    }

    @Test fun `what is still to be written when the user goes to another aisle stays out of it`() = runBlocking {
        lateinit var leaving: ShelfSightings
        leaving = ShelfSightings({ products, view -> map.sawOnShelf(products, view).also { leaving.leaveAisle(400) } })
        leaving.saw(products("Jam", "Honey"), 0)
        leaving.saw(products("Bleach", "Soap"), 400, isWhole = true)
        leaving.write(400, isLast = true)
        assertEquals(mapOf(1L to listOf("Jam", "Honey")), map.byView)
    }

    @Test fun `what stood in the aisle before can stand in the next one too`() = runBlocking {
        look(0, 3000, "Jam", "Honey")
        sightings.leaveAisle(3000)
        look(8000, 10_000, "Jam")
        assertEquals(listOf("Jam", "Honey", "Jam"), map.byView.values.flatten())
    }

    @Test fun `a photo is always of where the user is now`() = runBlocking {
        look(0, 3000, "Jam")
        sightings.leaveAisle(3000)
        sightings.saw(products("Jam"), 3500, isWhole = true)
        sightings.write(3500, isLast = true)
        assertEquals(mapOf(1L to listOf("Jam"), 2L to listOf("Jam")), map.byView)
    }

    // --- barcodes ---

    @Test fun `a product known by its barcode is written at once, together with the labels beside it`() = runBlocking {
        look(0, 2000, "Jam", "Honey")
        sightings.writeNow(SeenProduct("Marmalade", null), 2000)
        sightings.writeNow(SeenProduct("Jam", null), 2100)
        assertEquals(mapOf(1L to listOf("Jam", "Honey", "Marmalade")), map.byView)
    }

    @Test fun `packs that are scanned one after the other do not all share a view`() = runBlocking {
        for ((i, name) in listOf("Jam", "Honey", "Marmalade", "Tea").withIndex()) sightings.writeNow(SeenProduct(name, null), i * 2500L)
        assertEquals(mapOf(1L to listOf("Jam", "Honey"), 2L to listOf("Marmalade", "Tea")), map.byView)
    }

    @Test fun `what could not be written is tried again`() = runBlocking {
        var isFull = true
        val sightings = ShelfSightings({ products, view -> if (isFull) error("full") else map.sawOnShelf(products, view) })
        sightings.saw(products("Jam"), 0)
        assertTrue(runCatching { sightings.write(2000) }.isFailure)
        assertTrue(runCatching { sightings.writeNow(SeenProduct("Tea", null), 2100) }.isFailure)
        isFull = false
        sightings.write(3000)
        sightings.writeNow(SeenProduct("Tea", null), 3100)
        assertEquals(mapOf(1L to listOf("Jam", "Tea")), map.byView)
    }
}
