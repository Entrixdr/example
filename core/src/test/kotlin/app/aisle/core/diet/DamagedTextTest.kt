package app.aisle.core.diet

import app.aisle.core.diet.Allergen.*
import app.aisle.core.diet.Verdict.*
import org.junit.Assert.assertEquals
import org.junit.Test

/** Texts that are not an ordinary, complete, plain-lettered list. */
class DamagedTextTest {
    private fun assertUnknown(allergen: Allergen, vararg texts: String) {
        val wrong = texts.map { it to finding(allergen, facts(it)) }.filter { it.second.verdict != UNKNOWN }
        assertEquals(emptyList<String>(), wrong.map { "${it.first} -> ${it.second.verdict} (${it.second.evidence})" })
    }

    // Lettering

    @Test fun `bold letters from another part of Unicode are read`() {
        val dough = facts("𝐖𝐡𝐞𝐚𝐭 𝐅𝐥𝐨𝐮𝐫 (𝐖𝐡𝐞𝐚𝐭 𝐅𝐥𝐨𝐮𝐫, Calcium Carbonate), Water, Yogurt Powder (𝐌𝐢𝐥𝐤), 𝐒𝐨𝐲𝐚 Flour, Salt")
        for (a in listOf(GLUTEN, MILK, SOY)) assertEquals("$a", CONFLICT, finding(a, dough).verdict)
        assertEquals("Wheat Flour", finding(GLUTEN, dough).evidence)
        assertEquals(NOTHING_FOUND, finding(EGGS, dough).verdict)
    }

    @Test fun `full-width letters, ligatures and invisible characters are read`() {
        assertEach(MILK, CONFLICT, "ｍｉｌｋ", "mi\u200Blk", "mi\u00ADlk", "but\u2060ter")
        assertEach(FISH, CONFLICT, "\uFB01sh oil")
        assertEach(TREE_NUTS, NOTHING_FOUND, "sun\uFB02ower oil")
    }

    @Test fun `footnote marks and numbers stuck to a word do not hide it`() {
        assertEach(EGGS, CONFLICT, "eggs¹", "egg²", "egg*", "eggs†", "egg20%", "12egg", "EGG①", "eggⓇ")
        assertEach(MILK, CONFLICT, "cream¹", "cream25%", "cream™")
    }

    @Test fun `letters borrowed from another alphabet are read as the ones they look like`() {
        assertEach(MILK, CONFLICT, "\u041Cilk", "\u0441ream", "butt\u0435r")
        assertEach(EGGS, CONFLICT, "\u0435gg")
    }

    @Test fun `a word that could not be read prevents nothing found`() {
        assertUnknown(MILK,
            "Water, sugar, \u039D\u0399\u039C\u039B \u03A0\u039F\u03A8\u0394\u0395\u03A3, salt", "Water, sugar, m\uFFFDlk powder, salt", "Water, sugar, s?t, salt",
            "Water, sugar, молоко, salt, rapeseed oil, sunflower oil, vinegar, onion powder, garlic powder, cinnamon")
        assertEach(MILK, NOTHING_FOUND, "\u03B2-carotene", "vitamin B12 (5 \u03BCg)")
    }

    // Not a list

    @Test fun `claims, instructions and nutrition tables are not an ingredients list`() = assertUnknown(MILK,
        "For allergens, see ingredients in bold.",
        "For allergens, including cereals containing gluten, see ingredients in bold.",
        "Allergy advice: see back of pack.",
        "Gluten free. Suitable for vegans.",
        "No artificial colours, flavours or preservatives.",
        "Suitable for vegetarians and vegans",
        "Keep refrigerated. Once opened, consume within 3 days.",
        "Store in a cool, dry place away from direct sunlight.",
        "Energy 2252kJ/539kcal, Fat 30.9g, of which saturates 10.6g, Carbohydrate 57.5g, of which sugars 56.3g, Protein 6.3g, Salt 0.107g",
        "Typical values per 100g: Energy 1500 kJ, Fat 1g, Carbohydrate 80g, Fibre 2g, Protein 4g, Salt 1g.",
        "Allergens: none", "Refer to packaging for ingredients",
        "Contains live cultures: Lactobacillus bulgaricus, Streptococcus thermophilus.", "Contain Live Culture, Bufidobacterium Lactis",
        "A T Energy Fat", "V VEGETARIAN For best before date: see lid. Keep refrigerated.", "omega3 protein salt",
        "in bold, no artificial colours, flavours or hydrogenated fat, 500g",
        "Live cultures: L. bulgaricus, S. thermophilus, Bifidobacterium", "Contains bio cultures: Bifidobacterium lactis, L. casei", "With live cultures, bifidus, acidophilus.",
        "High in protein, low fat, source of calcium", "British, fresh, organic", "Semi skimmed, 2 pints, British, pasteurised")

