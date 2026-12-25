package app.aisle.core.trip

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow

/**
 * What whole walks say about each other: which were walked from the other end of the store, which are from before the
 * store was rearranged, and which fit no route at all.
 *
 * Two short trips rarely share two items. So evidence is pooled over all pairs of trips, and items that only one of
 * them has are compared through the place of their category.
 *
 * [walks] are oldest first and hold item numbers, each at most once per walk. [categories] gives the category number
 * of every item, or -1.
 */
internal class WalkComparison(private val walks: List<IntArray>, private val categories: IntArray) {
    private val count = walks.size

    /** How many pairs of items trips a and b walked in the same or in the opposite order, at [a * count + b]. */
    private val same = DoubleArray(count * count)
    private val opposite = DoubleArray(count * count)

    init {
        val place = IntArray(categories.size)
        val categoryPlace = DoubleArray(Category.entries.size)
        for (b in walks.indices) {
            locate(walks[b], place, categoryPlace)
            for (a in 0 until b) compare(a, b, place, categoryPlace)
        }
    }

    /** Fills in where [walk] reached every item, and on average every category. -1 is never. */
    private fun locate(walk: IntArray, place: IntArray, categoryPlace: DoubleArray) {
        place.fill(-1)
        categoryPlace.fill(0.0)
        val size = IntArray(categoryPlace.size)
        for ((at, item) in walk.withIndex()) {
            place[item] = at
            val category = categories[item]
            if (category < 0) continue
            categoryPlace[category] += at.toDouble()
            size[category]++
        }
        for (c in size.indices) categoryPlace[c] = if (size[c] == 0) -1.0 else categoryPlace[c] / size[c]
    }

    /** Compares walk [a] with walk [b], whose places are given. */
    private fun compare(a: Int, b: Int, place: IntArray, categoryPlace: DoubleArray) {
        val walk = walks[a]
        val step = maxOf(1, (walk.size + SAMPLE - 1) / SAMPLE)
        var agree = 0.0
        var disagree = 0.0
        for (i in walk.indices step step) for (j in i + step until walk.size step step) {
            val first = walk[i]
            val second = walk[j]
            if (place[first] >= 0 && place[second] >= 0) {
                if (place[first] < place[second]) agree++ else disagree++
                continue
            }
            val firstPlace = categories[first].let { if (it < 0) -1.0 else categoryPlace[it] }
            val secondPlace = categories[second].let { if (it < 0) -1.0 else categoryPlace[it] }
            if (firstPlace < 0 || secondPlace < 0 || firstPlace == secondPlace) continue
            if (firstPlace < secondPlace) agree += CATEGORY_WEIGHT else disagree += CATEGORY_WEIGHT
        }
        same[a * count + b] = agree
        same[b * count + a] = agree
        opposite[a * count + b] = disagree
        opposite[b * count + a] = disagree
    }

    /**
     * Turns round the walks that went through the store from the other end, so that all [walks] face the way the last
     * few did. Someone who starts at either door walks one route, not two that contradict each other.
     */
    fun faceOneWay() {
        val side = sides() ?: return
        var pairs = 0.0
        var reversed = 0.0
        for (a in 0 until count) for (b in 0 until a) {
            if (side[a] == side[b]) continue
            pairs += same[a * count + b] + opposite[a * count + b]
            reversed += opposite[a * count + b]
        }
        if (reversed < REVERSED_SHARE * (pairs + FEW_PAIRS)) return

        var facing = 0.0
        for (t in 0 until count) facing += side[t] * FACING_DECAY.pow(count - 1 - t)
        val turned = BooleanArray(count) { side[it] * facing < 0 }
        for (t in 0 until count) if (turned[t]) walks[t].reverse()
        for (a in 0 until count) for (b in 0 until count) {
            if (turned[a] == turned[b]) continue
            val cell = a * count + b
            same[cell] = opposite[cell].also { opposite[cell] = same[cell] }
        }
    }

