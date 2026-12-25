package app.aisle.core.walk

import kotlin.math.max

/** Draws a shop from the walks of several trips. */
object FloorPlanner {
    fun plan(trips: List<WalkedTrip>): FloorPlan {
        val lines = lines(trips)
        return FloorPlan.NotYet(lines.size, 1)
    }

    /** Section places before anyone has asked whether they are any good. */
    internal class Draft(val ids: List<String>, val solver: PlanSolver)

    internal fun draft(trips: List<WalkedTrip>): Draft? = draftOf(lines(trips))

    private fun lines(trips: List<WalkedTrip>): List<TripLine> = trips
        .distinct()
        .sortedWith(compareBy({ it.startedAtMillis }, { it.path.size }, { it.visits.size }))
        .mapNotNull { TripLine.of(it) }
        .filter { it.stops.isNotEmpty() }

    private fun draftOf(lines: List<TripLine>): Draft? {
        val ids = lines.flatMap { line -> line.stops.map { it.sectionId } }.distinct().sorted()
        val index = ids.withIndex().associate { it.value to it.index }
        val solver = PlanSolver(lines.map { TripEvidence(it, index) }, ids.size)
        return if (solver.solve()) Draft(ids, solver) else null
    }
}
