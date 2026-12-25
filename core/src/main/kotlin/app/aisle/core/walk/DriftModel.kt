package app.aisle.core.walk

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/**
 * How error builds up along a walk, as variances of the distance between where someone is and where they are put.
 *
 * Within one straight stretch the errors of the steps point the same way and add up, so a stretch of length s that is
 * off by a share e ends e * s away. Stretches point different ways, so their errors add up as variances. That gives
 * s * STRETCH * e² for a walk of s metres, where e² is the length error plus what the heading error does.
 */
internal object DriftModel {
    private const val STRETCH_METRES = 8.0

    /** Steps that differ from the assumed length, and steps the detector missed. */
    private const val LENGTH_ERROR = 0.12

    /** Radians between where the phone points and where its owner walks. */
    private const val HEADING_ERROR = 0.1

    /** Radians the motion sensors turn by themselves in a minute. */
    private const val HEADING_DRIFT = 2.5 * PI / 180

    /** Variance added by turning one radian. */
    private const val TURNING = 0.0015

    /** Radians of turning from one step to the next that is still walking straight. */
    private const val SWAY = 0.1

    /** A heading with less variance than this beyond what every heading has was not guessed. */
    const val SURE = 0.02

    /** What walking [metres] adds while the heading has [headingVariance]. */
    fun walked(metres: Double, headingVariance: Double): Double {
        // The mean squared gap between a unit vector and the same one turned by a normal random angle.
        val turned = 2 * (1 - exp(-headingVariance / 2))
        return metres * STRETCH_METRES * (LENGTH_ERROR * LENGTH_ERROR + turned)
    }

    /** The heading variance with which walking [metres] adds [growth]: [walked] the other way round. */
    fun headingVariance(metres: Double, growth: Double): Double {
        val turned = growth / (metres * STRETCH_METRES) - LENGTH_ERROR * LENGTH_ERROR
        return -2 * ln((1 - turned / 2).coerceIn(0.05, 1.0))
    }

    /** What walking [metres] adds once the slow drift of the heading has been taken out. */
    fun walkedOnGrid(metres: Double, guessed: Double) = walked(metres, HEADING_ERROR * HEADING_ERROR + guessed)

    /** Follows one walk step by step. */
    class Heading {
        private var last: Double? = null
        private var turned = 0.0

        /** The variance of a step's [heading], [minutes] after the start. */
        fun variance(minutes: Double, heading: Double): Double {
            last?.let { turned += max(0.0, abs(foldAngle(heading - it)) - SWAY) }
            last = heading
            val drift = HEADING_DRIFT * minutes
            return HEADING_ERROR * HEADING_ERROR + drift * drift + TURNING * turned
        }
    }
}
