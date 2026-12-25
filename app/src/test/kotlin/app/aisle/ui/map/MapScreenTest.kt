package app.aisle.ui.map

import android.Manifest.permission.ACTIVITY_RECOGNITION
import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.Activity
import android.app.Application
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.data.AppContainer
import app.aisle.data.SeenProduct
import app.aisle.ui.AisleNav
import app.aisle.ui.list.PHONE
import app.aisle.ui.theme.AisleTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSensor

/** The whole screen on the app's real storage and the phone's real questions. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = PHONE, application = Application::class)
class MapScreenTest {
    @get:Rule val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var container: AppContainer
    private lateinit var activity: Activity
    private val opened = mutableListOf<String>()
    private val nav = object : AisleNav {
        override fun toList() { opened += "list" }
        override fun toShelf() { opened += "shelf" }
        override fun toCheck(barcode: String?) = Unit
        override fun toMap() = Unit
        override fun toAddShelves() { opened += "add shelves" }
        override fun toAisles() { opened += "aisles" }
        override fun toReceipt() = Unit
        override fun toDiet() = Unit
        override fun toSettings() = Unit
        override fun back() = Unit
    }

    private fun open() {
        val sensors = shadowOf(app.getSystemService(SensorManager::class.java))
        for (type in listOf(Sensor.TYPE_STEP_DETECTOR, Sensor.TYPE_GAME_ROTATION_VECTOR)) sensors.addSensor(ShadowSensor.newInstance(type))
        container = AppContainer(app)
        runBlocking {
            container.shopping.addStore("Corner Shop")
            container.shopping.addItem("Custard")
        }
        compose.setContent {
            activity = LocalActivity.current!!
            AisleTheme(dark = false) { MapScreen(container, nav) }
        }
    }

    private fun await(matcher: SemanticsMatcher) = compose.waitUntil(10_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(matcher: SemanticsMatcher) {
        await(matcher and hasClickAction())
        compose.onNode(matcher and hasClickAction()).performClick()
    }

    private fun answer(isAllowed: Boolean) {
        val question = shadowOf(activity).lastRequestedPermission
        assertEquals(listOf(ACTIVITY_RECOGNITION, POST_NOTIFICATIONS), question.requestedPermissions.toList())
        if (isAllowed) shadowOf(app).grantPermissions(ACTIVITY_RECOGNITION)
        val answers = intArrayOf(if (isAllowed) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED, PackageManager.PERMISSION_DENIED)
        compose.runOnUiThread { activity.onRequestPermissionsResult(question.requestCode, question.requestedPermissions, answers) }
    }

    private fun isTracking() = runBlocking { container.settings.settings.first().stepTracking }

    @Test
    fun `from an empty map to a tick on it`() {
        open()
        tap(hasText("Scan a shelf"))
        assertEquals(listOf("shelf"), opened)
        runBlocking { container.storeMap.sawOnShelf(listOf("Avonmore custard", "Sherry trifle", "Chocolate mousse").map { SeenProduct(it, 150) }) }
        tap(hasText("Next: ", substring = true))
        tap(hasContentDescription("1 on your list: Custard.", substring = true))
        tap(hasText("Custard"))
        await(hasText("in the trolley"))
        assertNotNull(runBlocking { container.shopping.activeTrip.first()!!.items.single().pickedAtMillis })
        await(hasText("Everything is in the trolley"))
    }

    @Test
    fun `a double tap on add puts the thing on the list and nothing in the trolley`() {
        open()
        runBlocking { container.storeMap.sawOnShelf(listOf("Bananas", "Gala apples", "Red grapes").map { SeenProduct(it, 150) }) }
        tap(hasContentDescription("Fruit", substring = true))
        val add = hasContentDescription("Add Bananas to your list")
        await(add)
        // Where the button was, the thing itself comes up.
        val at = compose.onNode(add).fetchSemanticsNode().boundsInRoot.let { Offset(it.center.x, it.top + it.height / 4) }
        val under = compose.onAllNodes(isRoot()).fetchSemanticsNodes().size - 1
        compose.onAllNodes(isRoot())[under].performTouchInput { click(at) }
        await(hasText("Bananas") and hasClickAction())
        compose.onAllNodes(isRoot())[under].performTouchInput { click(at) }
        compose.waitForIdle()
        assertEquals(listOf<Long?>(null, null), runBlocking { container.shopping.activeTrip.first()!!.items.map { it.pickedAtMillis } })
    }

    @Test
    fun `turning on step tracking asks the phone, and works without the notification`() {
        open()
        tap(hasText("Shape"))
        await(hasText("The phone can show a notification while it counts.", substring = true))
        tap(hasText("Turn on step tracking"))
        answer(isAllowed = true)
        await(hasText("Tracking starts with your next shelf scan or tick."))
        assertTrue(isTracking())
    }

    @Test
    fun `after a no it can ask again, and after the last no it goes to the phone's settings`() {
        open()
        shadowOf(app.packageManager).setShouldShowRequestPermissionRationale(ACTIVITY_RECOGNITION, true)
        tap(hasText("Shape"))
        tap(hasText("Turn on step tracking"))
        answer(isAllowed = false)
        shadowOf(app.packageManager).setShouldShowRequestPermissionRationale(ACTIVITY_RECOGNITION, false)
        tap(hasText("Ask again"))
        answer(isAllowed = false)
        tap(hasText("Open the phone’s settings"))
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, shadowOf(activity).nextStartedActivity.action)
        assertFalse(isTracking())
    }

    @Test
    fun `closing the question without an answer does not send anyone to the settings`() {
        open()
        shadowOf(app.packageManager).setShouldShowRequestPermissionRationale(ACTIVITY_RECOGNITION, false)
        tap(hasText("Shape"))
        tap(hasText("Turn on step tracking"))
        answer(isAllowed = false)
        tap(hasText("Ask again"))
        // Asked twice and nothing came of it either time: then it was refused for good before.
        answer(isAllowed = false)
        await(hasText("Open the phone’s settings"))
        assertFalse(isTracking())
    }
}
