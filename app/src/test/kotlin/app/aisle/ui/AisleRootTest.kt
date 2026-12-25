package app.aisle.ui

import android.app.Application
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.data.AppContainer
import kotlinx.coroutines.runBlocking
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
}
