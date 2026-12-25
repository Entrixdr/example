package app.aisle.walk

import app.aisle.core.map.Sighting
import app.aisle.core.map.SightingSource
import app.aisle.core.map.StoreMap
import app.aisle.core.map.StoreMapper
import app.aisle.core.map.TripTrace
import app.aisle.core.map.Whereabouts
import app.aisle.core.walk.SectionVisit
import app.aisle.core.walk.WalkPoint
import app.aisle.core.walk.WalkedTrip
import app.aisle.data.Walk
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap

/** Looks things up on one [map]. Remembers the answers, because a name that is not on it takes a while. */
class SectionFinder(val map: StoreMap) {
    private val found = ConcurrentHashMap<String, Optional<Whereabouts>>()

    fun find(itemKey: String): Whereabouts? =
        found.getOrPut(itemKey) { Optional.ofNullable(StoreMapper.locate(itemKey, map)) }.orElse(null)

    /** Null for things that were never seen on this map, even when it is clear what they would be next to. */
    fun sectionOf(itemKey: String): String? = (find(itemKey) as? Whereabouts.Seen)?.sectionId
}

/** Where the user was when, going by what they scanned and ticked. */
object SectionVisits {
    /** Things scanned a moment before tracking started, or after it ended, still say where the walk began and ended. */
    private const val AROUND_MILLIS = 120_000L
    private const val TILL_ITEMS = 4
    private const val TILL_GAP_MILLIS = 3_000L

    fun of(walk: Walk, trips: List<TripTrace>, finder: SectionFinder): WalkedTrip =
        of(walk.startedAtMillis, walk.path, trips, finder)

    fun of(startedAtMillis: Long, path: List<WalkPoint>, trips: List<TripTrace>, finder: SectionFinder): WalkedTrip {
        val from = (path.firstOrNull()?.atMillis ?: startedAtMillis) - AROUND_MILLIS
        val to = (path.lastOrNull()?.atMillis ?: startedAtMillis) + AROUND_MILLIS
        return WalkedTrip(startedAtMillis, path, visits(trips.flatMap { it.sightings }.filter { it.atMillis in from..to }, finder))
    }

    private fun visits(sightings: List<Sighting>, finder: SectionFinder): List<SectionVisit> {
        val (inViews, alone) = sightings.partition { it.viewId != null }
        val views = inViews.groupBy { it.viewId }.values.mapNotNull { view ->
            // One look at a shelf is one place, whatever a stray product in it says.
            view.mapNotNull { finder.sectionOf(it.itemKey) }.groupingBy { it }.eachCount().maxByOrNull { it.value }
                ?.let { SectionVisit(it.key, view.minOf { seen -> seen.atMillis }) }
        }
        val atTheTill = tickedAtTheTill(alone)
        val single = alone.filter { it !in atTheTill }.mapNotNull { seen -> finder.sectionOf(seen.itemKey)?.let { SectionVisit(it, seen.atMillis) } }
        return (views + single).sortedBy { it.atMillis }
    }

    /** Several different things ticked one right after the other: someone catching up at the till, nowhere near the shelves. */
    private fun tickedAtTheTill(sightings: List<Sighting>): Set<Sighting> {
        val runs = mutableListOf<MutableList<Sighting>>()
        for (tick in sightings.filter { it.source == SightingSource.PICKED_UP }.sortedBy { it.atMillis }) {
            val run = runs.lastOrNull()?.takeIf { tick.atMillis - it.last().atMillis <= TILL_GAP_MILLIS }
            if (run == null) runs += mutableListOf(tick) else run += tick
        }
        return runs.filter { run -> run.distinctBy { it.itemKey }.size >= TILL_ITEMS }.flatten().toSet()
    }
}
