package app.aisle.ui.check

import app.aisle.core.diet.Allergen
import app.aisle.core.diet.Diet
import app.aisle.core.diet.DietChecker
import app.aisle.core.diet.DietProfile
import app.aisle.core.diet.FactsSource
import app.aisle.core.diet.ProductFacts
import app.aisle.core.diet.Verdict
import app.aisle.core.quality.ProductRater
import app.aisle.ui.settings.ukName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import kotlin.random.Random

class CheckWordsTest {
    private val biscuits = ProductFacts(
        "5000168198491", "Biscuits", ingredientsText = "_Wheat_ flour, sugar, palm oil, skimmed _milk_ powder, salt. May contain _nuts_.",
        ingredientsLanguage = "en",
    )

    private fun report(facts: ProductFacts, vararg allergens: Allergen, diets: Set<Diet> = emptySet(), avoid: Set<String> = emptySet()) =
        DietChecker.check(DietProfile(allergens.toSet(), diets, avoid), facts)

    private fun words(facts: ProductFacts, vararg allergens: Allergen, diets: Set<Diet> = emptySet(), avoid: Set<String> = emptySet()) =
        report(facts, *allergens, diets = diets, avoid = avoid).inWords()

    @Test
    fun `the worst finding is the headline with the matching text quoted, and every other one is listed`() {
        val words = words(biscuits, Allergen.TREE_NUTS, Allergen.EGGS, Allergen.MILK, Allergen.FISH, diets = setOf(Diet.VEGAN), avoid = setOf("palm oil"))
        assertEquals(Verdict.CONFLICT, words.verdict)
        assertEquals("Contains milk", words.headline)
        assertEquals("“skimmed milk powder” in the ingredients", words.detail)
        assertEquals(
            listOf("Not vegan", "Contains palm oil", "May contain nuts", "Nothing found about eggs or fish"),
            words.others.map { it.headline },
        )
    }

    @Test
    fun `an allergen from the data says where it stands`() {
        val words = words(biscuits.copy(allergenTags = setOf("en:soybeans"), tracesTags = setOf("en:eggs")), Allergen.SOY, Allergen.EGGS)
        assertEquals("Contains soya" to "Soybeans listed as an allergen", words.headline to words.detail)
        assertEquals("May contain eggs" to "Traces of eggs listed", words.others.single().let { it.headline to it.detail })
    }

    @Test
    fun `without an ingredients list it says what is missing and what could not be checked, once`() {
        val words = words(biscuits.copy(ingredientsText = null), Allergen.MILK, Allergen.EGGS, diets = setOf(Diet.VEGAN))
        assertEquals("Can’t tell", words.headline)
        assertEquals("No ingredients list, so Aisle can’t check for milk, eggs or anything not vegan.", words.detail)
        assertEquals(emptyList<DietLine>(), words.others)
    }

    @Test
    fun `a trace found where the ingredients are missing still says what is not known`() {
        val words = words(biscuits.copy(ingredientsText = null, tracesTags = setOf("en:milk")), Allergen.MILK, Allergen.EGGS)
        assertEquals("May contain milk", words.headline)
        assertEquals(listOf(DietLine(Verdict.UNKNOWN, "Can’t tell about eggs", "No ingredients list.")), words.others)
    }

    @Test
    fun `finding nothing says what was looked for and never that it is fine`() {
        val words = words(biscuits, Allergen.FISH, Allergen.SESAME, diets = setOf(Diet.VEGETARIAN))
        assertEquals("Nothing found, check the label", words.headline)
        assertEquals("Aisle looked for fish, sesame and anything not vegetarian.", words.detail)
    }

