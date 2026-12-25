package app.aisle.core.trip

/** One tick on the list. */
data class Tick(val itemKey: String, val atMillis: Long)

/** A finished trip at one store. Ticks are in the order they happened. */
data class FinishedTrip(val finishedAtMillis: Long, val ticks: List<Tick>)
