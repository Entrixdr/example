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
internal fun foldAngle(angle: Double): Double = angle - 2 * PI * Math.rint(angle / (2 * PI))

/**
 * Finds which way someone walks from how their phone is turned.
 *
 * As long as the phone is carried the same way, its yaw about gravity turns with its owner, so the walking direction is
 * that yaw plus an offset. Held in front the offset is known, because the phone points ahead. Anywhere else it is
 * learned by assuming that they kept going, or facing, the same way while they moved the phone there.
 */
internal class WalkingDirection {
    /** [radians] is the walking direction, [variance] the doubt in it beyond what every heading has. */
    class Reading(val radians: Double, val variance: Double)

    /** What was walked from [since] to [until] should have been turned by [radians] more. Its doubt changes too. */
    class Correction(val since: Long, val until: Long, val radians: Double, val oldVariance: Double, val variance: Double)

    private class Axis(val x: Double, val y: Double, val z: Double) {
        fun dot(o: Axis) = x * o.x + y * o.y + z * o.z
        fun angleTo(o: Axis) = acos(dot(o).coerceIn(-1.0, 1.0))
        fun unit(): Axis {
            val length = sqrt(dot(this))
            return if (length > 1e-9) Axis(x / length, y / length, z / length) else FACE
        }

        fun towards(o: Axis, share: Double) = Axis(x + (o.x - x) * share, y + (o.y - y) * share, z + (o.z - z) * share)
    }

    /** The world's axes in phone axes: a phone axis is turned into the world by its dot product with each. */
    private class Attitude(val east: Axis, val north: Axis, val up: Axis) {
        fun yawOf(pointer: Axis) = atan2(north.dot(pointer), east.dot(pointer))
    }

    private enum class Grip { IN_FRONT, FLAT, UPRIGHT, AWAY }

    /** What was known when the phone was last at rest before a move. */
    private class Departure(
        val at: Long,
        /** Where its owner was facing, if the phone pointed ahead. */
        val facing: Double?,
        /** They had been facing that way for a while, so if they stood still it was a shelf. */
        val facedShelf: Boolean,
        val carry: Carry,
        /** The walking direction by how the phone was carried then, if a step had shown it. */
        val heading: Double?,
    )

    /** One way of carrying the phone. */
    private class Carry(
        /** Up in phone axes. */
        var up: Axis,
        val grip: Grip,
        /** The phone's own direction whose yaw is measured. */
        val pointer: Axis,
        val departure: Departure?,
    ) {
        /** Turns yaw into walking direction; null until a step has shown it. */
        var offset: Double? = null
        var variance = 0.0
        var firstYaw: Double? = null
        var restedAt = 0L
        var isChecked = false

        /** Upright is how a phone is held up to a shelf, and also how it stands in a pocket. Nobody walks far like the first. */
        val pointsAhead get() = grip == Grip.IN_FRONT || grip == Grip.FLAT || grip == Grip.UPRIGHT && offset == null
    }

    private class Sample(val at: Long, val attitude: Attitude) {
        /** Null while the phone was being moved. */
        var carry: Carry? = null
        var yaw = 0.0

        /** False when the phone may already have been on its way somewhere else. */
        var calm = false

        fun belongTo(carry: Carry) {
            this.carry = carry
            yaw = attitude.yawOf(carry.pointer)
            calm = attitude.up.angleTo(carry.up) < CALM
        }
    }

    private class Step(val at: Long, val heading: Double?)

    private val samples = arrayOfNulls<Sample>(HISTORY)
    private var sampleCount = 0L
    private val steps = arrayOfNulls<Step>(STEPS)
    private var stepCount = 0L

    private var lastAt = 0L
    private var smoothUp: Axis? = null
    private var slowUp = FACE
    private var carry: Carry? = null
    private var movingSince: Long? = null

    /** Where up was when the phone last came to rest, and since when. */
    private var restUp = FACE
    private var restSince = 0L
    private var departure: Departure? = null

    /** What to add to the yaw of a phone held in front. Zero unless the walk began with the phone put away. */
    private var frontOffset: Double? = null

    /** Newest first. */
    private inline fun eachSample(action: (Sample) -> Unit) {
        for (n in 1..minOf(sampleCount, HISTORY.toLong())) action(samples[((sampleCount - n) % HISTORY).toInt()]!!)
    }

