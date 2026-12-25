package app.aisle.core.trip

import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import kotlin.random.Random

/** Made-up stores with a hidden shelf order, and shoppers who buy part of it and do not walk perfectly. */
class WalkingOrderSimulationTest {
    private val day = 24 * 60 * 60_000L
    private val now = 1_000 * day
    private val storeSize = 60

    private fun store(random: Random) = List(storeSize) { "item $it" }.shuffled(random)

    /**
     * Buys a random subset. One neighbouring pair in ten is picked in the wrong order, and on three trips in ten the
     * shopper forgets something and goes back for it later.
     */
    private fun walk(store: List<String>, size: Int, random: Random): List<String> {
        val bought = store.shuffled(random).take(size).toSet()
        val walk = store.filter { it in bought }.toMutableList()
        var i = 0
        while (i < walk.size - 1) {
            if (random.nextDouble() < 0.1) {
                walk.add(i, walk.removeAt(i + 1))
                i++
            }
            i++
        }
        if (random.nextDouble() < 0.3) {
            val from = random.nextInt(walk.size)
            val forgotten = walk.removeAt(from)
            walk.add(random.nextInt(from, walk.size + 1), forgotten)
        }
        return walk
    }

    private fun trips(walks: List<List<String>>): List<FinishedTrip> = walks.mapIndexed { i, walk ->
        val start = now - (walks.size - i) * 7 * day
        FinishedTrip(start + walk.size * 60_000L, walk.mapIndexed { n, key -> Tick(key, start + n * 60_000L) })
    }

    /** Share of pairs in the right order: 0.5 is guessing, 1 is perfect. Kendall's tau is 2x - 1. */
    private fun agreement(result: List<String>, store: List<String>): Double {
        val place = store.withIndex().associate { it.value to it.index }
        var right = 0
        var pairs = 0
        for (a in result.indices) for (b in a + 1 until result.size) {
            pairs++
            if (place.getValue(result[a]) < place.getValue(result[b])) right++
        }
        return right.toDouble() / pairs
    }

    private class Score(val mean: Double, val worst: Double) {
        override fun toString() = String.format(Locale.ROOT, "mean %.3f, worst %.3f", mean, worst)
    }

    private fun score(runs: Int, run: (Random) -> Double): Score =
        List(runs) { run(Random(it)) }.let { Score(it.average(), it.min()) }

    private fun steadyStore(tripCount: Int, sizes: IntRange) = score(40) { random ->
        val store = store(random)
        val history = trips(List(tripCount) { walk(store, sizes.random(random), random) })
        val seen = history.flatMap { t -> t.ticks.map { it.itemKey } }.distinct().shuffled(random)
        agreement(WalkingOrder.order(seen, history, now), store)
    }

    @Test fun `the hidden order of a store is learned from noisy partial trips`() {
        for (sizes in listOf(12..25, 5..10)) {
            val scores = listOf(1, 3, 5, 10).associateWith { steadyStore(it, sizes) }
            val report = scores.entries.joinToString("; ") { "${it.key} trips ${it.value}" }
            println("$storeSize shelves, $sizes items a trip: $report")
            assertTrue("$sizes after 5 trips: ${scores.getValue(5)}", scores.getValue(5).mean >= 0.85)
        }
        assertTrue(steadyStore(5, 12..25).worst >= 0.85)
    }

    @Test fun `a new layout is learned from three partial trips`() {
        for (newTrips in 1..4) {
            val result = score(40) { random ->
                val old = store(random)
                val new = store(random)
                val history = trips(List(12) { walk(old, (12..25).random(random), random) } +
                    List(newTrips) { walk(new, (12..25).random(random), random) })
                val seen = history.takeLast(newTrips).flatMap { t -> t.ticks.map { it.itemKey } }.distinct().shuffled(random)
                agreement(WalkingOrder.order(seen, history, now), new)
            }
            println("12 trips in the old layout, then $newTrips in the new one: $result")
            if (newTrips == 3) assertTrue("$result", result.mean >= 0.85)
        }
    }

    private val departments = listOf(
        listOf("apples", "bananas", "carrots", "lettuce", "onions", "tomatoes"),
        listOf("bread", "bagels", "croissants", "tortillas"),
        listOf("chicken", "bacon", "ground beef", "pork chops"),
        listOf("milk", "yogurt", "butter", "cheddar", "sour cream", "cream cheese"),
        listOf("ice cream", "frozen pizza", "frozen peas", "french fries"),
        listOf("chicken stock", "black beans", "tuna", "diced tomatoes"),
        listOf("spaghetti", "rice", "ramen", "quinoa"),
        listOf("cereal", "oatmeal", "peanut butter", "honey"),
        listOf("potato chips", "cookies", "crackers", "almonds"),
        listOf("coffee", "orange juice", "sparkling water", "green tea"),
        listOf("paper towels", "dish soap", "trash bags", "sponges"),
        listOf("shampoo", "toothpaste", "deodorant", "floss"),
    )

    @Test fun `never bought items land in their part of a store whose departments were learned`() {
        val result = score(40) { random ->
            val store = departments.shuffled(random).flatMap { it.shuffled(random) }
            val new = store.shuffled(random).take(6).toSet()
            val history = trips(List(5) { walk(store.filter { it !in new }, (12..25).random(random), random) })
            val seen = history.flatMap { t -> t.ticks.map { it.itemKey } }.toSet()
            val order = WalkingOrder.order(store.shuffled(random), history, now).filter { it in seen || it in new }
            val place = store.withIndex().associate { it.value to it.index }
            val pairs = order.indices.flatMap { a -> (a + 1 until order.size).map { b -> order[a] to order[b] } }
                .filter { (a, b) -> (a in new) != (b in new) }
            pairs.count { (a, b) -> place.getValue(a) < place.getValue(b) }.toDouble() / pairs.size
        }
        println("never bought against bought items after 5 trips: $result")
        assertTrue("$result", result.mean >= 0.85)
    }
}
