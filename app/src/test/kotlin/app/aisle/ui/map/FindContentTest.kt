package app.aisle.ui.map

import android.app.Application
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.core.map.Answers
import app.aisle.core.map.Guess
import app.aisle.core.walk.FloorPlan
import app.aisle.data.TakenOut
import app.aisle.ui.list.LargeText
import app.aisle.ui.list.LargeTextRule
import app.aisle.ui.list.PHONE
import app.aisle.ui.list.SMALL_PHONE
import app.aisle.ui.map.MadeUpShop.Companion.afterEightTrips
import app.aisle.ui.map.MadeUpShop.Companion.aisles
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
@Config(sdk = [35], qualifiers = PHONE, application = Application::class)
class FindContentTest {
    @get:Rule(order = 0) val largeText = LargeTextRule()
    @get:Rule(order = 1) val compose = createComposeRule()

    private val asked by lazy { Asked() }
    private val done = mutableListOf<Any?>()
    private var map by mutableStateOf<MapState>(MapState.Loading)
    private var state by mutableStateOf(FindState())
    private var query by mutableStateOf("")
    private var isKeyboardWanted by mutableStateOf(false)
    private lateinit var systemBack: OnBackPressedDispatcher

    private val mapActions = MapActions(show = { done += it; map = (map as MapState.Ready).copy(view = it) }, open = { done += it }, add = { done += "add $it" }, tick = { done += "tick $it" })
    private val actions = FindActions(
        open = { done += "open" }, close = { done += "close" }, type = { done += "type $it"; query = it }, clear = { done += "clear"; query = "" },
        openAisle = { done += "aisle $it" }, choose = { done += "choose $it" }, closeChosen = { done += "close product" },
        takeOut = { found, aisle -> done += "take ${found.name} out of ${aisle?.name}" }, putBack = { done += "put ${it.name} back" },
        rename = { found, name -> done += "${found.name} is $name" }, startAdding = { done += "add $it to the map" },
        addTo = { name, aisle -> done += "$name in $aisle" }, addToNew = { name, aisle -> done += "$name in new $aisle" },
        addShelves = { done += "shelves" }, arrangeAisles = { done += "aisles" }, notSavedSeen = { done += "not saved" },
    )

    private fun show(first: FindState, on: MapState = asked.ready) {
        state = first
        map = on
        query = first.answered?.query.orEmpty()
        compose.setContent {
            systemBack = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            val find = Find(state, query, isKeyboardWanted, { done += "keyboard"; isKeyboardWanted = false }, actions)
            AisleTheme { Surface(color = MaterialTheme.colorScheme.background) { MapContent(map, mapActions, find = find) } }
        }
        compose.waitForIdle()
        done.clear()
    }

    private fun become(next: FindState) {
        state = next
        query = next.answered?.query.orEmpty()
    }

    private fun back() = compose.runOnIdle { systemBack.onBackPressed() }
    private fun button(name: String) = compose.onNode(hasClickAction() and (hasText(name) or hasContentDescription(name)))
    private fun row(start: String) = compose.onNode(hasClickAction() and hasContentDescription(start, substring = true))
    private val closedField get() = compose.onNode(hasContentDescription("Find a product", substring = true) and hasClickAction() and !hasSetTextAction())
    private val field get() = compose.onNode(hasSetTextAction() and hasContentDescription("Find a product"))

    @Test
    fun `the field is at the top of both views, and a tap opens it with the keyboard`() {
        show(asked.closed)
        closedField.assertIsDisplayed().performClick()
        map = asked.shop.withShape(asked.ready)
        closedField.assertIsDisplayed().performClick()
        assertEquals(listOf<Any?>("open", "open"), done)
        done.clear()
        isKeyboardWanted = true
        state = asked.open
        field.assertIsFocused()
        assertEquals(listOf<Any?>("keyboard"), done)
        field.performTextInput("co")
        assertEquals("type co", done.last())
    }

