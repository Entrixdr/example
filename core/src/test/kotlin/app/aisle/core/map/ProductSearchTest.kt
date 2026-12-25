package app.aisle.core.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProductSearchTest {
    private fun trip(daysAgo: Int, write: TripWriter.() -> Unit) = TripWriter(NOW - daysAgo * DAY).apply(write).trace()

    private val fruit = Aisle(1, "Fruit and veg")
    private val three = Aisle(3, "Aisle 3")
    private val four = Aisle(4, "Aisle 4")
    private val five = Aisle(5, "Aisle 5")
    private val freezers = Aisle(9, "Freezers")

    private class Shop(vararg trips: TripTrace) {
        val trips = trips.toList()
        val search = ProductSearch(everSeen(this.trips))
        val map = StoreMapper.build(this.trips, NOW)

        fun ask(query: String) = search.find(query, map, NOW)
        fun names(query: String) = ask(query).found.map { it.name }
        fun first(query: String) = ask(query).found.first()
    }

    private val whole = Shop(
        trip(1) {
            inAisle(fruit) { shelf("Gala Apples 6 Pack", "Baby Potatoes 1kg", "Cherry Tomatoes 250g") }
            inAisle(three) { shelf("Cornflour 250g", "Plain Flour 1.5kg", "Baking Powder 170g", "Caster Sugar 500g") }
            inAisle(four) {
                shelf("Heinz Tomato Ketchup 460g", "Hellmanns Light Mayonnaise 400ml", "HP Sauce 450g")
                shelf("Heinz Cream of Tomato Soup 400g", "Chopped Tomatoes 400g", "Butter Beans 400g", "John West Tuna Chunks 145g")
            }
            inAisle(five) {
                shelf("Andrex Classic Clean 9 Pack", "Village Toilet Tissue 4 Pack", "Plenty Kitchen Roll 2 Pack")
                shelf("Tayto Cheese & Onion 6 Pack", "Coca Cola Zero 2L", "Butterkist Toffee Popcorn 80g")
            }
            inAisle(freezers) { shelf("Garden Peas 900g", "Dromona Salted Butter 454g", "McCain Oven Chips 1kg") }
        },
    )

    @Test fun `it says the product, the aisle, what stands next to it and when it was last seen`() {
        val answer = whole.first("cornflour")
        assertEquals("Cornflour 250g", answer.name)
        assertEquals(three, answer.place.aisle)
        assertEquals("the two that tell most", 2, answer.place.beside.size)
        assertTrue(answer.place.beside.toString(), setOf("Plain Flour 1.5kg", "Baking Powder 170g", "Caster Sugar 500g").containsAll(answer.place.beside))
        assertEquals(whole.map.sectionOf("Cornflour 250g").id, answer.place.sectionId)
        assertEquals(whole.trips[0].sightings.first { it.name == answer.name }.atMillis, answer.place.lastSeenAtMillis)
        assertFalse(answer.place.mayHaveMoved)
        assertFalse(answer.isOnlyClose)
        assertEquals(emptyList<SeenPlace>(), answer.otherPlaces)
        assertEquals(emptyList<Guess>(), whole.ask("cornflour").guesses)
    }

    @Test fun `a thing that only has the word in its name does not sound like what was asked for`() {
        val shop = Shop(
            trip(1) {
                inAisle(five) { shelf("Ginsters Cornish Pasty 180g", "Neills Self Raising Flour 1.5kg", "Robinsons Orange Squash 1L", "Nakd Cocoa Orange Bars 4 Pack") }
                inAisle(four) { shelf("Bushmills Original 70cl", "Smirnoff Red Vodka 70cl") }
                inAisle(three) { shelf("Del Monte Pineapple Slices 435g", "Heinz Tomato Soup 400g") }
                inAisle(fruit) { shelf("Pink Lady Apples 6 Pack", "Conference Pears 4 Pack") }
            },
        )
        for (query in listOf("gin", "raisins", "oranges", "tomatoes")) {
            val answers = shop.ask(query)
            assertTrue(query, answers.found.isNotEmpty() && answers.found.all { it.isOnlyClose })
        }
        assertEquals("and there is a guess as well", four, shop.ask("gin").guesses.first().aisle)
        for (query in listOf("ginst", "raising", "orange squash", "orange", "pineapple", "tomato soup")) assertFalse(query, shop.first(query).isOnlyClose)
    }

    @Test fun `among sure answers something else does not come first`() {
        assertEquals(listOf(false, true, true), whole.ask("butter").found.map { it.isOnlyClose })
        assertEquals("Dromona Salted Butter 454g", whole.names("butter").first())
    }

    @Test fun `half an aisle laid out anew leaves nothing there that sounds sure`() {
        val stays = Array(6) { "Tin of beans number ${"abcdef"[it]}" }
        val goes = arrayOf("Muesli", "Porridge", "Corn Flakes", "Weetabix", "Bran Flakes", "Shreddies")
        val comes = arrayOf("Ketchup", "Mustard", "Vinegar", "Gherkins", "Beetroot", "Olives")
        val shop = Shop(
            trip(20) { inAisle(three) { shelf(*goes); shelf(*stays); shelf("Muesly", "Poridge", "C0rnflakes x", "Weet abix bi") } },
            trip(2) { inAisle(three) { shelf(*comes); shelf(*stays) } },
        )
        for (name in goes) assertTrue(name, shop.first(name).place.mayHaveMoved)
        for (name in comes) assertFalse(name, shop.first(name).place.mayHaveMoved)
    }

    @Test fun `words count in any order, from their start, and in the plural`() {
        for (query in listOf("tomato ketchup", "ketchup heinz", "ketch", "KETCHUP", "heinz ketchups", "ketchup hei", "Heinz Tomato Ketchup 460g")) {
            assertEquals(query, "Heinz Tomato Ketchup 460g", whole.names(query).first())
        }
        assertEquals(listOf("Baby Potatoes 1kg"), whole.names("potato"))
        assertEquals("from the second letter", "Garden Peas 900g", whole.names("pe").first())
        for (query in listOf("", " ", "p", "4", "?")) assertEquals(query, Answers(emptyList(), emptyList()), whole.ask(query))
    }

    @Test fun `every word has to fit`() {
        assertEquals(emptyList<String>(), whole.names("heinz mayonnaise"))
        assertEquals(setOf("Heinz Tomato Ketchup 460g", "Heinz Cream of Tomato Soup 400g"), whole.names("heinz tomato").toSet())
    }

    @Test fun `a slip of a letter still finds it, and says that the name is only close`() {
        for ((typed, name) in listOf("cornfluor" to "Cornflour 250g", "mayonaise" to "Hellmanns Light Mayonnaise 400ml", "popcron" to "Butterkist Toffee Popcorn 80g", "tomatoe soup" to "Heinz Cream of Tomato Soup 400g")) {
            assertEquals(typed, name, whole.names(typed).first())
        }
        assertTrue(whole.first("cornfluor").isOnlyClose)
        for (typed in listOf("ketchpu", "butetr", "beasn")) assertTrue(typed, whole.ask(typed).found.isNotEmpty())
        assertEquals("two words that both mean something are two things", emptyList<String>(), whole.names("pears"))
    }

    @Test fun `everyday words find what the label calls something else`() {
        assertEquals(setOf("Andrex Classic Clean 9 Pack", "Village Toilet Tissue 4 Pack"), whole.names("loo roll").toSet())
        assertEquals(setOf("Andrex Classic Clean 9 Pack", "Village Toilet Tissue 4 Pack"), whole.names("loo ro").toSet())
        assertEquals(listOf("Baby Potatoes 1kg"), whole.names("spuds"))
        assertEquals("Tayto Cheese & Onion 6 Pack", whole.names("crisps").first())
        assertEquals(listOf("Coca Cola Zero 2L"), whole.names("coke"))
        assertEquals("Heinz Tomato Ketchup 460g", whole.names("red sauce").first())
        assertEquals("HP Sauce 450g", whole.names("brown sauce").first())
        assertEquals(listOf("Hellmanns Light Mayonnaise 400ml"), whole.names("mayo"))
        assertEquals("Chopped Tomatoes 400g", whole.names("tinned tomatoes").first())
        assertEquals("John West Tuna Chunks 145g", whole.names("a tin of tuna").first())
        assertEquals("whoever asks for one brand wants no other", listOf("Andrex Classic Clean 9 Pack"), whole.names("andrex"))
    }

    @Test fun `the thing itself comes before what only has it in its name`() {
        assertEquals("Dromona Salted Butter 454g", whole.names("butter").first())
        assertTrue("Butter Beans 400g" in whole.names("butter"))
        assertEquals("Cherry Tomatoes 250g", whole.names("tomatoes").first())
        assertEquals("a finished word before the start of a longer one", "Butterkist Toffee Popcorn 80g", whole.names("butter").last())
    }

    @Test fun `the size that was asked for comes first, and another is better than nothing`() {
        val shop = Shop(trip(1) { inAisle(five) { shelf("Coca Cola 2L", "Coca Cola 500ml", "Coca Cola 8 Pack") } })
        assertEquals("Coca Cola 500ml", shop.names("coca cola 500ml").first())
        assertEquals("Coca Cola 2L", shop.names("cola 2l").first())
        assertEquals(3, shop.names("coke 3l").size)
    }

    @Test fun `what fits equally well is in the order it was last seen`() {
        val shop = Shop(
            trip(20) { inAisle(four) { shelf("Barrys Tea", "Tetley Tea") } }, trip(10) { inAisle(four) { shelf("Punjana Tea") } },
            trip(1) { inAisle(four) { shelf("Barrys Tea") } },
        )
        assertEquals(listOf("Barrys Tea", "Punjana Tea", "Tetley Tea"), shop.names("tea"))
        assertEquals(listOf("Jam", "Village Jam"), Shop(trip(2) { inAisle(four) { shelf("Village Jam") } }, trip(1) { inAisle(five) { shelf("Jam") } }).names("jam"))
    }

    @Test fun `whoever asks for a sort of thing is sent to the shelf of it, not to the one on offer`() {
        val shop = Shop(
            trip(2) { inAisle(four) { shelf("Barrys Tea", "Tetley Tea", "Punjana Tea") } },
            trip(1) { inAisle(five) { shelf("Nambarrie Tea", "Lemonade") } },
        )
        assertEquals("Nambarrie Tea", shop.names("tea").last())
        assertEquals("Nambarrie Tea", shop.names("nambarrie").single())
    }

    @Test fun `a label that was cut off is close to the whole name`() {
        val shop = Shop(trip(1) { inAisle(four) { shelf("Good Pantry Cooked H", "Bacon") } })
        assertEquals("Good Pantry Cooked H" to true, shop.first("good pantry cooked ham 200g").let { it.name to it.isOnlyClose })
    }

    @Test fun `a product in two aisles is one answer with both, the newest first`() {
        val shop = Shop(
            trip(8) { inAisle(four) { shelf("Heinz Ketchup", "Mustard", "Brown Sauce") } },
            trip(1) { inAisle(five) { shelf("Heinz Ketchup", "Burger Buns") } },
        )
        val answer = shop.ask("ketchup").found.single()
        assertEquals(five, answer.place.aisle)
        assertEquals(listOf("Burger Buns"), answer.place.beside)
        assertEquals(shop.map.sectionOf("Burger Buns").id, answer.place.sectionId)
        assertEquals(listOf(four), answer.otherPlaces.map { it.aisle })
        assertEquals("on the drawing it is only in the newest", shop.map.sectionOf("Mustard").id, answer.otherPlaces[0].sectionId)
        assertEquals(setOf("Mustard", "Brown Sauce"), answer.otherPlaces[0].beside.toSet())
        assertEquals(shop.map.sectionOf("Burger Buns").id, shop.map.sectionOf("Heinz Ketchup").id)
    }

    @Test fun `what was not seen for six weeks may have moved`() {
        val shop = Shop(trip(43) { inAisle(four) { shelf("Mustard") } }, trip(41) { inAisle(five) { shelf("Jam") } })
        assertTrue(shop.first("mustard").place.mayHaveMoved)
        assertFalse(shop.first("jam").place.mayHaveMoved)
    }

    @Test fun `so may what was missing when the things beside it were seen again`() {
        val before = trip(8) { inAisle(four) { shelf("Mustard", "Ketchup", "Mayonnaise", "Brown Sauce") } }
        assertTrue(Shop(before, trip(1) { inAisle(four) { shelf("Ketchup", "Mayonnaise") } }).first("mustard").place.mayHaveMoved)
        assertFalse("one of three can have moved itself", Shop(before, trip(1) { inAisle(four) { shelf("Ketchup") } }).first("mustard").place.mayHaveMoved)
        assertFalse("elsewhere they say nothing", Shop(before, trip(1) { inAisle(five) { shelf("Ketchup", "Mayonnaise") } }).first("mustard").place.mayHaveMoved)
        val sameRound = TripWriter(NOW - HOUR).apply { inAisle(four) { shelf("Mustard", "Ketchup"); pause(2 * MINUTE); shelf("Ketchup") } }.trace()
        assertFalse("nor in the same round", Shop(sameRound).first("mustard").place.mayHaveMoved)
    }

    @Test fun `so may an offer that went together with those beside it, once most of the aisle was read without it`() {
        val shelf = arrayOf("Mustard", "Ketchup", "Mayonnaise", "Brown Sauce", "Salad Cream", "Vinegar", "Gherkins")
        fun cola(vararg readLater: String) = Shop(
            trip(20) { inAisle(four) { shelf(*shelf) } }, trip(8) { inAisle(four) { shelf("Cola 2L", "Popcorn 80g") } },
            trip(1) { inAisle(four) { shelf(*readLater) } },
        ).first("cola").place.mayHaveMoved
        assertTrue(cola(*shelf))
        assertFalse("two of them can be another part of a long aisle", cola("Mustard", "Ketchup"))
    }

    @Test fun `what stands beside it no longer is not named`() {
        val shop = Shop(
            trip(8) { inAisle(four) { shelf("Mustard", "Ketchup", "Mayonnaise") } }, trip(1) { inAisle(five) { shelf("Ketchup", "Jam") } },
        )
        assertEquals(listOf("Mayonnaise"), shop.first("mustard").place.beside)
        assertEquals("nor other sizes of itself", listOf("Jam"), Shop(trip(1) { inAisle(five) { shelf("Ketchup 460g", "Ketchup 910g", "Jam") } }).first("ketchup").place.beside)
    }

    @Test fun `what the drawing leaves out is found all the same`() {
        val old = trip(400) { inAisle(four) { shelf("Mustard", "Ketchup") } }
        val new = trip(1) { inAisle(four) { shelf("Ketchup", "Mayonnaise") } }
        val search = ProductSearch(everSeen(listOf(old, new)))
        val map = StoreMapper.build(listOf(new), NOW)
        val place = search.find("mustard", map, NOW).found.single().place
        assertEquals(four, place.aisle)
        assertTrue(place.mayHaveMoved)
        assertEquals("the section of what stood beside it", map.sectionOf("Ketchup").id, place.sectionId)
        assertNull(search.find("mustard", StoreMapper.build(emptyList(), NOW), NOW).found.single().place.sectionId)
    }

    @Test fun `without an aisle there is still the map, and an aisle comes first`() {
        val shop = Shop(trip(1) { shelf("Barrys Tea", "Coffee"); tick("tea bags") })
        assertNull(shop.first("tea").place.aisle)
        assertEquals(shop.map.sectionOf("Barrys Tea").id, shop.first("barrys").place.sectionId)
        val later = Shop(trip(9) { inAisle(five) { shelf("Barrys Tea", "Coffee") } }, trip(1) { shelf("Barrys Tea", "Punjana Tea") })
        assertEquals(listOf("Barrys Tea", "Punjana Tea"), later.names("tea"))
        assertEquals("the aisle was not taken back", five, later.first("barrys").place.aisle)
        assertEquals(emptyList<SeenPlace>(), later.first("barrys").otherPlaces)
    }

    @Test fun `misread labels are the same product, and all its spellings are given`() {
        val shop = Shop(
            trip(9) { inAisle(five) { shelf("Avonmore Custard", "Trifle") } }, trip(5) { inAisle(five) { shelf("Avonmore Custard", "Trifle") } },
            trip(1) { inAisle(four) { shelf("Avonmre Custard", "Jelly") } },
        )
        val answer = shop.ask("avonmore custard").found.single()
        assertEquals("Avonmore Custard", answer.name)
        assertEquals(four, answer.place.aisle)
        assertEquals(setOf("avonmore custard", "avonmre custard"), answer.itemKeys)
    }

    @Test fun `what was never seen gets a guess that is not an answer`() {
        for ((query, aisle, like) in listOf(
            Triple("icing sugar", three, "Caster Sugar 500g"), Triple("walkers crisps", five, "Tayto Cheese & Onion 6 Pack"),
            Triple("cushelle", five, "Andrex Classic Clean 9 Pack"), Triple("lentil soup", four, "Heinz Cream of Tomato Soup 400g"),
            Triple("sweet potatoes", fruit, "Baby Potatoes 1kg"),
        )) {
            val answers = whole.ask(query)
            assertEquals(query, emptyList<Found>(), answers.found)
            val guess = answers.guesses.first()
            assertEquals(query, aisle, guess.aisle)
            assertTrue("$query $guess", like in guess.like)
            assertEquals(query, whole.map.sectionOf(like).id, guess.sectionId)
        }
    }

    @Test fun `with nothing to go by it says nothing`() {
        for (query in listOf("xylophone", "heinz xylophone", "qwerty")) assertEquals(query, Answers(emptyList(), emptyList()), whole.ask(query))
        val empty = Shop()
        assertEquals(Answers(emptyList(), emptyList()), empty.ask("milk"))
        assertEquals("a shop without aisles has guesses too", null, Shop(trip(1) { shelf("Caster Sugar 500g", "Plain Flour") }).ask("icing sugar").guesses.single().aisle)
    }

    @Test fun `one product can be looked up again by any of its spellings`() {
        val shop = Shop(
            trip(9) { inAisle(five) { shelf("Avonmore Custard", "Trifle") } }, trip(5) { inAisle(five) { shelf("Avonmore Custard", "Trifle") } },
            trip(1) { inAisle(four) { shelf("Avonmre Custard", "Jelly") } },
        )
        val asked = shop.ask("avonmore custard").found.single()
        for (key in asked.itemKeys) assertEquals(key, asked, shop.search.about(key, shop.map, NOW))
        assertNull(shop.search.about("mustard", shop.map, NOW))
    }

    @Test fun `what is in an aisle is everything seen there, by name`() {
        val shop = Shop(
            trip(8) { inAisle(four) { shelf("Heinz Ketchup", "Mustard", "Brown Sauce") } },
            trip(1) { inAisle(five) { shelf("Heinz Ketchup", "burger Buns") }; shelf("Jam") },
        )
        assertEquals(listOf("Brown Sauce", "Heinz Ketchup", "Mustard"), shop.search.inAisle(four.id, shop.map, NOW).map { it.name })
        assertEquals(listOf("burger Buns", "Heinz Ketchup"), shop.search.inAisle(five.id, shop.map, NOW).map { it.name })
        assertEquals("both places are given", listOf(five, four), shop.search.inAisle(four.id, shop.map, NOW)[1].let { listOf(it.place) + it.otherPlaces }.map { it.aisle })
        assertEquals(mapOf(four.id to 3, five.id to 2), shop.search.productsIn)
        assertEquals(emptyList<Found>(), shop.search.inAisle(three.id, shop.map, NOW))
        assertFalse(shop.search.isEmpty)
        assertTrue(Shop().search.isEmpty)
    }
}

/** As the app adds it up. */
internal fun everSeen(trips: List<TripTrace>): EverSeen {
    val all = trips.flatMap { it.inShop() }
    val lines = all.groupBy { it.itemKey to it.aisle }.values.map { same ->
        val last = same.maxBy { it.atMillis }
        EverSeen.Line(last.itemKey, last.name, last.priceCents, last.aisle, same.size, last.atMillis, last.viewId)
    }
    val views = lines.mapNotNullTo(HashSet()) { it.viewId }
    return EverSeen(lines, all.filter { it.viewId in views }.map { EverSeen.InView(it.viewId!!, it.itemKey, it.aisle?.id) })
}
