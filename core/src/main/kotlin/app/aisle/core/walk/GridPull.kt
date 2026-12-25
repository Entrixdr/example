package app.aisle.core.walk

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Finds how the aisles of a shop lie in the axes of one trip, and how that turns as the motion sensors drift.
 *
 * Directions are compared modulo a quarter turn by multiplying them by four: all four directions of a right-angled shop
 * then point the same way. Only the slow turning is measured here. A step that goes diagonally stays diagonal.
 *
 * The exception is where the tracker had to guess how the phone was carried. Such a part is turned as a whole towards
 * the aisles, as far as the doubt in that guess allows.
 */
internal object GridPull {
    /** A walk of a few steps in one direction. */
    private class Stretch(val minutes: Double, val angle: Double, val metres: Double, val guessed: Double) {
        val weight = metres / (1 + guessed / HELD)
    }

    /**
     * The direction of the aisles at each step. Null when the walk has no clear pair of directions. [guessed] is the
     * variance of the heading of each step beyond what a phone in the hand has.
     */
    fun aisleAngles(dx: DoubleArray, dy: DoubleArray, minutes: DoubleArray, guessed: DoubleArray): DoubleArray? {
        val parts = parts(minutes, guessed)
        val byPart = parts.map { stretches(dx, dy, minutes, guessed, it) }
        val stretches = byPart.flatten()
        val total = stretches.sumOf { it.weight }
        if (stretches.isEmpty() || stretches.sumOf { it.metres } < LEAST_METRES) return null

        val middle = (minutes.first() + minutes.last()) / 2
        var best = -1.0
        var rate = 0.0
        var angle = 0.0
        for (n in -RATE_STEPS..RATE_STEPS) {
            val tried = n * RATE_STEP
            var c = 0.0
            var s = 0.0
            for (stretch in stretches) {
                val a = 4 * (stretch.angle - tried * (stretch.minutes - middle))
                c += stretch.weight * cos(a)
                s += stretch.weight * sin(a)
            }
            // Of two rates that fit as well the smaller is the likelier one.
            val fit = hypot(c, s) / total - 0.002 * abs(n)
            if (fit > best) {
                best = fit
                rate = tried
                angle = atan2(s, c) / 4
            }
        }
        // How long the sum of this many random directions would be, against how long it is.
        val count = total * total / stretches.sumOf { it.weight * it.weight }
        if (best < CLEAR || best * sqrt(count) < CLEAR_OF_CHANCE) return null

        val steady = { at: Double -> angle + rate * (at - middle) }
        var offsets = DoubleArray(stretches.size)
        repeat(2) { offsets = smoothed(stretches, steady, offsets) }
        val angles = DoubleArray(minutes.size) { steady(minutes[it]) + between(stretches, offsets, minutes[it]) }
        for ((part, own) in parts.zip(byPart)) {
            val doubt = guessed[part.first]
            if (doubt < DriftModel.SURE || own.isEmpty()) continue
            val turn = turnOf(own, doubt) { steady(it) + between(stretches, offsets, it) }
            for (i in part) angles[i] += turn
        }
        return angles
    }

    /** A straight piece of a walk. [metres] counts less where the direction was guessed. */
    class Piece(val angle: Double, val metres: Double)

    fun straightPieces(dx: DoubleArray, dy: DoubleArray, minutes: DoubleArray, guessed: DoubleArray, part: IntRange): List<Piece> =
        stretches(dx, dy, minutes, guessed, part).map { Piece(it.angle, it.weight) }

    /** The direction modulo a quarter turn that most pieces run along, and how much that says. */
    class Aisles(val angle: Double, private val clearness: Double, private val metres: Double) {
        /**
         * Whether that many [trips] show them. Also when they go every way after so many metres: then the shop has none, and
         * any direction will do.
         */
        fun areKnown(trips: Int) = clearness > (if (trips < SEVERAL_TRIPS) CROWDED_AT_FIRST else CROWDED) || metres > ENOUGH_METRES
    }

    /**
     * People cut corners and cross wide aisles at an angle, so the aisles run where the [pieces] crowd together, which is
     * not their average.
     */
    fun aislesOf(pieces: List<Piece>): Aisles? {
        val total = pieces.sumOf { it.metres }
        if (total < LEAST_METRES) return null
        fun off(piece: Piece, angle: Double) = foldAngle(4 * (piece.angle - angle)) / 4
        fun near(piece: Piece, angle: Double) = piece.metres * exp(-square(off(piece, angle) / CROWD) / 2)
        fun crowd(angle: Double) = pieces.sumOf { near(it, angle) }
        var angle = (0 until 90).map { it * PI / 180 }.maxBy(::crowd)
        repeat(5) { angle += pieces.sumOf { near(it, angle) * off(it, angle) } / crowd(angle) }

        val count = total * total / pieces.sumOf { square(it.metres) }
        val byChance = CROWD * sqrt(2 * PI) / (PI / 2)
        return Aisles(angle, (crowd(angle) / total - byChance) * sqrt(count), total)
    }

