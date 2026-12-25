package app.aisle.core.walk

import java.lang.management.ManagementFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.atan2
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

class StepTrackerTest {
    private val step = 0.65

    /** Upright in the pocket, head down, screen towards the leg, and turned any old way. */
    private val pocket = aboutZ(77.0) * aboutX(-96.0) * aboutY(8.0)

    private fun assertAt(x: Double, y: Double, tracker: StepTracker, within: Double) {
        val off = hypot(tracker.x - x, tracker.y - y)
        assertTrue("expected ($x, $y), was (${tracker.x}, ${tracker.y})", off <= within)
    }

    @Test fun `nothing is known before the first event`() {
        assertNull(StepTracker().here)
        assertTrue(StepTracker().path.isEmpty())
    }

    @Test fun `tracking starts at the origin with no drift`() {
        val script = Script()
        script.stand(200) { held(90.0) }
        assertEquals(WalkPoint(1_000_020L, 0.0, 0.0, 0.0), script.tracker.here)
        assertEquals(1, script.tracker.path.size)
    }

    @Test fun `walking goes where the phone points, however far it is tilted back`() {
        for (pitch in listOf(0.0, 35.0, 60.0, 90.0)) {
            val script = Script()
            script.walk(20) { held(0.0, pitch) }
            assertAt(20 * step, 0.0, script.tracker, 0.1)
        }
    }

    @Test fun `a longer step gives a longer path`() {
        val script = Script(StepTracker(0.8))
        script.walk(10) { held(90.0) }
        assertAt(0.0, 8.0, script.tracker, 0.1)
    }

    @Test fun `a walk around a block ends where it began`() {
        val script = Script()
        for (heading in listOf(90.0, 0.0, -90.0, -180.0)) {
            script.walk(15) { held(heading) }
            script.stand(600) { held(heading - 90 * it) }
        }
        assertAt(0.0, 0.0, script.tracker, 1.0)
        val points = script.tracker.path
        assertEquals(15 * step, points.maxOf { it.x } - points.minOf { it.x }, 1.0)
        assertEquals(15 * step, points.maxOf { it.y } - points.minOf { it.y }, 1.0)
        assertTrue("turned right, so the path must lie to the right", points.maxOf { it.x } > 8)
    }

    @Test fun `body sway does not bend or shorten the path`() {
        val script = Script()
        script.walk(40) { held(90.0 + 12 * sin(it * 40 * PI), 35.0) }
        assertAt(0.0, 40 * step, script.tracker, 0.4)
    }

    @Test fun `turning the phone to a shelf while standing does not turn the path`() {
        val script = Script()
        script.walk(10) { held(90.0) }
        script.stand(500) { held(90.0 - 90 * it, 35 + 50 * it) }
        script.stand(4_000) { held(0.0, 85.0) }
        script.stand(500) { held(90.0 * it, 85 - 50 * it) }
        script.walk(10) { held(90.0) }
        assertAt(0.0, 20 * step, script.tracker, 0.5)
    }

    @Test fun `a phone read at a steep angle leads the way from shelf to shelf`() {
        for (steep in listOf(50.0, 58.0, 63.0)) {
            val script = Script()
            // Each shelf, the way they leave it and how far the phone leans while they walk there. The walk starts at a shelf.
            val legs = listOf(Triple(90.0, 15.0, steep), Triple(-80.0, 100.0, 40.0), Triple(10.0, -120.0, steep), Triple(180.0, 60.0, steep))
            val went = legs.map { (shelf, leaves, pitch) ->
                script.stand(3_000) { held(shelf, 88.0) }
                val from = script.tracker.here!!
                script.walk(10) { part ->
                    val done = (part * 12).coerceAtMost(1.0)
                    held(shelf + foldDegrees(leaves - shelf) * done, 88 + (pitch - 88) * done)
                }
                Math.toDegrees(atan2(script.tracker.y - from.y, script.tracker.x - from.x))
            }
            for ((i, leg) in legs.withIndex()) {
                assertEquals("way ${i + 1} at $steep: $went", 0.0, foldDegrees(went[i] - went[0] - (leg.second - legs[0].second)), 15.0)
            }
        }
    }

    private fun foldDegrees(angle: Double) = Math.toDegrees(foldAngle(Math.toRadians(angle)))

    @Test fun `the path keeps its direction when the phone goes into a pocket and back`() {
        val script = Script()
        script.walk(10) { held(90.0) }
        script.walk(20) { pocketed(90.0, pocket) }
        script.walk(10) { held(90.0) }
        assertAt(0.0, 40 * step, script.tracker, 1.0)
    }

    @Test fun `turns are measured in a pocket`() {
        for (lie in listOf(pocket, aboutZ(200.0) * aboutX(80.0), aboutZ(-50.0) * aboutY(85.0), aboutX(180.0))) {
            val script = Script()
            script.walk(10) { held(90.0) }
            script.walk(10) { pocketed(90.0, lie) }
            script.stand(600) { pocketed(90.0 - 90 * it, lie) }
            script.walk(20) { pocketed(0.0, lie) }
            assertAt(20 * step, 20 * step, script.tracker, 1.6)
        }
    }

