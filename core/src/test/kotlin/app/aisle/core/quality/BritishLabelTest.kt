package app.aisle.core.quality

import app.aisle.core.diet.Nutrition
import app.aisle.core.diet.ProductFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What someone reading a pack in a UK shop expects: E-numbers they can match, British words, and the ways UK labels put things. */
class BritishLabelTest {
    private fun names(text: String) = Additives.fromIngredients(text).map { it.name }
    private fun rate(text: String?, nova: Int? = null, tags: Set<String> = emptySet(), nutrition: Nutrition = Nutrition(), vararg categories: String) =
        ProductRater.rate(ProductFacts("1", "Product", ingredientsText = text, novaGroup = nova, additiveTags = tags, nutrition = nutrition, categoryTags = categories.toList()))

    // Names

    @Test fun `an additive shows its everyday name and its E-number`() {
        assertEquals(Additive("Allura Red (E129)", "artificial colour", true), Additives.find("en:e129"))
        assertEquals(Additive("citric acid (E330)", "sharpens taste", false), Additives.find("en:e330"))
        assertEquals("caramel colour (E150d)", Additives.find("en:e150d")?.name)
        assertEquals("diphosphates (E450)", Additives.find("en:e450")?.name)
    }

    @Test fun `ingredients that have no E-number on a UK pack show none`() {
        for (text in listOf("gelatine", "flavouring", "natural flavouring", "modified maize starch", "alcohol: ethyl alcohol", "monk fruit extract"))
            assertFalse(text, names(text).single().contains(Regex("""E\d""")))
    }

    @Test fun `every word shown is British`() {
        val american = Regex("""color|flavor|fiber|savory|\bmold|sulf|alumin(?!ium)|soy\b|licorice|gelatin\b|glycerin\b|baking soda""", RegexOption.IGNORE_CASE)
        val shown = ADDITIVE_ROWS.map { it.additive }.flatMap { listOf(it.name, it.purpose) } +
            rate(null, nutrition = Nutrition(1.0, 0.1, 0.1, 9.0, 21.0)).health.reasons.map { it.text }
        assertEquals(emptyList<String>(), shown.filter { american.containsMatchIn(it) })
    }

    // Tags

    @Test fun `bicarbonate of soda is not washing soda`() {
        assertEquals(Additive("bicarbonate of soda (E500)", "helps it rise or controls acidity", false), Additives.find("en:e500ii"))
        assertEquals("sodium carbonate (E500)", Additives.find("en:e500i")?.name)
        assertEquals(listOf("bicarbonate of soda (E500)"), rate(null, tags = setOf("en:e500", "en:e500ii")).artificial.additives.map { it.name })
        assertEquals(2, rate(null, tags = setOf("en:e500", "en:e500i", "en:e500ii")).artificial.additives.size)
    }

    @Test fun `a Roman numeral falls back to its number and never to a shorter numeral`() {
        for (tag in listOf("en:e450iii", "en:e450v", "en:e450vii")) assertEquals(tag, Additives.find("en:e450"), Additives.find(tag))
        assertEquals("disodium diphosphate (E450)", Additives.find("en:e450i")?.name)
    }

    @Test fun `fatty acids named inside an emulsifier are not an additive of their own`() =
        assertEquals(
            listOf("mono- and diglycerides (E471)"),
            rate("flour, emulsifier (mono- and diglycerides of fatty acids)", tags = setOf("en:e471", "en:e570")).artificial.additives.map { it.name },
        )

