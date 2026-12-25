package app.aisle.core.quality

import app.aisle.core.diet.Nutrition
import app.aisle.core.diet.ProductFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Records copied by hand from the Open Food Facts bulk download, as they are, gaps and all. */
class RealProductRatingTest {
    private val frootLoops = ProductFacts(
        barcode = "0041192100338", name = "Froot Loops",
        ingredientsText = "Corn flour blend (whole grain yellow corn flour, degerminated yellow corn flour), sugar, wheat flour, whole grain oat flour, " +
            "modified food starch, vegetable oil (hydrogenated coconut, soybean and/or cottonseed), oat fiber, maltodextrin, salt, soluble corn fiber, " +
            "natural flavor, red 40, yellow 5, blue 1, yellow 6, vitamin C (ascorbic acid), reduced iron, niacinamide, vitamin B6 (pyridoxine hydrochloride), " +
            "vitamin B2 (riboflavin), vitamin B1 (thiamin hydrochloride), folic acid, vitamin D3, vitamin B12, BHT.",
        ingredientsLanguage = "en", nutriScore = 'd', novaGroup = 4,
        categoryTags = listOf("en:breakfasts", "en:snacks", "en:sweet-snacks", "en:biscuits-and-cakes"),
        additiveTags = setOf("en:e102", "en:e110", "en:e129", "en:e133", "en:e321"),
        nutrition = Nutrition(30.7692307692308, 1.34615384615385, 1.28205128205128, 7.69230769230769, 5.12820512820513),
    )
    private val dietCoke = ProductFacts(
        barcode = "04965802", name = "Diet Coke",
        ingredientsText = "CARBONATED WATER, CARAMEL COLOR, ASPARTAME, PHOSPHORIC ACID, POTASSIUM BENZOATE (TO PROTECT TASTE), NATURAL FLAVORS, CITRIC ACID, " +
            "CAFFEINE.    PHENYLKETONURICS: CONTAINS PHENYLALANINE    NO CALORIES, NO SUGAR",
        ingredientsLanguage = "en", nutriScore = 'c', novaGroup = 4,
        categoryTags = listOf("en:beverages-and-beverages-preparations", "en:beverages", "en:sodas", "en:diet-sodas"),
        additiveTags = setOf("en:e150a", "en:e212", "en:e330", "en:e338", "en:e951"),
        nutrition = Nutrition(salt = 0.028169014084507043, protein = 0.0),
    )
    private val cheerios = ProductFacts(
        barcode = "0016000275263", name = "Cheerios",
        ingredientsText = "Whole Grain Oats. Corn Starch, Sugar, Salt, Tripotassium Phosphate. Vitamin E (mixed tocopherols) Added to Preserve Freshness. " +
            "Vitamins and Minerals: Calcium Carbonate, Iron and Zinc (mineral nutrients), Vitamin C (sodium ascorbate), A B Vitamin (niacinamide), " +
            "Vitamin B6 (pyridoxine hydrochloride), Vitamin A (palmitate), Vitamin B\u2081 (thiamin mononitrate), A B Vitamin (folic acid), Vitamin B12, Vitamin D3.",
        ingredientsLanguage = "en", nutriScore = 'c', novaGroup = 3,
        categoryTags = listOf("en:plant-based-foods-and-beverages", "en:plant-based-foods", "en:breakfasts", "en:breakfast-cereals"),
        additiveTags = setOf("en:e340", "en:e340iii"),
        nutrition = Nutrition(5.128205128205129, 1.2179487179487178, 1.2820512820512822, 10.256410256410257, 12.820512820512821),
    )

    private fun reasons(facts: ProductFacts) = ProductRater.rate(facts).health.reasons.map { "${it.text}, ${it.amount}" }
    private fun additives(facts: ProductFacts) = ProductRater.rate(facts).artificial.additives.map { it.name }

    @Test fun `Froot Loops`() {
        assertEquals(listOf("High in sugar, 31 g per 100 g", "High in fibre, 7.7 g per 100 g", "Low in saturated fat, 1.3 g per 100 g"), reasons(frootLoops))
        assertEquals(listOf("Allura Red (E129)", "tartrazine (E102)", "Brilliant Blue (E133)", "Sunset Yellow (E110)", "BHT (E321)", "modified starch", "natural flavour", "vitamin C (E300)"), additives(frootLoops))
        assertEquals(5, ProductRater.rate(frootLoops).artificial.artificialCount)
    }

    @Test fun `Diet Coke`() {
        assertEquals(emptyList<String>(), reasons(dietCoke))
        assertEquals(listOf("aspartame (E951)", "potassium benzoate (E212)", "caramel colour (E150)", "phosphoric acid (E338)", "natural flavour", "citric acid (E330)"), additives(dietCoke))
        assertEquals(ProcessingLevel.HIGHLY_PROCESSED, ProductRater.rate(dietCoke).artificial.level)
    }

    @Test fun `Cheerios`() {
        assertEquals(listOf("High in fibre, 10 g per 100 g", "Low in saturated fat, 1.3 g per 100 g", "Source of protein, 13 g per 100 g"), reasons(cheerios))
        assertEquals(listOf("potassium phosphates (E340)", "vitamin E (E306)", "calcium carbonate (E170)", "vitamin C (E301)"), additives(cheerios))
        val artificial = ProductRater.rate(cheerios).artificial
        assertEquals(ProcessingLevel.PROCESSED, artificial.level)
        assertFalse(artificial.estimated)
    }

    @Test fun `the two rankings answer different questions`() {
        val products = listOf(frootLoops, dietCoke, cheerios).map { RatedProduct(it, ProductRater.rate(it), diet = null) }
        assertEquals(listOf("Cheerios", "Diet Coke", "Froot Loops"), ProductRanker.rank(products, RankBy.HEALTHIEST).map { it.facts.name })
        assertEquals(listOf("Cheerios", "Diet Coke", "Froot Loops"), ProductRanker.rank(products, RankBy.LEAST_ARTIFICIAL).map { it.facts.name })
    }
}
