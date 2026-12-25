package app.aisle.ui.list

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.aisle.core.MultiBuy
import app.aisle.core.diet.DietProfile
import app.aisle.data.ListItem
import app.aisle.data.RoomShoppingRepository
import app.aisle.data.RoomStoreMapRepository
import app.aisle.data.SeenProduct
import app.aisle.data.Settings
import app.aisle.data.SettingsRepository
import app.aisle.data.ShoppingBook
import app.aisle.data.db.AisleDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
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
import kotlin.random.Random

/** Random tapping on the list, held against a [ShoppingBook] after every tap. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ListAttackTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val watching = CoroutineScope(Dispatchers.Unconfined + Job())
    private val settings = object : SettingsRepository {
        override val settings = MutableStateFlow(Settings())
        override suspend fun setProfile(p: DietProfile) = Unit
        override suspend fun setLimit(cents: Long?) = Unit
        override suspend fun setCurrencySymbol(s: String) = Unit
        override suspend fun setDietNoticeSeen() = Unit
        override suspend fun setStepTracking(on: Boolean) = Unit
    }
    private lateinit var db: AisleDatabase
    private lateinit var repo: RoomShoppingRepository
    private lateinit var shelves: RoomStoreMapRepository
    private lateinit var model: ListViewModel
    private var saved = SavedStateHandle()
    private var now = 1_800_000_000_000L
    private var uptime = 1_000L

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun start() {
        db = Room.databaseBuilder(app, AisleDatabase::class.java, "list.db").build()
        repo = RoomShoppingRepository(db) { now }
        shelves = RoomStoreMapRepository(db) { now }
        model = ListViewModel(repo, shelves, settings, saved, clock = { now }, uptime = { uptime })
        watching.launch { model.state.collect {} }
    }

    private suspend fun stop() {
        model.viewModelScope.coroutineContext.job.cancelAndJoin()
        for (watcher in watching.coroutineContext.job.children) watcher.cancelAndJoin()
        db.close()
    }

    /** What the pad shows. [price] is null until one is typed. */
    private class Pad(line: ShoppingBook.Line) {
        val id = line.id
        var price: Long? = null
        var offer = line.offer
        var isOfferTyped = false
        var isOffer = offer != null
        val isTyped get() = if (isOffer && offer != null) isOfferTyped || price != null else price != null
    }

    private fun ListItem.toLine() =
        ShoppingBook.Line(id, name, quantity, priceCents, priceIsRemembered, multiBuy, pickedAtMillis != null)

    private fun shows(ready: ListState.Ready, book: ShoppingBook) = ready.shop.id == book.shop &&
        (ready.toGet + ready.trolley).map { it.toLine() }.sortedBy { it.id } == book.lines.sortedBy { it.id } &&
        ready.toGet.map { it.id }.toSet() == book.waiting.map { it.id }.toSet() &&
        ready.totals.inCartCents == book.inTrolleyCents && ready.totals.projectedCents == book.projectedCents

    private suspend fun compare(book: ShoppingBook, what: String) {
        try {
            withTimeout(5_000) { model.state.filterIsInstance<ListState.Ready>().first { shows(it, book) } }
        } catch (_: TimeoutCancellationException) {
            val ready = model.state.value as ListState.Ready
            assertEquals(what, book.lines.sortedBy { it.id }, (ready.toGet + ready.trolley).map { it.toLine() }.sortedBy { it.id })
            assertEquals(what, listOf(book.shop, book.inTrolleyCents, book.projectedCents), listOf(ready.shop.id, ready.totals.inCartCents, ready.totals.projectedCents))
        }
    }

    private suspend fun ready(what: (ListState.Ready) -> Boolean = { true }) =
        withTimeout(5_000) { model.state.filterIsInstance<ListState.Ready>().first(what) }

    private fun type(cents: Long) = cents.toString().forEach { digit -> model.changePad { it.digit(digit.digitToInt()) } }

    @Test
    fun `the list and its total are right after any tapping, even when the phone closes the app`() = runBlocking {
        repeat(ROUNDS) { round -> shop(Random(round), "round $round") }
    }

    private suspend fun shop(random: Random, round: String) {
        app.deleteDatabase("list.db")
        saved = SavedStateHandle()
        start()
        val book = ShoppingBook()
        for (name in listOf("A", "B", "C")) book.addShop(repo.addStore(name))
        ready { it.shops.size == 3 }
        var pad: Pad? = null
        var isUnderway = false
        var removed: ShoppingBook.Removed? = null
        val done = mutableListOf<String>()

        /** Going on without saving keeps what was typed. */
        fun keepTyped() = pad?.takeIf { it.isTyped }?.let {
            if (it.isOffer && it.offer != null) book.tick(it.id, it.price, it.offer) else book.setPrice(it.id, it.price)
        }
        fun leavePad() {
            keepTyped()
            pad = null
        }

        repeat(STEPS) {
            now += random.nextLong(1, 90_000)
            uptime += 1_000
            val what = random.nextInt(100)
            val waiting = book.waiting.randomOrNull(random)
            val ticked = book.inTrolley.randomOrNull(random)
            val line = book.lines.randomOrNull(random)
            done += "$what"
            when {
                what < 20 -> {
                    val (text, name, quantity) = typings.random(random)
                    model.type(text)
                    model.add()
                    val id = ready { it.added.isNotEmpty() }.added.single()
                    model.addedShown()
                    ready { it.added.isEmpty() }
                    book.add(id, name, quantity)
                }
                what < 40 -> if (waiting != null) {
                    model.tick(waiting.id)
                    leavePad()
                    book.tick(waiting.id)
                    pad = Pad(book.lines.first { it.id == waiting.id })
                    isUnderway = true
                }
                what < 45 -> if (ticked != null) {
                    model.openPad(ticked.id)
                    leavePad()
                    pad = Pad(book.lines.first { it.id == ticked.id })
                }
                what < 65 -> pad?.let { open ->
                    ready { it.pad?.pad?.itemId == open.id }
                    if (random.nextInt(3) == 0) {
                        model.changePad { it.toggleOffer() }
                        open.isOffer = !open.isOffer
                    }
                    if (random.nextInt(4) > 0) {
                        val cents = random.nextLong(1, 900)
                        // Whatever was typed before is typed over.
                        model.changePad { shown -> generateSequence(shown.erase()) { it.erase() }.first { it.amount == null } }
                        if (open.isOffer) {
                            var count = 0
                            model.changePad { it.moreForOffer().also { more -> count = more.offerCount } }
                            open.offer = MultiBuy(count, cents)
                            open.isOfferTyped = true
                        } else {
                            open.price = cents
                        }
                        type(cents)
                        if (random.nextBoolean()) {
                            model.savePad()
                            leavePad()
                        }
                    }
                }
                what < 68 -> {
                    model.closePad()
                    pad = null
                }
                what < 73 -> if (ticked != null) {
                    if (pad?.id == ticked.id) pad = null else keepTyped()
                    model.putBack(ticked.id)
                    book.untick(ticked.id)
                }
                what < 78 -> if (line != null) {
                    model.deleteItem(line.id)
                    if (pad?.id == line.id) pad = null
                    removed = book.remove(line.id)
                    ready { (it.notice as? Notice.Deleted)?.item?.id == line.id }
                }
                what < 82 -> removed?.let { gone ->
                    if (ready().notice !is Notice.Deleted) return@let
                    model.undoDelete()
                    val again = ready { state -> (state.toGet + state.trolley).any { it.id == gone.line.id } }
                    book.undo(gone) { id -> (again.toGet + again.trolley).find { it.id == id }?.toLine() }
                    removed = null
                }
                what < 85 -> if (line != null) {
                    val (_, name, quantity) = typings.random(random)
                    model.saveItem(line.id, name, quantity)
                    book.rename(line.id, name, quantity)
                }
                what < 87 -> {
                    shelves.scanned(SeenProduct(typings.random(random).second, 100))
                    isUnderway = true
                }
                what < 94 -> {
                    val shop = book.shops.random(random)
                    model.switchShop(shop)
                    if (shop != book.shop && isUnderway) {
                        ready { it.sheet == ListSheet.ChangeShop(shop) }
                        when (random.nextInt(3)) {
                            0 -> model.open(null)
                            1 -> {
                                model.correctShop(shop)
                                book.switch(shop)
                            }
                            else -> {
                                model.moveOn(shop)
                                // The second tap of a double tap.
                                model.moveOn(shop)
                                leavePad()
                                book.moveOn(shop)
                                isUnderway = false
                                ready { it.notice is Notice.Finished }
                                model.noticeSeen()
                                ready { it.notice == null }
                            }
                        }
                    } else {
                        book.switch(shop)
                    }
                }
                what < 97 -> {
                    val keep = random.nextInt(4) > 0
                    model.finishTrip(keep)
                    leavePad()
                    book.finish(keep)
                    isUnderway = false
                    ready { it.notice is Notice.Finished }
                    model.noticeSeen()
                    ready { it.notice == null }
                }
                else -> {
                    stop()
                    start()
                    removed = null
                }
            }
            compare(book, "$round after ${done.takeLast(12)}")
            // Without anything in the trolley or scanned, it is not underway any more.
            if (what in 68 until 82) isUnderway = repo.isTripUnderway()
            pad?.let { open -> ready { it.pad?.pad?.itemId == open.id } }
        }
        stop()
    }

    private companion object {
        const val ROUNDS = 12
        const val STEPS = 70

        /** What is typed, and what that has to mean. */
        val typings = listOf(
            Triple("2 milk", "Milk", 2), Triple("milk", "Milk", 1), Triple("bread x3", "Bread", 3), Triple("6 eggs", "6 eggs", 1),
            Triple("80 tea bags", "80 tea bags", 1), Triple("3 x beans", "Beans", 3), Triple("7up", "7up", 1), Triple("bread", "Bread", 1),
        )
    }
}
