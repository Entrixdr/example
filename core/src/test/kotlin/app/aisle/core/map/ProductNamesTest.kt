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

    @Test fun `different sizes are different products`() = check(
        false,
        "Semi Skimmed Milk 1L" to "Semi Skimmed Milk 2L",
        "Kelloggs Krave 410g" to "Kelloggs Krave 375g",
        "Andrex 4 Pack" to "Andrex 9 Pack",
        "Coca Cola 6 x 330ml" to "Coca Cola 330ml",
        "Pampers Size 3" to "Pampers Size 4",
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

    @Test fun `two tags in one view with different prices are two products`() {
        val seen = listOf(
            ProductNames.Seen("glenisk natural", "Glenisk Natural", 1, 150),
            ProductNames.Seen("glenisk naturel", "Glenisk Naturel", 1, 250),
        )
        assertEquals(2, names.group(seen).products.size)
    }
}
