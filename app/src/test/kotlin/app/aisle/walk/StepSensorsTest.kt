package app.aisle.walk

import android.app.Application
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorManager
import androidx.test.core.app.ApplicationProvider
import app.aisle.core.walk.MotionEvent
import app.aisle.core.walk.Orientation
import app.aisle.core.walk.StepTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowPowerManager
import org.robolectric.shadows.ShadowSensor
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class StepSensorsTest {
    private val app: Context = ApplicationProvider.getApplicationContext()
    private val manager = app.getSystemService(SensorManager::class.java)
    private val second = 1_000_000_000L

    private fun Orientation.asFloats() = floatArrayOf(w.toFloat(), x.toFloat(), y.toFloat(), z.toFloat())

    private fun vectorOf(degrees: Double, x: Double, y: Double, z: Double): FloatArray {
        val half = Math.toRadians(degrees) / 2
        return floatArrayOf((sin(half) * x).toFloat(), (sin(half) * y).toFloat(), (sin(half) * z).toFloat(), cos(half).toFloat())
    }

    @Test
    fun `the orientation is the one Android makes of a rotation vector, with and without its fourth number`() {
        val random = Random(1)
        repeat(200) {
            val axis = List(3) { random.nextDouble(-1.0, 1.0) }
            val size = kotlin.math.sqrt(axis.sumOf { it * it })
            val four = vectorOf(random.nextDouble(0.0, 180.0), axis[0] / size, axis[1] / size, axis[2] / size)
            for (vector in listOf(four, four.copyOf(3))) {
                val android = FloatArray(4)
                SensorManager.getQuaternionFromVector(android, vector)
                assertEquals(android.toList(), orientationOf(vector).asFloats().toList())
            }
        }
        assertEquals("rounding can take three numbers past one", 0.0, orientationOf(floatArrayOf(0.8f, 0.6f, 0.001f)).w, 0.0)
    }

    /** [v] in phone axes, turned into world axes as WalkTypes says an orientation does. */
    private fun Orientation.turn(v: List<Double>): List<Double> {
        val (a, b, c) = v
        val dot = 2 * (x * a + y * b + z * c)
        val own = w * w - x * x - y * y - z * z
        return listOf(
            own * a + dot * x + 2 * w * (y * c - z * b),
            own * b + dot * y + 2 * w * (z * a - x * c),
            own * c + dot * z + 2 * w * (x * b - y * a),
        )
    }

    @Test
    fun `an orientation turns phone axes into a level world with z up, like Android's own matrix`() {
        val axes = listOf(listOf(1.0, 0.0, 0.0), listOf(0.0, 1.0, 0.0), listOf(0.0, 0.0, 1.0))
        for (vector in listOf(vectorOf(90.0, 1.0, 0.0, 0.0), vectorOf(40.0, 0.6, 0.0, 0.8), vectorOf(200.0, 0.0, 0.8, 0.6))) {
            val matrix = FloatArray(9)
            SensorManager.getRotationMatrixFromVector(matrix, vector)
            for ((column, axis) in axes.withIndex()) {
                val turned = orientationOf(vector).turn(axis)
                for (row in 0..2) assertEquals(matrix[3 * row + column].toDouble(), turned[row], 1e-5)
            }
        }
        val top = orientationOf(vectorOf(90.0, 1.0, 0.0, 0.0)).turn(axes[1])
        assertEquals("the top of a phone that stands upright points at the ceiling", 1.0, top[2], 1e-6)
    }

    @Test
    fun `someone who walks the way their phone points is followed that way`() {
        val tracker = StepTracker()
        // Held at 40 degrees, turned a quarter to the left: they walk along minus x.
        val pitch = orientationOf(vectorOf(40.0, 1.0, 0.0, 0.0))
        val turn = orientationOf(vectorOf(90.0, 0.0, 0.0, 1.0))
        val held = Orientation(
            turn.w * pitch.w - turn.z * pitch.z, turn.w * pitch.x - turn.z * pitch.y,
            turn.w * pitch.y + turn.z * pitch.x, turn.w * pitch.z + turn.z * pitch.w,
        )
        for (at in 0L..15_000L step 20) {
            tracker.add(MotionEvent.Turned(at, held))
            if (at > 0 && at % 500 == 0L) tracker.add(MotionEvent.Stepped(at))
        }
        val here = tracker.here!!
        assertTrue("$here", here.x < -15 && abs(here.y) < 2)
    }

    private var wall = 1_700_000_000_000L
    private var sinceStart = 500_000 * second
    private var awake = 90_000 * second
    private val clock = EventClock({ wall }, { sinceStart }, { awake })

    private fun pass(millis: Long) {
        wall += millis
        sinceStart += millis * 1_000_000
        awake += millis * 1_000_000
    }

    @Test
    fun `event times become wall-clock times whichever clock the phone stamps them with`() {
        assertEquals(wall, clock.millisOf(sinceStart))
        assertEquals("a late step", wall - 1_900, clock.millisOf(sinceStart - 1_900_000_000))
        assertEquals("sleep left out", wall - 15, clock.millisOf(awake - 15_000_000))
        assertEquals("counted from 1970", wall - 15, clock.millisOf((wall - 15) * 1_000_000))
        assertEquals("read a moment later than it was stamped", wall, clock.millisOf(sinceStart + 1_000_000))
    }

    @Test
    fun `right after the phone started, stamps that leave out sleep are not taken for late ones`() {
        sinceStart = 60 * second
        awake = 57 * second
        assertEquals(wall - 20, clock.millisOf(awake - 20_000_000))
        assertEquals(wall - 20, clock.millisOf(sinceStart - 20_000_000))
    }

    @Test
    fun `stamps from nowhere in particular are timed by the quickest arrival`() {
        val nowhere = -7_000_000 * second
        fun stamp() = nowhere + sinceStart
        val slow = stamp()
        pass(300)
        assertEquals("nothing known yet", wall, clock.millisOf(slow))
        val quick = stamp()
        pass(10)
        assertEquals(wall, clock.millisOf(quick))
        val late = stamp()
        pass(1_500)
        assertEquals(wall - 1_500, clock.millisOf(late), 11)
        pass(3_600_000)
        assertEquals(wall, clock.millisOf(stamp()), 11)
    }

    private fun assertEquals(expected: Long, actual: Long, within: Long) = assertTrue("$expected but was $actual", abs(expected - actual) <= within)

    private fun add(type: Int): Sensor = ShadowSensor.newInstance(type).also { shadowOf(manager).addSensor(it) }

    private fun send(sensor: Sensor, vararg values: Float) {
        val event: SensorEvent = SensorEventBuilder.newBuilder().setSensor(sensor).setValues(values)
            .setTimestamp(android.os.SystemClock.elapsedRealtimeNanos()).build()
        shadowOf(manager).sendSensorEventToListeners(event)
    }

    @Test
    fun `a phone without a step detector or without turn sensors cannot track`() {
        assertFalse(PhoneStepSensors(app) { 5 }.arePresent)
        add(Sensor.TYPE_STEP_DETECTOR)
        assertFalse(PhoneStepSensors(app) { 5 }.arePresent)
        runBlocking { PhoneStepSensors(app) { 5 }.events().collect { error("nothing can come") } }
        assertNull(ShadowPowerManager.getLatestWakeLock())
        add(Sensor.TYPE_GAME_ROTATION_VECTOR)
        assertTrue(PhoneStepSensors(app) { 5 }.arePresent)
    }

    @Test
    fun `it listens and keeps the phone awake only while someone collects`() {
        val steps = add(Sensor.TYPE_STEP_DETECTOR)
        val turns = add(Sensor.TYPE_GAME_ROTATION_VECTOR)
        val heard = CopyOnWriteArrayList<MotionEvent>()
        val listening = CoroutineScope(Dispatchers.Default + Job()).launch { PhoneStepSensors(app) { 5_000 }.events().collect { heard += it } }
        until { shadowOf(manager).listeners.isNotEmpty() && ShadowPowerManager.getLatestWakeLock()?.isHeld == true }
        send(turns, 0f, 0f, 0f, 1f)
        send(steps, 1f)
        until { heard.size == 2 }
        assertEquals(listOf(MotionEvent.Turned(5_000, Orientation(1.0, 0.0, 0.0, 0.0)), MotionEvent.Stepped(5_000)), heard.toList())
        runBlocking { listening.cancelAndJoin() }
        assertTrue(shadowOf(manager).listeners.isEmpty())
        assertFalse(ShadowPowerManager.getLatestWakeLock().isHeld)
    }

    private fun until(what: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!what()) {
            check(System.currentTimeMillis() < end) { "never happened" }
            Thread.sleep(5)
        }
    }
}
