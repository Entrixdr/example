package app.aisle.camera

import android.app.Application
import android.graphics.Matrix
import android.graphics.RectF
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.core.OcrBox
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class UprightTest {
    private val box = OcrBox(10, 20, 30, 50)

    private fun assertBox(l: Float, t: Float, r: Float, b: Float, actual: RectF) {
        assertEquals(l, actual.left, 0.01f); assertEquals(t, actual.top, 0.01f)
        assertEquals(r, actual.right, 0.01f); assertEquals(b, actual.bottom, 0.01f)
    }

    @Test fun `turning a 200 by 100 buffer upright keeps it in the positive corner`() {
        assertBox(10f, 20f, 30f, 50f, bufferToUpright(200, 100, 0).map(box))
        assertBox(50f, 10f, 80f, 30f, bufferToUpright(200, 100, 90).map(box))
        assertBox(170f, 50f, 190f, 80f, bufferToUpright(200, 100, 180).map(box))
        assertBox(20f, 170f, 50f, 190f, bufferToUpright(200, 100, 270).map(box))
    }

    @Test fun `a box goes from the upright image back through the sensor to the view`() {
        val sensorToBuffer = Matrix().apply { setScale(0.5f, 0.5f) }
        // A portrait view of a landscape sensor, 400 by 200, shown at three times its size and 7 pixels lower.
        val sensorToView = bufferToUpright(400, 200, 90).apply { postScale(3f, 3f); postTranslate(0f, 7f) }
        val onBuffer = bufferToUpright(200, 100, 90)
        val upright = onBuffer.map(box)
        val asBox = OcrBox(upright.left.toInt(), upright.top.toInt(), upright.right.toInt(), upright.bottom.toInt())
        assertBox(300f, 67f, 480f, 187f, uprightToView(onBuffer, sensorToBuffer, sensorToView).map(asBox))
    }
}