    @Test
    fun `nothing found about nuts does not sound as if peanuts were looked for too`() {
        val rice = ProductFacts("1", "Rice cakes", ingredientsText = "Rice, sunflower oil, salt.", ingredientsLanguage = "en")
        assertEquals("Aisle looked for nuts (not peanuts) and fish.", words(rice, Allergen.TREE_NUTS, Allergen.FISH).detail)
        assertEquals("Aisle looked for peanuts, nuts and fish.", words(rice, Allergen.TREE_NUTS, Allergen.PEANUTS, Allergen.FISH).detail)
        val peanuts = words(rice.copy(ingredientsText = "Rice, peanuts, salt."), Allergen.TREE_NUTS, Allergen.PEANUTS)
        assertEquals(listOf("Contains peanuts", "Nothing found about nuts (not peanuts)"), listOf(peanuts.headline) + peanuts.others.map { it.headline })
    }

    @Test
    fun `results call each allergen what the setting calls it`() {
        for (allergen in Allergen.entries - Allergen.GLUTEN) assertEquals(allergen.ukName.lowercase(), allergen.label)
    }

    @Test
    fun `a letter misread on a photo is shown as it was read`() {
        val words = words(ProductFacts(null, "", ingredientsText = "Wheat flour, sugar, skimmed mi1k powder, salt.", source = FactsSource.LABEL_PHOTO), Allergen.MILK)
        assertTrue(words.toString(), words.headline == "May contain milk" || words.headline == "Contains milk")
        assertTrue(words.detail, words.detail.endsWith("in the ingredients") && "mi1k" in words.detail)
        assertFalse(words.detail, "“\"" in words.detail)
    }

    @Test
    fun `a row names everything that was found, allergens before diets`() {
        assertEquals(
            "Contains milk and gluten. May contain nuts. Not vegan",
            report(biscuits, Allergen.MILK, Allergen.GLUTEN, Allergen.TREE_NUTS, diets = setOf(Diet.VEGAN)).inShort(),
        )
        assertEquals("May contain nuts", report(biscuits, Allergen.TREE_NUTS, Allergen.EGGS).inShort())
        assertEquals("Can’t tell", report(biscuits.copy(ingredientsText = ""), Allergen.EGGS).inShort())
        assertEquals("Nothing found, check the label", report(biscuits, Allergen.EGGS).inShort())
        val bar = biscuits.copy(ingredientsText = "Oats, honey, skimmed _milk_ powder. May contain _nuts_.")
        assertEquals("May contain nuts. Not vegan", report(bar, Allergen.TREE_NUTS, diets = setOf(Diet.VEGAN)).inShort())
    }

    @Test
    fun `a row says what could not be checked beside what was found`() {
        val trace = biscuits.copy(ingredientsText = null, tracesTags = setOf("en:milk"))
        assertEquals("May contain milk. Can’t tell about nuts", report(trace, Allergen.MILK, Allergen.TREE_NUTS).inShort())
        assertEquals(
            "May contain milk. Can’t tell about eggs or anything not vegetarian",
            report(trace, Allergen.MILK, Allergen.EGGS, diets = setOf(Diet.VEGETARIAN)).inShort(),
        )
        assertEquals(
            "May contain milk. Can’t tell about 4 others",
            report(trace, Allergen.MILK, Allergen.EGGS, Allergen.FISH, Allergen.SOY, Allergen.SESAME).inShort(),
        )
    }

