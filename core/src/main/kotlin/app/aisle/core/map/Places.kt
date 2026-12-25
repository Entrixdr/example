package app.aisle.core.map

import app.aisle.core.trip.Category

/**
 * Follows the trips from first to last and works out which views show the same place, and which place every product
 * belongs to. Only products that were read together, or ticked right next to a view, get a place here; the rest are loose.
 *
 * Going through the trips in order is what lets a product move only after two trips agree, and what keeps the
 * founder of a place, and with it the section's id, the same when later trips are added.
 *
 * Where the user said which aisle they were in, that settles it: a place is never in two aisles.
 */
internal class Places(private val walks: Walks) {
    private val products = walks.products
    private val home = IntArray(products.size) { NONE }
    private val homeFromView = BooleanArray(products.size)
    private val lastTripAtHome = IntArray(products.size) { NONE }
    private val tripsAtHome = IntArray(products.size)
    private val awayAt = IntArray(products.size) { NONE }
    private val awayTrip = IntArray(products.size) { NONE }
    private val wasLoose = BooleanArray(products.size)
    private val kinds = Array(products.size) { Kinds.of(products[it].readings[0]) }
    private val noticedBeside = HashMap<Int, MutableSet<Int>>()

    private val members = ArrayList<MutableSet<Int>>()
    private val categoryCounts = ArrayList<IntArray>()
    private val mergedInto = ArrayList<Int>()
    private val founders = ArrayList<String>()
    private val aisles = ArrayList<Long?>()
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
                if (home[p] != NONE && awayTrip[p] != moment.trip && lastTripAtHome[p] != moment.trip) {
                    lastTripAtHome[p] = moment.trip
                    tripsAtHome[p]++
                }
                if (firstKeys[p] != null) continue
                firstKeys[p] = moment.firstKey
                firstSeen[p] = moment.index
            }
        }
        letGoOfLateTicks()
        founderOf = Array(products.size) { p -> if (home[p] != NONE) founders[root(home[p])] else firstKeys[p] ?: products[p].key }
    }

    /**
     * True for what only one trip saw at its place, among things of other kinds: it may have been the edge of the next shelf. A
     * second trip that sees it there settles it, whatever kind it is.
     */
    fun mayBeStray(product: Int): Boolean = home[product] != NONE && homeFromView[product] && tripsAtHome[product] == 1 && isOnlyOfItsKind(product)

    private fun isOnlyOfItsKind(product: Int): Boolean {
        val counts = kindCounts(members[homeOf(product)])
        return counts[kinds[product]] == 1 && counts.values.sum() > FEWEST_TELLING
    }

    /** Ticked beside a shelf once without being the kind of thing that is on it, while there is a shelf for its kind. */
    private fun letGoOfLateTicks() {
        val counts = members.map(::kindCounts)
        for (p in products.indices) {
            if (home[p] == NONE || homeFromView[p] || !isOnlyOfItsKind(p)) continue
            if (counts.any { (it[kinds[p]] ?: 0) >= FEWEST_TELLING }) unsettle(p)
        }
    }

    /** Shelves of its category that a loose product was noticed right next to, though everything on them is of another kind. */
    fun besideOf(product: Int): Set<Int> = noticedBeside[product].orEmpty().map(::root).toSet()

    fun homeOf(product: Int): Int = if (home[product] == NONE) NONE else root(home[product])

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
            .firstOrNull { (place, there) -> mayBeIn(place, view.aisle) && isSamePlace(view, place, there) }
        val at = best?.key ?: found(view.firstKey)
        aisles[at] = aisles[at] ?: view.aisle

        val unseen = view.products.filter { home[it] == NONE }
        val wouldBe = members[at].size + unseen.size
        val overflows = best != null && wouldBe > MOST_IN_PLACE && best.value.size < unseen.size
        val forUnseen = if (overflows) found(products[unseen[0]].key).also { aisles[it] = view.aisle } else at
        for (p in view.products) {
            val from = home[p]
            when {
                from == NONE -> if (isStray(p, viewCategory)) seenAway(p, forUnseen, view.trip, true) else settle(p, forUnseen, true)
                root(from) == at -> confirm(p, true)
                else -> seenAway(p, at, view.trip, true)
            }
        }
        for ((other, there) in known) if (root(other) != root(at)) maybeMerge(root(at), root(other), there, view.trip)
        return root(if (overflows) forUnseen else at)
    }

    private fun mayBeIn(place: Int, aisle: Long?): Boolean = aisle == null || aisles[place] == null || aisles[place] == aisle

    /** Picked up before among its own category, as far as anyone knows, and now on a shelf of something else. */
    private fun isStray(product: Int, viewCategory: Category?): Boolean =
        wasLoose[product] && !alike(products[product].category, viewCategory)

    /** Shared products make two views one place, unless the rest of the view says these are strays from another shelf. */
    private fun isSamePlace(view: Moment, place: Int, there: List<Int>): Boolean {
        val rest = view.products.filter { it !in there }
        return rest.isEmpty() || there.size >= 2 && there.size * 2 > view.products.size ||
            alike(plurality(rest), categoryOf(place)) && !(mayBeStrays(there, rest) && areStrangers(rest, members[place] - there.toSet()))
    }

    /** One or two among many more may be the edge of the next shelf. */
    private fun mayBeStrays(there: List<Int>, rest: List<Int>) = there.size == 1 || there.size * 3 <= rest.size


    /** Cheese and yogurts are both dairy, but not the same shelf. Only true when enough is known about both. */
    private fun areStrangers(some: Collection<Int>, others: Collection<Int>): Boolean {
        val one = kindCounts(some)
        val other = kindCounts(others)
        fun hardlyIn(kind: String, counts: Map<String, Int>) = (counts[kind] ?: 0) * FEW_IN < counts.values.sum()
        if (one.values.sum() < FEWEST_TELLING || other.values.sum() < FEWEST_TELLING) return false
        return hardlyIn(mainOf(one), other) && hardlyIn(mainOf(other), one)
    }

    private fun kindCounts(of: Collection<Int>): Map<String, Int> = of.mapNotNull { kinds[it] }.groupingBy { it }.eachCount()

    private fun mainOf(counts: Map<String, Int>): String = counts.entries.minWith(compareBy({ -it.value }, { it.key })).key

    private fun placeSingle(trip: List<Moment>, at: Int): Int {
        val moment = trip[at]
        val p = moment.products[0]
        val beside = listOfNotNull(
            (at - 1 downTo 0).firstOrNull { trip[it].isView }?.let { trip[it] }?.let { it to Walks.gap(it.to, moment.from) },
            (at + 1 until trip.size).firstOrNull { trip[it].isView }?.let { trip[it] }?.let { it to Walks.gap(moment.from, it.from) },
        ).filter { it.second <= BESIDE_MILLIS }.sortedBy { it.second }.map { root(spot[it.first.index]) }.filter { mayBeIn(it, moment.aisle) }

        val from = homeOf(p)
        if (from != NONE && from in beside) {
            confirm(p, false)
            return from
        }
        val near = beside.firstOrNull { alike(products[p].category, categoryOf(it)) }
        if (from == NONE) {
            if (near != null && !isOddOneOut(p, near)) {
                settle(p, near, false)
                return near
            }
            if (near != null) noticedBeside.getOrPut(p) { LinkedHashSet() } += near
            wasLoose[p] = true
            return NONE
        }
        // A tick may come late, so it says little about where a product stands that has been seen on a shelf, unless that
        // very shelf was looked at on this trip and the product was still picked up somewhere else.
        val walkedPastHome = trip.any { it.isView && root(spot[it.index]) == from }
        if (near != null && (!homeFromView[p] || walkedPastHome)) seenAway(p, near, moment.trip, false)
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
        aisles += null
        var name = key
        var copy = 2
        while (name in founders) name = "$key#${copy++}"
        founders += name
        return members.lastIndex
    }

    private fun settle(product: Int, place: Int, fromView: Boolean) {
        val category = products[product].category?.ordinal
        if (home[product] != NONE) unsettle(product)
        home[product] = place
        homeFromView[product] = fromView
        tripsAtHome[product] = 0
        lastTripAtHome[product] = NONE
        awayAt[product] = NONE
        members[place] += product
        aisles[place] = aisles[place] ?: walks.aisles[product]?.id
        if (category != null) categoryCounts[place][category]++
    }

    private fun unsettle(product: Int) {
        val place = root(home[product])
        members[place] -= product
        products[product].category?.let { categoryCounts[place][it.ordinal]-- }
        home[product] = NONE
    }

    private fun confirm(product: Int, fromView: Boolean) {
        if (fromView) homeFromView[product] = true
        awayAt[product] = NONE
    }

    /** Moves the product when this is the second trip in a row to see it there. */
    private fun seenAway(product: Int, place: Int, trip: Int, fromView: Boolean) {
        val agrees = awayAt[product] != NONE && root(awayAt[product]) == root(place) && mayBeIn(root(place), walks.aisles[product]?.id)
        if (agrees && awayTrip[product] != trip) {
            settle(product, root(place), fromView)
            tripsAtHome[product] = 1
            return
        }
        awayAt[product] = place
        awayTrip[product] = trip
    }

    /** Two places turn out to be one when several of their products are read together, not just one stray. */
    private fun maybeMerge(at: Int, other: Int, there: List<Int>, trip: Int) {
        if (!alike(categoryOf(at), categoryOf(other)) || !mayBeIn(at, aisles[other]) || areStrangers(members[at], members[other])) return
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
        aisles[older] = aisles[older] ?: aisles[newer]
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

        /** A tick this soon before or after a view was made at that shelf. */
        const val BESIDE_MILLIS = 40_000L

        /** A shelf longer than this is more use as two sections. Only holds back views that barely overlap. */
        private const val MOST_IN_PLACE = 24

        private const val FEWEST_TELLING = 3
        private const val FEW_IN = 5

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
