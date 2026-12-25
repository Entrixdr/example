package app.aisle.camera

import android.Manifest
import android.app.Application
import android.view.View
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.ui.theme.AisleTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class CameraGateTest {
    @get:Rule val compose = createComposeRule()

    private var answer = {}
    private val refusing = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                answer()
                dispatchResult(requestCode, false)
            }
        }
    }

    private val app: Application = ApplicationProvider.getApplicationContext()

    private fun show() = compose.setContent {
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides refusing) {
            AisleTheme(false) { CameraGate("Compare the prices on a shelf") { Text("The camera") } }
        }
    }

    /** Android says so after one refusal, and no longer after the last one. */
    private fun mayExplain(yes: Boolean) = shadowOf(app.packageManager).setShouldShowRequestPermissionRationale(Manifest.permission.CAMERA, yes)

    @Test fun `closing the question without an answer does not send anyone to the settings`() {
        show()
        compose.onNodeWithText("Allow camera").performClick()
        compose.onNodeWithText("Allow camera").assertIsDisplayed()
        compose.onNodeWithText("Aisle needs the camera", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Allow camera").performClick()
        compose.onNodeWithText("Open the phone’s settings").assertIsDisplayed()
    }

    @Test fun `someone who refused for good before sees where to go after one tap`() {
        show()
        compose.onNodeWithText("Open the phone’s settings").assertDoesNotExist()
        compose.onNodeWithText("Allow camera").performClick()
        compose.onNodeWithText("Allow camera").assertIsDisplayed()
        compose.onNodeWithText("Open the phone’s settings").assertIsDisplayed()
    }

    @Test fun `after the last refusal only the settings help`() {
        mayExplain(true)
        show()
        compose.onNodeWithText("Allow camera").performClick()
        compose.onNodeWithText("Allow camera").assertIsDisplayed()
        answer = { mayExplain(false) }
        compose.onNodeWithText("Allow camera").performClick()
        compose.onNodeWithText("Open the phone’s settings").assertIsDisplayed()
    }

    /** While a screen comes in it is on show but not resumed yet. */
    @Test fun `a camera that was allowed elsewhere is not asked for again while the screen comes back`() {
        val comingIn = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.STARTED }
        }
        val screen = StateRestorationTester(compose)
        screen.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides comingIn) {
                AisleTheme(false) { CameraGate("Compare the prices on a shelf") { Text("The camera") } }
            }
        }
        compose.onNodeWithText("Allow camera").assertIsDisplayed()
        shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
        screen.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Allow camera").assertDoesNotExist()
        compose.onNodeWithText("The camera").assertIsDisplayed()
    }

    @Test @Config(qualifiers = "w320dp-h440dp-320dpi")
    fun `the first line is clear of the clock when the page is taller than the screen`() {
        lateinit var view: View
        compose.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalDensity provides Density(2f, fontScale = 2f)) {
                AisleTheme(false) { CameraNeeded("Compare the prices on a shelf", mustUseSettings = false, {}, {}, "Go to my list" to {}) }
            }
        }
        compose.runOnIdle {
            val clock = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 96, 0, 0)).build()
            ViewCompat.dispatchApplyWindowInsets(view, clock)
        }
        val top = compose.onNodeWithText("Compare the prices on a shelf").getUnclippedBoundsInRoot().top
        assertTrue("$top", top >= 48.dp)
    }

    @Test fun `a phone without a settings page for the app does not crash it`() {
        shadowOf(app).checkActivities(true)
        show()
        repeat(2) { compose.onNodeWithText("Allow camera").performClick() }
        compose.onNodeWithText("Open the phone’s settings").performClick()
        compose.onNodeWithText("Permissions in the phone’s settings", substring = true).assertIsDisplayed()
    }
}
