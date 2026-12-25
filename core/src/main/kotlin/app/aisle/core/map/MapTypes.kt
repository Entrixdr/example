package app.aisle.core.map

import app.aisle.core.trip.Category

enum class SightingSource { SHELF, PICKED_UP, PRODUCT_SCAN }

/** One product noticed at one moment of a trip. */
data class Sighting(
    val itemKey: String,
    val name: String,
    val priceCents: Long?,
    val atMillis: Long,
    val source: SightingSource,
    /** Sightings with the same view were read together from one shelf. Null for what was ticked, scanned or typed by itself. */
    val viewId: Long? = null,
    /** Where the user said they were. */
    val aisle: Aisle? = null,
)

/** Everything noticed on one trip, oldest first. The current trip counts too. [tripId] tells it apart where that matters. */
data class TripTrace(val startedAtMillis: Long, val sightings: List<Sighting>, val tripId: Long = 0) {
    /**
     * Without the barcodes that were looked up far from any shelf reading or tick of the trip. A packet can be checked in the
     * kitchen as well, days before the shop. Whoever says which aisle they are in is in the shop.
     */
    fun inShop(): List<Sighting> {
        fun isLookedUp(sighting: Sighting) = sighting.source == SightingSource.PRODUCT_SCAN && sighting.viewId == null && sighting.aisle == null
        val sure = sightings.filterNot(::isLookedUp).map { it.atMillis }
        return sightings.filter { seen -> !isLookedUp(seen) || sure.any { Walks.gap(it, seen.atMillis) <= IN_SHOP_MILLIS } }
    }

    companion object {
        /** How close to a shelf reading or tick a barcode has to be looked up to have been in the shop. */
        const val IN_SHOP_MILLIS = 30 * 60_000L
    }
}

data class MapProduct(
    val itemKey: String,
    val name: String,
    val lastPriceCents: Long?,
    /** When [lastPriceCents] was read. The product can have been noticed since without a price. */
    val lastPriceAtMillis: Long?,
    val lastSeenAtMillis: Long,
    val timesSeen: Int,
    /** The aisle this product itself was last seen in. Null when none was given, whatever the section around it says. */
    val aisle: Aisle? = null,
    /** All the spellings it was read by, [itemKey] among them. */
    val itemKeys: Set<String> = setOf(itemKey),
)

enum class Certainty {
    /** Seen on one trip, or on several that do not agree on where it is. */
    SKETCH,

    /** Two trips agree on where it is. */
    LIKELY,

    /** Three or more recent trips agree. */
    SETTLED,
}

data class MapSection(
    /** Stays the same as the map grows, so the screen can animate and remember what was open. */
    val id: String,
    val label: String,
    val category: Category?,
    /** Most often seen first. */
    val products: List<MapProduct>,
    val certainty: Certainty,
    /** True when recent trips went past where this should be without seeing any of it. */
    val isStale: Boolean,
    val lastSeenAtMillis: Long,
    /** Null when none was given for anything in it. Things in different aisles are never one section. */
    val aisle: Aisle? = null,
)

/** [sections] are in walking order from the door. */
data class StoreMap(
    val sections: List<MapSection>,
    /** The section of the newest sighting of the current trip, if there is one. */
    val lastHere: String?,
    val tripsUsed: Int,
)

/** Where a list item is on the map. */
sealed interface Whereabouts {
    val sectionId: String

    data class Seen(override val sectionId: String) : Whereabouts

    /** Never seen here; the section holds things of the same category. */
    data class Likely(override val sectionId: String) : Whereabouts
}