    @Test
    fun `what was asked last is replaced by the next letter`() {
        show(asked.closed.copy(answered = Answered("custard", asked.answers("custard"))))
        compose.onNodeWithContentDescription("Find a product. Asked last: custard").assertIsDisplayed()
        isKeyboardWanted = true
        state = state.copy(isOpen = true)
        compose.waitForIdle()
        field.performTextInput("m")
        assertEquals("type m", done.last())
    }

    @Test
    fun `it can be asked before there is a map, but not without a shop`() {
        show(asked.closed, MapState.Loading)
        closedField.assertIsDisplayed()
        become(asked.answered("custard"))
        row("Avonmore custard. Aisle 3").assertIsDisplayed()
        state = asked.closed
        map = MadeUpShop(emptyList()).state().copy(hasFailed = true)
        closedField.assertIsDisplayed()
        become(asked.answered("custard"))
        row("Avonmore custard. Aisle 3").performClick()
        assertEquals("choose [avonmore custard]", done.last())
        state = FindState()
        map = MapState.NoShop
        closedField.assertDoesNotExist()
    }

    @Test
    fun `only a long wait is said`() {
        compose.mainClock.autoAdvance = false
        show(FindState(hasShop = true, isOpen = true))
        val wait = "Reading what was seen in this shop. One moment."
        compose.mainClock.advanceTimeBy(300)
        compose.onAllNodesWithText(wait).assertCountEquals(0)
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText(wait).assertIsDisplayed()
        compose.onAllNodesWithText("Nothing to find yet").assertCountEquals(0)
    }

    @Test
    fun `before anything is typed there are the aisles, and back leaves one step at a time`() {
        show(asked.open)
        compose.onNode(hasText("Aisle 4") and hasText("Tins, Pasta and rice, Crisps") and hasClickAction()).performClick()
        state = asked.inside(aisles[3])
        compose.onNode(hasText("Baked beans") and hasClickAction()).performClick()
        back()
        state = asked.open
        back()
        assertEquals(listOf<Any?>("aisle 4", "choose [baked beans]", "aisle null", "close"), done)
        done.clear()
        for (name in listOf("Add shelves", "Rename or arrange the aisles")) button(name).performScrollTo().performClick()
        assertEquals(listOf<Any?>("shelves", "aisles"), done)
    }

    @Test
    fun `an answer is said in full, and a tap shows it`() {
        val found = seen("Cornflour 250g", aisles[2], listOf("Plain flour", "Baking powder"))
        show(asked.answered("cornflour", Answers(listOf(found), emptyList())))
        row("Cornflour 250g. Aisle 3, next to Plain flour and Baking powder. Seen today.").performClick()
        assertEquals(listOf<Any?>("choose [Cornflour 250g]"), done)
        compose.onAllNodesWithText("Not on the map yet").assertCountEquals(0)
        button("Add it to the map").assertDoesNotExist()
    }

    @Test
    fun `a guess never reads like a sighting`() {
        show(asked.answered("kidney beans", Answers(emptyList(), listOf(Guess(aisles[3], null, listOf("Baked beans")), Guess(null, null, listOf("Tuna chunks"))))))
        compose.onNodeWithText("Not on the map yet").assertIsDisplayed()
        compose.onNodeWithText("Nobody has seen “kidney beans” here. This is only a guess:").assertIsDisplayed()
        compose.onNodeWithContentDescription("A guess: maybe near Tuna chunks. Nobody has seen it there.").assertIsDisplayed()
        row("A guess: maybe Aisle 4. Things like it are there: Baked beans. Nobody has seen it there.").performClick()
        button("Add it to the map").performClick()
        assertEquals(listOf<Any?>("aisle 4", "add kidney beans to the map"), done)
    }

