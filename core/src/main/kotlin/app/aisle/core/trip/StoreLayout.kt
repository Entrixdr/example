package app.aisle.core.trip

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow

/**
 * Learns one order for everything ticked at a store from which item came before which, never from how far down a list
 * an item was: a trip for M and Z says nothing about M being near the entrance.
 *
 * 1. [WalkComparison] turns walks that started at the other end round and finds how far each can be trusted, so a new
 *    store layout takes over quickly.
 * 2. Every trip votes on each pair it contains. Newer and more trusted votes weigh more.
 * 3. A score per item, fitted to all votes together, estimates the order of pairs no trip has seen.
 * 4. Pairs are locked in from the clearest vote to the weakest, skipping any that would close a circle. So the result
 *    follows every pair seen on a trusted trip unless clearer votes contradict it, and always exists.
 */
internal object StoreLayout {
    /**
     * Counted in trips and not in days: what matters is how many newer walks there are, and someone who shops once a
     * month would otherwise have every trip but the last one fade.
     */
    private const val HALF_LIFE_TRIPS = 5.0

    /** In units of the newest trip's vote. Keeps years of agreement from outvoting the next few trips. */
    private const val MAX_BALANCE = 2.0

    /** Pairs only seen on trips trusted less than this shape the scores but are not locked in. */
    private const val LOCK_TRUST = 0.15

    /** When most trips are trusted less than this, the shopper has no route to learn. */
    private const val ROUTE_TRUST = 0.1

    /** How firmly an item is held to its category's place, in votes of the newest trip. */
    private const val CATEGORY_PULL = 1.5
    private const val NO_CATEGORY_PULL = 0.1

    /** Bounds time and memory, which grow with the square of the number of items. */
    private const val MAX_ITEMS = 400

    /** Largest value of one 20-bit field in the sort keys. [MAX_ITEMS] items have fewer pairs than this. */
    private const val FIELD = (1L shl 20) - 1

    /**
     * The items of [walks] in store order, or by category when the walks have no order in common. [walks] are oldest
     * first, each without repeats. When there are more than [MAX_ITEMS] different items, those in [wanted] and then the
     * most recent are kept.
     */
    fun learn(walks: List<List<String>>, wanted: Set<String>): List<String> {
        val recentFirst = walks.asReversed().flatten().distinct()
        val tooMany = recentFirst.size > MAX_ITEMS
        val items = if (tooMany) recentFirst.sortedBy { it !in wanted }.take(MAX_ITEMS) else recentFirst
        val index = items.withIndex().associate { it.value to it.index }
        val categories = IntArray(items.size) { Categories.of(items[it])?.ordinal ?: -1 }
        val numbered = walks.map { walk -> walk.mapNotNull(index::get).toIntArray() }
        val comparison = WalkComparison(numbered, categories)
        comparison.faceOneWay()
        val currentLayout = comparison.currentLayoutSince()
        val trust = comparison.trust(currentLayout)
        val votes = votes(numbered, trust, items.size)
        val scores = scores(votes, categories)
        val current = trust.drop(currentLayout)
        val hasRoute = current.count { it >= ROUTE_TRUST } * 2 >= current.size
        return (if (hasRoute) lockIn(votes, scores.items) else byCategory(categories, scores)).map(items::get)
    }

    /**
     * [count] pairs where item [before] was, on balance, ticked ahead of item [after]. [lockable] when a trusted trip
     * has seen the pair.
     */
    private class Votes(val count: Int) {
        val before = IntArray(count)
        val after = IntArray(count)
        val strength = DoubleArray(count)
        val lockable = BooleanArray(count)
    }

    /** Low is early. */
    private class Scores(val items: DoubleArray, val categories: DoubleArray)

    private fun votes(walks: List<IntArray>, trust: DoubleArray, n: Int): Votes {
        // Weights grow from trip to trip instead of old balances shrinking, which would touch every pair every time.
        val growth = 2.0.pow(1 / HALF_LIFE_TRIPS)
        var unit = 1.0
        val balance = DoubleArray(n * n)
        val lockable = BooleanArray(n * n)
        var pairs = 0
        for ((t, walk) in walks.withIndex()) {
            unit *= growth
            val vote = unit * trust[t]
            val limit = unit * MAX_BALANCE
            for (a in walk.indices) for (b in a + 1 until walk.size) {
                val first = walk[a]
                val second = walk[b]
                val cell = if (first < second) first * n + second else second * n + first
                val old = balance[cell]
                val new = (if (first < second) old + vote else old - vote).coerceIn(-limit, limit)
                if (old == 0.0) pairs++
                if (new == 0.0) pairs--
                balance[cell] = new
                if (trust[t] >= LOCK_TRUST) lockable[cell] = true
            }
        }
        val votes = Votes(pairs)
        var next = 0
        for (i in 0 until n) for (j in i + 1 until n) {
            val b = balance[i * n + j]
            if (b == 0.0) continue
            votes.before[next] = if (b > 0) i else j
            votes.after[next] = if (b > 0) j else i
            votes.strength[next] = abs(b) / unit
            votes.lockable[next] = lockable[i * n + j]
            next++
        }
        return votes
    }

