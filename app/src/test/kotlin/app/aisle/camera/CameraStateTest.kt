package app.aisle.camera

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class CameraStateTest {
    @get:Rule val compose = createComposeRule()

    private class Owner : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
    }

    /** The camera switches it off by itself when it stops, and leaves it off. */
    @Test fun `the torch is off after the app was away`() {
        val owner = Owner()
        val state = CameraState(ApplicationProvider.getApplicationContext())
        compose.setContent { CompositionLocalProvider(LocalLifecycleOwner provides owner) { CameraView(state) } }
        compose.runOnIdle { state.torchIsOn = true }
        compose.runOnIdle {
            assertTrue(state.torchIsOn)
            owner.lifecycle.currentState = Lifecycle.State.CREATED
        }
        compose.runOnIdle { assertFalse(state.torchIsOn) }
    }
}
