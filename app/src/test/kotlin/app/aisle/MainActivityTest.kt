package app.aisle

import android.graphics.Color
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The app in its own window. Up to Android 8.1 a new window gives the focus to the first field in it, which these tests
 * see because they run the code of that Android. The keyboard here only notes that it was asked for.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [26, 35], qualifiers = "w411dp-h891dp-420dpi", application = AisleApp::class)
class MainActivityTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app: AisleApp = ApplicationProvider.getApplicationContext()
    private val field = hasSetTextAction()

    private fun await(matcher: SemanticsMatcher) = compose.waitUntil(20_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(what: SemanticsMatcher) {
        await(what and hasClickAction())
        compose.onNode(what and hasClickAction()).performClick()
    }

    private fun start(): ActivityScenario<MainActivity> = ActivityScenario.launch(MainActivity::class.java)

    private fun startWithList() = runBlocking {
        app.container.shopping.addStore("Corner Shop")
        app.container.shopping.addItem("Milk")
    }.let { start() }.also { await(hasContentDescription("Change Milk")) }

    private fun assertKeyboard(isOpen: Boolean) {
        compose.waitForIdle()
        assertEquals("keyboard", isOpen, shadowOf(app.getSystemService(InputMethodManager::class.java)).isSoftInputVisible)
    }

    @Test
    fun `turning the phone does not open the keyboard on the list, and a tap on the field still does`() {
        startWithList().use { phone ->
            phone.recreate()
            await(hasContentDescription("Change Milk"))
            compose.onNode(field).assertIsNotFocused()
            assertKeyboard(isOpen = false)
            compose.onNode(field).performClick()
            compose.onNode(field).assertIsFocused()
            assertKeyboard(isOpen = true)
        }
    }

    @Test
    fun `a screen reader does not find one item as large as the screen`() {
        start().use { phone ->
            phone.onActivity { assertFalse(it.findViewById<View>(android.R.id.content).isImportantForAccessibility) }
        }
    }

    @Test
    fun `turning the phone leaves the diet page at its top`() {
        startWithList().use { phone ->
            tap(hasContentDescription("Menu"))
            tap(hasText("Settings"))
            tap(hasText("Allergens and diet"))
            await(field)
            phone.recreate()
            await(field)
            compose.onNode(field).assertIsNotFocused()
            assertKeyboard(isOpen = false)
            compose.onNode(hasText("Choose what to look out for.", substring = true)).assertIsDisplayed()
        }
    }

    @Test
    fun `the first start opens the keyboard for the name of the shop, also after the phone is turned`() {
        start().use { phone ->
            await(hasText("Which shop are you going to?"))
            compose.onNode(field).assertIsFocused()
            assertKeyboard(isOpen = true)
            phone.recreate()
            await(hasText("Which shop are you going to?"))
            compose.onNode(field).assertIsFocused()
            assertKeyboard(isOpen = true)
        }
    }

    /** What the theme says, or 0. The start window is drawn from it before any of the app's own code runs. */
    private fun startWindow(attribute: Int): Int =
        TypedValue().also { ContextThemeWrapper(app, R.style.Theme_Aisle).theme.resolveAttribute(attribute, it, true) }.data

    @Test
    @Config(sdk = [26, 29, 35])
    fun `the start window has the bars of the app`() {
        val background = app.getColor(R.color.background)
        assertEquals(background, startWindow(android.R.attr.windowBackground))
        assertEquals(background, startWindow(android.R.attr.statusBarColor))
        assertTrue("dark icons", startWindow(android.R.attr.windowLightStatusBar) != 0)
    }

    /** Only from 8.1 can the theme ask for dark buttons. White ones on the pale background would not be seen. */
    @Test
    @Config(sdk = [26])
    fun `on Android 8 the start window keeps its buttons on black`() = assertEquals(Color.BLACK, startWindow(android.R.attr.navigationBarColor))

    @Test
    @Config(sdk = [29, 35])
    fun `after Android 8 the start window has dark buttons on the background of the app`() {
        assertEquals(app.getColor(R.color.background), startWindow(android.R.attr.navigationBarColor))
        assertTrue("dark buttons", startWindow(android.R.attr.windowLightNavigationBar) != 0)
    }

    @Test
    @Config(sdk = [26, 29, 35], qualifiers = "+night")
    fun `in the dark the start window has light icons and buttons on the background of the app`() {
        val background = app.getColor(R.color.background)
        for (bar in listOf(android.R.attr.windowBackground, android.R.attr.statusBarColor, android.R.attr.navigationBarColor)) assertEquals(background, startWindow(bar))
        assertEquals("light icons", 0, startWindow(android.R.attr.windowLightStatusBar))
    }
}
