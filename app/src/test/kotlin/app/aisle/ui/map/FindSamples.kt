package app.aisle.ui.map

import app.aisle.core.map.Aisle
import app.aisle.core.map.Answers
import app.aisle.core.map.EverSeen
import app.aisle.core.map.Found
import app.aisle.core.map.ProductSearch
import app.aisle.core.map.SeenPlace
import app.aisle.core.map.TripTrace

private fun everSeen(traces: List<TripTrace>): EverSeen {
    val seen = traces.flatMap { it.sightings }
    val lines = seen.groupBy { it.itemKey to it.aisle }.values.map { all ->
        val last = all.maxBy { it.atMillis }
        EverSeen.Line(last.itemKey, last.name, last.priceCents, last.aisle, all.size, last.atMillis, last.viewId)
    }
    val named = lines.mapTo(HashSet()) { it.viewId }
    return EverSeen(lines, seen.filter { it.viewId in named }.map { EverSeen.InView(it.viewId!!, it.itemKey, it.aisle?.id) }.distinct())
}

/** What the search says about a made-up shop, put together as the app does. */
internal class Asked(val shop: MadeUpShop = MadeUpShop.withAisles(), private val aisles: List<Aisle> = MadeUpShop.aisles) {
    val ready = shop.state(MadeUpShop.list)
    private val search = ProductSearch(everSeen(shop.traces))

    val closed = FindState(
        hasShop = true,
        shelves = if (search.isEmpty) Shelves.EMPTY else Shelves.THERE,
        aisles = aisles.map { aisle -> AisleRow(aisle, ready.map.sections.filter { it.aisle == aisle }.map { it.label }.distinct(), search.productsIn[aisle.id] ?: 0) },
        sections = ready.map.sections.associate { it.id to it.label },
        nowMillis = MadeUpShop.NOW,
    )
    val open = closed.copy(isOpen = true)

    fun answers(query: String) = search.find(query, ready.map, MadeUpShop.NOW)
    fun answered(query: String, answers: Answers? = answers(query)) = open.copy(answered = Answered(query, answers))

    fun inside(aisle: Aisle): FindState {
        val products = search.inAisle(aisle.id, ready.map, MadeUpShop.NOW).groupBy { it.placeIn(aisle).sectionId }
        return open.copy(aisle = InAisle(aisle, products.map { (section, found) -> closed.sections[section] to found }))
    }

    /** With the first answer to [query] tapped. */
    fun chosen(query: String): FindState {
        val found = answers(query).found.first()
        return closed.copy(chosen = Chosen(found), listed = MadeUpShop.list.filter { it.key in found.itemKeys })
    }
}

internal fun find(state: FindState, query: String = state.answered?.query.orEmpty(), actions: FindActions = FindActions()) = Find(state, query, actions = actions)

internal fun seen(
    name: String, aisle: Aisle?, beside: List<String> = emptyList(), daysAgo: Int = 0, mayHaveMoved: Boolean = false, also: List<SeenPlace> = emptyList(),
    isOnlyClose: Boolean = false,
) = Found(name, name, placeIn(aisle, beside, daysAgo, mayHaveMoved), also, setOf(name), isOnlyClose)

internal fun placeIn(aisle: Aisle?, beside: List<String> = emptyList(), daysAgo: Int = 0, mayHaveMoved: Boolean = false) =
    SeenPlace(aisle, null, beside, MadeUpShop.NOW - daysAgo * 86_400_000L, mayHaveMoved)
