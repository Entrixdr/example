package app.aisle.core.map

import org.junit.Assert.assertEquals
import org.junit.Test

class ProductNamesTest {
    private val names = ProductNames()

    private fun check(same: Boolean, vararg pairs: Pair<String, String>) {
        val wrong = pairs.filter { (a, b) ->
            names.sameProduct(names.read(a), names.read(b)) != same || names.sameProduct(names.read(b), names.read(a)) != same
        }
        assertEquals("expected same = $same", emptyList<Pair<String, String>>(), wrong)
    }

    @Test fun `a slip of the text recogniser is still the same product`() = check(
        true,
        "Avonmre Custard" to "Avonmore Custard",
        "Avonmore Custrad" to "Avonmore Custard",
        "Av0nmore Custard" to "Avonmore Custard",
        "Heinz Baked Beens" to "Heinz Baked Beans",
        "Mu1ler Corner Strawberry" to "Muller Corner Strawberry",
        "Muller Corner Strawbery" to "Müller Corner Strawberry",
        "Tayto Cheese & 0nion" to "Tayto Cheese & Onion",
        "Semi Skimmed Mik 2L" to "Semi Skimmed Milk 2L",
        "Hovis Wholemeal Mediun" to "Hovis Wholemeal Medium",
    )

    @Test fun `case, punctuation, spacing and plurals do not make another product`() = check(
        true,
        "KELLOGGS KRAVE" to "Kellogg's Krave",
        "AvonmoreCustard" to "Avonmore Custard",
        "Avon more Custard" to "Avonmore Custard",
        "Pink Lady Apple" to "Pink Lady Apples",
        "Pink Ladies" to "Pink Lady",
        "Jacob's Cream Crackers" to "Jacobs Cream-Crackers",
        "eggs" to "egg",
        "Glenisk Natural Yoghurt" to "Glenisk Natural Yogurt",
        "Jam Doughnuts" to "Jam Donuts",
        "Custard Avonmore" to "Avonmore Custard",
    )

    @Test fun `a size that one reading lacks does not make another product`() = check(
        true,
        "KELLOGGS KRAVE" to "Kelloggs Krave 410g",
        "Kelloggs Krave 41Og" to "Kelloggs Krave 410g",
        "Semi Skimmed Milk 2 Litre" to "Semi Skimmed Milk 2L",
        "Coca Cola 1.5L" to "Coca-Cola 1500ml",
        "Muller Light 4 x 125g" to "Muller Light 4x125g",
    )

    @Test fun `a size with its end cut off or misread does not make another product`() = check(
        true,
        "Soda Farls 4 Pac" to "Soda Farls 4 Pack",
        "Soda Farls 4Paak" to "Soda Farls 4 Pack",
        "Conference Pears 610" to "Conference Pears 610g",
        "Creme Fraiche 200m" to "Creme Fraiche 200ml",
        "Easy Peelers 600q" to "Easy Peelers 600g",
        "Plums400g" to "Plums 400g",
        "Lemons4 Pack" to "Lemons 4 Pack",
        "Carrots 1g" to "Carrots 1kg",
        "Cucumber Eacc" to "Cucumber Each",
    )

    @Test fun `different sizes are different products`() = check(
        false,
        "Semi Skimmed Milk 1L" to "Semi Skimmed Milk 2L",
        "Kelloggs Krave 410g" to "Kelloggs Krave 375g",
        "Andrex 4 Pack" to "Andrex 9 Pack",
        "Coca Cola 6 x 330ml" to "Coca Cola 330ml",
        "Pampers Size 3" to "Pampers Size 4",
        "Aptamil 1" to "Aptamil 2",
        "Vitamin C" to "Vitamin",
        "Vitamin C" to "Vitamin D",
    )

    @Test fun `variants of one brand are different products`() = check(
        false,
        "Alpro Vanilla" to "Alpro Plain",
        "Walkers Salted" to "Walkers Unsalted",
        "Lurpak Slightly Salted" to "Lurpak Lightly Salted",
        "Semi Skimmed Milk" to "Skimmed Milk",
        "Persil Bio" to "Persil Non Bio",
        "Heinz Baked Beans" to "Heinz Baked Beans No Added Sugar",
        "Denny Smoked Rashers" to "Denny Unsmoked Rashers",
        "Fanta Lemon" to "Fanta Melon",
        "Birds Eye Peas" to "Birds Eye Pears",
        "Diet Coke" to "Coke",
        "McCain Chips" to "McCain Chops",
        "Finnebrogue Mince" to "Finnebrogue Mints",
        "Dale Farm Butter" to "Dale Farm Batter",
        "Alpro Unsweetened" to "Alpro Sweetened",
        "Muller Corner Strawberry" to "Muller Corner Raspberry",
        "Bramble Jelly" to "Bramble Jam",
        "Custard" to "Avonmore Custard",
    )

    @Test fun `short words are not guessed at`() = check(
        false, "Ham" to "Jam", "Rice" to "Ice", "Tea" to "Pea", "Cod" to "Cola", "Beer" to "Beef", "a" to "b", "" to "Milk",
    )

