package app.aisle.core.trip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.random.Random

private const val DAY = 24 * 60 * 60_000L
private const val NOW = 1_000 * DAY

/**
 * A store with shelves on a floor plan, so that an order can be judged by how far it makes someone walk, and shoppers
 * who do what the walking order is worst at.
 */
class WalkingOrderHardShoppersTest {
    private class Shelf(val aisle: Int, val metre: Double)

    /** Two departments to an aisle of 20 m, aisles 3 m apart. One item in seven stands somewhere else than its department. */
    private class Store(random: Random) {
        private val shelves: Map<String, Shelf> = buildMap {
            (DEPARTMENTS.take(1) + DEPARTMENTS.drop(1).shuffled(random)).forEachIndexed { d, items ->
                items.shuffled(random).forEachIndexed { i, item ->
                    val stray = random.nextInt(7) == 0
                    val aisle = if (stray) random.nextInt(DEPARTMENTS.size / 2) else d / 2
                    val metre = if (stray) random.nextDouble(20.0) else d % 2 * 10 + 10 * (i + 0.5) / items.size
                    put(item, Shelf(aisle, metre))
                }
            }
        }
        val items = shelves.keys.toList()

        /** Up one aisle and down the next, leaving out aisles with nothing to buy. */
        fun walk(bought: Collection<String>, fromOtherEnd: Boolean = false): List<String> {
            val aisles = bought.groupBy { shelves.getValue(it).aisle }.toSortedMap().values.toList()
            return (if (fromOtherEnd) aisles.reversed() else aisles).flatMapIndexed { i, aisle ->
                aisle.sortedBy { shelves.getValue(it).metre * if (i % 2 == 0) 1 else -1 }
            }
        }

        fun metres(order: List<String>): Double {
            val stops = listOf(Shelf(0, 0.0)) + order.map(shelves::getValue) + Shelf(DEPARTMENTS.size / 4, 0.0)
            return stops.zipWithNext { a, b ->
                if (a.aisle == b.aisle) abs(a.metre - b.metre)
                else 3.0 * abs(a.aisle - b.aisle) + min(a.metre + b.metre, 40 - a.metre - b.metre)
            }.sum()
        }
    }

    private fun trip(walk: List<String>, daysAgo: Int, atRegister: Int = 0): FinishedTrip {
        var clock = NOW - daysAgo * DAY
        val ticks = walk.mapIndexed { i, item ->
            clock += if (i > walk.size - atRegister) 1_000 else 60_000
            Tick(item, clock)
        }
        return FinishedTrip(clock, ticks)
    }

    private fun trips(walks: List<List<String>>) = walks.mapIndexed { i, walk -> trip(walk, (walks.size - i) * 7) }

    private fun agreement(order: List<String>, walk: List<String>): Double {
        val place = walk.withIndex().associate { it.value to it.index }
        val pairs = order.indices.flatMap { a -> (a + 1 until order.size).map { b -> order[a] to order[b] } }
        return pairs.count { (a, b) -> place.getValue(a) < place.getValue(b) }.toDouble() / pairs.size
    }

    /** How far the learned order and two ways of writing a list make someone walk, 1 being their own best walk. */
    private class Result(val agreement: Double, val learned: Double, val atRandom: Double, val byDepartment: Double) {
        override fun toString() = String.format(
            Locale.ROOT, "agreement %.2f, metres %.2fx (list written at random %.2fx, by department %.2fx)",
            agreement, learned, atRandom, byDepartment,
        )
    }

    private fun simulate(
        tripCount: Int,
        bought: IntRange = 10..25,
        listed: IntRange = 12..20,
        shopper: (Store, List<String>, Random) -> FinishedTrip,
    ): Result {
        val results = List(60) { seed ->
            val random = Random(seed)
            val store = Store(random)
            fun basket(sizes: IntRange) = store.items.shuffled(random).take(sizes.random(random))
            val history = List(tripCount) { i ->
                val trip = shopper(store, basket(bought), random)
                val earlier = (tripCount - i) * 7 * DAY
                FinishedTrip(trip.finishedAtMillis - earlier, trip.ticks.map { Tick(it.itemKey, it.atMillis - earlier) })
            }
            val list = basket(listed)
            val order = WalkingOrder.order(list, history, NOW)
            val best = store.metres(store.walk(list))
            Result(
                maxOf(agreement(order, store.walk(list)), agreement(order, store.walk(list, fromOtherEnd = true))),
                store.metres(order) / best,
                store.metres(list) / best,
                store.metres(DEPARTMENTS.shuffled(random).flatMap { d -> list.filter { it in d } }) / best,
            )
        }
        return Result(
            results.map { it.agreement }.average(), results.map { it.learned }.average(),
            results.map { it.atRandom }.average(), results.map { it.byDepartment }.average(),
        )
    }

