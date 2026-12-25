package app.aisle.core.walk

/**
 * How the phone is turned, as a unit quaternion from phone axes to a level world with z up. This is what Android's
 * TYPE_GAME_ROTATION_VECTOR reports: no compass, so "north" is arbitrary, differs on every trip and drifts slowly.
 * Phone axes: x to the right of the screen, y to its top, z out of the glass.
 */
data class Orientation(val w: Double, val x: Double, val y: Double, val z: Double)

sealed interface MotionEvent {
    val atMillis: Long

    data class Turned(override val atMillis: Long, val orientation: Orientation) : MotionEvent

    /** One step from TYPE_STEP_DETECTOR. Can arrive up to about two seconds late, stamped with when it happened. */
    data class Stepped(override val atMillis: Long) : MotionEvent
}

/**
 * A place on one trip in metres. The origin is where tracking started and the axes are arbitrary, so points of
 * different trips cannot be compared until [FloorPlan] has lined them up.
 */
data class WalkPoint(
    val atMillis: Long,
    val x: Double,
    val y: Double,
    /** One standard deviation of the drift since tracking started, in metres. */
    val driftMetres: Double,
)

/** The user was at a map section at a known time, because they scanned or picked up something from it. */
data class SectionVisit(val sectionId: String, val atMillis: Long)

data class WalkedTrip(val startedAtMillis: Long, val path: List<WalkPoint>, val visits: List<SectionVisit>)

/** A section's place on the plan. y grows away from the door; aisles run along x or y. */
data class SectionSpot(
    val sectionId: String,
    val xMetres: Double,
    val yMetres: Double,
    /** How far apart the trips that saw it put it. */
    val spreadMetres: Double,
    val trips: Int,
)

sealed interface FloorPlan {
    /** The trips agree well enough to draw. Sections never visited on a tracked trip are not in [spots]. */
    data class Ready(val spots: List<SectionSpot>, val tripsUsed: Int) : FloorPlan

    /** [moreTrips] is an estimate, at least 1. */
    data class NotYet(val trackedTrips: Int, val moreTrips: Int) : FloorPlan
}

/** Where the user is now on a ready plan. */
data class Here(val xMetres: Double, val yMetres: Double, val uncertaintyMetres: Double)
