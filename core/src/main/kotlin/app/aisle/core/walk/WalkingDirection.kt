package app.aisle.core.walk

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** An angle folded into -180 to 180 degrees, in radians. */
internal fun foldAngle(angle: Double): Double = atan2(sin(angle), cos(angle))

/**
 * Finds which way someone walks from how their phone is turned.
 *
 * As long as the phone is carried the same way, its yaw about gravity turns with its owner, so the walking direction is
 * that yaw plus an offset. Held in front the offset is known, because the phone points ahead. Anywhere else it is
 * learned from the direction they walked in just before the phone was moved there.
 */
internal class WalkingDirection {
    /** [radians] is the walking direction, [variance] the doubt in it beyond what every heading has. */
    class Reading(val radians: Double, val variance: Double)

    private class Axis(val x: Double, val y: Double, val z: Double) {
        fun dot(o: Axis) = x * o.x + y * o.y + z * o.z
        fun angleTo(o: Axis) = acos(dot(o).coerceIn(-1.0, 1.0))
        fun unit(): Axis {
            val length = sqrt(dot(this))
            return if (length > 1e-9) Axis(x / length, y / length, z / length) else UP
        }

        fun towards(o: Axis, share: Double) = Axis(x + (o.x - x) * share, y + (o.y - y) * share, z + (o.z - z) * share)
    }

    /** One way of carrying the phone. [up] is gravity's opposite in phone axes. */
    private class Carry(
        var up: Axis,
        val since: Long,
        /** The phone's own direction whose yaw is measured. */
        val pointer: Axis,
        val grip: Grip,
        /** When the phone was last carried the way before this one. */
        val leftAt: Long,
        /** Where the phone was pointing then, if that said where its owner was facing. */
        val facingBefore: Double?,
    ) {
        /** Turns yaw into walking direction; null until a step has shown it. */
        var offset: Double? = null
        var variance = 0.0
        var firstYaw: Double? = null
    }

    private enum class Grip { IN_FRONT, FLAT, AWAY }

    private val times = LongArray(HISTORY)
    private val yaws = DoubleArray(HISTORY)
    private val carries = arrayOfNulls<Carry>(HISTORY)
    private var newest = -1
    private var stored = 0

    private var lastAt = 0L
    private var smoothUp: Axis? = null
    private var slowUp: Axis = UP
    private var carry: Carry? = null
    private var movingSince: Long? = null

    /** What to add to the yaw of a phone held in front. Zero unless the walk began with the phone put away. */
    private var frontOffset: Double? = null

    private val stepTimes = LongArray(STEPS)
    private val stepHeadings = DoubleArray(STEPS)
    private var steps = 0

    /** Forgets when things happened, but not which way they went. */
    fun forgetTimes() {
        stored = 0
        smoothUp = null
        steps = steps.coerceAtMost(1).also { if (steps > 0) stepHeadings[0] = stepHeadings[(steps - 1) % STEPS] }
        if (steps > 0) stepTimes[0] = Long.MIN_VALUE
    }

