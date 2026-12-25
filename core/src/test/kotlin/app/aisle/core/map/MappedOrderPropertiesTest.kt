package app.aisle.core.map

import app.aisle.core.itemKey
import app.aisle.core.trip.Category
import app.aisle.core.trip.FinishedTrip
import app.aisle.core.trip.Tick
import app.aisle.core.trip.WalkingOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** What has to hold for any list, any history and any map, however little sense they make together. */
class MappedOrderPropertiesTest {
    private val odd = listOf(
        "", " ", "!!!", "£2.50", "2l", "x", "ß", "İstanbul", "牛乳", "🥛", "e\u0301clair", "\u0000", "a".repeat(5_000), "1 2 3", "MILK", "Milk 2L", "milk  milk",
    )
    private val shop = VillageShop.OPENING_LAYOUT.flatMap { it.goods + it.listNames }
    private val otherShop = SHELVES.flatMap { it.products + it.plain }
    private val times = listOf(Long.MIN_VALUE, -1L, 0L, Long.MAX_VALUE, NOW + 400 * DAY)

    private fun anyNames(random: Random): List<String> = when (random.nextInt(5)) {
        0 -> odd + shop.shuffled(random).take(10)
        1 -> otherShop
        2 -> shop + otherShop
        else -> shop
    }

    private fun anyList(random: Random, names: List<String>): List<String> {
        val some = List(listOf(0, 1, 2, 8, 25, 40, 600).random(random)) { names.random(random).let { if (random.nextInt(8) == 0) it else itemKey(it) } }
        return (some + some.filter { random.nextInt(5) == 0 }).shuffled(random)
    }

    private fun anyHistory(random: Random, names: List<String>): List<FinishedTrip> = List(if (random.nextInt(8) == 0) 70 else random.nextInt(9)) { trip ->
        val start = if (random.nextInt(12) == 0) times.random(random) else NOW - (70 - trip) * 7 * DAY
        val gap = if (random.nextInt(6) == 0) SECOND else MINUTE
        FinishedTrip(start, names.shuffled(random).take(random.nextInt(20)).mapIndexed { i, name -> Tick(itemKey(name), start + i * gap) })
    }

    /** Sections as no shop has them: empty ones, the same product in several, any certainty. */
    private fun anySections(random: Random, names: List<String>): StoreMap = StoreMap(
        List(random.nextInt(12)) { s ->
            val products = List(random.nextInt(6)) { names.random(random).let { MapProduct(itemKey(it), it, null, null, NOW, random.nextInt(1, 9)) } }
            MapSection("s$s", "S$s", Category.entries.random(random).takeIf { random.nextBoolean() }, products, Certainty.entries.random(random), random.nextInt(4) == 0, NOW)
        },
        null, 3,
    )

    private fun anyMap(random: Random, names: List<String>): StoreMap = when (random.nextInt(3)) {
        0 -> anySections(random, names)
        1 -> VillageShopper(random.nextInt(50), relaidAfter = random.nextInt(4)).shop(random.nextInt(1, 6)).map()
        else -> StoreMapper.build(List(random.nextInt(4)) { Shopper(SHELVES.shuffled(random), random).trip(NOW - (5 - it) * 7 * DAY) }, NOW)
    }

    private fun forAny(check: (Int, List<String>, List<FinishedTrip>, StoreMap) -> Unit) = repeat(Integer.getInteger("anything", 300)) { seed ->
        val random = Random(seed)
        val names = anyNames(random)
        val list = anyList(random, names)
        val history = anyHistory(random, if (random.nextInt(4) == 0) anyNames(random) else names)
        check(seed, list, history, anyMap(random, if (random.nextInt(4) == 0) anyNames(random) else names))
    }

    @Test fun `nothing is lost or made up, and the same question gets the same answer`() = forAny { seed, list, history, map ->
        val result = MappedOrder.order(list, history, map, NOW)
        assertEquals("seed $seed", list.sorted(), result.sorted())
        assertEquals("seed $seed", result, MappedOrder.order(list.toList(), history.map { it.copy() }, map.copy(), NOW))
        assertEquals("seed $seed", WalkingOrder.order(list, history, NOW), MappedOrder.order(list, history, null, NOW))
    }

    @Test fun `whatever the map says, everything it has not seen is listed as it would be without a map`() = forAny { seed, list, history, map ->
        val learned = WalkingOrder.learn(list, history, NOW)
        val locator = Locator(map)
        val staysPut = list.toSet().filterTo(HashSet()) { learned.placeOf(it) != null || locator.locate(it) == null }
        val without = WalkingOrder.order(list, history, NOW).filter { it in staysPut }
        assertEquals("seed $seed", without, MappedOrder.order(list, history, map, NOW).filter { it in staysPut })
    }

    @Test fun `new things seen in one section are listed together`() = forAny { seed, list, history, map ->
        val learned = WalkingOrder.learn(list, history, NOW)
        val locator = Locator(map)
        if (learned.layout.none { locator.locate(it) is Whereabouts.Seen }) return@forAny
        val places = MappedOrder.order(list, history, map, NOW).map { item -> if (learned.placeOf(item) != null) null else locator.locate(item) }
        for (section in places.filterIsInstance<Whereabouts.Seen>().toSet()) {
            val stretch = places.subList(places.indexOf(section), places.lastIndexOf(section) + 1)
            assertTrue("seed $seed: $section in $places", stretch.all { it?.sectionId == section.sectionId })
        }
    }
}
