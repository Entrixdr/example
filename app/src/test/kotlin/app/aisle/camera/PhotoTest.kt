package app.aisle.camera

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Rect
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageInfo
import androidx.camera.core.ImageProxy
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.ui.shelf.photoOrNull
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch

/** What becomes of a photo that was asked for. The camera has only so much room, so each one it gives has to be given back. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class PhotoTest {
    private lateinit var answer: ImageCapture.OnImageCapturedCallback
    private val camera = CameraState(ApplicationProvider.getApplicationContext()) { answer = it }

    private class Photo(private val copy: () -> Unit = {}) {
        var isGivenBack = false
        val image: ImageProxy = fake { called ->
            when (called) {
                "toBitmap" -> Bitmap.createBitmap(8, 6, Bitmap.Config.ARGB_8888).also { copy() }
                "getCropRect" -> Rect(0, 0, 8, 6)
                "getImageInfo" -> fake<ImageInfo> { 90 }
                "close" -> isGivenBack = true
                else -> error("$called was not expected")
            }
        }
    }

    /** The size of each photo that came, and null for each that did not. */
    private val taken = mutableListOf<Pair<Int, Int>?>()

    private fun TestScope.take() = launch { taken += camera.photoOrNull()?.let { it.width to it.height } }.also { runCurrent() }

    @Test fun `a photo comes upright and is given back`() = runTest {
        val screen = take()
        val photo = Photo()
        answer.onCaptureSuccess(photo.image)
        screen.join()
        assertEquals(listOf(6 to 8), taken)
        assertTrue(photo.isGivenBack)
    }

    @Test fun `a photo that never comes has not worked, and one that comes too late is given back`() = runTest {
        val screen = take()
        advanceTimeBy(5_000)
        assertFalse("a slow phone gets its time", screen.isCompleted)
        advanceTimeBy(10_000)
        assertTrue(screen.isCompleted)
        assertEquals(listOf(null), taken)

        val late = Photo()
        answer.onCaptureSuccess(late.image)
        assertTrue(late.isGivenBack)
    }

    @Test fun `a photo that comes in the moment the screen closes is given back`() = runTest {
        val screen = take()
        val photo = Photo()
        answer.onCaptureSuccess(photo.image)
        screen.cancel()
        screen.join()
        assertTrue(photo.isGivenBack)
        assertEquals(emptyList<Any>(), taken)
    }

    /** Giving back the memory of a picture under its reader closes the app. */
    @Test fun `a photo is kept while it is read, whatever the time and also when the screen has closed`() = runTest {
        val isRead = CountDownLatch(1)
        val mayEnd = CountDownLatch(1)
        val photo = Photo {
            isRead.countDown()
            mayEnd.await()
        }
        val screen = take()
        answer.onCaptureSuccess(photo.image)
        runCurrent()
        isRead.await()
        advanceTimeBy(60_000)
        assertTrue("the limit is on the camera alone", screen.isActive)
        screen.cancel()
        runCurrent()
        assertFalse(photo.isGivenBack)
        mayEnd.countDown()
        screen.join()
        assertTrue(photo.isGivenBack)
    }
}

/** Answers every call by its name. */
private inline fun <reified T : Any> fake(crossinline answer: (String) -> Any?): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> answer(method.name) } as T
