package app.aisle.ui.check

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.aisle.core.OcrFrame
import app.aisle.core.diet.Allergen
import app.aisle.core.diet.DietProfile
import app.aisle.core.diet.FactsSource
import app.aisle.core.diet.ProductFacts
import app.aisle.core.diet.Verdict
import app.aisle.core.map.SightingSource
import app.aisle.core.quality.RankBy
import app.aisle.data.CompareRepository
import app.aisle.data.FailReason
import app.aisle.data.ListItem
import app.aisle.data.ProductResult
import app.aisle.data.RoomCompareRepository
import app.aisle.data.RoomShoppingRepository
import app.aisle.data.RoomStoreMapRepository
import app.aisle.data.ShoppingRepository
import app.aisle.data.db.AisleDatabase
import app.aisle.ui.check.Samples.chocolateBiscuits
import app.aisle.ui.check.Samples.frame
import app.aisle.ui.check.Samples.milkAndNuts
import app.aisle.ui.check.Samples.oatBiscuits
import app.aisle.ui.check.Samples.porridge
import app.aisle.ui.check.Samples.sweets
import app.aisle.ui.shelf.refusingWhenFull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CheckViewModelTest {
    private lateinit var db: AisleDatabase
    private lateinit var shopping: RoomShoppingRepository
    private lateinit var map: RoomStoreMapRepository
    private lateinit var compare: CompareRepository
    private val products = FakeProducts()
    private val settings = FakeSettings(milkAndNuts)
    private val watching = CoroutineScope(Dispatchers.Unconfined + Job())
    private val models = mutableListOf<CheckViewModel>()
    private var now = 1_000L

    /** How many more calls get through before the phone is full. */
    private var room = Int.MAX_VALUE

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AisleDatabase::class.java).build()
        shopping = RoomShoppingRepository(db) { now }
        map = RoomStoreMapRepository(db) { now }
        compare = RoomCompareRepository(db) { now }
        products.list(chocolateBiscuits, oatBiscuits, sweets, porridge)
    }

    @After
    fun tearDown() {
        // Whatever still reads when the storage closes would fail, and be blamed on the next test.
        runBlocking { for (scope in models.map { it.viewModelScope } + watching) scope.coroutineContext.job.cancelAndJoin() }
        db.close()
        Dispatchers.resetMain()
    }

    private fun open(barcode: String? = null, saved: SavedStateHandle = SavedStateHandle()) =
        CheckViewModel(barcode, products, compare, refusingWhenFull<ShoppingRepository>(shopping) { room-- <= 0 }, map, settings, saved, clock = { now }, uptime = { now })
            .also { model ->
                models += model
                watching.launch { model.state.collect {} }
            }

    /** As Android does before it opens the page again. */
    private fun close(model: CheckViewModel) = runBlocking { model.viewModelScope.coroutineContext.job.cancelAndJoin() }

    private inline fun <reified T : CheckView> CheckViewModel.await(crossinline what: (T) -> Boolean = { true }): T = runBlocking {
        try {
            withTimeout(5_000) { state.first { s -> s.view.let { it is T && what(it) } }.view as T }
        } catch (e: TimeoutCancellationException) {
            throw AssertionError("never happened, last was ${state.value}", e)
        }
    }

    private fun CheckViewModel.awaitNotice(): CheckNotice = runBlocking {
        withTimeout(5_000) { state.first { it.notice != null }.notice!! }
    }

    private fun CheckViewModel.scan(barcode: String): CheckView.Result {
        await<CheckView.Scan>()
        now += 1_000
        see(emptyList())
        now += 1_000
        see(emptyList())
        see(listOf(barcode))
        assertTrue(see(listOf(barcode)))
        return await { it.product.facts.barcode == barcode }
    }

    private fun items() = runBlocking { shopping.activeTrip.first()!!.items }
    private fun <T> eventually(expected: T, actual: suspend () -> T) = runBlocking {
        repeat(200) {
            if (actual() == expected) return@runBlocking
            delay(10)
        }
        assertEquals(expected, actual())
    }

    @Test
    fun `a barcode read twice opens its result`() {
        val model = open()
        assertEquals(0, model.await<CheckView.Scan>().checked)
        assertFalse(model.see(listOf(BISCUITS)))
        assertTrue(model.see(listOf(BISCUITS)))
        val result = model.await<CheckView.Result>()
        assertEquals("Milk chocolate digestives", result.product.facts.name)
        assertEquals("Contains milk", result.diet!!.headline)
        assertEquals(listOf(Verdict.MAY_CONTAIN, Verdict.NOTHING_FOUND), result.diet.others.map { it.verdict })
        assertEquals('E', result.product.rating.health.grade!!.letter)
        assertTrue(result.source, "Open Food Facts" in result.source)
        assertTrue(model.state.value.hasBack)
    }

    @Test
    fun `scanning on does not open the same product again while it is still in view`() {
        val model = open()
        model.scan(BISCUITS)
        model.scanAnother()
        assertEquals(1, model.await<CheckView.Scan>().checked)
        repeat(5) { assertFalse(model.see(listOf(BISCUITS))) }
        model.see(listOf(OATS))
        assertTrue(model.see(listOf(OATS)))
        assertEquals("Oaty biscuits", model.await<CheckView.Result>().product.facts.name)
    }

    @Test
    fun `without allergens or a diet there is no diet result`() {
        settings.settings.value = settings.settings.value.copy(profile = DietProfile())
        assertNull(open(BISCUITS).await<CheckView.Result>().diet)
    }

    @Test
    fun `the result follows a change of diet`() {
        val model = open(BISCUITS)
        model.await<CheckView.Result>()
        runBlocking { settings.setProfile(DietProfile(setOf(Allergen.FISH))) }
        assertEquals("Nothing found, check the label", model.await<CheckView.Result> { it.diet?.headline != "Contains milk" }.diet!!.headline)
    }

    @Test
    fun `a barcode from elsewhere in the app opens straight away and Back leaves the screen`() {
        val model = open(BISCUITS)
        model.await<CheckView.Result>()
        assertFalse(model.state.value.hasBack)
        model.scanAnother()
        model.await<CheckView.Scan>()
        assertTrue(model.state.value.hasBack)
    }

    @Test
    fun `only a product in the hand is put on the map`() {
        val store = runBlocking { shopping.addStore("Corner Shop") }
        open(OATS).await<CheckView.Result>()
        open().scan(BISCUITS)
        eventually(listOf("Milk chocolate digestives" to SightingSource.PRODUCT_SCAN)) {
            map.traces(store).first().flatMap { t -> t.sightings.map { it.name to it.source } }
        }
    }

    @Test
    fun `better swaps are offered when there is a reason, and none otherwise`() {
        products.alike += listOf(oatBiscuits, chocolateBiscuits.copy(barcode = "1", name = "Other milk chocolate digestives"))
        val swaps = open(BISCUITS).await<CheckView.Result> { it.swaps is Swaps.Found }.swaps as Swaps.Found
        assertEquals(listOf("Oaty biscuits"), swaps.products.map { it.facts.name })
        assertEquals('C', swaps.products.single().rating.health.grade!!.letter)
        assertEquals(Swaps.NotNeeded, open(PORRIDGE).await<CheckView.Result>().swaps)
    }

    @Test
    fun `a swap is judged by the packet when that was photographed`() {
        products.alike += oatBiscuits
        val model = open()
        model.scan(BISCUITS)
        assertEquals(1, (model.await<CheckView.Result> { it.swaps is Swaps.Found }.swaps as Swaps.Found).products.size)
        model.scanAnother()
        model.scan(OATS)
        model.photographLabel()
        model.await<CheckView.Label>()
        model.readLabel { frame("INGREDIENTS: Oats, sugar,", "butter (MILK), salt.") }
        model.await<CheckView.Result> { it.diet?.headline == "Contains milk" }
        model.scanAnother()
        val again = model.scan(BISCUITS)
        assertEquals(Swaps.Found(emptyList()), model.await<CheckView.Result> { it.id == again.id && it.swaps is Swaps.Found }.swaps)
    }

    @Test
    fun `a swap that its own page warned about is not offered on the way back`() {
        products.alike += oatBiscuits
        // The copy on the phone was old, and what is listed by now says more.
        products.list(oatBiscuits.copy(ingredientsText = "Wholegrain oats, sugar, butter (milk), sea salt."))
        val model = open()
        val first = model.scan(BISCUITS)
        assertEquals(1, (model.await<CheckView.Result> { it.swaps is Swaps.Found }.swaps as Swaps.Found).products.size)
        model.openSwap(OATS)
        // The page before says the same.
        model.await<CheckView.Result> { it.id != first.id && it.diet?.headline == "Contains milk" }
        model.back()
        assertEquals(Swaps.Found(emptyList()), model.await<CheckView.Result> { it.id == first.id && it.swaps is Swaps.Found }.swaps)
    }

    @Test
    fun `a swap opens its own result, and Back returns to the first`() {
        products.alike += oatBiscuits
        val model = open()
        model.scan(BISCUITS)
        model.openSwap(OATS)
        model.await<CheckView.Result> { it.product.facts.barcode == OATS }
        model.back()
        model.await<CheckView.Result> { it.product.facts.barcode == BISCUITS }
        model.back()
        assertEquals(2, model.await<CheckView.Scan>().checked)
    }

    @Test
    fun `every way a lookup fails leads to a reason, and trying again can still work`() {
        val reasons = mapOf(
            ProductResult.NotFound to Trouble.NOT_LISTED,
            ProductResult.PackedInShop to Trouble.PACKED_IN_SHOP,
            ProductResult.Failed(FailReason.OFFLINE) to Trouble.NO_SIGNAL,
            ProductResult.Failed(FailReason.NO_ROOM) to Trouble.NO_ROOM,
            ProductResult.Failed(FailReason.BUSY) to Trouble.BUSY,
            ProductResult.Failed(FailReason.SERVER) to Trouble.SERVER,
        )
        for ((answer, why) in reasons) {
            products.listed[BISCUITS] = answer
            val model = open(BISCUITS)
            assertEquals(CheckView.NoResult(BISCUITS, why), model.await<CheckView.NoResult>())
            products.list(chocolateBiscuits)
            model.tryAgain()
            model.await<CheckView.Result>()
        }
    }

    @Test
    fun `a full phone is said when a product cannot be kept, and it can be checked once there is room`() {
        fun mostPages(count: Int) = db.openHelper.writableDatabase.query("PRAGMA max_page_count = $count").use { it.moveToFirst() }
        runBlocking { shopping.addStore("Corner Shop") }
        products.list(chocolateBiscuits.copy(name = "Biscuits " + "x".repeat(50_000)))
        mostPages(1)
        val model = open()
        model.await<CheckView.Scan>()
        repeat(2) { model.see(listOf(BISCUITS)) }
        assertEquals(CheckView.NoResult(BISCUITS, Trouble.PHONE_FULL), model.await<CheckView.NoResult>())
        model.photographLabel()
        model.await<CheckView.Label>()
        model.readLabel { frame("INGREDIENTS: Pork (72%), water, " + "WHEAT flour, ".repeat(5_000), "salt.") }
        assertEquals(CheckNotice.NotSaved, model.awaitNotice())
        assertFalse(model.await<CheckView.Label> { !it.isReading }.isReading)
        mostPages(100_000)
        model.back()
        model.tryAgain()
        model.await<CheckView.Result>()
        mostPages(1)
        model.addToTrolley()
        assertEquals(CheckNotice.NotSaved, model.awaitNotice())
        assertTrue(items().isEmpty())
    }

    @Test
    fun `leaving a slow lookup stops it from opening a result later`() {
        products.gate = CompletableDeferred()
        val model = open()
        model.await<CheckView.Scan>()
        model.see(listOf(BISCUITS))
        model.see(listOf(BISCUITS))
        model.await<CheckView.LookingUp>()
        model.back()
        products.gate!!.complete(Unit)
        model.await<CheckView.Scan>()
        assertEquals(0, runBlocking { compare.checked.first() }.size)
    }

    @Test
    fun `typing takes digits only and says when one must be wrong`() {
        val model = open()
        model.openTyping()
        assertTrue(model.await<CheckView.Scan>().isTyping)
        model.type("5000 168-198")
        assertEquals("5000168198", model.typed)
        assertNull(model.typedProblem)
        model.lookUpTyped()
        assertEquals("A barcode has 8, 12 or 13 digits. This one has 10.", model.typedProblem)
        model.type("5000168198492")
        assertEquals("One of the digits must be wrong. Compare them with the packet.", model.typedProblem)
        assertEquals(emptyList<String>(), products.asked)
        products.list(chocolateBiscuits.copy(barcode = REAL))
        model.type(REAL)
        assertNull(model.typedProblem)
        model.lookUpTyped()
        assertEquals("Milk chocolate digestives", model.await<CheckView.Result>().product.facts.name)
        assertEquals("", model.typed)
        model.back()
        assertFalse(model.await<CheckView.Scan>().isTyping)
    }

    @Test
    fun `a half-typed barcode, the open result and the sorting are there again after the app was closed`() {
        val saved = SavedStateHandle()
        val model = open(saved = saved)
        model.openTyping()
        model.type("50001")
        close(model)
        val again = open(saved = saved)
        assertTrue(again.await<CheckView.Scan>().isTyping)
        assertEquals("50001", again.typed)

        again.closeTyping()
        again.scan(BISCUITS)
        close(again)
        val third = open(saved = saved)
        assertEquals("Contains milk", third.await<CheckView.Result>().diet!!.headline)
        third.openCompare()
        third.sortBy(RankBy.LEAST_ARTIFICIAL)
        close(third)
        assertEquals(RankBy.LEAST_ARTIFICIAL, open(saved = saved).await<CheckView.Compare>().by)
    }

    @Test
    fun `a lookup that was under way when the app was closed goes on`() {
        products.listed[BISCUITS] = ProductResult.Failed(FailReason.OFFLINE)
        val saved = SavedStateHandle()
        open(BISCUITS, saved).await<CheckView.NoResult>()
        open(BISCUITS, saved).photographLabel()
        products.list(chocolateBiscuits)
        val later = open(BISCUITS, saved)
        later.await<CheckView.Label>()
        later.back()
        later.await<CheckView.Result>()
    }

    @Test
    fun `a photographed label becomes a result marked as such, with the barcode that was not listed`() {
        products.listed[UNLISTED] = ProductResult.NotFound
        val model = open(UNLISTED)
        model.await<CheckView.NoResult>()
        model.photographLabel()
        model.await<CheckView.Label>()
        model.readLabel { frame("INGREDIENTS: Pork (72%), water,", "WHEAT flour, skimmed MILK powder, salt.") }
        val result = model.await<CheckView.Result>()
        assertEquals(FactsSource.LABEL_PHOTO, result.product.facts.source)
        assertEquals(UNLISTED, result.product.facts.barcode)
        assertEquals("Contains milk", result.diet!!.headline)
        assertTrue("WHEAT flour" in result.product.facts.ingredientsText.orEmpty())
        // Its text is known now, so the next scan of it needs no photo.
        model.scanAnother()
        assertEquals(result.id, model.scan(UNLISTED).id)
    }

    @Test
    fun `a vegetarian mark in the photo is kept with what is listed about the product`() {
        products.list(chocolateBiscuits.copy(ingredientsText = null, labelTags = setOf("en:no-gluten")))
        val model = open(BISCUITS)
        model.await<CheckView.Result>()
        model.photographLabel()
        model.await<CheckView.Label>()
        model.readLabel { frame("INGREDIENTS: Rice, palm oil,", "emulsifier (E471), salt.", "Suitable for vegetarians") }
        assertEquals(setOf("en:no-gluten", "en:vegetarian"), model.await<CheckView.Result> { it.product.facts.source == FactsSource.LABEL_PHOTO }.product.facts.labelTags)
    }

    @Test
    fun `a vegetarian mark goes with the photo it was read from`() {
        products.list(chocolateBiscuits.copy(ingredientsText = null, labelTags = setOf("en:no-gluten")))
        val model = open(BISCUITS)
        model.await<CheckView.Result>()
        fun photograph(vararg lines: String): Set<String> {
            model.photographLabel()
            model.await<CheckView.Label>()
            val work = model.viewModelScope.coroutineContext.job
            val before = work.children.toSet()
            model.readLabel { frame(*lines) }
            // On a phone the next tap waits for the main thread. Here it could come in the middle of the reading's last steps.
            runBlocking { withTimeout(5_000) { (work.children.toSet() - before).forEach { it.join() } } }
            return model.await<CheckView.Result> { it.product.facts.ingredientsText.orEmpty().startsWith(lines.first().substringAfter(": ")) }.product.facts.labelTags
        }
        assertEquals(setOf("en:no-gluten", "en:vegetarian"), photograph("INGREDIENTS: Rice, palm oil,", "salt.", "Suitable for vegetarians"))
        assertEquals(setOf("en:no-gluten"), photograph("INGREDIENTS: Wheat flour, water,", "emulsifier (E471), salt."))
    }

    @Test
    fun `the barcode of something packed in the shop is not kept`() {
        products.listed[PACKED] = ProductResult.PackedInShop
        val model = open(PACKED)
        model.await<CheckView.NoResult>()
        model.photographLabel()
        model.readLabel { frame("INGREDIENTS: Pork (72%), water,", "WHEAT flour, salt.") }
        assertNull(model.await<CheckView.Result>().product.facts.barcode)
    }

    @Test
    fun `a photo without a list, or no photo at all, can be taken again`() {
        val model = open()
        model.photographLabel()
        model.await<CheckView.Label>()
        model.readLabel { frame("Best before end", "SEP 2027") }
        assertEquals(LabelProblem.NO_LIST, model.await<CheckView.Label> { it.problem != null }.problem)
        model.readLabel { throw IllegalStateException("no picture") }
        assertEquals(LabelProblem.NO_PICTURE, model.await<CheckView.Label> { it.problem == LabelProblem.NO_PICTURE }.problem)
        val photo = CompletableDeferred<OcrFrame>()
        model.readLabel { photo.await() }
        assertTrue(model.await<CheckView.Label> { it.problem == null }.isReading)
        photo.complete(frame("Ingredients: water, MILK, salt."))
        model.await<CheckView.Result>()
    }

    /** The camera goes with the screen when the phone is turned, and ends the reading. The page stays. */
    @Test
    fun `a label can be taken again after the phone was turned in the middle of the reading`() {
        val model = open()
        model.photographLabel()
        model.await<CheckView.Label>()
        model.readLabel { throw CancellationException("closed") }
        val label = model.await<CheckView.Label> { it.problem != null }
        assertEquals(LabelProblem.NO_PICTURE, label.problem)
        assertFalse(label.isReading)
    }

    @Test
    fun `a photo fills in the ingredients a listed product lacks and keeps the rest`() {
        products.list(chocolateBiscuits.copy(ingredientsText = null))
        val model = open(BISCUITS)
        assertEquals("Can’t tell", model.await<CheckView.Result>().diet!!.headline)
        model.photographLabel()
        assertEquals("Milk chocolate digestives", model.await<CheckView.Label>().productName)
        model.readLabel { frame("INGREDIENTS: Sugar, cocoa butter,", "dried skimmed MILK, WHEAT flour.") }
        val result = model.await<CheckView.Result> { it.diet?.headline == "Contains milk" }
        assertEquals("Milk chocolate digestives", result.product.facts.name)
        assertEquals('E', result.product.rating.health.grade!!.letter)
        assertEquals(1, runBlocking { compare.checked.first() }.size)
        assertFalse(model.state.value.hasBack)

        // Scanning it again keeps what the packet said, whatever the list says.
        model.scanAnother()
        assertEquals("Contains milk", model.scan(BISCUITS).diet!!.headline)
    }

    @Test
    fun `another photo of a label takes the place of the first and keeps its name`() {
        val model = open()
        model.photographLabel()
        model.readLabel { frame("INGREDIENTS: Pork (72%), water,", "WHEAT flour, skimmed") }
        val first = model.await<CheckView.Result>()
        model.rename("Sausages")
        model.await<CheckView.Result> { it.product.facts.name == "Sausages" }
        model.photographLabel()
        assertNull(model.await<CheckView.Label>().productName)
        model.readLabel { frame("INGREDIENTS: Pork (72%), water,", "WHEAT flour, skimmed MILK powder, salt.") }
        val second = model.await<CheckView.Result> { it.id != first.id }
        assertEquals("Sausages", second.product.facts.name)
        eventually(listOf(second.id)) { compare.checked.first().map { it.id } }
        model.back()
        model.await<CheckView.Scan>()
    }

    @Test
    fun `a notice does not follow the user to the next place`() {
        runBlocking { shopping.addStore("Corner Shop") }
        val model = open(OATS)
        model.await<CheckView.Result>()
        model.addToTrolley()
        model.awaitNotice()
        model.scanAnother()
        model.await<CheckView.Scan>()
        eventually(null) { model.state.value.notice }
    }

    @Test
    fun `adding to the trolley ticks what is on the list and otherwise adds it, with the barcode`() {
        runBlocking {
            shopping.addStore("Corner Shop")
            shopping.addItem("oaty biscuits")
        }
        val model = open(OATS)
        assertEquals("oaty biscuits", model.await<CheckView.Result> { it.listed != null }.listed!!.name)
        model.addToTrolley()
        assertEquals("In the trolley, and ticked off your list", (model.awaitNotice() as CheckNotice.Added).text)
        assertEquals(1, items().single().quantity)
        assertNotNull(items().single().pickedAtMillis)
        model.undo()
        eventually(null) { items().single().pickedAtMillis }

        val other = open(BISCUITS)
        other.await<CheckView.Result>()
        now += 1_000
        other.addToTrolley()
        other.await<CheckView.Result> { it.listed?.pickedAtMillis != null }
        assertEquals(BISCUITS, items().single { it.pickedAtMillis != null }.barcode)
    }

    @Test
    fun `a double tap adds one, and a tap later one more`() {
        runBlocking { shopping.addStore("Corner Shop") }
        val model = open(BISCUITS)
        model.await<CheckView.Result>()
        model.addToTrolley()
        model.await<CheckView.Result> { it.listed != null }
        now += 200
        model.addToTrolley()
        assertEquals(1, items().single().quantity)
        now += 2_000
        model.addToTrolley()
        assertEquals(2, model.await<CheckView.Result> { it.listed?.quantity == 2 }.listed!!.quantity)
        model.undo()
        eventually(1) { items().single().quantity }
    }

    @Test
    fun `undo takes back one, also when the quantity was changed on the list meanwhile`() {
        runBlocking { shopping.addStore("Corner Shop") }
        val model = open(BISCUITS)
        model.await<CheckView.Result>()
        model.addToTrolley()
        model.await<CheckView.Result> { it.listed != null }
        now += 2_000
        model.addToTrolley()
        model.await<CheckView.Result> { it.listed?.quantity == 2 }
        val line = items().single()
        runBlocking { shopping.updateItem(line.id, "Biscuits for work", 6) }
        model.undo()
        eventually("Biscuits for work" to 5) { items().single().let { it.name to it.quantity } }
    }

    @Test
    fun `undo leaves the packs that joined on another screen`() {
        runBlocking { shopping.addStore("Corner Shop") }
        val model = open(BISCUITS)
        fun add(how: CheckViewModel.() -> Unit) {
            now += 2_000
            eventually(null) { model.state.value.notice }
            model.how()
            model.awaitNotice()
        }
        fun join(packs: Int) = items().single().let { runBlocking { shopping.updateItem(it.id, it.name, it.quantity + packs) } }
        model.await<CheckView.Result>()
        add { addToTrolley() }
        join(2)
        model.undo()
        eventually(listOf(2 to true)) { items().map { it.quantity to (it.pickedAtMillis != null) } }
        runBlocking { shopping.removeItem(items().single().id) }

        model.await<CheckView.Result> { it.listed == null }
        add { addToList() }
        join(2)
        model.undo()
        eventually(listOf(2 to false)) { items().map { it.quantity to (it.pickedAtMillis != null) } }

        model.await<CheckView.Result> { it.listed?.quantity == 2 }
        add { addToTrolley() }
        join(1)
        model.undo()
        eventually(setOf(1 to true, 2 to false)) { items().map { it.quantity to (it.pickedAtMillis != null) }.toSet() }
        assertEquals(listOf(BISCUITS, BISCUITS), items().map { it.barcode })
    }

    @Test
    fun `a phone that gets full halfway adds the product or does not`() {
        runBlocking { shopping.addStore("Corner Shop") }
        val model = open(BISCUITS)
        model.await<CheckView.Result>()
        for (calls in 0..9) {
            now += 2_000
            room = calls
            model.addToTrolley()
            val notice = model.awaitNotice()
            room = Int.MAX_VALUE
            if (notice is CheckNotice.Added) break
            assertEquals(CheckNotice.NotSaved to emptyList<ListItem>(), notice to items())
            model.noticeSeen()
            eventually(null) { model.state.value.notice }
        }
        assertEquals(listOf(true), items().map { it.pickedAtMillis != null })
    }

    @Test
    fun `adding to the list can be undone`() {
        runBlocking { shopping.addStore("Corner Shop") }
        val model = open(BISCUITS)
        model.await<CheckView.Result>()
        model.addToList()
        assertNull(model.await<CheckView.Result> { it.listed != null }.listed!!.pickedAtMillis)
        model.awaitNotice()
        model.undo()
        assertNull(model.await<CheckView.Result> { it.listed == null }.listed)
        assertNull(model.state.value.notice)
    }

    @Test
    fun `before there is a shop, adding says what to do first`() {
        val model = open(BISCUITS)
        model.await<CheckView.Result>()
        model.addToTrolley()
        assertEquals(CheckNotice.NoShop, model.awaitNotice())
    }

    @Test
    fun `a label without a name gets one before it is added`() {
        val store = runBlocking { shopping.addStore("Corner Shop") }
        val model = open()
        model.photographLabel()
        model.readLabel { frame("INGREDIENTS: Pork (72%), water,", "WHEAT flour, salt.") }
        model.await<CheckView.Result>()
        model.addToTrolley()
        assertEquals(Naming.ADD_TO_TROLLEY, model.await<CheckView.Result> { it.naming != null }.naming)
        model.rename("Pork sausages")
        assertEquals("Pork sausages", model.await<CheckView.Result> { it.listed != null }.listed!!.name)
        eventually(true) { map.traces(store).first().any { t -> t.sightings.any { it.name == "Pork sausages" && it.source == SightingSource.PRODUCT_SCAN } } }
    }

    @Test
    fun `products are compared by either rating, with conflicts apart at the bottom`() {
        val nuts = oatBiscuits.copy(barcode = "2", name = "Nutty biscuits", ingredientsText = "Oats, sugar, salt. May contain nuts.", nutriScore = 'a')
        val unrated = ProductFacts("3", "Mystery", ingredientsText = "Oats, sugar, salt.", ingredientsLanguage = "en")
        runBlocking { for (p in listOf(chocolateBiscuits, sweets, porridge, nuts, unrated, oatBiscuits)) compare.add(p, 0) }
        val model = open()
        assertEquals(6, model.await<CheckView.Scan>().checked)
        model.openCompare()
        fun names(of: List<ComparedProduct>) = of.map { it.product.facts.name }
        val healthiest = model.await<CheckView.Compare>()
        assertEquals(RankBy.HEALTHIEST, healthiest.by)
        assertEquals(listOf("Porridge oats", "Oaty biscuits", "Fruit chews", "Mystery"), names(healthiest.suitable))
        assertEquals(listOf("Nutty biscuits"), names(healthiest.doubtful))
        assertEquals(listOf("Milk chocolate digestives"), names(healthiest.unsuitable))
        model.sortBy(RankBy.LEAST_ARTIFICIAL)
        assertEquals("Porridge oats", names(model.await<CheckView.Compare> { it.by == RankBy.LEAST_ARTIFICIAL }.suitable).first())
        model.openProduct(healthiest.unsuitable.single().id)
        model.await<CheckView.Result> { it.product.facts.name == "Milk chocolate digestives" }
        model.back()
        assertEquals(RankBy.LEAST_ARTIFICIAL, model.await<CheckView.Compare>().by)
    }

    @Test
    fun `a product that could not be checked is compared below those with nothing found, apart from them`() {
        val bare = ProductFacts("3", "Granola clusters", nutriScore = 'a')
        runBlocking { for (p in listOf(bare, oatBiscuits)) compare.add(p, 0) }
        val model = open()
        model.await<CheckView.Scan>()
        model.openCompare()
        val compared = model.await<CheckView.Compare>()
        assertEquals(listOf("Oaty biscuits"), compared.suitable.map { it.product.facts.name })
        assertEquals(listOf("Granola clusters"), compared.unchecked.map { it.product.facts.name })
        assertEquals(2, compared.size)
    }

    @Test
    fun `one product can be removed and all cleared, with undo`() {
        runBlocking { for (p in listOf(chocolateBiscuits, oatBiscuits, porridge)) compare.add(p, 0) }
        val model = open()
        model.openCompare()
        val all = model.await<CheckView.Compare>()
        model.remove(all.unsuitable.single().id)
        model.await<CheckView.Compare> { it.size == 2 }
        assertEquals("Milk chocolate digestives", (model.awaitNotice() as CheckNotice.Removed).products.single().facts.name)
        model.undo()
        assertEquals(all, model.await<CheckView.Compare> { it.size == 3 })
        model.clear()
        assertEquals(0, model.await<CheckView.Scan> { it.checked == 0 }.checked)
        model.awaitNotice()
        model.undo()
        assertEquals(3, model.await<CheckView.Scan> { it.checked == 3 }.checked)
    }

    @Test
    fun `finishing the trip empties the list and closes the open result`() {
        runBlocking { shopping.addStore("Corner Shop") }
        val saved = SavedStateHandle()
        val model = open(saved = saved)
        model.scan(BISCUITS)
        runBlocking { shopping.finishTrip(keepUnticked = false) }
        assertEquals(0, model.await<CheckView.Scan> { it.checked == 0 }.checked)
        assertFalse(model.state.value.hasBack)
    }

    @Test
    fun `a result from before the trip was finished is not waited for when the app opens again`() {
        val saved = SavedStateHandle()
        open(saved = saved).scan(BISCUITS)
        runBlocking { compare.clear() }
        open(saved = saved).await<CheckView.Scan>()
    }

    private companion object {
        val BISCUITS = chocolateBiscuits.barcode!!
        val OATS = oatBiscuits.barcode!!
        val PORRIDGE = porridge.barcode!!
        const val REAL = "5000168198491"
        const val UNLISTED = "96385074"
        const val PACKED = "2012345004201"
    }
}