    fun turned(at: Long, orientation: Orientation) {
        val size = with(orientation) { sqrt(w * w + x * x + y * y + z * z) }
        if (!size.isFinite() || size < 1e-6) return
        val w = orientation.w / size
        val x = orientation.x / size
        val y = orientation.y / size
        val z = orientation.z / size
        val up = Axis(2 * (x * z - w * y), 2 * (y * z + w * x), 1 - 2 * (x * x + y * y))

        val before = smoothUp
        val gap = at - lastAt
        if (before != null && gap <= 0) return
        lastAt = at
        if (before == null || gap > GAP_MILLIS) {
            smoothUp = up
            slowUp = up
        } else {
            smoothUp = before.towards(up, 1 - exp(-gap / 250.0)).unit()
            slowUp = slowUp.towards(up, 1 - exp(-gap / 600.0)).unit()
        }
        followCarry(at, gap)

        if (stored > 0 && at - times[newest] < HISTORY_STEP_MILLIS) return
        newest = (newest + 1) % HISTORY
        stored = minOf(stored + 1, HISTORY)
        times[newest] = at
        val now = carry
        // The smoothed direction lags a sudden move, the raw one swings with every step: a sample has to pass both.
        val steady = now != null && movingSince == null &&
            smoothUp!!.angleTo(now.up) < STEADY && up.angleTo(now.up) < SWINGING
        carries[newest] = if (steady) now else null
        if (steady) {
            val p = now!!.pointer
            val east = (1 - 2 * (y * y + z * z)) * p.x + 2 * (x * y - w * z) * p.y + 2 * (x * z + w * y) * p.z
            val north = 2 * (x * y + w * z) * p.x + (1 - 2 * (x * x + z * z)) * p.y + 2 * (y * z - w * x) * p.z
            yaws[newest] = atan2(north, east)
            if (now.firstYaw == null) now.firstYaw = yaws[newest]
        }
    }

    private fun followCarry(at: Long, gap: Long) {
        val up = smoothUp!!
        val current = carry
        if (current == null) {
            carry = newCarry(up, at, at)
            return
        }
        val since = movingSince
        if (since == null) {
            // Letting the reference follow slowly is what makes only a quick change count as one.
            if (up.angleTo(current.up) > MOVED) movingSince = at
            else current.up = current.up.towards(up, 1 - exp(-gap / 8_000.0)).unit()
        } else if (at - since > SETTLE_MILLIS && (up.angleTo(slowUp) < STILL || at - since > SETTLE_AT_MOST_MILLIS)) {
            movingSince = null
            carry = newCarry(up, at, since)
        }
    }

    private fun newCarry(up: Axis, at: Long, leftAt: Long): Carry {
        val pitch = atan2(up.y, up.z)
        val grip = when {
            abs(up.x) > 0.45 || pitch < -0.26 || pitch > 1.1 -> Grip.AWAY
            pitch < 0.21 -> Grip.FLAT
            else -> Grip.IN_FRONT
        }
        val facing = carry?.takeIf { it.grip != Grip.AWAY }?.let { old ->
            newestYaw(old, leftAt - UNSURE_BEFORE_MOVE_MILLIS)?.let { yaw -> old.offset?.let { yaw + it } }
        }
        val pointer = if (grip != Grip.AWAY || carry == null && up.dot(AHEAD) < 0.8) AHEAD else levelAxis(up)
        val new = Carry(up, at, pointer, grip, leftAt, facing)
        val front = frontOffset
        if (grip == Grip.IN_FRONT && (front != null || steps == 0)) {
            frontOffset = front ?: 0.0
            new.offset = frontOffset
        }
        return new
    }

    /** The phone's most level axis, made exactly level. */
    private fun levelAxis(up: Axis): Axis {
        val axis = listOf(Axis(1.0, 0.0, 0.0), Axis(0.0, 1.0, 0.0), Axis(0.0, 0.0, 1.0)).minBy { abs(it.dot(up)) }
        val rise = axis.dot(up)
        return Axis(axis.x - rise * up.x, axis.y - rise * up.y, axis.z - rise * up.z).unit()
    }

    private fun newestYaw(of: Carry, until: Long): Double? {
        for (back in 0 until stored) {
            val i = (newest - back + HISTORY) % HISTORY
            if (times[i] <= until && carries[i] === of) return yaws[i]
        }
        return null
    }

