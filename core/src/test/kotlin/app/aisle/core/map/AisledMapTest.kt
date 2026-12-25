package app.aisle.core.map

import app.aisle.core.itemKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class AisledMapTest {
    private val three = Aisle(3, "Aisle 3")
    private val four = Aisle(4, "Aisle 4")

    private fun StoreMap.aisles() = sections.associate { section -> section.products.map { it.name }.toSet() to section.aisle }

    @Test fun `a section carries the aisle its shelf was read in`() {
        val map = build(trip(0) { inAisle(three) { shelf(*CRISPS) }; shelf(*BREAD) })
        assertEquals(mapOf(CRISPS.toSet() to three, BREAD.toSet() to null), map.aisles())
        assertEquals(three, map.sectionOf(CRISPS[0]).products.first().aisle)
    }

    @Test fun `the same kind of thing in two aisles is two sections`() {
        val (some, others) = CRISPS.toList().chunked(CRISPS.size / 2 + 1).map { it.toTypedArray() }
        val without = build(trip(1) { shelf(*some); shelf(*others) })
        assertEquals("without aisles it is one", 1, without.sections.size)
        val map = build(trip(1) { inAisle(three) { shelf(*some) }; inAisle(four) { shelf(*others) } })
        assertEquals(mapOf(some.toSet() to three, others.toSet() to four), map.aisles())
        assertEquals("and they are told apart by name as well", 2, map.labels().toSet().size)
    }

    @Test fun `a product seen in two aisles is drawn in the one it was last seen in, at once`() {
        val before = trip(2) { inAisle(three) { shelf(*CRISPS) }; inAisle(four) { shelf(*BREAD) } }
        val after = trip(1) { inAisle(four) { shelf(CRISPS[0], *BREAD) } }
        val map = build(before, after)
        assertEquals(mapOf(CRISPS.drop(1).toSet() to three, (BREAD.toSet() + CRISPS[0]) to four), map.aisles())
        assertEquals("what was seen of it in the other aisle is not counted", 1, map.sectionOf(CRISPS[0]).products.first { it.name == CRISPS[0] }.timesSeen)
        assertEquals("ids stay", build(before).sectionOf(CRISPS[1]).id, map.sectionOf(CRISPS[1]).id)
    }

    @Test fun `a shelf read before anyone gave aisles joins the aisle it turns out to be in`() {
        val map = build(trip(3) { shelf(*CRISPS); tick("popcorn", after = 10 * SECOND) }, trip(1) { inAisle(three) { shelf(*CRISPS.take(3).toTypedArray()) } })
        val section = map.sectionOf(CRISPS.last())
        assertEquals(three, section.aisle)
        assertEquals("on two trips at the same place", 1, map.sections.count { it.products.any { p -> p.name in CRISPS } })
        assertNull("no aisle was given for this one itself", section.products.first { it.name == CRISPS.last() }.aisle)
    }

    @Test fun `what was read together without an aisle is taken apart when it turns out to be in two`() {
        val map = build(
            trip(3) { shelf(CRISPS[0], CRISPS[1], BREAD[0], BREAD[1]) },
            trip(1) { inAisle(three) { shelf(CRISPS[0], CRISPS[1]) }; inAisle(four) { shelf(BREAD[0], BREAD[1]) } },
        )
        assertEquals(mapOf(setOf(CRISPS[0], CRISPS[1]) to three, setOf(BREAD[0], BREAD[1]) to four), map.aisles())
    }

    @Test fun `things scanned one by one in an aisle are on the map in it`() {
        val map = build(trip(1) { inAisle(three) { scan(*CRISPS) } })
        assertEquals(mapOf(CRISPS.toSet() to three), map.aisles())
        assertEquals("a scan at home is not", 0, build(trip(1) { scan(*CRISPS) }).sections.size)
    }

    @Test fun `a tick or a look without an aisle does not take a product out of its aisle`() {
        val map = build(
            trip(3) { inAisle(three) { shelf(*CRISPS) }; inAisle(four) { shelf(*BREAD) } },
            trip(2) { shelf(CRISPS[0], *BREAD) },
            trip(1) { shelf(CRISPS[0], *BREAD); tick(CRISPS[0]) },
        )
        assertEquals(mapOf(CRISPS.toSet() to three, BREAD.toSet() to four), map.aisles())
    }

    @Test fun `every spelling of a product is known, so that it can be taken out`() {
        val map = build(trip(2) { inAisle(three) { shelf("Avonmore Custard", "Trifle") } }, trip(1) { inAisle(three) { shelf("Avonmre Custard", "Trifle") } })
        assertEquals(setOf("avonmore custard", "avonmre custard"), map.sections.flatMap { it.products }.first { "Custard" in it.name }.itemKeys)
    }

    private fun mixed(random: Random): List<TripTrace> {
        val aisles = List(4) { Aisle(it + 1L, "Aisle ${it + 1}") }
        val bays = VillageShop.OPENING_LAYOUT.shuffled(random).take(random.nextInt(2, 12))
        return List(random.nextInt(1, 6)) { t ->
            TripWriter(NOW - (7 - t) * 7 * DAY).apply {
                repeat(random.nextInt(1, 12)) {
                    val goods = (bays.random(random).goods + bays.random(random).goods.take(random.nextInt(3))).shuffled(random).take(random.nextInt(1, 7)).toTypedArray()
                    val write: TripWriter.() -> Unit = {
                        when (random.nextInt(5)) {
                            0 -> tick(goods[0], after = random.nextLong(4, 60) * SECOND)
                            1 -> scan(goods[0], after = random.nextLong(4, 60) * SECOND)
                            else -> shelf(*goods, after = random.nextLong(4, 90) * SECOND)
                        }
                    }
                    if (random.nextInt(3) == 0) write() else inAisle(aisles.random(random), write)
                }
            }.trace()
        }
    }

    @Test fun `whatever is mixed, a section is in one aisle and every product in the one it was last seen in`() {
        repeat(Integer.getInteger("aisled", 1_000)) { seed ->
            val trips = mixed(Random(seed))
            val map = StoreMapper.build(trips, NOW)
            val lastAisle = HashMap<String, Aisle>()
            for (trip in trips) for (seen in trip.sightings) seen.aisle?.let { lastAisle[seen.itemKey] = it }
            for (section in map.sections) for (product in section.products) {
                val last = trips.flatMap { it.sightings }.lastOrNull { it.itemKey in product.itemKeys && it.aisle != null }?.aisle
                assertEquals("seed $seed ${product.name}", last, product.aisle)
                assertTrue("seed $seed ${product.name} in ${section.label}", last == null || last == section.aisle)
            }
            for (section in map.sections) assertEquals("seed $seed", section.products.firstNotNullOfOrNull { it.aisle }, section.aisle)
            assertEquals("seed $seed", map.sections.size, map.sections.map { it.id }.toSet().size)
            val drawn = map.sections.flatMap { it.products }.flatMap { it.itemKeys }
            assertEquals("each spelling once", drawn.size, drawn.toSet().size)
            val shown = trips.flatMap { it.inShop() }.filter { it.viewId != null || it.aisle != null }.map { itemKey(it.name) }.toSet()
            assertEquals("seed $seed", emptySet<String>(), shown - drawn.toSet())
        }
    }
}
