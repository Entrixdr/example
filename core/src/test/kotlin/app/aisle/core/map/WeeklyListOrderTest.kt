package app.aisle.core.map

import app.aisle.core.trip.WalkingOrder
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import kotlin.math.abs
import kotlin.random.Random

/** An ordinary weekly list in a third made-up shop, with maps that are right, a little wrong and of another shop. */
class WeeklyListOrderTest {
    private val seeds = 8001..8020

    /** The way it came to mind. */
    private val written = listOf(
        "semi skimmed milk", "wholemeal bread", "free range eggs", "bananas", "back bacon", "sausages", "teabags", "toilet roll", "baked beans",
        "chopped tomatoes", "fusilli", "beef mince", "red onions", "garlic", "mature cheddar", "greek yoghurt", "salted butter", "orange juice", "weetabix",
        "strawberry jam", "digestives", "salt and vinegar crisps", "dairy milk", "diet coke", "fish fingers", "garden peas", "vanilla ice cream",
        "washing up liquid", "toothpaste", "cat food", "salmon fillets", "broccoli",
    )

    private fun shelves(order: List<String>, layout: List<Stretch>) = order.map { item -> layout.indexOfFirst { item in it.names } }

    /** Share of pairs from different shelves that are listed the way they are walked past. */
    private fun List<Int>.rightPairs(): Double {
        val pairs = indices.flatMap { a -> (a + 1 until size).map { this[a] to this[it] } }.filter { it.first != it.second }
        return pairs.count { it.first < it.second }.toDouble() / pairs.size
    }

    private fun List<Int>.walked(): Double = (listOf(0) + this).zipWithNext { a, b -> abs(a - b) }.sum().toDouble()

    private fun StoreMap.withOneSectionWrong(random: Random) =
        copy(sections = sections.toMutableList().apply { add(random.nextInt(size), removeAt(random.nextInt(size))) })

    /** One product in five is drawn in the section before or after its own. */
    private fun StoreMap.withProductsOneShelfOff(random: Random): StoreMap {
        val at = sections.flatMapIndexed { s, section ->
            section.products.map { it to if (random.nextInt(5) > 0) s else (s + if (random.nextBoolean()) 1 else -1).coerceIn(sections.indices) }
        }
        return copy(sections = sections.mapIndexed { s, section -> section.copy(products = at.filter { it.second == s }.map { it.first }) })
    }

    private class Kind(val name: String, val leastGain: Double, val shopper: (Int) -> WeeklyShopper = { WeeklyShopper(it) }, val change: (StoreMap, Random) -> StoreMap = { map, _ -> map })

    private val kinds = listOf(
        Kind("as it is", 0.03),
        Kind("some things also on an offer stand", 0.02, { WeeklyShopper(it, hasStand = true) }),
        Kind("laid out again after 4 trips", 0.03, { WeeklyShopper(it, movedAfter = 4) }),
        Kind("one section in the wrong place", 0.025, change = { map, random -> map.withOneSectionWrong(random) }),
        Kind("one product in five a shelf off", 0.03, change = { map, random -> map.withProductsOneShelfOff(random) }),
        Kind("the map of another shop", -0.02, change = { _, random -> VillageShopper(random.nextInt(1_000)).shop(6).map() }),
    )

    @Test fun `the map helps an ordinary list, and one that is a little wrong still does`() {
        println("trips  things  never bought  right pairs before  after  shelves walked before  after  lists better  same  worse")
        for (kind in kinds) {
            println(kind.name)
            val gains = listOf(1, 3, 6, 12, 24).map { trips ->
                val rows = seeds.flatMap { seed ->
                    val shopper = kind.shopper(seed).shop(trips)
                    val history = shopper.history
                    val bought = history.flatMap { trip -> trip.ticks.map { it.itemKey } }.toSet()
                    val map = kind.change(shopper.map, Random(seed))
                    listOf(written, shopper.list()).map { list ->
                        val before = shelves(WalkingOrder.order(list, history, shopper.now), shopper.layout)
                        val after = shelves(MappedOrder.order(list, history, map, shopper.now), shopper.layout)
                        listOf(list.size.toDouble(), list.count { it !in bought }.toDouble(), before.rightPairs(), after.rightPairs(), before.walked(), after.walked())
                    }
                }
                val mean = List(6) { column -> rows.sumOf { it[column] } / rows.size }
                val better = rows.count { it[3] > it[2] }
                val worse = rows.count { it[3] < it[2] }
                println(String.format(
                    Locale.ROOT, "%5d  %6.1f  %12.1f  %18.3f  %5.3f  %21.1f  %5.1f  %12d  %4d  %5d",
                    trips, mean[0], mean[1], mean[2], mean[3], mean[4], mean[5], better, rows.size - better - worse, worse,
                ))
                mean[3] - mean[2]
            }
            println(String.format(Locale.ROOT, "mean gain %+.3f", gains.average()))
            assertTrue("${kind.name}: $gains", gains.average() >= kind.leastGain)
        }
    }
}
