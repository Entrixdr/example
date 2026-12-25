package app.aisle.ui.settings

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.core.diet.Allergen
import app.aisle.core.diet.Diet
import app.aisle.data.Store
import app.aisle.ui.list.LargeText
import app.aisle.ui.list.LargeTextRule
import app.aisle.ui.list.PHONE
import app.aisle.ui.list.SMALL_PHONE
import app.aisle.ui.list.shoot
import app.aisle.ui.theme.AisleTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE, application = Application::class)
class SettingsScreenshots {
    @get:Rule(order = 0) val largeText = LargeTextRule()
    @get:Rule(order = 1) val compose = createComposeRule()

    private val state = SettingsState(
        limitCents = 5_000,
        shops = listOf(Store(1, "Corner Shop"), Store(2, "Big Barn", hasCard = true)),
        diet = "Milk, soya, vegan, palm oil",
    )
    private val diet = DietState(setOf(Allergen.MILK, Allergen.GLUTEN), setOf(Diet.VEGETARIAN), listOf("aspartame", "palm oil"))

    private fun show(dark: Boolean = false, content: @Composable () -> Unit) =
        compose.setContent { AisleTheme(dark) { Surface(color = MaterialTheme.colorScheme.background) { content() } } }

    private fun showDiet(state: DietState, dark: Boolean = false) =
        show(dark) { DietContent(state, {}, { _, _ -> }, { _, _ -> }, {}, {}, {}, {}) }

    private fun shootAt(name: String, text: String) {
        compose.onNodeWithText(text, substring = true).performScrollTo().assertIsDisplayed()
        shoot(name)
    }

    @Test fun `settings`() {
        show { SettingsContent(state, SettingsActions()) }
        shootAt("settings", "Spending limit")
    }

    @Test fun `settings, end, dark`() {
        show(dark = true) { SettingsContent(state.copy(isTrackingSteps = true), SettingsActions()) }
        shootAt("settings_end_dark", "Version")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `settings, small phone, large letters`() {
        show { SettingsContent(state, SettingsActions()) }
        shootAt("settings_large", "Allergens and diet")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `settings, small phone, large letters, further down`() {
        show(dark = true) { SettingsContent(state, SettingsActions()) }
        shootAt("settings_large_map", "Delete my step data")
    }

    @Test fun `spending limit with a mistake`() {
        show { SettingsContent(state.copy(limitCents = null), SettingsActions()) }
        compose.onNodeWithText("Spending limit").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("5o")
        compose.onNodeWithText("Save").assertIsDisplayed()
        shoot("settings_limit_error")
    }

    @Test fun `deleting step data`() {
        show { SettingsContent(state.copy(isTrackingSteps = true, isWalking = true), SettingsActions()) }
        compose.onNodeWithText("Delete my step data").performScrollTo().performClick()
        compose.onNodeWithText("Delete your step data?").assertIsDisplayed()
        shoot("settings_delete_steps")
    }

    @Test fun `diet`() {
        showDiet(diet)
        shootAt("diet", "Celery")
    }

    @Test fun `diet, end, dark`() {
        showDiet(diet, dark = true)
        shootAt("diet_end_dark", "Word to avoid")
    }

    @Test fun `diet notice`() {
        showDiet(diet.copy(mustSeeNotice = true))
        compose.onNodeWithText("I understand").assertIsDisplayed()
        shoot("diet_notice")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `diet, small phone, large letters`() {
        showDiet(diet)
        shootAt("diet_large", "Celery")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `diet, small phone, large letters, end`() {
        showDiet(diet, dark = true)
        shootAt("diet_large_end", "Word to avoid")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `diet notice, small phone, large letters`() {
        showDiet(diet.copy(mustSeeNotice = true), dark = true)
        compose.onNodeWithText("I understand").assertIsDisplayed()
        shoot("diet_notice_large")
    }
}
