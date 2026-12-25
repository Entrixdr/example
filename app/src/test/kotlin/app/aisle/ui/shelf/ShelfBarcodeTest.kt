package app.aisle.ui.shelf

import android.app.Application
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.SavedStateHandle
import app.aisle.core.OcrBox
import app.aisle.core.PackSize
import app.aisle.core.SizeUnit
import app.aisle.core.diet.ProductFacts
import app.aisle.core.shelf.SeenBarcode
import app.aisle.data.ProductsOnPhone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Electronic labels: only the large price can be read, and the barcode under it on the right. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class ShelfBarcodeTest {
    @get:Rule val rig = ViewModelRig()

    private class Label(val price: String, val barcode: String, val left: Int, val name: String = "")

    private val shelf = listOf(Label("£2.50", CUSTARD, 100), Label("£1.80", CREAM, 600))

    private fun List<Label>.frame() = Page(width = 1600).also { page ->
        for (label in this) {
            if (label.name.isNotEmpty()) page.text(label.name, label.left, 160, 26)
            page.text(label.price, label.left, 200, 80)
        }
    }.frame()

    private fun List<Label>.barcodes() = map { SeenBarcode(it.barcode, OcrBox(it.left + 110, 296, it.left + 260, 326)) }

    /** The product list, and what was asked of it. */
    private val asked = mutableListOf<String>()
    private var list = ProductsOnPhone { digits ->
        asked += digits
        when (digits) {
            CUSTARD -> ProductFacts(digits, "Fresh Custard", "Avonmore", "500 g")
            CREAM -> ProductFacts(digits, "Double Cream", "Elmlea", "270 ml")
            else -> null
        }
    }

    private val whole = object : OnScreen {
        override fun map(box: OcrBox) = Rect(box.left.toFloat(), box.top.toFloat(), box.right.toFloat(), box.bottom.toFloat())
        override fun shows(box: OcrBox) = box.centerX in 0..1600
    }

    private fun viewModel() = rig.start(ShelfViewModel(rig.shopping, rig.aisles, rig.here, { list.find(it) }, SavedStateHandle(), clock = { rig.now }))

    private suspend fun ShelfViewModel.see(
        shelf: List<Label>, times: Int = 1, picture: LivePicture = LivePicture { KeptPicture { shelf.barcodes() } },
    ) = repeat(times) {
        rig.now += 250
        onFrame(shelf.frame(), whole, picture)
        // A search that is answered at once has time to finish before the next frame, as it nearly always has on a phone.
        delay(20)
    }

    private val ShelfViewModel.rows get() = state.value.results.rows
    private val ShelfViewModel.names get() = rows.associate { it.priceCents to it.name }

    private val both = mapOf<Long?, String>(250L to "Avonmore Fresh Custard", 180L to "Elmlea Double Cream")

    @Test fun `labels with only their price read are named and compared`() = rig.run {
        val vm = viewModel()
        vm.see(shelf, 3)
        rig.until("the names") { vm.names == both }
        assertEquals(setOf(PackSize(500.0, SizeUnit.G), PackSize(270.0, SizeUnit.ML)), vm.rows.map { it.size }.toSet())
        assertTrue(vm.rows.all { it.unitPrice != null && !it.note.isDoubtful })
        assertEquals(vm.rows.map { it.mark }, vm.state.value.outlines.map { it.mark })
    }

    @Test fun `prices do not wait for barcodes, and there is one search at a time`() = rig.run {
        val vm = viewModel()
        val found = CompletableDeferred<Unit>()
        var searches = 0
        val slow = LivePicture { searches++; KeptPicture { found.await(); shelf.barcodes() } }
        vm.see(shelf, 10, slow)
        assertEquals(1, searches)
        assertEquals(mapOf<Long?, String>(250L to "", 180L to ""), vm.names)
        found.complete(Unit)
        rig.until("the names") { vm.names == both }
        assertEquals(2, vm.state.value.outlines.size)
    }

    @Test fun `barcodes are looked for twice a second at most`() = rig.run {
        val vm = viewModel()
        var searches = 0
        for (i in 1..40) {
            rig.now += 100
            vm.onFrame(shelf.frame(), whole) { searches++; KeptPicture { shelf.barcodes() } }
            delay(5)
        }
        assertTrue("$searches in four seconds", searches in 6..8)
    }

    @Test fun `barcodes are not looked for where no price is`() = rig.run {
        val vm = viewModel()
        repeat(8) {
            rig.now += 250
            vm.onFrame(Page().text("Aisle 4", 10, 10, 30).frame(), whole) { error("no") }
        }
    }

    @Test fun `each barcode is looked up once`() = rig.run {
        val vm = viewModel()
        val shelf = shelf + Label("£3.10", UNKNOWN, 1100)
        vm.see(shelf, 24)
        rig.until("the names") { vm.names.filterValues { it.isNotEmpty() } == both }
        vm.hold()
        vm.scanAgain()
        vm.see(shelf, 8)
        rig.until("the names again") { vm.names.filterValues { it.isNotEmpty() } == both }
        assertEquals(setOf(CUSTARD, CREAM, UNKNOWN), asked.toSet())
        assertEquals(3, asked.size)
    }

    @Test fun `a barcode seen once names its label as long as that is shown`() = rig.run {
        val vm = viewModel()
        vm.see(shelf, 3)
        rig.until("the names") { vm.names == both }
        val marks = vm.rows.map { it.mark to it.name }
        repeat(40) {
            vm.see(shelf.map { label -> Label(label.price, label.barcode, label.left + it % 7) }, picture = { KeptPicture { emptyList() } })
            assertEquals("frame $it", marks, vm.rows.map { row -> row.mark to row.name })
        }
    }

    @Test fun `names stay while single frames read a scrap of one`() = rig.run {
        val vm = viewModel()
        vm.see(shelf, 3)
        rig.until("the names") { vm.names == both }
        val scraps = listOf("AVONMRE", "", "FRESH CUST", "")
        repeat(24) {
            vm.see(listOf(Label("£2.50", CUSTARD, 100, scraps[it % 4]), shelf[1]), picture = { KeptPicture { emptyList() } })
            assertEquals("frame $it", both, vm.names)
        }
    }

    @Test fun `a list that is held stays as it is`() = rig.run {
        val vm = viewModel()
        val found = CompletableDeferred<Unit>()
        vm.see(shelf, 4) { KeptPicture { found.await(); shelf.barcodes() } }
        vm.hold()
        val before = vm.rows
        found.complete(Unit)
        rig.until("the lookups") { asked.size == 2 }
        delay(50)
        assertEquals(before, vm.rows)
        vm.scanAgain()
        vm.see(shelf, 3)
        rig.until("the names") { vm.names == both }
    }

    @Test fun `the list keeps labels that have gone from view when their names come late`() = rig.run {
        val vm = viewModel()
        val found = CompletableDeferred<Unit>()
        vm.see(shelf, 4) { KeptPicture { found.await(); shelf.barcodes() } }
        repeat(8) {
            rig.now += 250
            vm.onFrame(Page().text("Aisle 4", 10, 10, 30).frame(), whole)
        }
        found.complete(Unit)
        rig.until("the names") { vm.names == both }
        assertTrue("nothing is outlined that is not there", vm.state.value.outlines.isEmpty())
    }

    @Test fun `prices go on when barcodes cannot be read or looked up`() = rig.run {
        val vm = viewModel()
        vm.see(shelf, 4) { error("no copy") }
        vm.see(shelf, 4) { KeptPicture { error("no scanner") } }
        val working = list
        list = ProductsOnPhone { error("no storage") }
        vm.see(shelf, 4)
        assertEquals(setOf<Long?>(250L, 180L), vm.names.keys)
        list = working
        vm.see(shelf, 4)
        rig.until("the names") { vm.names == both }
    }

    @Test fun `the better name is matched with the list, added and put on the map`() = rig.run {
        val shop = rig.shopping.addStore("Shop")
        rig.shopping.addItem("Double cream")
        val vm = viewModel()
        rig.until { rig.shopping.activeTrip.first() != null }
        val scraps = listOf(shelf[0], Label("£1.80", CREAM, 600, "ELMLEA"))
        vm.see(scraps, 8)
        rig.until("the names") { vm.names == both }
        vm.choose(vm.rows.first { it.priceCents == 180L }.mark)
        rig.until("the match") { vm.state.value.choice?.target?.name == "Double cream" }
        assertEquals("Elmlea Double Cream", vm.state.value.choice!!.name)
        vm.addToTrolley(vm.state.value.choice!!.target?.id)
        rig.until("the item") { vm.state.value.added != null }
        assertNotNull(rig.items().single().pickedAtMillis)
        vm.onHidden()
        rig.until("the map") { rig.map.traces(shop).first().flatMap { it.sightings }.isNotEmpty() }
        val onMap = rig.map.traces(shop).first().flatMap { it.sightings }.map { it.name }.toSet()
        assertEquals(both.values.toSet(), onMap - "Double cream")
    }

    @Test fun `a photo is named too, and does without when barcodes fail`() = rig.run {
        val vm = viewModel()
        val nameless = mapOf<Long?, String>(250L to "", 180L to "")
        for ((picture, names) in listOf(KeptPicture { shelf.barcodes() } to both, KeptPicture { error("no") } to nameless, null to nameless)) {
            vm.photoTaken(ImageBitmap(12, 10))
            vm.readPhoto(picture) { scale -> shelf.frame().scaled(scale) }
            assertEquals(PhotoStatus.READ, vm.state.value.photo!!.status)
            assertEquals(names, vm.names)
        }
        assertEquals(2, asked.size)
    }

    @Test fun `a label that only the second reading of a photo found is named too`() = rig.run {
        val vm = viewModel()
        vm.photoTaken(ImageBitmap(12, 10))
        vm.readPhoto({ shelf.barcodes() }) { scale -> if (scale == 1.0) shelf.take(1).frame() else shelf.frame().scaled(scale) }
        assertEquals(both, vm.names)
    }

    @Test fun `a photo is read when the barcode reader was closed meanwhile`() = rig.run {
        val vm = viewModel()
        vm.photoTaken(ImageBitmap(12, 10))
        vm.readPhoto({ throw CancellationException("closed") }) { scale -> shelf.frame().scaled(scale) }
        assertEquals(PhotoStatus.READ, vm.state.value.photo!!.status)
        assertEquals(setOf<Long?>(250L, 180L), vm.names.keys)
    }

    @Test fun `a photo that is given up while its barcodes are read can be read again`() = rig.run {
        val vm = viewModel()
        vm.photoTaken(ImageBitmap(12, 10))
        val first = launch { vm.readPhoto({ awaitCancellation() }) { scale -> shelf.frame().scaled(scale) } }
        delay(100)
        first.cancelAndJoin()
        assertEquals(PhotoStatus.READING, vm.state.value.photo!!.status)
        vm.readPhoto({ shelf.barcodes() }) { scale -> shelf.frame().scaled(scale) }
        assertEquals(both, vm.names)
    }

    @Test fun `names come again after the reader was closed or never answered`() = rig.run {
        for (broken in listOf(KeptPicture { throw CancellationException("closed") }, KeptPicture { awaitCancellation() })) {
            val vm = viewModel()
            vm.see(shelf, 3) { broken }
            assertEquals(mapOf<Long?, String>(250L to "", 180L to ""), vm.names)
            rig.now += 10_000
            vm.see(shelf, 4)
            rig.until("the names") { vm.names == both }
        }
    }

    @Test fun `what was read before the screen was left does not name the next shelf`() = rig.run {
        val vm = viewModel()
        val found = CompletableDeferred<Unit>()
        vm.see(shelf, 3) { KeptPicture { found.await(); shelf.barcodes() } }
        vm.onHidden()
        rig.now += 10_000
        vm.onShown()
        val none = LivePicture { KeptPicture { emptyList() } }
        vm.see(shelf, 3, none)
        found.complete(Unit)
        delay(100)
        vm.see(shelf, 2, none)
        assertEquals(mapOf<Long?, String>(250L to "", 180L to ""), vm.names)
    }

    @Test fun `the phone may move by half a label or two while barcodes are read`() = rig.run {
        for (step in listOf(-90, -40, 40, 90)) {
            val vm = viewModel()
            val found = CompletableDeferred<Unit>()
            fun at(i: Int) = shelf.map { Label(it.price, it.barcode, it.left + 400 + step * i) }
            vm.see(at(0)) { KeptPicture { found.await(); at(0).barcodes() } }
            for (i in 1..4) vm.see(at(i)) { error("one search at a time") }
            found.complete(Unit)
            rig.until("the names after $step") { vm.names == both }
        }
    }

    private companion object {
        const val CUSTARD = "5011004012347"
        const val CREAM = "5011004012354"
        const val UNKNOWN = "5011004012361"
    }
}
