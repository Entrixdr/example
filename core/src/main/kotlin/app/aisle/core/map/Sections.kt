package app.aisle.core.map

import app.aisle.core.trip.Categories
import app.aisle.core.trip.Category
import kotlin.math.abs

/**
 * Turns places and loose products into the sections of the map, in walking order.
 *
 * What was read off one shelf is already together. Here, whatever lies next to each other on the walk and has the same
 * category joins, until a section gets too long to be useful.
 */
internal class Sections(private val walks: Walks, private val places: Places) {
    /** Something that is certainly in one spot: a place, or one loose product. */
    private class Spot(val place: Int) {
        val isPlace = place != Places.NONE
        val products = ArrayList<Int>()
        var category: Category? = null
    }

    private val spots = ArrayList<Spot>()
    private val spotOfProduct = IntArray(walks.products.size)
    private val spotOfMoment: IntArray
    private val kinds = Array(walks.products.size) { Kinds.of(walks.products[it].readings[0]) }

    /** Product numbers of each section, in walking order. */
    val sections: List<List<Int>>

    /** Section number of each moment. */
    val sectionOfMoment: IntArray

    /** Routes past the sections. */
    val routes: Routes

    init {
        val spotOfPlace = HashMap<Int, Int>()
        for (p in walks.products.indices) {
            val place = places.homeOf(p)
            val spot = if (place == Places.NONE) addSpot(place) else spotOfPlace.getOrPut(place) { addSpot(place) }
            spots[spot].products += p
            spotOfProduct[p] = spot
        }
        for (spot in spots) spot.category = Places.commonest(spot.products.map { walks.products[it].category })
        spotOfMoment = IntArray(walks.moments.size) { i ->
            val moment = walks.moments[i]
            spotOfPlace[places.spotOf(moment)] ?: spotOfProduct[moment.products[0]]
        }

        val groupOfSpot = join()
        val unordered = Routes(groupOfSpot.max() + 1, visits { groupOfSpot[spotOfMoment[it]] })
        val productsOf = List(groupOfSpot.max() + 1) { ArrayList<Int>() }
        for (p in walks.products.indices) productsOf[groupOfSpot[spotOfProduct[p]]] += p
        val order = unordered.order { keyFor(productsOf[it]) }
        val placeInOrder = IntArray(order.size).also { order.forEachIndexed { i, group -> it[group] = i } }
        sections = order.map { productsOf[it] }
        sectionOfMoment = IntArray(spotOfMoment.size) { placeInOrder[groupOfSpot[spotOfMoment[it]]] }
        routes = Routes(sections.size, visits { sectionOfMoment[it] })
    }

    private fun addSpot(place: Int): Int {
        spots += Spot(place)
        return spots.lastIndex
    }

    private fun visits(stopOf: (Int) -> Int): List<List<Visit>> =
        walks.trips.map { trip -> trip.map { Visit(stopOf(it.index), it.products.size, it.from, it.to) } }

    /** The walking order knows a stop by its item key and guesses its department from that, so pick one that is typical. */
    private fun keyFor(products: List<Int>): String {
        val category = Places.commonest(products.map { walks.products[it].category })
        val typical = products.firstOrNull { Categories.of(walks.products[it].key) == category }
            ?: products.firstOrNull { walks.products[it].category == category }
        return walks.products[typical ?: products[0]].key
    }

    /** Group number of every spot; the numbers run from 0 without gaps. */
    private fun join(): IntArray {
        val groupOf = IntArray(spots.size) { it }
        fun root(spot: Int): Int {
            var at = spot
            while (groupOf[at] != at) at = groupOf[at]
            return at
        }

        val routes = Routes(spots.size, visits { spotOfMoment[it] })
        val order = routes.order { keyFor(spots[it].products) }
        val chains = LinkedHashMap<Category, MutableList<Int>>()
        for (at in order.indices) spots[order[at]].category?.let { chains.getOrPut(it) { ArrayList() } += at }
        for (chain in chains.values) {
            for (group in Chain(routes, order, chain).joined()) for (at in group) {
                val one = root(order[group[0]])
                val other = root(order[at])
                groupOf[maxOf(one, other)] = minOf(one, other)
            }
        }
        for ((spot, neighbour) in followers()) {
            val one = root(spot)
            val other = root(neighbour)
            groupOf[maxOf(one, other)] = minOf(one, other)
        }
        val numbers = HashMap<Int, Int>()
        return IntArray(spots.size) { spot -> numbers.getOrPut(root(spot)) { numbers.size } }
    }

