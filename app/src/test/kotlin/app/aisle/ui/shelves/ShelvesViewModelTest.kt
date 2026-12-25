package app.aisle.ui.shelves

import android.app.Application
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.SavedStateHandle
import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.core.diet.ProductFacts
import app.aisle.core.shelf.SeenBarcode
import app.aisle.data.FailReason
import app.aisle.data.ProductRepository
import app.aisle.data.ProductResult
import app.aisle.data.SeenProduct
import app.aisle.ui.shelf.KeptPicture
import app.aisle.ui.shelf.LivePicture
import app.aisle.ui.shelf.OnScreen
import app.aisle.ui.shelf.Page
import app.aisle.ui.shelf.PhotoText
import app.aisle.ui.shelf.ViewModelRig
import app.aisle.ui.shelf.scaled
import app.aisle.walk.FakeSensors
import app.aisle.walk.FakeSettings
import app.aisle.walk.FakeStop
import app.aisle.walk.WalkController
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.management.ManagementFactory

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class ShelvesViewModelTest {
    @get:Rule val rig = ViewModelRig()

    private val listed = mapOf(
        CUSTARD to ProductFacts(CUSTARD, "Fresh Custard", "Avonmore", "500 g"),
        CRISPS to ProductFacts(CRISPS, "Cheese and Onion Crisps", "Tayto", "150 g"),
    )

    /** What was asked of the network, and what it says. */
    private val asked = mutableListOf<String>()
    private var answer: suspend (String) -> ProductResult = { ProductResult.NotFound }
    private val products = object : ProductRepository {
        override suspend fun lookup(barcode: String): ProductResult {
            asked += barcode
            return answer(barcode)
        }
        override suspend fun swapCandidates(facts: ProductFacts, suits: (ProductFacts) -> Boolean) = emptyList<ProductFacts>()
    }

    private val whole = object : OnScreen {
        override fun map(box: OcrBox) = Rect(box.left.toFloat(), box.top.toFloat(), box.right.toFloat(), box.bottom.toFloat())
        override fun shows(box: OcrBox) = true
    }

    private fun viewModel(saved: SavedStateHandle = SavedStateHandle()) = rig.start(
        ShelvesViewModel(rig.shopping, rig.aisles, rig.here, rig.map, products, { listed[it] }, saved, clock = { rig.now }, timeOfDay = { rig.now }),
    )

    /** A label, with its barcode under the price if it has one. */
    private class Label(val name: String, val price: String, val barcode: String? = null)

    private fun List<Label>.frame(): OcrFrame = Page(width = 1700).also { page ->
        forEachIndexed { i, label ->
            if (label.name.isNotEmpty()) page.text(label.name, 100 + i * 550, 160, 26)
            page.text(label.price, 100 + i * 550, 200, 80)
        }
    }.frame()

    private fun List<Label>.barcodes() = mapIndexedNotNull { i, label ->
        label.barcode?.let { SeenBarcode(it, OcrBox(210 + i * 550, 296, 360 + i * 550, 326)) }
    }

    /** Looks at the labels for so long, and at [packs] that stand well above them. */
    private suspend fun ShelvesViewModel.see(vararg labels: Label, packs: List<String> = emptyList(), millis: Long = 2_500) {
        until("reading") { state.value.isReading }
        val seen = labels.toList().barcodes() + packs.mapIndexed { i, code -> SeenBarcode(code, OcrBox(100 + i * 500, 700, 400 + i * 500, 850)) }
        repeat((millis / 250).toInt()) {
            rig.now += 250
            onFrame(labels.toList().frame(), whole, LivePicture { KeptPicture { seen } })
            delay(15)
        }
    }

    private suspend fun lookAway() {
        rig.now += 5_000
    }

    private suspend fun until(what: String, isTrue: suspend () -> Boolean) = rig.until(what, isTrue)
    private val ShelvesViewModel.finds get() = state.value.finds
    private fun ShelvesViewModel.product(name: String) = finds.filterIsInstance<Find.Product>().single { it.name == name }
    private fun ShelvesViewModel.unnamed() = finds.filterIsInstance<Find.Unnamed>()

    /** As the list shows it. */
    private fun ShelvesViewModel.lines() = finds.map {
        when (it) {
            is Find.Product -> "${it.name}, ${if (it.isWaiting) "waits" else it.place}" + if (it.status == FindStatus.NEW) "" else ", ${it.status}"
            is Find.Unnamed -> "${it.digits}, ${if (it.isWaiting) "waits" else it.place}"
        }
    }

    private suspend fun ShelvesViewModel.shows(vararg lines: String) {
        try {
            until("the list") { lines() == lines.toList() }
        } catch (_: AssertionError) {
            assertEquals(lines.toList(), lines())
        }
    }

    private suspend fun seenIn(): Map<String, String?> =
        rig.map.shelved(shop, 0).first().associate { it.name to it.aisle?.name }

    private var shop = 0L

    /** In a shop with two aisles, and in the first of them. */
    private suspend fun inAisle4(knownInAisle5: List<String> = emptyList()): ShelvesViewModel {
        shop = rig.shopping.addStore("Corner Shop")
        val four = rig.aisles.addAisle(shop, "Aisle 4")
        val five = rig.aisles.addAisle(shop, "Aisle 5")
        if (knownInAisle5.isNotEmpty()) rig.map.sawOnShelf(knownInAisle5.map { SeenProduct(it, null) }, aisleId = five)
        rig.now += 60_000
        rig.here.choose(four)
        return viewModel().also { vm -> until("the aisle") { vm.state.value.aisle.aisle?.name == "Aisle 4" } }
    }

    private val jam = Label("Strawberry Jam 340g", "£1.89")
    private val honey = Label("Clear Honey 454g", "£2.50")
    private val tea = Label("Breakfast Tea 80", "£3.10")

    // --- what the camera reads ---

    @Test fun `labels are added as they are read, newest first, with their number`() = rig.run {
        val vm = inAisle4()
        var buzzes = 0
        val feeling = launch { vm.newFinds.collect { buzzes++ } }
        vm.see(jam)
        vm.shows("Strawberry Jam, Aisle 4")
        assertEquals(1, vm.state.value.addedHere)
        until("a buzz") { buzzes == 1 }
        vm.see(jam, honey)
        vm.shows("Clear Honey, Aisle 4", "Strawberry Jam, Aisle 4")
        assertEquals(2, vm.state.value.addedHere)
        until("another buzz") { buzzes == 2 }
        lookAway()
        vm.see(jam, honey)
        vm.shows("Clear Honey, Aisle 4", "Strawberry Jam, Aisle 4")
        assertEquals("nothing is new about them", 2, buzzes)
        feeling.cancel()
    }

    @Test fun `what is known in this aisle is shown as known and not counted`() = rig.run {
        shop = rig.shopping.addStore("Corner Shop")
        val four = rig.aisles.addAisle(shop, "Aisle 4")
        rig.map.sawOnShelf(listOf(SeenProduct("Strawberry Jam", 189), SeenProduct("Clear Honey", null)), aisleId = four)
        rig.now += 100_000
        rig.here.choose(four)
        val vm = viewModel()
        vm.see(jam, Label("Cleer Honey 454g", "£2.50"), tea)
        vm.shows(*vm.lines().toTypedArray())
        assertEquals(setOf("Strawberry Jam, Aisle 4, KNOWN", "Clear Honey, Aisle 4, KNOWN", "Breakfast Tea, Aisle 4"), vm.lines().toSet())
        assertEquals(1, vm.state.value.addedHere)
        assertEquals("a slip of the reader is not another product", 3, seenIn().size)
    }

    @Test fun `a label and its barcode are one product, whatever the label calls it`() = rig.run {
        val vm = inAisle4()
        vm.see(Label("Custard", "£2.50", CUSTARD), Label("Tayto Cheese & Onion Share Bag", "£1.80", CRISPS))
        until("both") { vm.finds.size == 2 }
        vm.see(Label("Custard", "£2.50", CUSTARD), Label("Tayto Cheese & Onion Share Bag", "£1.80", CRISPS))
        assertEquals(vm.lines().toString(), 2, vm.finds.size)
        assertTrue("Avonmore Fresh Custard, Aisle 4" in vm.lines())
        assertEquals(seenIn().keys.toString(), 2, seenIn().size)
    }

    @Test fun `a label that is read after the barcode on it is the same product`() = rig.run {
        val vm = inAisle4()
        vm.see(packs = listOf(CRISPS), millis = 2_000)
        vm.shows("Tayto Cheese and Onion Crisps, Aisle 4")
        vm.see(Label("Tayto Cheese & Onion Share Bag", "£1.80", CRISPS), millis = 4_000)
        assertEquals(vm.lines().toString(), 1, vm.finds.size)
    }

    @Test fun `a barcode needs no price beside it`() = rig.run {
        val vm = inAisle4()
        vm.see(packs = listOf(CUSTARD), millis = 1_500)
        vm.shows("Avonmore Fresh Custard, Aisle 4")
        assertNull(vm.state.value.hint)
        assertEquals("only the phone was asked", emptyList<String>(), asked)
    }

    @Test fun `numbers that the shop printed itself mean nothing, and one reading is not enough`() = rig.run {
        val vm = inAisle4()
        vm.see(packs = listOf(PRINTED_IN_SHOP, "123"))
        vm.see(packs = listOf(UNKNOWN), millis = 250)
        lookAway()
        vm.see(packs = listOf(CUSTARD), millis = 250)
        delay(50)
        assertEquals(emptyList<String>(), vm.lines())
    }

    // --- barcodes nobody knows ---

    @Test fun `an unknown barcode is listed as such, once`() = rig.run {
        val vm = inAisle4()
        vm.see(packs = listOf(UNKNOWN))
        lookAway()
        vm.see(packs = listOf(UNKNOWN))
        vm.shows("$UNKNOWN, Aisle 4")
        assertEquals("it has no name yet", 0, vm.state.value.addedHere)
        assertEquals("only a tap asks", emptyList<String>(), asked)
    }

    @Test fun `an unknown barcode on a label that can be read has a name already`() = rig.run {
        val vm = inAisle4()
        vm.see(Label("Strawberry Jam 340g", "£1.89", UNKNOWN))
        vm.shows("Strawberry Jam, Aisle 4")
    }

    @Test fun `a barcode is looked up on a tap, with one request`() = rig.run {
        val vm = inAisle4()
        vm.see(packs = listOf(UNKNOWN))
        val found = CompletableDeferred<Unit>()
        answer = { found.await(); ProductResult.Found(ProductFacts(it, "Oat Biscuits", "Nairn's", "200 g"), 0, fromCache = false) }
        repeat(3) { vm.lookUp(UNKNOWN) }
        until("it is looked up") { vm.unnamed().single().lookUp.isRunning }
        found.complete(Unit)
        vm.shows("Nairn's Oat Biscuits, Aisle 4")
        assertEquals(listOf(UNKNOWN), asked)
        vm.see(packs = listOf(UNKNOWN))
        vm.shows("Nairn's Oat Biscuits, Aisle 4")
    }

    @Test fun `a lookup that finds nothing says why`() = rig.run {
        val vm = inAisle4()
        vm.see(packs = listOf(UNKNOWN))
        vm.lookUp(UNKNOWN)
        until("the answer") { vm.unnamed().single().lookUp == LookUp(isNotListed = true) }
        answer = { ProductResult.Failed(FailReason.OFFLINE) }
        vm.lookUp(UNKNOWN)
        until("the answer") { vm.unnamed().single().lookUp == LookUp(failure = FailReason.OFFLINE) }
    }

    @Test fun `a barcode that gets its name later goes to the aisle it was seen in`() = rig.run {
        val vm = inAisle4()
        vm.see(packs = listOf(UNKNOWN))
        until("it") { vm.unnamed().size == 1 }
        vm.aisleActions.goTo("Aisle 5")
        until("the next aisle") { vm.state.value.aisle.aisle?.name == "Aisle 5" }
        vm.nameBarcode(UNKNOWN, " Oat biscuits ")
        vm.shows("Oat biscuits, Aisle 4")
        assertEquals(0, vm.state.value.addedHere)
        assertEquals("Aisle 5", rig.here.aisle.first()?.name)
    }

    // --- taking back and putting right ---

    @Test fun `what is taken back is not added again while the camera still sees it`() = rig.run {
        val vm = inAisle4()
        vm.see(jam)
        until("it") { vm.finds.size == 1 }
        vm.takeBack(vm.product("Strawberry Jam"))
        vm.shows("Strawberry Jam, Aisle 4, TAKEN_BACK")
        assertEquals(0, vm.state.value.addedHere)
        lookAway()
        vm.see(jam)
        vm.shows("Strawberry Jam, Aisle 4, TAKEN_BACK")
        assertEquals(emptyMap<String, String?>(), seenIn())
        vm.putBack(vm.product("Strawberry Jam"))
        vm.shows("Strawberry Jam, Aisle 4")
        assertEquals(1, vm.state.value.addedHere)
    }

    @Test fun `typing what was taken back adds it`() = rig.run {
        val vm = inAisle4()
        vm.type("Eggs")
        until("it") { vm.finds.size == 1 }
        vm.takeBack(vm.product("Eggs"))
        vm.shows("Eggs, Aisle 4, TAKEN_BACK")
        vm.type("eggs")
        vm.shows("eggs, Aisle 4")
    }

    @Test fun `an unknown barcode can be taken off the list`() = rig.run {
        val vm = inAisle4()
        vm.see(packs = listOf(UNKNOWN))
        until("it") { vm.unnamed().size == 1 }
        vm.takeBack(vm.unnamed().single())
        lookAway()
        vm.see(packs = listOf(UNKNOWN))
        vm.shows()
    }

    @Test fun `a name that was put right stays right when the label is read again`() = rig.run {
        val vm = inAisle4(knownInAisle5 = listOf("Strawbry Jm"))
        vm.see(Label("Strawbry Jm 340g", "£1.89"))
        until("it") { vm.finds.any { it.place == "Aisle 4" } }
        val wrong = vm.finds.filterIsInstance<Find.Product>().single { it.place == "Aisle 4" }
        vm.changeName(ShelvesSheet.ChangeName(wrong.itemKey, wrong.aisleId, wrong.name), "Strawberry jam")
        until("the name") { "Strawberry jam, Aisle 4" in vm.lines() }
        lookAway()
        vm.see(Label("Strawbry Jm 340g", "£1.89"))
        assertEquals(1, vm.finds.count { it.place == "Aisle 4" })
        assertEquals("another label can be misread in the same way", "Aisle 5", seenIn()["Strawbry Jm"])
    }

    // --- typing ---

    @Test fun `a typed product is taken at its word`() = rig.run {
        val vm = inAisle4()
        vm.type("Cornflour")
        vm.type(" Corn flour ")
        vm.type("  ")
        until("both") { vm.finds.size == 2 }
        assertEquals(setOf("Cornflour", "Corn flour"), seenIn().keys)
        assertEquals(ShelvesSheet.Type("Corn flour"), vm.state.value.sheet)
    }

    @Test fun `nothing is read while a sheet is open`() = rig.run {
        val vm = inAisle4()
        until("reading") { vm.state.value.isReading }
        vm.open(ShelvesSheet.Type())
        until("the sheet") { !vm.state.value.isReading }
        repeat(12) {
            rig.now += 250
            vm.onFrame(listOf(jam).frame(), whole)
        }
        assertEquals(emptyMap<String, String?>(), seenIn())
    }

    // --- from aisle to aisle ---

    @Test fun `what is still in view does not go to the next aisle`() = rig.run {
        val vm = inAisle4()
        vm.see(jam, packs = listOf(CUSTARD, UNKNOWN))
        until("them") { vm.finds.size == 3 }
        assertEquals("Aisle 5", vm.state.value.aisle.next)
        vm.aisleActions.goTo("Aisle 5")
        until("the next aisle") { vm.state.value.aisle.aisle?.name == "Aisle 5" }
        vm.see(jam, packs = listOf(CUSTARD, UNKNOWN))
        assertTrue(vm.lines().toString(), vm.finds.all { it.place == "Aisle 4" })
        assertEquals(0, vm.state.value.addedHere)
        assertNull(vm.state.value.together)
        lookAway()
        vm.see(tea)
        until("the tea") { "Breakfast Tea, Aisle 5" in vm.lines() }
        assertEquals(1, vm.state.value.addedHere)
    }

    @Test fun `a barcode that is first read beside what is still in view does not go to the next aisle either`() = rig.run {
        val vm = inAisle4()
        vm.see(jam)
        until("it") { vm.finds.size == 1 }
        vm.aisleActions.goTo("Aisle 5")
        until("the next aisle") { vm.state.value.aisle.aisle?.name == "Aisle 5" }
        vm.see(jam, packs = listOf(CUSTARD, UNKNOWN), millis = 6_000)
        vm.shows("Strawberry Jam, Aisle 4")
        lookAway()
        vm.see(packs = listOf(CUSTARD, UNKNOWN))
        until("both") { vm.finds.count { it.place == "Aisle 5" } == 2 }
    }

    @Test fun `a picture that was still being read when the user went on adds nothing to the next aisle`() = rig.run {
        val vm = inAisle4()
        until("reading") { vm.state.value.isReading }
        val late = listOf("Strawberry Jam 340g", "Clear Honey 454g", "Breakfast Tea 80", "Ground Coffee 200g")
        val early = listOf("Plain Flour 1kg", "Caster Sugar 500g", "Sunflower Oil 1L", "Baked Beans 415g")
        for (i in late.indices) {
            repeat(i) { rig.now += 250; vm.onFrame(listOf(Label(late[i], "£1.89")).frame(), whole) }
            val isGone = CompletableDeferred<Unit>()
            val slow = object : OnScreen by whole {
                override fun shows(box: OcrBox) = runBlocking { isGone.await() }.let { true }
            }
            rig.now += 250
            val frame = launch { vm.onFrame(listOf(Label(late[i], "£1.89")).frame(), slow) }
            delay(50)
            until("the next aisle") {
                vm.aisleActions.goTo("Place $i")
                vm.state.value.aisle.aisle?.name == "Place $i"
            }
            isGone.complete(Unit)
            frame.join()
            lookAway()
            vm.see(Label(early[i], "£2.50"))
            until("the next product") { seenIn().containsKey(early[i].substringBeforeLast(' ')) }
            delay(600)
        }
        assertEquals("${seenIn()}", emptyList<String>(), late.map { it.substringBeforeLast(' ') }.filter { it in seenIn().keys })
    }

    @Test fun `someone who picked the wrong aisle can move what they just added`() = rig.run {
        val vm = inAisle4()
        rig.now += 1_000
        vm.see(jam, honey, packs = listOf(UNKNOWN))
        until("them") { vm.finds.size == 3 }
        vm.aisleActions.open()
        until("the aisles") { vm.state.value.aisle.isOpen }
        vm.aisleActions.choose(vm.state.value.aisle.aisles[1])
        until("the question") { vm.state.value.together == Together(2, "Aisle 4", "Aisle 5") }
        assertTrue("nothing moves by itself", vm.finds.all { it.place == "Aisle 4" })
        vm.moveTogether(true)
        until("the move") { vm.finds.all { it.place == "Aisle 5" } }
        assertNull(vm.state.value.together)
        assertEquals(2, vm.state.value.addedHere)
    }

    /** Three products of the other aisle, then something new. */
    private suspend fun walkedOn(): ShelvesViewModel {
        val vm = inAisle4(knownInAisle5 = listOf("Strawberry Jam", "Clear Honey", "Breakfast Tea"))
        vm.see(jam, honey, tea)
        until("the question") { vm.state.value.aisle.question?.name == "Aisle 5" }
        lookAway()
        vm.see(Label("Ground Coffee 200g", "£4.00"), packs = listOf(UNKNOWN))
        until("the coffee") { vm.finds.any { it is Find.Product && it.name == "Ground Coffee" } && vm.unnamed().size == 1 }
        return vm
    }

    @Test fun `until the user says where they are, nothing goes into an aisle`() = rig.run {
        val vm = walkedOn()
        assertTrue(vm.lines().toString(), vm.finds.all { it.isWaiting })
        assertEquals(0, vm.state.value.addedHere)
        assertTrue(rig.map.shelved(shop, 0).first().none { it.aisle?.name == "Aisle 4" })
    }

    @Test fun `someone who has walked on takes everything since then along`() = rig.run {
        val vm = walkedOn()
        vm.aisleActions.movedOn()
        until("the answer") { vm.finds.all { it.place == "Aisle 5" && !it.isWaiting } }
        assertEquals("the other three were known there", 1, vm.state.value.addedHere)
        assertEquals("Aisle 5", vm.unnamed().single().place)
        assertTrue(rig.map.shelved(shop, 0).first().none { it.aisle?.name == "Aisle 4" })
    }

    @Test fun `someone who is still there keeps everything there`() = rig.run {
        val vm = walkedOn()
        vm.aisleActions.stillHere()
        until("the answer") { vm.finds.all { it.place == "Aisle 4" && !it.isWaiting } }
        assertEquals(4, vm.state.value.addedHere)
    }

    @Test fun `what waits stays without an aisle when the user is somewhere else altogether`() = rig.run {
        val vm = walkedOn()
        vm.aisleActions.goTo("Freezers")
        until("the freezers") { vm.state.value.aisle.aisle?.name == "Freezers" }
        until("the list") { vm.finds.all { it.place == null && !it.isWaiting } }
        vm.nameBarcode(UNKNOWN, "Oat biscuits")
        until("the name") { vm.unnamed().isEmpty() }
        assertEquals(null, seenIn().getValue("Oat biscuits"))
    }

    @Test fun `what waited for an answer that never came stays without an aisle`() = rig.run {
        val vm = walkedOn()
        rig.now += 21 * 60_000
        vm.nameBarcode(UNKNOWN, "Oat biscuits")
        until("the name") { vm.unnamed().isEmpty() }
        assertEquals(null, seenIn().getValue("Oat biscuits"))
    }

    @Test fun `nor does it get the aisle before once the user is in the next one`() = rig.run {
        val vm = walkedOn()
        rig.now += 21 * 60_000
        vm.aisleActions.goTo("Freezers")
        until("the freezers") { vm.state.value.aisle.aisle?.name == "Freezers" }
        vm.nameBarcode(UNKNOWN, "Oat biscuits")
        until("the name") { vm.unnamed().isEmpty() }
        assertEquals(null, seenIn().getValue("Oat biscuits"))
    }

    @Test fun `thousands of products on the map do not hold up the camera`() = rig.run {
        shop = rig.shopping.addStore("Corner Shop")
        val four = rig.aisles.addAisle(shop, "Aisle 4")
        for (some in (1..5_000).chunked(100)) rig.map.sawOnShelf(some.map { SeenProduct(named(it), null) }, aisleId = four)
        rig.now += 60_000
        rig.here.choose(four)
        val vm = viewModel()
        vm.see(jam, honey, tea)
        vm.shows("Breakfast Tea, Aisle 4", "Clear Honey, Aisle 4", "Strawberry Jam, Aisle 4")
        lookAway()
        val clock = ManagementFactory.getThreadMXBean()
        val from = clock.currentThreadCpuTime
        vm.see(Label("Ground Coffee 200g", "£4.00"), Label("Plain Flour 1kg", "£1.10"), Label("Caster Sugar 500g", "£1.45"))
        val millis = (clock.currentThreadCpuTime - from) / 10 / 1e6
        println("SHELVES main thread, one frame with 5000 products on the map: $millis ms")
        assertTrue("$millis ms", millis < 8)
    }

    private fun named(number: Int) = listOf("Tin", "Jar", "Box", "Bag", "Tub", "Pack")[number % 6] + " of " +
        number.toString().map { "bdfglmnprt"[it - '0'] + "aeiou"[(it - '0') % 5].toString() + "sk" }.joinToString("")

    // --- everything that can be missing ---

    @Test fun `without a shop it asks for its name first, then for the aisle`() = rig.run {
        val vm = viewModel()
        until("the shop") { vm.state.value.page == ShelvesPage.WHICH_SHOP }
        vm.nameShop("Corner Shop")
        until("the aisle") { vm.state.value.page == ShelvesPage.WHICH_AISLE }
        assertEquals("Aisle 1", vm.state.value.aisle.next)
        vm.aisleActions.goTo("Aisle 1")
        until("the shelves") { vm.state.value.page == ShelvesPage.SHELVES }
        vm.see(jam)
        vm.shows("Strawberry Jam, Aisle 1")
    }

    @Test fun `the aisle can be left out`() = rig.run {
        shop = rig.shopping.addStore("Corner Shop")
        val vm = viewModel()
        until("the aisle") { vm.state.value.page == ShelvesPage.WHICH_AISLE }
        vm.aisleActions.leaveOut()
        until("the shelves") { vm.state.value.page == ShelvesPage.SHELVES }
        vm.see(jam)
        vm.shows("Strawberry Jam, null")
        assertEquals(1, vm.state.value.addedHere)
    }

    @Test fun `it asks for the aisle again after twenty minutes without a scan`() = rig.run {
        val vm = inAisle4()
        until("the shelves") { vm.state.value.page == ShelvesPage.SHELVES }
        rig.now += 21 * 60_000
        rig.restart()
        val later = viewModel()
        until("the question") { later.state.value.page == ShelvesPage.WHICH_AISLE }
    }

    @Test fun `everything is still there after Android closed the app`() = rig.run {
        val saved = SavedStateHandle()
        inAisle4()
        val vm = viewModel(saved)
        vm.see(jam, packs = listOf(UNKNOWN))
        until("them") { vm.finds.size == 2 }
        vm.type("Eggs")
        until("the eggs") { vm.finds.size == 3 }
        vm.takeBack(vm.product("Eggs"))
        until("no eggs") { vm.product("Eggs").status == FindStatus.TAKEN_BACK }
        val before = vm.lines()
        vm.onHidden()
        rig.restart()
        rig.now += 60_000
        val after = viewModel(SavedStateHandle(mapOf("walk" to saved.get<String>("walk"))))
        after.shows(*before.toTypedArray())
        assertEquals(1, after.state.value.addedHere)
        assertEquals(ShelvesSheet.Type("Eggs"), after.state.value.sheet)
        var buzzes = 0
        val feeling = launch { after.newFinds.collect { buzzes++ } }
        delay(50)
        assertEquals("nothing is new", 0, buzzes)
        after.putBack(after.product("Eggs"))
        until("the eggs") { after.product("Eggs").status == FindStatus.NEW }
        feeling.cancel()
    }

    @Test fun `with step tracking on, the first product starts a walk as a scan does`() = rig.run {
        var timesStarted = 0
        val vm = inAisle4()
        val walk = WalkController(rig.shopping, rig.map, FakeSettings(true), FakeSensors(), FakeStop(), { true }, { timesStarted++ }, { rig.now })
        val app = launch { walk.startWhenShopping() }
        delay(50)
        assertEquals(0, timesStarted)
        vm.see(jam)
        until("the walk") { timesStarted > 0 }
        app.cancel()
    }

    @Test fun `on a full phone nothing is shown as added that is not, and nothing is lost`() = rig.run {
        val vm = inAisle4()
        until("reading") { vm.state.value.isReading }
        rig.isFull = true
        repeat(10) {
            rig.now += 250
            vm.onFrame(listOf(jam).frame(), whole)
        }
        until("the message") { vm.state.value.isFull }
        assertEquals(emptyList<String>(), vm.lines())
        assertFalse(vm.state.value.isReading)
        rig.isFull = false
        vm.tryAgain()
        vm.see(jam)
        vm.shows("Strawberry Jam, Aisle 4")
        rig.isFull = true
        vm.type("Eggs")
        until("the message") { vm.state.value.isNotSaved }
        vm.notSavedSeen()
        vm.takeBack(vm.product("Strawberry Jam"))
        until("the message") { vm.state.value.isNotSaved }
        vm.shows("Strawberry Jam, Aisle 4")
    }

    // --- a photo ---

    private fun textOf(vararg labels: Label) = PhotoText { scale -> labels.toList().frame().scaled(scale) }

    @Test fun `a photo adds what can be read in it`() = rig.run {
        val vm = inAisle4()
        until("reading") { vm.state.value.isReading }
        vm.takingPhoto()
        vm.photoTaken(ImageBitmap(1700, 1000))
        until("the photo") { vm.state.value.photo != null }
        assertFalse(vm.state.value.isReading)
        vm.readPhoto({ listOf(SeenBarcode(CUSTARD, OcrBox(100, 700, 400, 850))) }, textOf(jam, honey))
        until("three") { vm.finds.size == 3 }
        assertNull(vm.state.value.photo)
        assertEquals(setOf("Strawberry Jam", "Clear Honey", "Avonmore Fresh Custard"), seenIn().keys)
        until("live again") { vm.state.value.isReading }
    }

    @Test fun `a photo of the last shelf stays in its aisle when the user goes on before it is read`() = rig.run {
        val vm = inAisle4()
        until("reading") { vm.state.value.isReading }
        vm.photoTaken(ImageBitmap(1700, 1000))
        vm.aisleActions.goTo("Aisle 5")
        until("the next aisle") { vm.state.value.aisle.aisle?.name == "Aisle 5" }
        val packs = listOf(CUSTARD, UNKNOWN).mapIndexed { i, code -> SeenBarcode(code, OcrBox(100 + i * 500, 700, 400 + i * 500, 850)) }
        vm.readPhoto({ packs }, textOf(jam, honey))
        until("four") { vm.finds.size == 4 }
        assertEquals(List(4) { "Aisle 4" }, vm.finds.map { it.place })
        assertEquals("none of them is here", 0, vm.state.value.addedHere)
        lookAway()
        vm.see(tea)
        until("the tea") { vm.finds.size == 5 && vm.product("Breakfast Tea").place == "Aisle 5" }
    }

    @Test fun `a photo goes to where the user says they are by then`() = rig.run {
        val vm = walkedOn()
        vm.photoTaken(ImageBitmap(1700, 1000))
        vm.aisleActions.movedOn()
        until("the answer") { vm.state.value.aisle.aisle?.name == "Aisle 5" }
        vm.readPhoto(null, textOf(Label("Plain Flour 1kg", "£1.10")))
        until("the flour") { vm.finds.any { it is Find.Product && it.name == "Plain Flour" } }
        assertEquals("Aisle 5", vm.product("Plain Flour").place)
    }

    @Test fun `a photo from while nobody could tell stays without an aisle when the user is somewhere else altogether`() = rig.run {
        val vm = walkedOn()
        vm.photoTaken(ImageBitmap(1700, 1000))
        vm.aisleActions.goTo("Freezers")
        until("the freezers") { vm.state.value.aisle.aisle?.name == "Freezers" }
        vm.readPhoto(null, textOf(Label("Plain Flour 1kg", "£1.10")))
        until("the flour") { vm.finds.any { it is Find.Product && it.name == "Plain Flour" } }
        assertNull(vm.product("Plain Flour").place)
    }

    @Test fun `a photo without anything to read says so`() = rig.run {
        val vm = inAisle4()
        vm.photoTaken(ImageBitmap(1700, 1000))
        vm.readPhoto(null, PhotoText { throw IllegalStateException("closed") })
        until("the hint") { vm.state.value.hint == ShelvesHint.NOTHING_IN_PHOTO && vm.state.value.photo == null }
        vm.photoNotTaken()
        until("the hint") { vm.state.value.hint == ShelvesHint.PHOTO_FAILED }
    }

    @Test fun `what came of a photo can be read before the next frames take over`() = rig.run {
        val vm = inAisle4()
        suspend fun staysFor(hint: ShelvesHint) {
            vm.see(jam, millis = 3_000)
            assertEquals(hint, vm.state.value.hint)
            vm.see(jam, millis = 3_500)
            until("no hint") { vm.state.value.hint == null }
        }
        vm.see(jam)
        vm.takingPhoto()
        rig.now += 10_000
        vm.photoNotTaken()
        staysFor(ShelvesHint.PHOTO_FAILED)
        vm.photoTaken(ImageBitmap(1700, 1000))
        vm.readPhoto(null, textOf())
        staysFor(ShelvesHint.NOTHING_IN_PHOTO)
        vm.takingPhoto()
        vm.photoNotTaken()
        vm.takingPhoto()
        vm.photoTaken(ImageBitmap(1700, 1000))
        vm.readPhoto(null, textOf(jam))
        until("no hint") { vm.state.value.hint == null && vm.state.value.photo == null }
    }

    private companion object {
        const val CUSTARD = "5000168198491"
        const val CRISPS = "5099874124207"
        const val UNKNOWN = "4006381333931"
        const val PRINTED_IN_SHOP = "2012345004207"
    }
}