    private inline fun eachStep(action: (Step) -> Unit) {
        for (n in 1..minOf(stepCount, STEPS.toLong())) action(steps[((stepCount - n) % STEPS).toInt()]!!)
    }

    /** Forgets when things happened, but not which way they went. */
    fun forgetTimes() {
        val heading = headingBefore(Long.MAX_VALUE)
        sampleCount = 0
        stepCount = 0
        smoothUp = null
        if (heading != null) remember(Step(Long.MIN_VALUE / 2, heading))
    }

    private fun remember(step: Step) {
        steps[(stepCount++ % STEPS).toInt()] = step
    }

    fun turned(at: Long, orientation: Orientation) {
        val attitude = attitudeOf(orientation) ?: return
        val up = attitude.up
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
        if (before == null || up.angleTo(restUp) > AT_REST) {
            restUp = up
            restSince = at
        }
        // Smoothing never gets from one direction to its opposite, as when the phone is turned over.
        if (at - restSince > REST_MILLIS && smoothUp!!.angleTo(restUp) > RESTING) smoothUp = restUp
        followCarry(at, gap)

        val newest = if (sampleCount > 0) samples[((sampleCount - 1) % HISTORY).toInt()] else null
        if (newest != null && at - newest.at < HISTORY_STEP_MILLIS) return
        val sample = Sample(at, attitude)
        samples[(sampleCount++ % HISTORY).toInt()] = sample
        val now = carry!!
        // The smoothed direction lags a sudden move, the raw one swings with every step: a sample has to pass both.
        if (movingSince == null && smoothUp!!.angleTo(now.up) < STEADY && up.angleTo(now.up) < SWINGING) {
            sample.belongTo(now)
            if (now.firstYaw == null) {
                now.firstYaw = sample.yaw
                now.restedAt = at
            }
        }
    }

    private fun attitudeOf(orientation: Orientation): Attitude? {
        val size = with(orientation) { sqrt(w * w + x * x + y * y + z * z) }
        if (!size.isFinite() || size < 1e-6) return null
        val w = orientation.w / size
        val x = orientation.x / size
        val y = orientation.y / size
        val z = orientation.z / size
        return Attitude(
            east = Axis(1 - 2 * (y * y + z * z), 2 * (x * y - w * z), 2 * (x * z + w * y)),
            north = Axis(2 * (x * y + w * z), 1 - 2 * (x * x + z * z), 2 * (y * z - w * x)),
            up = Axis(2 * (x * z - w * y), 2 * (y * z + w * x), 1 - 2 * (x * x + y * y)),
        )
    }

    private fun followCarry(at: Long, gap: Long) {
        val up = smoothUp!!
        val current = carry
        if (current == null) {
            carry = newCarry(up, null)
            return
        }
        val since = movingSince
        if (since == null) {
            val moved = up.angleTo(current.up)
            if (moved > MOVED || moved > MOVED_GRIP && gripOf(up) != current.grip ||
                isTrusted(current) && isUpright(up) || current.grip == Grip.UPRIGHT && isLowered(up)
            ) {
                movingSince = at
                departure = departureFrom(current, at)
            } else {
                // Letting the reference follow slowly is what makes only a quick change count as one.
                current.up = current.up.towards(up, 1 - exp(-gap / 8_000.0)).unit()
            }
            return
        }
        val still = at - restSince > REST_MILLIS
        if (still) {
            smoothUp = restUp
            slowUp = restUp
        }
        if (still || at - since > SETTLE_MILLIS && up.angleTo(slowUp) < STILL || at - since > SETTLE_AT_MOST_MILLIS) {
            val rest = smoothUp!!
            val new = newCarry(rest, departure)
            movingSince = null
            departure = null
            carry = new
            // It takes a moment to be sure that the phone has come to rest. They may have turned in that moment.
            eachSample { sample ->
                if (sample.at < since || sample.attitude.up.angleTo(rest) > RESTING) return
                sample.belongTo(new)
                new.firstYaw = sample.yaw
                new.restedAt = sample.at
            }
        }
    }

    private fun isTrusted(carry: Carry) = carry.grip == Grip.IN_FRONT || carry.grip == Grip.FLAT

    /** Well past where a phone in the hand is, so that one held on the limit does not go back and forth. */
    private fun isUpright(up: Axis) = atan2(up.y, up.z) > FRONT_UNTIL + 0.12

