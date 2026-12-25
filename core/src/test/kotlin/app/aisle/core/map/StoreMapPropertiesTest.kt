package app.aisle.core.map

import app.aisle.core.itemKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class StoreMapPropertiesTest {
    private val odd = listOf(
        "", " ", "!!!", "£2.50", "99p", "2L", "4 x 125g", "x", "ß", "İstanbul", "牛乳", "🥛 Milk", "e\u0301clair", "\u0000", "a".repeat(400), "1 2 3 4 5",
        "milk", "Milk", "MILK 2L", "Milk 1L", "milk chocolate", "Milk Chocolate 100g", "Eggs", "Egg", "-", "0", "l0 1i", "Pack of", "x 6", "6x", "9999999999999999999g",
    )
    private val names = odd + VillageShop.OPENING_LAYOUT.flatMap { it.goods.take(4) + it.listNames }
    private val times = listOf(Long.MIN_VALUE, -1L, 0L, 1L, Long.MAX_VALUE, NOW, NOW + 400 * DAY)

    private fun anyTrips(random: Random): List<TripTrace> = List(random.nextInt(7)) {
        val start = if (random.nextInt(6) == 0) times.random(random) else NOW - random.nextLong(200 * DAY)
        var at = start
        TripTrace(start, List(random.nextInt(45)) {
            at = if (random.nextInt(40) == 0) times.random(random) else at + random.nextLong(-5 * SECOND, 90 * SECOND)
            val name = names.random(random)
            val key = if (random.nextInt(30) == 0) odd.random(random) else itemKey(name)
            val source = SightingSource.entries.random(random)
            val view = if (source == SightingSource.SHELF || random.nextInt(25) == 0) random.nextLong(6) else null
            Sighting(key, name, listOf(null, 0L, 100L, -5L, Long.MAX_VALUE).random(random), at, source, view)
        })
    }

    /** Full shelves of a few departments side by side, some of them mixed, and between them shelves with one of everything. */
    private fun crowdedTrips(random: Random): List<TripTrace> {
        val bays = VillageShop.OPENING_LAYOUT.shuffled(random).take(random.nextInt(2, 4))
        val goods = bays.flatMap { it.goods }
        val names = ProductNames()
        return List(random.nextInt(1, 4)) { t ->
            val start = NOW - (5 - t) * 7 * DAY
            val left = goods.shuffled(random).toMutableList()
            TripTrace(start, List(random.nextInt(2, 6)) { view ->
                val shelf = when (random.nextInt(4)) {
                    0 -> bays.random(random).goods.shuffled(random).take(random.nextInt(4, 14))
                    1, 2 -> left.distinctBy { Kinds.of(names.read(it)) }.take(random.nextInt(4, 7))
                    else -> left.take(random.nextInt(10, 16))
                }
                left -= shelf
                shelf.map { Sighting(itemKey(it), it, 100L, start + view * 90 * SECOND, SightingSource.SHELF, view.toLong()) }
            }.flatten())
        }
    }

    @Test fun `crowded shelves of a few departments give a proper map`() {
        repeat(Integer.getInteger("crowded", 300)) { seed ->
            val trips = crowdedTrips(Random(seed))
            check(StoreMapper.build(trips, NOW), trips)
        }
    }

    /** A few things read on each shelf, and ticks that come late: at the next shelf, or a few further on. */
    private fun lateTickTrips(random: Random): List<TripTrace> {
        val bays = VillageShop.OPENING_LAYOUT.shuffled(random).take(random.nextInt(3, 15))
        return List(random.nextInt(1, 4)) { t ->
            TripWriter(NOW - (5 - t) * 7 * DAY).apply {
                val late = ArrayDeque<String>()
                for (bay in bays.filter { random.nextInt(5) > 0 }) {
                    shelf(*bay.goods.shuffled(random).take(random.nextInt(1, 5)).toTypedArray())
                    repeat(random.nextInt(4)) { late += (bay.goods + bay.listNames).random(random) }
                    while (late.isNotEmpty() && random.nextInt(3) > 0) tick(late.removeFirst(), after = random.nextLong(4, 40) * SECOND)
                }
            }.trace()
        }
    }

    @Test fun `ticks that come late give a proper map`() {
        repeat(Integer.getInteger("late", 1_000)) { seed ->
            val trips = lateTickTrips(Random(seed))
            check(StoreMapper.build(trips, NOW), trips)
        }
    }

    private fun check(map: StoreMap, trips: List<TripTrace>) {
        val products = map.sections.flatMap { it.products }
        assertEquals("each product once", products.size, products.map { it.itemKey }.toSet().size)
        assertEquals("ids", map.sections.size, map.sections.map { it.id }.toSet().size)
        assertEquals("labels", map.sections.size, map.sections.map { it.label }.toSet().size)
        assertTrue("empty section", map.sections.none { it.products.isEmpty() || it.label.isBlank() || it.id.isBlank() })
        assertTrue("last here", map.lastHere == null || map.sections.any { it.id == map.lastHere })
        assertTrue("trips used", map.tripsUsed in 0..trips.size)
        val sighted = trips.flatMap { it.sightings }.map { it.itemKey }.toSet()
        val given = sighted + sighted.map { it.trim() } + trips.flatMap { it.sightings }.map { itemKey(it.name) }
        assertTrue("made up a product", products.all { it.itemKey in given })
        assertTrue("seen", products.all { it.timesSeen >= 1 } && products.sumOf { it.timesSeen } <= trips.sumOf { it.sightings.size })
        for (section in map.sections) for (product in section.products) {
            assertEquals("\"${product.itemKey}\"", Whereabouts.Seen(section.id), StoreMapper.locate(product.itemKey, map))
        }
    }

    @Test fun `any input at all gives a proper map, whatever order the trips come in`() {
        repeat(250) { seed ->
            val random = Random(seed)
            val trips = anyTrips(random)
            val now = if (random.nextInt(10) == 0) times.random(random) else NOW
            val map = StoreMapper.build(trips, now)
            check(map, trips)
            assertEquals("seed $seed", map, StoreMapper.build(trips.shuffled(random), now))
            for (name in names) {
                val at = StoreMapper.locate(name, map) ?: continue
                assertTrue(map.sections.any { it.id == at.sectionId })
            }
        }
    }

    @Test fun `neighbours in walking order are neighbours in the grid and nothing before a new section moves`() {
        repeat(100) { seed ->
            val random = Random(seed)
            val map = StoreMapper.build(anyTrips(random), NOW)
            val columns = random.nextInt(-1, 7)
            val placed = MapLayout.place(map, columns)
            assertEquals(map.sections, placed.map { it.section })
            assertEquals(placed.size, placed.map { it.column to it.row }.toSet().size)
            assertTrue(placed.all { it.column in 0 until maxOf(1, columns) && it.row >= 0 })
            for ((a, b) in placed.zipWithNext()) assertEquals(1, abs(a.column - b.column) + abs(a.row - b.row))
            if (map.sections.isEmpty()) return@repeat
            val gone = random.nextInt(map.sections.size)
            val fewer = MapLayout.place(map.copy(sections = map.sections.filterIndexed { i, _ -> i != gone }), columns)
            assertEquals(placed.take(gone), fewer.take(gone))
        }
    }

    /** Every reading that made the map, not only the spelling it ended up under, leads to where its product is. */
    @Test fun `whatever was read can be found under the name it was read by`() {
        var asked = 0
        val missing = ArrayList<String>()
        for (seed in 1..4) {
            val shopper = VillageShopper(seed, Habits(registerBurst = 0.0)).shop(8)
            val map = shopper.map()
            check(map, shopper.trips)
            for (key in shopper.trips.flatMap { it.sightings }.map { it.itemKey }.toSet()) {
                asked++
                if (StoreMapper.locate(key, map) !is Whereabouts.Seen) missing += key
            }
        }
        assertTrue("not found, of $asked: $missing", missing.size <= asked * 0.02)
    }

    @Test fun `a section that keeps most of its products keeps its id from trip to trip`() {
        var all = 0
        val changed = ArrayList<String>()
        for (seed in 1..5) {
            val shopper = VillageShopper(seed)
            var before = shopper.shop().map()
            repeat(12) {
                val now = shopper.shop().map()
                for (section in now.sections) {
                    val products = section.products.map { it.itemKey }.toSet()
                    val same = before.sections.firstOrNull { old ->
                        val shared = old.products.count { it.itemKey in products }
                        shared * 2 > old.products.size && shared * 2 > products.size
                    } ?: continue
                    all++
                    if (same.id != section.id) changed += "seed $seed trip ${shopper.trips.size}: ${same.label}, ${same.id} -> ${section.id}"
                }
                before = now
            }
        }
        assertTrue("changed, of $all: $changed", changed.size <= all * 0.02)
    }
}
