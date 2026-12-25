package app.aisle.core.diet

import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.core.OcrLine
import app.aisle.core.diet.Allergen.*
import app.aisle.core.diet.Verdict.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Photos of packs as they are laid out and worded in Northern Ireland and the rest of the UK. */
class LabelTextUkTest {
    private fun line(text: String, x: Int, y: Int, width: Int = text.length * 10) = OcrLine(text, OcrBox(x, y, x + width, y + 20))
    private fun frame(vararg lines: OcrLine) = OcrFrame(1000, 1000, lines.toList())
    private fun column(vararg texts: String, x: Int = 50, y: Int = 100) = texts.mapIndexed { i, t -> line(t, x, y + i * 26) }.toTypedArray()
    private fun read(vararg texts: String) = LabelText.toFacts(frame(*column(*texts)))!!
    private fun verdict(allergen: Allergen, f: ProductFacts) = finding(allergen, f).verdict

    @Test fun `a whole back of pack`() {
        val f = read(
            "Chicken & Bacon Pasta Bake", "Ingredients", "Cooked Pasta (35%) (Water, Durum Wheat", "Semolina), Water, Chicken Breast (12%),", "Cheddar Cheese (Milk) (5%), Bacon (4%),",
            "Cornflour, Salt.", "Allergy advice: For allergens,", "including cereals containing gluten, see", "ingredients in bold.", "May also contain", "mustard and celery.",
            "Storage: Keep refrigerated below 5°C.", "Suitable for home freezing.", "Nutrition", "Typical values per 100g",
        )
        for (a in listOf(MILK, GLUTEN)) assertEquals("$a", CONFLICT, verdict(a, f))
        for (a in listOf(MUSTARD, CELERY)) assertEquals("$a", MAY_CONTAIN, verdict(a, f))
        for (a in listOf(EGGS, FISH, SOY)) assertEquals("$a", NOTHING_FOUND, verdict(a, f))
    }

    @Test fun `the line about bold ingredients is not the start of a list`() {
        for (last in listOf("ingredients in bold.", "INGREDIENTS IN BOLD.", "Ingredients in BOLD", "INGREDIENTS HIGHLIGHTED IN BOLD.", "ingredients shown in capitals.", "INGREDIENTS LISTED IN BOLD, SEE ABOVE.")) {
            val f = read("Ingredients: rice, sugar, salt.", "For allergens, including", "cereals containing gluten, see", last)
            assertTrue("$last -> ${f.ingredientsText}", f.ingredientsText!!.startsWith("rice, sugar, salt."))
            assertEquals(last, CONFLICT, verdict(MILK, read("Ingredients: rice, milk, salt.", "For allergens, see", last)))
            assertNull(last, LabelText.toFacts(frame(*column("For allergens, see", last, "Keep refrigerated, 0 to 5°C"))))
        }
        assertEquals(NOTHING_FOUND, verdict(GLUTEN, read("Ingredients: rice, sugar, salt.", "For allergens, including", "cereals containing gluten, see", "INGREDIENTS IN BOLD.")))
    }

    @Test fun `a heading that says how allergens are shown`() {
        for (heading in listOf("Ingredients (allergens in bold):", "INGREDIENTS (ALLERGENS IN BOLD):", "Ingredients, allergens in BOLD:", "Ingredients list:", "INGREDIENTS LIST")) {
            assertEquals(heading, "water, sugar, salt.", read(heading, "water, sugar, salt.").ingredientsText)
        }
        assertEquals("water, sugar, salt.", read("Ingredients (allergens in bold): water,", "sugar, salt.").ingredientsText)
    }

    @Test fun `every part of a meal with its own list is read`() {
        val f = read("Sauce ingredients: water, cream (milk),", "salt.", "Pasta ingredients: durum wheat semolina,", "egg.", "TOPPING INGREDIENTS: RAPESEED OIL,", "HAZELNUTS, SALT.")
        for (a in listOf(MILK, GLUTEN, EGGS, TREE_NUTS)) assertEquals("$a", CONFLICT, verdict(a, f))
        assertEquals(NOTHING_FOUND, verdict(FISH, f))
        val cut = read("Sauce ingredients: water, cream (milk),", "salt", "Pasta ingredients: durum wheat semolina,", "water.")
        assertEquals(UNKNOWN, verdict(FISH, cut))
    }

    @Test fun `lists in the languages of imported packs are kept apart from the English one`() {
        val f = read(
            "Składniki: cukier, olej palmowy, sól.", "Ingrediënten: suiker, palmolie, zout.", "Ingredients: sugar, palm oil, salt.", "Ingredienser: socker, palmolja, salt.",
            "Comhábhair: siúcra, ola pailme, salann.",
        )
        assertEquals("sugar, palm oil, salt.", f.ingredientsText)
    }