    /**
     * Fits a logistic model in which an item's score is its category's score plus its own deviation, so items with few
     * votes lean on where the rest of their category is.
     */
    private fun scores(votes: Votes, categories: IntArray): Scores {
        val n = categories.size
        val own = DoubleArray(n)
        val shared = DoubleArray(Category.entries.size)
        val score = DoubleArray(n)
        val pull = DoubleArray(n)
        val curve = DoubleArray(n)
        val sharedPull = DoubleArray(shared.size)
        val sharedCurve = DoubleArray(shared.size)
        repeat(30) {
            pull.fill(0.0)
            curve.fill(0.0)
            for (v in 0 until votes.count) {
                val a = votes.before[v]
                val b = votes.after[v]
                val surprise = 1 / (1 + exp(score[b] - score[a]))
                val push = votes.strength[v] * surprise
                pull[a] -= push
                pull[b] += push
                curve[a] += push * (1 - surprise)
                curve[b] += push * (1 - surprise)
            }
            sharedPull.fill(0.0)
            sharedCurve.fill(0.0)
            for (i in 0 until n) {
                val category = categories[i]
                val stiffness = if (category < 0) NO_CATEGORY_PULL else CATEGORY_PULL
                own[i] += 0.6 * (pull[i] - stiffness * own[i]) / (curve[i] + stiffness)
                if (category >= 0) {
                    sharedPull[category] += pull[i]
                    sharedCurve[category] += curve[i]
                }
            }
            for (c in shared.indices) shared[c] += 0.3 * (sharedPull[c] - 0.1 * shared[c]) / (sharedCurve[c] + 0.1)
            for (i in 0 until n) score[i] = own[i] + if (categories[i] < 0) 0.0 else shared[categories[i]]
        }
        return Scores(score, shared)
    }

    /**
     * Keeps categories together, which saves steps even when the way through the store is anyone's guess. Items without
     * a category are left out: nothing is known about their place.
     */
    private fun byCategory(categories: IntArray, scores: Scores): List<Int> = categories.indices
        .filter { categories[it] >= 0 }
        .sortedWith(compareBy({ scores.categories[categories[it]] }, { categories[it] }, { scores.items[it] }))

    private fun lockIn(votes: Votes, scores: DoubleArray): List<Int> {
        val n = scores.size
        val words = (n + 63) / 64
        val reaches = Array(n) { i -> LongArray(words).also { it[i / 64] = 1L shl (i % 64) } }
        fun reaches(from: Int, to: Int) = reaches[from][to / 64] ushr (to % 64) and 1L != 0L

        val next = Array(n) { ArrayList<Int>() }
        val waitingFor = IntArray(n)
        for (v in clearestFirst(votes, scores)) {
            val a = votes.before[v]
            val b = votes.after[v]
            if (!votes.lockable[v] || reaches(a, b) || reaches(b, a)) continue
            next[a] += b
            waitingFor[b]++
            for (i in 0 until n) {
                if (reaches(i, a)) for (w in 0 until words) reaches[i][w] = reaches[i][w] or reaches[b][w]
            }
        }

        val order = ArrayList<Int>(n)
        repeat(n) {
            var first = -1
            for (i in 0 until n) if (waitingFor[i] == 0 && (first < 0 || scores[i] < scores[first])) first = i
            order += first
            waitingFor[first] = -1
            for (after in next[first]) waitingFor[after]--
        }
        return order
    }

    /** Vote numbers by strength, then by how well they fit the scores. Packed into longs to sort without boxing. */
    private fun clearestFirst(votes: Votes, scores: DoubleArray): IntArray {
        val keys = LongArray(votes.count) { v ->
            val lead = scores[votes.after[v]] - scores[votes.before[v]]
            val weakness = ((MAX_BALANCE - votes.strength[v]) * (1 shl 19)).toLong().coerceIn(0, FIELD)
            val misfit = ((32 - lead) * (1 shl 13)).toLong().coerceIn(0, FIELD)
            (weakness shl 40) or (misfit shl 20) or v.toLong()
        }
        keys.sort()
        return IntArray(keys.size) { (keys[it] and FIELD).toInt() }
    }
}
