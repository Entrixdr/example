package app.aisle.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.aisle.core.MultiBuy
import app.aisle.data.db.AisleDatabase
import app.aisle.data.db.TripItemEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.random.Random

/** Long random shopping trips against a database file, held against a [ShoppingBook] after every step. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ShoppingAttackTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private var now = 1_800_000_000_000L
    private var starts = 0
    private lateinit var db: AisleDatabase
    private lateinit var repo: ShoppingRepository

    private fun open(name: String) {
        db = Room.databaseBuilder(app, AisleDatabase::class.java, name).build()
        repo = RoomShoppingRepository(db) { now }
    }

    /** What is on the disk when the phone stops the app goes to the next start as it is, without closing anything first. */
    private fun kill() {
        val old = app.getDatabasePath("attack$starts.db")
        starts++
        for (end in listOf("", "-wal")) {
            val part = old.resolveSibling(old.name + end)
            if (part.exists()) part.copyTo(old.resolveSibling("attack$starts.db$end"))
        }
        db.close()
        open("attack$starts.db")
    }

    @After
    fun tearDown() = db.close()

    private fun ListItem.toLine() =
        ShoppingBook.Line(id, name, quantity, priceCents, priceIsRemembered, multiBuy, pickedAtMillis != null)

    private fun TripItemEntity.toLine() = ShoppingBook.Line(
        id, name, quantity, priceCents, priceIsRemembered, multiBuyQuantity?.let { MultiBuy(it, multiBuyTotalCents!!) }, pickedAtMillis != null,
    )

    private suspend fun compare(book: ShoppingBook, isInOrder: Boolean, what: String) {
        fun List<String>.asTicked() = if (isInOrder) this else sorted()
        val trip = repo.activeTrip.first()!!
        assertEquals(what, book.shop, trip.store.id)
        assertEquals(what, book.lines.sortedBy { it.id }, trip.items.map { it.toLine() }.sortedBy { it.id })
        assertEquals(what, book.shops, repo.stores.first().map { it.id })
        for (shop in book.shops) {
            val past = book.past.filter { it.shop == shop }
            assertEquals(what, past.map { trip -> trip.ticked.map { it.key }.asTicked() }, repo.history(shop).first().map { trip -> trip.ticks.map { it.itemKey }.asTicked() })
        }
        val kept = db.openHelper.writableDatabase.query("SELECT id FROM trips WHERE finishedAtMillis IS NOT NULL ORDER BY id")
            .use { rows -> buildList { while (rows.moveToNext()) add(rows.getLong(0)) } }
        assertEquals(what, book.past.map { it.ticked.sortedBy(ShoppingBook.Line::id) }, kept.map { trip -> db.shopping().items(trip).map { it.toLine() }.sortedBy { it.id } })
        for (name in names) assertEquals("$what: last time's price of $name", book.lastTime(keyOf(name)), db.shopping().rememberedPrice(keyOf(name), book.shop))
    }

    private val names = listOf("Milk", "Bread", "Eggs", "Tea bags", "Crème fraîche", "Loo roll")

    @Test
    fun `no item and no price is lost or doubled on long random trips, even when the app is stopped`() = runBlocking {
        open("attack0.db")
        db.close()
        repeat(ROUNDS) { round ->
            starts++
            open("attack$starts.db")
            val random = Random(round)
            val book = ShoppingBook()
            for (name in listOf("A", "B", "C")) book.addShop(repo.addStore(name))
            val removed = ArrayDeque<Pair<ListItem, ShoppingBook.Removed>>()
            val done = mutableListOf<String>()
            fun somePrice() = random.nextLong(1, 900).takeIf { random.nextInt(3) > 0 }
            fun someOffer() = MultiBuy(random.nextInt(2, 5), random.nextLong(1, 900)).takeIf { random.nextInt(3) == 0 }
            repeat(STEPS) {
                now += random.nextLong(0, 90_000)
                // A phone that corrects its clock. The order of what is ticked and brought back is then anyone's guess.
                if (round % 2 == 1 && random.nextInt(40) == 0) now -= random.nextLong(0, 7_200_000)
                val line = book.lines.randomOrNull(random)
                val shop = book.shops.random(random)
                val what = random.nextInt(100)
                done += "$what ${line?.id} $shop"
                when {
                    what < 25 || line == null -> {
                        val name = names.random(random)
                        val quantity = random.nextInt(1, 7)
                        val (price, offer) = somePrice().takeIf { random.nextInt(3) == 0 } to someOffer()
                        book.add(repo.addItem(name, quantity, price, offer), name, quantity, price, offer)
                    }
                    what < 45 -> {
                        val (price, offer) = somePrice() to someOffer()
                        repo.tick(line.id, price, offer)
                        book.tick(line.id, price, offer)
                    }
                    what < 52 -> {
                        repo.untick(line.id)
                        book.untick(line.id)
                    }
                    what < 60 -> {
                        val (price, offer) = somePrice() to someOffer()
                        repo.setPrice(line.id, price, offer)
                        book.setPrice(line.id, price, offer)
                    }
                    what < 64 -> if (line.offer != null) {
                        repo.removeOffer(line.id)
                        book.removeOffer(line.id)
                    }
                    what < 70 -> {
                        val (name, quantity) = names.random(random) to random.nextInt(1, 9)
                        repo.updateItem(line.id, name, quantity)
                        book.rename(line.id, name, quantity)
                    }
                    what < 77 -> {
                        val item = repo.activeTrip.first()!!.items.first { it.id == line.id }
                        repo.removeItem(line.id)
                        removed += item to book.remove(line.id)
                    }
                    what < 84 -> removed.removeLastOrNull()?.let { (item, taken) ->
                        repo.restoreItem(item)
                        val now = repo.activeTrip.first()!!.items.map { it.toLine() }
                        book.undo(taken) { id -> now.find { it.id == id } }
                    }
                    what < 88 -> {
                        repo.switchStore(shop)
                        book.switch(shop)
                    }
                    what < 91 -> {
                        repo.moveOn(shop)
                        book.moveOn(shop)
                    }
                    what < 95 -> {
                        val keep = random.nextInt(4) > 0
                        repo.finishTrip(keep)
                        book.finish(keep)
                    }
                    what < 96 -> if (book.shops.size > 1) {
                        repo.deleteStore(shop)
                        book.deleteShop(shop, heir = repo.activeTrip.first()!!.store.id)
                    }
                    else -> kill()
                }
                compare(book, isInOrder = round % 2 == 0, "round $round after ${done.takeLast(12)}")
            }
            db.close()
        }
        open("attack0.db")
    }

    private companion object {
        const val ROUNDS = 20
        const val STEPS = 80
    }
}
