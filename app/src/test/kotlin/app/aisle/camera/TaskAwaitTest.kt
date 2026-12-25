package app.aisle.camera

import android.app.Application
import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.gms.tasks.TaskCompletionSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class TaskAwaitTest {
    /** The reader works in the memory of the picture: giving that back too early closes the app. */
    @Test fun `a picture is kept until its reader is done, also when the screen has closed`() = runTest {
        val reading = TaskCompletionSource<String>()
        var isGivenBack = false
        var read: String? = null
        val screen = launch {
            try {
                read = reading.task.await()
            } finally {
                isGivenBack = true
            }
        }
        runCurrent()
        screen.cancel()
        runCurrent()
        assertFalse(isGivenBack)

        reading.setResult("5 000 328 741 581")
        shadowOf(Looper.getMainLooper()).idle()
        runCurrent()
        assertTrue(isGivenBack)
        assertTrue(screen.isCancelled)
        assertEquals(null, read)
    }

    @Test fun `what was read and what went wrong reach the caller`() = runTest {
        val good = TaskCompletionSource<String>().apply { setResult("read") }
        val bad = TaskCompletionSource<String>().apply { setException(IllegalStateException("unreadable")) }
        val results = mutableListOf<Result<String>>()
        val asked = launch { listOf(good, bad).forEach { results += runCatching { it.task.await() } } }
        repeat(3) {
            runCurrent()
            shadowOf(Looper.getMainLooper()).idle()
        }
        asked.join()
        assertEquals("read", results[0].getOrNull())
        assertEquals("unreadable", results[1].exceptionOrNull()?.message)
    }
}
