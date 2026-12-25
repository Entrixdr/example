package app.aisle.ui.settings

import android.app.Activity
import android.app.Application
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.core.diet.Allergen
import app.aisle.data.Store
import app.aisle.ui.list.PHONE
import app.aisle.ui.theme.AisleTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = PHONE, application = Application::class)
class SettingsContentTest {
    @get:Rule val compose = createComposeRule()

    private val heard = mutableListOf<String>()
    private var settings: SettingsState? by mutableStateOf(null)
    private var diet: DietState? by mutableStateOf(null)

    private fun showSettings(state: SettingsState) {
        settings = state
        val actions = SettingsActions(
            back = { heard += "back" },
            setLimit = { heard += "limit $it" },
            setCurrencySymbol = { heard += "symbol $it" },
            setCard = { shop, has -> heard += "card $shop $has" },
            openDiet = { heard += "diet" },
            openMap = { heard += "map" },
            stopTracking = { heard += "stop" },
            deleteSteps = { heard += "delete steps" },
            notSavedSeen = { heard += "not saved" },
        )
        compose.setContent { AisleTheme(dark = false) { SettingsContent(settings, actions) } }
    }

    private lateinit var phonesOwnBack: OnBackPressedDispatcher
    private val page = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }
    private var isPhoneTurning = false

    private fun showDiet(state: DietState) {
        diet = state
        compose.runOnUiThread { page.lifecycle.currentState = Lifecycle.State.RESUMED }
        compose.setContent {
            phonesOwnBack = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            val activity = object : Activity() {
                override fun isChangingConfigurations() = isPhoneTurning
            }
            CompositionLocalProvider(LocalLifecycleOwner provides page, LocalActivity provides activity) {
                AisleTheme(dark = false) {
                    DietContent(
                        diet, { heard += "back" }, { allergen, on -> heard += "$allergen $on" }, { diet, on -> heard += "$diet $on" },
                        { heard += "words $it" }, { heard += "remove $it" }, { heard += "seen" }, { heard += "not saved" },
                    )
                }
            }
        }
    }

    private fun tap(text: String) = compose.onNode(hasText(text) and hasClickAction()).performClick()

    private fun assertHeard(vararg expected: String) = assertEquals(expected.toList(), heard)

    @Test
    fun `the limit is typed, checked and removed`() {
        showSettings(SettingsState())
        compose.onNodeWithText("No limit").assertIsDisplayed()
        tap("Spending limit")
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("fifty")
        compose.onNodeWithText("Type an amount such as 50 or 49.50", substring = true).assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextReplacement("49.50")
        tap("Save")
        settings = SettingsState(limitCents = 4_950)
        tap("Spending limit")
        tap("No limit")
        assertHeard("limit 4950", "limit null")
    }

    @Test
    fun `cards, currency and diet`() {
        showSettings(SettingsState(shops = listOf(Store(1, "Corner Shop"), Store(2, "Big Barn", hasCard = true)), diet = "Milk"))
        tap("Allergens and diet")
        compose.onNodeWithText("Big Barn").assertIsOn()
        compose.onNodeWithText("Corner Shop").assertIsOff().performClick()
        compose.onNodeWithText("£").performScrollTo().assertIsSelected()
        compose.onNodeWithText("€").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        assertHeard("diet", "card 1 true", "symbol €", "back")
    }

    @Test
    fun `step tracking is only turned off here`() {
        showSettings(SettingsState())
        compose.onNodeWithText("Step tracking").performScrollTo().assertIsOff().assertIsNotEnabled()
        compose.onNodeWithText("Turn this on from the map, under Shape.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Open the map").performScrollTo().performClick()
        settings = SettingsState(isTrackingSteps = true)
        compose.onNodeWithText("Step tracking").performScrollTo().assertIsOn().performClick()
        assertHeard("map", "stop")
    }

    @Test
    fun `a phone that cannot count steps is not sent to the map`() {
        showSettings(SettingsState(canCountSteps = false))
        compose.onNodeWithText("Step tracking").performScrollTo().assertIsOff().assertIsNotEnabled()
        compose.onNodeWithText("This phone cannot track steps and turns.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Open the map").assertDoesNotExist()
        compose.onNodeWithText("Delete my step data").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `deleting step data asks first`() {
        showSettings(SettingsState())
        compose.onNodeWithText("Delete my step data").performScrollTo().performClick()
        compose.onNodeWithText("about 5 more trips there", substring = true).assertIsDisplayed()
        compose.onNodeWithText("tracking stops", substring = true).assertDoesNotExist()
        tap("Keep it")
        assertHeard()
        settings = SettingsState(isTrackingSteps = true)
        compose.onNodeWithText("Delete my step data").performScrollTo().performClick()
        compose.onNodeWithText("tracking stops for this trip", substring = true).assertIsDisplayed()
        tap("Delete")
        assertHeard("delete steps")
        settings = SettingsState(areStepsDeleted = true)
        compose.onNodeWithText("Deleted", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `a change that could not be stored is said`() {
        showSettings(SettingsState(isNotSaved = true))
        compose.onNodeWithText("That was not saved").assertIsDisplayed()
        tap("OK")
        assertHeard("not saved")
    }

    @Test
    fun `about gives the credits it must`() {
        showSettings(SettingsState())
        compose.onNodeWithText("Your list, prices, trips, maps, steps and diet stay on this phone.", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Only the barcode of a product that is not built in is looked up online", substring = true)
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("If this phone has too little space to unpack the built-in list, built-in products are looked up too.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("in the last 30 days", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Open Food Facts, Open Database Licence", substring = true).performScrollTo().assertIsDisplayed()
        val licences = mapOf(
            "Product data" to "made available here under the Open Database License",
            "Font licence" to "SIL OPEN FONT LICENSE",
            "Software licences" to "APACHE LICENSE 2.0",
        )
        for ((row, words) in licences) {
            compose.onNode(hasText(row) and hasClickAction()).performScrollTo().performClick()
            compose.waitUntil(5_000) { compose.onAllNodes(hasText(words, substring = true)).fetchSemanticsNodes().isNotEmpty() }
            tap("Close")
        }
    }

    @Test
    fun `all 14 allergens are there under their UK names`() {
        showDiet(DietState(allergens = setOf(Allergen.SOY)))
        val names = listOf(
            "Celery", "Cereals containing gluten", "Crustaceans", "Eggs", "Fish", "Lupin", "Milk", "Molluscs", "Mustard", "Nuts",
            "Peanuts", "Sesame", "Soya", "Sulphites",
        )
        for (name in names) compose.onNode(hasText(name) and isToggleable()).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Soya").assertIsOn()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "looking out for it"))
        compose.onNodeWithText("Milk").performScrollTo().assertIsOff().performClick()
        compose.onNodeWithText("Vegan").performScrollTo().performClick()
        assertHeard("MILK true", "VEGAN true")
    }

    @Test
    fun `words to avoid are added and removed`() {
        showDiet(DietState(avoidWords = listOf("palm oil")))
        compose.onNodeWithText("For example: palm oil", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Remove palm oil").performScrollTo().performClick()
        compose.onNodeWithText("Add").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("aspartame")
        tap("Add")
        compose.onNodeWithText("aspartame").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performTextInput("msg")
        compose.onNode(hasSetTextAction()).performImeAction()
        assertHeard("remove palm oil", "words aspartame", "words msg")
    }

    @Test
    fun `a word that is still in the field is added when the page is left`() {
        showDiet(DietState())
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("palm oil")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("msg")
        compose.runOnIdle { phonesOwnBack.onBackPressed() }
        compose.waitForIdle()
        assertHeard("words palm oil", "back", "words msg", "back")
        compose.onNode(hasSetTextAction()).performTextInput(" , ")
        compose.onNodeWithContentDescription("Back").performClick()
        assertHeard("words palm oil", "back", "words msg", "back", "back")
    }

    private fun leaveAndReturn() {
        compose.runOnUiThread { page.lifecycle.currentState = Lifecycle.State.CREATED }
        compose.runOnUiThread { page.lifecycle.currentState = Lifecycle.State.RESUMED }
        compose.waitForIdle()
    }

    @Test
    fun `a word that is still in the field is added when the user goes to another app, not when the phone is turned`() {
        showDiet(DietState())
        leaveAndReturn()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("palm oil")
        isPhoneTurning = true
        leaveAndReturn()
        compose.onNodeWithText("palm oil").assertExists()
        isPhoneTurning = false
        assertHeard()
        leaveAndReturn()
        leaveAndReturn()
        compose.onNodeWithText("palm oil").assertDoesNotExist()
        assertHeard("words palm oil")
    }

    @Test
    fun `a choice that could not be stored is said`() {
        showDiet(DietState(isNotSaved = true))
        compose.onNodeWithText("That was not saved").assertIsDisplayed()
        compose.onNodeWithText("OK").performClick()
        assertHeard("not saved")
    }

    @Test
    fun `the first word of all does not leave the page before the notice was seen`() {
        showDiet(DietState(isNoticeToCome = true))
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("palm oil")
        compose.onNodeWithContentDescription("Back").performClick()
        diet = DietState(avoidWords = listOf("palm oil"), mustSeeNotice = true)
        tap("I understand")
        diet = DietState(avoidWords = listOf("palm oil"))
        compose.onNodeWithContentDescription("Back").performClick()
        assertHeard("words palm oil", "seen", "back")
    }

    @Test
    fun `the notice stays until it is acknowledged`() {
        showDiet(DietState(allergens = setOf(Allergen.MILK), mustSeeNotice = true))
        compose.onNodeWithText("The packet is what counts").assertIsDisplayed()
        Espresso.pressBack()
        compose.onNodeWithText("The packet is what counts").assertIsDisplayed()
        tap("I understand")
        assertHeard("seen")
    }
}
