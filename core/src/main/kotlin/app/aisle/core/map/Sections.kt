package app.aisle.core.map

import app.aisle.core.trip.Categories
import app.aisle.core.trip.Category
import kotlin.math.abs

/**
 * Turns places and loose products into the sections of the map, in walking order.
 *
 * What was read off one shelf is already together. Here, whatever lies next to each other on the walk and has the same
 * category joins, until a section gets too long to be useful. Nothing joins across aisles.
 */
internal class Sections(private val walks: Walks, private val places: Places) {
    /** Something that is certainly in one spot: a place, or one loose product. */
    private class Spot(val place: Int) {
        val isPlace = place != Places.NONE
        val products = ArrayList<Int>()
        var category: Category? = null
        var aisle: Long? = null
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
        for (spot in spots) {
            spot.category = categoryOf(spot.products)
            spot.aisle = aisleOf(spot.products)?.id
        }
        spotOfMoment = IntArray(walks.moments.size) { i ->
            val moment = walks.moments[i]
            spotOfPlace[places.spotOf(moment)] ?: spotOfProduct[moment.products[0]]
        }

        val groupOfSpot = join()
        val productsOf = List(groupOfSpot.max() + 1) { ArrayList<Int>() }
        for (p in walks.products.indices) productsOf[groupOfSpot[spotOfProduct[p]]] += p
        val unordered = Routes(productsOf.size, visits { groupOfSpot[spotOfMoment[it]] }) { categoryOf(productsOf[it]) }
        val order = unordered.order { keyFor(productsOf[it]) }
        for ((product, from, to) in strays(order.map { productsOf[it] })) {
            productsOf[order[from]] -= product
            productsOf[order[to]] += product
        }
        val placeInOrder = IntArray(order.size).also { order.forEachIndexed { i, group -> it[group] = i } }
        sections = order.map { productsOf[it] }
        sectionOfMoment = IntArray(spotOfMoment.size) { placeInOrder[groupOfSpot[spotOfMoment[it]]] }
        routes = Routes(sections.size, visits { sectionOfMoment[it] }) { categoryOf(sections[it]) }
    }

    /**
     * Things read once at the edge of a shelf that belong on the shelf next to it: product, section, better section. When
     * that goes for much of a shelf, it is a shelf with one of everything.
     */
    private fun strays(sections: List<List<Int>>): List<Triple<Int, Int, Int>> = sections.flatMapIndexed { at, products ->
        val nextDoor = listOf(at - 1, at + 1).filter { it in sections.indices }
        products.filter { places.mayBeStray(it) }.mapNotNull { p ->
            fun likes(section: Int) = sections[section].count { kinds[it] == kinds[p] }
            val aisle = walks.aisles[p]
            val better = nextDoor.filter { likes(it) >= FEWEST_LIKES && (aisle == null || aisle.id == aisleOf(sections[it])?.id) }.maxByOrNull(::likes)
            if (better == null || likes(at) > 1) null else Triple(p, at, better)
        }.takeIf { it.size * 3 <= products.size }.orEmpty()
    }

    private fun addSpot(place: Int): Int {
        spots += Spot(place)
        return spots.lastIndex
    }

    private fun visits(stopOf: (Int) -> Int): List<List<Visit>> =
        walks.trips.map { trip -> trip.map { Visit(stopOf(it.index), it.products.size, it.from, it.to) } }

    private fun categoryOf(products: List<Int>): Category? = Places.commonest(products.map { walks.products[it].category })

    /** The one aisle of those that have any. */
    fun aisleOf(products: List<Int>): Aisle? = products.firstNotNullOfOrNull { walks.aisles[it] }

    private fun mayMeet(oneAisle: Long?, otherAisle: Long?) = oneAisle == null || otherAisle == null || oneAisle == otherAisle

    /** The walking order knows a stop by its item key and guesses its department from that, so pick one that is typical. */
    private fun keyFor(products: List<Int>): String {
        val category = categoryOf(products)
        val typical = products.firstOrNull { Categories.of(walks.products[it].key) == category }
            ?: products.firstOrNull { walks.products[it].category == category }
        return walks.products[typical ?: products[0]].key
    }

    /** Group number of every spot; the numbers run from 0 without gaps. */
    private fun join(): IntArray {
        val groupOf = IntArray(spots.size) { it }
        val aisleOfGroup = Array(spots.size) { spots[it].aisle }
        fun root(spot: Int): Int {
            var at = spot
            while (groupOf[at] != at) at = groupOf[at]
            return at
        }

        val routes = Routes(spots.size, visits { spotOfMoment[it] }) { spots[it].category }
        val order = routes.order { keyFor(spots[it].products) }
        fun join(one: Int, other: Int) {
            val a = root(one)
            val b = root(other)
            if (!mayMeet(aisleOfGroup[a], aisleOfGroup[b])) return
            groupOf[maxOf(a, b)] = minOf(a, b)
            aisleOfGroup[minOf(a, b)] = aisleOfGroup[a] ?: aisleOfGroup[b]
        }
        val named = withTheirLike(routes, order) { p, other ->
            Locator.stands(walks.products[p].readings[0], walks.products[p].category, walks.products[other].readings[0], walks.products[other].category)
        }
        for ((spot, shelf) in named) join(spot, shelf)
        val chains = LinkedHashMap<Category, MutableList<Int>>()
        for (at in order.indices) if (order[at] !in named) spots[order[at]].category?.let { chains.getOrPut(it) { ArrayList() } += at }
        for (chain in chains.values) {
            for (group in Chain(routes, order, chain).joined()) for (at in group) join(order[group[0]], order[at])
        }
        val withPlace = spots.indices.filter { spots[it].isPlace }.map(::root).toSet()
        val ofOtherCategory = withTheirLike(routes, order) { p, other -> kinds[p] != null && kinds[p] == kinds[other] }
        for ((spot, shelf) in ofOtherCategory) if (root(spot) !in withPlace) join(spot, shelf)
        for ((spot, neighbour) in followers()) join(spot, neighbour)
        val numbers = HashMap<Int, Int>()
        return IntArray(spots.size) { spot -> numbers.getOrPut(root(spot)) { numbers.size } }
    }

