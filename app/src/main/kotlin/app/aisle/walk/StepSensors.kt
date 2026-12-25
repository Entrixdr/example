package app.aisle.walk

import app.aisle.core.walk.MotionEvent
import app.aisle.core.walk.Orientation
import kotlinx.coroutines.flow.Flow
import kotlin.math.sqrt

/** Where steps and turns come from. */
interface StepSensors {
    /** False on phones that cannot count steps or feel turns. */
    val arePresent: Boolean

    /** Listens for as long as it is collected. Ends by itself when the phone does not let the app listen. */
    fun events(): Flow<MotionEvent>
}

/** The same sum as SensorManager.getQuaternionFromVector: x, y and z first, then w on phones that report it. */
internal fun orientationOf(rotationVector: FloatArray): Orientation {
    val (x, y, z) = rotationVector
    val w = if (rotationVector.size >= 4) rotationVector[3] else sqrt((1 - x * x - y * y - z * z).coerceAtLeast(0f))
    return Orientation(w.toDouble(), x.toDouble(), y.toDouble(), z.toDouble())
}

/**
 * Turns the time stamps of sensor events into the wall-clock times that sightings are stored with. Stamps should count
 * the nanoseconds since the phone started, but some phones leave out the time it slept, some count from 1970, and a few
 * from nowhere in particular. Use one for each sensor.
 */
internal class EventClock(
    private val wallMillis: () -> Long,
    private val sinceStartNanos: () -> Long,
    private val awakeNanos: () -> Long,
) {
    /** What to add to a stamp that counts from nowhere in particular to get [sinceStartNanos]. */
    private var shift: Long? = null

    fun millisOf(stampNanos: Long): Long {
        val now = wallMillis()
        // An event cannot come from the future, so of all clocks that fit, the one that makes it youngest is the right one.
        val age = listOf(sinceStartNanos(), awakeNanos(), now * NANOS).map { it - stampNanos }.filter(::isPossible).minOrNull()
            ?: ageByArrival(stampNanos)
        return now - age.coerceAtLeast(0) / NANOS
    }

    /** Takes the event that came through fastest so far for one that took no time at all. */
    private fun ageByArrival(stampNanos: Long): Long {
        val sinceStart = sinceStartNanos()
        shift?.let { known -> (sinceStart - known - stampNanos).takeIf { it in 0..LATEST }?.let { return it } }
        shift = sinceStart - stampNanos
        return 0
    }

    private fun isPossible(age: Long) = age in -EARLIEST..LATEST

    private companion object {
        const val NANOS = 1_000_000L

        /** The two clocks are not read at quite the same moment. */
        const val EARLIEST = 50 * NANOS
        const val LATEST = 10_000 * NANOS
    }
}
