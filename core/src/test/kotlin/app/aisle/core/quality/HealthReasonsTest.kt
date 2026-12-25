package app.aisle.core.quality

import app.aisle.core.diet.Nutrition
import app.aisle.core.diet.ProductFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reasons a shopper would call wrong or silly, found by reading real products. */
class HealthReasonsTest {
    private fun reasons(nutrition: Nutrition, vararg categories: String, name: String = "Product", text: String? = null, grade: Char? = null) =
        ProductRater.rate(ProductFacts("1", name, ingredientsText = text, nutriScore = grade, nutrition = nutrition, categoryTags = categories.toList()))
            .health.reasons.map { "${it.text}, ${it.amount}" }

    @Test fun `cola is high in sugar, as the red label on the can says`() {
        assertEquals(listOf("High in sugar, 11 g per 100 ml"), reasons(Nutrition(10.6, 0.0, 0.0, 0.0, 0.0), "en:beverages", "en:sodas", "en:sweetened-beverages", grade = 'e'))
        assertEquals(listOf("High in sugar, 5.5 g per 100 ml"), reasons(Nutrition(sugars = 5.5), "en:beverages", "en:sodas"))
    }

    @Test fun `juice says how much sugar is in it, whatever its grade`() {
        for (grade in listOf('b', 'c', 'd', null))
            assertEquals(listOf("Contains sugar, 10 g per 100 ml"), reasons(Nutrition(10.0, 0.01, 0.0, 0.28, 0.6), "en:beverages", "en:fruit-juices", grade = grade))
        assertEquals(listOf("High in sugar, 16 g per 100 ml"), reasons(Nutrition(sugars = 16.0), "en:beverages", "en:fruit-juices"))
    }

    @Test fun `a soft drink filed under juice is still a soft drink`() =
        assertEquals(listOf("High in sugar, 10 g per 100 ml"), reasons(Nutrition(sugars = 10.0), "en:beverages", "en:fruit-juices", "en:sweetened-beverages"))

    @Test fun `a drink is not praised for having no salt or fat, and milk is for its fat`() {
        assertEquals(listOf("Low in sugar, 0 g per 100 ml"), reasons(Nutrition(0.0, 0.01, 0.0, 0.0, 0.0), "en:beverages", "en:diet-sodas"))
        assertTrue("Low in saturated fat, 0.1 g per 100 ml" in reasons(Nutrition(4.8, 0.1, 0.1, 0.0, 3.5), "en:dairies", "en:milks", "en:skimmed-milks"))
        assertTrue("High in salt, 0.8 g per 100 ml" in reasons(Nutrition(3.0, 0.8, 0.0, 0.5, 0.8), "en:beverages", "en:vegetable-juices"))
    }

    @Test fun `water has no reasons even when its ingredients were misread`() =
        assertEquals(emptyList<String>(), reasons(Nutrition(0.0, 0.001, 0.0, 0.0, 0.0), "en:beverages", "en:waters", "en:mineral-waters", text = "tural mineral water,", grade = 'a')
            + reasons(Nutrition(0.0, 0.001, 0.0, 0.0, 0.0), "en:beverages", "en:unsweetened-beverages", "en:waters", "en:natural-mineral-waters", text = "tural mineral water,"))

    @Test fun `flavoured water is not plain water`() {
        assertEquals(listOf("Low in sugar, 0 g per 100 ml"), reasons(Nutrition(sugars = 0.0), "en:beverages", "en:waters", "en:flavored-waters", text = "water, natural flavouring"))
        assertEquals(listOf("Low in sugar, 0 g per 100 ml"), reasons(Nutrition(sugars = 0.0), "en:beverages", "en:waters", "en:artificially-sweetened-beverages", text = "water, sucralose"))
    }

    @Test fun `milk is not marked down for the sugar every milk has`() {
        assertEquals(listOf("Source of protein, 3.3 g per 100 ml"), reasons(Nutrition(4.8, 0.11, 1.1, 0.0, 3.3), "en:dairies", "en:milks", "en:semi-skimmed-milks", grade = 'b'))
        assertTrue("High in sugar, 9.5 g per 100 ml" in reasons(Nutrition(9.5, 0.11, 1.1, 0.0, 3.3), "en:dairies", "en:milks", "en:flavoured-milks", grade = 'd'))
    }

    @Test fun `salt a thousand times too small is not praised when the label lists salt`() {
        val bread = "Wheat flour, water, yeast, salt, emulsifiers"
        assertEquals(emptyList<String>(), reasons(Nutrition(salt = 0.00098), "en:breads", text = bread))
        assertEquals(emptyList<String>(), reasons(Nutrition(salt = 0.0), "en:breads", text = bread))
        assertEquals(listOf("Low in salt, 0.02 g per 100 g"), reasons(Nutrition(salt = 0.02), "en:breads", text = bread))
        assertEquals(listOf("Low in salt, 0 g per 100 g"), reasons(Nutrition(salt = 0.0), "en:breads", text = "Wheat flour, water, yeast"))
        for (none in listOf("Peanuts. No salt added", "Peanuts, no added salt", "Tomatoes, salt free seasoning", "Peanuts without salt", "unsalted peanuts"))
            assertEquals(none, listOf("Low in salt, 0 g per 100 g"), reasons(Nutrition(salt = 0.0), "en:nuts", text = none))
    }

    @Test fun `no sugar is not believed of something made of sugar`() {
        for (text in listOf("toasted rice cereal (rice, sugar, salt), corn syrup", "Milk, sugar, rice", "SUGAR, CORN SYRUP, STARCH"))
            assertEquals(text, emptyList<String>(), reasons(Nutrition(sugars = 0.0), text = text))
        for (text in listOf("soybean oil, water, whole eggs, distilled vinegar, salt, sugar", "xylitol, gum base, maltitol syrup", "sugar free chocolate (cocoa, maltitol)"))
            assertEquals(text, listOf("Low in sugar, 0 g per 100 g"), reasons(Nutrition(sugars = 0.0), text = text))
    }