    @Test fun `a swinging leg does not turn the path`() {
        val script = Script()
        script.walk(10) { held(90.0) }
        script.walk(40) { pocketed(90.0, aboutY(18 * sin(it * 40 * PI)) * pocket) }
        assertAt(0.0, 50 * step, script.tracker, 1.5)
    }

    @Test fun `someone who puts the phone away at a shelf and carries on goes the same way`() {
        val script = Script()
        script.walk(10) { held(90.0) }
        script.stand(400) { held(90.0 - 80 * it) }
        script.stand(3_000) { held(10.0) }
        script.stand(1_500) { pocketed(10.0, pocket) }
        script.stand(600) { pocketed(10.0 + 80 * it, pocket) }
        script.walk(10) { pocketed(90.0, pocket) }
        assertAt(0.0, 20 * step, script.tracker, 1.0)
    }

    @Test fun `the phone coming back out confirms the way or puts it in doubt`() {
        val lie = aboutX(-131.0) * aboutZ(150.0) * held(0.0)
        fun doubt(turnedMeanwhile: Double): Double {
            val script = Script()
            script.walk(10) { held(90.0) }
            script.stand(3_000) { held(90.0) }
            script.stand(1_000) { pocketed(90.0 - turnedMeanwhile * it, aboutX(-131 * it) * aboutZ(150 * it) * held(0.0)) }
            script.walk(20) { pocketed(90.0 - turnedMeanwhile, lie) }
            val put = script.tracker.here!!.driftMetres
            script.walk(4) { held(90.0 - turnedMeanwhile) }
            return script.tracker.here!!.driftMetres / put
        }
        assertTrue("${doubt(0.0)}", doubt(0.0) < 1)
        assertTrue("${doubt(90.0)}", doubt(90.0) > 1.2)
    }

    @Test fun `someone who turns round at a shelf goes back the way they came`() {
        val script = Script()
        script.walk(20) { held(90.0) }
        script.stand(500) { held(90.0 - 90 * it) }
        script.stand(4_000) { held(0.0) }
        script.stand(1_500) { pocketed(0.0, pocket) }
        script.stand(600) { pocketed(-90 * it, pocket) }
        script.walk(20) { pocketed(-90.0, pocket) }
        assertAt(0.0, 0.0, script.tracker, 1.5)
    }

    @Test fun `a phone that was in a pocket from the start lines up with the walk after it`() {
        val script = Script()
        script.walk(12) { pocketed(90.0, pocket) }
        script.walk(12) { held(90.0) }
        script.walk(12) { pocketed(90.0, pocket) }
        assertEquals(36 * step, hypot(script.tracker.x, script.tracker.y), 0.6)
    }

    @Test fun `steps that arrive late and out of order give the same path`() {
        val random = Random(3)
        val script = Script()
        script.walk(12) { held(90.0) }
        script.stand(500) { held(90.0 - 90 * it) }
        script.walk(12) { held(0.0) }
        val late = StepTracker()
        script.events
            .sortedBy { if (it is MotionEvent.Stepped) it.atMillis + random.nextLong(0, 1_900) else it.atMillis }
            .forEach(late::add)
        assertEquals(script.tracker.path.size, late.path.size)
        assertEquals(script.tracker.path.map { it.atMillis }, late.path.map { it.atMillis })
        assertAt(script.tracker.x, script.tracker.y, late, step)
    }

    @Test fun `steps without a direction add doubt and not a guess`() {
        val script = Script()
        script.walk(10) { held(90.0) }
        val before = script.tracker.here!!
        script.walkBlind(3)
        val at = script.tracker.path.size
        script.walkBlind(17)
        val points = script.tracker.path
        assertEquals(points[at].x, script.tracker.x, 1e-9)
        assertEquals(points[at].y, script.tracker.y, 1e-9)
        assertTrue(script.tracker.here!!.driftMetres > before.driftMetres + 15 * step)

        script.walk(10) { held(0.0) }
        assertEquals(points[at].x + 10 * step, script.tracker.x, 0.8)
    }

    @Test fun `steps before any orientation stay at the origin`() {
        val script = Script()
        script.walkBlind(5)
        assertAt(0.0, 0.0, script.tracker, 0.0)
        assertTrue(script.tracker.here!!.driftMetres > 2)
    }

    @Test fun `drift grows with steps, with time and with turns`() {
        fun drift(build: Script.() -> Unit) = Script().apply(build).tracker.here!!.driftMetres
        val short = drift { walk(20) { held(90.0) } }
        val long = drift { walk(80) { held(90.0) } }
        val slow = drift {
            walk(10) { held(90.0) }
            stand(300_000) { held(90.0) }
            walk(10) { held(90.0) }
        }
        val winding = drift { walk(20) { held(90 + 720 * it) } }
        assertTrue("$short then $long", long > 1.5 * short)
        assertTrue("$short then $slow", slow > 1.1 * short)
        assertTrue("$short then $winding", winding > short)

        val script = Script()
        script.walk(50) { held(400 * it) }
        script.walkBlind(5)
        script.walk(5) { held(40.0) }
        assertTrue(script.tracker.path.zipWithNext().all { (a, b) -> b.driftMetres > a.driftMetres })
    }

