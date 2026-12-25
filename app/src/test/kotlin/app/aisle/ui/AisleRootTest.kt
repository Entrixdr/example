package app.aisle.ui

import android.app.Application
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.core.diet.Allergen
import app.aisle.core.diet.DietProfile
import app.aisle.data.AppContainer
import com.google.mlkit.common.MlKit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w891dp-h411dp-land-mdpi", application = Application::class)
class AisleRootTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `on its side, nothing lies under the phone's own buttons or the camera cut-out`() {
        val container = AppContainer(ApplicationProvider.getApplicationContext<Application>())
        runBlocking {
            container.shopping.addStore("Corner Shop")
            container.shopping.addItem("Milk")
        }
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 48, 0))
            .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(40, 0, 0, 0))
            .build()
        compose.setContent { DeviceConfigurationOverride(DeviceConfigurationOverride.WindowInsets(insets)) { AisleRoot(container) } }
        val edit = hasContentDescription("Change Milk")
        compose.waitUntil(10_000) { compose.onAllNodes(edit).fetchSemanticsNodes().isNotEmpty() }
        for (button in listOf(edit, hasContentDescription("Menu"))) {
            val right = compose.onNode(button).getBoundsInRoot().right
            assertTrue("${button.description} ends at $right", right <= 891.dp - 48.dp)
        }
        assertTrue(compose.onNode(hasContentDescription("Milk", substring = true) and !edit).getBoundsInRoot().left >= 40.dp)
    }

    /** Every page in turn, with the phone turned the one way and the other. */
    private fun everyPageStaysClear(left: Int, right: Int) {
        startMlKit
        val container = AppContainer(ApplicationProvider.getApplicationContext<Application>())
        runBlocking {
            container.shopping.addStore("Corner Shop")
            container.shopping.tick(container.shopping.addItem("Milk"), 120)
            container.shopping.addItem("Bread")
            container.settings.setProfile(DietProfile(setOf(Allergen.MILK), avoidWords = setOf("palm oil")))
            container.settings.setDietNoticeSeen()
        }
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 24, 0, 0))
            .setInsets(if (right == 48) WindowInsetsCompat.Type.navigationBars() else WindowInsetsCompat.Type.displayCutout(), Insets.of(0, 0, right, 0))
            .setInsets(if (right == 48) WindowInsetsCompat.Type.displayCutout() else WindowInsetsCompat.Type.navigationBars(), Insets.of(left, 0, 0, 0))
            .build()
        compose.setContent { DeviceConfigurationOverride(DeviceConfigurationOverride.WindowInsets(insets)) { AisleRoot(container) } }
        val isShown = SemanticsMatcher("has a text or can be tapped") {
            SemanticsProperties.Text in it.config || SemanticsProperties.ContentDescription in it.config || SemanticsActions.OnClick in it.config
        }

        fun check(page: String, landmark: SemanticsMatcher) {
            compose.waitUntil("$page is there", 10_000) { compose.onAllNodes(landmark).fetchSemanticsNodes().isNotEmpty() }
            val outside = compose.onAllNodes(isShown, useUnmergedTree = true).fetchSemanticsNodes()
                .filter { it.boundsInRoot.width > 0 && (it.boundsInRoot.left < left || it.boundsInRoot.right > 891 - right) }
            assertEquals("$page with $left and $right at the sides", emptyList<String>(), outside.map { "${it.config} at ${it.boundsInRoot}" })
        }

        fun tap(what: SemanticsMatcher) = compose.onNode(what and hasClickAction()).performClick()

        check("List", hasContentDescription("Change Milk"))
        for (tab in listOf("Shelf", "Check", "Map")) {
            tap(hasText(tab))
            compose.waitForIdle()
            check(tab, hasText(tab) and isSelected())
        }
        tap(hasText("List"))
        tap(hasContentDescription("Menu"))
        tap(hasText("Check receipt"))
        check("Receipt", hasText("Go back"))
        tap(hasText("Go back"))
        check("List", hasContentDescription("Change Milk"))
        tap(hasContentDescription("Menu"))
        tap(hasText("Settings"))
        check("Settings", hasText("Spending limit"))
        tap(hasText("Allergens and diet"))
        check("Diet", hasText("Peanuts"))
    }

    @Test
    fun `on its side, every page stays clear of buttons on the right and a cut-out on the left`() = everyPageStaysClear(left = 40, right = 48)

    @Test
    fun `on its side the other way, every page stays clear of buttons on the left and a cut-out on the right`() = everyPageStaysClear(left = 48, right = 40)

    private companion object {
        /** The app's own start does this on a phone, and it can only be done once. */
        val startMlKit by lazy { MlKit.initialize(ApplicationProvider.getApplicationContext()) }
    }
}