    @Test fun `fruit, tea and an empty panel are not praised for the obvious`() {
        assertEquals(emptyList<String>(), reasons(Nutrition(18.1, 0.01, 0.1, 1.4, 1.1), "en:plant-based-foods", "en:fruits", "en:bananas", text = "Banana."))
        assertEquals(listOf("High in fibre, 6.5 g per 100 g", "Low in sugar, 4.1 g per 100 g"), reasons(Nutrition(4.1, 0.0, 0.0, 6.5, 1.0), "en:fruits", text = "Raspberries"))
        assertEquals(listOf("Low in sugar, 0 g per 100 g"), reasons(Nutrition(0.0, 0.0, 0.0, 0.0, 0.0), text = "Creatine monohydrate"))
        for (plain in listOf("100% Pure Coffee", "decaffeinated ground roasted coffee", "Black tea", "Organic green tea leaves"))
            assertEquals(plain, emptyList<String>(), reasons(Nutrition(0.0, 0.0, 0.0, 0.0, 0.0), "en:beverages", text = plain))
        assertEquals(listOf("Low in sugar, 0 g per 100 ml"), reasons(Nutrition(sugars = 0.0), "en:beverages", text = "Water, black tea, lemon juice, sucralose"))
    }

    @Test fun `drinks filed oddly are still drinks`() {
        assertEquals(listOf("Low in sugar, 0 g per 100 ml"), reasons(Nutrition(sugars = 0.0), "en:dairy-substitutes", "en:milk-substitutes", name = "Oat Milk No Sugars"))
        assertEquals(
            listOf("Low in sugar, 0.5 g per 100 ml"),
            reasons(Nutrition(sugars = 0.5), "en:plant-based-foods", "en:pumpkin-and-squash-plant-products", "en:squash", name = "Double strength orange squash", text = "Water, orange juice"),
        )
        for (name in listOf("Still Lemonade", "Orange Juice", "Diet Cola", "Blackcurrant Squash 1l", "Semi-Skimmed Milk", "Apple juice from concentrate"))
            assertTrue(name, reasons(Nutrition(sugars = 1.0), name = name).single().endsWith("per 100 ml"))
    }

    @Test fun `food named after a drink is not one`() {
        val names = listOf("Butternut squash", "Milk chocolate", "Rich Tea", "Peaches in juice", "Orange juice lollies", "Cola bottles", "Sea salt & cider vinegar", "Milk roll", "Coconut milk powder", "Orange squash cake")
        for (name in names) assertTrue(name, reasons(Nutrition(sugars = 1.0), name = name).single().endsWith("per 100 g"))
        assertTrue(reasons(Nutrition(sugars = 1.0), "en:plant-based-foods", "en:pumpkin-and-squash-plant-products", "en:squash", text = "butternut squash").single().endsWith("per 100 g"))
        assertEquals("High in salt, 17 g per 100 g", reasons(Nutrition(5.6, 16.9, 0.0, 0.0, 0.0), "en:beverages", "en:condiments", "en:sauces", "en:soy-sauces").first())
        assertTrue(reasons(Nutrition(sugars = 3.6), "en:fermented-drinks", "en:yogurts", "en:fruit-yogurts").single().endsWith("per 100 g"))
        assertTrue(reasons(Nutrition(sugars = 1.0), "en:fermented-milk-drinks", "en:yogurts", "en:yogurt-drinks").single().endsWith("per 100 ml"))
    }

    @Test fun `nobody expects sugar in meat, fish, eggs or cheese`() {
        assertEquals(listOf("High in saturated fat, 22 g per 100 g", "High in salt, 1.8 g per 100 g", "High in protein, 25 g per 100 g"), reasons(Nutrition(0.1, 1.8, 22.0, 0.0, 25.0), "en:dairies", "en:cheeses"))
        for (category in listOf("en:meats", "en:meats-and-their-products", "en:fishes", "en:seafood", "en:eggs"))
            assertEquals(category, listOf("High in protein, 25 g per 100 g"), reasons(Nutrition(sugars = 0.0, protein = 25.0), category))
        assertEquals(listOf("High in sugar, 30 g per 100 g"), reasons(Nutrition(sugars = 30.0), "en:meats"))
    }

    @Test fun `sweets are not praised for what nobody buys them for`() =
        assertEquals(listOf("High in sugar, 47 g per 100 g"), reasons(Nutrition(47.0, 0.03, 0.1, 0.0, 6.6), "en:snacks", "en:confectioneries", "en:candies"))

    @Test fun `a seasoning with half its weight in salt says so and plain salt does not`() {
        assertEquals(listOf("High in salt, 52 g per 100 g"), reasons(Nutrition(13.0, 51.5, 1.7, 0.5, 3.4), "en:condiments", "en:salts", "en:spice-blends"))
        assertEquals(emptyList<String>(), reasons(Nutrition(0.0, 97.0, 0.0, 0.0, 0.0), "en:condiments", "en:salts"))
        assertEquals(emptyList<String>(), reasons(Nutrition(), "en:salts"))
        assertEquals(emptyList<String>(), reasons(Nutrition(0.0, 66.0, 0.0, 0.0, 0.0), "en:food-additives", "en:bicarbonates-of-soda"))
        assertEquals(emptyList<String>(), reasons(Nutrition(0.0, 30.0, 0.0, 0.0, 0.0), "en:baking-powders"))
    }
}
