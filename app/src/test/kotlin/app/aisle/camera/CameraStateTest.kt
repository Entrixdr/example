package app.aisle.camera

import android.app.Application
import android.graphics.BitmapFactory
import android.view.View
import android.view.ViewGroup
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.view.descendants
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.ui.shelf.photoOrNull
import app.aisle.ui.shelf.shootScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLog

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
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

    /** The camera fills its view by drawing a picture that is larger. */
    @Test fun `the picture does not spill out of its box`() {
        lateinit var screen: View
        val state = CameraState(ApplicationProvider.getApplicationContext())
        compose.setContent {
            screen = LocalView.current
            Box(Modifier.fillMaxSize().background(Color.White), Alignment.Center) { CameraView(state, Modifier.size(200.dp, 80.dp)) }
        }
        compose.runOnIdle {
            val view = (screen as ViewGroup).find<PreviewView>()!!
            view.addView(View(view.context).apply { setBackgroundColor(android.graphics.Color.RED); scaleY = 3f })
        }
        compose.waitForIdle()
        shootScreen("camera_in_its_box")
        val picture = BitmapFactory.decodeFile("build/shots/camera_in_its_box.png")
        val red = (0 until picture.height).count { picture.getPixel(picture.width / 2, it) == android.graphics.Color.RED }
        assertEquals(80f * picture.width / screen.width * screen.resources.displayMetrics.density, red.toFloat(), 2f)
    }

    private inline fun <reified T : View> ViewGroup.find(): T? = descendants.filterIsInstance<T>().firstOrNull()

    /** The camera takes one photo at a time, so the next would wait behind the lost one for ever. */
    @Test fun `after a photo that never came the camera starts afresh`() {
        val owner = Owner()
        val state = CameraState(ApplicationProvider.getApplicationContext()) {}
        lateinit var scope: CoroutineScope
        compose.setContent {
            scope = rememberCoroutineScope()
            CompositionLocalProvider(LocalLifecycleOwner provides owner) { CameraView(state) }
        }
        // The log has this line each time the camera is to start for a view without a size.
        fun starts() = compose.runOnIdle { ShadowLog.getLogsForTag("CameraController").count { it.msg.startsWith("PreviewView not attached") } }
        assertEquals(1, starts())
        compose.runOnIdle { scope.launch { state.photoOrNull() } }
        compose.mainClock.advanceTimeBy(20_000)
        assertEquals(2, starts())
    }
}