    /** What has no category goes with whatever was noticed closest in time to it. */
    private fun followers(): List<Pair<Int, Int>> {
        val votes = HashMap<Int, HashMap<Int, Double>>()
        for (trip in walks.trips) for (i in trip.indices) {
            val spot = spotOfMoment[trip[i].index]
            if (spots[spot].category != null || spots[spot].products.size > FEW_PRODUCTS) continue
            for (j in listOf(i - 1, i + 1)) {
                val neighbour = trip.getOrNull(j) ?: continue
                val other = spotOfMoment[neighbour.index]
                val gap = if (j < i) Walks.gap(neighbour.to, trip[i].from) else Walks.gap(trip[i].to, neighbour.from)
                if (other == spot || spots[spot].isPlace && gap > BESIDE_MILLIS) continue
                votes.getOrPut(spot) { HashMap() }.merge(other, 1.0 / (15_000 + gap.toDouble()), Double::plus)
            }
        }
        return votes.entries.sortedBy { it.key }.map { (spot, of) ->
            spot to of.entries.sortedWith(compareBy({ -it.value }, { it.key })).first().key
        }
    }

    /**
     * All spots of one category, by their position in [order]. First the places that lie next to each other join, the most
     * alike first; then each loose product picks the section that suits it best; what is left over joins its neighbours.
     */
    private inner class Chain(private val routes: Routes, private val order: List<Int>, private val chain: List<Int>) {
        private inner class Link(val spots: List<Int>) {
            val size = spots.sumOf { spotAt(it).products.size }
            val firstPlace = spots.firstOrNull { spotAt(it).isPlace }
            val lastPlace = spots.lastOrNull { spotAt(it).isPlace }
            val kindCounts = spots.flatMap { spotAt(it).products }.mapNotNull { kinds[it] }.groupingBy { it }.eachCount()
        }

        private fun spotAt(position: Int) = spots[order[position]]

        fun joined(): List<List<Int>> {
            val (places, loose) = chain.partition { spotAt(it).isPlace }
            val sections = joinNeighbours(places.map { Link(listOf(it)) }).toMutableList()
            val leftOver = ArrayList<Link>()
            val choices = loose.map { Link(listOf(it)) }.map { link -> link to sections.maxOfOrNull { appealTo(link, it) } }
            for ((link, _) in choices.sortedByDescending { it.second ?: NEVER }) {
                val best = sections.indices.maxByOrNull { appealTo(link, sections[it]) }
                if (best == null || appealTo(link, sections[best]) == NEVER) leftOver += link
                else sections[best] = Link((sections[best].spots + link.spots).sorted())
            }
            return joinNeighbours((sections + leftOver).sortedBy { it.firstPlace ?: it.spots[0] }).map { it.spots }
        }

        private fun joinNeighbours(chain: List<Link>): List<Link> {
            val links = chain.toMutableList()
            val appeal = links.zipWithNext(::appeal).toMutableList()
            while (true) {
                val best = appeal.indices.maxByOrNull { appeal[it] } ?: break
                if (appeal[best] == NEVER) break
                links[best] = Link(links[best].spots + links[best + 1].spots)
                links.removeAt(best + 1)
                appeal.removeAt(best)
                if (best > 0) appeal[best - 1] = appeal(links[best - 1], links[best])
                if (best < appeal.size) appeal[best] = appeal(links[best], links[best + 1])
            }
            return links
        }

        private fun appeal(a: Link, b: Link): Double {
            val bothPlaces = a.lastPlace != null && b.firstPlace != null
            if (a.size + b.size > if (bothPlaces) MOST_JOINED else MOST_WITH_LOOSE) return NEVER
            val from = if (bothPlaces) a.lastPlace else a.spots.last()
            val to = if (bothPlaces) b.firstPlace else b.spots.first()
            val enough = if (bothPlaces) 2.0 else sureEnough(from, to)
            val between = between(minOf(from, to), maxOf(from, to), enough)
            if (between >= enough || bothPlaces && isLongWalk(order[from], order[to])) return NEVER
            return alikeness(a, b) - between / 10
        }

        /** What a loose product weighs: things of its own kind, having been noticed right there, and what lies between. */
        private fun appealTo(loose: Link, section: Link): Double {
            if (loose.size + section.size > MOST_WITH_LOOSE) return NEVER
            val at = loose.spots[0]
            val closest = section.spots.filter { spotAt(it).isPlace }.minBy { abs(it - at) }
            val alikeness = alikeness(loose, section)
            val enough = sureEnough(at, closest) * (1 + alikeness)
            val between = between(minOf(at, closest), maxOf(at, closest), enough)
            if (between >= enough) return NEVER
            val beside = places.besideOf(spotAt(at).products[0])
            val wasBeside = section.spots.any { spotAt(it).isPlace && spotAt(it).place in beside }
            return alikeness + (if (wasBeside) 0.5 else 0.0) - 0.6 * between / enough - abs(closest - at) / 1e6
        }

        /** One tick may have come late or on the way back, so a loose product needs more to prove that it stands apart. */
        private fun sureEnough(a: Int, b: Int): Double =
            if (listOf(a, b).any { !spotAt(it).isPlace && routes.tripsPast(order[it]) < 2 }) 4.0 else 3.0

        /** Share of products that are of the kind the other link has most of. */
        private fun alikeness(a: Link, b: Link): Double {
            val (few, many) = if (a.size < b.size) a to b else b to a
            val kind = few.kindCounts.entries.minWithOrNull(compareBy({ -it.value }, { it.key }))?.key ?: return 0.0
            return (many.kindCounts[kind] ?: 0).toDouble() / many.size
        }

        /** How sure it is that something else lies between two spots. Stops counting at [enough]. */
        private fun between(from: Int, to: Int, enough: Double): Double {
            var sure = 0.0
            for (at in from + 1 until to) {
                val other = spotAt(at)
                if (other.category == spotAt(from).category || other.category == null && !other.isPlace) continue
                val witnessed = (if (routes.lead(order[from], order[at]) > 0) 0.5 else 0.0) + (if (routes.lead(order[at], order[to]) > 0) 0.5 else 0.0)
                sure += witnessed * when {
                    other.isPlace -> 2.0
                    routes.tripsPast(order[at]) >= 2 -> 1.5
                    else -> 1.0
                }
                if (sure >= enough) break
            }
            return sure
        }

        /** Nothing was noticed in between, but every trip took minutes to get from one to the other. */
        private fun isLongWalk(a: Int, b: Int): Boolean {
            val gaps = routes.routes.mapNotNull { route ->
                val one = route.firstOrNull { it.stop == a }
                val other = route.firstOrNull { it.stop == b }
                if (one == null || other == null) null else minOf(Walks.gap(one.to, other.from), Walks.gap(other.to, one.from))
            }
            return gaps.isNotEmpty() && gaps.all { it > LONG_WALK_MILLIS }
        }
    }

    private companion object {
        const val NEVER = Double.NEGATIVE_INFINITY
        const val BESIDE_MILLIS = 40_000L
        const val LONG_WALK_MILLIS = 4 * 60_000L

        /** A view of this many unknown products or fewer is not worth a section of its own next to another shelf. */
        const val FEW_PRODUCTS = 2

        /** Past this, a list of products no longer helps to find one of them. */
        const val MOST_JOINED = 15

        /** A product more in a long section is still better than a section of its own right beside it. */
        const val MOST_WITH_LOOSE = 20
    }
}
