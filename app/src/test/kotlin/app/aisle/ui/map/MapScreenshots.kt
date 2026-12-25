package app.aisle.ui.map

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.core.walk.FloorPlan
import app.aisle.ui.list.LargeText
import app.aisle.ui.list.LargeTextRule
import app.aisle.ui.list.PHONE
import app.aisle.ui.list.SMALL_PHONE
import app.aisle.ui.list.shoot
import app.aisle.ui.map.MadeUpShop.Companion.afterEightTrips
import app.aisle.ui.map.MadeUpShop.Companion.afterOneTrip
import app.aisle.ui.map.MadeUpShop.Companion.list
import app.aisle.ui.theme.AisleTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE, application = Application::class)
class MapScreenshots {
    @get:Rule(order = 0) val largeText = LargeTextRule()
    @get:Rule(order = 1) val compose = createComposeRule()

    private fun show(state: MapState, dark: Boolean = false) = compose.setContent {
        AisleTheme(dark) { Surface(color = MaterialTheme.colorScheme.background) { MapContent(state, MapActions()) } }
    }

    private fun shootWith(name: String, text: String) {
        compose.onAllNodesWithText(text, substring = true).onFirst().assertIsDisplayed()
        shoot(name)
    }

    private val empty = MadeUpShop(emptyList()).state()
    private fun shaped() = afterEightTrips().run { withShape(state(list)) }.also { assertTrue("${it.shape.plan}", it.shape.plan is FloorPlan.Ready) }
    private fun MapState.Ready.withoutPlan(tracking: Tracking, trips: Int = 0, more: Int = 3, refusal: Refusal? = null) =
        copy(view = MapView.SHAPE, shape = Shape(FloorPlan.NotYet(trips, more), tracking = tracking, refusal = refusal))

    @Test fun `empty`() {
        show(empty)
        shootWith("map_empty", "No map yet")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `empty, small phone, large letters, dark`() {
        show(empty, dark = true)
        shoot("map_empty_large_dark")
    }

    @Test fun `after one trip`() {
        show(afterOneTrip().state(list))
        shootWith("map_one_trip", "A first sketch")
    }

    @Test fun `after eight trips`() {
        show(afterEightTrips().state(list))
        shootWith("map_eight_trips", "Next: ")
    }

    @Test fun `after eight trips, dark`() {
        show(afterEightTrips().state(list), dark = true)
        shootWith("map_eight_trips_dark", "Next: ")
    }

    @Test fun `after eight trips, without a list`() {
        show(afterEightTrips().state())
        shootWith("map_no_list", "Drawn from 8 trips")
    }

    @Test fun `after eight trips, at the end`() {
        show(afterEightTrips().state(list))
        compose.onNode(hasText("Seen on one trip") or hasText("Two trips agree")).performScrollTo()
        shoot("map_eight_trips_end")
    }

    @Config(qualifiers = SMALL_PHONE)
    @Test fun `small phone`() {
        show(afterEightTrips().state(list))
        shoot("map_small")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `small phone, large letters`() {
        show(afterEightTrips().state(list))
        shoot("map_large")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `small phone, large letters, dark, at the end`() {
        show(afterEightTrips().state(list), dark = true)
        compose.onNodeWithContentDescription("Next:", substring = true).assertDoesNotExist()
        compose.onNode(hasText("Settled")).performScrollTo()
        shoot("map_large_dark_end")
    }

    @Test fun `many sections`() {
        show(MadeUpShop.big().state(list))
        shootWith("map_many", "Next: ")
    }

    @Test fun `forty sections`() {
        show(MadeUpShop.forty())
        shoot("map_forty")
    }

    @Test fun `shape`() {
        show(shaped())
        shootWith("map_shape", "A sketch from your footsteps")
    }

    @Test fun `shape, dark`() {
        show(shaped(), dark = true)
        shootWith("map_shape_dark", "A sketch from your footsteps")
    }

    @Test fun `shape, with tracking off`() {
        show(shaped().let { it.copy(shape = it.shape.copy(here = null, tracking = Tracking.OFF)) })
        shootWith("map_shape_off", "Step tracking is off")
    }

    @Test fun `shape, with tracking no longer allowed`() {
        show(shaped().let { it.copy(shape = it.shape.copy(here = null, tracking = Tracking.OFF, refusal = Refusal.ONLY_IN_SETTINGS)) })
        shootWith("map_shape_refused", "Allow physical activity")
    }

    @Test fun `a map that could not be drawn`() {
        show(empty.copy(hasFailed = true))
        shootWith("map_failed", "The map could not be drawn")
    }

    @Test fun `shape, closer`() {
        show(shaped())
        compose.onNodeWithContentDescription("Zoom in").performClick()
        compose.waitForIdle()
        shootWith("map_shape_closer", "A sketch from your footsteps")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `shape, small phone, large letters`() {
        show(shaped())
        shoot("map_shape_large")
    }

    @Test fun `shape of a big shop`() {
        show(MadeUpShop.big().run { withShape(state(list)) })
        shoot("map_shape_many")
    }

    @Test fun `shape, not yet`() {
        show(afterOneTrip().state(list).withoutPlan(Tracking.RUNNING, trips = 2, more = 2))
        shootWith("map_shape_not_yet", "Not enough trips yet")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `shape, not yet, small phone, large letters, dark`() {
        show(afterOneTrip().state(list).withoutPlan(Tracking.WAITING, trips = 1, more = 2), dark = true)
        shoot("map_shape_not_yet_large_dark")
    }

    @Test fun `tracking off`() {
        show(afterEightTrips().state(list).withoutPlan(Tracking.OFF))
        shootWith("map_tracking_off", "Turn on step tracking")
    }

    @Test fun `tracking off, dark`() {
        show(afterEightTrips().state(list).withoutPlan(Tracking.OFF), dark = true)
        shootWith("map_tracking_off_dark", "Turn on step tracking")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `tracking refused, small phone, large letters`() {
        show(empty.withoutPlan(Tracking.OFF, refusal = Refusal.ONLY_IN_SETTINGS))
        shoot("map_tracking_refused_large")
    }

    private fun sheet(dark: Boolean = false) {
        val state = afterEightTrips().state(list)
        show(state.copy(sheet = MapSheet.Section(state.stops.first { it.toGet.any { item -> item.name == "Custard" } }.id)), dark)
    }

    @Test fun `section`() {
        sheet()
        shootWith("map_section", "On your list")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `section, small phone, large letters, dark`() {
        sheet(dark = true)
        shoot("map_section_large_dark")
    }

    @Test fun `not found here`() {
        show(afterEightTrips().state(list).copy(sheet = MapSheet.NotFound))
        shootWith("map_not_found", "probably near")
    }

    @Test fun `sections in words`() {
        show(shaped().copy(sheet = MapSheet.Sections))
        shootWith("map_sections", "From the door on")
    }
}
