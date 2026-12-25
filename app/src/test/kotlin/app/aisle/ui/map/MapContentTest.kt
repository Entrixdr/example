package app.aisle.ui.map

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.core.walk.FloorPlan
import app.aisle.data.ListItem
import app.aisle.ui.list.LargeText
import app.aisle.ui.list.LargeTextRule
import app.aisle.ui.list.PHONE
import app.aisle.ui.list.SMALL_PHONE
import app.aisle.ui.map.MadeUpShop.Companion.afterEightTrips
import app.aisle.ui.map.MadeUpShop.Companion.afterOneTrip
import app.aisle.ui.map.MadeUpShop.Companion.list
import app.aisle.ui.theme.AisleTheme
import org.junit.Assert.assertArrayEquals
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
class MapContentTest {
    @get:Rule(order = 0) val largeText = LargeTextRule()
    @get:Rule(order = 1) val compose = createComposeRule()

    private val done = mutableListOf<Any?>()
    private var state by mutableStateOf<MapState>(MapState.Loading)
    private val actions = MapActions(
        show = { view -> done += view; state = (state as MapState.Ready).copy(view = view) },
        open = { sheet -> done += sheet; state = (state as MapState.Ready).copy(sheet = sheet) },
        tick = { done += "tick $it" },
        putBack = { done += "put back $it" },
        add = { done += "add $it" },
        turnOnTracking = { done += "turn on" },
        stopTracking = { done += "stop" },
        openPhoneSettings = { done += "phone settings" },
        scanShelf = { done += "scan" },
        openList = { done += "list" },
        notSavedSeen = { done += "not saved" },
    )

    private fun show(first: MapState) {
        state = first
        compose.setContent { AisleTheme { Surface(color = MaterialTheme.colorScheme.background) { MapContent(state, actions) } } }
        compose.waitForIdle()
        done.clear()
    }

    private fun shop() = afterEightTrips().state(list)
    private fun shaped(tracking: Tracking = Tracking.RUNNING) = afterEightTrips().run { withShape(state(list), tracking) }
    private fun stop(label: String) = compose.onNode(hasContentDescription("$label, stop", substring = true) and hasClickAction())

    @Test
    fun `nothing flashes up while the map is read`() {
        show(MapState.Loading)
        compose.onAllNodesWithText("No map yet").assertCountEquals(0)
    }

    @Test
    fun `an empty map leads to the scanner, and no shop to the list`() {
        show(MadeUpShop(emptyList()).state())
        compose.onNodeWithText("Scan a shelf").performClick()
        state = MapState.NoShop
        compose.onNodeWithText("Every shop gets its own map. First name your shop on the list.").assertIsDisplayed()
        compose.onNodeWithText("Go to the list").performClick()
        assertEquals(listOf("scan", "list"), done)
    }

    @Test
    fun `a tick that could not be stored is said`() {
        show(shop().copy(isNotSaved = true))
        compose.onNodeWithText("That was not saved").assertIsDisplayed()
        compose.onNodeWithText("OK").performClick()
        assertEquals(listOf("not saved"), done)
    }

    @Test
    fun `a stop says everything about itself in words, and opens`() {
        show(shop())
        val dairy = state.ready.stops.single { it.section.label == "Dairy" }
        compose.onNodeWithContentDescription(
            "Dairy, stop ${dairy.number} of ${state.ready.stops.size}. 2 on your list: Custard, Sherry trifle. You were last here. Three or more trips agree it is here.",
        ).assertIsDisplayed().performClick()
        assertEquals(listOf(MapSheet.Section(dairy.id)), done)
    }

