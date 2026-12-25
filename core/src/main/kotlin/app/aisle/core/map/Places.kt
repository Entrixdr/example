package app.aisle.core.map

import app.aisle.core.trip.Category

/**
 * Follows the trips from first to last and works out which views show the same place, and which place every product
 * belongs to. Only products that were read together, or ticked right next to a view, get a place here; the rest are loose.
 *
 * Going through the trips in order is what lets a product move only after two trips agree, and what keeps the
 * founder of a place, and with it the section's id, the same when later trips are added.
 */
internal class Places(private val walks: Walks) {
    private val products = walks.products
    private val home = IntArray(products.size) { NONE }
    private val homeFromView = BooleanArray(products.size)
    private val homeTrips = IntArray(products.size)
    private val awayAt = IntArray(products.size) { NONE }
    private val awayTrip = IntArray(products.size) { NONE }
    private val looseTrips = IntArray(products.size)
    private val lastLooseTrip = IntArray(products.size) { NONE }
    private val kinds = Array(products.size) { Kinds.of(products[it].readings[0]) }
    private val noticedBeside = HashMap<Int, MutableSet<Int>>()

    private val members = ArrayList<MutableSet<Int>>()
    private val categoryCounts = ArrayList<IntArray>()
    private val mergedInto = ArrayList<Int>()
    private val founders = ArrayList<String>()
    private val spot = IntArray(walks.moments.size) { NONE }

    /** For pairs of places of one category: the products seen in both, and the trips that had something else between them. */
    private val shared = HashMap<Pair<Int, Int>, MutableSet<Int>>()
    private val sharedTrips = HashMap<Pair<Int, Int>, MutableSet<Int>>()
    private val apartTrips = HashMap<Pair<Int, Int>, Int>()

    /** Who was there first where each product belongs: the founder of its place or, for a loose product, itself. */
    val founderOf: Array<String>

    /** The moment each product was first noticed. */
    val firstSeen = IntArray(products.size) { NONE }

    init {
        val firstKeys = arrayOfNulls<String>(products.size)
        for (trip in walks.trips) {
            val views = trip.filter { it.isView }
            for (view in views) spot[view.index] = place(view)
            for (i in trip.indices) if (!trip[i].isView) spot[trip[i].index] = placeSingle(trip, i)
            noteApart(views)
            for (moment in trip) for (p in moment.products) {
                if (firstKeys[p] != null) continue
                firstKeys[p] = moment.firstKey
                firstSeen[p] = moment.index
            }
        }
        founderOf = Array(products.size) { p -> if (home[p] != NONE) founders[root(home[p])] else firstKeys[p] ?: products[p].key }
    }

    /** Shelves of its category that a loose product was noticed right next to, though everything on them is of another kind. */
    fun besideOf(product: Int): Set<Int> = noticedBeside[product].orEmpty().map(::root).toSet()

    fun homeOf(product: Int): Int = if (home[product] == NONE) NONE else root(home[product])

    fun isSeenInView(product: Int): Boolean = homeFromView[product]

    /** Where a moment took place, or [NONE] for a loose product. */
    fun spotOf(moment: Moment): Int {
        val place = if (spot[moment.index] == NONE) NONE else root(spot[moment.index])
        if (place != NONE && members[place].isNotEmpty()) return place
        return moment.products.map(::homeOf).filter { it != NONE }.groupingBy { it }.eachCount()
            .entries.minWithOrNull(compareBy({ -it.value }, { it.key }))?.key ?: NONE
    }

    private fun root(place: Int): Int {
        var at = place
        while (mergedInto[at] != at) at = mergedInto[at]
        return at
    }

    private fun place(view: Moment): Int {
        val known = view.products.filter { home[it] != NONE }.groupBy { root(home[it]) }
        val viewCategory = plurality(view.products.asIterable())
        val best = known.entries
            .sortedWith(compareBy({ -it.value.size }, { !alike(viewCategory, categoryOf(it.key)) }, { it.key }))
            .firstOrNull { (place, there) -> isSamePlace(view, place, there) }
        val at = best?.key ?: found(view.firstKey)

        val unseen = view.products.filter { home[it] == NONE }
        val wouldBe = members[at].size + unseen.size
        val overflows = best != null && wouldBe > MOST_IN_PLACE && best.value.size < unseen.size
        val forUnseen = if (overflows) found(products[unseen[0]].key) else at
        for (p in view.products) {
            val from = home[p]
            when {
                from == NONE -> if (isStray(p, viewCategory)) seenAway(p, forUnseen, view.trip) else settle(p, forUnseen, true)
                root(from) == at -> confirm(p, view.trip, true)
                !homeFromView[p] && homeTrips[p] <= 1 -> settle(p, at, true)
                else -> seenAway(p, at, view.trip)
            }
        }
        for ((other, there) in known) if (other != at && members[other].isNotEmpty()) maybeMerge(at, other, there, view.trip)
        return root(if (overflows) forUnseen else at)
    }

    /** Ticked by its category's shelf on several trips and now seen on a shelf of something else. */
    private fun isStray(product: Int, viewCategory: Category?): Boolean =
        looseTrips[product] >= 2 && awayAt[product] == NONE && !alike(products[product].category, viewCategory)

    /** Shared products make two views one place, unless the rest of the view says these are strays from another shelf. */
    private fun isSamePlace(view: Moment, place: Int, there: List<Int>): Boolean {
        val rest = view.products.filter { it !in there }
        return rest.isEmpty() || there.size >= 2 && there.size * 2 >= view.products.size ||
            alike(plurality(rest), categoryOf(place))
    }

