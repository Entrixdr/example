package app.aisle.ui.receipt

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.core.receipt.Receipt
import app.aisle.core.receipt.ReceiptLine
import app.aisle.ui.shelf.CameraControls
import app.aisle.ui.shelf.shootScreen
import app.aisle.ui.theme.AisleTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi", application = android.app.Application::class)
class ReceiptContentTest {
    @get:Rule val compose = createComposeRule()

    private val done = mutableListOf<String>()
    private val actions = object : ReceiptActions {
        override fun addPhoto() { done += "add photo" }
        override fun retake() { done += "retake" }
        override fun check() { done += "check" }
        override fun editLine(index: Int) { done += "edit $index" }
        override fun setLinePrice(price: String) { done += "price $price" }
        override fun cancelEdit() { done += "cancel" }
        override fun saveLine() { done += "save line" }
        override fun removeLine() { done += "remove" }
        override fun putLineBack() { done += "put back" }
        override fun usePrices() { done += "use" }
        override fun skipPrices() { done += "skip" }
        override fun finishTrip(keepUnticked: Boolean) { done += "finish $keepUnticked" }
        override fun notSavedSeen() { done += "not saved" }
    }

    private fun line(name: String, cents: Long, quantity: Int = 1) = ReceiptLine(name, quantity, cents)

    private fun item(name: String, cents: Long?, quantity: Int = 1, lastTime: Boolean = false, inTrolley: Boolean = true) =
        Expected(name.hashCode().toLong(), name, quantity, cents, null, lastTime, inTrolley)

    private val lines = listOf(
        line("WHOLE MILK", 145), line("CHEDDAR CHEESE", 250), line("GREEK YOGURT", 380, 2), line("BANANAS", 100), line("GROUND COFFEE", 425),
        line("BNLS CHKN THGH", 399), line("DISHWASHER TABLETS", 600), line("PORRIDGE OATS", 145), line("MEAL DEAL", -20),
    )
    private val list = listOf(
        item("Whole milk", 145), item("Cheddar cheese", 200), item("Greek yogurt", 175, 2), item("Bananas", 120), item("Ground coffee", 375, lastTime = true),
        item("Chicken thighs", 350), item("Sourdough bread", null), item("Porridge oats", 145, inTrolley = false), item("Eggs", 200, inTrolley = false),
    )

    private fun check(lines: List<ReceiptLine> = this.lines, total: Long? = lines.sumOf { it.totalCents }, list: List<Expected> = this.list) =
        checkReceipt(Receipt(lines, null, null, total), list)

