package app.aisle.ui.map

import androidx.compose.runtime.Immutable
import app.aisle.core.map.Aisle
import app.aisle.core.map.Answers
import app.aisle.core.map.Found
import app.aisle.core.map.SeenPlace
import app.aisle.data.ListItem
import app.aisle.data.TakenOut

/**
 * Where the search for a product stands. Apart from [MapState], because it has to answer while the map is still being drawn and
 * when it could not be.
 */
@Immutable
internal data class FindState(
    /** False until the shop is known, and when there is none. */
    val hasShop: Boolean = false,
    val isOpen: Boolean = false,
    val shelves: Shelves = Shelves.READING,
    /** In the shop's own order. */
    val aisles: List<AisleRow> = emptyList(),
    /** What is in the aisle that was tapped before anything was typed. */
    val aisle: InAisle? = null,
    /** Null while there is less to go by than two letters. */
    val answered: Answered? = null,
    /** The answer that was tapped last. */
    val chosen: Chosen? = null,
    /** The answer that was tapped as it stands on the list, which it can without being on the map. */
    val listed: List<ListItem> = emptyList(),
    /** What is about to be put on the map by hand. */
    val adding: String? = null,
    /** The names of the sections on the map by their ids. */
    val sections: Map<String, String> = emptyMap(),
    val nowMillis: Long = 0,
    /** The last change could not be stored, which only happens when the phone has no space left. */
    val isNotSaved: Boolean = false,
) {
    /** The section of what was tapped. It stays lit on the map after the sheet is closed, until something else is asked for. */
    val lit: String? get() = chosen?.found?.place?.sectionId
}

/** What there is to look through. */
internal enum class Shelves { READING, EMPTY, THERE, FAILED }

@Immutable
internal data class AisleRow(
    val aisle: Aisle,
    /** The sections of the map in it. Empty when the map does not say. */
    val holds: List<String> = emptyList(),
    val products: Int = 0,
)

/** The products of an aisle under the name of their section, null for those that the map leaves out. */
@Immutable
internal data class InAisle(val aisle: Aisle, val groups: List<Pair<String?, List<Found>>>)

/** Where the product stands in that aisle. It can have been seen somewhere else since. */
internal fun Found.placeIn(aisle: Aisle): SeenPlace = (listOf(place) + otherPlaces).firstOrNull { it.aisle?.id == aisle.id } ?: place

@Immutable
internal data class Answered(
    val query: String,
    /** Null when a fault kept the search from answering, which is not the same as finding nothing. */
    val answers: Answers?,
)

/** [found] is null once there is no place left where it was seen. */
@Immutable
internal data class Chosen(val found: Found?, val taken: List<Taken> = emptyList(), val isOpen: Boolean = true) {
    /** Until the search has caught up, it can still name places the product was just taken out of. */
    val places get() = found?.let { listOf(it.place) + it.otherPlaces }.orEmpty().filter { place -> taken.none { it.aisle == place.aisle } }
    val name: String? get() = found?.name ?: taken.firstOrNull()?.name
}

/** A product that was taken out of [aisle] a moment ago. */
@Immutable
internal class Taken(val name: String, val aisle: Aisle?, val undo: TakenOut)

/** Everything the search can ask for. */
internal class FindActions(
    val open: () -> Unit = {},
    val close: () -> Unit = {},
    val type: (text: String) -> Unit = {},
    /** Forgets what was typed and what was tapped. */
    val clear: () -> Unit = {},
    val openAisle: (id: Long?) -> Unit = {},
    val choose: (itemKeys: Set<String>) -> Unit = {},
    val closeChosen: () -> Unit = {},
    val takeOut: (found: Found, aisle: Aisle?) -> Unit = { _, _ -> },
    val putBack: (taken: Taken) -> Unit = {},
    val rename: (found: Found, name: String) -> Unit = { _, _ -> },
    /** Asks where [name] was seen. Null closes the question. */
    val startAdding: (name: String?) -> Unit = {},
    /** [aisleId] is null for someone who does not know. */
    val addTo: (name: String, aisleId: Long?) -> Unit = { _, _ -> },
    val addToNew: (name: String, aisleName: String) -> Unit = { _, _ -> },
    val addShelves: () -> Unit = {},
    val arrangeAisles: () -> Unit = {},
    val notSavedSeen: () -> Unit = {},
)
