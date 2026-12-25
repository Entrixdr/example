package app.aisle.ui.check

import android.Manifest
import android.app.Application
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.core.diet.DietProfile
import app.aisle.core.quality.RankBy
import app.aisle.ui.check.Samples.bare
import app.aisle.ui.check.Samples.chocolateBiscuits
import app.aisle.ui.check.Samples.item
import app.aisle.ui.check.Samples.label
import app.aisle.ui.check.Samples.oatBiscuits
import app.aisle.ui.check.Samples.porridge
import app.aisle.ui.check.Samples.rated
import app.aisle.ui.check.Samples.result
import app.aisle.ui.check.Samples.sweets
import app.aisle.ui.list.BetweenBars
import app.aisle.ui.list.ON_ITS_SIDE
import app.aisle.ui.list.PHONE
import app.aisle.ui.theme.AisleTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = PHONE, application = Application::class)
class CheckContentTest {
    @get:Rule val compose = createComposeRule()

    private val camera = FakeCamera()
    private val heard = mutableListOf<String>()
    private var state by mutableStateOf(CheckState())
    private var typed by mutableStateOf(TypedBarcode())

    private val actions = CheckActions(
        see = { heard += "see ${it.joinToString()}"; true },
        openTyping = { heard += "type" },
        type = { typed = TypedBarcode(it) },
        lookUpTyped = { heard += "look up ${typed.digits}" },
        tryAgain = { heard += "again" },
        scanAnother = { heard += "scan" },
        photographLabel = { heard += "photograph" },
        readLabel = { heard += "read" },
        addToTrolley = { heard += "trolley" },
        addToList = { heard += "list" },
        openNaming = { heard += "name" },
        rename = { heard += "name $it" },
        openSwap = { heard += "swap $it" },
        openCompare = { heard += "compare" },
        sortBy = { heard += "sort $it" },
        openProduct = { heard += "open $it" },
        remove = { heard += "remove $it" },
        clear = { heard += "clear" },
        undo = { heard += "undo" },
        back = { heard += "back" },
        openDiet = { heard += "diet" },
        openList = { heard += "to list" },
    )

    @Before
    fun allowCamera() = shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(Manifest.permission.CAMERA)