    private fun show(dark: Boolean = false, fontScale: Float = 1f, content: @Composable () -> Unit) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
            AisleTheme(dark) { Surface(color = MaterialTheme.colorScheme.background) { content() } }
        }
    }

    private fun report(check: ReceiptCheck, state: ReceiptState = ReceiptState(), dark: Boolean = false, fontScale: Float = 1f) =
        show(dark, fontScale) { ReceiptReport(state.copy(check = check), check, actions) { done += "back" } }

    private fun aim(state: ReceiptState, fontScale: Float = 1f, hasFailed: Boolean = false, hasTorch: Boolean = true) = show(fontScale = fontScale) {
        ReceiptAim(state, CameraControls(false, if (hasTorch) { _ -> } else null, { done += "photo" }, hasFailed), { done += "back" }) { Box(Modifier.fillMaxSize().background(Color(0xFF6B655C))) }
    }

    private fun scrollTo(text: String) = compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text, substring = true))

    private fun shoot(name: String) {
        compose.waitForIdle()
        shootScreen("receipt_$name")
    }

    @Test fun `it says how to photograph a receipt`() {
        aim(ReceiptState())
        shoot("aim")
        compose.onNodeWithText("Take photo").performClick()
        assertEquals(listOf("photo"), done)
    }

    @Test fun `the clock is not on the picture`() {
        val clock = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 63, 0, 0)).build()
        show {
            DeviceConfigurationOverride(DeviceConfigurationOverride.WindowInsets(clock)) {
                ReceiptAim(ReceiptState(), CameraControls(false, {}, {}), {}) { Box(Modifier.testTag("live").fillMaxSize().background(Color(0xFF6B655C))) }
            }
        }
        shoot("below_clock")
        assertEquals(24f, compose.onNodeWithTag("live").getUnclippedBoundsInRoot().top.value, 0.5f)
        assertEquals(32f, compose.onNodeWithContentDescription("Back").getUnclippedBoundsInRoot().top.value, 0.5f)
    }

    @Test fun `it never says nothing was found when something was`() {
        report(check(listOf(line("BROWN BREAD", 190)), list = listOf(item("Bread", null), item("Yogurt", 230))))
        compose.onNodeWithText("None of the lines", substring = true).assertDoesNotExist()
        compose.onNodeWithText("No prices to compare").assertIsDisplayed()
        compose.onNodeWithText("Bread: £1.90 for “BROWN BREAD”").assertIsDisplayed()
    }

    @Test fun `a phone without a torch gets no button for one`() {
        aim(ReceiptState(), hasTorch = false)
        compose.onNodeWithContentDescription("Torch").assertDoesNotExist()
        compose.onNodeWithText("Take photo").assertIsDisplayed()
    }

    @Test fun `the next photo starts where the last one ended`() {
        aim(ReceiptState(parts = listOf(PartRead(14, false, line("BEETROOT SLICES", 219)))))
        compose.onNodeWithText("BEETROOT SLICES, £2.19", substring = true).assertIsDisplayed()
        shoot("aim_next")
    }

    @Test @Config(qualifiers = "w320dp-h640dp-320dpi")
    fun `the button stays in reach with large text`() {
        aim(ReceiptState(problem = PhotoProblem.NOTHING_READ), fontScale = 1.6f)
        compose.onNodeWithText("Take photo").assertIsDisplayed()
        shoot("aim_large_text")
    }

    @Test fun `while reading nothing can be pressed twice`() {
        compose.mainClock.autoAdvance = false
        aim(ReceiptState(photo = ImageBitmap(300, 700)))
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithText("Take photo").assertIsNotEnabled()
        shootScreen("receipt_reading")
    }

    @Test fun `with the total read the check comes first`() {
        show { ReceiptParts(ReceiptState(parts = listOf(PartRead(14, false, null), PartRead(12, true, null)), isAiming = false), actions) {} }
        compose.onNodeWithText("26 lines read").assertIsDisplayed()
        shoot("parts")
        compose.onNodeWithText("Check it").performClick()
        compose.onNodeWithText("Add another photo").performClick()
        compose.onNodeWithText("Retake the last photo").performClick()
        assertEquals(listOf("check", "add photo", "retake"), done)
    }

    @Test fun `it says when taking it again starts from nothing`() {
        show { ReceiptParts(ReceiptState(parts = listOf(PartRead(26, true, null)), isAiming = false, retakesAll = true), actions) {} }
        compose.onNodeWithText("Start again").performClick()
        assertEquals(listOf("retake"), done)
    }

    @Test @Config(qualifiers = "w320dp-h640dp-320dpi")
    fun `without the total another photo comes first`() {
        show(fontScale = 1.6f) { ReceiptParts(ReceiptState(parts = listOf(PartRead(1, false, null)), isAiming = false), actions) {} }
        compose.onNodeWithText("1 line read").assertIsDisplayed()
        shoot("parts_large_text")
    }

    @Test fun `overcharges come first and in full`() {
        report(check())
        compose.onNodeWithText("Charged £1.29 more").assertIsDisplayed()
        compose.onNodeWithText("Charged £2.50, shelf said £2.00").assertIsDisplayed()
        compose.onNodeWithText("Charged £3.80 for 2, shelf said £3.50").assertIsDisplayed()
        compose.onNodeWithText("On the receipt it is \u201cBNLS CHKN THGH\u201d.", substring = true).assertIsDisplayed()
        shoot("report")
        scrollTo("It was £3.75 last time.")
        scrollTo("In your trolley but not on the receipt")
        scrollTo("Everything that was read")
        shoot("report_lower")
        compose.onNodeWithText("Use these prices").performClick()
        assertEquals(listOf("use"), done)
    }

    @Test fun `report in the dark`() {
        report(check(), dark = true)
        compose.onNodeWithText("Charged £1.29 more").assertIsDisplayed()
        shoot("report_dark")
    }

    @Test @Config(qualifiers = "w320dp-h640dp-320dpi")
    fun `report in large text`() {
        report(check(), fontScale = 1.6f)
        compose.onNodeWithText("Charged £1.29 more").assertIsDisplayed()
        shoot("report_large_text")
        scrollTo("Charged £3.80 for 2")
        shoot("report_large_text_lower")
    }

    @Test fun `all well claims no more than what matched`() {
        report(check(lines = lines.take(1) + line("BREAD", 120), total = 265, list = listOf(item("Whole milk", 145), item("Bread", 120))))
        compose.onNodeWithText("2 prices match").assertIsDisplayed()
        shoot("all_well")
    }

    @Test fun `lines that do not add up are mentioned before anything else`() {
        report(check(total = 2500))
        compose.onNodeWithText("A line may have been misread or missed.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("shelf said", substring = true).assertDoesNotExist()
        shoot("mismatch")
    }

    @Test fun `an empty trolley still shows the receipt`() {
        report(check(list = emptyList(), total = null))
        compose.onNodeWithText("Nothing to compare").assertIsDisplayed()
        compose.onNodeWithText("On the receipt but not on your list").assertDoesNotExist()
        shoot("empty_trolley")
        compose.onNodeWithText("Add another photo").performClick()
        assertEquals(listOf("add photo"), done)
    }

    @Test fun `any line can be corrected`() {
        report(check(), ReceiptState(removed = RemovedLine(2, line("CARRIER BAG", 30))))
        scrollTo("Everything that was read")
        scrollTo("DISHWASHER TABLETS")
        compose.onAllNodesWithText("DISHWASHER TABLETS").onFirst().assertIsDisplayed()
        scrollTo("Put it back")
        compose.onNodeWithText("Put it back").performClick()
        assertEquals(listOf("put back"), done)
    }

    @Test fun `correcting a line`() {
        report(check(), ReceiptState(edit = LineEdit(2, "GREEK YOGURT", 2, "3.80")))
        compose.onNodeWithText("Price for all 2").assertIsDisplayed()
        shoot("edit_line")
        compose.onNode(hasText("3.80")).performTextReplacement("3.50")
        compose.onNodeWithText("Save the price").performClick()
        compose.onNodeWithText("Take this line out").performClick()
        assertTrue(done.toString(), done.containsAll(listOf("price 3.50", "save line", "remove")))
    }

    @Test fun `the prices need not be kept to finish the trip`() {
        var state by mutableStateOf(ReceiptState())
        show { ReceiptReport(state, check(), actions) {} }
        compose.onNodeWithText("6 prices to keep for next time, as charged on the receipt.").assertIsDisplayed()
        compose.onNodeWithText("Don’t keep them").performClick()
        state = ReceiptState(savedPrices = 0)
        compose.onNodeWithText("No prices kept. 2 things left on your list.").assertIsDisplayed()
        compose.onNodeWithText("Finish and clear the list").performClick()
        assertEquals(listOf("skip", "finish false"), done)
    }

    @Test fun `a camera that does not open says what helps`() {
        aim(ReceiptState(), hasFailed = true)
        compose.onNodeWithText("Close other apps that use it. Then leave this page and open it again.").assertIsDisplayed()
        compose.onNodeWithText("Take photo").assertIsNotEnabled()
    }

    @Test fun `prices that could not be kept are said`() {
        report(check(), ReceiptState(isNotSaved = true))
        compose.onNodeWithText("That was not saved").assertIsDisplayed()
        compose.onNodeWithText("OK").performClick()
        assertEquals(listOf("not saved"), done)
    }

    @Test fun `after keeping the prices the trip can be finished`() {
        report(check(), ReceiptState(savedPrices = 6))
        compose.onNodeWithText("6 prices kept. 2 things left on your list.").assertIsDisplayed()
        shoot("finish")
        compose.onNodeWithText("Finish, keep 2 for next time").performClick()
        compose.onNodeWithText("Finish and clear the list").performClick()
        assertEquals(listOf("finish true", "finish false"), done)
    }
}
