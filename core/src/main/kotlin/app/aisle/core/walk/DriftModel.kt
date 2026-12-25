package app.aisle.core.walk

import kotlin.math.PI
import kotlin.math.exp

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

    fun headingVariance(minutes: Double, turnedRadians: Double): Double {
        val drift = HEADING_DRIFT * minutes
        return HEADING_ERROR * HEADING_ERROR + drift * drift + TURNING * turnedRadians
    }

    /** What walking [metres] adds while the heading has [headingVariance]. */
    fun walked(metres: Double, headingVariance: Double): Double {
        // The mean squared gap between a unit vector and the same one turned by a normal random angle.
        val turned = 2 * (1 - exp(-headingVariance / 2))
        return metres * STRETCH_METRES * (LENGTH_ERROR * LENGTH_ERROR + turned)
    }
}
