package app.aisle

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry.getInstrumentation
import app.aisle.data.SeenProduct
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

/** "Find a product" on the app's icon, on the whole app. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi", application = AisleApp::class)
class FindShortcutTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<AisleApp>()
    private val field = hasContentDescription("Find a product") and hasSetTextAction()

    @Before
    fun setUp(): Unit = runBlocking {
        val store = app.container.shopping.addStore("Corner Shop")
        val aisle = app.container.aisles.addAisle(store, "Aisle 3")
        app.container.storeMap.sawOnShelf(listOf("Cornflour 250g", "Plain flour", "Baking powder").map { SeenProduct(it, 150) }, aisleId = aisle)
    }

    /** What the icon's menu starts, as the phone reads it from the app. */
    private fun shortcut(): Intent {
        val main = app.packageManager.getActivityInfo(ComponentName(app, MainActivity::class.java), PackageManager.GET_META_DATA)
        main.loadXmlMetaData(app.packageManager, "android.app.shortcuts").use { xml ->
            while (xml.next() != XmlPullParser.END_DOCUMENT) if (xml.eventType == XmlPullParser.START_TAG && xml.name == "intent") {
                return Intent.parseIntent(app.resources, xml, xml)
            }
        }
        throw AssertionError("no shortcut")
    }

    private fun asked(): Intent {
        val between = Robolectric.buildActivity(FindShortcut::class.java, shortcut()).create().get()
        assertTrue(between.isFinishing)
        return shadowOf(between).nextStartedActivity
    }

    private fun await(what: SemanticsMatcher) = compose.waitUntil(10_000) { compose.onAllNodes(what).fetchSemanticsNodes().isNotEmpty() }

    private fun tab(name: String) = compose.onNode(hasText(name) and hasClickAction())

    @Test
    fun `the shortcut goes to the app that is open and closes nothing in it`() {
        assertEquals(ComponentName(app, FindShortcut::class.java), shortcut().component)
        val intent = asked()
        assertEquals(ComponentName(app, MainActivity::class.java) to MainActivity.FIND, intent.component to intent.action)
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP, intent.flags)
    }

    @Test
    fun `an app that was closed opens with the field ready, and turning the phone asks nothing again`() {
        ActivityScenario.launch<MainActivity>(asked()).use { scenario ->
            await(field)
            compose.onNode(field).assertIsFocused()
            assertTrue("the keyboard is up", shadowOf(app.getSystemService(InputMethodManager::class.java)).isSoftInputVisible)
            tab("Map").assertIsSelected()
            compose.onNode(field).performTextInput("cornfl")
            await(hasContentDescription("Cornflour 250g. Aisle 3", substring = true))
            scenario.recreate()
            await(hasContentDescription("Cornflour 250g. Aisle 3", substring = true))
            compose.onNode(field and hasText("cornfl")).assertExists()
            tab("List").performClick()
            scenario.recreate()
            compose.waitForIdle()
            tab("List").assertIsSelected()
        }
    }

    @Test
    fun `back leaves the search first, then the tab`() {
        ActivityScenario.launch<MainActivity>(asked()).use { scenario ->
            fun back() = scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            await(field)
            compose.onNode(field).performTextInput("flour")
            back()
            await(hasContentDescription("Find a product") and hasClickAction() and !hasSetTextAction())
            tab("Map").assertIsSelected()
            back()
            compose.waitForIdle()
            tab("List").assertIsSelected()
        }
    }

    @Test
    fun `an app that the phone closed in the background goes to an empty field too`() {
        val kept = Bundle()
        val before = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN)).setup()
        tab("Map").performClick()
        val closed = hasContentDescription("Find a product") and hasClickAction()
        await(closed)
        compose.onNode(closed).performClick()
        await(field)
        compose.onNode(field).performTextInput("flour")
        compose.waitForIdle()
        tab("Shelf").performClick()
        compose.waitForIdle()
        before.pause().stop().saveInstanceState(kept).destroy()
        // The phone makes the screen again as it was, and then hands over what the icon asked for.
        val after = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN)).create(kept).start().restoreInstanceState(kept)
        after.newIntent(asked()).resume().visible()
        await(field)
        tab("Map").assertIsSelected()
        compose.onNode(field).assertIsFocused()
        compose.onNode(field and hasText("flour")).assertDoesNotExist()
        after.pause().stop().destroy()
    }

    @Test
    fun `an app that is open somewhere else goes to an empty field`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            tab("Map").performClick()
            val closed = hasContentDescription("Find a product") and hasClickAction()
            await(closed)
            compose.onNode(closed).performClick()
            await(field)
            compose.onNode(field).performTextInput("flour")
            tab("Shelf").performClick()
            compose.waitForIdle()
            tab("List").performClick()
            val intent = asked()
            scenario.onActivity { activity -> getInstrumentation().callActivityOnNewIntent(activity, intent) }
            await(field)
            tab("Map").assertIsSelected()
            compose.onNode(field).assertIsFocused()
            compose.onNode(field and hasText("flour")).assertDoesNotExist()
            await(hasText("Aisle 3"))
        }
    }
}
