package app.aisle.camera

import android.app.Application
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.ui.theme.AisleTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class CameraGateTest {
    @get:Rule val compose = createComposeRule()

    private val refusing = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                dispatchResult(requestCode, false)
            }
        }
    }

    @Test fun `a phone without a settings page for the app does not crash it`() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).checkActivities(true)
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides refusing) {
                AisleTheme(false) { CameraGate("Compare the prices on a shelf") { Text("The camera") } }
            }
        }
        compose.onNodeWithText("Allow camera").performClick()
        compose.onNodeWithText("Open settings").performClick()
        compose.onNodeWithText("Permissions in the phone's settings", substring = true).assertIsDisplayed()
    }
}
