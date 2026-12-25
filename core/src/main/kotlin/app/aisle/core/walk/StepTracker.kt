package app.aisle.core.walk

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Follows someone through a shop by dead reckoning: each step moves them [stepLengthMetres] in the direction they were
 * walking when it happened. Feed it events as they arrive. Not safe to use from several threads.
 */
class StepTracker(private val stepLengthMetres: Double = 0.65) {
    init {
        require(stepLengthMetres.isFinite() && stepLengthMetres > 0) { "step length $stepLengthMetres" }
    }

    private val points = ArrayList<WalkPoint>()
    private var startsWithStep = false
    private val direction = WalkingDirection()

    private val headingDoubt = DriftModel.Heading()
    private var blindSteps = 0

    private var newestAt = 0L
    private var clockShift = 0L
    private var strayAt = 0L
    private var strays = 0

    /** Oldest first: where tracking started, then one point per step. A copy, so it stays as it is. */
    val path: List<WalkPoint> get() = points.toList()

    val here: WalkPoint? get() = points.lastOrNull()

    fun add(event: MotionEvent) {
        val at = steadyTime(event.atMillis) ?: return
        if (points.isEmpty()) {
            points += WalkPoint(at, 0.0, 0.0, 0.0)
            startsWithStep = event is MotionEvent.Stepped
            if (startsWithStep) addDoubt(0, stepLengthMetres * stepLengthMetres)
        } else if (event is MotionEvent.Stepped) {
            step(at)
        }
        if (event is MotionEvent.Turned) {
            direction.turned(at, event.orientation)
            direction.correction(at, stepped = false)?.let(::turnBack)
        }
    }

    /**
     * The event's time on a clock that never jumps, or null to ignore the event. A single event far from the others is a
     * glitch; several in a row that agree with each other mean that the clock was changed.
     */
    private fun steadyTime(raw: Long): Long? {
        if (raw !in -LATEST_TIME..LATEST_TIME) return null
        val at = raw + clockShift
        if (points.isEmpty()) newestAt = at
        if (at in newestAt - LATE_MILLIS..newestAt + PAUSE_MILLIS) {
            strays = 0
            newestAt = max(newestAt, at)
            return at
        }
        strays = if (strays > 0 && abs(at - strayAt) <= LATE_MILLIS) strays + 1 else 1
        strayAt = at
        if (strays < STRAYS_TO_BELIEVE) return null
        strays = 0
        if (at < newestAt) clockShift += newestAt + STEP_MILLIS - at
        newestAt = raw + clockShift
        direction.forgetTimes()
        return newestAt
    }

    private fun step(at: Long) {
        var index = points.size
        while (index > 0 && points[index - 1].atMillis > at) index--
        if (index == 0) return
        if (stepTime(index - 1)?.let { at - it < FASTEST_STEP_MILLIS } == true) return
        if (index < points.size && points[index].atMillis - at < FASTEST_STEP_MILLIS) return
        if (at <= points[index - 1].atMillis) return

        val reading = direction.during(strideStart(index, at), at)
        var dx = 0.0
        var dy = 0.0
        val variance: Double
        if (reading == null) {
            // Nobody knows which way these went. If it was all one way, the error is the whole distance.
            blindSteps++
            variance = (2 * blindSteps - 1) * stepLengthMetres * stepLengthMetres
        } else {
            blindSteps = 0
            if (index == points.size) direction.correction(at, stepped = true)?.let(::turnBack)
            dx = stepLengthMetres * cos(reading.radians)
            dy = stepLengthMetres * sin(reading.radians)
            val doubt = headingDoubt.variance((at - points[0].atMillis) / 60_000.0, reading.radians) + reading.variance
            variance = DriftModel.walked(stepLengthMetres, doubt)
        }

        val from = points[index - 1]
        points.add(index, WalkPoint(at, from.x + dx, from.y + dy, from.driftMetres))
        // Steps that happened after this one but arrived before it. There are few: a step is seconds late at most.
        for (i in index + 1 until points.size) points[i] = points[i].run { copy(x = x + dx, y = y + dy) }
        addDoubt(index, variance)
    }

    /** Swings the last stretch round to where it turned out to go. Each stretch is swung once at most. */
    private fun turnBack(correction: WalkingDirection.Correction) {
        var first = points.size
        while (first > 1 && points[first - 1].atMillis > correction.since) first--
        val c = cos(correction.radians)
        val s = sin(correction.radians)
        var old = points[first - 1]
        var new = old
        for (i in first until points.size) {
            val point = points[i]
            var dx = point.x - old.x
            var dy = point.y - old.y
            var variance = point.driftMetres * point.driftMetres - old.driftMetres * old.driftMetres
            if (point.atMillis <= correction.until && (dx != 0.0 || dy != 0.0)) {
                dx = c * dx - s * dy.also { dy = s * dx + c * dy }
                val doubt = DriftModel.headingVariance(stepLengthMetres, variance) - correction.oldVariance + correction.variance
                variance = DriftModel.walked(stepLengthMetres, max(0.0, doubt))
            }
            old = point
            new = WalkPoint(point.atMillis, new.x + dx, new.y + dy, sqrt(new.driftMetres * new.driftMetres + variance))
            points[i] = new
        }
    }

    private fun addDoubt(fromIndex: Int, variance: Double) {
        for (i in fromIndex until points.size) {
            points[i] = points[i].run { copy(driftMetres = sqrt(driftMetres * driftMetres + variance)) }
        }
    }

    private fun stepTime(index: Int): Long? =
        if (index > 0 || index == 0 && startsWithStep) points[index].atMillis else null

    /**
     * Averaging over two steps, left and right, takes out the sway of the body. After standing still only the last
     * moment counts, because before it they were turned to a shelf.
     */
    private fun strideStart(index: Int, at: Long): Long {
        val one = stepTime(index - 1)?.takeIf { at - it < PAUSED_MILLIS } ?: return at - STEP_MILLIS
        val two = stepTime(index - 2)?.takeIf { one - it < PAUSED_MILLIS } ?: return one - STEP_MILLIS
        return max(two, at - LONGEST_STRIDE_MILLIS)
    }

    private companion object {
        const val LATEST_TIME = Long.MAX_VALUE / 4
        const val LATE_MILLIS = 5_000L
        const val PAUSE_MILLIS = 10 * 60_000L
        const val STRAYS_TO_BELIEVE = 3

        const val FASTEST_STEP_MILLIS = 250L
        const val STEP_MILLIS = 400L
        const val PAUSED_MILLIS = 1_000L
        const val LONGEST_STRIDE_MILLIS = 1_400L
    }
}
