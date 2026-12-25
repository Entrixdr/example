package app.aisle.ui.map

import androidx.compose.runtime.Immutable
import app.aisle.core.map.MapSection
import app.aisle.core.map.StoreMap
import app.aisle.core.map.Whereabouts
import app.aisle.core.walk.FloorPlan
import app.aisle.core.walk.Here
import app.aisle.data.ActiveTrip
import app.aisle.data.ListItem
import app.aisle.data.Store
import app.aisle.walk.SectionFinder
import kotlinx.serialization.Serializable

internal sealed interface MapState {
    /** Before the first read. Nothing is shown, so the empty map does not flash up on every start. */
    data object Loading : MapState

    data object NoShop : MapState

    @Immutable
    data class Ready(
        val shop: Store,
        val map: StoreMap,
        /** In walking order from the door, one for each section of [map]. */
        val stops: List<Stop>,
        /** Things to get that were never seen here. */
        val missing: List<Missing> = emptyList(),
        val next: Next? = null,
        /** Things on the list, ticked or not. */
        val listSize: Int = 0,
        val view: MapView = MapView.ROUTE,
        val shape: Shape = Shape(),
        val sheet: MapSheet? = null,
        val nowMillis: Long = 0,
        /** The map could not be drawn, so [map] is empty. */
        val hasFailed: Boolean = false,
        /** The last change could not be stored, which only happens when the phone has no space left. */
        val isNotSaved: Boolean = false,
    ) : MapState {
        val here: Stop? get() = stop(map.lastHere)
        val isAllPicked: Boolean get() = listSize > 0 && missing.isEmpty() && stops.all { it.toGet.isEmpty() }

        fun stop(id: String?): Stop? = if (id == null) null else stops.find { it.section.id == id }
    }
}

internal enum class MapView { ROUTE, SHAPE }

/** A section as one stop on the way round the shop. */
@Immutable
internal data class Stop(
    val section: MapSection,
    /** The one nearest the door is 1. */
    val number: Int,
    val toGet: List<ListItem> = emptyList(),
    val picked: List<ListItem> = emptyList(),
) {
    val id: String get() = section.id
}

/** [near] is the section with things of the same sort, when there is one. */
@Immutable
internal data class Missing(val item: ListItem, val near: Stop?)

/** Where to go for the next thing on the list. [stopsOn] counts from where the user was last, and is negative for going back. */
@Immutable
internal data class Next(val stop: Stop, val stopsOn: Int?)

/** What there is to say about the shop's shape. [plan] is null until it was worked out. */
@Immutable
internal data class Shape(
    val plan: FloorPlan? = null,
    /** Where the user is, going by their steps. */
    val here: Here? = null,
    val tracking: Tracking = Tracking.OFF,
    val refusal: Refusal? = null,
    /** The shape could not be worked out. */
    val hasFailed: Boolean = false,
)

internal enum class Tracking {
    /** The phone has no step detector or no turn sensors. */
    IMPOSSIBLE,

    OFF,

    /** On, and waiting for the first shelf scan or tick. */
    WAITING,

    RUNNING,

    /** The user pressed Stop on this trip. */
    STOPPED,
}

/** The user said no to the phone's question about physical activity. */
internal enum class Refusal {
    CAN_ASK_AGAIN,

    /** The phone no longer shows the question. Only its settings can change that. */
    ONLY_IN_SETTINGS,
}

/** What opens over the map. Only one at a time. */
@Serializable
internal sealed interface MapSheet {
    @Serializable data class Section(val id: String) : MapSheet
    @Serializable data object Sections : MapSheet
    @Serializable data object NotFound : MapSheet
}

/** Everything the map can ask for. */
internal class MapActions(
    val show: (view: MapView) -> Unit = {},
    val open: (sheet: MapSheet?) -> Unit = {},
    val tick: (id: Long) -> Unit = {},
    val putBack: (id: Long) -> Unit = {},
    val add: (name: String) -> Unit = {},
    val turnOnTracking: () -> Unit = {},
    val stopTracking: () -> Unit = {},
    val openPhoneSettings: () -> Unit = {},
    val scanShelf: () -> Unit = {},
    val openList: () -> Unit = {},
    val notSavedSeen: () -> Unit = {},
)

/** The nearest stop from here on with something to get, or failing that the nearest one back. */
internal fun nextStop(stops: List<Stop>, hereId: String?): Next? {
    val wanted = stops.filter { it.toGet.isNotEmpty() }
    val here = stops.find { it.id == hereId }?.number ?: return wanted.firstOrNull()?.let { Next(it, null) }
    val next = wanted.firstOrNull { it.number >= here } ?: wanted.lastOrNull() ?: return null
    return Next(next, next.number - here)
}

/** Puts the list on the map. */
internal fun readyMap(trip: ActiveTrip, finder: SectionFinder, nowMillis: Long): MapState.Ready {
    val whereabouts = trip.items.associateWith { finder.find(it.key) }
    val found = trip.items.filter { whereabouts[it] is Whereabouts.Seen }.groupBy { whereabouts.getValue(it)?.sectionId }
    val stops = finder.map.sections.mapIndexed { i, section ->
        val (picked, toGet) = found[section.id].orEmpty().partition { it.pickedAtMillis != null }
        Stop(section, i + 1, toGet, picked)
    }
    val missing = trip.items.filter { it.pickedAtMillis == null && whereabouts[it] !is Whereabouts.Seen }
        .map { item -> Missing(item, stops.find { it.id == whereabouts[item]?.sectionId }) }
    return MapState.Ready(
        trip.store, finder.map, stops, missing, nextStop(stops, finder.map.lastHere), trip.items.size, nowMillis = nowMillis,
    )
}

/** The screen without a map on it. */
internal fun failedMap(trip: ActiveTrip, nowMillis: Long) = MapState.Ready(
    trip.store, StoreMap(emptyList(), null, 0), emptyList(), listSize = trip.items.size, nowMillis = nowMillis, hasFailed = true,
)
