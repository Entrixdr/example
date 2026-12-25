package app.aisle.ui.shelves

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.data.FailReason
import app.aisle.ui.list.LargeText
import app.aisle.ui.list.LargeTextRule
import app.aisle.ui.list.PHONE
import app.aisle.ui.list.SMALL_PHONE
import app.aisle.ui.shelf.CameraControls
import app.aisle.ui.theme.AisleTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = PHONE, application = Application::class)
class ShelvesContentTest {
    @get:Rule(order = 0) val largeText = LargeTextRule()
    @get:Rule(order = 1) val compose = createComposeRule()

    private val taps = Taps()
    private var state by mutableStateOf(Walk.halfway)

    private fun show(first: ShelvesState, camera: CameraControls? = CameraControls(false, {}, { taps.done += "photo" })) {
        state = first
        compose.setContent {
            AisleTheme(dark = false) {
                Surface(color = MaterialTheme.colorScheme.background) { ShelvesContent(state, taps, taps, camera, { taps.done += "back" }) { Box {} } }
            }
        }
    }

    private fun tap(text: String) = compose.onNode(hasText(text) and hasClickAction()).performClick()
    private fun scrollTo(text: String) = compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text, substring = true))

    @Test fun `without a shop it asks for its name`() {
        show(ShelvesState(ShelvesPage.WHICH_SHOP))
        compose.onNodeWithText("Which shop is it?").assertIsDisplayed()
        compose.onNodeWithText("Go on").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("Corner Shop")
        tap("Go on")
        assertEquals(listOf("shop Corner Shop"), taps.done)
    }

    @Test fun `it starts with the aisle`() {
        show(Walk.start.copy(page = ShelvesPage.WHICH_AISLE, aisle = Walk.start.aisle.copy(aisle = null, next = "Aisle 6")))
        compose.onNodeWithText("Which aisle are you in?").assertIsDisplayed()
        tap("Freezers")
        tap("Add Aisle 6")
        compose.onNode(hasSetTextAction()).performTextInput("Bakery")
        tap("I am in Bakery")
        tap("Leave it out")
        assertEquals(listOf("to Freezers", "to Aisle 6", "to Bakery", "leave out"), taps.done)
    }

    @Test fun `the number is with the aisle, and both ways on are one tap`() {
        show(Walk.halfway)
        compose.onNodeWithContentDescription("14 added in Aisle 4").assertIsDisplayed()
        compose.onNodeWithContentDescription("You are in Aisle 4. Change the aisle").performClick()
        tap("Next: Aisle 5")
        tap("Type a product")
        compose.onNodeWithContentDescription("Take a photo").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf("aisles", "to Aisle 5", "open Type(added=null)", "photo", "back"), taps.done)
    }

    @Test fun `each product can be taken back and put right`() {
        show(Walk.halfway)
        compose.onNodeWithContentDescription("Take back Cornflour").performClick()
        compose.onNodeWithText("Cornflour").performClick()
        scrollTo("Bicrbonte")
        tap("Put back")
        assertEquals(listOf("take back product cornflour 2", "open ChangeName(itemKey=cornflour, aisleId=2, name=Cornflour)", "put back Bicrbonte of Sda"), taps.done)
    }

    @Test fun `what was seen in two aisles that turn out to be one is there once`() {
        val barcode = ShelfWalk.Unnamed("4006381333931", aisleId = 2, atMillis = 1)
        val misread = ShelfWalk.TakenBack("bicrbonte", "Bicrbonte", aisleId = 2, atMillis = 1)
        val walk = ShelfWalk(sinceMillis = 0, unnamed = listOf(barcode, barcode.copy(aisleId = 1)), takenBack = listOf(misread, misread.copy(aisleId = 1)))
            .moved(from = 1, to = 2, sinceMillis = 0)
        show(Walk.halfway.copy(finds = ShelvesNow(walk, emptyList(), Walk.halfway.aisle, unsureSince = null).finds(emptyMap())))
        for (name in listOf("Unknown barcode", "Bicrbonte")) compose.onNodeWithText(name, useUnmergedTree = true).assertIsDisplayed()
    }

    @Test fun `what was known already says so and cannot be taken back here`() {
        show(Walk.halfway)
        scrollTo("Golden Caster Sugar")
        compose.onNodeWithText("Aisle 4, known already", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Take back Golden Caster Sugar").assertDoesNotExist()
    }

    @Test fun `an unknown barcode can be looked up or named`() {
        show(Walk.halfway)
        compose.onNodeWithText("Unknown barcode").assertIsDisplayed()
        tap("Look it up")
        tap("Type its name")
        assertEquals(listOf("look up 4006381333931", "open NameBarcode(digits=4006381333931)"), taps.done)
    }

    @Test fun `a lookup says what came of it`() {
        show(Walk.lookUps)
        compose.onNodeWithText("Looking it up").assertIsNotEnabled()
        compose.onNodeWithText("The product list does not have it.").assertExists()
        for ((reason, words) in listOf(
            FailReason.OFFLINE to "There is no signal", FailReason.BUSY to "Wait a minute", FailReason.SERVER to "is not answering", FailReason.NO_ROOM to "not enough space",
        )) {
            compose.runOnIdle { state = Walk.halfway.copy(finds = listOf(Walk.barcode("5099874124207", LookUp(failure = reason)))) }
            compose.onNodeWithText(words, substring = true).assertIsDisplayed()
        }
    }

    @Test fun `it asks whether the user has walked on, above everything that waits for it`() {
        show(Walk.walkedOn)
        compose.onNodeWithText("Are you in Aisle 5 now?").assertIsDisplayed()
        tap("Yes, Aisle 5")
        tap("No, still Aisle 4")
        assertEquals(listOf("moved on", "still here"), taps.done)
        compose.onNodeWithText("Next: Aisle 5").assertDoesNotExist()
        compose.onNodeWithText("Digestive Biscuits").assertIsDisplayed()
    }

    @Test fun `a question comes into view for someone who scrolled down, and a new product does not`() {
        show(Walk.halfway)
        scrollTo("Tomato Puree")
        compose.runOnIdle { state = state.copy(finds = listOf(Walk.product("Dried Yeast")) + state.finds, addedHere = 15) }
        compose.onNodeWithText("Tomato Puree").assertIsDisplayed()
        compose.runOnIdle { state = Walk.walkedOn }
        compose.onNodeWithText("Are you in Aisle 5 now?").assertIsDisplayed()
    }

    @Test fun `a new product shows at the top`() {
        show(Walk.halfway)
        compose.runOnIdle { state = state.copy(finds = listOf(Walk.product("Dried Yeast")) + state.finds, addedHere = 15) }
        compose.onNodeWithText("Dried Yeast").assertIsDisplayed()
        compose.onNodeWithContentDescription("15 added in Aisle 4").assertIsDisplayed()
    }

    @Test fun `what was added in the wrong aisle can be moved`() {
        show(Walk.halfway.copy(together = Together(3, "Aisle 3", "Aisle 4")))
        compose.onNodeWithText("Are the last 3 products in Aisle 4 too?").assertIsDisplayed()
        tap("Yes, move them")
        tap("No")
        assertEquals(listOf("together true", "together false"), taps.done)
    }

    @Test fun `without an aisle there is none to go on from`() {
        show(Walk.withoutAisle)
        compose.onNodeWithContentDescription("1 added without an aisle").assertIsDisplayed()
        compose.onNodeWithContentDescription("Which aisle?").assertIsDisplayed()
        compose.onNodeWithText("Next:", substring = true).assertDoesNotExist()
    }

    @Test fun `a full phone is explained and tried again`() {
        show(Walk.halfway.copy(isFull = true))
        compose.onNodeWithText("Nothing more can be saved").assertIsDisplayed()
        tap("Try again")
        compose.runOnIdle { state = Walk.halfway.copy(isNotSaved = true) }
        compose.onNodeWithText("That was not saved").assertIsDisplayed()
        tap("OK")
        assertEquals(listOf("try again", "not saved"), taps.done)
    }

    @Test fun `without the camera everything can be typed`() {
        show(Walk.start.copy(isTypingOnly = true), camera = null)
        compose.onNodeWithText("Type what stands here").assertIsDisplayed()
        tap("Type a product")
        tap("Use the camera")
        assertEquals(listOf("open Type(added=null)", "type only false"), taps.done)
    }

    @Test fun `typing goes on with the next product`() {
        show(Walk.halfway.copy(sheet = ShelvesSheet.Type()))
        compose.onNode(hasSetTextAction()).performTextInput("Cornflour")
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.runOnIdle { state = state.copy(sheet = ShelvesSheet.Type("Cornflour")) }
        compose.onNodeWithText("Cornflour is added in Aisle 4.").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextInput("Tea")
        compose.onNodeWithText("Done").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performTextReplacement("")
        compose.onNodeWithText("Add").assertIsNotEnabled()
        tap("Done")
        assertEquals(listOf("type Cornflour", "open null"), taps.done)
    }

    @Test fun `names are put right from what was read`() {
        val wrong = ShelvesSheet.ChangeName("bicrbonte of sda", 2, "Bicrbonte of Sda")
        show(Walk.halfway.copy(sheet = wrong))
        compose.onNode(hasSetTextAction()).performTextReplacement("Bicarbonate of soda")
        tap("Save")
        compose.runOnIdle { state = state.copy(sheet = ShelvesSheet.NameBarcode("4006381333931")) }
        compose.onNodeWithText("Barcode 4006381333931").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextReplacement("Oat biscuits")
        tap("Add")
        assertEquals(listOf("Bicrbonte of Sda is Bicarbonate of soda", "4006381333931 is Oat biscuits"), taps.done)
    }

    @Test fun `the camera says what helps`() {
        show(Walk.start)
        for ((hint, words) in listOf(
            ShelvesHint.MOVE_CLOSER to "Move closer", ShelvesHint.TRY_PHOTO to "Try a barcode or a photo", ShelvesHint.PHOTO_FAILED to "The photo did not work",
            ShelvesHint.NOTHING_IN_PHOTO to "Nothing could be read in the photo",
        )) {
            compose.runOnIdle { state = Walk.start.copy(hint = hint) }
            compose.onNodeWithText(words, substring = true).assertIsDisplayed()
        }
        compose.onNodeWithText("Point at the shelf labels").assertIsDisplayed()
    }

    @Test fun `a camera that does not open is explained`() {
        show(Walk.start, CameraControls(false, null, {}, hasFailed = true))
        compose.onNodeWithText("The camera did not open").assertIsDisplayed()
        compose.onNodeWithContentDescription("Take a photo").assertDoesNotExist()
        compose.onNodeWithText("Type a product").assertIsDisplayed()
    }

    /** The phone draws its clock in the colour that goes with the theme, which cannot be read on a dark or a pale picture. */
    private fun pictureStaysBelowTheClock() {
        val clock = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 63, 0, 0)).build()
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.WindowInsets(clock)) {
                AisleTheme(dark = false) { ShelvesContent(Walk.halfway, taps, taps, CameraControls(false, {}, {}), {}) { Box(Modifier.fillMaxSize().testTag("live")) } }
            }
        }
        assertEquals(24f, compose.onNodeWithTag("live").getUnclippedBoundsInRoot().top.value, 0.5f)
        assertEquals(32f, compose.onNodeWithContentDescription("Back").getUnclippedBoundsInRoot().top.value, 0.5f)
    }

    @Test fun `the clock is not on the live picture`() = pictureStaysBelowTheClock()

    @Test @Config(qualifiers = "w781dp-h411dp-land-420dpi")
    fun `the clock is not on the live picture of a turned phone`() = pictureStaysBelowTheClock()

    private fun everythingCanBeTapped() {
        val small = compose.onAllNodes(SemanticsMatcher("can be tapped") { it.config.contains(SemanticsActions.OnClick) }).fetchSemanticsNodes().filter {
            with(compose.density) { it.size.run { width < 47.5.dp.toPx() || height < 47.5.dp.toPx() } }
        }
        assertTrue("${small.map { it.config.getOrNull(SemanticsProperties.Text) ?: it.config.getOrNull(SemanticsProperties.ContentDescription) }}", small.isEmpty())
    }

    @Test fun `everything is large enough to tap`() {
        show(Walk.halfway)
        everythingCanBeTapped()
    }

    @LargeText @Config(qualifiers = SMALL_PHONE)
    @Test fun `with large letters on a small phone the ways on stay in reach`() {
        show(Walk.halfway)
        everythingCanBeTapped()
        for (text in listOf("Type a product", "Next: Aisle 5")) compose.onNodeWithText(text).assertIsDisplayed()
        compose.runOnIdle { state = Walk.walkedOn }
        for (text in listOf("Type a product", "Yes, Aisle 5", "No, still Aisle 4")) compose.onNodeWithText(text).assertIsDisplayed()
        compose.onNodeWithContentDescription("You are in Aisle 4. Change the aisle").assertIsDisplayed()
    }
}
