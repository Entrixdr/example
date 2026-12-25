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
    val stops: List<Stop>,
    val onGrid: Boolean,
    /** From the last stop to the end of the path. */
    val since: Leg,
) {
    class Stop(val sectionId: String, val x: Double, val y: Double, /** To the stop before. */ val leg: Leg)

    /** The displacement between two moments and its variance. */
    class Leg(val dx: Double, val dy: Double, val variance: Double)

    companion object {
        /** Tracking may have been stopped while the trip went on. After this long nobody knows where a visit was. */
        private const val OUTSIDE_MILLIS = 120_000L

        /** Visits in a row to one section are one stop, unless they walked further than this between them. */
        private const val SAME_STOP_METRES = 6.0
        private const val STANDING_VARIANCE = 0.1
        private const val FARTHEST_METRES = 1e5

        fun of(trip: WalkedTrip): TripLine? {
            val path = trip.path
                .filter { abs(it.x) < FARTHEST_METRES && abs(it.y) < FARTHEST_METRES }
                .sortedBy { it.atMillis }
            if (path.isEmpty()) return null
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
            return TripLine(stops, track.onGrid, track.leg(end, path.lastIndex))
        }
    }

    private class Track(private val path: List<WalkPoint>) {
        val x = DoubleArray(path.size)
        val y = DoubleArray(path.size)

        /** Variance of the drift since the start. */
        private val doubt = DoubleArray(path.size)
        val onGrid: Boolean

        init {
            val start = path.first().atMillis
            val dx = DoubleArray(path.size - 1) { path[it + 1].x - path[it].x }
            val dy = DoubleArray(path.size - 1) { path[it + 1].y - path[it].y }
            val minutes = DoubleArray(path.size - 1) { (path[it + 1].atMillis - start) / 60_000.0 }
            val aisles = if (path.size > 1) GridPull.aisleAngles(dx, dy, minutes) else null
            onGrid = aisles != null

            val heading = DriftModel.Heading()
            for (i in dx.indices) {
                val metres = hypot(dx[i], dy[i])
                val c = cos(aisles?.get(i) ?: 0.0)
                val s = sin(aisles?.get(i) ?: 0.0)
                x[i + 1] = x[i] + c * dx[i] + s * dy[i]
                y[i + 1] = y[i] - s * dx[i] + c * dy[i]

                val grown = max(0.0, square(path[i + 1].driftMetres) - square(path[i].driftMetres))
                // The tracker counts on a heading that drifts more and more. On the grid that part is gone, and what
                // the tracker doubted beyond it remains.
                val expected = if (metres > 0) DriftModel.walked(metres, heading.variance(minutes[i], atan2(dy[i], dx[i]))) else 0.0
                val own = DriftModel.walkedOnGrid(metres)
                doubt[i + 1] = doubt[i] + if (onGrid) own + max(0.0, grown - expected) else max(own, grown)
            }
        }

        private fun square(drift: Double) = if (drift.isFinite()) drift * drift else 0.0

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

        fun leg(from: Int, to: Int) = Leg(x[to] - x[from], y[to] - y[from], doubt[to] - doubt[from] + STANDING_VARIANCE)
    }
}
