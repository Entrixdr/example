package app.aisle.core.walk

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * One trip as the places where it stopped, in its own axes. When the walk shows how the aisles lie ([onGrid]), those
 * axes run along the aisles and the slow turning of the motion sensors is taken out.
 */
internal class TripLine private constructor(
    val startedAtMillis: Long,
    val stops: List<Stop>,
    val onGrid: Boolean,
    /** From the last stop to the end of the path. */
    val since: Leg,
) {
    /** The same for two copies of one trip, whatever order they are told in. */
    val key: String by lazy { stops.joinToString(prefix = "$startedAtMillis ") { "${it.sectionId} ${it.x} ${it.y}" } }

    class Stop(val sectionId: String, val x: Double, val y: Double, /** To the stop before. */ val leg: Leg)

    /**
     * The displacement between two moments and its variance. Of it, [guessedX] and [guessedY] were walked while the
     * tracker had to guess how the phone was carried. Someone who turned while they put it away went another way there.
     */
    class Leg(
        val dx: Double,
        val dy: Double,
        val variance: Double,
        val guessedX: Double,
        val guessedY: Double,
        val pieces: List<GridPull.Piece>,
    )

    companion object {
        /**
         * How many steps the detector missed before each step. A trolley smooths them out. A missed step leaves a gap of two
         * steps, and so does a short pause. Only a trip with many more such gaps than people pause was missing steps.
         */
        private fun missedSteps(path: List<WalkPoint>): IntArray {
            val gaps = LongArray(path.size - 1) { path[it + 1].atMillis - path[it].atMillis }
            val step = gaps.filter { it in 250..900 }.sorted().let { if (it.size < 20) return IntArray(gaps.size) else it[it.size / 2] }
            val inSteps = IntArray(gaps.size) { ((gaps[it] + step / 2) / step).coerceAtMost(9).toInt() }
            val doubles = inSteps.count { it == 2 }
            val share = doubles.toDouble() / max(1, inSteps.count { it <= 1 })
            if (doubles < 5 || share < 0.07) return IntArray(gaps.size)
            return IntArray(gaps.size) { if (inSteps[it] == 2 || inSteps[it] == 3 && share > 0.15) inSteps[it] - 1 else 0 }
        }

        /** Tracking may have been stopped while the trip went on. After this long nobody knows where a visit was. */
        private const val OUTSIDE_MILLIS = 120_000L

        /** Visits in a row to one section are one stop, unless they walked further than this between them. */
        private const val SAME_STOP_METRES = 6.0
        private const val STANDING_VARIANCE = 0.1
        private const val FARTHEST_METRES = 1e5

        fun of(trip: WalkedTrip): TripLine? {
            val path = trip.path
                .filter { abs(it.x) < FARTHEST_METRES && abs(it.y) < FARTHEST_METRES }
                .sortedWith(compareBy({ it.atMillis }, { it.driftMetres }, { it.x }, { it.y }))
            if (path.size < 2) return null
            val track = Track(path)

            val stops = mutableListOf<Stop>()
            var from = 0
            val visits = trip.visits.sortedWith(compareBy({ it.atMillis }, { it.sectionId }))
            for (visit in visits) {
                if (visit.atMillis < path.first().atMillis - OUTSIDE_MILLIS) continue
                if (visit.atMillis > path.last().atMillis + OUTSIDE_MILLIS) continue
                val at = track.indexAt(visit.atMillis)
                val last = stops.lastOrNull()
                if (last?.sectionId == visit.sectionId && hypot(track.x[at] - last.x, track.y[at] - last.y) < SAME_STOP_METRES) {
                    continue
                }
                stops += Stop(visit.sectionId, track.x[at], track.y[at], track.leg(from, at))
                from = at
            }
            val newest = visits.lastOrNull { v -> stops.lastOrNull()?.sectionId == v.sectionId }
            val end = newest?.let { max(from, track.indexAt(it.atMillis)) } ?: from
            return TripLine(trip.startedAtMillis, stops, track.onGrid, track.leg(end, path.lastIndex))
        }
    }

    private class Track(private val path: List<WalkPoint>) {
        val x = DoubleArray(path.size)
        val y = DoubleArray(path.size)

        /** Variance of the drift since the start. */
        private val doubt = DoubleArray(path.size)
        private val guessedX = DoubleArray(path.size)
        private val guessedY = DoubleArray(path.size)
        private val stepX = DoubleArray(path.size - 1)
        private val stepY = DoubleArray(path.size - 1)
        private val minutes = DoubleArray(path.size - 1) { (path[it + 1].atMillis - path[0].atMillis) / 60_000.0 }
        private val guessed: DoubleArray
        val onGrid: Boolean

        init {
            val steps = path.size - 1
            val missed = missedSteps(path)
            val dx = DoubleArray(steps) { (path[it + 1].x - path[it].x) * (1 + missed[it]) }
            val dy = DoubleArray(steps) { (path[it + 1].y - path[it].y) * (1 + missed[it]) }
            val grown = DoubleArray(steps) {
                max(0.0, square(path[it + 1].driftMetres) - square(path[it].driftMetres)) * (1 + missed[it])
            }
            val heading = DriftModel.Heading()
            // The tracker counts on a heading that drifts more and more. What it doubted beyond that is where it had to
            // guess how the phone was carried.
            guessed = DoubleArray(steps) {
                val metres = hypot(dx[it], dy[it])
                if (metres < 0.01) 0.0
                else max(0.0, DriftModel.headingVariance(metres, grown[it]) - heading.variance(minutes[it], atan2(dy[it], dx[it])))
            }
            val aisles = if (steps > 0) GridPull.aisleAngles(dx, dy, minutes, guessed) else null
            onGrid = aisles != null

            for (i in 0 until steps) {
                val metres = hypot(dx[i], dy[i])
                val c = cos(aisles?.get(i) ?: 0.0)
                val s = sin(aisles?.get(i) ?: 0.0)
                stepX[i] = c * dx[i] + s * dy[i]
                stepY[i] = c * dy[i] - s * dx[i]
                x[i + 1] = x[i] + stepX[i]
                y[i + 1] = y[i] + stepY[i]
                val wasGuessed = guessed[i] > DriftModel.SURE
                guessedX[i + 1] = guessedX[i] + if (wasGuessed) x[i + 1] - x[i] else 0.0
                guessedY[i + 1] = guessedY[i] + if (wasGuessed) y[i + 1] - y[i] else 0.0
                doubt[i + 1] = doubt[i] + when {
                    metres < 0.01 -> grown[i]
                    onGrid -> DriftModel.walkedOnGrid(metres, guessed[i])
                    else -> max(DriftModel.walkedOnGrid(metres, 0.0), grown[i])
                }
            }
        }

        private fun square(drift: Double) = if (abs(drift) < FARTHEST_METRES) drift * drift else 0.0

        /** The last point at or before a time. Between two steps people stand where the first one took them. */
        fun indexAt(millis: Long): Int {
            var low = 0
            var high = path.size
            while (low < high) {
                val half = (low + high) / 2
                if (path[half].atMillis <= millis) low = half + 1 else high = half
            }
            return max(0, low - 1)
        }

        fun leg(from: Int, to: Int) = Leg(
            x[to] - x[from], y[to] - y[from], doubt[to] - doubt[from] + STANDING_VARIANCE,
            guessedX[to] - guessedX[from], guessedY[to] - guessedY[from],
            GridPull.straightPieces(stepX, stepY, minutes, guessed, from until to),
        )
    }
}