    @Test fun `text that follows the list on British packs is left out`() {
        val after = listOf(
            "Suitable for vegetarians and vegans.", "Suitable for home freezing.", "SUITABLE FOR VEGETARIANS", "Not suitable for home freezing.", "Keep refrigerated 0°C to 5°C.", "Storage", "Store in a cool, dry place.",
            "Packaged in a protective atmosphere.", "Packed in a protective atmosphere.", "Consume within 3 days of opening.", "Once opened, consume within 2 days.", "Eat within 2 days of opening.",
            "Cooking guidelines", "Cooking Instructions", "Oven cook: 200°C, Fan 180°C, Gas 6", "Microwave: 800W 3 mins", "To cook: remove film", "Cook from frozen.", "Defrost thoroughly before use.",
            "Produced in the UK using British pork.", "Made in the UK", "Made in Northern Ireland.", "Produce of Spain.", "Country of origin: Spain", "Use by: see front of pack.", "Best before: see lid.",
            "For best before, see lid.", "Average values per 100g", "Typical values", "Nutrition", "Freeze by date mark.", "Serves 2",
            "Safety warning: take care when removing the lid.", "Tesco Stores Ltd., Welwyn Garden City AL7 1GA.", "Recycle: Card widely recycled", "Drained weight: 240g", "Customer care: 0800 123 456",
            "Dietary advice: suitable for vegetarians.", "DIETARY INFORMATION", "Quality guarantee: if you are not satisfied, return it.",
        )
        val wrong = after.map { it to read("Ingredients: rice, sugar, salt.", it).ingredientsText }.filter { it.second != "rice, sugar, salt." }
        assertEquals(emptyList<Any>(), wrong)
        assertEquals(NOTHING_FOUND, verdict(MILK, read("Ingredients: rice, sugar, salt.", "Caution: this product may contain small bones.")))
    }

    @Test fun `the end of one list on the line where the next one starts`() {
        val f = read("Ingredients: water,", "cream (milk), salt. Filling ingredients: egg,", "sugar, salt.")
        assertEquals("water, cream (milk), salt.\n\negg, sugar, salt.", f.ingredientsText)
    }

    @Test fun `allergen statements away from the list are kept however they are worded and broken`() {
        fun statement(vararg lines: String) = read("Ingredients: rice, sugar, salt.", "Store in a cool, dry place.", *lines, "Produced in the UK.")
        for ((allergen, expected, lines) in listOf(
            Triple(MILK, CONFLICT, listOf("Allergy advice: Contains", "milk.")),
            Triple(MILK, CONFLICT, listOf("Contains", "milk.")),
            Triple(TREE_NUTS, MAY_CONTAIN, listOf("May also", "contain nuts.")),
            Triple(TREE_NUTS, MAY_CONTAIN, listOf("Not suitable", "for nut allergy sufferers.")),
            Triple(TREE_NUTS, MAY_CONTAIN, listOf("Unsuitable for people with a nut allergy.")),
            Triple(TREE_NUTS, MAY_CONTAIN, listOf("Produced in a factory which", "also handles nuts.")),
            Triple(TREE_NUTS, MAY_CONTAIN, listOf("Packed in a factory that handles nuts.")),
            Triple(TREE_NUTS, MAY_CONTAIN, listOf("Our bakery also uses nuts.")),
            Triple(TREE_NUTS, MAY_CONTAIN, listOf("Although every care is taken, this product", "may contain nuts.")),
            Triple(TREE_NUTS, MAY_CONTAIN, listOf("Nut warning: cannot guarantee nut free.")),
            Triple(TREE_NUTS, MAY_CONTAIN, listOf("We cannot guarantee that this", "product is nut free.")),
            Triple(GLUTEN, CONFLICT, listOf("Not suitable for coeliacs.")),
        )) {
            val f = statement(*lines.toTypedArray())
            assertEquals("$lines -> ${f.ingredientsText}", expected, verdict(allergen, f))
            assertEquals("$lines -> ${f.ingredientsText}", NOTHING_FOUND, verdict(FISH, f))
        }
    }

    @Test fun `a vegan mark on the line above does not cancel a warning`() {
        for (mark in listOf("VEGAN", "Dairy free")) {
            val f = read("Ingredients: rice, sugar, salt.", mark, "MAY CONTAIN MILK AND EGG.")
            assertEquals("${f.ingredientsText}", MAY_CONTAIN, verdict(MILK, f))
            assertEquals("${f.ingredientsText}", MAY_CONTAIN, verdict(EGGS, f))
        }
    }