    @Test fun `duplicate steps and impossible rates are ignored`() {
        val script = Script()
        script.walk(10) { held(90.0) }
        val points = script.tracker.path
        for (point in points.drop(1).takeLast(4)) {
            script.tracker.add(MotionEvent.Stepped(point.atMillis))
            script.tracker.add(MotionEvent.Stepped(point.atMillis + 120))
            script.tracker.add(MotionEvent.Stepped(point.atMillis - 200))
        }
        assertEquals(points, script.tracker.path)
    }

    @Test fun `one event from another time is ignored`() {
        val day = 24 * 3_600_000L
        for (jump in listOf(-day, day)) {
            val script = Script()
            script.walk(10) { held(90.0) }
            script.tracker.add(MotionEvent.Stepped(script.now + jump))
            script.tracker.add(MotionEvent.Turned(script.now + jump, held(0.0)))
            script.walk(10) { held(90.0) }
            assertAt(0.0, 20 * step, script.tracker, 0.5)
            assertEquals(21, script.tracker.path.size)
        }
    }

    @Test fun `tracking goes on after the clock is changed`() {
        for (jump in listOf(-3_600_000L, 3_600_000L)) {
            val script = Script()
            script.walk(10) { held(90.0) }
            val later = Script(StepTracker())
            later.walk(20) { held(90.0) }
            later.events.forEach {
                val at = it.atMillis + 60_000 + jump
                script.tracker.add(if (it is MotionEvent.Turned) it.copy(atMillis = at) else MotionEvent.Stepped(at))
            }
            assertAt(0.0, 30 * step, script.tracker, 1.5)
            assertTrue(script.tracker.path.zipWithNext().all { (a, b) -> b.atMillis > a.atMillis })
        }
    }

    @Test fun `broken orientations never reach the path`() {
        val nan = Double.NaN
        val script = Script()
        script.walk(10) { held(90.0) }
        for (broken in listOf(
            Orientation(nan, 0.0, 0.0, 0.0), Orientation(0.0, 0.0, 0.0, 0.0),
            Orientation(Double.POSITIVE_INFINITY, 0.0, 1.0, 0.0), Orientation(1.0, nan, nan, nan),
            Orientation(1e300, 1e300, 0.0, 0.0),
        )) script.tracker.add(MotionEvent.Turned(script.now + 5, broken))
        script.walk(10) { val o = held(90.0); Orientation(o.w * 3, o.x * 3, o.y * 3, o.z * 3) }
        assertAt(0.0, 20 * step, script.tracker, 0.3)
    }

    @Test fun `random input never gives NaN or a path out of order`() {
        repeat(200) { seed ->
            val random = Random(seed)
            val tracker = StepTracker()
            fun number() = when (random.nextInt(12)) {
                0 -> Double.NaN
                1 -> 0.0
                2 -> 1e200
                else -> random.nextDouble(-1.0, 1.0)
            }
            var at = 0L
            repeat(3_000) {
                at += random.nextLong(-30, 60)
                if (random.nextInt(300) == 0) at += random.nextLong(-10_000_000, 10_000_000)
                if (random.nextInt(2_000) == 0) at = if (random.nextBoolean()) Long.MAX_VALUE - 100_000 else Long.MIN_VALUE + 100_000
                tracker.add(
                    if (random.nextInt(8) == 0) MotionEvent.Stepped(at)
                    else MotionEvent.Turned(at, Orientation(number(), number(), number(), number())),
                )
            }
            val path = tracker.path
            assertTrue(path.all { it.x.isFinite() && it.y.isFinite() && it.driftMetres.isFinite() })
            assertTrue(path.zipWithNext().all { (a, b) -> b.atMillis > a.atMillis && b.driftMetres >= a.driftMetres })
            assertTrue(path.zipWithNext().all { (a, b) -> abs(hypot(b.x - a.x, b.y - a.y)) < step + 1e-6 })
        }
    }

    @Test fun `an hour of events takes no time`() {
        val tracker = StepTracker()
        val began = cpuNanos()
        for (i in 0 until 180_000L) {
            tracker.add(MotionEvent.Turned(i * 20, held(i / 100.0)))
            if (i % 27 == 0L) tracker.add(MotionEvent.Stepped(i * 20))
        }
        val millis = (cpuNanos() - began) / 1_000_000
        assertTrue("$millis ms", millis < 2_000)
    }
}

/** Processor time of this thread, so that a busy machine does not fail a test of speed. */
private fun cpuNanos() = ManagementFactory.getThreadMXBean().currentThreadCpuTime