    @Test fun `cultures and nutrients next to a food are still a list`() {
        for (t in listOf("Skimmed milk, cream. Contains live cultures: Lactobacillus bulgaricus, Streptococcus thermophilus.", "Milk. Contains live cultures.", "Pea protein, salt", "Dates, salt", "Organic oats, live cultures: L. casei.", "Fresh British strawberries, sugar")) {
            assertEquals(t, NOTHING_FOUND, finding(EGGS, facts(t)).verdict)
        }
    }

    @Test fun `a description of the product is not an ingredients list`() = assertUnknown(FISH,
        "Toffee flavour ice cream with toffee sauce and caramel truffle pieces",
        "Roasted vegetable couscous by the baker. Energy 693kJ, fat 4.2g, saturates 0.5g, sugars 3.9g, salt 0.80g",
        "Chopped cured pork with slices of seasoned cooked egg in a rich gravy")

    @Test fun `a list with a nutrition table and storage advice after it is complete`() {
        val f = facts(
            "Tomatoes (99%), Basil, Acidity Regulator (Citric Acid). Suitable for vegetarians. Nutrition Typical values per 100g Energy 134kJ, Fat 0.1g, " +
                "of which saturates 0g, Carbohydrate 4g, Protein 1g, Salt 0.1g. Store in a cool, dry place. Once opened, keep refrigerated and consume within 3 days.",
        )
        assertEquals(NOTHING_FOUND, finding(MILK, f).verdict)
        val pasta = facts("Durum wheat semolina. Allergy advice: for allergens, see ingredients in bold. Typical values per 100g: Energy 1500kJ, Fat 1g, Carbohydrate 70g, Protein 12g, Salt 0g")
        assertEquals(NOTHING_FOUND, finding(MILK, pasta).verdict)
        val cautious = facts("Chicken, salt, sugar. Caution: although every care has been taken to remove bones, some may remain. This product must be cooked thoroughly before eating.")
        assertEquals(NOTHING_FOUND, finding(MILK, cautious).verdict)
    }

    @Test fun `items that start with an amount are still separate items`() {
        assertEquals(NOTHING_FOUND, finding(MILK, facts("1 pressed apple, 1/3 of a mashed banana, 4 pressed grapes, 8 crushed blackcurrants")).verdict)
    }

    @Test fun `truncated lists are unknown for everything not yet named`() {
        for (t in listOf("Water, wheat flour, sug-", "Water, wheat flour, sugar (", "Water, wheat flour, emulsifier:", "Water, wheat flour, salt …", "Water, wheat flour, salt &")) {
            assertEquals(t, UNKNOWN, finding(MILK, facts(t)).verdict)
            assertEquals(t, CONFLICT, finding(GLUTEN, facts(t)).verdict)
        }
    }

    // Languages

    @Test fun `two languages in one text`() {
        val f = facts("Sugar, rapeseed oil, salt. Ingrédients : sucre, huile de colza, lait écrémé en poudre, sel.")
        assertEquals(CONFLICT, finding(MILK, f).verdict)
        assertEquals(UNKNOWN, finding(EGGS, facts("Sugar, salt. Zutaten: Zucker, Palmöl, Speisesalz, Aroma, Kakao, Stärke", null)).verdict)
    }

    @Test fun `warnings in other languages`() {
        for (t in listOf(
            "Pode conter vestígios de leite", "Peut contenir du lait", "Ne convient pas aux personnes allergiques au lait",
            "Kann Milch enthalten", "Può contenere latte", "Puede contener leche",
        )) assertEquals(t, MAY_CONTAIN, finding(MILK, facts("Sugar, salt. $t", null)).verdict)
        for (t in listOf("Sans lait", "Ohne Milch", "Sin leche", "Senza latte", "Sem leite", "laktosefrei", "zuckerfrei")) {
            assertEquals(t, UNKNOWN, finding(MILK, facts("Sucre, Zucker, sel. $t", null)).verdict)
        }
        assertEquals(CONFLICT, finding(GLUTEN, facts("Zucchero, sale. Contiene glutine.", "it")).verdict)
    }

    @Test fun `parts of longer foreign words are not allergens`() {
        assertEquals(UNKNOWN, finding(MUSTARD, facts("Wasser, Erbsenfaser, Hülsenfrüchte, Salz", "de")).verdict)
        assertEquals(CONFLICT, finding(MUSTARD, facts("Wasser, Senf, Salz", "de")).verdict)
        assertEquals(CONFLICT, finding(MUSTARD, facts("Wasser, Senfkörner, Dijonsenf, Salz", "de")).verdict)
        assertEquals(UNKNOWN, finding(GLUTEN, facts("Wasser, Schweineschmalz, Salz", "de")).verdict)
        assertEquals(UNKNOWN, finding(FISH, facts("Wasser, Flachs, Salz", "de")).verdict)
        assertEquals(UNKNOWN, finding(MOLLUSCS, facts("woda, papryka ostra, sól", "pl")).verdict)
        assertEach(MOLLUSCS, NOTHING_FOUND, "ostrich")
        assertEach(Diet.VEGETARIAN, NOTHING_FOUND, "speckled lentils", "vanilla specks")
    }

