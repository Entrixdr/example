package app.aisle.core.trip

import kotlin.math.abs

/** Everything that was ever ticked at a store, in walking order, and what that says about where the items of a list go. */
internal class LearnedOrder(val layout: List<String>, items: List<String>) {
    private val placeOf = layout.withIndex().associate { it.value to it.index }
    private val placesOf = layout.indices.groupBy { Categories.of(layout[it]) }
    private val listed = items.mapNotNull { placeOf[it] }.toSet()

    /** Position in [layout], or null for an item that has no learned place. */
    fun placeOf(item: String): Int? = placeOf[item]

    /** The place in [layout] an item goes right after because of its category, or null when that says nothing. */
    fun placeOfCategory(item: String): Int? {
        val places = Categories.of(item)?.let { placesOf[it] } ?: return null
        val middle = places[places.size / 2]
        return places.filter { it in listed }.minByOrNull { abs(it - middle) } ?: middle
    }
}