    @Test
    fun `nothing to go by, a close match and a fault each have their own words`() {
        show(asked.answered("birthday candles", Answers(emptyList(), emptyList())))
        compose.onNodeWithText("Nobody has seen “birthday candles” here, or anything like it, so there is not even a guess.").assertIsDisplayed()
        become(asked.answered("cornfluor", Answers(listOf(seen("Cornflour", aisles[3], isOnlyClose = true)), emptyList())))
        compose.onNodeWithText("Nothing is called that").assertIsDisplayed()
        row("Close match. Cornflour. Aisle 4").assertIsDisplayed()
        button("Add it to the map").assertIsDisplayed()
        become(asked.answered("cornflour", null))
        compose.onNodeWithText("The search is not working").assertIsDisplayed()
        compose.onAllNodesWithText("Not on the map yet").assertCountEquals(0)
    }

    @Test
    fun `more answers than fit are said to be only the best`() {
        show(asked.answered("crisps", Answers(List(20) { seen("Crisps ${it + 1}", aisles[3]) }, emptyList())))
        val list = compose.onNode(hasScrollToNodeAction())
        list.performScrollToNode(hasText("These 20 fit best. Type more of the name to see others."))
        become(asked.answered("crisps", Answers(List(19) { seen("Crisps ${it + 1}", aisles[3]) }, emptyList())))
        compose.onAllNodesWithText("These 20", substring = true).assertCountEquals(0)
        become(asked.answered("crisps c", Answers(List(19) { seen("Crisps c ${it + 1}", aisles[3]) }, emptyList())))
        compose.waitForIdle()
        row("Crisps c 1. Aisle 4").assertIsDisplayed()
    }

    @Test
    fun `a shop without aisles or without anything says what to do`() {
        val nowhere = Asked(afterEightTrips(), emptyList())
        show(nowhere.open, nowhere.ready)
        button("Name the aisles").performClick()
        become(nowhere.answered("oat milk"))
        row("Oat milk. No aisle given, next to").assertIsDisplayed()
        compose.onAllNodesWithText("No aisle given", useUnmergedTree = true).assertCountEquals(0)
        become(Asked(MadeUpShop(emptyList()), emptyList()).open)
        compose.onNodeWithText("Nothing to find yet").assertIsDisplayed()
        button("Add shelves").performClick()
        assertEquals(listOf<Any?>("aisles", "shelves"), done)
    }

    @Test
    fun `shelves can be added from the map and from the empty map`() {
        show(asked.closed)
        button("Add shelves").performClick()
        button("Aisles").performClick()
        map = MadeUpShop(emptyList()).state()
        button("Add shelves").performClick()
        assertEquals(listOf<Any?>("shelves", "aisles", "shelves"), done)
    }

    @Config(qualifiers = "w891dp-h411dp-land-mdpi")
    @Test
    fun `on its side they are below the map`() {
        show(asked.closed)
        button("Add shelves").performScrollTo().performClick()
        assertEquals(listOf<Any?>("shelves"), done)
    }

    @Test
    fun `the sheet of an answer has the product on top, and the section it stands in`() {
        show(asked.chosen("custard"))
        compose.onNodeWithText("Avonmore custard").assertIsDisplayed()
        assertEquals(asked.answers("custard").found.first().place.aisle, aisles[2])
        button("Add to your list").performClick()
        button("Not in Aisle 3 any more").performClick()
        compose.onNode(hasText("2 × Sherry trifle") and hasClickAction()).performScrollTo().performClick()
        compose.onNode(hasText("Mozzarella") and hasClickAction()).performScrollTo().performClick()
        assertEquals(listOf<Any?>("add Avonmore custard", "take Avonmore custard out of Aisle 3", "tick 3", "choose [mozzarella]"), done)
        compose.onAllNodesWithText("Avonmore custard").assertCountEquals(1)
    }

    @Test
    fun `what is on the list already is ticked instead of added again, also while there is no map`() {
        show(asked.chosen("bananas"), MadeUpShop(emptyList()).state().copy(hasFailed = true))
        button("Add to your list").assertDoesNotExist()
        compose.onNode(hasText("in the trolley") and hasClickAction()).assertIsDisplayed()
        compose.onAllNodesWithText("This place is not drawn on the map.").assertCountEquals(0)
        val found = seen("Christmas crackers", aisles[1], daysAgo = 370, mayHaveMoved = true)
        state = asked.closed.copy(chosen = Chosen(found))
        map = asked.ready
        compose.onNodeWithText("This place is not drawn on the map.").assertIsDisplayed()
        button("Add to your list").assertIsDisplayed()
    }

