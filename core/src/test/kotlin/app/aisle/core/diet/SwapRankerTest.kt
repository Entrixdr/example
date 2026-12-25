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

    @Test fun `an empty profile offers nothing`() {
        assertEquals(emptyList<ProductFacts>(), SwapRanker.rank(DietProfile(), original, listOf(candidate("1", "Plain"))))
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

    @Test fun `products without a name are not offered`() {
        assertEquals(listOf("Plain"), names(candidate("1", " "), candidate("2", "Plain")))
    }
}