    private fun isLowered(up: Axis) = gripOf(up) == Grip.IN_FRONT && atan2(up.y, up.z) < FRONT_UNTIL - 0.07

    private fun gripOf(up: Axis): Grip {
        val pitch = atan2(up.y, up.z)
        return when {
            abs(up.x) > 0.45 || pitch < -0.26 || pitch > 1.9 -> Grip.AWAY
            pitch > FRONT_UNTIL -> Grip.UPRIGHT
            pitch < 0.21 -> Grip.FLAT
            else -> Grip.IN_FRONT
        }
    }

    private fun departureFrom(old: Carry, at: Long): Departure {
        val left = lastCalm(old, at) ?: return Departure(at, null, false, old, null)
        val facing = if (old.pointsAhead) left.yaw + (old.offset ?: frontOffset ?: 0.0) else null
        val earlier = lastCalm(old, left.at - LOOKED_MILLIS)
        val facedShelf = earlier != null && abs(foldAngle(earlier.yaw - left.yaw)) < AGREE
        return Departure(left.at, facing, facedShelf, old, old.offset?.let { left.yaw + it })
    }

    private fun lastCalm(carry: Carry, until: Long): Sample? {
        eachSample { if (it.at <= until && it.carry === carry && it.calm) return it }
        return null
    }

    private fun newCarry(up: Axis, departure: Departure?): Carry {
        val grip = gripOf(up)
        val new = Carry(up, grip, if (grip == Grip.AWAY) levelAxis(up) else AHEAD, departure)
        if (grip == Grip.IN_FRONT && (frontOffset != null || stepCount == 0L)) {
            new.offset = frontOffset ?: 0.0
            frontOffset = new.offset
        }
        return new
    }

    /** The phone's most level axis, made exactly level. */
    private fun levelAxis(up: Axis): Axis {
        val axis = listOf(Axis(1.0, 0.0, 0.0), Axis(0.0, 1.0, 0.0), FACE).minBy { abs(it.dot(up)) }
        val rise = axis.dot(up)
        return Axis(axis.x - rise * up.x, axis.y - rise * up.y, axis.z - rise * up.z).unit()
    }

    /** The direction of a step taken at [at], averaged since [from]. Null when nothing tells. */
    fun during(from: Long, at: Long): Reading? {
        var seen = false
        var held: Carry? = null
        var east = 0.0
        var north = 0.0
        eachSample { sample ->
            if (sample.at in from..at) {
                seen = true
                if (held == null) held = sample.carry
                if (sample.carry != null && sample.carry === held) {
                    east += cos(sample.yaw)
                    north += sin(sample.yaw)
                }
            }
        }
        // A phone that stopped reporting says nothing. One that is being moved says that they are probably going on.
        val now = held
        val reading = when {
            !seen -> null
            now == null -> departure?.let { expected(it, 0.0) }?.let { (heading, doubt) -> Reading(heading, doubt + MOVING) }
                ?: headingBefore(Long.MAX_VALUE)?.let { Reading(it, MOVING) }
            else -> {
                val yaw = atan2(north, east)
                if (now.offset == null) learnOffset(now, yaw)
                Reading(foldAngle(yaw + now.offset!!), now.variance)
            }
        }
        remember(Step(at, reading?.radians))
        return reading
    }

    /**
     * What the phone shows about the way walked while it was put away, now that it is back in front and points ahead. Once
     * for each such way, as soon as it is clear whether they walk on ([stepped]) or have stopped.
     */
    fun correction(at: Long, stepped: Boolean): Correction? {
        val now = carry
        if (now == null || now.isChecked || movingSince != null) return null
        val before = now.departure ?: return null
        val away = before.carry
        val guessed = before.heading
        val front = frontOffset
        val yaw = now.firstYaw ?: return null
        if (guessed == null || front == null || !now.pointsAhead || away.pointsAhead) {
            now.isChecked = true
            return null
        }
        if (!stepped && at - now.restedAt < PAUSED_MILLIS) return null
        now.isChecked = true
        val off = foldAngle(yaw + front - guessed)
        val doubt = away.variance
        fun turn(radians: Double, variance: Double) = Correction(away.restedAt, before.at, radians, doubt, variance)
        return when {
            abs(off) < AGREE -> {
                val seen = if (stepped && wasWalkingAt(before.at)) WALKED_ON else STOOD
                val share = doubt / (doubt + seen)
                turn(off * share, seen * share)
            }
            // They turned while they moved the phone, at one end of this way or the other. Nothing here says which.
            doubt >= TURNED -> turn(off, CONTRADICTED)
            else -> turn(0.0, CONTRADICTED)
        }
    }

