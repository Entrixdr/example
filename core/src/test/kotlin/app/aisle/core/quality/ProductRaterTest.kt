package app.aisle.core.quality

import app.aisle.core.diet.Nutrition
import app.aisle.core.diet.ProductFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProductRaterTest {
    private fun facts(
        nutriScore: Char? = null,
        nova: Int? = null,
        text: String? = null,
        language: String? = "en",
        additives: Set<String> = emptySet(),
        categories: List<String> = emptyList(),
        nutrition: Nutrition = Nutrition(),
    ) = ProductFacts(
        barcode = "1", name = "Product", ingredientsText = text, ingredientsLanguage = language, categoryTags = categories,
        nutriScore = nutriScore, novaGroup = nova, additiveTags = additives, nutrition = nutrition,
    )

    private fun health(facts: ProductFacts) = ProductRater.rate(facts).health
    private fun artificial(facts: ProductFacts) = ProductRater.rate(facts).artificial
    private fun reasons(nutrition: Nutrition, vararg categories: String, text: String? = null) =
        health(facts(nutrition = nutrition, categories = categories.toList(), text = text)).reasons.map { it.text }

    // Health grade

    @Test fun `the grade is the published one in either case`() {
        assertEquals(HealthGrade.A, health(facts(nutriScore = 'a')).grade)
        assertEquals(HealthGrade.E, health(facts(nutriScore = 'E')).grade)
        assertNull(health(facts(nutriScore = 'c')).missing)
    }

    @Test fun `no grade is never made up`() {
        for (score in listOf(null, 'u', 'f', '-', '1', ' ')) {
            val rating = health(facts(nutriScore = score, nutrition = Nutrition(sugars = 1.0, fiber = 9.0)))
            assertNull("$score", rating.grade)
            assertEquals("No nutrition score for this product", rating.missing)
        }
    }

    @Test fun `reasons are shown even without a grade`() =
        assertEquals(
            listOf(HealthReason("High in sugar", "42 g per 100 g", Leaning.BAD)),
            health(facts(nutrition = Nutrition(sugars = 42.0))).reasons,
        )

    // Health reasons for food, on the limits themselves

    @Test fun `food limits for sugar, salt and saturated fat`() {
        assertEquals(listOf("Low in sugar"), reasons(Nutrition(sugars = 5.0)))
        assertEquals(emptyList<String>(), reasons(Nutrition(sugars = 5.1)))
        assertEquals(emptyList<String>(), reasons(Nutrition(sugars = 22.5)))
        assertEquals(listOf("High in sugar"), reasons(Nutrition(sugars = 22.6)))
        assertEquals(listOf("Low in salt"), reasons(Nutrition(salt = 0.3)))
        assertEquals(emptyList<String>(), reasons(Nutrition(salt = 1.5)))
        assertEquals(listOf("High in salt"), reasons(Nutrition(salt = 1.51)))
        assertEquals(listOf("Low in saturated fat"), reasons(Nutrition(saturatedFat = 1.5)))
        assertEquals(emptyList<String>(), reasons(Nutrition(saturatedFat = 5.0)))
        assertEquals(listOf("High in saturated fat"), reasons(Nutrition(saturatedFat = 5.1)))
    }

    @Test fun `drink limits are half the food limits, and lower for sugar in what is drunk by the glass`() {
        assertEquals(listOf("High in sugar"), reasons(Nutrition(sugars = 11.3), "en:beverages", "en:fruit-juices"))
        assertEquals(listOf("Contains sugar"), reasons(Nutrition(sugars = 11.25), "en:beverages", "en:fruit-juices"))
        assertEquals(listOf("High in sugar"), reasons(Nutrition(sugars = 5.41), "en:beverages"))
        assertEquals(listOf("Contains sugar"), reasons(Nutrition(sugars = 5.4), "en:beverages"))
        assertEquals(listOf("Low in sugar"), reasons(Nutrition(sugars = 2.5), "en:beverages"))
        assertEquals(listOf("Contains sugar"), reasons(Nutrition(sugars = 2.6), "en:beverages"))
        assertEquals(listOf("High in salt"), reasons(Nutrition(salt = 0.76), "en:beverages"))
        assertEquals(listOf("High in saturated fat"), reasons(Nutrition(saturatedFat = 2.6), "en:beverages"))
    }

    @Test fun `fiber limits are three and six grams`() {
        assertEquals(emptyList<String>(), reasons(Nutrition(fiber = 2.9)))
        assertEquals(listOf("Source of fibre"), reasons(Nutrition(fiber = 3.0)))
        assertEquals(listOf("High in fibre"), reasons(Nutrition(fiber = 6.0)))
    }

    @Test fun `protein limits for food and for drinks`() {
        assertEquals(emptyList<String>(), reasons(Nutrition(protein = 11.9)))
        assertEquals(listOf("Source of protein"), reasons(Nutrition(protein = 12.0)))
        assertEquals(listOf("High in protein"), reasons(Nutrition(protein = 20.0)))
        assertEquals(emptyList<String>(), reasons(Nutrition(protein = 2.4), "en:beverages"))
        assertEquals(listOf("Source of protein"), reasons(Nutrition(protein = 3.3), "en:beverages"))
        assertEquals(listOf("High in protein"), reasons(Nutrition(protein = 5.0), "en:beverages"))
    }

    @Test fun `tortilla chips are not a source of protein`() =
        assertEquals(listOf("Low in sugar", "Source of fibre"), reasons(Nutrition(sugars = 0.0, salt = 1.0, saturatedFat = 3.6, fiber = 3.6, protein = 7.1)))

    @Test fun `candy with a little protein is not praised for it`() =
        assertEquals(
            listOf("High in saturated fat", "High in sugar"),
            reasons(Nutrition(sugars = 60.0, saturatedFat = 14.0, protein = 12.0, salt = 0.4)),
        )

    @Test fun `bad reasons come first, the furthest over its limit leading`() {
        val rating = health(facts(nutrition = Nutrition(sugars = 25.0, salt = 6.0, saturatedFat = 0.5, fiber = 8.0, protein = 13.0)))
        assertEquals(
            listOf("High in salt", "High in sugar", "High in fibre", "Low in saturated fat", "Source of protein"),
            rating.reasons.map { it.text },
        )
        assertEquals(listOf(Leaning.BAD, Leaning.BAD, Leaning.GOOD, Leaning.GOOD, Leaning.GOOD), rating.reasons.map { it.leaning })
    }

    @Test fun `a poor grade names the nutrient nearest its limit when none is over`() {
        val juice = facts(nutriScore = 'e', nutrition = Nutrition(sugars = 10.42, salt = 0.06, saturatedFat = 0.0), categories = listOf("en:beverages", "en:fruit-juices"))
        assertEquals(HealthReason("Contains sugar", "10 g per 100 ml", Leaning.BAD), health(juice).reasons.first())
        val pizza = facts(nutriScore = 'd', nutrition = Nutrition(sugars = 1.6, salt = 1.38, saturatedFat = 4.07))
        assertEquals(listOf("Contains salt", "Low in sugar"), health(pizza).reasons.map { it.text })
        assertEquals(emptyList<String>(), health(facts(nutriScore = 'b', nutrition = Nutrition(sugars = 10.0))).reasons.map { it.text })
        assertEquals(listOf("Low in sugar"), health(facts(nutriScore = 'd', nutrition = Nutrition(sugars = 1.0))).reasons.map { it.text })
    }

    // Drinks

    @Test fun `drink amounts are per 100 ml`() =
        assertEquals(
            listOf(HealthReason("Low in sugar", "0 g per 100 ml", Leaning.GOOD)),
            health(facts(nutrition = Nutrition(sugars = 0.0), categories = listOf("en:beverages", "en:sodas"))).reasons,
        )

    @Test fun `plant-based foods and beverages does not make a drink`() =
        assertEquals(
            listOf("12 g per 100 g"),
            health(facts(nutrition = Nutrition(protein = 12.0), categories = listOf("en:plant-based-foods-and-beverages", "en:breads"))).reasons.map { it.amount },
        )

    @Test fun `milk is a drink`() =
        assertEquals("1 g per 100 ml", health(facts(nutrition = Nutrition(protein = 3.4, salt = 1.0), categories = listOf("en:dairies", "en:milks"))).reasons.first().amount)

    @Test fun `a powdered drink mix is measured by weight`() {
        val mix = Nutrition(sugars = 90.0)
        val byCategory = facts(nutrition = mix, categories = listOf("en:beverages", "en:dried-products", "en:dehydrated-beverages"))
        assertEquals("90 g per 100 g", health(byCategory).reasons.single().amount)
        assertEquals("90 g per 100 g", health(facts(nutrition = mix, categories = listOf("en:beverages"))).reasons.single().amount)
    }

    // Reasons that would be silly

    @Test fun `plain water has no reasons`() {
        val zero = Nutrition(0.0, 0.0, 0.0, 0.0, 0.0)
        assertEquals(emptyList<String>(), reasons(zero, "en:beverages", "en:waters", "en:spring-waters"))
        assertEquals(emptyList<String>(), reasons(zero, "en:beverages", text = "Purified water, magnesium sulfate, potassium chloride, salt"))
        assertEquals(emptyList<String>(), reasons(zero, text = "Carbonated water"))
    }

    @Test fun `flavored water with sugar still says so`() =
        assertEquals(listOf("High in sugar"), reasons(Nutrition(sugars = 12.0, salt = 0.4), "en:beverages", "en:waters"))

    @Test fun `cooking ingredients are not praised for what nobody expects in them`() {
        assertEquals(listOf("High in saturated fat"), reasons(Nutrition(0.0, 0.0, 14.0, 0.0, 0.0), "en:fats", "en:vegetable-oils", "en:olive-oils"))
        assertEquals(listOf("High in sugar"), reasons(Nutrition(100.0, 0.0, 0.0, 0.0, 0.0), "en:sweeteners", "en:sugars"))
        assertEquals(emptyList<String>(), reasons(Nutrition(0.0, 99.0, 0.0, 0.0, 0.0), "en:condiments", "en:salts"))
        assertEquals(emptyList<String>(), reasons(Nutrition(sugars = 2.0, fiber = 53.0, protein = 4.0), "en:condiments", "en:spices"))
        assertEquals(emptyList<String>(), reasons(Nutrition(sugars = 1.9, fiber = 5.5), "en:beverages", "en:teas", "en:tea-bags"))
    }

    @Test fun `peanut butter keeps its good points`() =
        assertTrue("High in protein" in reasons(Nutrition(sugars = 6.0, protein = 25.0), "en:spreads", "en:nut-butters", "en:peanut-butters"))

    @Test fun `impossible values give no reasons`() {
        assertEquals(emptyList<String>(), reasons(Nutrition(sugars = -1.0)))
        assertEquals(emptyList<String>(), reasons(Nutrition(sugars = 140.0)))
        assertEquals(emptyList<String>(), reasons(Nutrition(sugars = 101.0)))
        assertEquals(emptyList<String>(), reasons(Nutrition(salt = Double.NaN)))
        assertEquals(emptyList<String>(), reasons(Nutrition(fiber = Double.POSITIVE_INFINITY)))
    }

    @Test fun `one impossible value makes the others doubtful`() =
        assertEquals(emptyList<String>(), reasons(Nutrition(sugars = 362.8, salt = 0.0, saturatedFat = 0.0)))

    @Test fun `parts that add up to more than the whole give no reasons`() =
        assertEquals(emptyList<String>(), reasons(Nutrition(sugars = 80.0, protein = 30.0, fiber = 20.0)))

    @Test fun `amounts are short and never rounded to nothing`() {
        fun amount(value: Double) = health(facts(nutrition = Nutrition(salt = value))).reasons.single().amount
        assertEquals("0 g per 100 g", amount(0.0))
        assertEquals("0.04 g per 100 g", amount(0.0375))
        assertEquals("under 0.01 g per 100 g", amount(0.001))
        assertEquals("1.8 g per 100 g", amount(1.7778))
        assertEquals("2 g per 100 g", amount(2.0))
        assertEquals("33 g per 100 g", amount(33.33))
    }

    // How artificial

    @Test fun `the level is the published processing group`() {
        assertEquals(ProcessingLevel.NOT_PROCESSED, artificial(facts(nova = 1)).level)
        assertEquals(ProcessingLevel.KITCHEN_INGREDIENT, artificial(facts(nova = 2)).level)
        assertEquals(ProcessingLevel.PROCESSED, artificial(facts(nova = 3)).level)
        assertEquals(ProcessingLevel.HIGHLY_PROCESSED, artificial(facts(nova = 4)).level)
        assertFalse(artificial(facts(nova = 4, text = "sugar, Red 40")).estimated)
        assertNull(artificial(facts(nova = 3)).missing)
    }

    @Test fun `factory-only ingredients give an estimated top level`() {
        val markers = listOf(
            "high fructose corn syrup", "corn syrup solids", "partially hydrogenated soybean oil", "interesterified soybean oil", "artificial flavor",
            "natural and artificial flavors", "artificial colors", "Red 40", "maltodextrin", "malto-dextrin", "soy protein isolate",
            "isolated soy protein", "hydrolyzed corn protein", "hydrolysed vegetable protein", "modified food starch", "aspartame", "sucralose",
            "acesulfame potassium", "saccharin", "mono- and diglycerides", "polysorbate 80", "sodium stearoyl lactylate", "DATEM", "caramel color",
            "sodium caseinate",
        )
        for (marker in markers) {
            val rating = artificial(facts(text = "wheat flour, $marker, salt"))
            assertEquals(marker, ProcessingLevel.HIGHLY_PROCESSED, rating.level)
            assertTrue(marker, rating.estimated)
            assertNull(marker, rating.missing)
        }
    }

    @Test fun `no factory-only ingredient means it can't be rated, not that it is fine`() {
        for (text in listOf(null, "", "oats", "tomatoes, salt, citric acid", "no artificial flavors, no high fructose corn syrup, non-hydrogenated palm oil", "corn syrup, pectin, baking soda, annatto")) {
            val rating = artificial(facts(text = text))
            assertNull("$text", rating.level)
            assertFalse("$text", rating.estimated)
            assertEquals("Not enough data to rate this", rating.missing)
        }
    }

    @Test fun `non-GMO starch is not a modified starch`() =
        assertNull(artificial(facts(text = "corn starch (not genetically modified), modified atmosphere, starch")).level)

    @Test fun `a low group with artificial colors listed is a data error`() {
        val rating = artificial(facts(nova = 1, text = "sugar, Red 40, Yellow 5"))
        assertEquals(ProcessingLevel.HIGHLY_PROCESSED, rating.level)
        assertTrue(rating.estimated)
        assertEquals(2, rating.artificialCount)
        assertEquals(ProcessingLevel.HIGHLY_PROCESSED, artificial(facts(nova = 1, additives = setOf("en:e129"))).level)
    }

    @Test fun `a preservative does not overrule the published group`() {
        val rating = artificial(facts(nova = 3, text = "cucumbers, vinegar, salt, sodium benzoate"))
        assertEquals(ProcessingLevel.PROCESSED, rating.level)
        assertFalse(rating.estimated)
        assertEquals(1, rating.artificialCount)
    }

    @Test fun `an impossible group is no group`() {
        assertNull(artificial(facts(nova = 0)).level)
        assertNull(artificial(facts(nova = 7)).level)
    }

    @Test fun `text in another language is not searched for English words`() {
        val rating = artificial(facts(text = "sucre, sans aspartame", language = "fr"))
        assertNull(rating.level)
        assertEquals(emptyList<Additive>(), rating.additives)
        assertEquals("aspartame (E951)", artificial(facts(text = "sugar, aspartame", language = null)).additives.single().name)
    }

    @Test(timeout = 20_000) fun `endless junk text neither crashes nor hangs`() {
        val categories = listOf("en:beverages", "en:waters")
        for (junk in listOf("water ", "natural and ", "no ", "(", "yellow 5 and 6 and ", "artificial flavor and ", "color: beet ", "modified "))
            ProductRater.rate(facts(text = junk.repeat(200_000 / junk.length), categories = categories, nutrition = Nutrition(sugars = 0.0)))
    }

    // Additives of a product

    @Test fun `tags and ingredient names are joined without repeats`() {
        val rating = artificial(facts(nova = 4, additives = setOf("en:e322", "en:e322i", "en:e330", "en:e415"), text = "sugar, soy lecithin, Red 40, xanthan gum"))
        assertEquals(listOf("Allura Red (E129)", "lecithin (E322)", "xanthan gum (E415)", "citric acid (E330)"), rating.additives.map { it.name })
        assertEquals(1, rating.artificialCount)
    }

    @Test fun `a general tag gives way to the specific one`() {
        assertEquals(listOf("sodium carbonate (E500)"), artificial(facts(additives = setOf("en:e500", "en:e500i"))).additives.map { it.name })
        assertEquals(listOf("DATEM (E472e)"), artificial(facts(additives = setOf("en:e472", "en:e472e"))).additives.map { it.name })
        assertEquals(listOf("disodium diphosphate (E450)"), artificial(facts(additives = setOf("en:e450"), text = "sodium acid pyrophosphate")).additives.map { it.name })
    }

    @Test fun `additives are listed even when the level is unknown`() =
        assertEquals(listOf("potassium sorbate (E202)", "citric acid (E330)"), artificial(facts(additives = setOf("en:e330", "en:e202"))).additives.map { it.name })

    @Test fun `an unknown number stays on the list`() =
        assertEquals(listOf("E9999"), artificial(facts(additives = setOf("en:e9999", "en:nonsense"))).additives.map { it.name })
}
