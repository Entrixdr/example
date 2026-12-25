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
    private const val FEWEST_MISSES = 2
    private const val UNLIKELY = 0.02
    private const val FEWEST_TRIPS_SINCE = 5
    private const val LONGEST_THERE = 9
    private const val HALF_A_YEAR_MILLIS = 26 * 7 * 24 * 60 * 60_000L

    /** [trips] may come in any order and may include the current one. */
    fun build(trips: List<TripTrace>, nowMillis: Long): StoreMap {
        val walks = Walks.of(oldestFirst(trips, nowMillis), ProductNames())
        if (walks.trips.isEmpty()) return StoreMap(emptyList(), null, 0)
        val places = Places(walks)
        val layout = Sections(walks, places)

        val labels = Labels.of(layout.sections.map { section -> section.map(walks.products::get) })
        val ids = ids(layout.sections, places)
        val walkedPast = walkedPast(layout.sections.size, layout.routes)
        val sections = layout.sections.mapIndexed { s, products ->
            val last = walks.moments.lastOrNull { layout.sectionOfMoment[it.index] == s }
            MapSection(
                id = ids[s],
                label = labels[s],
                category = Places.commonest(products.map { walks.products[it].category }),
                products = products.map { p ->
                    val product = walks.products[p]
                    MapProduct(
                        product.key, product.name, walks.lastPrice[p], walks.lastPriceAt[p], walks.lastSeen[p], walks.timesSeen[p],
                        walks.aisles[p], product.readings.mapTo(LinkedHashSet()) { it.key },
                    )
                }.sortedWith(compareBy({ -it.timesSeen }, { -it.lastSeenAtMillis }, { it.itemKey })),
                certainty = certainty(s, layout.routes),
                isStale = s in walkedPast || last != null && isForgotten(last, walks, nowMillis),
                lastSeenAtMillis = last?.to ?: products.maxOf { walks.lastSeen[it] },
                aisle = layout.aisleOf(products),
            )
        }
        return StoreMap(sections, lastHere(walks, layout, nowMillis)?.let { ids[it] }, walks.trips.size)
    }

    /** Which section of [map] to look in for something on the list, or null when nothing on the map says so. */
    fun locate(itemKey: String, map: StoreMap): Whereabouts? = Locator(map).locate(itemKey)

    /** Trips dated in the future come first, as if they were the oldest: their clock was wrong. */
    private fun oldestFirst(trips: List<TripTrace>, nowMillis: Long): List<TripTrace> {
        val latestBelievable = if (nowMillis > Long.MAX_VALUE - CLOCK_TOLERANCE_MILLIS) Long.MAX_VALUE else nowMillis + CLOCK_TOLERANCE_MILLIS
        val byTime = compareBy<TripTrace>({ it.startedAtMillis <= latestBelievable }, { it.startedAtMillis }, { it.sightings.size })
        return trips.sortedWith(byTime.thenComparator { a, b -> a.sightings.toString().compareTo(b.sightings.toString()) })
    }

    private fun lastHere(walks: Walks, layout: Sections, nowMillis: Long): Int? {
        val last = walks.moments.last()
        return if (walks.hasNewestTrip && Walks.gap(last.to, nowMillis) < FRESH_MILLIS) layout.sectionOfMoment[last.index] else null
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
     * The sections that recent trips walked past. Doing so without noticing anything is normal, since nobody scans every
     * shelf. It only means something when this section, or sections in general, are noticed often enough for that many
     * misses in a row to be unlikely.
     */
    private fun walkedPast(sectionCount: Int, routes: Routes): Set<Int> {
        val trips = routes.routes.indices
        val passes = List(sectionCount) { s -> trips.filter { wentBy(s, routes.routes[it]) } }
        val noticed = List(sectionCount) { s -> passes[s].filter { routes.wasPassed(it, s) } }
        val usually = noticed.sumOf { it.size }.toDouble() / maxOf(1, passes.sumOf { it.size })
        return (0 until sectionCount).filterTo(HashSet()) { s ->
            // A tick that came late can end up in a section where nobody was seen to stop.
            val lastSeen = trips.lastOrNull { routes.wasPassed(it, s) } ?: return@filterTo false
            val misses = passes[s].count { it > lastSeen }
            val chance = (noticed[s].size + 2 * usually) / (passes[s].size - misses + 2)
            misses >= FEWEST_MISSES && (1 - chance).pow(misses) < UNLIKELY
        }
    }

    /** The trip has a section shortly before this one and a section shortly after it, or starts the walk at this one. */
    private fun wentBy(section: Int, route: List<Visit>): Boolean {
        val before = route.filter { it.stop < section }.maxOfOrNull { it.stop }
        val after = route.filter { it.stop > section }.minOfOrNull { it.stop }
        val cameFrom = before != null && section - before <= NEARBY || section == 0
        val wentOn = after != null && after - section <= NEARBY
        return cameFrom && wentOn
    }

    private fun isForgotten(last: Moment, walks: Walks, nowMillis: Long): Boolean =
        walks.trips.lastIndex - last.trip >= FEWEST_TRIPS_SINCE && last.to < nowMillis && Walks.gap(last.to, nowMillis) > HALF_A_YEAR_MILLIS

    /**
     * A section is known by the founder of most of the products it has had longest. Products that arrive later do not
     * count, so a growing section keeps its id. Loose products only count when there is nothing else, because they may
     * join the section next door on the next trip.
     */
    private fun ids(sections: List<List<Int>>, places: Places): List<String> {
        val taken = HashSet<String>()
        val ids = Array(sections.size) { "" }
        for (s in sections.indices.sortedByDescending { sections[it].size }) {
            val oldestFirst = sections[s].sortedWith(compareBy({ places.firstSeen[it] }, { it }))
            val longest = oldestFirst.filter { places.homeOf(it) != Places.NONE }.ifEmpty { oldestFirst }.take(LONGEST_THERE)
            // Grouping keeps the order, so of equally common founders the oldest comes first.
            val founders = longest.groupingBy { places.founderOf[it] }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
            val id = (founders.asSequence() + generateSequence(2) { it + 1 }.map { "${founders[0]}#$it" }).first { it !in taken }
            taken += id
            ids[s] = id
        }
        return ids.toList()
    }
}
