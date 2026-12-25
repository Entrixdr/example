package app.aisle.ui.receipt

import android.app.Application
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.SavedStateHandle
import app.aisle.core.MultiBuy
import app.aisle.core.OcrFrame
import app.aisle.ui.shelf.Page
import app.aisle.ui.shelf.ViewModelRig
import app.aisle.ui.shelf.realFrame
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class ReceiptViewModelTest {
    @get:Rule val rig = ViewModelRig()

    /** A till receipt with the name on the left and the price on the right of each row. */
    private fun till(vararg rows: Pair<String, String>): OcrFrame = Page(900, 200 + rows.size * 50).apply {
        rows.forEachIndexed { i, (name, price) ->
            text(name, 60, 60 + i * 50, 34)
            text(price, 700, 60 + i * 50, 34)
        }
    }.frame()

    private val whole = till("Whole Milk" to "1.45", "Cheddar Cheese" to "2.50", "Bananas" to "1.00", "TOTAL" to "4.95")

    private var uptime = 1_000L

    private fun viewModel(saved: SavedStateHandle = SavedStateHandle()) = rig.start(ReceiptViewModel(rig.shopping, saved, uptime = { uptime }))

    private suspend fun ReceiptViewModel.photograph(frame: OcrFrame) {
        takingPhoto()
        photoTaken(ImageBitmap(9, 9))
        readPhoto { frame }
    }

    private suspend fun ReceiptViewModel.checked(): ReceiptCheck {
        check()
        rig.until("the check") { state.value.check != null }
        // Nobody answers what they have not looked at.
        uptime += 1_000
        return state.value.check!!
    }

    private suspend fun trolley(vararg items: Pair<String, Long?>) {
        rig.shopping.addStore("Shop")
        for ((name, cents) in items) rig.shopping.tick(rig.shopping.addItem(name), cents)
    }

    @Test fun `after each photo it says how many lines were read and drops the photo`() = rig.run {
        val vm = viewModel()
        assertTrue(vm.state.value.isAiming)
        vm.photograph(whole)
        assertEquals(listOf(3 to true), vm.state.value.parts.map { it.lines to it.hasTotal })
        assertNull(vm.state.value.photo)
        assertFalse(vm.state.value.isAiming)
    }

    @Test fun `a photo without a receipt is not counted`() = rig.run {
        val vm = viewModel()
        vm.photograph(Page().text("Hello there", 10, 10, 30).frame())
        assertEquals(PhotoProblem.NOTHING_READ, vm.state.value.problem)
        assertTrue(vm.state.value.isAiming && vm.state.value.parts.isEmpty())
        vm.takingPhoto()
        assertNull(vm.state.value.problem)
        vm.photoTaken(ImageBitmap(9, 9))
        vm.readPhoto { error("broken") }
        assertEquals(PhotoProblem.NOTHING_READ, vm.state.value.problem)
        vm.photoNotTaken()
        assertEquals(PhotoProblem.NOT_TAKEN, vm.state.value.problem)
    }

    @Test fun `overlapping photos become one receipt, and the last can be taken again`() = rig.run {
        trolley("Whole milk" to 145, "Cheddar cheese" to 200)
        val vm = viewModel()
        vm.photograph(till("Whole Milk" to "1.45", "Cheddar Cheese" to "2.50"))
        assertEquals("Cheddar Cheese", vm.state.value.parts.single().lastLine?.name)
        vm.addPhoto()
        assertTrue(vm.state.value.isAiming)
        vm.photograph(till("Something" to "9.99", "Else" to "8.88"))
        vm.retake()
        assertEquals(1, vm.state.value.parts.size)
        vm.photograph(till("Cheddar Cheese" to "2.50", "Bananas" to "1.00", "TOTAL" to "4.95"))
        val check = vm.checked()
        assertEquals(listOf(145L, 250L, 100L), check.lines.map { it.totalCents })
        assertEquals(listOf("Cheddar cheese"), check.overcharged.map { it.name })
        assertEquals(listOf("Bananas"), check.notOnList.map { it.name })
    }

    @Test fun `correcting a misread price makes the receipt add up`() = rig.run {
        trolley("Whole milk" to 145, "Cheddar cheese" to 250)
        val vm = viewModel()
        vm.photograph(till("Whole Milk" to "1.45", "Cheddar Cheese" to "2.90", "Bananas" to "1.00", "TOTAL" to "4.95"))
        assertNotNull(vm.checked().mismatch)
        vm.editLine(1)
        assertEquals(LineEdit(1, "Cheddar Cheese", 1, "2.90"), vm.state.value.edit)
        vm.setLinePrice("2.x")
        vm.saveLine()
        assertTrue(vm.state.value.edit!!.isUnreadable)
        vm.setLinePrice("2.50")
        vm.saveLine()
        rig.until("a new check") { vm.state.value.check!!.mismatch == null }
        assertEquals(2, vm.state.value.check!!.pricesMatched)
        assertNull(vm.state.value.edit)
    }

    @Test fun `a line can be taken out and put back`() = rig.run {
        trolley("Whole milk" to 145)
        val vm = viewModel()
        vm.photograph(whole)
        val before = vm.checked().lines
        vm.editLine(1)
        vm.removeLine()
        rig.until { vm.state.value.check!!.lines.size == 2 }
        assertEquals("Cheddar Cheese", vm.state.value.removed?.line?.name)
        vm.putLineBack()
        rig.until { vm.state.value.check!!.lines == before }
        assertNull(vm.state.value.removed)
    }

    @Test fun `an amount taken off stays one when corrected`() = rig.run {
        trolley("Whole milk" to 145)
        val vm = viewModel()
        vm.photograph(till("Whole Milk" to "1.45", "Cheddar Cheese" to "2.50", "Meal Deal" to "-1.00", "TOTAL" to "2.95"))
        val at = vm.checked().lines.indexOfFirst { it.totalCents < 0 }
        vm.editLine(at)
        assertEquals("1.00", vm.state.value.edit!!.price)
        vm.setLinePrice("1.20")
        vm.saveLine()
        rig.until { vm.state.value.check!!.lines[at].totalCents == -120L }
    }

    @Test fun `using the prices keeps what was found on show and remembers them for the next trip`() = rig.run {
        trolley("Whole milk" to 145, "Cheddar cheese" to 200)
        rig.shopping.addItem("Eggs")
        val vm = viewModel()
        vm.photograph(whole)
        vm.checked()
        vm.usePrices()
        rig.until("the prices to be kept") { vm.state.value.savedPrices == 2 }
        assertEquals("the overcharge is still there to show at the desk", 50L, vm.state.value.check!!.overchargedCents)
        assertEquals(listOf(145L, 250L), rig.items().filter { it.pickedAtMillis != null }.map { it.priceCents })
        uptime += 1_000
        vm.finishTrip(keepUnticked = true)
        rig.until("the end of the trip") { vm.state.value.isFinished }
        assertEquals(listOf("Eggs"), rig.items().map { it.name })
        rig.shopping.addItem("Cheddar cheese")
        assertEquals(250L, rig.items().last().priceCents)
    }

    @Test fun `a full phone is said instead of closing the app, and the prices and the end of the trip can be tried again`() = rig.run {
        trolley("Whole milk" to 145, "Cheddar cheese" to 200)
        val vm = viewModel()
        vm.photograph(whole)
        vm.checked()
        rig.isFull = true
        for (work in listOf(vm::usePrices, { vm.finishTrip(true) })) {
            work()
            rig.until("the refusal") { vm.state.value.isNotSaved }
            assertFalse(vm.state.value.isBusy)
            vm.notSavedSeen()
            assertFalse(vm.state.value.isNotSaved)
            uptime += 1_000
        }
        assertEquals(null to false, vm.state.value.savedPrices to vm.state.value.isFinished)
        rig.isFull = false
        vm.usePrices()
        rig.until("the prices to be kept") { vm.state.value.savedPrices == 2 }
        uptime += 1_000
        vm.finishTrip(true)
        rig.until("the end of the trip") { vm.state.value.isFinished }
    }

    @Test fun `a phone that gets full halfway keeps all prices of the receipt or none`() = rig.run {
        trolley("Whole milk" to 135, "Cheddar cheese" to 240)
        val vm = viewModel()
        vm.photograph(whole)
        vm.checked()
        val before = rig.items()
        for (room in 0..9) {
            rig.room = room
            vm.usePrices()
            rig.until("an answer") { vm.state.value.isNotSaved || vm.state.value.savedPrices != null }
            rig.room = Int.MAX_VALUE
            if (!vm.state.value.isNotSaved) break
            assertEquals("with room for $room", before, rig.items())
            vm.notSavedSeen()
            uptime += 1_000
        }
        assertEquals(listOf(145L, 250L), rig.items().map { it.priceCents })
    }

    @Test fun `packs on two lines are found on one line of the receipt, with their offer`() = rig.run {
        trolley()
        rig.shopping.tick(rig.shopping.addItem("Tomato soup"), 150, MultiBuy(3, 400))
        rig.shopping.tick(rig.shopping.addItem("Tomato soup", 2), null)
        val vm = viewModel()
        vm.photograph(till("Tomato Soup x3" to "4.50", "Whole Milk" to "1.45", "Multibuy saving" to "-0.50", "TOTAL" to "5.45"))
        val check = vm.checked()
        assertEquals(400L, check.trolleyCents)
        assertEquals(emptyList<Any>(), check.overcharged + check.worthChecking + check.notOnReceipt)
    }

    @Test fun `the price of a thing is kept for each of its lines`() = rig.run {
        trolley()
        repeat(2) { rig.shopping.tick(rig.shopping.addItem("Tomato soup"), 150) }
        val vm = viewModel()
        vm.photograph(till("Tomato Soup" to "1.60", "Tomato Soup" to "1.60", "Whole Milk" to "1.45", "TOTAL" to "4.65"))
        assertEquals(20L, vm.checked().overchargedCents)
        vm.usePrices()
        rig.until("the price to be kept") { vm.state.value.savedPrices == 1 }
        assertEquals(listOf(160L, 160L), rig.items().map { it.priceCents })
    }

    @Test fun `prices that are not wanted stay on the receipt, and the trip can end`() = rig.run {
        trolley("Whole milk" to 145, "Cheddar cheese" to 200)
        val saved = SavedStateHandle()
        val vm = viewModel(saved)
        vm.photograph(whole)
        vm.checked()
        vm.skipPrices()
        assertEquals(0, vm.state.value.savedPrices)
        val again = viewModel(SavedStateHandle(saved.keys().associateWith { saved.get<Any>(it) }))
        rig.until("the check after the app was closed") { again.state.value.check != null }
        assertEquals(0, again.state.value.savedPrices)
        again.finishTrip(keepUnticked = true)
        rig.until("the end of the trip") { again.state.value.isFinished }
        rig.shopping.addItem("Cheddar cheese")
        assertEquals(200L, rig.items().single().priceCents)
    }

    /** The buttons that end the trip come up under the thumb, in the place of the one that was just tapped. */
    @Test fun `the second tap of a double tap does not finish the trip or clear the list`() = rig.run {
        trolley("Whole milk" to 145, "Cheddar cheese" to 200)
        rig.shopping.addItem("Eggs")
        val vm = viewModel()
        vm.photograph(whole)
        val taps = listOf<Pair<String, suspend () -> Unit>>(
            "Check it" to {
                vm.check()
                rig.until("the check") { vm.state.value.check != null }
            },
            "Don’t keep them" to { vm.skipPrices() },
            "Take this line out" to {
                vm.editLine(2)
                uptime += 1_000
                vm.removeLine()
            },
            "Use these prices" to {
                vm.usePrices()
                rig.until("the prices to be kept") { vm.state.value.savedPrices == 2 }
            },
        )
        for ((button, tap) in taps) {
            uptime += 1_000
            tap()
            uptime += 200
            vm.finishTrip(keepUnticked = false)
            assertFalse(button, vm.state.value.isBusy || vm.state.value.isFinished)
        }
        assertEquals(listOf("Whole milk", "Cheddar cheese", "Eggs"), rig.items().map { it.name })
        uptime += 400
        vm.finishTrip(keepUnticked = false)
        rig.until("the end of the trip") { vm.state.value.isFinished }
    }

    @Test fun `the second tap on the button for the check does not answer what to do with the prices`() = rig.run {
        trolley("Whole milk" to 145, "Cheddar cheese" to 200)
        val vm = viewModel()
        vm.photograph(whole)
        vm.check()
        rig.until("the check") { vm.state.value.check != null }
        uptime += 200
        vm.skipPrices()
        vm.usePrices()
        assertEquals(null to false, vm.state.value.savedPrices to vm.state.value.isBusy)
        uptime += 400
        vm.skipPrices()
        assertEquals(0, vm.state.value.savedPrices)
    }

    @Test fun `without a shop or a trolley the receipt is still shown`() = rig.run {
        val vm = viewModel()
        vm.photograph(whole)
        val check = vm.checked()
        assertEquals(Comparison.NOTHING_IN_TROLLEY, check.comparison)
        assertEquals(3, check.lines.size)
        assertNull(rig.shopping.activeTrip.first())
    }

    @Test fun `what was read survives the app being killed, corrections and all`() = rig.run {
        trolley("Whole milk" to 145, "Cheddar cheese" to 200)
        val saved = SavedStateHandle()
        val vm = viewModel(saved)
        vm.photograph(whole)
        vm.checked()
        vm.editLine(2)
        vm.removeLine()
        rig.until { vm.state.value.check!!.lines.size == 2 }
        val again = viewModel(SavedStateHandle(mapOf("receipt" to saved.get<String>("receipt"))))
        rig.until("the check to come back") { again.state.value.check != null }
        assertEquals(vm.state.value.check, again.state.value.check)
        val early = SavedStateHandle()
        viewModel(early).photograph(whole)
        val resumed = viewModel(SavedStateHandle(mapOf("receipt" to early.get<String>("receipt")))).state.value
        assertEquals(1 to false, resumed.parts.size to resumed.isAiming)
    }

    @Test fun `back goes one step at a time and keeps corrections`() = rig.run {
        trolley("Whole milk" to 145)
        val vm = viewModel()
        assertFalse(vm.back())
        vm.photograph(whole)
        vm.checked()
        vm.editLine(0)
        assertTrue(vm.back())
        assertNotNull(vm.state.value.check)
        vm.editLine(0)
        vm.removeLine()
        rig.until { vm.state.value.check!!.lines.size == 2 }
        assertTrue(vm.back())
        assertNull(vm.state.value.check)
        assertEquals(2, vm.state.value.linesRead)
        vm.addPhoto()
        assertTrue(vm.back())
        assertFalse(vm.state.value.isAiming)
        assertFalse(vm.back())
    }

    private val top = till("Whole Milk" to "1.45", "Cheddar Cheese" to "2.50")
    private val end = till("Cheddar Cheese" to "2.50", "Bananas" to "1.00", "TOTAL" to "4.95")

    @Test fun `taking the last photo again after a look at the check keeps the others`() = rig.run {
        trolley("Whole milk" to 145)
        val vm = viewModel()
        vm.photograph(top)
        vm.addPhoto()
        vm.photograph(end)
        vm.checked()
        vm.back()
        assertEquals(listOf(2, 2), vm.state.value.parts.map { it.lines })
        assertFalse(vm.state.value.retakesAll)
        vm.retake()
        assertEquals(listOf(2), vm.state.value.parts.map { it.lines })
    }

    @Test fun `corrected photos are one, and it says that taking it again starts from nothing`() = rig.run {
        trolley("Whole milk" to 145)
        val saved = SavedStateHandle()
        val vm = viewModel(saved)
        vm.photograph(top)
        vm.addPhoto()
        vm.photograph(end)
        vm.checked()
        vm.editLine(2)
        vm.removeLine()
        rig.until { vm.state.value.check!!.lines.size == 2 }
        vm.back()
        assertEquals(listOf(2), vm.state.value.parts.map { it.lines })
        assertTrue(vm.state.value.retakesAll)
        assertTrue(viewModel(SavedStateHandle(mapOf("receipt" to saved.get<String>("receipt")))).state.value.retakesAll)
        vm.addPhoto()
        vm.photograph(end)
        assertFalse("now only that photo goes", vm.state.value.retakesAll)
        vm.retake()
        vm.back()
        vm.retake()
        assertFalse(vm.state.value.retakesAll)
        assertTrue(vm.state.value.parts.isEmpty())
    }

    @Test fun `an overcharge is still one after its price was kept and the check is made again`() = rig.run {
        trolley("Whole milk" to 145, "Cheddar cheese" to 200)
        val vm = viewModel()
        vm.photograph(whole)
        vm.checked()
        vm.usePrices()
        rig.until { vm.state.value.savedPrices == 2 }
        vm.back()
        assertEquals(50L, vm.checked().overchargedCents)
    }

    @Test fun `a half typed correction survives the app being killed`() = rig.run {
        trolley("Whole milk" to 145)
        val saved = SavedStateHandle()
        val vm = viewModel(saved)
        vm.photograph(whole)
        vm.checked()
        vm.editLine(1)
        vm.setLinePrice("2.4")
        val kept = saved.keys().associateWith { saved.get<Any>(it) }
        assertEquals("2.4", viewModel(SavedStateHandle(kept)).state.value.edit?.price)
        vm.cancelEdit()
        assertNull(viewModel(SavedStateHandle(saved.keys().associateWith { saved.get<Any>(it) })).state.value.edit)
    }

    @Test fun `a real receipt is read and checked`() = rig.run {
        trolley("Ground beef" to 649, "Tomato sauce" to 48, "Classic franks" to 89, "Bread dumplings" to null, "Olives" to 200)
        val vm = viewModel()
        vm.photograph(realFrame("receipts/receipt_121083"))
        assertEquals(23, vm.state.value.linesRead)
        val check = vm.checked()
        assertNull(check.mismatch)
        assertEquals(listOf("Classic franks" to 10L), check.overcharged.map { it.name to it.differenceCents })
        assertEquals(2, check.pricesMatched)
        assertEquals(listOf("Olives"), check.notOnReceipt)
        assertEquals(19, check.notOnList.size)
    }
}
