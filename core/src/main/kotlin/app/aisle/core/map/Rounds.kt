package app.aisle.core.map

/**
 * The map learns from separate rounds of the shop, and someone who keeps no list never finishes a trip. So a long time without
 * anything being noticed starts a new round as well.
 */
object Rounds {
    private const val GAP_MILLIS = 3 * 60 * 60_000L

    /** Whether two things noticed one after the other belong to different rounds. */
    fun isApart(earlierMillis: Long, laterMillis: Long): Boolean = laterMillis > earlierMillis && Walks.gap(earlierMillis, laterMillis) > GAP_MILLIS

    /** When the newest round began, given when things were noticed, in any order. */
    fun newestStart(times: List<Long>): Long? {
        val newestFirst = times.sortedDescending()
        val apart = (1 until newestFirst.size).firstOrNull { isApart(newestFirst[it], newestFirst[it - 1]) }
        return if (apart == null) newestFirst.lastOrNull() else newestFirst[apart - 1]
    }
}

/** The rounds of one trip, oldest first. Most trips are one round. Goes by the order of the sightings. */
fun TripTrace.rounds(): List<TripTrace> {
    val starts = sightings.indices.filter { it > 0 && Rounds.isApart(sightings[it - 1].atMillis, sightings[it].atMillis) }
    if (starts.isEmpty()) return listOf(this)
    return (listOf(0) + starts).zip(starts + sightings.size) { from, to ->
        TripTrace(if (from == 0) startedAtMillis else sightings[from].atMillis, sightings.subList(from, to), tripId)
    }
}