    @Test
    fun `whatever the diet and the data, a row leaves out nothing that its page warns about`() {
        val texts = listOf(
            null, "", "Oats, sugar, salt.", "Peanuts, sugar, salt.", "Oats, honey, skimmed milk powder. May contain nuts.", "Wheat flour, sugar, skimm",
            "Sugar, palm oil, almonds. May contain peanuts.", "Rice, salt. May contain other allergens.", "Wheat flour, emulsifier (E471), egg white, salt.",
        )
        val tags = listOf("en:milk", "en:nuts", "en:peanuts", "en:gluten", "nl:melk")
        val random = Random(20)
        fun <T> some(all: List<T>, chance: Double) = all.filter { random.nextDouble() < chance }.toSet()
        repeat(5_000) {
            val facts = ProductFacts(
                "1", listOf("Bar", "Peanut bar", "Mixed nuts").random(random), ingredientsText = texts.random(random), ingredientsLanguage = "en",
                allergenTags = some(tags, 0.1), tracesTags = some(tags, 0.1), analysisTags = some(listOf("en:vegan", "en:maybe-vegan", "en:non-vegetarian"), 0.1),
                source = FactsSource.entries.random(random),
            )
            val report = DietChecker.check(DietProfile(some(Allergen.entries, random.nextDouble()) + Allergen.TREE_NUTS, some(Diet.entries, 0.3), some(listOf("palm oil", "peanuts"), 0.2)), facts)
            val row = report.inShort()
            val page = report.inWords()
            val case = "$row, for $page"
            assertEquals(case, page.verdict == Verdict.NOTHING_FOUND, NOTHING_FOUND in row)
            assertEquals(case, page.verdict == Verdict.UNKNOWN || page.others.any { it.verdict == Verdict.UNKNOWN }, CANNOT_TELL in row)
            for (finding in report.findings) if (finding.verdict >= Verdict.MAY_CONTAIN) assertTrue(case, finding.concern.label in row)
            if ("nuts (not peanuts)" in page.toString() && page.verdict != Verdict.UNKNOWN) assertTrue(case, "peanuts" in row)
        }
    }

    @Test
    fun `a row that finds something else still says that it did not look for peanuts`() {
        val bar = ProductFacts("1", "Peanut bar", ingredientsText = "Peanuts, sugar, salt. May contain milk.", ingredientsLanguage = "en")
        assertEquals("May contain milk. Not checked for peanuts", report(bar, Allergen.TREE_NUTS, Allergen.MILK).inShort())
        assertEquals("Contains peanuts. May contain milk", report(bar, Allergen.TREE_NUTS, Allergen.PEANUTS, Allergen.MILK).inShort())
        assertEquals("Contains nuts. May contain milk", report(bar.copy(ingredientsText = "Almonds, salt. May contain milk."), Allergen.TREE_NUTS, Allergen.MILK).inShort())
        assertEquals("Can’t tell", report(bar.copy(ingredientsText = null), Allergen.TREE_NUTS, Allergen.MILK).inShort())
    }

    @Test
    fun `peanuts as a word to avoid were looked for`() {
        val rice = ProductFacts("1", "Rice cakes", ingredientsText = "Rice, sunflower oil, salt.", ingredientsLanguage = "en")
        for (word in listOf("peanuts", " Peanut")) {
            assertEquals("Nothing found, check the label", report(rice, Allergen.TREE_NUTS, avoid = setOf(word)).inShort())
            assertEquals("Aisle looked for nuts and ${word.trim()}.", words(rice, Allergen.TREE_NUTS, avoid = setOf(word)).detail)
        }
        assertEquals("Nothing found, check the label. Not checked for peanuts", report(rice, Allergen.TREE_NUTS, avoid = setOf("peanut butter")).inShort())
    }

    @Test
    fun `a row that finds no nuts says that it did not look for peanuts`() {
        val bar = ProductFacts("1", "Peanut bar", ingredientsText = "Peanuts, sugar, salt.", ingredientsLanguage = "en")
        assertEquals("Nothing found, check the label. Not checked for peanuts", report(bar, Allergen.TREE_NUTS).inShort())
        assertEquals("Contains peanuts", report(bar, Allergen.TREE_NUTS, Allergen.PEANUTS).inShort())
        assertEquals("Nothing found, check the label", report(bar.copy(name = "Rice cakes", ingredientsText = "Rice, sunflower oil, salt."), Allergen.TREE_NUTS, Allergen.PEANUTS).inShort())
    }

    @Test
    fun `ratings are given in words`() {
        val rating = ProductRater.rate(ProductFacts("1", "Cola", ingredientsText = "Water, sugar, colour (Allura Red).", nutriScore = 'd', novaGroup = 4))
        assertEquals("D, poor", rating.health.inWords)
        assertEquals("Highly processed", rating.artificial.inWords)
        assertEquals("1 artificial additive", rating.artificial.count)
        val unknown = ProductRater.rate(ProductFacts("1", "Thing"))
        assertEquals("Can’t rate" to "Can’t rate", unknown.health.inWords to unknown.artificial.inWords)
        assertNull(unknown.artificial.count)
    }