    @Test fun `the more exact name of a food wins over a part of it`() {
        assertEach(GLUTEN, MAY_CONTAIN, "wheatgrass", "barley grass")
        assertEach(MILK, MAY_CONTAIN, "butterscotch")
        assertEach(MILK, NOTHING_FOUND, "butterscotch (sugar, glucose syrup, salt)")
    }

    // Odd punctuation

    @Test fun `odd casing and punctuation around allergens`() {
        assertEach(MILK, CONFLICT, "MiLk", "mILK pOWDER", "milk*", "**milk**", "(milk)", "[milk]", "'milk'", "milk/cream", "sugar&milk", "cows' milk", "cow's milk", "whey(milk)", "contains:milk")
        assertEach(PEANUTS, CONFLICT, "pea-nuts", "PEANUT(S)", "peanut-butter", "hazelnuts and/or peanuts", "ground-nut oil")
        assertEach(TREE_NUTS, CONFLICT, "almonds and/or cashews", "nut(s)", "hazel-nuts", "wal-nuts")
        assertEquals(CONFLICT, finding(MILK, facts("Sugar•milk•salt")).verdict)
        assertEquals(CONFLICT, finding(MILK, facts("sugar.milk.salt")).verdict)
        assertEquals(CONFLICT, finding(MILK, facts("May contain nuts.Contains milk")).verdict)
    }

    // Photos

    private fun assertPhoto(allergen: Allergen, expected: Set<Verdict>, vararg phrases: String) {
        val wrong = phrases.map { it to finding(allergen, photo("Water, sugar, $it, salt.")) }.filter { it.second.verdict !in expected }
        assertEquals("expected $expected", emptyList<String>(), wrong.map { "${it.first} -> ${it.second.verdict} (${it.second.evidence})" })
    }

    @Test fun `letters a camera mixes up in names of allergens`() {
        val noticed = setOf(MAY_CONTAIN, CONFLICT)
        assertPhoto(EGGS, noticed, "pasteurised egq", "eqg yolk", "EQG", "E6G", "FGG WHITE", "e9g powder")
        assertPhoto(TREE_NUTS, noticed, "nibbed vvalnuts", "a1monds")
        assertPhoto(SULPHITES, noticed, "sulphvr dioxide", "sulphur di0xide", "sulphur dioxid", "SULPHUR DlOXlDE", "su1phur dioxide")
    }

    @Test fun `a short word that could be a misread allergen is not passed over`() {
        val open = setOf(UNKNOWN, MAY_CONTAIN, CONFLICT)
        assertPhoto(EGGS, open, "pasteurised eg yolk", "whole gg", "dried epg")
        assertPhoto(MILK, open, "nilk", "skimmed mik powder", "ilk")
        assertPhoto(SOY, open, "soa bean", "oya protein")
        assertPhoto(FISH, open, "fsh", "white fith")
        assertPhoto(GLUTEN, open, "ry flour")
        assertEquals("A word could not be read: gg", finding(EGGS, photo("Water, whole gg, salt.")).evidence)
        assertPhoto(MILK, setOf(NOTHING_FOUND), "whole gg", "emulsifier (e471)", "oil", "natural flavouring", "vitamin b12")
        assertEach(EGGS, NOTHING_FOUND, "whole gg")
    }

    @Test fun `the line about bold ingredients is recognised with misread letters`() {
        for (line in listOf(
            "For allergens, includinq ccreals contairing gluten, see ingredients in bold.", "For allergens, including cereals containing qluten, see ingredients in bold.",
            "For allergens, including cereals containing gluten, scc ingredients in bo1d.", "FOR ALLERGENS, lNCLUDING CEREAL5 CONTAINlNG GLUTEN, SEE lNGREDlENTS IN B0LD.",
        )) assertEquals(line, "" to NOTHING_FOUND, finding(GLUTEN, photo("Rice, sugar, salt. $line")).let { it.evidence to it.verdict })
        for (line in listOf("Contoins cereals containing gluten.", "Contains cereols containing gluten, see ingredients in bold.")) {
            assertEquals(line, CONFLICT, finding(GLUTEN, photo("Rice, sugar, salt. $line")).verdict)
        }
    }

    @Test fun `ordinary words are not taken for misread allergens on a photo`() {
        val all = DietProfile(Allergen.entries.toSet(), Diet.entries.toSet())
        val list = "Red split lentils, tomato bake sauce, spray dried palm fat, hass avocado, ancho chilli, lemon melt, button mushrooms, porcini, lollo rosso, thin crisps, apricot halves, steamed rice, " +
            "malic acid, sodium malate, silver decorations, late harvest grapes, mulled spices, lychees, salt."
        assertEquals(emptyList<Finding>(), DietChecker.check(all, photo(list)).findings.filter { it.verdict != NOTHING_FOUND })
    }
}
