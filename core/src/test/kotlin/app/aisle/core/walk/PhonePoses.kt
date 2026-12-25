package app.aisle.core.walk

import kotlin.math.cos
import kotlin.math.sin

internal operator fun Orientation.times(o: Orientation) = Orientation(
    w * o.w - x * o.x - y * o.y - z * o.z,
    w * o.x + x * o.w + y * o.z - z * o.y,
    w * o.y - x * o.z + y * o.w + z * o.x,
    w * o.z + x * o.y - y * o.x + z * o.w,
)

private fun half(degrees: Double) = Math.toRadians(degrees) / 2

internal fun aboutX(degrees: Double) = Orientation(cos(half(degrees)), sin(half(degrees)), 0.0, 0.0)
internal fun aboutY(degrees: Double) = Orientation(cos(half(degrees)), 0.0, sin(half(degrees)), 0.0)
internal fun aboutZ(degrees: Double) = Orientation(cos(half(degrees)), 0.0, 0.0, sin(half(degrees)))

/**
 * Held in front of someone facing [heading] (degrees anticlockwise from the world's x axis).
 * [pitch] 0 is flat with the screen up, 90 is upright with the back of the phone pointing ahead.
 */
internal fun held(heading: Double, pitch: Double = 35.0, roll: Double = 0.0): Orientation =
    aboutZ(heading - 90) * aboutX(pitch) * aboutY(roll)

/** In a pocket of someone facing [heading]; [lie] is how the phone sits in it when they face along the x axis. */
internal fun pocketed(heading: Double, lie: Orientation): Orientation = aboutZ(heading) * lie

/** Feeds a tracker the way a phone does: orientation at 50 Hz, a step every [stepMillis] while walking. */
internal class Script(val tracker: StepTracker = StepTracker(), private val stepMillis: Long = 540) {
    var now = 1_000_000L
        private set
    val events = mutableListOf<MotionEvent>()

    private fun send(event: MotionEvent) {
        events += event
        tracker.add(event)
    }

    fun stand(millis: Long, pose: (Double) -> Orientation) = run {
        for (i in 1..millis / 20) {
            now += 20
            send(MotionEvent.Turned(now, pose(i * 20.0 / millis)))
        }
    }

    /** [pose] gets how far through the walk it is, 0 to 1. */
    fun walk(steps: Int, pose: (Double) -> Orientation) {
        val length = steps * stepMillis
        for (i in 1..length / 20) {
            now += 20
            send(MotionEvent.Turned(now, pose(i * 20.0 / length)))
            if (i * 20 % stepMillis == 0L) send(MotionEvent.Stepped(now))
        }
    }

    fun walkBlind(steps: Int) = repeat(steps) {
        now += stepMillis
        send(MotionEvent.Stepped(now))
    }
}

internal val StepTracker.x get() = here!!.x
internal val StepTracker.y get() = here!!.y