    private fun groups(vararg readings: String): Set<Set<String>> {
        val found = readings.mapIndexed { i, name -> ProductNames.Seen(app.aisle.core.itemKey(name), name, i.toLong(), null) }
        return ProductNames().group(found).products.map { it.readings.map { r -> r.name }.toSet() }.toSet()
    }

    @Test fun `the most common reading becomes the name`() {
        val seen = listOf("Avonmre Custard", "Avonmore Custard", "Avonmore Custard", "Avonmore Custad")
            .mapIndexed { i, name -> ProductNames.Seen(app.aisle.core.itemKey(name), name, i.toLong(), null) }
        val products = names.group(seen).products
        assertEquals(listOf("Avonmore Custard"), products.map { it.name })
        assertEquals(listOf("avonmore custard"), products.map { it.key })
    }

    @Test fun `with one reading each, the one whose words are seen elsewhere becomes the name`() {
        val seen = listOf("Avonmre Custard", "Avonmore Custard", "Avonmore Fresh Cream")
            .mapIndexed { i, name -> ProductNames.Seen(app.aisle.core.itemKey(name), name, i.toLong(), null) }
        assertEquals(setOf("Avonmore Custard", "Avonmore Fresh Cream"), names.group(seen).products.map { it.name }.toSet())
    }

    @Test fun `a reading without a size does not glue two sizes together`() {
        assertEquals(
            setOf(setOf("Semi Skimmed Milk 1L"), setOf("Semi Skimmed Milk 2L"), setOf("Semi Skimmed Milk")),
            groups("Semi Skimmed Milk 1L", "Semi Skimmed Milk 2L", "Semi Skimmed Milk"),
        )
    }

    @Test fun `a tag whose end was cut off belongs to the only product it can be`() {
        assertEquals(1, groups("Dr Oetker Baking Po", "Dr Oetker Baking Powder 170g").size)
        assertEquals(1, groups("COLMANS ENGLISH M", "Colmans English Mustard 100g", "Colmans English Mustard").size)
        assertEquals(1, groups("John West Tuna Chu", "John West Tuna Chunks in Brine 4 Pack").size)
        assertEquals("cut off in its size", 1, groups("Princes Corned Beef 3", "Princes Corned Beef 340g").size)
        assertEquals("a number of its own", 2, groups("Aptamil Milk 1", "Aptamil Milk 2 800g").size)
        assertEquals("it could be either", 3, groups("Muller Corner St", "Muller Corner Strawberry 130g", "Muller Corner Stracciatella").size)
        assertEquals("it could be either size", 3, groups("Semi Skimmed Mi", "Semi Skimmed Milk 1L", "Semi Skimmed Milk 2L").size)
        assertEquals("nothing was cut off", 2, groups("Coca Cola", "Coca Cola Zero").size)
        assertEquals("nothing was cut off", 2, groups("Tayto Salt", "Tayto Salted").size)
        assertEquals("too little to go by", 2, groups("Hovis Wh", "Hovis Wholemeal").size)
    }

    @Test fun `a cut off tag lends its product no name, however often it is read`() {
        val cut = List(4) { "Dr Oetker Baking Po" } + "Dr Oetker Baking Powder 170g"
        val seen = cut.mapIndexed { i, name -> ProductNames.Seen(app.aisle.core.itemKey(name), name, i.toLong(), null) }
        assertEquals(listOf("Dr Oetker Baking Powder 170g"), names.group(seen).products.map { it.name })
    }

    @Test fun `one odd reading with a digit too many or too few is a misread size`() {
        fun sizes(vararg readings: String) =
            names.group(readings.mapIndexed { i, name -> ProductNames.Seen(app.aisle.core.itemKey(name), name, i.toLong(), null) }).products.map { it.name }
        assertEquals(listOf("Baked Beans 415g"), sizes("Baked Beans 415g", "Baked Beans 415g", "Baked Beans 41g"))
        assertEquals(listOf("Baked Beans 415g"), sizes("Baked Beans 415g", "Baked Beans 415g", "Baked Beans 4115g"))
        assertEquals("read twice, so it is there", 2, sizes("Baked Beans 415g", "Baked Beans 415g", "Baked Beans 41g", "Baked Beans 41g").size)
        assertEquals("a pack of 8 and one of 18", 2, sizes("Diet Coke 8 Pack", "Diet Coke 8 Pack", "Diet Coke 18 Pack").size)
        assertEquals("a small can and a big bottle", 2, sizes("Coca Cola 1.5L", "Coca Cola 1.5L", "Coca Cola 150ml").size)
        assertEquals("a small and a large bag", 2, sizes("Doritos 180g", "Doritos 180g", "Doritos 80g").size)
        assertEquals("a small and a large jar", 2, sizes("Nescafe 100g", "Nescafe 100g", "Nescafe 200g").size)
    }

    @Test fun `two tags in one view with different prices are two products`() {
        val seen = listOf(
            ProductNames.Seen("glenisk natural", "Glenisk Natural", 1, 150),
            ProductNames.Seen("glenisk naturel", "Glenisk Naturel", 1, 250),
        )
        assertEquals(2, names.group(seen).products.size)
    }
}
