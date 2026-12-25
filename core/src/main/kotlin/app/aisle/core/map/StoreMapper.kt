package app.aisle.core.map

import kotlin.math.pow

/** Draws a shop from what was noticed on each trip. */
object StoreMapper {
    /** How far ahead of now a trip may be dated before its date is taken for a wrong clock. */
    private const val CLOCK_TOLERANCE_MILLIS = 24 * 60 * 60_000L
    private const val FRESH_MILLIS = 3 * 60 * 60_000L

    /** Counted in trips, because it is trips and not days that show whether a shelf is still there. */
    private const val RECENT_TRIPS = 12

    /** How many sections either side still count as walking past. */
    private const val NEARBY = 3
    private const val FEWEST_MISSES = 3
    private const val HALF_A_YEAR_MILLIS = 26 * 7 * 24 * 60 * 60_000L

    /** [trips] may come in any order and may include the current one. */
    fun build(trips: List<TripTrace>, nowMillis: Long): StoreMap {
        val oldestFirst = oldestFirst(trips, nowMillis)
        val walks = Walks.of(oldestFirst, ProductNames())
        if (walks.trips.isEmpty()) return StoreMap(emptyList(), null, 0)
        val places = Places(walks)
        val layout = Sections(walks, places)

        val labels = Labels.of(layout.sections.map { section -> section.map(walks.products::get) })
        val ids = ids(layout.sections, places)
        val sections = layout.sections.mapIndexed { s, products ->
            val last = walks.moments.lastOrNull { layout.sectionOfMoment[it.index] == s }
            MapSection(
                id = ids[s],
                label = labels[s],
                category = Places.commonest(products.map { walks.products[it].category }),
                products = products.map { p ->
                    MapProduct(walks.products[p].key, walks.products[p].name, walks.lastPrice[p], walks.lastSeen[p], walks.timesSeen[p])
                }.sortedWith(compareBy({ -it.timesSeen }, { -it.lastSeenAtMillis }, { it.itemKey })),
                certainty = certainty(s, layout.routes),
                isStale = isStale(s, layout.routes) || last != null && isForgotten(last, walks, nowMillis),
                lastSeenAtMillis = last?.to ?: products.maxOf { walks.lastSeen[it] },
            )
        }
        return StoreMap(sections, lastHere(oldestFirst.last(), walks, layout, nowMillis)?.let { ids[it] }, walks.trips.size)
    }

    /** Which section of [map] to look in for something on the list, or null when nothing on the map says so. */
    fun locate(itemKey: String, map: StoreMap): Whereabouts? = Locator.locate(itemKey, map)

    /** Trips dated in the future come first, as if they were the oldest: their clock was wrong. */
    private fun oldestFirst(trips: List<TripTrace>, nowMillis: Long): List<TripTrace> {
        val latestBelievable = if (nowMillis > Long.MAX_VALUE - CLOCK_TOLERANCE_MILLIS) Long.MAX_VALUE else nowMillis + CLOCK_TOLERANCE_MILLIS
        val byTime = compareBy<TripTrace>({ it.startedAtMillis <= latestBelievable }, { it.startedAtMillis }, { it.sightings.size })
        return trips.sortedWith(byTime.thenComparator { a, b -> a.sightings.toString().compareTo(b.sightings.toString()) })
    }

    private fun lastHere(newest: TripTrace, walks: Walks, layout: Sections, nowMillis: Long): Int? {
        val last = walks.trips.last().last()
        val isCurrent = newest.sightings.any { it.atMillis == last.to } && last.trip == walks.trips.lastIndex
        return if (isCurrent && Walks.gap(last.to, nowMillis) < FRESH_MILLIS) layout.sectionOfMoment[last.index] else null
    }

    private fun certainty(section: Int, routes: Routes): Certainty {
        val agreeing = routes.routes.indices.filter { agrees(section, routes.routes[it]) }
        return when {
            agreeing.count { it >= routes.routes.size - RECENT_TRIPS } >= 3 -> Certainty.SETTLED
            agreeing.size >= 2 -> Certainty.LIKELY
            else -> Certainty.SKETCH
        }
    }

    /** True when the trip passed the section, and passed most of what comes before it earlier and what comes after it later. */
    private fun agrees(section: Int, route: List<Visit>): Boolean {
        val at = route.indexOfFirst { it.stop == section }
        if (at < 0) return false
        val inPlace = route.indices.count { it != at && (it < at) == (route[it].stop < section) }
        return inPlace * 2 >= route.size - 1
    }

    /**
     * Walking past without noticing anything is normal, since nobody scans every shelf. It only means something when the
     * section used to be noticed often enough for that many misses to be unlikely.
     */
    private fun isStale(section: Int, routes: Routes): Boolean {
        val lastSeen = routes.routes.indices.last { routes.wasPassed(it, section) || it == 0 }
        val walkedBy = routes.routes.indices.filter { routes.wasPassed(it, section) || wentBy(section, routes.routes[it], routes) }
        val misses = walkedBy.count { it > lastSeen }
        if (misses < FEWEST_MISSES) return false
        val sightings = walkedBy.count { routes.wasPassed(it, section) }
        val noticed = (sightings + 1.0) / (walkedBy.size - misses + 2.0)
        return (1 - noticed).pow(misses) < 0.1
    }

    /** The trip has a section shortly before this one and a section shortly after it, or this one lies at the end of the walk. */
    private fun wentBy(section: Int, route: List<Visit>, routes: Routes): Boolean {
        val before = route.filter { it.stop < section }.maxOfOrNull { it.stop }
        val after = route.filter { it.stop > section }.minOfOrNull { it.stop }
        val cameFrom = before != null && section - before <= NEARBY || section == 0
        val wentOn = after != null && after - section <= NEARBY
        return cameFrom && wentOn
    }

    private fun isForgotten(last: Moment, walks: Walks, nowMillis: Long): Boolean =
        walks.trips.lastIndex - last.trip >= FEWEST_MISSES + 2 && last.to < nowMillis && Walks.gap(last.to, nowMillis) > HALF_A_YEAR_MILLIS

    /**
     * A section is known by who was there first. Of the founders its products have, the oldest one with a fair share
     * counts, so that neither newcomers nor a single product from elsewhere change the id.
     */
    private fun ids(sections: List<List<Int>>, places: Places): List<String> {
        val taken = HashSet<String>()
        val ids = arrayOfNulls<String>(sections.size)
        for (s in sections.indices.sortedByDescending { sections[it].size }) {
            val founders = sections[s].groupingBy { places.founderOf[it] }.eachCount().entries.sortedWith(
                compareBy({ it.value * 4 < sections[s].size }, { places.foundedAt[it.key] ?: Int.MAX_VALUE }, { it.key }),
            )
            val name = founders.firstOrNull { it.key !in taken }?.key ?: generateSequence(2) { it + 1 }.map { "${founders[0].key}#$it" }.first { it !in taken }
            taken += name
            ids[s] = name
        }
        return ids.map { it!! }
    }
}