    /**
     * Splits the walks into two sides, 1 and -1, that agree within and contradict across as much as possible: the signs
     * of the main eigenvector of agreement minus contradiction. Null when the walks have nothing in common.
     */
    private fun sides(): IntArray? {
        val lean = DoubleArray(count * count) { same[it] - opposite[it] }
        // Keeps the iteration from flipping back and forth when contradiction outweighs agreement.
        val inertia = (0 until count).maxOf { a -> (0 until count).sumOf { b -> abs(lean[a * count + b]) } } / 2
        if (inertia == 0.0) return null
        val newest = count - 1
        var side = DoubleArray(count) { if (it == newest) inertia else lean[newest * count + it] }
        repeat(EIGENVECTOR_ROUNDS) {
            val next = DoubleArray(count) { a ->
                var sum = inertia * side[a]
                for (b in 0 until count) sum += lean[a * count + b] * side[b]
                sum
            }
            val largest = next.maxOf { abs(it) }
            if (largest == 0.0) return null
            side = DoubleArray(count) { next[it] / largest }
        }
        return IntArray(count) { if (side[it] < 0) -1 else 1 }
    }

    /**
     * Number of the first walk through the store as it is laid out now, 0 when it never changed. A new layout takes at
     * least two walks that contradict the ones before and agree with each other: two odd trips in a row are no layout.
     */
    fun currentLayoutSince(): Int {
        var start = 0
        while (true) {
            var evidence = 0.0
            var discord = 0.0
            var strongest = MIN_CHANGE_EVIDENCE
            var change = start
            for (split in count - 1 downTo start + 1) {
                for (newer in split + 1 until count) {
                    evidence -= changeEvidence(split, newer)
                    discord += changeEvidence(split, newer)
                }
                for (older in start until split) evidence += changeEvidence(split, older)
                if (count - split >= 2 && discord < 0 && evidence > strongest) {
                    strongest = evidence
                    change = split
                }
            }
            if (change == start) return start
            start = change
        }
    }

    /** Log-likelihood that two walks went through different layouts rather than the same one with some slips. */
    private fun changeEvidence(a: Int, b: Int): Double =
        opposite[a * count + b] * ln(0.5 / SLIPS) + same[a * count + b] * ln(0.5 / (1 - SLIPS))

    /**
     * Per walk, 1 when the walks since [currentLayout] agree with it, falling to nearly 0 when they contradict it as
     * often as not. That is what ticks from memory, or while unpacking at the register, look like.
     */
    fun trust(currentLayout: Int): DoubleArray = DoubleArray(count) { t ->
        var agree = 0.0
        var disagree = 0.0
        for (other in currentLayout until count) if (other != t) {
            agree += same[t * count + other]
            disagree += opposite[t * count + other]
        }
        val contradicted = disagree / (agree + disagree + FEW_PAIRS)
        val trust = (1 - 2 * contradicted).coerceAtLeast(0.0).pow(2)
        trust.coerceIn(MIN_TRUST, if (t < currentLayout) OLD_LAYOUT_TRUST else 1.0)
    }

    private companion object {
        /** Items compared per walk. Bounds the time for long trips, which have evidence to spare. */
        const val SAMPLE = 30

        /** A category's average place says less than an item's own. */
        const val CATEGORY_WEIGHT = 0.5

        /** Added to pair counts to keep a handful of pairs from proving anything. */
        const val FEW_PAIRS = 6.0

        /** Two unrelated layouts contradict each other in about half of the pairs, one walked backwards in nearly all. */
        const val REVERSED_SHARE = 0.75

        /** Lets three new trips settle the direction against any number of older ones, but not a single one. */
        const val FACING_DECAY = 0.7
        const val EIGENVECTOR_ROUNDS = 30

        /** Share of pairs expected in another order on two walks through one layout. */
        const val SLIPS = 0.15
        const val MIN_CHANGE_EVIDENCE = 4.0

        const val OLD_LAYOUT_TRUST = 0.05
        const val MIN_TRUST = 0.02
    }
}