    /**
     * The direction of a step taken at [at], averaged since [from]. Null when no orientation arrived in that time.
     * [previousStepAt] tells whether they were walking or standing when the phone was moved.
     */
    fun during(from: Long, at: Long, previousStepAt: Long?): Reading? {
        var seen = false
        var now: Carry? = null
        var sumX = 0.0
        var sumY = 0.0
        var first = at
        for (back in 0 until stored) {
            val i = (newest - back + HISTORY) % HISTORY
            if (times[i] > at) continue
            if (times[i] < from) break
            seen = true
            val held = carries[i] ?: continue
            if (now == null) now = held
            if (held !== now) break
            sumX += cos(yaws[i])
            sumY += sin(yaws[i])
            first = times[i]
        }
        if (!seen) return null
        val held = now
        val yaw = atan2(sumY, sumX)
        val reading = when {
            held == null -> null
            held.offset != null -> Reading(foldAngle(yaw + held.offset!!), held.variance)
            at - first < 250 && at - held.since < 400 -> null
            else -> {
                learnOffset(held, yaw, at, previousStepAt)
                Reading(foldAngle(yaw + held.offset!!), held.variance)
            }
        }
        val result = reading
            ?: headingBefore(Long.MAX_VALUE)?.let { Reading(it, MOVING_VARIANCE) }
            ?: return null
        if (reading != null) {
            stepTimes[steps % STEPS] = at
            stepHeadings[steps % STEPS] = result.radians
            steps++
        }
        return result
    }

    /** The heading of the last step at or before [until], or of the oldest one remembered. */
    private fun headingBefore(until: Long): Double? {
        val oldest = maxOf(0, steps - STEPS)
        for (i in steps - 1 downTo oldest) if (stepTimes[i % STEPS] <= until) return stepHeadings[i % STEPS]
        return if (steps > 0) stepHeadings[oldest % STEPS] else null
    }

    private fun learnOffset(carry: Carry, yaw: Double, at: Long, previousStepAt: Long?) {
        val turnedSince = foldAngle(yaw - (carry.firstYaw ?: yaw))
        val facing = carry.facingBefore?.let { it + turnedSince }
        val before = headingBefore(carry.leftAt - UNSURE_BEFORE_MOVE_MILLIS)
        val keptWalking = previousStepAt != null && carry.leftAt - previousStepAt < 1_300 && at - carry.since < 1_300
        val heading: Double
        when {
            before == null -> {
                heading = facing ?: yaw
                carry.variance = if (facing == null) 0.0 else STANDING_VARIANCE
            }
            carry.grip == Grip.FLAT && frontOffset.let { it != null && abs(foldAngle(yaw + it - before)) < AGREE } ->
                heading = yaw + frontOffset!!
            keptWalking -> {
                heading = before
                carry.variance = WALKING_VARIANCE
            }
            else -> {
                heading = before
                val agrees = facing != null && abs(foldAngle(facing - before)) < AGREE
                carry.variance = if (agrees) STANDING_VARIANCE else UNKNOWN_VARIANCE
            }
        }
        carry.offset = foldAngle(heading - yaw)
        if (carry.grip != Grip.AWAY && frontOffset == null) frontOffset = carry.offset
    }

    private companion object {
        val UP = Axis(0.0, 0.0, 1.0)

        /** Top plus back of the phone: ahead when it lies flat, when it stands upright, and in between. */
        val AHEAD = Axis(0.0, sqrt(0.5), -sqrt(0.5))

        const val HISTORY_STEP_MILLIS = 18L

        /** 3.5 seconds at 50 Hz: a step may be two seconds late and is averaged over more than one. */
        const val HISTORY = 176
        const val STEPS = 8
        const val GAP_MILLIS = 1_000L

        const val MOVED = 35 * PI / 180
        const val STEADY = 25 * PI / 180
        const val SWINGING = 45 * PI / 180
        const val STILL = 10 * PI / 180
        const val SETTLE_MILLIS = 500L
        const val SETTLE_AT_MOST_MILLIS = 2_000L

        /** The phone is already on its way before gravity has moved far enough to tell. */
        const val UNSURE_BEFORE_MOVE_MILLIS = 600L

        const val AGREE = 50 * PI / 180
        const val WALKING_VARIANCE = 0.04
        const val STANDING_VARIANCE = 0.08
        const val MOVING_VARIANCE = 0.15
        const val UNKNOWN_VARIANCE = 1.5
    }
}
