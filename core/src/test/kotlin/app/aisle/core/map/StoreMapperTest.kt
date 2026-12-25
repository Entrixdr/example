package app.aisle.core.map

import app.aisle.core.trip.Category
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class StoreMapperTest {
    @Test fun `an empty history is an empty map`() {
        val empty = StoreMap(emptyList(), null, 0)
        assertEquals(empty, build())
        assertEquals(empty, build(TripTrace(NOW, emptyList())))
    }

    @Test fun `the map appears from the first shelf`() {
        val map = build(trip(0) { shelf(*CRISPS, price = 125) })
        val section = map.sections.single()
        assertEquals("Crisps", section.label)
        assertEquals(Category.SNACKS, section.category)
        assertEquals(CRISPS.toSet(), section.products.map { it.name }.toSet())
        assertEquals(Certainty.SKETCH, section.certainty)
        assertFalse(section.isStale)
        assertEquals(1, map.tripsUsed)
        assertEquals(125L, section.products[0].lastPriceCents)
        assertEquals(section.products[0].lastSeenAtMillis, section.lastSeenAtMillis)
    }

    @Test fun `noisy readings of one product are one product under its usual name`() {
        val map = build(
            trip(3) { shelf("Avonmre Custard", "KELLOGGS KRAVE", price = 100) },
            trip(2) { shelf("Avonmore Custard", "Kelloggs Krave 410g", price = 110) },
            trip(1) { shelf("Avonmore Custard", "Kelloggs Krave 410g", price = 120) },
        )
        assertEquals(listOf(setOf("Avonmore Custard", "Kelloggs Krave 410g")), map.contents())
        val custard = map.sections[0].products.first { it.itemKey == "avonmore custard" }
        assertEquals(3, custard.timesSeen)
        assertEquals(120L, custard.lastPriceCents)
    }

    @Test fun `different products are never merged`() {
        val shelf = arrayOf("Alpro Vanilla", "Alpro Plain", "Semi Skimmed Milk 1L", "Semi Skimmed Milk 2L")
        assertEquals(listOf(shelf.toSet()), build(trip(2) { shelf(*shelf) }, trip(1) { shelf(*shelf) }).contents())
    }

    @Test fun `a product read without a price keeps its last known price, and most often seen comes first`() {
        val map = build(
            trip(3) { shelf(*MILK, price = 200) },
            trip(2) { shelf(MILK[0], MILK[1], price = 210) },
            trip(1) { shelf(MILK[1]) },
        )
        val products = map.sections.single().products
        assertEquals(listOf(MILK[1], MILK[0]), products.take(2).map { it.name })
        assertEquals(210L, products[0].lastPriceCents)
        assertEquals(listOf(3, 2, 1, 1), products.map { it.timesSeen })
    }

    @Test fun `views that share products are the same place, whatever their trip`() {
        val map = build(
            trip(2) { shelf(*FRUIT); shelf(MILK[0], MILK[1]) },
            trip(1) { shelf(MILK[1], MILK[2], MILK[3]); shelf(*CRISPS) },
        )
        assertEquals(listOf(FRUIT.toSet(), MILK.toSet(), CRISPS.toSet()), map.contents())
    }

    @Test fun `a view that overlaps two shelves shows that they are one`() {
        val teas = listOf("Antrim", "Bangor", "Comber", "Dromore", "Fintona", "Garvagh", "Hillhall", "Kilkeel", "Larne", "Moira", "Newry", "Omagh",
            "Portrush", "Randalstown", "Saintfield", "Toome", "Warrenpoint", "Ballycastle").map { "$it Tea" }
        fun view(range: IntRange) = teas.slice(range).toTypedArray()
        val apart = build(trip(3) { shelf(*FRUIT); shelf(*view(0..8)) }, trip(2) { shelf(*FRUIT); shelf(*view(9..17)) })
        assertEquals(3, apart.sections.size)
        val bridged = build(
            trip(3) { shelf(*FRUIT); shelf(*view(0..8)) }, trip(2) { shelf(*FRUIT); shelf(*view(9..17)) }, trip(1) { shelf(*FRUIT); shelf(*view(6..11)) },
        )
        assertEquals(listOf(FRUIT.toSet(), teas.toSet()), bridged.contents())
        val threeAtOnce = build(
            trip(4) { shelf(*view(0..4)) }, trip(3) { shelf(*view(5..10)) }, trip(2) { shelf(*view(11..15)) },
            trip(1) { shelf(*view(3..12)); shelf(*FRUIT) },
        )
        assertEquals(teas.take(16).toSet(), threeAtOnce.sectionOf(teas[0]).products.map { it.name }.toSet())
    }

    @Test fun `a stray from the next fridge does not make one of two`() {
        val farms = listOf("Antrim", "Bangor", "Comber", "Dromore", "Fintona", "Garvagh", "Hillhall", "Kilkeel", "Larne", "Moira")
        val yogurts = farms.map { "$it Yogurt" }.toTypedArray()
        val cheeses = farms.map { "$it Cheddar" }.toTypedArray()
        val map = build(
            trip(3) { shelf(*FRUIT); shelf(*cheeses); shelf(*BREAD) },
            trip(2) { shelf(*FRUIT); shelf(cheeses.last(), *yogurts); shelf(*BREAD) },
            trip(1) { shelf(*FRUIT); shelf(yogurts.first(), *cheeses); shelf(*BREAD) },
        )
        assertEquals(listOf(FRUIT.toSet(), cheeses.toSet(), yogurts.toSet(), BREAD.toSet()), map.contents())
    }

    @Test fun `a view across the edge of two fridges does not make one of them`() {
        val farms = listOf("Antrim", "Bangor", "Comber", "Dromore", "Fintona", "Garvagh", "Hillhall", "Kilkeel", "Larne", "Moira")
        val yogurts = farms.map { "$it Yogurt" }.toTypedArray()
        val butters = farms.map { "$it Butter" }.toTypedArray()
        val map = build(
            trip(3) { shelf(*FRUIT); shelf(butters[0], *yogurts); shelf(*BREAD) },
            trip(2) { shelf(*FRUIT); shelf(yogurts[0], *butters); shelf(*BREAD) },
            trip(1) { shelf(*FRUIT); shelf(*butters); shelf(*BREAD) },
        )
        assertEquals(setOf(FRUIT.toSet(), butters.toSet(), yogurts.toSet(), BREAD.toSet()), map.contents().toSet())
    }

    @Test fun `a shelf with one of everything keeps what is on it`() {
        val sweet = arrayOf(
            "Haribo Starmix", "Wine Gums", "Fruit Pastilles", "Polo Mints", "Jelly Babies", "Skittles Fruits", "Twix", "Kit Kat", "Maltesers",
            "Mars Bar", "Galaxy Caramel", "Cadbury Wispa", "Cadbury Twirl",
        )
        val savoury = arrayOf(
            "Tayto Cheese & Onion", "Quavers", "Hula Hoops", "Pringles Original", "Monster Munch", "Wotsits", "McVities Digestives", "Custard Creams",
            "Rich Tea Biscuits", "Oreo Original", "Bourbon Creams", "Ginger Nuts Biscuits", "Chocolate Hobnobs",
        )
        val oneOfEach = arrayOf("Haribo Tangfastics", "Bounty", "Doritos", "Jaffa Cakes")
        val map = build(trip(1) { shelf(*FRUIT); shelf(*sweet); shelf(*oneOfEach); shelf(*savoury); shelf(*MILK) })
        assertEquals(listOf(FRUIT, sweet, oneOfEach, savoury, MILK).map { it.toSet() }, map.contents())
    }

    @Test fun `something read only at the edge of another shelf goes with its own kind`() {
        val map = build(
            trip(2) { shelf(*FRUIT); shelf("Quality Fish Fingers", "Oven Chips", "Garden Peas", "Pepperoni Pizza", "Clandeboye Whole Milk"); shelf(*BREAD) },
            trip(1) { shelf(*FRUIT); shelf(*MILK); shelf(*BREAD) },
        )
        assertEquals("Milk", map.sectionOf("Clandeboye Whole Milk").label)
        val twice = trip(2) { shelf("Quality Fish Fingers", "Oven Chips", "Garden Peas", "Pepperoni Pizza", "Clandeboye Whole Milk") }
        val there = build(twice, twice.copy(startedAtMillis = twice.startedAtMillis - DAY), trip(1) { shelf(*MILK) })
        assertEquals("seen there on two trips, so that is where it is", "Frozen", there.sectionOf("Clandeboye Whole Milk").label)
    }

    @Test fun `a plain name ticked away from any shelf joins the shelf that has it`() {
        val map = build(
            trip(3) { shelf(*FRUIT); shelf("Free Range Eggs 6 Pack", *CHEESE); shelf(*CRISPS); shelf(*DRINKS) },
            trip(2) { shelf(*FRUIT); shelf(*CRISPS); tick("eggs", after = 2 * MINUTE); shelf(*DRINKS, after = 2 * MINUTE) },
        )
        assertEquals(map.sectionOf("Galbani Mozzarella").id, map.sectionOf("eggs").id)
        assertEquals(4, map.sections.size)
    }

    @Test fun `neighbouring views of one category join while the section stays useful`() {
        val joined = build(trip(1) { shelf(*FRUIT); shelf(*MILK); shelf(*CHEESE); shelf(*CRISPS) })
        assertEquals(listOf(FRUIT.toSet(), (MILK + CHEESE).toSet(), CRISPS.toSet()), joined.contents())
        assertEquals("Dairy", joined.sections[1].label)

        val farms = listOf("Antrim", "Bangor", "Comber", "Dromore", "Fintona", "Garvagh", "Hillhall", "Kilkeel", "Larne", "Moira", "Newry", "Omagh")
        val wide = farms.map { "$it Whole Milk" }.toTypedArray()
        val alsoWide = farms.map { "$it Cheddar" }.toTypedArray()
        val apart = build(trip(1) { shelf(*FRUIT); shelf(*wide); shelf(*alsoWide); shelf(*CRISPS) })
        assertEquals(listOf(FRUIT.toSet(), wide.toSet(), alsoWide.toSet(), CRISPS.toSet()), apart.contents())
    }

    @Test fun `two fridges with something between them stay two sections`() {
        val map = build(
            trip(2) { shelf(*MILK); shelf(*CRISPS); shelf(*BREAD); shelf(*CHEESE) },
            trip(1) { shelf(*MILK); shelf(*CRISPS); shelf(*CHEESE) },
        )
        assertEquals(listOf(MILK.toSet(), CRISPS.toSet(), BREAD.toSet(), CHEESE.toSet()), map.contents())
        assertEquals(listOf("Milk", "Crisps", "Bread", "Cheese"), map.labels())
    }

    @Test fun `two fridges seen on different trips stay two sections when a third thing lies between`() {
        val map = build(trip(2) { shelf(*MILK); shelf(*CRISPS) }, trip(1) { shelf(*CRISPS); shelf(*CHEESE) })
        assertEquals(listOf(MILK.toSet(), CRISPS.toSet(), CHEESE.toSet()), map.contents())
    }

    @Test fun `what is ticked right by a shelf joins it when the category agrees`() {
        val map = build(trip(1) {
            shelf(*FRUIT)
            shelf(*MILK)
            tick("Dromona Butter", after = 20 * SECOND)
            scan("Hovis Seeded Bread", after = 10 * SECOND)
            tick("Mystery Thing", after = 5 * SECOND)
            shelf(*CRISPS, after = 3 * MINUTE)
        })
        assertEquals(MILK.toSet() + "Dromona Butter" + "Mystery Thing", map.sectionOf("Dromona Butter").products.map { it.name }.toSet())
        assertEquals(setOf("Hovis Seeded Bread"), map.sectionOf("Hovis Seeded Bread").products.map { it.name }.toSet())
    }

    @Test fun `a tick goes to the shelf with things of its kind when there is one`() {
        val laundry = arrayOf("Persil Bio Capsules", "Ariel Washing Powder", "Comfort Fabric Softener", "Daz Washing Powder")
        val map = build(
            trip(2) { shelf(*FRUIT); shelf(*laundry, "Vanish Stain Remover", "Lenor Spring", "Surf Laundry Capsules", "Bold Washing Liquid") },
            trip(2) { shelf(*FRUIT); shelf("Domestos Bleach", "Flash Cleaner", "Zoflora Linen", "Cif Lemon", "Dettol Spray", "Finish Tablets", "Fairy Washing Up Liquid", "Scourers") },
            trip(1) { shelf(*FRUIT); shelf(*laundry); tick("toilet cleaner", after = 20 * SECOND) },
        )
        assertEquals(listOf("Fruit", "Cleaning", "Laundry"), map.labels().sorted().let { listOf(it[1], it[0], it[2]) })
        assertTrue("toilet cleaner" in map.sectionOf("Domestos Bleach").products.map { it.name })
    }

    @Test fun `ticks alone make a map by category, in the order they were made`() {
        val map = build(trip(1) { tick("apples", "carrots", "bread", "bagels", "milk", "butter", "mystery thing", "crisps", "shampoo") })
        assertEquals(
            listOf(setOf("apples", "carrots"), setOf("bread", "bagels")), map.contents().take(2),
        )
        assertEquals(map.sectionOf("butter").id, map.sectionOf("milk").id)
        assertTrue(map.sectionOf("mystery thing").id in setOf(map.sectionOf("butter").id, map.sectionOf("crisps").id))
        assertEquals(setOf("shampoo"), map.contents().last())
    }

    @Test fun `ticks alone keep two fridges apart too`() {
        val map = build(*Array(3) { i ->
            trip(3 - i) { tick("bananas", "milk", "yogurt", "bread", "bagels", "crisps", "biscuits", "beer", "cheddar", "butter", "bleach") }
        })
        assertEquals(listOf("milk", "yogurt"), map.sectionOf("milk").products.map { it.name }.sorted())
        assertEquals(listOf("butter", "cheddar"), map.sectionOf("butter").products.map { it.name }.sorted())
        assertEquals(listOf("Fruit", "Milk and yogurts", "Bakery", "Snacks", "Beer and cider", "Cheese, butter and spreads", "Cleaning"), map.labels())
    }

    @Test fun `a section moves as a whole once two trips agree, and keeps its id`() {
        fun usual(weeksAgo: Int) = trip(weeksAgo) { shelf(*FRUIT); shelf(*MILK); shelf(*BREAD); shelf(*CRISPS); shelf(*DRINKS) }
        fun moved(weeksAgo: Int) = trip(weeksAgo) { shelf(*FRUIT); shelf(*BREAD); shelf(*CRISPS); shelf(*DRINKS); shelf(*MILK) }
        val before = build(usual(9), usual(8), usual(7), moved(2))
        val after = build(usual(9), usual(8), usual(7), moved(2), moved(1))
        assertEquals(1, before.sections.indexOf(before.sectionOf(MILK[0])))
        assertEquals(4, after.sections.indexOf(after.sectionOf(MILK[0])))
        assertEquals(before.sections.map { it.id }.toSet(), after.sections.map { it.id }.toSet())
    }

    @Test fun `the id stays when the first product of a section goes and when it was misread at first`() {
        val first = trip(5) { shelf("Avonmre Custard", MILK[0], MILK[1]); shelf(*CRISPS) }
        val second = trip(4) { shelf("Avonmore Custard", MILK[0], MILK[1], MILK[2]); shelf(*CRISPS) }
        fun gone(weeksAgo: Int) = trip(weeksAgo) { shelf(MILK[0], MILK[1], MILK[2]); shelf(*CRISPS); shelf(*BREAD, "Avonmore Custard") }
        val maps = listOf(build(first), build(first, second), build(first, second, gone(3)), build(first, second, gone(3), gone(2)))
        assertEquals(1, maps.map { it.sectionOf(MILK[0]).id }.distinct().size)
        assertTrue("Avonmore Custard" in maps.last().sectionOf(BREAD[0]).products.map { it.name })
        assertEquals(1, maps.drop(2).map { it.sectionOf(BREAD[0]).id }.distinct().size)
    }

    @Test fun `ticking everything at the till leaves no trace`() {
        val map = build(trip(1) {
            shelf(*FRUIT)
            shelf(*MILK)
            tick("bread", "bleach", "shampoo", "beer", "dog food", after = 2 * SECOND)
        })
        assertEquals(listOf(FRUIT.toSet(), MILK.toSet()), map.contents())
        val onlyBurst = build(trip(1) { tick("bread", "bleach", "shampoo", "beer", after = SECOND) })
        assertEquals(StoreMap(emptyList(), null, 0), onlyBurst)
    }

    @Test fun `sections come in walking order from trips that each saw part of the shop`() {
        val map = build(
            trip(4) { shelf(*FRUIT); shelf(*BREAD); shelf(*MILK) },
            trip(3) { shelf(*BREAD); shelf(*CRISPS); shelf(*DRINKS) },
            trip(2) { shelf(*MILK); shelf(*CRISPS) },
            trip(1) { shelf(*FRUIT); shelf(*DRINKS) },
        )
        assertEquals(listOf(FRUIT, BREAD, MILK, CRISPS, DRINKS).map { it.toSet() }, map.contents())
    }

    @Test fun `going back for something does not move its section`() {
        val map = build(trip(1) {
            shelf(*FRUIT); shelf(*BREAD); shelf(*MILK); shelf(*CRISPS); shelf(*DRINKS); tick(BREAD[0])
        })
        assertEquals(listOf(FRUIT, BREAD, MILK, CRISPS, DRINKS).map { it.toSet() }, map.contents())
    }

    @Test fun `a trip walked in reverse does not turn the map round`() {
        val walk = listOf(FRUIT, BREAD, MILK, CRISPS, DRINKS)
        fun forwards(weeksAgo: Int) = trip(weeksAgo) { walk.forEach { shelf(*it) } }
        fun backwards(weeksAgo: Int) = trip(weeksAgo) { walk.asReversed().forEach { shelf(*it) } }
        val expected = walk.map { it.toSet() }
        assertEquals(expected, build(forwards(3), forwards(2), backwards(1)).contents())
        assertEquals(expected, build(backwards(3), forwards(2), forwards(1)).contents())
        assertEquals(expected, build(forwards(2), backwards(1)).contents())
        val afterwards = build(forwards(3), forwards(2), backwards(1))
        assertTrue(afterwards.sections.all { it.certainty == Certainty.SETTLED })
    }

    @Test fun `a new layout takes over`() {
        val old = listOf(FRUIT, BREAD, MILK, CRISPS, DRINKS)
        val new = listOf(BREAD, DRINKS, FRUIT, CRISPS, MILK)
        val trips = List(8) { i -> trip(12 - i) { old.forEach { shelf(*it) } } } +
            List(3) { i -> trip(3 - i) { new.forEach { shelf(*it) } } }
        assertEquals(new.map { it.toSet() }, build(*trips.toTypedArray()).contents())
    }

    @Test fun `one jar on the wrong shelf neither moves nor splits anything`() {
        val usual = trip(3) { shelf(*FRUIT); shelf(*CHEESE); shelf(*CRISPS); shelf(*BREAD) }
        val odd = trip(2) { shelf(*FRUIT); shelf(*CRISPS); shelf(*BREAD, CHEESE[0]) }
        val expected = listOf(FRUIT, CHEESE, CRISPS, BREAD).map { it.toSet() }
        assertEquals(expected, build(usual, odd).contents())
        assertEquals(expected, build(usual, odd, trip(1) { shelf(*CHEESE); shelf(*CRISPS); shelf(*BREAD) }).contents())
    }

    @Test fun `something only ever ticked does not move for one odd sighting either`() {
        fun with(map: StoreMap, name: String) = map.sectionOf(name).products.map { it.name }.toSet()
        val besideCheese = trip(5) { shelf(*FRUIT); shelf(*CHEESE); tick("Dromona Butter", after = 9 * SECOND); shelf(*BREAD) }
        val onItsOwn = trip(5) { shelf(*FRUIT); tick("Dromona Butter"); shelf(*BREAD) }
        fun odd(weeksAgo: Int) = trip(weeksAgo) { shelf(*FRUIT); shelf(*BREAD, "Dromona Butter"); shelf(*CRISPS) }
        val oddElsewhere = trip(3) { shelf(*FRUIT); shelf(*CRISPS, "Dromona Butter") }
        for (first in listOf(besideCheese, onItsOwn)) {
            assertFalse(BREAD[0] in with(build(first, odd(4)), "Dromona Butter"))
            assertFalse(BREAD[0] in with(build(first, odd(4), oddElsewhere), "Dromona Butter"))
            assertFalse(CRISPS[0] in with(build(first, odd(4), oddElsewhere), "Dromona Butter"))
            assertTrue(BREAD[0] in with(build(first, odd(4), odd(3)), "Dromona Butter"))
        }
    }

    @Test fun `two strays among as many new things of another kind do not make it their shelf`() {
        val map = build(trip(3) { shelf(*FRUIT); shelf(*CHEESE); shelf(*BREAD) }, trip(2) { shelf(*FRUIT); shelf(*BREAD); shelf(CHEESE[0], CHEESE[1], CRISPS[0], CRISPS[1]) })
        assertEquals(listOf(FRUIT.toSet(), CHEESE.toSet(), BREAD.toSet(), setOf(CRISPS[0], CRISPS[1])), map.contents())
    }

    @Test fun `a product that turns up elsewhere moves once two trips agree`() {
        fun usual(weeksAgo: Int) = trip(weeksAgo) { shelf(*FRUIT); shelf(*CHEESE); shelf(*CRISPS); shelf(*BREAD) }
        fun moved(weeksAgo: Int) = trip(weeksAgo) { shelf(*FRUIT); shelf(*CRISPS); shelf(*BREAD, CHEESE[0]) }
        val before = build(usual(6), usual(5), usual(4), moved(2))
        val after = build(usual(6), usual(5), usual(4), moved(2), moved(1))
        assertTrue(CHEESE[0] in before.sectionOf(CHEESE[1]).products.map { it.name })
        assertEquals(BREAD.toSet() + CHEESE[0], after.sectionOf(BREAD[0]).products.map { it.name }.toSet())
        assertEquals(before.sections.map { it.id }, after.sections.map { it.id })
    }

    @Test fun `certainty grows with trips that agree`() {
        fun walk(weeksAgo: Int) = trip(weeksAgo) { shelf(*FRUIT); shelf(*MILK); shelf(*CRISPS) }
        fun certainty(map: StoreMap) = map.sections.map { it.certainty }.distinct()
        assertEquals(listOf(Certainty.SKETCH), certainty(build(walk(1))))
        assertEquals(listOf(Certainty.LIKELY), certainty(build(walk(2), walk(1))))
        assertEquals(listOf(Certainty.SETTLED), certainty(build(walk(3), walk(2), walk(1))))
        val partly = build(walk(3), walk(2), trip(1) { shelf(*FRUIT); shelf(*DRINKS) })
        assertEquals(Certainty.SETTLED, partly.sectionOf(FRUIT[0]).certainty)
        assertEquals(Certainty.LIKELY, partly.sectionOf(MILK[0]).certainty)
        assertEquals(Certainty.SKETCH, partly.sectionOf(DRINKS[0]).certainty)
    }

    @Test fun `seeing a shelf twice on one trip is still one trip`() {
        assertEquals(Certainty.SKETCH, build(trip(1) { shelf(*MILK); shelf(*CRISPS); shelf(*MILK) }).sectionOf(MILK[0]).certainty)
    }

    @Test fun `a section that recent trips walked past without seeing goes stale, and one they never came near does not`() {
        val full = { weeksAgo: Int -> trip(weeksAgo) { shelf(*FRUIT); shelf(*BREAD); shelf(*MILK); shelf(*CRISPS); shelf(*DRINKS) } }
        val past = { weeksAgo: Int -> trip(weeksAgo) { shelf(*FRUIT); shelf(*BREAD); shelf(*CRISPS); shelf(*DRINKS) } }
        val away = { weeksAgo: Int -> trip(weeksAgo) { shelf(*FRUIT); shelf(*BREAD) } }
        assertFalse(build(full(5), full(4), past(1)).sectionOf(MILK[0]).isStale)
        assertFalse(build(full(5), full(4), past(2), full(1)).sectionOf(MILK[0]).isStale)
        val passed = build(full(6), full(5), past(4), past(3), past(2), past(1))
        assertTrue(passed.sectionOf(MILK[0]).isStale)
        assertEquals(listOf(MILK.toSet()), passed.sections.filter { it.isStale }.map { s -> s.products.map { it.name }.toSet() })
        assertFalse(build(full(6), full(5), away(4), away(3), away(2), away(1)).sectionOf(CRISPS[0]).isStale)
        assertFalse(build(full(6), full(5), past(4), past(3), past(2), full(1)).sectionOf(MILK[0]).isStale)
    }

    @Test fun `a section nobody has been near for half a year fades`() {
        val long = trip(40) { shelf(*FRUIT); shelf(*BREAD); shelf(*DRINKS) }
        val since = List(8) { trip(1 + it) { shelf(*FRUIT); shelf(*BREAD) } }
        val map = build(long, *since.toTypedArray())
        assertTrue(map.sectionOf(DRINKS[0]).isStale)
        assertFalse(map.sectionOf(FRUIT[0]).isStale)
    }

    @Test fun `you were last here comes from the newest trip while it is fresh`() {
        val old = trip(1) { shelf(*FRUIT); shelf(*BREAD) }
        fun current(endedAgo: Long) = TripWriter(NOW - endedAgo - 2 * MINUTE).apply { shelf(*FRUIT); shelf(*MILK) }.trace()
        val fresh = build(old, current(HOUR))
        assertEquals(fresh.sectionOf(MILK[0]).id, fresh.lastHere)
        assertNull(build(old, current(3 * HOUR + MINUTE)).lastHere)
        assertNull(build(old, TripTrace(NOW - MINUTE, emptyList())).lastHere)
        assertNull(build(current(HOUR), TripTrace(NOW - MINUTE, emptyList())).lastHere)
        assertNull(build(old).lastHere)
    }

    @Test fun `you were last here is where you stood, not where a stray jar belongs`() {
        val old = trip(1) { shelf(*FRUIT); shelf(*CHEESE); shelf(*BREAD) }
        val current = TripWriter(NOW - 10 * MINUTE).apply { shelf(*FRUIT); shelf(*BREAD, CHEESE[0]) }.trace()
        val map = build(old, current)
        assertEquals(map.sectionOf(BREAD[0]).id, map.lastHere)
    }

    @Test fun `section ids survive new trips, new products and a longer current trip`() {
        val first = trip(5) { shelf(*FRUIT); shelf(MILK[0], MILK[1], MILK[2]); shelf(*CRISPS) }
        val second = trip(4) { shelf(*FRUIT, "Kiwi Fruit"); shelf(*BREAD); shelf(*MILK, "Yeo Valley Kefir"); tick("cheddar", after = 9 * SECOND) }
        val third = trip(3) { shelf(MILK[1], MILK[3], "Yeo Valley Kefir", "Alpro Soya Milk"); shelf(CRISPS[0], CRISPS[1], "Doritos"); shelf(*DRINKS) }
        fun id(map: StoreMap, name: String) = map.sectionOf(name).id
        val maps = listOf(build(first), build(first, second), build(first, second, third))
        for (name in listOf(FRUIT[0], MILK[0], CRISPS[0])) assertEquals(1, maps.map { id(it, name) }.distinct().size)
        assertEquals(id(maps[1], BREAD[0]), id(maps[2], BREAD[0]))
        for (map in maps) assertEquals(map.sections.size, map.sections.map { it.id }.distinct().size)
        for (length in 1..third.sightings.size) {
            val partial = build(first, second, third.copy(sightings = third.sightings.take(length)))
            for (name in listOf(FRUIT[0], MILK[0], CRISPS[0], BREAD[0])) assertEquals(id(maps[2], name), id(partial, name))
        }
    }

    @Test fun `the order the trips are passed in does not matter`() {
        val trips = List(6) { i ->
            trip(6 - i) { listOf(FRUIT, MILK, CRISPS, BREAD, DRINKS).shuffled(Random(i)).take(4).forEach { shelf(*it); tick(it[0]) } }
        }
        val expected = StoreMapper.build(trips, NOW)
        repeat(10) { assertEquals(expected, StoreMapper.build(trips.shuffled(Random(it)), NOW)) }
        val sameStart = listOf(trip(1) { shelf(*FRUIT) }, trip(1) { shelf(*MILK) }, trip(1) { shelf(*FRUIT); shelf(*BREAD) })
        assertEquals(1, sameStart.permutations().map { StoreMapper.build(it, NOW) }.distinct().size)
    }

    private fun <T> List<T>.permutations(): List<List<T>> =
        if (size <= 1) listOf(this) else indices.flatMap { i -> (take(i) + drop(i + 1)).permutations().map { listOf(this[i]) + it } }

    @Test fun `every product is in exactly one section and every section has a distinct readable label`() {
        val map = build(trip(1) {
            shelf(*DRINKS); shelf(*FRUIT); shelf(DRINKS[0] + " Cherry", "Zzyx Drink", "Qwv Drink"); shelf("Xq7 ZZkp", "Wvv Tkk")
            shelf(*BREAD); shelf("Lkj Mnb", "Pqq Rst")
        })
        val names = map.sections.flatMap { s -> s.products.map { it.itemKey } }
        assertEquals(names.size, names.toSet().size)
        assertEquals(map.labels().size, map.labels().toSet().size)
        assertTrue(map.labels().toString(), map.labels().none { label -> listOf("Xq7", "Wvv", "Lkj", "Pqq", "Zzyx", "Qwv").any { it in label } })
        assertNotEquals(map.sectionOf("Lkj Mnb").id, map.sectionOf("Xq7 ZZkp").id)
    }

    @Test fun `late ticks that no shelf keeps do not stop the map`() {
        val others = listOf(
            "Heinz Baked Beans", "Barilla Penne", "Kelloggs Corn Flakes", "Domestos Bleach", "Andrex Toilet Roll", "Pedigree Dog Food",
            "Head Shoulders Shampoo", "Birds Eye Garden Peas",
        )
        for (count in 4..others.size) {
            val bakery = build(trip(1) {
                shelf("Hovis Soft White 800g", "Brennans Wholemeal 800g", "Warburtons Toastie 800g")
                shelf("Fruit Scones 4 Pack", "Apple Tart")
                tick("soda farls", "caramel squares", after = 10 * SECOND)
                for (other in others.take(count)) shelf(other)
                shelf("Coca Cola Zero", "Fanta Lemonade")
            })
            assertEquals(Certainty.SKETCH, bakery.sectionOf("soda farls").certainty)
            val water = build(trip(1) {
                shelf("Carrots", "Bananas")
                for (other in others.take(count)) shelf(other)
                shelf("Deep River Rock Water", "Ballygowan Still Water")
                tick("Robinsons Summer Fruits", "water", after = 10 * SECOND)
                shelf("Tropicana Orange Juice", "Innocent Apple Juice")
            })
            assertFalse(water.sectionOf("Robinsons Summer Fruits").isStale)
        }
    }

    @Test fun `a price keeps the day it was read when the product is noticed again without one`() {
        val read = trip(6) { shelf("Avonmore Custard", price = 200) }
        for (again in listOf(trip(0) { tick("Avonmore Custard") }, trip(0) { shelf("Avonmore Custard") })) {
            val custard = build(read, again).sections.single().products.single()
            assertEquals(200L, custard.lastPriceCents)
            assertEquals(read.sightings.single().atMillis, custard.lastPriceAtMillis)
            assertEquals(again.sightings.single().atMillis, custard.lastSeenAtMillis)
        }
        assertNull(build(trip(1) { shelf("Avonmore Custard") }).sections.single().products.single().lastPriceAtMillis)
    }

    @Test fun `packets checked at home are not in the shop`() {
        val start = NOW - 2 * DAY - HOUR
        fun checkedAtHome() = TripWriter(start).apply { scan("Avonmore Custard", "Kelloggs Krave", "Heinz Baked Beans") }
        val before = StoreMapper.build(listOf(checkedAtHome().trace()), start + HOUR)
        assertEquals(StoreMap(emptyList(), null, 0), before)

        val after = build(checkedAtHome().apply { pause(2 * DAY); shelf(*FRUIT); shelf(*BREAD) }.trace())
        assertEquals(listOf(FRUIT.toSet(), BREAD.toSet()), after.contents())
    }

    @Test fun `a barcode checked within half an hour of a shelf or a tick was checked in the shop`() {
        fun names(write: TripWriter.() -> Unit) = build(trip(1, write)).contents().flatten().toSet()
        assertEquals(FRUIT.toSet() + "Kelloggs Krave", names { shelf(*FRUIT); scan("Kelloggs Krave", after = 29 * MINUTE) })
        assertEquals(FRUIT.toSet(), names { shelf(*FRUIT); scan("Kelloggs Krave", after = 31 * MINUTE) })
        assertEquals(setOf("Kelloggs Krave", "milk"), names { scan("Kelloggs Krave"); tick("milk", after = 29 * MINUTE) })
        assertEquals("not one by way of another", setOf("milk", "Kelloggs Krave"), names {
            tick("milk"); scan("Kelloggs Krave", after = 20 * MINUTE); scan("Avonmore Custard", after = 20 * MINUTE)
        })
        val elsewhere = build(trip(2) { shelf(*FRUIT) }, trip(1) { scan("Kelloggs Krave") })
        assertEquals("only a shelf of the same trip", listOf(FRUIT.toSet()), elsewhere.contents())
    }

    @Test fun `nothing makes it crash`() {
        val words = listOf("", " ", "milk", "Milk 2L", "???", "牛乳", "0", "1l", "x", "chocolate", "avonmore custard", "CUSTARD", "🍎", "2 x", "pack of 4")
        val times = listOf(Long.MIN_VALUE, -1, 0, 1, NOW - 1, NOW, NOW + 1, NOW + 400 * DAY, Long.MAX_VALUE)
        for (seed in 0 until 400) {
            val random = Random(seed)
            val trips = List(random.nextInt(6)) {
                TripTrace(times.random(random), List(random.nextInt(30)) {
                    val name = List(random.nextInt(4)) { words.random(random) }.joinToString(" ")
                    Sighting(
                        if (random.nextInt(5) == 0) words.random(random) else app.aisle.core.itemKey(name), name,
                        listOf(null, 0L, -5L, Long.MAX_VALUE).random(random), times.random(random),
                        SightingSource.entries.random(random), listOf(null, 1L, 2L, Long.MIN_VALUE).random(random),
                    )
                })
            }
            for (now in listOf(NOW, Long.MIN_VALUE, Long.MAX_VALUE)) {
                val map = StoreMapper.build(trips, now)
                assertEquals(map, StoreMapper.build(trips.shuffled(random), now))
                for (word in words) StoreMapper.locate(word, map)
                assertEquals(map.sections.size, MapLayout.place(map, 3).size)
            }
        }
    }
}
