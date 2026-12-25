package app.aisle.ui.list

import android.app.Application
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.ui.list.Samples.ready
import app.aisle.ui.list.Samples.withPad
import app.aisle.ui.theme.AisleTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = PHONE, application = Application::class)
class ListContentTest {
    @get:Rule val compose = createComposeRule()

    private var state: ListState by mutableStateOf(ListState.Loading)
    private var draft by mutableStateOf("")
    private val heard = mutableListOf<String>()

    private fun show(state: ListState, modifier: Modifier = Modifier, fontScale: Float = 1f) {
        this.state = state
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AisleTheme(dark = false) { ListContent(this.state, draft, actions, modifier) }
            }
        }
    }

    private val actions = ListActions(
        addFirstShop = { heard += "first shop $it" },
        draft = { draft = it },
        add = { heard += "add" },
        addSuggestion = { heard += "suggestion $it" },
        tick = { heard += "tick $it" },
        putBack = { heard += "put back $it" },
        openPad = { heard += "pad $it" },
        changePad = { change ->
            val ready = state as ListState.Ready
            state = ready.copy(pad = ready.pad!!.copy(pad = change(ready.pad.pad)))
        },
        savePad = { heard += "save" },
        closePad = { heard += "skip" },
        toggleTrolley = { heard += "trolley" },
        open = { heard += "open $it" },
        saveItem = { id, name, quantity -> heard += "item $id $name $quantity" },
        deleteItem = { heard += "delete $it" },
        undoDelete = { heard += "undo" },
        addShop = { heard += "shop $it" },
        renameShop = { id, name -> heard += "rename $id $name" },
        deleteShop = { heard += "delete shop $it" },
        switchShop = { heard += "switch $it" },
        moveOn = { heard += "move on $it" },
        correctShop = { heard += "correct $it" },
        finishTrip = { heard += "finish $it" },
        checkReceipt = { heard += "receipt" },
        openSettings = { heard += "settings" },
    )

    private fun tap(text: String) = compose.onNode(hasText(text) and hasClickAction()).performClick()

    private fun assertHeard(vararg expected: String) = assertEquals(expected.toList(), heard)

    @Test
    fun `nothing shows until the list was read`() {
        show(ListState.Loading)
        compose.onNodeWithText("Which shop are you going to?").assertDoesNotExist()
    }

    @Test
    fun `the first start asks for the shop and nothing else`() {
        show(ListState.NoShop)
        compose.onNodeWithText("Start my list").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("Corner Shop")
        compose.onNodeWithText("Start my list").assertIsEnabled().performClick()
        assertHeard("first shop Corner Shop")
    }

    @Test
    fun `an empty list says what to do`() {
        show(ready(emptyList(), emptyList()))
        compose.onNodeWithText("Your list is empty").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).assertIsDisplayed()
        compose.onNodeWithText("In the trolley").assertDoesNotExist()
    }

    @Test
    fun `one tap on a row puts it in the trolley`() {
        show(ready())
        compose.onNodeWithText("Bananas").assertIsOff().assertHeightIsAtLeast(56.dp).performClick()
        assertHeard("tick 1")
    }

    @Test
    fun `the next row can be ticked while the price pad is open`() {
        show(ready().withPad(Samples.trolley.first()))
        tap("Bananas")
        assertHeard("tick 1")
    }

    @Test
    fun `a row reads as one sentence with everything that matters`() {
        show(ready())
        compose.onNodeWithContentDescription("2 Soda farls, £2.70, £1.35 each, last time’s price").assertExists()
        compose.onNodeWithContentDescription("2 Mince, £7.00, offer 2 for £7.00, £4.25 each").assertExists()
        compose.onNodeWithContentDescription("Oat milk, no price").assert(
            SemanticsMatcher("offers edit and delete") { node ->
                node.config.getOrNull(SemanticsActions.CustomActions)?.map { it.label } == listOf("Change name or quantity", "Delete")
            },
        )
    }

    @Test
    fun `the header says what is left, what it comes to and what is missing`() {
        show(ready())
        compose.onNode(hasText("To get") and hasText("7")).assertIsDisplayed()
        compose.onNode(hasText("In the trolley") and hasContentDescription("£16.65")).assertIsDisplayed()
        compose.onNode(hasText("At the till, about") and hasContentDescription("£32.45")).assertIsDisplayed()
        compose.onNodeWithText("3 have no price. £33.35 left of £50.00.").assertIsDisplayed()
    }

    @Test
    fun `going over the limit is said in words`() {
        show(ready(limit = 1_500))
        compose.onNodeWithText("£1.65 over your £15.00 limit").assertIsDisplayed()
        state = ready(limit = 3_000)
        compose.onNodeWithText("3 have no price. The whole list goes £2.45 over your £30.00 limit.").assertIsDisplayed()
    }

    @Test
    fun `without any price it does not say the till comes to nothing`() {
        show(ready(toGet = listOf(Samples.item(4, "Oat milk")), trolley = emptyList(), limit = null))
        compose.onNodeWithText("No prices yet", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("1 has no price.").assertIsDisplayed()
    }

    @Test
    fun `typing shows suggestions and adding takes one tap or the keyboard`() {
        show(ready().copy(suggestions = listOf("Milk", "Mince")))
        compose.onNodeWithText("Milk").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performClick().performTextInput("mi")
        tap("Milk")
        compose.onNode(hasSetTextAction()).performTextReplacement("milk, bread")
        tap("Add 2")
        compose.onNode(hasSetTextAction()).performImeAction()
        assertHeard("suggestion Milk", "add", "add")
    }

    @Test
    fun `a pasted list keeps its lines`() {
        show(ready())
        compose.onNode(hasSetTextAction()).performTextInput("milk\nbread\neggs")
        assertEquals("milk\nbread\neggs", draft)
        compose.onNodeWithText("Add 3").assertIsDisplayed()
    }

    @Test
    fun `the pad takes last time's price, a new one, an offer or nothing`() {
        show(ready().withPad(Samples.item(13, "Veda", 175, remembered = true, picked = true)))
        compose.onNodeWithText("last time’s price").assertIsDisplayed()
        tap("Still £1.75")
        tap("1")
        tap("9")
        tap("9")
        tap("Save £1.99")
        compose.onNodeWithContentDescription("Delete a digit").performClick()
        compose.onNodeWithText("Save £0.19").assertIsEnabled()
        tap("Offer")
        compose.onNodeWithText("Save price").assertIsNotEnabled()
        compose.onNodeWithContentDescription("One more").performClick()
        for (key in listOf("5", "0", "0")) tap(key)
        tap("Save 3 for £5.00")
        tap("Skip")
        tap("Put back")
        assertHeard("save", "save", "save", "skip", "put back 13")
    }

    /** Nothing of it is cut off by what lies around it. */
    private fun assertWhole(what: SemanticsMatcher) = compose.onNode(what).run { assertEquals(getUnclippedBoundsInRoot(), getBoundsInRoot()) }

    private val padKeys = (0..9).map { hasText("$it") } + hasText("Skip") + hasText("Put back") + hasContentDescription("Delete a digit")

    /** Between the status bar and the app's own bottom bar. */
    private fun assertPadIsInView(statusBar: Dp) {
        show(ready().withPad(Samples.item(13, "Veda", 175, remembered = true, picked = true)), Modifier.padding(top = statusBar, bottom = 80.dp))
        for (key in padKeys + hasText("Offer") + hasText("Still £1.75")) assertWhole(key and hasClickAction())
        for (key in listOf("7", "9", "0")) tap(key)
        assertWhole(hasContentDescription("£7.90"))
        tap("Offer")
        for (key in listOf("8", "0", "0")) tap(key)
        for (key in padKeys + hasText("One price") + hasText("Save 2 for £8.00") + hasContentDescription("One more")) assertWhole(key and hasClickAction())
        assertWhole(hasContentDescription("£8.00"))
        tap("Save 2 for £8.00")
        assertHeard("save")
    }

    @Test
    @Config(qualifiers = ON_ITS_SIDE)
    fun `on its side the whole price pad is in view, and a row of the list`() {
        assertPadIsInView(statusBar = 24.dp)
        assertWhole(hasText("Bananas") and hasClickAction())
        for (key in padKeys) compose.onNode(key and hasClickAction()).assertHeightIsAtLeast(48.dp)
    }

    /** 360 by 640, less the status bar and the buttons at the side, which Android does not count in before 15. */
    @Test
    @Config(qualifiers = "w592dp-h336dp-land-xhdpi")
    fun `on a small phone on its side the whole price pad is in view`() = assertPadIsInView(statusBar = 0.dp)

    @Test
    @Config(qualifiers = "w640dp-h320dp-land-xhdpi")
    fun `on the smallest phone on its side the whole price pad is in view`() = assertPadIsInView(statusBar = 24.dp)

    private fun assertLargeLettersFit(statusBar: Dp) {
        val bread = Samples.item(13, "Gluten free seeded sourdough bread", 1_175, quantity = 2, remembered = true, picked = true)
        show(ready().withPad(bread), Modifier.padding(top = statusBar, bottom = 80.dp), fontScale = 2f)
        compose.onNode(hasText("Put back") and hasClickAction()).assertHeightIsAtLeast(32.dp)
        for (button in listOf("Skip", "Still £11.75")) compose.onNode(hasText(button) and hasClickAction()).assertHeightIsAtLeast(56.dp)
        for (words in listOf("Put back", "Skip", "Still £11.75", "Offer")) assertUncut(words)
        tap("Offer")
        for (key in listOf("8", "0", "0")) tap(key)
        for (words in listOf("Put back", "Skip", "Save 2 for £8.00", "One price")) assertUncut(words)
    }

    /** All its lines are there, and none ends in the middle of a word. */
    private fun assertUncut(words: String) {
        val found = mutableListOf<TextLayoutResult>()
        assertTrue(compose.onNodeWithText(words, useUnmergedTree = true).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(found))
        val text = found.single()
        assertFalse("$words is cut off", text.didOverflowHeight)
        for (line in 0 until text.lineCount - 1) assertEquals(words, ' ', words[text.getLineEnd(line) - 1])
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w592dp-h336dp-land-xhdpi")
    fun `the largest letters leave the price pad whole on a small phone on its side`() = assertLargeLettersFit(statusBar = 0.dp)

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w640dp-h360dp-land-xhdpi")
    fun `the largest letters leave the price pad whole on a small phone on its side with a status bar`() = assertLargeLettersFit(statusBar = 24.dp)

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = ON_ITS_SIDE)
    fun `the largest letters leave the price pad whole on its side`() = assertLargeLettersFit(statusBar = 24.dp)

    @Test
    @Config(qualifiers = "w411dp-h400dp-420dpi")
    fun `in half a screen the price and Save stay in view while the keys scroll`() {
        show(ready().withPad(Samples.item(13, "Veda", 175, remembered = true, picked = true)), Modifier.padding(bottom = 80.dp))
        compose.onNode(hasText("0") and hasClickAction()).performScrollTo().assertIsDisplayed()
        for (key in listOf("9", "0")) compose.onNode(hasText(key) and hasClickAction()).performScrollTo().performClick()
        assertWhole(hasContentDescription("£0.90"))
        for (button in listOf("Save £0.90", "Skip")) assertWhole(hasText(button) and hasClickAction())
    }

    @Test
    fun `the trolley can be hidden, and its rows fix the price or go back`() {
        show(ready())
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Chicken thighs"))
        compose.onNodeWithText("Chicken thighs").performClick()
        compose.onNodeWithContentDescription("Put Chicken thighs back on the list").performClick()
        compose.onNodeWithText("In the trolley: 4").performClick()
        assertHeard("pad 10", "put back 10", "trolley")
        state = ready().copy(isTrolleyOpen = false)
        compose.onNodeWithText("Chicken thighs").assertDoesNotExist()
        compose.onNodeWithText("In the trolley: 4")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "hidden"))
    }

    @Test
    fun `when everything is ticked the main action is to finish`() {
        show(ready(toGet = emptyList()))
        compose.onNodeWithText("That’s everything").assertIsDisplayed()
        tap("Finish trip")
        assertHeard("open FinishTrip")
    }

    @Test
    fun `finishing asks once and offers the receipt first`() {
        show(ready().copy(sheet = ListSheet.FinishTrip))
        compose.onNodeWithText("4 things in the trolley, £16.65. 1 of them has no price.").assertIsDisplayed()
        tap("Check the receipt first")
        tap("Finish trip")
        compose.onNodeWithText("Keep these for next time").performClick()
        tap("Finish trip")
        assertHeard("receipt", "finish true", "finish false")
    }

    @Test
    fun `editing changes name and quantity, and deletes`() {
        show(ready().copy(sheet = ListSheet.EditItem(2)))
        compose.onNodeWithContentDescription("One more").performClick()
        compose.onNode(hasSetTextAction() and hasText("Soda farls")).performTextReplacement("Wheaten bread")
        tap("Save")
        tap("Delete")
        assertHeard("item 2 Wheaten bread 3", "delete 2")
    }

    @Test
    fun `a deleted item can be brought back`() {
        show(ready().copy(notice = Notice.Deleted(Samples.toGet[0])))
        compose.onNodeWithText("Bananas deleted").assertIsDisplayed()
        tap("Undo")
        compose.waitForIdle()
        assertHeard("undo")
    }

    @Test
    fun `it says so when something could not be saved`() {
        show(ready().copy(notice = Notice.NotSaved))
        compose.onNodeWithText("That was not saved. Your phone may be full.").assertIsDisplayed()
    }

    @Test
    fun `the menu leads to the receipt, settings and the end of the trip`() {
        show(ready())
        for (choice in listOf("Check receipt", "Settings", "Finish trip")) {
            compose.onNodeWithContentDescription("Menu").performClick()
            tap(choice)
        }
        assertHeard("receipt", "settings", "open FinishTrip")
    }

    @Test
    fun `with nothing ticked the menu says what the receipt check needs`() {
        show(ready(trolley = emptyList()))
        compose.onNodeWithContentDescription("Menu").performClick()
        compose.onNode(hasText("Check receipt") and hasText("Tick what you bought first")).assertIsNotEnabled().performClick()
        assertHeard()
    }

    @Test
    fun `the shop name opens the shops, which can be switched and changed`() {
        show(ready())
        compose.onNode(hasText("Corner Shop") and isHeading()).performClick()
        state = ready().copy(sheet = ListSheet.Shops)
        compose.onNode(hasText("Corner Shop") and hasClickAction() and !isHeading()).assertIsSelected()
        tap("Big Barn")
        compose.onNodeWithContentDescription("Change Big Barn").performClick()
        tap("Rename")
        tap("Add a shop")
        assertHeard("open Shops", "switch 2", "open RenameShop(id=2)", "open AddShop")
    }

    @Test
    fun `another shop in the middle of a trip gets one question with two answers and a way out`() {
        show(ready().copy(sheet = ListSheet.ChangeShop(2)))
        compose.onNodeWithText("Moving on to Big Barn?").assertIsDisplayed()
        tap("Yes, moving on")
        tap("No, I was at Big Barn all along")
        tap("Stay at Corner Shop")
        assertHeard("move on 2", "correct 2", "open null")
    }

    @Test
    fun `a new shop needs a name, and an old one can get another`() {
        show(ready().copy(sheet = ListSheet.AddShop))
        compose.onNodeWithText("Add and switch to it").assertIsNotEnabled()
        compose.onNode(hasSetTextAction() and hasText("Name of the shop")).performTextInput("Market")
        tap("Add and switch to it")
        state = ready().copy(sheet = ListSheet.RenameShop(2))
        compose.onNode(hasSetTextAction() and hasText("Big Barn")).performTextReplacement("Bigger Barn")
        tap("Rename")
        assertHeard("shop Market", "rename 2 Bigger Barn")
    }

    @Test
    fun `the only shop cannot be deleted`() {
        show(ready(shops = listOf(Samples.corner)).copy(sheet = ListSheet.Shops))
        compose.onNodeWithContentDescription("Change Corner Shop").performClick()
        compose.onNodeWithText("Rename").assertIsDisplayed()
        compose.onNodeWithText("Delete").assertDoesNotExist()
    }

    @Test
    fun `deleting a shop asks first and says what goes with it`() {
        show(ready().copy(sheet = ListSheet.DeleteShop(1)))
        compose.onNodeWithText("Its past trips, prices and map are deleted too.", substring = true).assertIsDisplayed()
        tap("Keep it")
        tap("Delete")
        assertHeard("open Shops", "delete shop 1")
    }

    @Test
    fun `a long list does not lose rows`() {
        val many = (1L..60L).map { Samples.item(it, "Thing $it") }
        show(ready(many, emptyList()))
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Thing 60"))
        compose.onAllNodesWithText("Thing 60").assertCountEquals(1)
        assertTrue(heard.isEmpty())
    }
}
