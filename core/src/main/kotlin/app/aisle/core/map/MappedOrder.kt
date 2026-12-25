package app.aisle.core.map

import app.aisle.core.trip.FinishedTrip
import app.aisle.core.trip.LearnedOrder
import app.aisle.core.trip.WalkingOrder
import kotlin.math.abs
import kotlin.math.pow

/** Sorts a shopping list like [WalkingOrder], and puts what was never ticked at the store where the store map has seen it. */
object MappedOrder {
    /**
     * Returns [items] in walking order. The result has exactly the same entries, duplicates included.
     *
     * Items that were ticked before keep their learned order, whatever [map] says. The others go by the first of these that
     * knows them: the section they were seen in, their category as in [WalkingOrder], the section that is likely for them.
     * What cannot be placed goes last, in added order. Without a map this is [WalkingOrder.order].
     */
    fun order(items: List<String>, history: List<FinishedTrip>, map: StoreMap?, nowMillis: Long): List<String> {
        if (map == null) return WalkingOrder.order(items, history, nowMillis)
        val learned = WalkingOrder.learn(items, history, nowMillis)
        val locator = Locator(map)
        val numberOf = map.sections.withIndex().associate { it.value.id to it.index }
        val gaps = Gaps(map, learned, items.toSet()) { item ->
            (locator.locate(item) as? Whereabouts.Seen)?.let { numberOf.getValue(it.sectionId) }
        }

        fun place(item: String): Place {
            learned.placeOf(item)?.let { return Place(it, Reason.LEARNED) }
            val where = locator.locate(item)
            val section = where?.let { numberOf.getValue(it.sectionId) }
            val onMap = section?.let(gaps::bestFor)?.let { Place(it - 1, Reason.MAP, section) }
            if (where is Whereabouts.Seen && onMap != null) return onMap
            learned.placeOfCategory(item)?.let { return Place(it, Reason.CATEGORY) }
            return when {
                onMap != null -> onMap
                where is Whereabouts.Seen -> Place(Int.MAX_VALUE, Reason.MAP, section!!)
                else -> Place(Int.MAX_VALUE, Reason.NONE)
            }
        }

        val places = items.toSet().associateWith(::place)
        return items.sortedWith(compareBy({ places.getValue(it).after }, { places.getValue(it).reason }, { places.getValue(it).section }))
    }

    /** In the order in which items with the same [Place.after] are listed. */
    private enum class Reason { LEARNED, CATEGORY, MAP, NONE }

    /** [after] is the learned place this comes right after, or for a learned item its own. */
    private class Place(val after: Int, val reason: Reason, val section: Int = 0)

    /** Finds where in the learned order the things of a section go. Gap 0 is before everything, gap 1 after the first item. */
    private class Gaps(private val map: StoreMap, learned: LearnedOrder, listed: Set<String>, sectionOf: (String) -> Int?) {
        private class Witness(val place: Int, val section: Int, val weight: Double)

        private val gapCount = learned.layout.size + 1
        private val witnesses = learned.layout.mapIndexedNotNull { place, item ->
            sectionOf(item)?.let { Witness(place, it, trust(map.sections[it]) * if (item in listed) 1.0 else NOT_LISTED) }
        }
        private val best = HashMap<Int, Int?>()

        /** Null when nothing that was learned is on the map. */
        fun bestFor(section: Int): Int? = best.getOrPut(section) { if (witnesses.isEmpty()) null else find(section) }

        private fun trust(section: MapSection): Double = when (section.certainty) {
            Certainty.SETTLED -> 1.0
            Certainty.LIKELY -> 0.7
            Certainty.SKETCH -> 0.4
        } * if (section.isStale) STALE else 1.0

        /** The gap that contradicts the fewest pairs, and of equally good ones the one closest to something of the section. */
        private fun find(section: Int): Int {
            val steps = DoubleArray(gapCount + 1)
            fun wrongIn(from: Int, until: Int, weight: Double) {
                steps[from] += weight
                steps[until] -= weight
            }
            for ((i, witness) in witnesses.withIndex()) {
                if (witness.section == section) {
                    val before = witnesses.subList(0, i).lastOrNull { it.section != section }?.place ?: -1
                    val after = witnesses.subList(i, witnesses.size).firstOrNull { it.section != section }?.place ?: (gapCount - 1)
                    wrongIn(0, before + 1, SAME_SECTION * witness.weight)
                    wrongIn(after + 1, gapCount, SAME_SECTION * witness.weight)
                    continue
                }
                val weight = witness.weight * FURTHER.pow(abs(witness.section - section) - 1)
                if (witness.section < section) wrongIn(0, witness.place + 1, weight) else wrongIn(witness.place + 1, gapCount, weight)
            }
            val cost = steps.runningReduce(Double::plus)
            val least = (0 until gapCount).minOf { cost[it] }
            val beside = witnesses.filter { it.section == section }.map { it.place + 1 }
            return (0 until gapCount).filter { cost[it] <= least + ROUNDING }.minBy { gap -> beside.minOfOrNull { abs(it - gap) } ?: 0 }
        }
    }

    /** What something learned that is not on this list counts for. Nobody sees it, but it does show the way. */
    private const val NOT_LISTED = 0.33
    private const val STALE = 0.3

    /** What it counts for, in pairs, when something else comes between two things of one section. */
    private const val SAME_SECTION = 2.0

    /** What each section further away takes off. */
    private const val FURTHER = 0.9
    private const val ROUNDING = 1e-9
}