    @Test fun `a line that was not read leaves the list open`() {
        fun lines(vararg texts: String?, step: Int = 42, height: Int = 30) = LabelText.toFacts(OcrFrame(1000, 1000,
            texts.mapIndexedNotNull { i, t -> t?.let { OcrLine(it, OcrBox(50, 100 + i * step, 50 + it.length * 14, 100 + i * step + height)) } }))!!
        val whole = arrayOf<String?>("Ingredients: Rice flour, sugar, palm oil,", "potato starch, dried onion", "cocoa powder, salt, flavouring.")
        assertEquals(NOTHING_FOUND, verdict(MILK, lines(*whole)))
        val short = lines(whole[0], null, whole[2])
        assertEquals(short.ingredientsText, "Part of the list may be missing", finding(MILK, short).evidence)
        val long = arrayOf<String?>("Ingredients", "Rice flour, sugar, palm oil,", "potato starch, dried onion,", "maize flour, tomato powder,", "garlic powder, paprika", "cocoa powder, salt, flavouring.",
            null, "May contain sesame, mustard,", "celery, lupin,", "soya and fish.")
        for ((step, height) in listOf(42 to 30, 34 to 30, 50 to 30, 26 to 20)) {
            assertEquals(NOTHING_FOUND, verdict(MILK, lines(*long, step = step, height = height)))
            for (missing in listOf(2, 3, 4, 8)) {
                val f = lines(*long.copyOf().also { it[missing] = null }, step = step, height = height)
                assertEquals("$missing at $step: ${f.ingredientsText}", UNKNOWN, verdict(MILK, f))
            }
        }
    }

    @Test fun `a first line lost under a heading of its own is noticed`() {
        fun lines(vararg texts: Pair<Int, String>) = LabelText.toFacts(OcrFrame(1000, 1000, texts.map { (y, t) -> OcrLine(t, OcrBox(50, y, 50 + t.length * 14, y + 30)) }))!!
        val rest = arrayOf("cocoa powder, potato starch, dried yeast,", "salt, flavouring.")
        fun from(y: Int) = lines(100 to "INGREDIENTS", *rest.mapIndexed { i, t -> y + i * 42 to t }.toTypedArray())
        for (y in listOf(142, 156, 170)) assertEquals("$y", NOTHING_FOUND, verdict(MILK, from(y)))
        for (y in listOf(184, 189)) assertEquals("$y", UNKNOWN, verdict(MILK, from(y)))
    }

    @Test fun `a gap after a full stop is a lost line when the text goes on in small letters`() {
        fun lines(vararg texts: Pair<Int, String>) = LabelText.toFacts(OcrFrame(1000, 1000, texts.map { (y, t) -> OcrLine(t, OcrBox(50, y, 50 + t.length * 14, y + 30)) }))!!
        val start = arrayOf(100 to "Ingredients: rice flour, sugar, palm oil,", 142 to "cocoa powder, salt, flavouring.")
        assertEquals(NOTHING_FOUND, verdict(MILK, lines(*start, 184 to "May contain soya, celery", 226 to "and sesame.")))
        assertEquals(UNKNOWN, verdict(MILK, lines(*start, 226 to "and sesame.")))
        assertEquals(NOTHING_FOUND, verdict(MILK, lines(*start, 226 to "Allergy advice: contains soya.")))
    }

    @Test fun `a warning that starts with the word warning is read`() {
        for (line in listOf("Warning: contains milk.", "WARNING CONTAINS MILK.", "Caution: contains milk.", "Allergy warning: contains milk.")) {
            for (pack in listOf(arrayOf(line), arrayOf("Store in a cool, dry place.", line))) assertEquals("${pack.toList()}", CONFLICT, verdict(MILK, read("Ingredients: rice, sugar, salt.", *pack)))
        }
        assertEquals(CONFLICT, verdict(MILK, read("Ingredients: rice, sugar,", "salt. Warning: contains milk.")))
        assertEquals(MAY_CONTAIN, verdict(MILK, read("Ingredients: rice, sugar, salt.", "Warning: may contain milk.")))
        assertEquals("rice, sugar, salt.", read("Ingredients: rice, sugar, salt.", "Warning: chicken may be hot.").ingredientsText)
    }

    @Test fun `a free from mark on the line below does not cancel a warning`() {
        for (mark in listOf("Gluten free", "GLUTEN FREE", "Wheat & gluten free")) {
            val f = read("Ingredients: rice, sugar, salt.", "May contain nuts and milk", mark)
            assertEquals("${f.ingredientsText}", MAY_CONTAIN, verdict(MILK, f))
            assertEquals("${f.ingredientsText}", MAY_CONTAIN, verdict(TREE_NUTS, f))
        }
    }

