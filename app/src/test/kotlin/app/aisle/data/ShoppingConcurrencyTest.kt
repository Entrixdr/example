package app.aisle.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.aisle.data.db.AisleDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/** Runs against a database file, as the app does, so reads and writes can really overlap. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ShoppingConcurrencyTest {
    private lateinit var db: AisleDatabase
    private lateinit var repo: ShoppingRepository
    private val time = AtomicLong(1_000)

    @Before
    fun setUp() {
        db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), AisleDatabase::class.java, "test.db")
            .build()
        repo = RoomShoppingRepository(db) { time.incrementAndGet() }
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `no item is lost or doubled when ticks, changes and finishing overlap`() = runBlocking<Unit> {
        val a = repo.addStore("A")
        val b = repo.addStore("B")
        repeat(15) { round ->
            val random = Random(round)
            val names = (1..12).map { "item $round $it" }
            val ids = names.map { repo.addItem(it) }
            withContext(Dispatchers.Default) {
                for (id in ids) {
                    launch { delay(random.nextLong(4)); repo.tick(id, id) }
                    launch { delay(random.nextLong(4)); repo.setPrice(id, id) }
                    if (id % 3 == 0L) launch { delay(random.nextLong(4)); repo.untick(id) }
                    if (id % 4 == 0L) launch {
                        val item = repo.activeTrip.first()!!.items.find { it.id == id } ?: return@launch
                        repo.removeItem(id)
                        repo.restoreItem(item)
                    }
                }
                launch { delay(random.nextLong(4)); repo.finishTrip(keepUnticked = true) }
                launch { repo.switchStore(if (round % 2 == 0) b else a) }
            }
            val bought = (repo.history(a).first() + repo.history(b).first()).flatMap { it.ticks }.map { it.itemKey }
            val listed = repo.activeTrip.first()!!.items.map { it.key }
            for (name in names) assertEquals("$name in round $round", 1, (bought + listed).count { it == name })
        }
    }

    @Test
    fun `an action that is cut off either happened completely or not at all`() = runBlocking {
        val a = repo.addStore("A")
        val b = repo.addStore("B")
        val names = (1..10).map { "item $it" }
        for (name in names) repo.addItem(name)
        val random = Random(7)
        repeat(60) { round ->
            val before = repo.activeTrip.first()!!
            before.items.firstOrNull()?.let { repo.tick(it.id, it.id) }
            val action = launch(Dispatchers.Default) {
                if (round % 6 == 0) repo.finishTrip(keepUnticked = true) else repo.switchStore(if (round % 2 == 0) a else b)
            }
            delay(random.nextLong(3))
            action.cancelAndJoin()
            val bought = (repo.history(a).first() + repo.history(b).first()).flatMap { it.ticks }.map { it.itemKey }
            val listed = repo.activeTrip.first()!!.items.map { it.key }
            assertEquals("round $round", names.sorted(), (bought + listed).sorted())
        }
    }

    @Test
    fun `each action shows its result once and nothing in between`() = runBlocking {
        val a = repo.addStore("A")
        val b = repo.addStore("B")
        repo.tick(repo.addItem("Milk"), 300)
        repo.finishTrip(keepUnticked = true)
        val seen = CopyOnWriteArrayList<ActiveTrip?>()
        val watching = launch(Dispatchers.Default) { repo.activeTrip.collect { seen += it } }
        withTimeout(5_000) { while (seen.isEmpty()) delay(5) }

        suspend fun shows(what: String, action: suspend () -> Unit) {
            val before = seen.size
            action()
            val now = repo.activeTrip.first()
            withTimeout(5_000) { while (seen.last() != now) delay(5) }
            delay(60)
            assertEquals(what, listOf(now), seen.drop(before))
        }

        var milk = 0L
        shows("adding with a new price") { milk = repo.addItem("Milk", 2, 350) }
        shows("adding more at another price") { repo.addItem("Milk", 1, 360) }
        shows("ticking") { repo.tick(milk, 370) }
        shows("adding what is in the cart") { repo.addItem("Milk") }
        shows("switching store") { repo.switchStore(b) }
        shows("deleting the active store") { repo.deleteStore(b) }
        shows("removing") { repo.removeItem(milk) }
        shows("finishing") { repo.finishTrip(keepUnticked = true) }
        assertEquals(a, seen.last()?.store?.id)
        assertTrue(seen.none { it == null })
        watching.cancelAndJoin()
    }
}