    @Test
    fun `the key calls a sketch a sketch, because more than one trip can have been there`() {
        show(afterOneTrip().state(list))
        compose.onNodeWithText("Still a sketch").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `the strip names the next stop and brings it into view`() {
        val shop = MadeUpShop.big().state(list)
        show(shop.copy(next = shop.stops.last { it.toGet.isNotEmpty() }.let { Next(it, 9) }))
        val next = state.ready.next!!.stop
        compose.onNodeWithText("Next: ${next.section.label}").assertIsDisplayed().performClick()
        compose.waitForIdle()
        stop(next.section.label).assertIsDisplayed()
    }

    @Test
    fun `coming back to the route shows where the user was last, not what was looked for before`() {
        val shop = MadeUpShop.big().state(list)
        val wanted = shop.stops.last { it.toGet.isNotEmpty() }
        show(shop.copy(next = Next(wanted, 9)))
        compose.onNodeWithText("Next: ${wanted.section.label}").performClick()
        compose.waitForIdle()
        stop(wanted.section.label).assertIsDisplayed()
        compose.onNodeWithText("Shape").performClick()
        val here = shop.stops[1]
        state = state.ready.copy(map = shop.map.copy(lastHere = here.id))
        compose.onNodeWithText("Route").performClick()
        compose.waitForIdle()
        stop(here.section.label).assertIsDisplayed()
        stop(wanted.section.label).assertIsNotDisplayed()
    }

    @Test
    fun `what the strip pointed at goes dark again, whatever is tapped meanwhile`() {
        show(shop())
        val before = compose.onRoot().captureToImage().toPixelMap().buffer
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Next: ", substring = true).performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithText("Route").performClick()
        compose.mainClock.advanceTimeBy(5_000)
        assertArrayEquals(before, compose.onRoot().captureToImage().toPixelMap().buffer)
    }

    @Test
    fun `it opens where the user was last`() {
        val shop = MadeUpShop.big().state(list)
        val far = shop.stops[shop.stops.size - 3]
        show(shop.copy(map = shop.map.copy(lastHere = far.id)))
        stop(far.section.label).assertIsDisplayed()
    }

    @Test
    fun `a map that grows moves its stops into place`() {
        show(afterOneTrip().state(list))
        state = shop()
        compose.waitForIdle()
        for (stop in state.ready.stops) stop(stop.section.label).performScrollTo().assertIsDisplayed()
        state = afterOneTrip().state(list)
        compose.waitForIdle()
        for (stop in state.ready.stops) stop(stop.section.label).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `everything in the trolley says so`() {
        show(afterEightTrips().state(listOf(MadeUpShop.item(1, "Bananas", isPicked = true))))
        compose.onNodeWithText("Everything is in the trolley").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("Next:", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `in a section things are ticked, put back and added`() {
        show(shop())
        val dairy = state.ready.stops.single { it.section.label == "Dairy" }
        state = state.ready.copy(sheet = MapSheet.Section(dairy.id))
        val custard = compose.onNode(hasText("Custard") and hasClickAction())
        custard.assertIsDisplayed()
        assertEquals(ToggleableState.Off, custard.fetchSemanticsNode().config[SemanticsProperties.ToggleableState])
        assertTrue("a price to go by", compose.onAllNodesWithText("Avonmore custard, £", substring = true).fetchSemanticsNodes().isNotEmpty())
        custard.performClick()
        compose.onNode(hasText("Semi-skimmed milk") and hasClickAction()).performClick()
        compose.onNodeWithContentDescription("Add Buttermilk to your list").performScrollTo().performClick()
        assertEquals(listOf("tick 2", "put back 4", "add Buttermilk"), done)
    }

    @Test
    fun `a price is as old as the day it was read`() {
        val ready = shop()
        val dairy = ready.stops.single { it.section.label == "Dairy" }
        val products = dairy.section.products.map {
            if (it.name == "Buttermilk") it.copy(lastPriceCents = 200, lastPriceAtMillis = MadeUpShop.NOW - 6 * MadeUpShop.WEEK, lastSeenAtMillis = MadeUpShop.NOW)
            else it.copy(lastPriceCents = null, lastPriceAtMillis = null)
        }
        val stops = ready.stops.map { if (it == dairy) it.copy(section = it.section.copy(products = products)) else it }
        show(ready.copy(stops = stops, sheet = MapSheet.Section(dairy.id)))
        compose.onNodeWithText("£2.00, 6 weeks ago").performScrollTo().assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("seen today").fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `only a price from another trip is last time's`() {
        fun priced(isRemembered: Boolean) = MadeUpShop.item(1, "Rice pudding").copy(priceCents = 150, priceIsRemembered = isRemembered)
        val ready = shop()
        val dairy = ready.stops.single { it.section.label == "Dairy" }
        fun with(item: ListItem) = ready.copy(stops = ready.stops.map { if (it == dairy) it.copy(toGet = listOf(item)) else it }, sheet = MapSheet.Section(dairy.id))
        show(with(priced(isRemembered = true)))
        compose.onNodeWithText("£1.50 last time").assertIsDisplayed()
        state = with(priced(isRemembered = false))
        compose.onNodeWithText("£1.50").assertIsDisplayed()
    }

    @Test
    fun `a map or a shape that cannot be drawn says so`() {
        show(MadeUpShop(emptyList()).state(list).copy(hasFailed = true))
        compose.onNodeWithText("The map could not be drawn").assertIsDisplayed()
        compose.onAllNodesWithText("No map yet").assertCountEquals(0)
        compose.onNodeWithText("Scan a shelf").performClick()
        assertEquals(listOf("scan"), done)
        state = shop().copy(view = MapView.SHAPE, shape = Shape(hasFailed = true, tracking = Tracking.RUNNING))
        compose.onNodeWithText("The shape could not be drawn").assertIsDisplayed()
        compose.onNodeWithText("Stop").performClick()
        assertEquals("stop", done.last())
    }

    @Test
    fun `what was not found says where it probably is, and can be ticked and shown`() {
        show(shop().copy(view = MapView.SHAPE))
        compose.onNode(hasText("Not found here yet: ", substring = true) and hasClickAction()).performClick()
        compose.onNodeWithText("probably near Bread").assertIsDisplayed()
        compose.onNode(hasText("Nappies") and hasClickAction()).performClick()
        compose.onNodeWithContentDescription("Show Bread on the map").performClick()
        compose.waitForIdle()
        assertEquals(listOf(MapSheet.NotFound, "tick 11", null, MapView.ROUTE), done)
        stop("Bread").assertIsDisplayed()
    }

    @Test
    fun `the switch goes both ways`() {
        show(shop())
        compose.onNodeWithText("Route").assertIsSelected()
        compose.onNodeWithText("Shape").performClick()
        compose.onNodeWithText("Shape").assertIsSelected()
        compose.onNodeWithText("Route").performClick()
        assertEquals(listOf(MapView.SHAPE, MapView.ROUTE), done)
    }

    private val plan get() = compose.onNodeWithContentDescription("Sketch of the shop", substring = true)

    @Test
    fun `the plan zooms with the buttons and goes back with a double tap`() {
        show(shaped())
        compose.onNodeWithContentDescription("Zoom out").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Zoom in").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Zoom out").assertIsEnabled()
        plan.performTouchInput { down(Offset(20f, 20f)); up(); advanceEventTime(100); down(Offset(20f, 20f)); up() }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Show the whole shop").assertIsNotEnabled()
    }

    @Test
    fun `two fingers zoom the plan`() {
        show(shaped())
        plan.performTouchInput {
            down(0, center - Offset(60f, 0f)); down(1, center + Offset(60f, 0f))
            repeat(10) { moveBy(0, Offset(-20f, 0f)); moveBy(1, Offset(20f, 0f)) }
            up(0); up(1)
        }
        compose.onNodeWithContentDescription("Zoom out").assertIsEnabled()
    }

    @Test
    fun `a block on the plan opens its section, and so does the list of them`() {
        show(shaped())
        val dairy = state.ready.stops.single { it.section.label == "Dairy" }
        val spots = (state.ready.shape.plan as FloorPlan.Ready).spots
        val spot = spots.single { it.sectionId == dairy.id }
        plan.performTouchInput {
            // The same sum as the camera's, for a plan that is all in view.
            val letters = 20.dp.toPx()
            val bounds = PlanBounds.of(spots)
            val camera = PlanCamera(bounds, PlanMargins(48.dp.toPx(), 26.dp.toPx() + letters, 20.dp.toPx() + 2 * letters), 56.dp.toPx())
            camera.screen = IntSize(width, height)
            click(camera.toScreen(spot.xMetres, spot.yMetres))
        }
        compose.mainClock.advanceTimeBy(500)
        assertEquals(listOf(MapSheet.Section(dairy.id)), done)
        state = state.ready.copy(sheet = null)
        compose.onNodeWithContentDescription("List of sections").performClick()
        stop("Tins").performScrollTo().performClick()
        assertEquals(MapSheet.Section(state.ready.stops.single { it.section.label == "Tins" }.id), done.last())
    }

    @Test
    fun `next on the plan stays on the plan, unless it was never placed there`() {
        show(shaped())
        compose.onNodeWithText("Next: Dairy").performClick()
        assertEquals(emptyList<Any>(), done)
        val ready = state.ready
        val without = (ready.shape.plan as FloorPlan.Ready).let { plan -> plan.copy(spots = plan.spots.filter { it.sectionId != ready.next!!.stop.id }) }
        state = ready.copy(shape = ready.shape.copy(plan = without))
        compose.onNodeWithText("Not placed yet: Dairy").assertIsDisplayed()
        compose.onNodeWithText("Next: Dairy").performClick()
        assertEquals(listOf<Any>(MapView.ROUTE), done)
    }

    private fun shapeWith(tracking: Tracking, plan: FloorPlan? = FloorPlan.NotYet(1, 2), refusal: Refusal? = null) =
        shop().copy(view = MapView.SHAPE, shape = Shape(plan, tracking = tracking, refusal = refusal))

    @Test
    fun `without tracking the shape offers it, and says what to do after a refusal`() {
        show(shapeWith(Tracking.OFF))
        compose.onNodeWithText("The phone can show a notification while it counts. You can stop it there or here.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Turn on step tracking").performClick()
        state = shapeWith(Tracking.OFF, refusal = Refusal.CAN_ASK_AGAIN)
        compose.onNodeWithText("Route works without it.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Ask again").performClick()
        state = shapeWith(Tracking.OFF, refusal = Refusal.ONLY_IN_SETTINGS)
        compose.onNodeWithText("Route works without it.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Open the phone’s settings").performClick()
        assertEquals(listOf("turn on", "turn on", "phone settings"), done)
        state = shapeWith(Tracking.IMPOSSIBLE)
        compose.onNodeWithText("This phone cannot do it").assertIsDisplayed()
    }

    @Test
    fun `a shape that is not there yet says how far it is and what helps`() {
        show(shapeWith(Tracking.WAITING))
        compose.onNodeWithText("1 trip tracked so far. The shape takes about 2 more.").assertIsDisplayed()
        compose.onNodeWithText("scan a shelf in a few different parts of the shop", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Tracking starts with your next shelf scan or tick.").assertIsDisplayed()
        state = shapeWith(Tracking.STOPPED)
        compose.onNodeWithText("Tracking is stopped for this trip.", substring = true).assertIsDisplayed()
    }

    @Test
    fun `a finished shape stays when tracking is off, with a way to turn it on`() {
        show(shaped(Tracking.OFF))
        plan.assertIsDisplayed()
        compose.onNodeWithText("Turn on").performClick()
        assertEquals(listOf("turn on"), done)
    }

    @Test
    fun `when the phone no longer asks, a finished shape leads to its settings`() {
        show(shaped(Tracking.OFF).let { it.copy(shape = it.shape.copy(refusal = Refusal.ONLY_IN_SETTINGS)) })
        plan.assertIsDisplayed()
        compose.onNodeWithText("Allow physical activity for Aisle in the phone’s settings.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Open settings").performClick()
        compose.onAllNodesWithText("Turn on").assertCountEquals(0)
        assertEquals(listOf("phone settings"), done)
    }

    @Test
    fun `until it is clear which way a trip goes, the words do not put the user at the dot`() {
        // Ten metres on from the first shelf of the trip, which could be in any direction.
        show(shaped().let { it.copy(shape = it.shape.copy(here = it.shape.here!!.copy(uncertaintyMetres = 10.0))) })
        compose.onAllNodesWithText("The dot is about where you are", substring = true).assertCountEquals(0)
        compose.onNodeWithText("You are in or near the circle.", substring = true).assertIsDisplayed()
    }

    @Test
    fun `tracking can be stopped wherever it says that it is going on`() {
        show(shapeWith(Tracking.RUNNING))
        for (shape in listOf(shapeWith(Tracking.RUNNING), shaped())) {
            state = shape
            compose.onNodeWithText("Tracking your steps on this trip.").assertIsDisplayed()
            compose.onNodeWithText("Stop").assertIsDisplayed().performClick()
        }
        assertEquals(listOf("stop", "stop"), done)
        for (shape in listOf(shapeWith(Tracking.STOPPED), shaped(Tracking.STOPPED), shapeWith(Tracking.WAITING))) {
            state = shape
            compose.onAllNodesWithText("Stop").assertCountEquals(0)
        }
    }

    private fun assertEasyToHitAndRead() {
        val least = 48 * compose.density.density - 1
        for (node in compose.onAllNodes(hasClickAction() and !hasContentDescription("Drag handle")).fetchSemanticsNodes()) {
            assertTrue("${node.config} is ${node.size}", node.size.width >= least && node.size.height >= least)
        }
        val texts = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue(texts.isNotEmpty())
        for (node in texts) {
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
            for (layout in layouts) assertTrue("${layout.layoutInput.text}", layout.layoutInput.style.fontSize.value >= 14f)
        }
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test
    fun `everything is big enough on a small phone with large letters`() {
        show(shop())
        assertEasyToHitAndRead()
        for (sheet in listOf(MapSheet.Sections, MapSheet.NotFound, MapSheet.Section(state.ready.next!!.stop.id))) {
            state = state.ready.copy(sheet = sheet)
            compose.waitForIdle()
            assertEasyToHitAndRead()
        }
        val refused = shaped(Tracking.OFF).let { it.copy(shape = it.shape.copy(refusal = Refusal.ONLY_IN_SETTINGS)) }
        for (shape in listOf(
            shaped(), refused, shapeWith(Tracking.OFF), shapeWith(Tracking.WAITING), shapeWith(Tracking.RUNNING),
            shapeWith(Tracking.OFF, refusal = Refusal.CAN_ASK_AGAIN),
        )) {
            state = shape
            compose.waitForIdle()
            assertEasyToHitAndRead()
        }
    }

    @Test
    fun `forty sections all have their place on the line`() {
        show(MadeUpShop.forty())
        assertEquals(40, state.ready.stops.size)
        for (stop in state.ready.stops.filter { it.number % 13 == 0 || it.number == 40 }) {
            compose.onNode(hasContentDescription("stop ${stop.number} of 40", substring = true)).performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun `sixty trips past forty shelves are worked out in a moment`() {
        val shop = MadeUpShop.big()
        val started = System.nanoTime()
        val state = shop.state(list)
        shop.withShape(state)
        val millis = (System.nanoTime() - started) / 1_000_000
        println("${state.stops.size} sections from ${shop.traces.size} trips in $millis ms")
        assertTrue("$millis ms", millis < 10_000)
    }

    private val MapState.ready get() = this as MapState.Ready
}