    @Test fun `a vegetarian mark anywhere on the pack settles where an emulsifier comes from`() {
        fun check(vararg lines: String) = read("Ingredients: rice, palm oil,", "emulsifier (E471), salt.", *lines)
        assertEquals(MAY_CONTAIN, finding(Diet.VEGETARIAN, check()).verdict)
        assertEquals(MAY_CONTAIN, finding(Diet.VEGETARIAN, check("Not suitable for", "vegetarians.")).verdict.coerceAtMost(MAY_CONTAIN))
        for (mark in listOf(listOf("Suitable for vegetarians"), listOf("SUITABLE FOR", "VEGANS"), listOf("Suitable for coeliacs and vegetarians."))) {
            for (diet in Diet.entries) assertEquals("$mark", NOTHING_FOUND, finding(diet, check(*mark.toTypedArray())).verdict)
        }
        assertEquals(MAY_CONTAIN, finding(Diet.VEGETARIAN, check("Suitable for home freezing", "Vegetarian recipes at our website")).verdict)
    }

    @Test fun `extra space before an allergy statement is not a missing line`() {
        fun lines(vararg texts: Pair<Int, String>) = LabelText.toFacts(OcrFrame(1000, 1000, texts.map { (y, t) -> OcrLine(t, OcrBox(50, y, 50 + t.length * 14, y + 30)) }))!!
        val f = lines(100 to "Ingredients: rice flour, sugar, palm oil,", 142 to "cocoa powder, potato starch, dried yeast,", 184 to "salt, flavouring", 252 to "Allergy advice: contains soya.")
        assertEquals(f.ingredientsText, NOTHING_FOUND, verdict(MILK, f))
        val cut = lines(100 to "Ingredients: rice flour, sugar, palm oil,", 142 to "cocoa powder, potato starch,", 184 to "salt, dried", 268 to "flavouring, vinegar.")
        assertEquals(cut.ingredientsText, UNKNOWN, verdict(MILK, cut))
    }

    @Test fun `a line missing from a warning away from the list is noticed`() {
        fun warning(vararg texts: Pair<Int, String>) = LabelText.toFacts(OcrFrame(1000, 1000,
            (listOf(100 to "Ingredients: rice flour, sugar, salt.", 142 to "Store in a cool, dry place.") + texts).map { (y, t) -> OcrLine(t, OcrBox(50, y, 50 + t.length * 14, y + 30)) }))!!
        val whole = warning(400 to "May contain sesame, mustard,", 442 to "celery and", 484 to "soya.")
        assertEquals(whole.ingredientsText, NOTHING_FOUND, verdict(MILK, whole))
        val cut = warning(400 to "May contain sesame, mustard,", 484 to "soya.")
        assertEquals(cut.ingredientsText, UNKNOWN, verdict(MILK, cut))
    }

    @Test fun `a tilted list with a short last line has no line missing`() {
        val texts = listOf("Ingredients: rice flour, sugar, palm oil, potato starch,", "dried onion, maize flour, tomato powder, garlic powder,", "cocoa powder, salt, dried yeast, sunflower oil, vinegar,", "paprika.")
        for (rise in listOf(-0.07, 0.07)) {
            val f = LabelText.toFacts(OcrFrame(1000, 1000, texts.mapIndexed { i, t ->
                val width = t.length * 14
                val top = 200 + i * 42 + minOf(0, (width * rise).toInt())
                OcrLine(t, OcrBox(50, top, 50 + width, top + 30 + kotlin.math.abs(width * rise).toInt()))
            }))!!
            assertEquals("$rise ${f.ingredientsText}", NOTHING_FOUND, verdict(MILK, f))
        }
    }

    @Test fun `two columns with misread letters`() {
        val f = LabelText.toFacts(frame(
            *column("lngredients: Whea1 Flour, Sugar,", "Palm 0il, Skirnmed Mllk Powder,", "Ha2elnuts, Rice 5tarch, Salt.", x = 40),
            *column("Nutrltion", "Typical values per 100g", "Milk 125ml", x = 560),
        ))!!
        for (a in listOf(GLUTEN, MILK, TREE_NUTS)) assertTrue("$a ${f.ingredientsText}", verdict(a, f) >= MAY_CONTAIN)
        assertTrue(f.ingredientsText!!, "125" !in f.ingredientsText!! && "Typical" !in f.ingredientsText!!)
    }

    @Test fun `a list cut off by the bottom of the photo is not complete`() {
        val f = LabelText.toFacts(OcrFrame(1000, 180, column("Ingredients: rice,", "sugar, salt,", "natural flavouring").toList()))!!
        assertEquals(UNKNOWN, verdict(MILK, f))
        assertEquals("Part of the list may be missing", finding(MILK, f).evidence)
    }
}