    @Test
    fun `the source says how old the data is`() {
        val now = Instant.parse("2027-03-20T12:00:00Z").toEpochMilli()
        fun source(date: String, facts: ProductFacts = biscuits) = sourceOf(facts, Instant.parse("${date}T09:00:00Z").toEpochMilli(), now, ZoneOffset.UTC)
        assertEquals("Product data from Open Food Facts, as it was on 25 December 2026, 2 months ago. It has gaps, and recipes change.", source("2026-12-25"))
        assertTrue(source("2027-03-20").contains("20 March 2027, today."))
        assertTrue(source("2027-03-19").contains(", yesterday."))
        assertTrue(source("2027-03-10").contains(", 10 days ago."))
        assertTrue(source("2027-02-20").contains(", 4 weeks ago."))
        assertTrue(source("2020-03-20").contains(", 7 years ago."))
        // A phone with the wrong date.
        assertTrue(source("2027-04-01").contains("as it was on 1 April 2027. It has"))
        val label = ProductFacts(null, "", ingredientsText = "Pork.", source = FactsSource.LABEL_PHOTO)
        assertEquals("Read from the photo you took on 20 March 2027, today. The photo itself was not kept.", source("2027-03-20", label))
        assertTrue(source("2026-12-25", label.copy(nutriScore = 'c')).startsWith("The ingredients were read from your photo. The rest is from Open Food Facts"))
    }

    @Test
    fun `allergens marked in the data are set apart without the marks`() {
        val (text, stressed) = ingredientsWithStress("_Wheat_ flour, skimmed _MILK_ powder, a_b")
        assertEquals("Wheat flour, skimmed MILK powder, a_b", text)
        assertEquals(listOf("Wheat", "MILK"), stressed.map(text::substring))
    }

    @Test
    fun `a mark that touches the next word leaves a space`() {
        val (text, stressed) = ingredientsWithStress("skim _milk_ powder, _SOYA_lecithin, whole_egg_powder, (_nuts_), _wheat_.")
        assertEquals("skim milk powder, SOYA lecithin, whole egg powder, (nuts), wheat.", text)
        assertEquals(listOf("milk", "SOYA", "egg", "nuts", "wheat"), stressed.map(text::substring))
    }

    @Test
    fun `web code in the data is never shown`() {
        val (text, stressed) = ingredientsWithStress(
            "Fortified <span class=\"allergen\">WHEAT</span> </span>Flour, sugar (&lt;1%), &quot;<span class=\"allergen\">milk</span>&quot; powder<br/>May contain <span class=\"allergen\">nuts</span>.",
        )
        assertEquals("Fortified WHEAT Flour, sugar (<1%), \"milk\" powder May contain nuts.", text)
        assertEquals(listOf("WHEAT", "milk", "nuts"), stressed.map(text::substring))
        assertEquals("Peanuts & dark chocolate" to "M&S", ProductFacts("1", "Peanuts &amp; dark chocolate", "M&amp;S").let { it.title to it.brandAndSize })
    }

    @Test
    fun `products the data has no name for still get a title`() {
        assertEquals("Label without a name", ProductFacts(null, "", source = FactsSource.LABEL_PHOTO).title)
        assertEquals("Oatly" to "", ProductFacts("1", " ", brand = "Oatly").let { it.title to it.brandAndSize })
        assertEquals("Product without a name", ProductFacts("1", "").title)
        assertEquals("McVitie’s, 400 g", ProductFacts("1", "Biscuits", "McVitie’s", " 400 g").brandAndSize)
    }

    @Test
    fun `a typed barcode with a wrong digit is told apart from one that is too short`() {
        assertNull(problemWithBarcode("5000168198491"))
        assertNull(problemWithBarcode("96385074"))
        assertEquals("One of the digits must be wrong. Compare them with the packet.", problemWithBarcode("5000168198492"))
        assertEquals("A barcode has 8, 12 or 13 digits. This one has 11.", problemWithBarcode("50001681984"))
    }
}