    @Test fun `the learned order saves steps for shoppers who do not walk a clean line`() {
        val shoppers = mapOf<String, (Store, List<String>, Random) -> FinishedTrip>(
            "up and down the aisles" to { store, basket, _ -> trip(store.walk(basket), 0) },
            "fetches some produce last" to { store, basket, random ->
                val walk = store.walk(basket)
                val late = walk.filter { it in DEPARTMENTS[0] && random.nextBoolean() }
                trip(walk - late.toSet() + late, 0)
            },
            "goes back for up to four things" to { store, basket, random ->
                val walk = store.walk(basket).toMutableList()
                repeat(random.nextInt(5)) {
                    val from = random.nextInt(walk.size)
                    walk.add(random.nextInt(from, walk.size), walk.removeAt(from))
                }
                trip(walk, 0)
            },
            "often ticks the rest at the register" to { store, basket, random ->
                trip(store.walk(basket), 0, atRegister = listOf(0, 0, 5, 9, 100).random(random))
            },
            "starts at either end" to { store, basket, random -> trip(store.walk(basket, random.nextBoolean()), 0) },
            "ticks one trip in three from memory" to { store, basket, random ->
                trip(if (random.nextInt(3) == 0) basket else store.walk(basket), 0)
            },
        )
        for ((name, shopper) in shoppers) for (tripCount in listOf(5, 10)) {
            val result = simulate(tripCount, shopper = shopper)
            println("$name, $tripCount trips: $result")
            assertTrue("$name, $tripCount trips: $result", result.learned < 0.9 * result.byDepartment)
            assertTrue("$name, $tripCount trips: $result", result.agreement >= if (tripCount == 5) 0.75 else 0.84)
        }
    }

    @Test fun `very short lists teach the order slowly but do not make it worse than the list as written`() {
        for (tripCount in listOf(5, 25)) {
            val result = simulate(tripCount, bought = 2..4, listed = 6..12) { store, basket, _ -> trip(store.walk(basket), 0) }
            println("2 to 4 items a trip, $tripCount trips: $result")
            assertTrue("$result", result.learned < min(result.atRandom, result.byDepartment))
        }
    }

    @Test fun `a rearranged store is learned in three partial trips, also for items not bought since`() {
        val byNewTrips = (0..4).associateWith { newTrips ->
            List(60) { seed ->
                val random = Random(seed)
                val old = Store(random)
                val new = Store(random)
                val history = trips(List(12 + newTrips) { i ->
                    val basket = new.items.shuffled(random).take(random.nextInt(12, 26))
                    (if (i < 12) old else new).walk(basket)
                })
                val list = new.items.shuffled(random).take(15)
                agreement(WalkingOrder.order(list, history, NOW), new.walk(list))
            }.average()
        }
        println("agreement with a new layout after 0 to 4 trips in it: " +
            byNewTrips.values.joinToString { String.format(Locale.ROOT, "%.2f", it) })
        assertTrue("$byNewTrips", byNewTrips.getValue(3) >= 0.8)
    }

    @Test fun `two odd trips in a row do not erase what the store looks like`() {
        val scores = List(60) { seed ->
            val random = Random(seed)
            val store = Store(random)
            val history = trips(List(12) { store.walk(store.items.shuffled(random).take(20)) } +
                List(2) { store.items.shuffled(random).take(20) })
            val list = store.items.shuffled(random).take(15)
            agreement(WalkingOrder.order(list, history, NOW), store.walk(list))
        }
        assertTrue("${scores.average()}", scores.average() >= 0.88)
    }

    @Test fun `when the trips contradict each other, departments still stay together`() {
        repeat(20) { seed ->
            val random = Random(seed)
            val items = DEPARTMENTS.flatten()
            val history = trips(List(8) { items.shuffled(random).take(25) })
            val seen = history.flatMap { t -> t.ticks.map { it.itemKey } }.distinct().shuffled(random)
            val departments = WalkingOrder.order(seen, history, NOW).map(Categories::of)
            val changes = departments.zipWithNext().count { (a, b) -> a != b }
            assertEquals("seed $seed: $departments", departments.distinct().size - 1, changes)
        }
    }

    @Test fun `when the trips contradict each other and nothing is known about the items, the list stays as added`() {
        val items = List(40) { "gizmo ${'a' + it % 26}${'a' + it / 26}" }
        repeat(20) { seed ->
            val random = Random(seed)
            val history = trips(List(8) { items.shuffled(random).take(25) })
            val added = items.shuffled(random)
            assertEquals("seed $seed", added, WalkingOrder.order(added, history, NOW))
        }
    }

    private companion object {
        val DEPARTMENTS = listOf(
            "apples, bananas, carrots, lettuce, onions, tomatoes, garlic, lemons",
            "bread, bagels, croissants, tortillas, donuts",
            "chicken, bacon, ground beef, pork chops, sausages",
            "milk, yogurt, butter, cheddar, sour cream, cream cheese",
            "ice cream, frozen pizza, frozen peas, french fries, waffles",
            "chicken stock, black beans, tuna, diced tomatoes, olives",
            "spaghetti, rice, ramen, quinoa, penne",
            "cereal, oatmeal, peanut butter, honey, granola",
            "potato chips, cookies, crackers, almonds, popcorn",
            "coffee, orange juice, sparkling water, green tea, coke",
            "paper towels, dish soap, trash bags, sponges, foil",
            "shampoo, toothpaste, deodorant, floss, razors",
            "flour, sugar, yeast, baking soda, vanilla extract",
            "ketchup, mustard, olive oil, soy sauce, mayo",
            "cinnamon, paprika, cumin, oregano, salt",
            "beer, red wine, vodka, gin",
        ).map { it.split(", ") }
    }
}