    @Test
    fun `what was taken out can be put back for as long as the sheet is there`() {
        val chosen = asked.chosen("custard")
        val taken = Taken("Avonmore custard", aisles[2], TakenOut(emptyList(), emptyList()))
        show(chosen.copy(chosen = Chosen(null, listOf(taken))))
        compose.onNodeWithText("Avonmore custard").assertIsDisplayed()
        compose.onNodeWithText("Taken out of Aisle 3.").assertIsDisplayed()
        button("Add to your list").assertDoesNotExist()
        button("Undo. Put Avonmore custard back").performClick()
        assertEquals(listOf<Any?>("put Avonmore custard back"), done)
        // A moment later the search still names the place it was taken out of.
        state = chosen.copy(chosen = chosen.chosen!!.copy(taken = listOf(taken)))
        button("Not in Aisle 3 any more").assertDoesNotExist()
    }

    @Test
    fun `a misread name is corrected on the sheet`() {
        show(asked.chosen("custard"))
        button("Correct the name Avonmore custard").performScrollTo().performClick()
        val name = compose.onNode(hasSetTextAction() and hasText("Name of the product"))
        name.assertIsFocused().performTextReplacement(" ")
        button("Save the name").assertIsNotEnabled()
        name.performTextReplacement("Avonmore fresh custard")
        button("Save the name").performScrollTo().performClick()
        assertEquals(listOf<Any?>("Avonmore custard is Avonmore fresh custard"), done)
        button("Correct the name Avonmore custard").assertExists()
    }

    @Test
    fun `something is put on the map by hand`() {
        show(asked.answered("birthday candles", Answers(emptyList(), emptyList())).copy(adding = "birthday candles"))
        compose.onNode(hasText("Aisle 5") and hasClickAction()).performClick()
        button("I do not know which aisle").performScrollTo().performClick()
        button("Add Aisle 6").performScrollTo().performClick()
        compose.onNode(hasSetTextAction() and hasText("Another aisle")).performTextInput("Party stand")
        button("Add Party stand").performScrollTo().performClick()
        compose.onNode(hasSetTextAction() and hasText("Name of the product")).performTextReplacement("")
        button("Add Aisle 6").assertIsNotEnabled()
        assertEquals(
            listOf<Any?>("Birthday candles in 5", "Birthday candles in null", "Birthday candles in new Aisle 6", "Birthday candles in new Party stand"), done,
        )
    }

    private fun stop(label: String) = compose.onNode(hasContentDescription("$label, Aisle", substring = true) and hasClickAction())

    @Test
    fun `the section of an answer is in view above its sheet`() {
        show(asked.closed)
        for ((what, label) in listOf("bin bags" to "Household", "bananas" to "Fruit and veg", "custard" to "Cheese and desserts")) {
            state = asked.chosen(what)
            compose.waitForIdle()
            val at = stop(label).assertIsDisplayed().getBoundsInRoot()
            assertTrue("$label from ${at.top} on is under the sheet", at.top in 100.dp..200.dp)
        }
    }

    @Test
    fun `an answer that is not on the shape is shown on the route, once`() {
        val shaped = asked.shop.withShape(asked.ready)
        val without = (shaped.shape.plan as FloorPlan.Ready).let { plan -> plan.copy(spots = plan.spots.filter { it.sectionId != asked.chosen("custard").lit }) }
        show(asked.closed, shaped.copy(shape = shaped.shape.copy(plan = null)))
        state = asked.chosen("custard").let { it.copy(chosen = it.chosen!!.copy(isOpen = false)) }
        compose.waitForIdle()
        assertEquals("nobody knows yet", emptyList<Any?>(), done)
        map = shaped.copy(shape = shaped.shape.copy(plan = without))
        compose.waitForIdle()
        assertEquals(listOf<Any?>(MapView.ROUTE), done)
        stop("Cheese and desserts").assertIsDisplayed()
        button("Shape").performClick()
        compose.waitForIdle()
        assertEquals(listOf<Any?>(MapView.ROUTE, MapView.SHAPE), done)
        state = asked.chosen("bananas").let { it.copy(chosen = it.chosen!!.copy(isOpen = false)) }
        compose.waitForIdle()
        assertEquals("this one is on the shape", 2, done.size)
    }