    @Test fun `web code around the allergens hides no additive`() {
        for (plain in listOf("sugar, preservative (sulphur dioxide), salt", "whey powder (milk), modified milk protein, emulsifier (soya lecithin)", "salt, sodium metabisulphite, lactose")) {
            val marked = plain.replace(Regex("sulphur|milk|soya|metabisulphite|lactose")) { "<span class=\"allergen\">${it.value}</span>" }
            assertEquals(names(plain), names(marked))
            assertEquals(names(plain), names(marked.replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")))
            assertTrue(plain, names(plain).isNotEmpty())
        }
    }

    @Test fun `a tag does not bring back what the label says is not there`() {
        val drink = rate("water, sugar, citric acid. No artificial colouring and saccharin.", tags = setOf("en:e330", "en:e954"))
        assertEquals(listOf("citric acid (E330)"), drink.artificial.additives.map { it.name })
        val both = rate("sugar, saccharin. Contains no aspartame.", tags = setOf("en:e954", "en:e951"))
        assertEquals(listOf("saccharin (E954)"), both.artificial.additives.map { it.name })
    }

    // Wording on UK packs

    @Test fun `raising agents and phosphates are read as UK packs print them`() {
        assertEquals(listOf("diphosphates (E450)", "sodium carbonates (E500)"), names("wheat flour, raising agents: diphosphates, sodium carbonates"))
        assertEquals("helps it rise or controls acidity", Additives.fromIngredients("raising agent: sodium carbonates").single().purpose)
        assertEquals(listOf("triphosphates (E451)", "polyphosphates (E452)"), names("pork, stabilisers (triphosphates, polyphosphates)"))
        assertEquals(listOf("triphosphates (E451)"), names("sodium tripolyphosphate"))
        assertEquals(listOf("diphosphates (E450)"), names("tetrasodium diphosphate"))
        assertEquals(listOf("rosemary extract (E392)"), names("antioxidant (extracts of rosemary)"))
        assertEquals(listOf("ester gum (E445)"), names("glycerol esters of wood rosins"))
    }

    @Test fun `flavouring is found whatever the label puts after it`() {
        for (text in listOf("sugar, flavourings may contain nuts", "water, flavourings including caffeine", "sugar, flavouring colour: carotenes", "palm oil (flavouring)", "salt, Flavourings Allergy Advice"))
            assertTrue(text, "flavouring" in names(text))
        assertEquals(emptyList<String>(), names("No artificial colours, flavourings or preservatives"))
    }

    @Test fun `words that only look like an additive are left alone`() {
        assertEquals(emptyList<String>(), names("Acacia honeycomb in acacia honey"))
        assertEquals(listOf("silicon dioxide (E551)"), names("chilli powder, silicone dioxide (for anti-clumping)"))
        assertEquals(emptyList<String>(), names("iron (saccharated iron oxide)"))
    }

    @Test fun `caramel in cola is not called the plain kind because the data guessed so`() {
        assertEquals(listOf("caramel colour (E150)"), rate("carbonated water, caramel color", tags = setOf("en:e150a")).artificial.additives.map { it.name })
        assertEquals(listOf("caramel colour (E150d)"), rate("carbonated water, colour (caramel E150d)", tags = setOf("en:e150d")).artificial.additives.map { it.name })
        assertEquals(listOf("caramel colour (E150a)"), rate("water, colour: plain caramel", tags = setOf("en:e150a")).artificial.additives.map { it.name })
    }

    @Test fun `what isn't food isn't rated`() {
        val shampoo = "aqua, sodium laureth sulfate, cocamidopropyl betaine, parfum, sodium benzoate, tetrasodium EDTA"
        for (nova in listOf(null, 4)) for (text in listOf(shampoo, "paracetamol 1000 mg, sucrose, aspartame", "Aqua, glycerin, cetearyl alcohol")) {
            val rating = rate(text, nova = nova, tags = setOf("en:e211")).artificial
            assertEquals(text, ArtificialRating(null, false, emptyList(), "Not enough data to rate this"), rating)
        }
        assertEquals(ProcessingLevel.HIGHLY_PROCESSED, rate("Glace vanille: lait, sucre, sirop de glucose, parfum vanille", nova = 4).artificial.level)
    }

    @Test fun `EDTA has its number too`() {
        assertEquals(listOf("EDTA (E385)"), names("antioxidant: calcium disodium EDTA"))
        assertEquals("E980", Additives.find("en:e980")?.name)
    }

    @Test fun `a no with a colon after it leaves out the whole list`() =
        assertEquals(emptyList<String>(), names("rice flour. Contains no: soy, wheat, lactose, starch or artificial flavors."))

    // Level without a NOVA group

    @Test fun `ingredients that by definition make a food highly processed count when there is no group`() {
        val markers = listOf(
            "flavourings", "natural flavouring", "dextrose", "glucose syrup", "whey powder (milk)", "milk protein", "invert sugar",
            "soya lecithin", "xanthan gum", "guar gum", "carrageenan", "glycerol", "monosodium glutamate", "steviol glycosides",
            "emulsifier: something", "colour: beetroot red", "sweeteners (something)", "caffeine",
        )
        for (marker in markers) {
            val rating = rate("wheat flour, $marker, salt").artificial
            assertEquals(marker, ProcessingLevel.HIGHLY_PROCESSED, rating.level)
            assertTrue(marker, rating.estimated)
        }
    }

    @Test fun `those same ingredients do not overrule a published group`() {
        val rating = rate("milk, cream, stabiliser (guar gum), natural flavouring", nova = 3).artificial
        assertEquals(ProcessingLevel.PROCESSED, rating.level)
        assertFalse(rating.estimated)
    }

    @Test fun `things people cook with do not count`() {
        for (text in listOf(
            "strawberries, sugar, pectin, citric acid", "cream, sugar, gelatine", "flour, bicarbonate of soda, cream of tartar", "cabbage, salt, ascorbic acid",
            "wheat flour (with calcium carbonate, iron, niacin, thiamin), water, yeast, salt", "lactose free milk", "milk (62%), coffee (35%), sugar. Caffeine content 57mg/100ml", "leite meio gordo, sem lactose", "cheddar cheese. less than 0.01% lactose", "skimmed milk, lactose reduced milk, lactase enzyme", "tomatoes, cultured dextrose",
            "whole milk, stabiliser (sodium phosphates), vitamin D", "black olives, water, salt, stabiliser: ferrous gluconate", "acacia honeycomb in acacia honey", "miel d'acacia", "no emulsifiers, no sweeteners, oats",
            "full colour pack, oats", "decaffeinated tea", "coffee, caffeine free",
        )) assertNull(text, rate(text).artificial.level)
    }

    @Test fun `an energy drink listed as unprocessed is a data error`() =
        assertEquals(ProcessingLevel.HIGHLY_PROCESSED, rate("taurine", nova = 1).artificial.level)

    @Test fun `a synthetic preservative means it was processed`() {
        for (nova in 1..2) {
            val rating = rate("prunes, potassium sorbate", nova = nova).artificial
            assertEquals(ProcessingLevel.PROCESSED, rating.level)
            assertTrue(rating.estimated)
        }
        assertNull(rate("prunes, potassium sorbate").artificial.level)
    }

    @Test fun `a preservative in the packaging is listed and does not change the level`() {
        val wheat = rate("Whole grain wheat. BHT is added to the packaging material to preserve freshness.", nova = 1).artificial
        assertEquals(listOf("BHT (E321)"), wheat.additives.map { it.name })
        assertEquals(ProcessingLevel.NOT_PROCESSED, wheat.level)
    }
}
