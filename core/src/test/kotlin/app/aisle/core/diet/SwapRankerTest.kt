package app.aisle.core.diet

import org.junit.Assert.assertEquals
import org.junit.Test

class SwapRankerTest {
    private val profile = DietProfile(allergens = setOf(Allergen.MILK))
    private val spreads = listOf("en:spreads", "en:sweet-spreads", "en:cocoa-and-hazelnuts-spreads")
    private val original = ProductFacts("3017624010701", "Nutella", "Ferrero", ingredientsText = "sugar, skimmed milk powder", categoryTags = spreads)

    private fun candidate(
        barcode: String?, name: String, brand: String? = "Brand $name", ingredients: String? = "hazelnuts, sugar, cocoa",
        categories: List<String> = spreads, quantity: String? = null,
    ) = ProductFacts(barcode, name, brand, quantity, ingredients, "en", categoryTags = categories)

    private fun names(vararg c: ProductFacts, limit: Int = 5) = SwapRanker.rank(profile, original, c.toList(), limit).map { it.name }

    @Test fun `only products with nothing found are offered`() {
        assertEquals(
            listOf("Plain"),
            names(
                candidate("1", "Milky", ingredients = "sugar, whey"),
                candidate("2", "Traces", ingredients = "sugar, cocoa. May contain milk."),
                candidate("3", "Unlisted", ingredients = null),
                candidate("4", "French", ingredients = "sucre, cacao, huile de palme"),
                candidate("5", "Plain"),
            ),
        )
    }

    private fun rated(barcode: String, name: String, grade: Char?, nova: Int? = 3, ingredients: String? = "hazelnuts, sugar, cocoa", additives: Set<String> = emptySet()) =
        candidate(barcode, name, ingredients = ingredients).copy(nutriScore = grade, novaGroup = nova, additiveTags = additives)

    @Test fun `among equally similar products the healthier come first, then the less artificial, then the unrated`() {
        assertEquals(
            listOf("B simple", "B processed", "B with colouring", "D", "Unrated"),
            names(
                rated("1", "Unrated", grade = null, nova = null),
                rated("2", "D", 'd', nova = 1),
                rated("3", "B with colouring", 'b', nova = 4, additives = setOf("en:e129")),
                rated("4", "B processed", 'b', nova = 4, additives = setOf("en:e330")),
                rated("5", "B simple", 'b', nova = 1),
            ),
        )
    }

    @Test fun `a closer category still goes before a better rating`() {
        assertEquals(
            listOf("Same shelf", "Healthy but further away"),
            names(
                rated("1", "Healthy but further away", 'a', nova = 1).copy(categoryTags = listOf("en:spreads")),
                rated("2", "Same shelf", 'd'),
            ),
        )
    }

    private val poor = original.copy(ingredientsText = "sugar, palm oil", ingredientsLanguage = "en", nutriScore = 'e', novaGroup = 4)

    @Test fun `without a diet only products with a better rating are offered`() {
        val offered = SwapRanker.rank(
            DietProfile(), poor,
            listOf(
                rated("1", "Healthier", 'c', nova = 4),
                rated("2", "Less artificial", 'e', nova = 3),
                rated("3", "No better", 'e', nova = 4),
                rated("4", "Unrated", null, nova = null),
                rated("5", "Has milk but healthier", 'b', nova = 4, ingredients = "skimmed milk, sugar"),
            ),
        )
        assertEquals(listOf("Has milk but healthier", "Healthier", "Less artificial"), offered.map { it.name })
    }

    @Test fun `healthier but more artificial is a trade, not a better product`() {
        val original = poor.copy(nutriScore = 'd', novaGroup = 3)
        assertEquals(emptyList<ProductFacts>(), SwapRanker.rank(DietProfile(), original, listOf(rated("1", "Diet version", 'b', nova = 4))))
    }

    @Test fun `when the diet has nothing against the original, better-rated products are offered and still checked against the diet`() {
        val candidates = listOf(
            rated("1", "Healthier with milk", 'a', nova = 3, ingredients = "skimmed milk, sugar"),
            rated("2", "Healthier", 'b', nova = 3),
            rated("3", "No better", 'e', nova = 4),
        )
        val clear = poor.copy(ingredientsText = "sugar, palm oil, hazelnuts, cocoa.")
        assertEquals(Verdict.NOTHING_FOUND, DietChecker.check(profile, clear).overall)
        assertEquals(listOf("Healthier"), SwapRanker.rank(profile, clear, candidates).map { it.name })
    }