    @Test
    fun `clearing puts the light out`() {
        show(asked.chosen("custard").let { it.copy(chosen = it.chosen!!.copy(isOpen = false)) })
        button("Clear the search").performClick()
        assertEquals(listOf<Any?>("clear"), done)
    }

    @Test
    fun `a stop, its sheet and the strip name the aisle`() {
        show(asked.closed)
        val cheese = asked.ready.stops.single { it.section.label == "Cheese and desserts" }
        row("Cheese and desserts, Aisle 3, stop ${cheese.number} of ${asked.ready.stops.size}.").assertIsDisplayed()
        compose.onNodeWithText("Aisle 3. 1 stop on. Custard, Sherry trifle", useUnmergedTree = true).assertIsDisplayed()
        map = asked.ready.copy(sheet = MapSheet.Section(cheese.id))
        compose.onNodeWithText("Aisle 3").assertIsDisplayed()
        compose.onNode(hasText("Avonmore custard") and hasClickAction()).performScrollTo().performClick()
        assertEquals(listOf<Any?>(null, "choose [avonmore custard]"), done)
    }

    private fun assertEasyToHitAndRead(what: String) {
        val least = 48 * compose.density.density - 1
        for (node in compose.onAllNodes(hasClickAction() and !hasContentDescription("Drag handle")).fetchSemanticsNodes()) {
            assertTrue("$what: ${node.config} is ${node.size}", node.size.width >= least && node.size.height >= least)
            assertTrue(
                "$what: ${node.config} has no name",
                SemanticsProperties.Text in node.config || SemanticsProperties.ContentDescription in node.config || SemanticsProperties.EditableText in node.config,
            )
        }
        for (node in compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes()) {
            val layouts = mutableListOf<TextLayoutResult>()
            assertTrue(what, node.config[SemanticsActions.GetTextLayoutResult].action!!(layouts))
            for (layout in layouts) assertTrue("$what: ${layout.layoutInput.text}", layout.layoutInput.style.fontSize.value >= 14f)
        }
    }

    private fun assertAllEasy() {
        val nothing = asked.answered("birthday candles", Answers(emptyList(), emptyList()))
        val guess = asked.answered("kidney beans", Answers(emptyList(), listOf(Guess(aisles[3], null, listOf("Baked beans")))))
        show(asked.closed)
        for ((what, now) in listOf(
            "map" to asked.closed, "aisles" to asked.open, "aisle" to asked.inside(aisles[3]), "answers" to asked.answered("milk"), "nothing" to nothing, "guess" to guess,
            "product" to asked.chosen("custard"), "adding" to nothing.copy(adding = "birthday candles"),
        )) {
            become(now)
            compose.waitForIdle()
            assertEasyToHitAndRead(what)
        }
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test
    fun `everything is big enough on a small phone with large letters`() = assertAllEasy()

    @Config(qualifiers = "w891dp-h411dp-land-mdpi")
    @Test
    fun `everything is big enough on its side`() = assertAllEasy()

    @Config(qualifiers = SMALL_PHONE)
    @Test
    fun `the name of the shop and the switch have their room on a small phone`() {
        show(asked.closed)
        val name = compose.onNodeWithText("Corner Shop").getBoundsInRoot()
        assertTrue("$name", name.right - name.left >= 96.dp)
        assertTrue(closedField.getBoundsInRoot().bottom <= name.top)
        for (view in listOf("Route", "Shape")) compose.onNodeWithText(view).assertIsDisplayed()
        compose.onAllNodesWithText("Find a product", useUnmergedTree = true).onFirst().assertIsDisplayed()
    }
}