    private fun placeSingle(trip: List<Moment>, at: Int): Int {
        val moment = trip[at]
        val p = moment.products[0]
        val beside = listOfNotNull(
            (at - 1 downTo 0).firstOrNull { trip[it].isView }?.let { trip[it] }?.let { it to Walks.gap(it.to, moment.from) },
            (at + 1 until trip.size).firstOrNull { trip[it].isView }?.let { trip[it] }?.let { it to Walks.gap(moment.from, it.from) },
        ).filter { it.second <= BESIDE_MILLIS }.sortedBy { it.second }.map { root(spot[it.first.index]) }

        val from = homeOf(p)
        if (from != NONE && from in beside) {
            confirm(p, moment.trip, false)
            return from
        }
        val near = beside.firstOrNull { alike(products[p].category, categoryOf(it)) }
        if (from == NONE) {
            if (near != null && !isOddOneOut(p, near)) {
                settle(p, near, false)
                return near
            }
            if (near != null) noticedBeside.getOrPut(p) { LinkedHashSet() } += near
            if (lastLooseTrip[p] != moment.trip) {
                looseTrips[p]++
                lastLooseTrip[p] = moment.trip
            }
            return NONE
        }
        // A tick may come late, so it says little about where a product stands that has been seen on a shelf, unless that
        // very shelf was looked at on this trip and the product was still picked up somewhere else.
        val walkedPastHome = trip.any { it.isView && root(spot[it.index]) == from }
        if (near != null && (!homeFromView[p] || walkedPastHome)) seenAway(p, near, moment.trip)
        return near ?: from
    }

    /** Bleach ticked beside the washing powder: the right category, but there may be a better shelf for it. */
    private fun isOddOneOut(product: Int, place: Int): Boolean {
        val kind = kinds[product] ?: return false
        val others = members[place].mapNotNull { kinds[it] }
        return others.size >= 3 && kind !in others
    }

    private fun found(key: String): Int {
        members += LinkedHashSet<Int>()
        categoryCounts += IntArray(Category.entries.size)
        mergedInto += members.lastIndex
        var name = key
        var copy = 2
        while (name in founders) name = "$key#${copy++}"
        founders += name
        return members.lastIndex
    }

    private fun settle(product: Int, place: Int, fromView: Boolean) {
        val category = products[product].category?.ordinal
        if (home[product] != NONE) {
            members[root(home[product])] -= product
            if (category != null) categoryCounts[root(home[product])][category]--
        }
        home[product] = place
        homeFromView[product] = fromView
        homeTrips[product] = 1
        awayAt[product] = NONE
        members[place] += product
        if (category != null) categoryCounts[place][category]++
    }

    private fun confirm(product: Int, trip: Int, fromView: Boolean) {
        if (fromView) homeFromView[product] = true
        if (awayTrip[product] != trip) homeTrips[product]++
        awayAt[product] = NONE
    }

    private fun seenAway(product: Int, place: Int, trip: Int) {
        val agrees = awayAt[product] != NONE && root(awayAt[product]) == root(place)
        if (agrees && awayTrip[product] != trip) return settle(product, root(place), true)
        awayAt[product] = place
        awayTrip[product] = trip
    }

    /** Two places turn out to be one when several of their products are read together, not just one stray. */
    private fun maybeMerge(at: Int, other: Int, there: List<Int>, trip: Int) {
        if (!alike(categoryOf(at), categoryOf(other))) return
        val pair = minOf(at, other) to maxOf(at, other)
        val seenInBoth = shared.getOrPut(pair) { HashSet() }.apply { addAll(there) }
        val trips = sharedTrips.getOrPut(pair) { HashSet() }.apply { add(trip) }
        val smaller = minOf(members[at].size, members[other].size)
        if (seenInBoth.size < 2 || seenInBoth.size * 4 < smaller || trips.size <= (apartTrips[pair] ?: 0)) return
        if (members[at].size + members[other].size > MOST_IN_PLACE) return
        val (older, newer) = pair
        members[older] += members[newer]
        members[newer].clear()
        for (c in categoryCounts[older].indices) categoryCounts[older][c] += categoryCounts[newer][c]
        mergedInto[newer] = older
    }

    private fun noteApart(views: List<Moment>) {
        val stops = views.map { root(spot[it.index]) }
        val noted = HashSet<Pair<Int, Int>>()
        for (i in stops.indices) for (j in i + 2 until stops.size) {
            val pair = minOf(stops[i], stops[j]) to maxOf(stops[i], stops[j])
            if (pair.first == pair.second || pair in noted) continue
            val category = categoryOf(stops[i])
            if (category == null || category != categoryOf(stops[j])) continue
            if ((i + 1 until j).any { !alike(categoryOf(stops[it]), category) }) {
                noted += pair
                apartTrips.merge(pair, 1, Int::plus)
            }
        }
    }

    private fun categoryOf(place: Int): Category? = commonest(categoryCounts[place])

    private fun plurality(of: Iterable<Int>): Category? = commonest(of.map { products[it].category })

    companion object {
        const val NONE = -1
        private const val BESIDE_MILLIS = 40_000L

        /** A shelf longer than this is more use as two sections. Only holds back views that barely overlap. */
        private const val MOST_IN_PLACE = 24

        /** Not knowing is no reason to tell things apart. */
        fun alike(a: Category?, b: Category?) = a == null || b == null || a == b

        /** The category most of them have, or null when they have too little in common for one to speak for all. */
        fun commonest(categories: List<Category?>): Category? {
            val counts = IntArray(Category.entries.size)
            for (category in categories) if (category != null) counts[category.ordinal]++
            return commonest(counts)
        }

        private fun commonest(counts: IntArray): Category? {
            val most = counts.max()
            return if (most == 0 || most * 5 < counts.sum() * 2) null else Category.entries[counts.indexOf(most)]
        }
    }
}