    /**
     * The shelf that has the most of what [isLike] a loose product, unless too much lies between: "eggs" in the fridge that has
     * "Free Range Eggs", whatever else is in there.
     */
    private fun withTheirLike(routes: Routes, order: List<Int>, isLike: (Int, Int) -> Boolean): Map<Int, Int> {
        val at = IntArray(order.size).also { order.forEachIndexed { i, spot -> it[spot] = i } }
        val shelves = spots.indices.filter { spots[it].isPlace }
        val found = LinkedHashMap<Int, Int>()
        for (loose in spots.indices) {
            if (spots[loose].isPlace) continue
            val product = spots[loose].products[0]
            // One tick may have come late. Several are surer than something that was read once at the edge of a shelf.
            val isOneTick = routes.tripsPast(loose) < 2
            val enough = if (isOneTick) FAR_FOR_ONE_TICK else FAR_APART
            shelves.filter { mayMeet(spots[it].aisle, spots[loose].aisle) }
                .map { shelf -> shelf to spots[shelf].products.count { isLike(product, it) && (isOneTick || !places.mayBeStray(it)) } }
                .filter { (shelf, likes) ->
                    likes > 0 && between(routes, order, minOf(at[loose], at[shelf]), maxOf(at[loose], at[shelf]), enough) < enough
                }
                .maxWithOrNull(compareBy({ it.second }, { -abs(at[it.first] - at[loose]) }))
                ?.let { found[loose] = it.first }
        }
        return found
    }

    /** How sure it is that something else lies between two positions of [order]. Stops counting at [enough]. */
    private fun between(routes: Routes, order: List<Int>, from: Int, to: Int, enough: Double): Double {
        var sure = 0.0
        for (at in from + 1 until to) {
            val other = spots[order[at]]
            if (other.category == spots[order[from]].category || other.category == null && !other.isPlace) continue
            val witnessed = listOf(routes.lead(order[from], order[at]), routes.lead(order[at], order[to])).count { it > 0 }
            sure += witnessed / 2.0 * when {
                other.isPlace -> 2.0
                routes.tripsPast(order[at]) >= 2 -> 1.5
                else -> 1.0
            }
            if (sure >= enough) break
        }
        return sure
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
                if (!mayMeet(spots[spot].aisle, spots[other].aisle)) continue
                if (other == spot || spots[spot].isPlace && gap > Places.BESIDE_MILLIS) continue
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
            val aisle = spots.firstNotNullOfOrNull { spotAt(it).aisle }
            val kindCounts = spots.flatMap { spotAt(it).products }.mapNotNull { kinds[it] }.groupingBy { it }.eachCount()
        }

        private fun spotAt(position: Int) = spots[order[position]]

        fun joined(): List<List<Int>> {
            val (places, loose) = chain.partition { spotAt(it).isPlace }
            val byAisle = places.map { Link(listOf(it)) }.groupBy { it.aisle }.values
            val sections = joinNeighbours(byAisle.flatMap(::joinNeighbours).sortedBy { it.firstPlace }).toMutableList()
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
            if (!mayMeet(a.aisle, b.aisle)) return NEVER
            if (a.size + b.size > if (bothPlaces) MOST_JOINED else MOST_WITH_LOOSE) return NEVER
            val from = if (bothPlaces) a.lastPlace else a.spots.last()
            val to = if (bothPlaces) b.firstPlace else b.spots.first()
            val enough = if (bothPlaces) 2.0 else sureEnough(from, to)
            val between = between(routes, order, minOf(from, to), maxOf(from, to), enough)
            if (between >= enough || bothPlaces && isLongWalk(order[from], order[to])) return NEVER
            return alikeness(a, b) - between / 10
        }

        /** What a loose product weighs: things of its own kind, having been noticed right there, and what lies between. */
        private fun appealTo(loose: Link, section: Link): Double {
            if (loose.size + section.size > MOST_WITH_LOOSE || !mayMeet(loose.aisle, section.aisle)) return NEVER
            val at = loose.spots[0]
            val closest = section.spots.filter { spotAt(it).isPlace }.minBy { abs(it - at) }
            val alikeness = alikeness(loose, section)
            val enough = sureEnough(at, closest) * (1 + alikeness)
            val between = between(routes, order, minOf(at, closest), maxOf(at, closest), enough)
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
        const val LONG_WALK_MILLIS = 4 * 60_000L

        /** A view of this many unknown products or fewer is not worth a section of its own next to another shelf. */
        const val FEW_PRODUCTS = 2

        /** This much in between, and the same thing is in two spots of the shop. */
        const val FAR_APART = 4.0
        const val FAR_FOR_ONE_TICK = 8.0

        /** Fewer of a kind may all be strays themselves. */
        const val FEWEST_LIKES = 3

        /** Past this, a list of products no longer helps to find one of them. */
        const val MOST_JOINED = 15

        /** A product more in a long section is still better than a section of its own right beside it. */
        const val MOST_WITH_LOOSE = 20
    }
}