    /** The heading of the last step until [until], or of the oldest one remembered. */
    private fun headingBefore(until: Long): Double? {
        var heading: Double? = null
        eachStep {
            if (it.heading != null) {
                heading = it.heading
                if (it.at <= until) return heading
            }
        }
        return heading
    }

    private fun wasWalkingAt(at: Long): Boolean {
        var next = Long.MAX_VALUE
        eachStep {
            if (it.at <= at) return at - it.at < PAUSED_MILLIS && next - it.at < PAUSED_MILLIS
            next = minOf(next, it.at)
        }
        return false
    }

    private fun learnOffset(carry: Carry, yaw: Double) {
        val turned = foldAngle(yaw - (carry.firstYaw ?: yaw))
        val front = frontOffset?.let { yaw + it }
        val guess = carry.departure?.let { expected(it, turned) }
            ?: headingBefore(Long.MAX_VALUE)?.let { it to UNKNOWN }
        val (heading, doubt) = when {
            guess == null -> yaw to 0.0
            carry.grip == Grip.FLAT && front != null && agree(front, guess.first) -> front to 0.0
            else -> guess
        }
        carry.offset = foldAngle(heading - yaw)
        carry.variance = doubt
        if (isTrusted(carry) && frontOffset == null) frontOffset = carry.offset
    }

    /** Where they are heading and the doubt in it, if they [turned] this far since they put the phone where it is. */
    private fun expected(from: Departure, turned: Double): Pair<Double, Double>? {
        val walked = headingBefore(from.at)
        val facing = from.facing?.let { it + turned }
        return when {
            walked == null -> facing?.let { it to STOOD }
            wasWalkingAt(from.at) -> walked + turned to WALKED_ON
            facing == null -> walked to UNKNOWN
            // The aisle they came along is a better guide than where the phone happened to point.
            agree(facing, walked) -> walked to STOOD
            agree(facing, walked + PI) -> walked + PI to STOOD
            // They would be walking into the shelf they looked at: they had turned the phone and not themselves, or
            // turned back while putting it away.
            from.facedShelf && abs(turned) < AGREE -> walked to UNKNOWN
            else -> facing to TURNED
        }
    }

    private fun agree(a: Double, b: Double) = abs(foldAngle(a - b)) < AGREE

    private companion object {
        /** Out of the glass. */
        val FACE = Axis(0.0, 0.0, 1.0)

        /** Top plus back of the phone: ahead when it lies flat, when it stands upright, and in between. */
        val AHEAD = Axis(0.0, sqrt(0.5), -sqrt(0.5))

        const val HISTORY_STEP_MILLIS = 18L

        /** 3.5 seconds at 50 Hz: a step may be two seconds late and is averaged over more than one. */
        const val HISTORY = 176
        const val STEPS = 10
        const val GAP_MILLIS = 1_000L
        const val PAUSED_MILLIS = 1_300L

        const val MOVED = 35 * PI / 180

        /** Raising the phone from the hand to a shelf can take less than [MOVED]. */
        const val MOVED_GRIP = 22 * PI / 180
        const val STEADY = 25 * PI / 180
        const val SWINGING = 45 * PI / 180
        const val RESTING = 25 * PI / 180
        const val STILL = 10 * PI / 180
        const val CALM = 12 * PI / 180
        const val AT_REST = 5 * PI / 180

        /** Radians of pitch. People read a phone at up to about 70 degrees. Steeper, it may as well stand in a pocket. */
        const val FRONT_UNTIL = 1.35
        const val REST_MILLIS = 300L
        const val SETTLE_MILLIS = 500L
        const val SETTLE_AT_MOST_MILLIS = 2_000L
        const val LOOKED_MILLIS = 2_000L

        const val AGREE = 45 * PI / 180

        // Variances of the heading, in square radians, by how it was found. Measured on simulated walks.
        const val WALKED_ON = 0.25
        const val STOOD = 0.35
        const val MOVING = 0.15
        const val TURNED = 0.8
        const val CONTRADICTED = 0.9
        const val UNKNOWN = 1.5
    }
}
