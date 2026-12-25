package app.aisle.core.diet

import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.core.OcrLine
import app.aisle.core.diet.Allergen.*
import app.aisle.core.diet.Verdict.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LabelTextTest {
    private fun line(text: String, x: Int, y: Int, width: Int = text.length * 10) = OcrLine(text, OcrBox(x, y, x + width, y + 20))
    private fun frame(vararg lines: OcrLine) = OcrFrame(1000, 1000, lines.toList())
    private fun column(vararg texts: String, x: Int = 50, y: Int = 100) = texts.mapIndexed { i, t -> line(t, x, y + i * 26) }.toTypedArray()

    @Test fun `reads the list from the heading to the nutrition table`() {
        val f = LabelText.toFacts(frame(*column(
            "CHOCO CRUNCH", "NET WT 12 OZ", "INGREDIENTS: SUGAR, WHEAT", "FLOUR, PALM OIL, SALT.", "NUTRITION FACTS", "Calories 120",
        )))!!
        assertEquals("SUGAR, WHEAT FLOUR, PALM OIL, SALT.", f.ingredientsText)
        assertEquals(FactsSource.LABEL_PHOTO, f.source)
        assertNull(f.barcode)
        assertEquals("WHEAT FLOUR", f.ingredientsText!!.substring(7, 18))
        assertEquals(CONFLICT, finding(GLUTEN, f).verdict)
        assertEquals(NOTHING_FOUND, finding(MILK, f).verdict)
    }

    @Test fun `no heading means no facts`() {
        assertNull(LabelText.toFacts(frame(*column("SUGAR, SALT", "NUTRITION FACTS"))))
        assertNull(LabelText.toFacts(frame()))
        assertNull(LabelText.toFacts(frame(*column("Made with natural ingredients", "you can trust"))))
        assertNull(LabelText.toFacts(frame(*column("INGREDIENTS:"))))
    }

    @Test fun `lines arriving out of order are put in reading order`() {
        val lines = column("Ingredients: sugar,", "cocoa butter, skimmed", "milk powder, salt.")
        assertEquals("sugar, cocoa butter, skimmed milk powder, salt.", LabelText.toFacts(frame(lines[2], lines[0], lines[1]))!!.ingredientsText)
    }

    @Test fun `a slightly tilted photo keeps its lines together`() {
        val f = LabelText.toFacts(frame(
            line("Ingredients: sugar,", 50, 100), line("palm oil,", 260, 106),
            line("milk powder,", 50, 126), line("salt.", 260, 132),
        ))!!
        assertEquals("sugar, palm oil, milk powder, salt.", f.ingredientsText)
    }

    @Test fun `a neighbouring column is not mixed in`() {
        val f = LabelText.toFacts(frame(
            *column("INGREDIENTS: OATS,", "SUGAR, HONEY,", "SALT.", x = 50),
            *column("NUTRITION FACTS", "Calories 120", "Milk 0%", x = 500),
        ))!!
        assertEquals("OATS, SUGAR, HONEY, SALT.", f.ingredientsText)
    }

    @Test fun `a list that continues in the next column is followed`() {
        val f = LabelText.toFacts(frame(
            line("CHOCO CRUNCH CEREAL WITH REAL COCOA AND WHOLE GRAIN OATS FOR EVERY DAY", 50, 60, 850),
            *column("INGREDIENTS: OATS,", "SUGAR, HONEY,", x = 50),
            *column("WHEY POWDER,", "SALT.", x = 500),
        ))!!
        assertEquals("OATS, SUGAR, HONEY, WHEY POWDER, SALT.", f.ingredientsText)
    }

    @Test fun `text far below a finished list is left out`() {
        val f = LabelText.toFacts(frame(
            *column("Ingredients: rice,", "water, salt."), line("Try our almond biscuits too", 50, 500),
        ))!!
        assertEquals("rice, water, salt.", f.ingredientsText)
    }

    @Test fun `words split over two lines are joined`() {
        fun read(first: String, second: String) = LabelText.toFacts(frame(*column("Ingredients: $first", second)))!!.ingredientsText
        assertEquals("sugar, hydrogenated oil.", read("sugar, hydro-", "genated oil."))
        assertEquals("salt, peanut oil.", read("salt, pea-", "nut oil."))
        assertEquals("salt, coconut milk.", read("salt, coco-", "nut milk."))
        assertEquals("salt, gluten-free oats.", read("salt, gluten-", "free oats."))
        assertEquals("salt, buckwheat.", read("salt, buck-", "wheat."))
    }

    @Test fun `allergen statements are kept wherever they are`() {
        val f = LabelText.toFacts(frame(
            line("CONTAINS: MILK.", 50, 40),
            *column("INGREDIENTS: SUGAR,", "COCOA, SALT.", "DISTRIBUTED BY ACME FOODS", "May contain peanuts", "and tree nuts.", "Store in a dry place"),
        ))!!
        assertEquals(CONFLICT, finding(MILK, f).verdict)
        assertEquals(MAY_CONTAIN, finding(PEANUTS, f).verdict)
        assertEquals(MAY_CONTAIN, finding(TREE_NUTS, f).verdict)
        assertEquals(NOTHING_FOUND, finding(EGGS, f).verdict)
        assertFalse(f.ingredientsText!!, "ACME" in f.ingredientsText!! || "Store" in f.ingredientsText!!)
    }

    @Test fun `a full stop in a separate statement does not make a cut off list complete`() {
        val f = LabelText.toFacts(frame(
            line("CONTAINS: MILK.", 50, 40),
            *column("INGREDIENTS: SUGAR,", "COCOA, SALT", "DISTRIBUTED BY ACME FOODS"),
        ))!!
        assertEquals(UNKNOWN, finding(EGGS, f).verdict)
        assertEquals("Part of the list may be missing", finding(EGGS, f).evidence)
    }

    @Test fun `a list running off the edge of the photo is not complete`() {
        val f = LabelText.toFacts(frame(
            line("Ingredients: sugar, palm oil, coc", 600, 100, 400),
            line("powder, salt, natural flavo", 600, 126, 400),
            line("water, vanilla.", 600, 152, 200),
        ))!!
        assertEquals(UNKNOWN, finding(EGGS, f).verdict)
    }

    @Test fun `servings and other uses of contains are not allergen statements`() {
        val f = LabelText.toFacts(frame(*column("Contains 6 servings", "Ingredients: rice, salt.", "Best before end: see lid")))!!
        assertEquals("rice, salt.", f.ingredientsText)
    }

    @Test fun `headings in other languages and with a misread letter`() {
        assertEquals("sucre, lait.", LabelText.toFacts(frame(*column("Ingrédients : sucre, lait.")))!!.ingredientsText)
        assertEquals("Zucker, Salz.", LabelText.toFacts(frame(*column("Zutaten: Zucker, Salz.")))!!.ingredientsText)
        assertEquals("azúcar, sal.", LabelText.toFacts(frame(*column("Ingredientes: azúcar, sal.")))!!.ingredientsText)
        assertEquals("sugar, salt.", LabelText.toFacts(frame(*column("lNGREDlENTS: sugar, salt.")))!!.ingredientsText)
        assertEquals("sugar, salt.", LabelText.toFacts(frame(*column("INGREDIENTS", "sugar, salt.")))!!.ingredientsText)
    }

    @Test fun `a heading whose colon was not read still counts when a list follows it`() {
        assertEquals("sugar, salt.", LabelText.toFacts(frame(*column("Ingredients sugar, salt.")))!!.ingredientsText)
        assertNull(LabelText.toFacts(frame(*column("Ingredients, picked by hand"))))
    }

    @Test fun `advertising that says contains is not an allergen statement`() {
        val f = LabelText.toFacts(frame(*column("CONTAINS REAL FRUIT", "Ingredients: rice, salt.", "Nutrition facts", "Contains milk.")))!!
        assertEquals("rice, salt.\n\nContains milk.", f.ingredientsText)
    }

    @Test fun `an unfinished statement leaves the rest open`() {
        val f = LabelText.toFacts(frame(*column("Ingredients: rice, salt.", "CONTAINS: SOY")))!!
        assertEquals(CONFLICT, finding(SOY, f).verdict)
        assertEquals(UNKNOWN, finding(MILK, f).verdict)
    }

    @Test fun `an allergen statement after other text on the same line is kept`() {
        val f = LabelText.toFacts(frame(*column("INGREDIENTS: RICE,", "SALT. DISTRIBUTED BY ACME. CONTAINS MILK.")))!!
        assertEquals("RICE, SALT.\n\nCONTAINS MILK.", f.ingredientsText)
        assertEquals(CONFLICT, finding(MILK, f).verdict)
    }

    @Test fun `a statement in the other language's list is kept`() {
        val f = LabelText.toFacts(frame(*column(
            "Ingrédients : sucre, sel.", "Peut contenir des arachides.", "Ingredients: sugar, salt.",
        )))!!
        assertEquals(MAY_CONTAIN, finding(PEANUTS, f).verdict)
        assertEquals(NOTHING_FOUND, finding(MILK, f).verdict)
    }

    @Test fun `unrelated text further away does not finish a cut off list`() {
        val below = LabelText.toFacts(frame(*column("Ingredients: rice,", "sugar, salt"), line("Enjoy it every day.", 50, 500)))!!
        assertEquals("rice, sugar, salt", below.ingredientsText)
        assertEquals(UNKNOWN, finding(MILK, below).verdict)
        val beside = LabelText.toFacts(frame(
            *column("Ingredients: rice,", "sugar, salt", x = 50), *column("Enjoy it", "every day.", x = 500),
        ))!!
        assertEquals("rice, sugar, salt", beside.ingredientsText)
    }

    @Test fun `on a bilingual pack the English list is used`() {
        val f = LabelText.toFacts(frame(*column(
            "Ingrédients : sucre, huile de palme, sel.", "Ingredients: sugar, palm oil, salt.",
        )))!!
        assertEquals("sugar, palm oil, salt.", f.ingredientsText)
        assertNotNull(f)
        assertEquals(NOTHING_FOUND, finding(MILK, f).verdict)
        assertTrue(finding(EGGS, f).evidence.isEmpty())
    }

    @Test fun `stop text on the same line ends the list`() {
        val f = LabelText.toFacts(frame(*column("INGREDIENTS: RICE, SALT. DISTRIBUTED BY: MILK FARMS INC")))!!
        assertEquals("RICE, SALT.", f.ingredientsText)
    }
}
