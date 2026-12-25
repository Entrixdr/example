package app.aisle.core.walk

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Android documents the game rotation vector as the turn that takes the phone from lying face up with its top to y
 * (north) to where it is now, in a world with z up. The quaternions here are worked out by hand from that sentence.
 */
class OrientationConventionTest {
    private val half = sqrt(0.5)

    private val flatNorth = Orientation(1.0, 0.0, 0.0, 0.0)
    private val flatEast = Orientation(half, 0.0, 0.0, -half)
    private val uprightCameraNorth = Orientation(half, half, 0.0, 0.0)
    private val uprightCameraEast = Orientation(0.5, 0.5, -0.5, -0.5)
    private val uprightCameraWest = Orientation(0.5, 0.5, 0.5, 0.5)

    /** Walks [steps] steps with the phone held as [holding] and gives the compass-style bearing: 0 north, 90 east. */
    private fun bearing(steps: Int = 10, holding: Orientation): Double {
        val tracker = StepTracker()
        tracker.walk(holding, 1000, steps)
        val here = tracker.here!!
        return Math.toDegrees(atan2(here.x, here.y))
    }

    private fun StepTracker.walk(holding: Orientation, from: Long, steps: Int): Long {
        var now = from
        repeat(steps * 25) {
            add(MotionEvent.Turned(now, holding))
            if (it % 25 == 24) add(MotionEvent.Stepped(now - 10))
            now += 20
        }
        return now
    }

    private fun assertBearing(expected: Double, actual: Double) {
        val off = abs((actual - expected + 540) % 360 - 180)
        assertEquals("bearing $actual, expected $expected", 0.0, off, 1.0)
    }

    @Test
    fun `my hand-worked quaternions point the phone where they say`() {
        fun check(q: Orientation, top: Triple<Double, Double, Double>, back: Triple<Double, Double, Double>) {
            val t = Quat.turn(q, 0.0, 1.0, 0.0)
            val b = Quat.turn(q, 0.0, 0.0, -1.0)
            listOf(t.first - top.first, t.second - top.second, t.third - top.third, b.first - back.first, b.second - back.second, b.third - back.third)
                .forEach { assertEquals(0.0, it, 1e-9) }
        }
        check(flatNorth, Triple(0.0, 1.0, 0.0), Triple(0.0, 0.0, -1.0))
        check(flatEast, Triple(1.0, 0.0, 0.0), Triple(0.0, 0.0, -1.0))
        check(uprightCameraNorth, Triple(0.0, 0.0, 1.0), Triple(0.0, 1.0, 0.0))
        check(uprightCameraEast, Triple(0.0, 0.0, 1.0), Triple(1.0, 0.0, 0.0))
        check(uprightCameraWest, Triple(0.0, 0.0, 1.0), Triple(-1.0, 0.0, 0.0))
    }

    @Test
    fun `flat with the top to the north walks north`() = assertBearing(0.0, bearing(holding = flatNorth))

    @Test
    fun `flat with the top to the east walks east`() = assertBearing(90.0, bearing(holding = flatEast))

    @Test
    fun `upright with the camera to the east walks east`() = assertBearing(90.0, bearing(holding = uprightCameraEast))

    @Test
    fun `upright with the camera to the west walks west`() = assertBearing(-90.0, bearing(holding = uprightCameraWest))

    @Test
    fun `the same turn written with the opposite sign is the same direction`() {
        val negated = Orientation(-0.5, -0.5, 0.5, 0.5)
        assertBearing(90.0, bearing(holding = negated))
    }

    @Test
    fun `tilted back at 45 degrees walks where it points`() {
        for (east in listOf(0.0, 30.0, 135.0, -100.0)) {
            assertBearing(east, bearing(holding = Quat.product(Quat.z(-east), Quat.x(45.0))))
        }
    }

    @Test
    fun `a phone face down in a bag still follows a right turn`() {
        val bag = Quat.product(Quat.z(-70.0), Quat.y(180.0))
        val tracker = StepTracker()
        var now = tracker.walk(flatNorth, 1000, 8)
        now = tracker.walk(bag, now, 8)
        val corner = tracker.here!!
        assertBearing(0.0, Math.toDegrees(atan2(corner.x, corner.y)))
        for (degrees in 0..90 step 2) {
            tracker.add(MotionEvent.Turned(now, Quat.product(Quat.z(-degrees.toDouble()), bag)))
            now += 20
        }
        tracker.walk(Quat.product(Quat.z(-90.0), bag), now, 10)
        val end = tracker.here!!
        val last = tracker.path[tracker.path.size - 6]
        assertBearing(90.0, Math.toDegrees(atan2(end.x - last.x, end.y - last.y)))
    }

    @Test
    fun `walking on after turning the phone sideways to read a label keeps the direction`() {
        for (side in listOf(90.0, -90.0)) {
            val tracker = StepTracker()
            var now = tracker.walk(Quat.product(Quat.x(50.0)), 1000, 8)
            now = tracker.walk(Quat.product(Quat.x(80.0), Quat.z(side)), now, 10)
            val end = tracker.here!!
            val last = tracker.path[tracker.path.size - 5]
            val bearing = Math.toDegrees(atan2(end.x - last.x, end.y - last.y))
            assertEquals("sideways $side walks $bearing", 0.0, bearing, 15.0)
        }
    }
}