    private fun square(v: Double) = v * v

    /** Runs of steps with the phone carried one way: the doubt stays the same and they did not stop. */
    private fun parts(minutes: DoubleArray, guessed: DoubleArray): List<IntRange> {
        val parts = mutableListOf<IntRange>()
        var from = 0
        for (i in 1..minutes.size) {
            val goesOn = i < minutes.size && abs(guessed[i] - guessed[i - 1]) < DriftModel.SURE &&
                (guessed[i] < DriftModel.SURE || minutes[i] - minutes[i - 1] < PAUSE_MINUTES)
            if (goesOn) continue
            parts += from until i
            from = i
        }
        return parts
    }

    /** How far a part is turned against the aisles: the likeliest angle, given how much its direction was in doubt. */
    private fun turnOf(stretches: List<Stretch>, doubt: Double, aislesAt: (Double) -> Double): Double {
        val off = stretches.map { foldAngle(4 * (it.angle - aislesAt(it.minutes))) / 4 }
        return (-45..45).map { it * PI / 180 }.maxBy { turn ->
            off.indices.sumOf { i ->
                val away = foldAngle(4 * (off[i] - turn)) / 4 / ALONG
                stretches[i].metres / STRETCH_METRES * ln(0.1 + 0.9 * exp(-away * away / 2))
            } - turn * turn / (2 * doubt)
        }
    }

    private fun stretches(dx: DoubleArray, dy: DoubleArray, minutes: DoubleArray, guessed: DoubleArray, part: IntRange): List<Stretch> {
        val found = mutableListOf<Stretch>()
        var from = part.first
        while (from <= part.last) {
            var x = 0.0
            var y = 0.0
            var walked = 0.0
            var to = from
            while (to <= part.last && walked < STRETCH_METRES) {
                x += dx[to]
                y += dy[to]
                walked += hypot(dx[to], dy[to])
                to++
            }
            if (walked < STRETCH_METRES) break
            val length = hypot(x, y)
            if (length > STRAIGHT * walked) {
                found += Stretch((minutes[from] + minutes[to - 1]) / 2, atan2(y, x), length, guessed[from])
                from = to
            } else {
                from++
            }
        }
        return found
    }

    /** How far the aisles are from [steady] around each stretch. Stretches that are far off are not along an aisle. */
    private fun smoothed(stretches: List<Stretch>, steady: (Double) -> Double, now: DoubleArray): DoubleArray {
        val off = DoubleArray(stretches.size) { foldAngle(4 * (stretches[it].angle - steady(stretches[it].minutes))) / 4 }
        return DoubleArray(stretches.size) { i ->
            var sum = 0.0
            var weight = HOLD_METRES
            for (j in stretches.indices) {
                val apart = (stretches[j].minutes - stretches[i].minutes) / SMOOTH_MINUTES
                if (abs(apart) > 3) continue
                val away = foldAngle(4 * (off[j] - now[i])) / 4 / ALONG
                val w = stretches[j].weight * exp(-(apart * apart + away * away) / 2)
                sum += w * (now[i] + away * ALONG)
                weight += w
            }
            sum / weight
        }
    }

    private fun between(stretches: List<Stretch>, offsets: DoubleArray, at: Double): Double {
        var next = 0
        var high = stretches.size
        while (next < high) {
            val half = (next + high) / 2
            if (stretches[half].minutes < at) next = half + 1 else high = half
        }
        if (next == 0) return offsets.first()
        if (next == stretches.size) return offsets.last()
        val a = stretches[next - 1].minutes
        val b = stretches[next].minutes
        val share = if (b > a) (at - a) / (b - a) else 0.5
        return offsets[next - 1] + share * (offsets[next] - offsets[next - 1])
    }

    private const val STRETCH_METRES = 2.5
    private const val STRAIGHT = 0.96

    /** The variance of the heading that halves the weight of a stretch. */
    private const val HELD = 0.05
    private const val PAUSE_MINUTES = 1.5 / 60
    private const val LEAST_METRES = 15.0

    /** Radians a minute. The steps are fine enough for a trip of an hour. */
    private const val RATE_STEP = 0.2 * PI / 180
    private const val RATE_STEPS = 35

    private const val CLEAR = 0.45
    private const val CLEAR_OF_CHANCE = 2.0

    private const val CROWD = 9 * PI / 180

    // Above these fewer than 1 in 100 simulated plans lay more than 15 degrees askew, and about 1 in 100 shops ever had such
    // a plan. A few walks can crowd together by chance, so at first they have to do so more clearly.
    private const val CROWDED = 1.5
    private const val CROWDED_AT_FIRST = 2.5
    private const val SEVERAL_TRIPS = 8

    /** Shops where people really walk every way never get that clear, so after this the best guess has to do. */
    private const val ENOUGH_METRES = 600.0

    private const val SMOOTH_MINUTES = 1.5
    private const val HOLD_METRES = 4.0
    private const val ALONG = 12 * PI / 180
}