    @Test fun `the original and its near-duplicates are dropped`() {
        assertEquals(
            listOf("Other"),
            names(
                candidate("3017624010701", "Renamed"),
                candidate("03017624010701", "Zero padded"),
                candidate("9", " NUTELLA ", brand = "ferrero"),
                candidate("7", "Other"),
                candidate("7", "Other again"),
                candidate("8", "other", brand = "brand other"),
            ),
        )
    }

    @Test fun `closer categories come first`() {
        assertEquals(
            listOf("Same shelf", "Sweet", "Broad"),
            names(
                candidate("2", "Broad", categories = listOf("en:spreads")),
                candidate("3", "Same shelf"),
                candidate("4", "Sweet", categories = listOf("en:spreads", "en:sweet-spreads")),
            ),
        )
    }

    @Test fun `products from another category are not offered`() {
        assertEquals(
            listOf("Same shelf"),
            names(
                candidate("1", "Elsewhere", categories = listOf("en:snacks")),
                candidate("2", "Uncategorised", categories = emptyList()),
                candidate("3", "Same shelf"),
            ),
        )
    }

    @Test fun `sharing only a category as wide as plant-based foods is not the same shelf`() {
        val bread = original.copy(categoryTags = listOf("en:plant-based-foods-and-beverages", "en:plant-based-foods", "en:breads"))
        val offered = SwapRanker.rank(profile, bread, listOf(
            candidate("1", "Orange juice", categories = listOf("en:plant-based-foods-and-beverages", "en:beverages")),
            candidate("2", "Bloomer", categories = listOf("en:plant-based-foods-and-beverages", "en:plant-based-foods", "en:breads")),
        ))
        assertEquals(listOf("Bloomer"), offered.map { it.name })
    }

    @Test fun `without a category to go by the candidates are only checked`() {
        val unknown = original.copy(categoryTags = emptyList())
        val offered = SwapRanker.rank(profile, unknown, listOf(candidate("1", "Milky", ingredients = "sugar, whey"), candidate("2", "Plain")))
        assertEquals(listOf("Plain"), offered.map { it.name })
    }

    @Test fun `one specific shared category beats one broad one`() {
        assertEquals(
            listOf("Specific", "Broad"),
            names(
                candidate("1", "Broad", categories = listOf("en:spreads")),
                candidate("2", "Specific", categories = listOf("en:cocoa-and-hazelnuts-spreads")),
            ),
        )
    }

    @Test fun `more complete records win ties and the limit is respected`() {
        val sparse = candidate("1", "Sparse", brand = null)
        val full = candidate("2", "Full", quantity = "400 g")
        assertEquals(listOf("Full", "Sparse"), names(sparse, full))
        assertEquals(listOf("Full"), names(sparse, full, limit = 1))
        assertEquals(emptyList<String>(), names(sparse, full, limit = 0))
    }

    @Test fun `a product whose own name says what its list leaves out is not offered`() {
        val cultures = "Contains live cultures: Lactobacillus bulgaricus, Streptococcus thermophilus."
        assertEquals(listOf("Plain"), names(candidate("1", "Greek style yogurt", ingredients = cultures), candidate("2", "Thick skyr"), candidate("3", "Plain")))
    }

    @Test fun `a product whose list is only a part of what must be in it is not offered`() {
        val biscuits = listOf("en:snacks", "en:sweet-snacks", "en:biscuits-and-cakes", "en:biscuits")
        val chocolateBiscuit = original.copy(categoryTags = biscuits)
        val offered = SwapRanker.rank(profile, chocolateBiscuit, listOf(
            candidate("8410376039719", "Choco Chip Biscuits", ingredients = "<span class=\"allergen\">wheat flour</span>", categories = biscuits),
            candidate("2", "Oat biscuits", ingredients = "wheat flour, oats, sugar, palm oil", categories = biscuits),
        ))
        assertEquals(listOf("Oat biscuits"), offered.map { it.name })
    }

    @Test fun `products without a name are not offered`() {
        assertEquals(listOf("Plain"), names(candidate("1", " "), candidate("2", "Plain")))
    }
}