    private fun show(state: CheckState, modifier: Modifier = Modifier, fontScale: Float = 1f) {
        this.state = state
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AisleTheme(dark = false) { CheckContent(this.state, typed, camera, actions, modifier) }
            }
        }
    }

    private fun show(view: CheckView, notice: CheckNotice? = null) = show(CheckState(view, notice = notice))

    private fun tap(text: String) = compose.onNode(hasText(text) and hasClickAction()).performClick()
    private fun tapBelow(text: String) = compose.onNode(hasText(text) and hasClickAction()).performScrollTo().performClick()
    private fun top(text: String) = compose.onNodeWithText(text).getUnclippedBoundsInRoot().top

    /** What is on screen, also what has to be scrolled to. */
    private fun allText(): String = compose.onAllNodes(SemanticsMatcher("any") { true }, useUnmergedTree = true).fetchSemanticsNodes().joinToString("\n") { node ->
        (node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()).joinToString()
    }

    private fun assertEverythingIsBigEnoughToHit() {
        val targets = compose.onAllNodes(hasClickAction())
        for (i in targets.fetchSemanticsNodes().indices) targets[i].assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
    }

    @Test
    fun `the camera reads barcodes, and stops while one is being typed`() {
        show(CheckView.Scan(checked = 0))
        compose.onNodeWithText("Hold the barcode in the frame").assertIsDisplayed()
        compose.runOnIdle { camera.see("123") }
        assertEquals(listOf("see 123"), heard)
        tap("Type the barcode")
        state = CheckState(CheckView.Scan(checked = 0, isTyping = true))
        compose.runOnIdle { assertFalse(camera.isReading) }
    }

    @Test
    fun `comparing is offered from two products on`() {
        show(CheckView.Scan(checked = 1))
        assertEquals(0, compose.onAllNodesWithText("Compare", substring = true).fetchSemanticsNodes().size)
        state = CheckState(CheckView.Scan(checked = 2))
        tap("Compare 2")
        assertEquals(listOf("compare"), heard)
        assertEverythingIsBigEnoughToHit()
    }

    @Test
    fun `the torch says whether it is on`() {
        show(CheckView.Scan(0))
        compose.onNodeWithContentDescription("Torch").assertIsOff().performClick()
        compose.onNodeWithContentDescription("Torch").assertIsOn()
        compose.onNode(hasContentDescription("Torch") and hasStateDescription("on")).assertIsDisplayed()
    }

    @Test
    fun `a camera that does not open leaves typing`() {
        camera.hasFailed = true
        show(CheckView.Scan(0))
        compose.onNodeWithText("The camera could not be opened. You can type the barcode.").assertIsDisplayed()
    }

    @Test
    fun `a camera that does not open does not ask for a picture of the label`() {
        camera.hasFailed = true
        show(CheckView.Label(null))
        compose.onNodeWithText("The camera could not be opened. Read the ingredients on the packet yourself.").assertIsDisplayed()
        compose.onNodeWithText("Get the whole list in", substring = true).assertDoesNotExist()
    }

    @Test
    fun `a barcode can be typed, and a wrong one is explained`() {
        show(CheckView.Scan(0, isTyping = true))
        compose.onNodeWithText("Check this product").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("5000168198491")
        compose.onNode(hasSetTextAction()).performImeAction()
        assertEquals(listOf("look up 5000168198491"), heard)
        typed = TypedBarcode("5000168198492", "One of the digits must be wrong. Compare them with the packet.")
        compose.onNodeWithText("One of the digits must be wrong. Compare them with the packet.").assertIsDisplayed()
        tap("No barcode: photograph the ingredients")
        assertEquals("photograph", heard.last())
    }

    @Test
    fun `the diet result comes first, then how healthy, then how artificial, then swaps`() {
        show(result(chocolateBiscuits, swaps = listOf(oatBiscuits)))
        val order = listOf("Milk chocolate digestives", "Contains milk", "Aisle can miss things. The label on the packet is what counts.", "How healthy", "How artificial", "Swaps", "Add to list")
        val tops = order.map { text -> compose.onAllNodesWithText(text)[0].getUnclippedBoundsInRoot().top }
        assertEquals(tops.sorted(), tops)
        compose.onNodeWithText("Contains milk").assertIsDisplayed()
        compose.onNodeWithText("May contain nuts").assertIsDisplayed()
        compose.onNodeWithText("Nothing found about eggs").assertIsDisplayed()
        assertEverythingIsBigEnoughToHit()
    }

    @Test
    fun `no result ever claims that something is safe`() {
        show(result(porridge))
        for (next in listOf(result(porridge), result(chocolateBiscuits, swaps = listOf(oatBiscuits)), result(label), result(bare), result(sweets, profile = null))) {
            state = next
            val text = compose.runOnIdle { }.let { allText() }.lowercase()
            for (claim in listOf("safe", "ok to eat", "free from", "suitable for you", "✓")) assertFalse("$claim in: $text", claim in text)
        }
    }

    @Test
    fun `nothing found says to check the label`() {
        show(result(porridge))
        compose.onNodeWithText("Nothing found, check the label").assertIsDisplayed()
        compose.onNodeWithText("Aisle can miss things. The label on the packet is what counts.").assertIsDisplayed()
    }

    @Test
    fun `without a diet there is a way to set one up and no result`() {
        show(result(chocolateBiscuits, profile = null))
        assertFalse("Contains" in allText())
        tap("Set up allergens and diet")
        assertEquals(listOf("diet"), heard)
    }

    @Test
    fun `a rating reads as one heading with its scale`() {
        show(result(sweets, profile = null))
        compose.onNode(isHeading() and hasText("How healthy") and hasText("E, worst") and hasContentDescription("on a scale from A, best, to E, worst")).assertExists()
        compose.onNode(isHeading() and hasText("How artificial") and hasText("Highly processed")).assertExists()
        compose.onNode(hasText("High in sugar, 89 g per 100 g") and hasContentDescription("Against it:")).assertExists()
    }

    @Test
    fun `artificial additives are named first and the others open on a tap`() {
        show(result(sweets, profile = null))
        compose.onNodeWithText("Allura Red (E129), artificial colour").assertExists()
        assertFalse("Citric acid" in allText())
        val others = compose.onNode(hasText("other additives", substring = true) and hasClickAction())
        others.performScrollTo().performClick()
        compose.onNodeWithText("Citric acid (E330), sharpens taste").assertExists()
        assertTrue(top("Allura Red (E129), artificial colour") < top("Citric acid (E330), sharpens taste"))
    }

    @Test
    fun `the ratings are explained on request`() {
        show(result(sweets))
        tapBelow("What does this mean?")
        compose.onNodeWithText("It does not mean that it is harmful.", substring = true).assertExists()
        compose.onNodeWithText("These are two separate ratings.", substring = true).assertExists()
    }

    @Test
    fun `a product with little data says what is missing and offers the camera`() {
        show(result(bare))
        compose.onNodeWithText("Can’t tell").assertIsDisplayed()
        assertEquals(2, compose.onAllNodesWithText("Can’t rate").fetchSemanticsNodes().size)
        compose.onNodeWithText("No nutrition score for this product.").assertExists()
        tap("Photograph the ingredients")
        assertEquals(listOf("photograph"), heard)
    }

    @Test
    fun `without a result the camera comes first and the trolley second, as when something was found`() {
        show(result(bare))
        compose.onNode(hasText("Photograph the ingredients") and hasClickAction()).assertIsDisplayed()
        // At the bottom, under the thumb.
        assertTrue(top("How healthy") < top("Photograph the ingredients") && top("Photograph the ingredients") < top("Add to trolley"))
        for (button in listOf("Add to trolley", "Scan next")) tap(button)
        assertEquals(listOf("trolley", "scan"), heard)
        state = result(label.copy(ingredientsText = "Pork, water"))
        assertEquals(1, compose.onAllNodesWithText("Take another photo").fetchSemanticsNodes().size)
    }

    @Test
    @Config(qualifiers = "w640dp-h320dp-land-xhdpi")
    fun `on a small phone on its side the buttons leave the result in view`() {
        show(result(bare, listed = item("Wheaten bread")))
        assertTrue(compose.onNodeWithText("Can’t tell").getUnclippedBoundsInRoot().bottom < top("On your list"))
        for (button in listOf("Photograph the ingredients", "Scan next", "Add to trolley")) tap(button)
        assertEquals(listOf("photograph", "scan", "trolley"), heard)
        assertEverythingIsBigEnoughToHit()
    }

    @Test
    fun `what could not be checked can be photographed, also beside something that was found`() {
        show(result(bare.copy(tracesTags = setOf("en:milk"))))
        compose.onNodeWithText("May contain milk").assertIsDisplayed()
        compose.onNodeWithText("Can’t tell about eggs or nuts", substring = true).assertExists()
        tapBelow("Photograph the ingredients")
        assertEquals(listOf("photograph"), heard)
        state = result(chocolateBiscuits)
        assertEquals(0, compose.onAllNodesWithText("Photograph the ingredients").fetchSemanticsNodes().size)
    }

    @Test
    fun `swaps say that this shop may not have them, and open`() {
        show(result(chocolateBiscuits, swaps = listOf(oatBiscuits)))
        compose.onNodeWithText("Similar products. This shop may not sell them.").assertExists()
        compose.onNode(hasText("Oaty biscuits") and hasText("Nothing found, check the label. Not checked for peanuts") and hasText("How healthy: C, middling") and hasText("How artificial: Processed", substring = true))
            .performScrollTo().performClick()
        assertEquals(listOf("swap ${oatBiscuits.barcode}"), heard)
        state = result(chocolateBiscuits, swaps = emptyList())
        compose.onNodeWithText("Nothing similar on your phone does better.").assertExists()
        state = result(porridge)
        assertEquals(0, compose.onAllNodesWithText("Swaps").fetchSemanticsNodes().size)
    }

    @Test
    fun `it can be added to the trolley or the list, and says when it is there`() {
        show(result(oatBiscuits))
        tap("Add to trolley")
        tapBelow("Add to list")
        assertEquals(listOf("trolley", "list"), heard)
        state = result(oatBiscuits, listed = item("Oaty biscuits"))
        compose.onNodeWithText("On your list").assertIsDisplayed()
        state = result(oatBiscuits, listed = item("Oaty biscuits", quantity = 2, picked = true))
        compose.onNodeWithText("In the trolley: 2").assertIsDisplayed()
        tap("Add one more")
        assertEquals("trolley", heard.last())
        assertEquals(0, compose.onAllNodesWithText("Add to list").fetchSemanticsNodes().size)
    }

    @Test
    fun `the full ingredients and their source are at the end`() {
        show(result(oatBiscuits, others = 2))
        tapBelow("Full ingredients")
        compose.onNodeWithText("Wholegrain oats (81%), sugar", substring = true).assertExists()
        compose.onNodeWithText("Product data from Open Food Facts, as it was on 25 December 2026", substring = true).assertExists()
        tapBelow("Compare with 2 others you checked")
        assertEquals(listOf("compare"), heard)
    }

    @Test
    fun `a photographed label is marked and shows what was read`() {
        show(result(label))
        compose.onNodeWithText("Label without a name").assertIsDisplayed()
        compose.onNodeWithText("Read from your photo").assertIsDisplayed()
        compose.onNodeWithText("Pork (72%), water, rusk (WHEAT flour, salt)", substring = true).assertExists()
        tapBelow("Give it a name")
        assertEquals(listOf("name"), heard)
        state = result(label, naming = Naming.ADD_TO_TROLLEY)
        compose.onNode(hasSetTextAction()).performTextInput("Pork sausages")
        compose.onNode(hasSetTextAction()).performImeAction()
        assertEquals("name Pork sausages", heard.last())
    }

    @Test
    fun `without a result there is a way forward`() {
        show(CheckView.NoResult("5000168198491", Trouble.NO_SIGNAL))
        compose.onNode(isHeading() and hasText("No signal")).assertIsDisplayed()
        tap("Photograph the ingredients")
        tap("Try again")
        tap("Scan next")
        assertEquals(listOf("photograph", "again", "scan"), heard)
        for ((why, words) in mapOf(
            Trouble.NOT_LISTED to "Open Food Facts has nothing under 5000168198491.",
            Trouble.PACKED_IN_SHOP to "This was packed in the shop, so its barcode means nothing elsewhere.",
            Trouble.BUSY to "Wait a minute and try again",
            Trouble.SERVER to "not on your phone",
            Trouble.PHONE_FULL to "Make some space on your phone",
        )) {
            state = CheckState(CheckView.NoResult("5000168198491", why))
            compose.onNodeWithText(words, substring = true).assertIsDisplayed()
        }
        assertEverythingIsBigEnoughToHit()
    }

    @Test
    fun `without room for the product list it says how much is needed, not only that there is no signal`() {
        show(CheckView.NoResult("5000168198491", Trouble.NO_ROOM))
        compose.onNode(isHeading() and hasText("Not enough space")).assertIsDisplayed()
        compose.onNodeWithText("Aisle needs about 60 MB of free space", substring = true).assertIsDisplayed()
        tap("Photograph the ingredients")
        tap("Try again")
        assertEquals(listOf("photograph", "again"), heard)
    }

    @Test
    fun `a full phone offers another try and no photo, which could not be kept either`() {
        show(CheckView.NoResult("5000168198491", Trouble.PHONE_FULL))
        assertEquals(0, compose.onAllNodesWithText("Photograph", substring = true).fetchSemanticsNodes().size)
        tap("Try again")
        tap("Scan next")
        assertEquals(listOf("again", "scan"), heard)
    }

    @Test
    fun `the label camera guides, reads and says what went wrong`() {
        show(CheckView.Label(productName = null))
        compose.onNodeWithText("Fill the frame with the ingredients list").assertIsDisplayed()
        tap("Read the label")
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf("read", "back"), heard)
        state = CheckState(CheckView.Label(null, isReading = true))
        compose.onNodeWithText("Reading the label").assertIsNotEnabled()
        compose.onNode(turningCircle).assertIsDisplayed()
        state = CheckState(CheckView.Label("Digestives"))
        compose.onNode(turningCircle).assertDoesNotExist()
        compose.onNodeWithText("Ingredients of Digestives").assertIsDisplayed()
        state = CheckState(CheckView.Label("Digestives", problem = LabelProblem.NO_LIST))
        compose.onNodeWithText("No ingredients list found.", substring = true).assertIsDisplayed()
    }

    private val turningCircle = hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)

    private fun comparison(by: RankBy = RankBy.HEALTHIEST) = CheckView.Compare(
        by, listOf(ComparedProduct(1, rated(porridge))), listOf(ComparedProduct(2, rated(bare))),
        listOf(ComparedProduct(3, rated(sweets.copy(tracesTags = setOf("en:milk"))))), listOf(ComparedProduct(4, rated(chocolateBiscuits))),
    )

    @Test
    fun `the compare list reads as sentences, with conflicts under their own heading`() {
        show(comparison())
        compose.onNode(
            hasText("Porridge oats") and hasText("Nothing found, check the label. Not checked for peanuts") and hasText("How healthy: A, best") and hasText("How artificial: Not processed") and hasClickAction(),
        ).performClick()
        compose.onNode(hasText("Wheaten bread") and hasText("How healthy: Can’t rate") and hasText("Can’t tell")).assertExists()
        assertTrue(top("Porridge oats") < top("Could not be checked for your diet"))
        assertTrue(top("Could not be checked for your diet") < top("Wheaten bread"))
        assertTrue(top("Wheaten bread") < top("May not suit your diet"))
        assertTrue(top("May not suit your diet") < top("Does not suit your diet"))
        assertTrue(top("Does not suit your diet") < compose.onNode(hasText("Milk chocolate digestives")).getUnclippedBoundsInRoot().top)
        compose.onNodeWithContentDescription("Remove Wheaten bread").performClick()
        compose.onNode(hasText("Healthiest") and hasClickAction()).assertIsSelected()
        tap("Least artificial")
        assertEquals(listOf("open 1", "remove 2", "sort LEAST_ARTIFICIAL"), heard)
        assertEverythingIsBigEnoughToHit()
    }

    /** Nothing of it is cut off by what lies around it. */
    private fun assertWhole(what: SemanticsMatcher, useUnmergedTree: Boolean = false) =
        compose.onNode(what, useUnmergedTree).run { assertEquals(getUnclippedBoundsInRoot(), getBoundsInRoot()) }

    @Test
    @Config(qualifiers = ON_ITS_SIDE)
    fun `on its side the comparison shows a whole product between the bars, also under a heading`() {
        show(CheckState(comparison()), BetweenBars)
        assertWhole(hasText("Porridge oats") and hasClickAction())
        for (button in listOf("Healthiest", "Least artificial", "Scan next")) assertWhole(hasText(button) and hasClickAction())
        assertEverythingIsBigEnoughToHit()
        state = CheckState(comparison().copy(suitable = emptyList()))
        assertWhole(hasText("Wheaten bread") and hasClickAction())
        tap("Least artificial")
        tap("Scan next")
        assertEquals(listOf("sort LEAST_ARTIFICIAL", "scan"), heard)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = ON_ITS_SIDE)
    fun `the largest letters do not break the words of the sorting on its side`() {
        show(CheckState(comparison()), BetweenBars, fontScale = 2f)
        for ((words, lines) in listOf("Healthiest" to 1, "Least artificial" to 2)) {
            val found = mutableListOf<TextLayoutResult>()
            assertTrue(compose.onNodeWithText(words, useUnmergedTree = true).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(found))
            assertEquals(words, lines, found.single().lineCount)
            assertFalse(words, found.single().didOverflowHeight)
        }
    }

    /** 360 by 640, less the status bar and the buttons at the side, which Android does not count in before 15. */
    @Test
    @Config(qualifiers = "w592dp-h336dp-land-xhdpi")
    fun `on a small phone on its side the comparison shows a whole product`() {
        show(CheckState(comparison()), Modifier.padding(bottom = 80.dp))
        assertWhole(hasText("Porridge oats") and hasClickAction())
        for (button in listOf("Healthiest", "Least artificial", "Scan next")) assertWhole(hasText(button) and hasClickAction())
    }

    @Test
    @Config(qualifiers = "w592dp-h336dp-land-xhdpi")
    fun `on a small phone on its side with its own buttons the headline of the result stays in view`() {
        show(result(bare, listed = item("Wheaten bread")), Modifier.padding(bottom = 80.dp))
        assertWhole(hasText("Can’t tell"), useUnmergedTree = true)
    }

    @Test
    fun `an emptied compare list leads back to the camera without saying that nothing was checked`() {
        show(CheckView.Compare(RankBy.HEALTHIEST, emptyList(), emptyList(), emptyList(), emptyList()))
        compose.onNodeWithText("Nothing to compare").assertIsDisplayed()
        tap("Scan a product")
        assertEquals(listOf("scan"), heard)
    }

    @Test
    fun `what was added can be undone, and a missing shop leads to the list`() {
        show(result(oatBiscuits).copy(notice = CheckNotice.Added("In the trolley", UndoAdd.Remove(1))))
        compose.onNodeWithText("In the trolley").assertIsDisplayed()
        tap("Undo")
        assertEquals(listOf("undo"), heard)
        state = result(oatBiscuits).copy(notice = CheckNotice.NoShop)
        tap("Open list")
        assertEquals("to list", heard.last())
    }
}
