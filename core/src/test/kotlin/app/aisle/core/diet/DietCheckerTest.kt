package app.aisle.core.diet

import app.aisle.core.diet.Allergen.*
import app.aisle.core.diet.Diet.VEGAN
import app.aisle.core.diet.Diet.VEGETARIAN
import app.aisle.core.diet.Verdict.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DietCheckerTest {
    private val nutella = ProductFacts(
        barcode = "3017624010701",
        name = "Nutella",
        ingredientsText = "sugar, palm oil, hazelnuts (13%), skimmed milk powder (8.7%), fat reduced cocoa (7.4%), " +
            "emulsifier: lecithins (soya), vanillin",
        ingredientsLanguage = "de",
        allergenTags = setOf("en:nuts"),
        tracesTags = setOf("en:milk", "en:nuts", "en:soybeans"),
        analysisTags = setOf("en:palm-oil-content-unknown", "en:vegan-status-unknown", "en:vegetarian-status-unknown"),
        labelTags = setOf("en:no-gluten"),
    )

    // Real records

    @Test fun `Nutella conflicts on milk and soy from its ingredients although only nuts are tagged`() {
        val milk = finding(MILK, nutella)
        assertEquals(Finding(Concern.ForAllergen(MILK), CONFLICT, "skimmed milk powder", EvidenceSource.INGREDIENTS), milk)
        val soy = finding(SOY, nutella)
        assertEquals(CONFLICT, soy.verdict)
        assertTrue(soy.evidence, "soya" in soy.evidence)
        assertEquals("hazelnuts", finding(TREE_NUTS, nutella).evidence)
        assertEquals(CONFLICT, finding(VEGAN, nutella).verdict)
    }

    @Test fun `Nutella has nothing found for eggs and fish`() {
        assertEquals(NOTHING_FOUND, finding(EGGS, nutella).verdict)
        assertEquals(NOTHING_FOUND, finding(FISH, nutella).verdict)
        assertEquals("", finding(FISH, nutella).evidence)
    }

    @Test fun `Cheerios marked as Latin is still read as English`() {
        val cheerios = facts(
            "Whole Grain Oats, Corn Starch, Sugar, Salt, Tripotassium Phosphate. Vitamin E (mixed tocopherols) Added to Preserve Freshness.",
            language = "la",
        )
        assertEquals(NOTHING_FOUND, finding(MILK, cheerios).verdict)
        assertEquals(MAY_CONTAIN, finding(GLUTEN, cheerios).verdict)
        assertEquals("Whole Grain Oats", finding(GLUTEN, cheerios).evidence)
    }

    // Sources

    @Test fun `an allergen tag alone is a conflict with readable evidence`() {
        val f = finding(MILK, facts("sugar, water, salt", allergens = setOf("en:milk")))
        assertEquals(CONFLICT, f.verdict)
        assertEquals("milk listed as an allergen", f.evidence)
        assertEquals(EvidenceSource.ALLERGEN_FIELD, f.source)
    }

    @Test fun `a traces tag alone may contain`() {
        val f = finding(SESAME, facts("sugar, water, salt", traces = setOf("en:sesame-seeds")))
        assertEquals(MAY_CONTAIN, f.verdict)
        assertEquals(EvidenceSource.TRACES_FIELD, f.source)
        assertTrue(f.evidence, "sesame seeds" in f.evidence)
    }

    @Test fun `every official allergen tag maps to its allergen and to no other`() {
        val tags = mapOf(
            MILK to "en:milk", EGGS to "en:eggs", PEANUTS to "en:peanuts", TREE_NUTS to "en:nuts", SOY to "en:soybeans",
            GLUTEN to "en:gluten", FISH to "en:fish", CRUSTACEANS to "en:crustaceans", MOLLUSCS to "en:molluscs",
            SESAME to "en:sesame-seeds", MUSTARD to "en:mustard", CELERY to "en:celery", LUPIN to "en:lupin",
            SULPHITES to "en:sulphur-dioxide-and-sulphites",
        )
        for ((allergen, tag) in tags) {
            val report = DietChecker.check(
                DietProfile(allergens = Allergen.entries.toSet()), facts("sugar, water, salt", allergens = setOf(tag)),
            )
            assertEquals(tag, listOf(Concern.ForAllergen(allergen)), report.findings.filter { it.verdict == CONFLICT }.map { it.concern })
            assertEquals(tag, 13, report.findings.count { it.verdict == NOTHING_FOUND })
        }
    }

    @Test fun `tags with odd case or another language are understood`() {
        assertEquals(CONFLICT, finding(MILK, facts(null, allergens = setOf("fr:lait"))).verdict)
        assertEquals(CONFLICT, finding(MILK, facts(null, allergens = setOf("EN:Milk"))).verdict)
        assertEquals(CONFLICT, finding(GLUTEN, facts(null, allergens = setOf("de:Weizen"))).verdict)
        assertEquals(CONFLICT, finding(EGGS, facts(null, allergens = setOf("huevos"))).verdict)
        assertEquals(NOTHING_FOUND, finding(GLUTEN, facts("corn, salt, water", allergens = setOf("en:Corn"))).verdict)
    }

    @Test fun `an allergen tag that cannot be read prevents nothing found`() {
        val f = finding(MILK, facts("sugar, water, salt", allergens = setOf("nl:melk")))
        assertEquals(UNKNOWN, f.verdict)
        assertTrue(f.evidence, "melk" in f.evidence)
    }

    @Test fun `free-from labels never cancel a finding`() {
        val labels = setOf("en:no-gluten", "en:vegan", "en:no-milk", "en:vegetarian")
        assertEquals(CONFLICT, finding(GLUTEN, facts("wheat flour, water", labels = labels)).verdict)
        assertEquals(CONFLICT, finding(MILK, facts("water, whey", labels = labels)).verdict)
        assertEquals(CONFLICT, finding(VEGAN, facts("water, honey", labels = labels)).verdict)
        assertEquals(UNKNOWN, finding(GLUTEN, facts(null, labels = labels)).verdict)
    }

    @Test fun `the worst source wins`() {
        val f = finding(MILK, facts("sugar, butter, salt. May contain milk.", traces = setOf("en:milk")))
        assertEquals(CONFLICT, f.verdict)
        assertEquals("butter", f.evidence)
    }

    @Test fun `analysis tags count against diets but never clear them`() {
        assertEquals(CONFLICT, finding(VEGAN, facts("sugar, water, salt", analysis = setOf("en:non-vegan"))).verdict)
        assertEquals(EvidenceSource.ANALYSIS, finding(VEGAN, facts("sugar, water, salt", analysis = setOf("en:non-vegan"))).source)
        assertEquals(CONFLICT, finding(VEGETARIAN, facts(null, analysis = setOf("en:non-vegetarian"))).verdict)
        assertEquals(CONFLICT, finding(VEGAN, facts(null, analysis = setOf("en:non-vegetarian"))).verdict)
        assertEquals(MAY_CONTAIN, finding(VEGAN, facts("sugar, water, salt", analysis = setOf("en:maybe-vegan"))).verdict)
        assertEquals(UNKNOWN, finding(VEGAN, facts(null, analysis = setOf("en:vegan"))).verdict)
        assertEquals(NOTHING_FOUND, finding(VEGAN, facts("sugar, water, salt", analysis = setOf("en:vegan-status-unknown"))).verdict)
        assertEquals(NOTHING_FOUND, finding(VEGETARIAN, facts("sugar, water, salt", analysis = setOf("en:non-vegan"))).verdict)
    }

    @Test fun `what was worked out from the listed ingredients does not clear those in a photo`() {
        fun bread(source: FactsSource, labels: Set<String> = emptySet()) =
            facts("Wheat flour, water, emulsifier (E471), salt.", analysis = setOf("en:vegan", "en:vegetarian"), labels = labels, source = source)
        for (diet in Diet.entries) {
            assertEquals(MAY_CONTAIN, finding(diet, bread(FactsSource.LABEL_PHOTO)).verdict)
            assertEquals(NOTHING_FOUND, finding(diet, bread(FactsSource.LABEL_PHOTO, labels = setOf("en:vegetarian"))).verdict)
            assertEquals(NOTHING_FOUND, finding(diet, bread(FactsSource.OPEN_FOOD_FACTS)).verdict)
        }
    }

    // Not enough information

    @Test fun `missing or placeholder ingredients are unknown`() {
        for (t in listOf(null, "", "   ", "n/a", "N/A", "none", "-", "unknown", "See packaging", "not available")) {
            val f = finding(MILK, facts(t))
            assertEquals("'$t'", UNKNOWN, f.verdict)
            assertEquals("'$t'", "No ingredients list", f.evidence)
            assertEquals(EvidenceSource.MISSING_DATA, f.source)
        }
    }

    @Test fun `one word or a bare product name is not an ingredients list`() {
        for (t in listOf("chocolate", "Chocolate chip cookies", "bread")) {
            assertEquals("'$t'", UNKNOWN, finding(EGGS, facts(t)).verdict)
        }
    }

    @Test fun `an allergen statement alone is not an ingredients list`() {
        assertEquals(CONFLICT, finding(MILK, facts("Contains: milk, soy.")).verdict)
        assertEquals(UNKNOWN, finding(PEANUTS, facts("Contains: milk, soy.")).verdict)
        assertEquals(UNKNOWN, finding(PEANUTS, facts("May contain traces of milk.")).verdict)
    }

    @Test fun `an obviously cut off list is unknown`() {
        for (t in listOf("sugar, salt, water,", "sugar, salt, emulsifier (sunflower", "sugar, salt and", "sugar, salt, natural...", "sugar, water, contains:")) {
            val f = finding(MILK, facts(t))
            assertEquals(t, UNKNOWN, f.verdict)
            assertEquals(t, "Part of the list may be missing", f.evidence)
        }
    }

    @Test fun `text in another language is never nothing found`() {
        val texts = listOf(
            "Sucre, huile de palme, sel, eau, arômes" to "fr",
            "Zucker, Palmöl, Salz, Wasser, Aroma" to "de",
            "Azúcar, aceite de palma, sal, agua" to "es",
            "Zucchero, olio di palma, sale, acqua" to "it",
            "Suiker, water, zout, palmolie" to "nl",
            "Cukier, woda, sól, olej palmowy" to "pl",
            "Zucker, Salz, Wasser, Palmöl" to "en",
            "eau minérale, calcium, magnésium, sodium, potassium, bicarbonates, chlorures, sulfates, nitrates" to "fr",
            "Vatten, salt, rapsolja" to "sv",
            "Сахар, вода, соль" to null,
            "砂糖、食塩、水" to null,
        )
        for ((t, lang) in texts) {
            val f = finding(MILK, facts(t, language = lang))
            assertEquals(t, UNKNOWN, f.verdict)
            assertEquals(t, "Ingredients are not in English", f.evidence)
        }
    }

    @Test fun `main allergens are found in French, Spanish, German and Italian`() {
        val texts = listOf(
            "farine de blé, sucre, oeufs, lait écrémé en poudre, noisettes, lécithine de soja, arachides, graines de sésame",
            "harina de trigo, azúcar, huevo, leche desnatada en polvo, avellanas, lecitina de soja, cacahuetes, sésamo",
            "Weizenmehl, Zucker, Eigelb, Magermilchpulver, Haselnüsse, Sojalecithin, Erdnüsse, Sesam",
            "farina di frumento, zucchero, uova, latte scremato in polvere, nocciole, lecitina di soia, arachidi, sesamo",
        )
        for (t in texts) for (a in listOf(GLUTEN, EGGS, MILK, TREE_NUTS, SOY, PEANUTS, SESAME)) {
            assertEquals("$a in $t", CONFLICT, finding(a, facts(t, language = null)).verdict)
        }
        assertEquals(CONFLICT, finding(MOLLUSCS, facts("noix de Saint-Jacques, sel, eau", "fr")).verdict)
        assertEquals(CONFLICT, finding(CELERY, facts("Wasser, Selleriesalz, Senfsaat", "de")).verdict)
        assertEquals(CONFLICT, finding(MUSTARD, facts("Wasser, Selleriesalz, Senfsaat", "de")).verdict)
        assertEquals(CONFLICT, finding(SULPHITES, facts("vino, conservante: sulfitos", "es")).verdict)
        assertEquals(CONFLICT, finding(FISH, facts("acciughe, sale, olio", "it")).verdict)
    }

    @Test fun `foreign look-alikes do not raise the wrong allergen`() {
        val milk = listOf("lait de coco, sucre", "Kokosmilch, Zucker, Kakaobutter", "leche de almendras, manteca de cacao", "latte di cocco, burro di cacao")
        for (t in milk) assertEquals(t, UNKNOWN, finding(MILK, facts(t, null)).verdict)
        for (t in listOf("noix de coco, sucre", "noix de muscade, sel", "nuez moscada, sal", "noce moscata, sale", "Muskatnuss, Salz", "Kokosnuss, Salz")) {
            assertEquals(t, UNKNOWN, finding(TREE_NUTS, facts(t, null)).verdict)
        }
        for (t in listOf("Buchweizenmehl, Salz", "farine de sarrasin, sel", "farine de blé noir, sel", "farina di grano saraceno, sale", "Zucker, glutenfrei")) {
            assertEquals(t, UNKNOWN, finding(GLUTEN, facts(t, null)).verdict)
        }
        assertEquals(UNKNOWN, finding(FISH, facts("boeuf, sel, eau", "fr")).verdict)
        assertEquals(UNKNOWN, finding(EGGS, facts("boeuf, sel, eau", "fr")).verdict)
    }

    @Test fun `a list of one food says so`() {
        for (t in listOf("almonds", "100% peanuts", "Raspberries.")) {
            assertEquals(t, UNKNOWN, finding(EGGS, facts(t)).verdict)
            assertEquals(t, "Only one ingredient is listed", finding(EGGS, facts(t)).evidence)
        }
        assertEquals(CONFLICT, finding(TREE_NUTS, facts("almonds")).verdict)
    }

    @Test fun `one part of a food that takes several is not its whole list`() {
        val sweets = listOf("en:sweet-snacks", "en:confectioneries", "en:candies")
        for ((name, list, categories) in listOf(
            Triple("Choco Chip Biscuits", "<span class=\"allergen\">wheat flour</span>", listOf("en:biscuits-and-cakes", "en:biscuits")),
            Triple("Ginger Nuts", "wheat flour", listOf("en:biscuits-and-cakes", "en:biscuits")),
            Triple("Starmix", "glucose syrup", sweets),
            Triple("Starmix", "glucose syrup", emptyList()),
            Triple("Zero choc chip cookies", "whole wheat flour 65%", emptyList()),
            Triple("Organic choc chip cookies", "organic oat flour", emptyList()),
            Triple("Choc chip muffin", "xanthan gum", emptyList()),
            Triple("Protein pizza", "Wheat flour", emptyList()),
            Triple("Minestrone soup", "durum wheat semolina", listOf("en:meals", "en:soups")),
            Triple("Chunky chopped tomatoes", "citric acid", listOf("en:canned-tomatoes")),
        )) {
            val found = finding(MILK, facts(list, name = name).copy(categoryTags = categories))
            assertEquals(name, Finding(Concern.ForAllergen(MILK), UNKNOWN, "Only one ingredient is listed", EvidenceSource.MISSING_DATA), found)
        }
        assertEquals("what it names still counts", CONFLICT, finding(GLUTEN, facts("wheat flour", name = "Choco Chip Biscuits")).verdict)
    }

    @Test fun `a food that has only one or two ingredients needs no longer list`() {
        for ((name, list, category) in listOf(
            Triple("Easy cook rice", "Long grain rice", "en:rices"), Triple("Porridge", "Rolled oats (100%)", "en:breakfast-cereals"),
            Triple("Mixed nuts", "Cashews, walnuts", "en:nuts"), Triple("Cashews", "Cashew nuts", "en:nuts"),
            Triple("Extra virgin", "Olive oil", "en:olive-oils"), Triple("Frozen petits pois", "Garden peas", "en:frozen-vegetables"),
            Triple("Fusilli", "Durum wheat semolina", "en:pastas"), Triple("Tagliatelle", "Durum wheat semolina", "en:pastas"),
            Triple("Everyday", "Black tea", "en:teas"), Triple("Sirloin", "British beef", "en:beef"),
            Triple("Rice cakes", "Wholegrain brown rice", "en:puffed-rice-cakes"), Triple("Strong white bread flour", "Wheat flour", "en:bread-flours"),
            Triple("Golden syrup", "Partially inverted refiners syrup", "en:syrups"), Triple("Distilled vinegar", "Spirit vinegar", "en:vinegars"),
            Triple("Absolute black chocolate", "Cocoa solids 100%", "en:chocolates"), Triple("Oven chips", "Potatoes, sunflower oil", "en:crisps"),
            Triple("Meringue nests", "Sugar pasteurised egg white", "en:biscuits-and-cakes"),
        )) assertEquals("$name: $list", NOTHING_FOUND, finding(MILK, facts(list, name = name).copy(categoryTags = listOf(category))).verdict)
        assertEquals(NOTHING_FOUND, finding(EGGS, facts("Pasteurised whole milk", name = "Fresh milk").copy(categoryTags = listOf("en:milks"))).verdict)
    }

    @Test fun `ordinary English lists are recognized whatever the language field says`() {
        for (t in listOf(
            "soluble coffee (34.3%), chicory fibre (oligofructose) (33%), soluble chicory (30.8%), magnesium sulphate.",
            "Cocoa mass, cane sugar, cocoa butter, vanilla extract",
            "Vegetable oils (palm, rapeseed), emulsifier: mono- and diglycerides of fatty acids",
            "Organic Pitted Deglet Noor Dates",
            "WATER, OLIVE OIL, SEA SALT",
        )) for (lang in listOf("en", "fr", "la", null)) assertEquals("$lang: $t", NOTHING_FOUND, finding(FISH, facts(t, lang)).verdict)
    }

    @Test fun `a nutrition table mixed into the list is not a readable list`() {
        val scrambled = facts(
            "the % daily value unsweetened 3% (dv) tells you how chocolate, cane % much a nutrient in sugar, cocoa butter, vanilla extract, soy lecithin, " +
                "may contain milk, sugar has been reduced from 8g to 4g per serving, a serving of food contributes to a 8% daily diet, 2,000 calories a day",
        )
        assertEquals(UNKNOWN, finding(EGGS, scrambled).verdict)
        assertEquals("The ingredients text is mixed up with other text", finding(EGGS, scrambled).evidence)
        assertEquals(CONFLICT, finding(SOY, scrambled).verdict)
    }

    // The name

    @Test fun `an allergen in the name that is missing from the list prevents nothing found`() {
        val salmon = finding(FISH, facts("Brown rice, salt.", name = "Scottish smoked salmon"))
        assertEquals(Finding(Concern.ForAllergen(FISH), UNKNOWN, "The name suggests fish but the ingredients do not", EvidenceSource.MISSING_DATA), salmon)
        for ((allergen, name) in listOf(
            TREE_NUTS to "Choc Chip & Hazelnut cookies", TREE_NUTS to "Mini Cranberry Pistachio Biscotti", PEANUTS to "Chocolate peanuts", FISH to "tuna sweetcorn",
            SOY to "Reduced Salt Dark Soy Sauce", MILK to "Fat free Greek style Yogurt", EGGS to "Egg fried rice",
        )) assertEquals(name, UNKNOWN, finding(allergen, facts("Brown rice, salt.", name = name)).verdict)
        assertEquals(CONFLICT, finding(FISH, facts("Salmon (97%), salt.", name = "Smoked salmon")).verdict)
        assertEquals(NOTHING_FOUND, finding(MILK, facts("Brown rice, salt.", name = "Scottish smoked salmon")).verdict)
    }

    @Test fun `a name that only sounds like an allergen changes nothing`() {
        for ((allergen, name) in listOf(
            MILK to "Coconut milk", MILK to "Crunchy peanut butter", MILK to "Dairy free ice cream", MILK to "Vegan mozzarella", MILK to "Cheese flavour puffs", MILK to "Butternut squash soup",
            MILK to "Butterkist popcorn", FISH to "Fisherman's Friend", FISH to "Kingfisher coconut milk", GLUTEN to "Graham's protein yoghurt", EGGS to "Easter egg", TREE_NUTS to "Doughnuts", TREE_NUTS to "Nut free cereal bar", GLUTEN to "Gluten free bread", GLUTEN to "Tomato pasta sauce",
        )) assertEquals(name, NOTHING_FOUND, finding(allergen, facts("Coconut, water.", name = name)).verdict)
        for (diet in Diet.entries) assertEquals(NOTHING_FOUND, finding(diet, facts("Coconut, water.", name = "Chicken seasoning with cream")).verdict)
    }

    @Test fun `a creamy, buttery or plant-based name does not suggest milk`() {
        for (name in listOf(
            "Bourbon creams", "Custard Creams", "Cookies & Cream", "Strawberries and cream sweets", "Chutney for cheese", "Biscuits for Cheese", "Butter chicken curry sauce", "Aberdeen butteries",
            "Gran Crema coffee beans", "Milk bottles", "Ice cream soda", "Free from mature cheddar", "Mature cheddar alternative", "Not Milk", "Plant butter", "Vegan garlic bread with butter", "Organic golden milk",
        )) assertEquals(name, NOTHING_FOUND, finding(MILK, facts("Coconut, water.", name = name)).verdict)
        assertEquals(NOTHING_FOUND, finding(MILK, facts("Water, coconut oil, salt.", name = "Grated mature cheddar", labels = setOf("en:vegan"))).verdict)
        assertEquals(NOTHING_FOUND, finding(EGGS, facts("Rapeseed oil, water, vinegar.", name = "Garlic mayo", labels = setOf("en:vegan"))).verdict)
        assertEquals(NOTHING_FOUND, finding(EGGS, facts("Mung beans, water.", name = "Egg alternative")).verdict)

        for (name in listOf(
            "Semi skimmed milk", "Strawberry yoghurts", "Double cream", "Sour cream and chive dip", "Vanilla ice cream", "Mature cheddar", "Halloumi fries", "Slightly salted butter", "Milk chocolate buttons",
            "Lactose free milk", "Fat free Greek yogurt", "Gluten free cheese pizza", "Free range eggs and milk", "Buttermilk chicken", "Milky bar", "Whey protein", "Cheesecake bites",
        )) assertEquals(name, UNKNOWN, finding(MILK, facts("Coconut, water.", name = name)).verdict)
        // The labels came with the wrong list.
        assertEquals(UNKNOWN, finding(FISH, facts("Brown rice, salt.", name = "Smoked salmon", labels = setOf("en:vegan"))).verdict)
        assertEquals(UNKNOWN, finding(MILK, facts("Wheat flour, chilli powder, salt.", name = "Cheddar cheese", labels = setOf("en:vegan"))).verdict)
    }

    @Test fun `a name that describes a shape, a flavour or peanuts changes nothing`() {
        assertEquals(NOTHING_FOUND, finding(EGGS, facts("Sugar, cocoa butter, cocoa mass.", name = "Caramel egg")).verdict)
        assertEquals(NOTHING_FOUND, finding(CRUSTACEANS, facts("Potatoes, sunflower oil, sugar, flavouring.", name = "Prawn cocktail crisps")).verdict)
        assertEquals(NOTHING_FOUND, finding(TREE_NUTS, facts("Maize, sugar, peanuts, salt.", name = "Crunchy Nut")).verdict)
        for (name in listOf("Nik Naks Scampi 'n' Lemon", "Sizzling King Prawn", "Prawn shells")) {
            assertEquals(name, NOTHING_FOUND, finding(CRUSTACEANS, facts("Maize, rapeseed oil, sugar, flavourings.", name = name)).verdict)
        }
        for ((allergen, name) in listOf(CRUSTACEANS to "Foam shrimps", FISH to "Fizzy fish")) {
            assertEquals(name, NOTHING_FOUND, finding(allergen, facts("Glucose syrup, sugar, water, gelatine, citric acid.", name = name)).verdict)
        }
        assertEquals(NOTHING_FOUND, finding(CRUSTACEANS, facts("Tapioca starch, sunflower oil, prawn cocktail flavour [sugar, salt, flavourings, citric acid], salt.", name = "Prawn cocktail")).verdict)
        for (name in listOf("Garlic bread cheesy gluten 2 pack", "freeFROM GLUTEN WHEAT noodles", "Gluten free chicken in breadcrumbs")) {
            assertEquals(name, NOTHING_FOUND, finding(GLUTEN, facts("Tapioca starch, water, salt.", name = name)).verdict)
        }

        assertEquals(UNKNOWN, finding(EGGS, facts("Sugar, cocoa, salt.", name = "Chocolate meringues")).verdict)
        assertEquals(UNKNOWN, finding(CRUSTACEANS, facts("Lettuce, tomato, vinegar.", name = "Prawn cocktail")).verdict)
        assertEquals(UNKNOWN, finding(CRUSTACEANS, facts("Lettuce, tomato, potato starch, natural flavouring.", name = "Prawn cocktail sandwich")).verdict)
        assertEquals(UNKNOWN, finding(TREE_NUTS, facts("Peanuts, sunflower oil, salt.", name = "Roasted mixed nuts")).verdict)
        assertEquals(UNKNOWN, finding(TREE_NUTS, facts("Peanuts, sugar, salt.", name = "Peanut and hazelnut bar")).verdict)
        assertEquals(UNKNOWN, finding(TREE_NUTS, facts("Maize, sugar, salt.", name = "Crunchy Nut")).verdict)
    }

    // Statements

    @Test fun `contains and may contain statements inside the text`() {
        val f = facts("Sugar, cocoa, salt. Contains: milk, soy. May contain traces of peanuts and tree nuts.")
        assertEquals(CONFLICT, finding(MILK, f).verdict)
        assertEquals(CONFLICT, finding(SOY, f).verdict)
        assertEquals(MAY_CONTAIN, finding(PEANUTS, f).verdict)
        assertEquals(MAY_CONTAIN, finding(TREE_NUTS, f).verdict)
        assertTrue(finding(PEANUTS, f).evidence, "peanuts" in finding(PEANUTS, f).evidence)
        assertEquals(NOTHING_FOUND, finding(EGGS, f).verdict)
    }

    @Test fun `statements without a full stop between them are still told apart`() {
        val f = facts("SUGAR, COCOA MAY CONTAIN PEANUTS CONTAINS MILK")
        assertEquals(MAY_CONTAIN, finding(PEANUTS, f).verdict)
        assertEquals(CONFLICT, finding(MILK, f).verdict)
        assertEquals(CONFLICT, finding(MILK, facts("May contain nuts. Ingredients: sugar, milk")).verdict)
        assertEquals(CONFLICT, finding(MILK, facts("May contain nuts Ingredients: sugar, milk")).verdict)
    }

    @Test fun `a may contain note in brackets ends with the bracket`() {
        val f = facts("dark chocolate (cocoa, sugar (may contain peanuts)), butter, salt")
        assertEquals(MAY_CONTAIN, finding(PEANUTS, f).verdict)
        assertEquals(CONFLICT, finding(MILK, f).verdict)
    }

    @Test fun `shared facility statements are may contain`() {
        for (t in listOf(
            "Made in a facility that also processes peanuts, milk and eggs.",
            "Manufactured on shared equipment with peanuts, milk and eggs.",
            "Packed in a factory which handles peanuts, milk and eggs",
            "Not suitable for peanut, milk or egg allergy sufferers due to manufacturing methods.",
            "Traces of peanuts, milk and eggs possible.",
            "Produced in a plant that also handles peanuts, milk and eggs.",
            "Made on a line that also runs peanuts, milk and eggs.",
        )) {
            for (a in listOf(PEANUTS, MILK, EGGS)) assertEquals("$a: $t", MAY_CONTAIN, finding(a, facts("Sugar, salt, water. $t")).verdict)
        }
        for (t in listOf("Peut contenir des traces de lait", "Puede contener trazas de leche", "Kann Spuren von Milch enthalten", "Può contenere tracce di latte")) {
            assertEquals(t, MAY_CONTAIN, finding(MILK, facts("sugar. $t", null)).verdict)
        }
    }

    @Test fun `negated mentions do not count`() {
        assertEach(MILK, NOTHING_FOUND, "milk-free", "dairy free", "non-dairy", "free from milk", "no milk")
        assertEach(TREE_NUTS, NOTHING_FOUND, "nut free", "tree nut-free")
        for (a in listOf(TREE_NUTS, MILK, EGGS)) {
            assertEquals("$a", NOTHING_FOUND, finding(a, facts("Sugar, salt, water. Contains no milk, eggs or nuts.")).verdict)
        }
        assertEquals(NOTHING_FOUND, finding(TREE_NUTS, facts("Sugar, salt, water. Does not contain nuts.")).verdict)
        assertEquals(NOTHING_FOUND, finding(PEANUTS, facts("Sugar, water. Peanut and nut free.")).verdict)
        for (a in listOf(GLUTEN, MILK, SOY)) assertEquals("$a", NOTHING_FOUND, finding(a, facts("Sugar, water. No gluten, dairy or soy.")).verdict)
    }

    @Test fun `a negation never swallows a real ingredient`() {
        assertEach(MILK, CONFLICT,
            "fat free milk", "fat-free milk powder", "non-fat dry milk", "nonfat milk", "lactose free milk", "no salt added butter",
            "no preservatives, milk", "gluten free milk chocolate", "contains no colours, milk powder")
        assertEach(PEANUTS, CONFLICT, "no stir peanut butter", "no sugar added peanut butter", "dairy free peanut butter")
        assertEach(GLUTEN, CONFLICT, "gluten free wheat starch", "non-gmo wheat flour")
        assertEach(EGGS, CONFLICT, "free range eggs", "egg (free range)")
        assertEquals(CONFLICT, finding(MILK, facts("sugar, contains no gluten, milk, salt, water")).verdict)
        assertEquals(MAY_CONTAIN, finding(TREE_NUTS, facts("Sugar, water. Contains no nuts but made in a facility that handles nuts.")).verdict)
    }

    // Allergen words

    @Test fun `milk by its many names`() = assertEach(MILK, CONFLICT,
        "milk", "whey", "whey protein isolate", "casein", "sodium caseinate", "lactose", "ghee", "butter", "unsalted butter", "buttermilk",
        "cream", "sour cream", "cheese", "cheddar", "cheese curds", "lactalbumin", "milk chocolate", "milkfat", "yoghurt", "MILK SOLIDS",
        "natural butter flavor", "skimmed-milk powder", "butter oil", "half and half", "milkpowder", "parmigiano reggiano", "_milk_",
        "almond & milk chocolate", "almond/milk")

    @Test fun `milk look-alikes`() = assertEach(MILK, NOTHING_FOUND,
        "coconut milk", "almond milk", "oat milk", "soy milk", "soya milk", "rice milk", "almondmilk", "peanut butter", "cocoa butter", "cacao butter",
        "shea butter", "almond butter", "cream of tartar", "coconut cream", "creamed corn", "creamed coconut", "cream of coconut", "lactic acid",
        "butternut squash", "butter beans", "milk thistle", "galactose", "vegan cheese", "bean curd", "calcium lactate", "lactobacillus acidophilus",
        "sodium stearoyl lactylate", "cashew butter", "sunflower seed butter", "non-dairy cheese")

    @Test fun `plant milk chocolate is ambiguous`() =
        assertEach(MILK, MAY_CONTAIN, "almond milk chocolate", "artificial butter flavor", "non-dairy creamer", "yogurt cultures")

    @Test fun `eggs by their many names`() = assertEach(EGGS, CONFLICT,
        "egg", "eggs", "egg whites", "dried egg yolk", "albumen", "ovalbumin", "mayonnaise", "meringue", "egg noodles")

    @Test fun `egg look-alikes`() = assertEach(EGGS, NOTHING_FOUND, "eggplant", "egg replacer", "egg-free pasta", "vegan mayonnaise", "nutmeg", "veggie burger")

    @Test fun `gluten by its many names`() = assertEach(GLUTEN, CONFLICT,
        "wheat", "wheat flour", "wholewheat flour", "wheatflour", "barley", "rye", "malt", "malt extract", "malted barley", "malt vinegar", "spelt", "semolina", "couscous",
        "triticale", "farro", "kamut", "bulgur", "seitan", "durum", "graham flour", "enriched flour", "breadcrumbs", "wheat gluten")

    @Test fun `gluten look-alikes`() = assertEach(GLUTEN, NOTHING_FOUND,
        "buckwheat", "buckwheat flour", "gluten free", "gluten-free", "wheat free", "maltodextrin", "maltodextrin (corn)", "maltitol", "rice flour", "corn flour",
        "glutinous rice", "flour treatment agent", "root beer", "brown rice malt syrup", "rice noodles", "lactobacillus bulgaricus", "corn gluten meal")

    @Test fun `oats and plain flour may contain gluten`() =
        assertEach(GLUTEN, MAY_CONTAIN, "oats", "rolled oats", "oat flour", "oat milk", "flour", "soy sauce", "sourdough", "breaded chicken")

    @Test fun `peanuts`() {
        assertEach(PEANUTS, CONFLICT, "peanut", "peanuts", "peanut butter", "groundnut oil", "PEANUTS", "arachis oil")
        assertEach(PEANUTS, NOTHING_FOUND, "pea protein", "walnuts", "coconut")
    }

    @Test fun `tree nuts by name`() = assertEach(TREE_NUTS, CONFLICT,
        "almonds", "hazelnut paste", "walnuts", "cashews", "cashew nuts", "pecans", "pistachio", "macadamia nuts", "brazil nuts", "pine nuts",
        "chestnuts", "almond milk", "almond butter", "mixed nuts", "nuts", "tree nuts", "praline", "marzipan", "pine kernels", "pinekernels", "cobnuts", "candlenuts")

    @Test fun `tree nut look-alikes`() = assertEach(TREE_NUTS, NOTHING_FOUND,
        "peanut", "peanuts", "coconut", "coconut milk", "nutmeg", "butternut squash", "doughnut", "water chestnut", "water chestnuts",
        "chestnut mushrooms", "ground nuts", "soy nuts", "nutritional yeast", "shea nut oil", "tiger nuts", "palm kernel oil")

    @Test fun `nougat may contain tree nuts unless its own ingredients are listed`() {
        assertEach(TREE_NUTS, MAY_CONTAIN, "nougat")
        assertEach(TREE_NUTS, NOTHING_FOUND, "nougat (sugar, corn syrup, egg whites)")
    }

    @Test fun `soy and unspecified lecithin`() {
        assertEach(SOY, CONFLICT, "soy", "soya beans", "soybean oil", "tofu", "edamame", "tempeh", "miso", "soy lecithin", "lecithin (soy)", "tamari")
        assertEach(SOY, MAY_CONTAIN, "lecithin", "lecithins", "emulsifier (lecithin)", "lecithin (an emulsifier)", "E322", "emulsifier E 322", "rice flour emulsifier: lecithins", "rapeseed oil, emulsifier (lecithin)")
        assertEach(SOY, NOTHING_FOUND, "sunflower lecithin", "lecithin (sunflower)", "lecithins (rapeseed)", "lecithin from sunflower", "emulsifier sunflower lecithin (E322)")
    }

    @Test fun `fish, shellfish and molluscs`() {
        assertEach(FISH, CONFLICT, "fish", "anchovies", "anchovy paste", "salmon", "tuna", "cod", "fish sauce", "fish gelatin")
        assertEach(FISH, MAY_CONTAIN, "worcestershire sauce")
        assertEach(FISH, NOTHING_FOUND, "shellfish", "crayfish", "cuttlefish", "worcestershire sauce (vinegar, molasses, salt, garlic)")
        assertEach(CRUSTACEANS, CONFLICT, "shrimp", "prawns", "crab", "lobster", "krill oil", "shellfish", "shelfish", "crayfish")
        assertEach(CRUSTACEANS, NOTHING_FOUND, "crab apple", "fish")
        assertEach(MOLLUSCS, CONFLICT, "oysters", "oyster sauce", "mussels", "clams", "squid", "scallops")
        assertEach(MOLLUSCS, NOTHING_FOUND, "oyster mushroom", "oyster mushrooms", "king oyster mushrooms")
    }

    @Test fun `sesame, mustard, celery, lupin and sulphites`() {
        assertEach(SESAME, CONFLICT, "sesame seeds", "tahini", "halva", "sesame oil")
        assertEach(MUSTARD, CONFLICT, "mustard seed", "dijon mustard")
        assertEach(CELERY, CONFLICT, "celery", "celeriac", "cultured celery powder")
        assertEach(LUPIN, CONFLICT, "lupin flour", "lupini beans")
        assertEach(SULPHITES, CONFLICT, "sulphites", "sodium metabisulfite", "sulfur dioxide", "E220", "E 223", "preservative (223)", "preservatives (202, 220)")
        assertEach(SULPHITES, NOTHING_FOUND, "sodium sulfate", "calcium sulphate", "preservative (202)")
    }

    @Test fun `a misspelt allergen in a listed product may be that allergen`() {
        assertEach(TREE_NUTS, MAY_CONTAIN, "nazelnut paste", "hazlenut paste", "cahsews", "allmonds")
        assertEach(SULPHITES, MAY_CONTAIN, "sodium metabisulphte", "sodium metabisulhpite")
        assertEach(EGGS, CONFLICT, "pasteurised free range EG6 yolk", "E66 yolk (2.5%)")
        assertEquals(MAY_CONTAIN, finding(MUSTARD, facts("Rice, sugar, salt. May Contain Mustar")).verdict)
        assertEquals("\"nazelnut paste\" (looks like hazelnut)", finding(TREE_NUTS, facts("Sugar, nazelnut paste, salt")).evidence)
        val birds = facts("Water, sugar, pigeon breast, acidity regator (citric acid), grana pedano, baileys, salt")
        assertEquals(emptyList<Finding>(), DietChecker.check(DietProfile(allergens = Allergen.entries.toSet() - MILK), birds).findings.filter { it.verdict != NOTHING_FOUND })
        val makers = facts("Water, sugar, kinder chocolate, corn binder, carlin peas, mature sheese, zinc sulphide, onion, salt")
        assertEquals(emptyList<Finding>(), DietChecker.check(DietProfile(Allergen.entries.toSet(), setOf(Diet.VEGETARIAN)), makers).findings.filter { it.verdict != NOTHING_FOUND })
    }

    // Diets

    @Test fun `vegetarian`() {
        assertEach(VEGETARIAN, CONFLICT, "beef", "chicken stock", "pork", "lard", "gelatin", "gelatine", "fish sauce", "shrimp", "anchovies",
            "carmine", "cochineal", "E120", "isinglass", "bacon", "turkey", "animal rennet", "collagen", "fish gelatin")
        assertEach(VEGETARIAN, MAY_CONTAIN, "rennet", "worcestershire sauce")
        assertEach(VEGETARIAN, NOTHING_FOUND, "milk", "eggs", "honey", "microbial rennet", "chickpeas", "beef tomatoes", "vegetable gelatin",
            "kidney beans", "gooseberries", "oyster mushrooms", "coconut meat", "vegan sausage", "apricots (product of Turkey)")
    }

    @Test fun `vegan`() {
        assertEach(VEGAN, CONFLICT, "milk", "whey", "eggs", "honey", "beeswax", "shellac", "lanolin", "beef", "gelatin", "confectioner's glaze", "fish oil")
        assertEach(VEGAN, NOTHING_FOUND, "coconut milk", "peanut butter", "honeydew melon", "eggplant", "cocoa butter", "soy lecithin")
        assertEquals(CONFLICT, finding(VEGAN, facts("water, sugar, salt. Not suitable for vegans.")).verdict)
        assertEquals(CONFLICT, finding(VEGAN, facts(null, allergens = setOf("en:milk"))).verdict)
        assertEquals(CONFLICT, finding(VEGETARIAN, facts(null, allergens = setOf("en:fish"))).verdict)
        assertEquals(UNKNOWN, finding(VEGETARIAN, facts(null, allergens = setOf("en:milk"))).verdict)
    }

    // Words to avoid

    @Test fun `words to avoid match whole words, plurals and phrases`() {
        assertEquals(CONFLICT, findingForWord("palm oil", facts("sugar, Palm Oil, salt")).verdict)
        assertEquals(CONFLICT, findingForWord("Mushroom", facts("water, mushrooms, salt")).verdict)
        assertEquals(CONFLICT, findingForWord("tomatoes", facts("water, tomato paste, salt")).verdict)
        assertEquals(CONFLICT, findingForWord("berries", facts("water, berry juice, salt")).verdict)
        assertEquals(CONFLICT, findingForWord("high fructose corn syrup", facts("water, HIGH-FRUCTOSE CORN SYRUP, salt")).verdict)
        assertEquals(CONFLICT, findingForWord("E621", facts("water, flavour enhancer (E 621), salt")).verdict)
        assertEquals(NOTHING_FOUND, findingForWord("corn", facts("water, peppercorns, salt")).verdict)
        assertEquals(NOTHING_FOUND, findingForWord("palm oil", facts("palm sugar, sunflower oil, salt")).verdict)
        assertEquals(MAY_CONTAIN, findingForWord("kiwi", facts("water, sugar, salt. May contain kiwi.")).verdict)
        assertEquals(CONFLICT, findingForWord("corn", facts(null, allergens = setOf("en:Corn"))).verdict)
        assertEquals(UNKNOWN, findingForWord("corn", facts(null)).verdict)
    }

    @Test fun `an oil to avoid is found however the list names it`() {
        fun palmOil(vararg lists: String) = lists.map { it to findingForWord("palm oil", facts(it)).verdict }
        fun all(verdict: Verdict, vararg lists: String) = assertEquals(lists.map { it to verdict }, palmOil(*lists))
        all(CONFLICT,
            "Wheat flour, vegetable oils (palm, rapeseed), salt", "Wheat flour, Vegetable Oil (Palm), salt", "Wheat flour, vegetable fats [shea, sustainable palm], salt",
            "Wheat flour, vegetable oils (rapeseed, palm) in varying proportions, salt", "Wheat flour, vegetable oils: palm, rapeseed; salt", "Wheat flour, palm fat, salt",
            "Wheat flour, vegetable margarine (palm, rapeseed), salt", "Wheat flour, palm shortening, salt", "Wheat flour, palm and rapeseed oil, salt", "Wheat flour, palm kernel oil, salt", "Wheat flour, palm stearin, salt", "Gram flour, refined palmolein oil, salt")
        all(NOTHING_FOUND,
            "palm sugar, sunflower oil, salt", "Wheat flour, vegetable oils (rapeseed, sunflower), palm sugar, salt", "palm sugar and sunflower oil, salt, water",
            "Wheat flour, vegetable oils: rapeseed; palm sugar, salt")
        all(MAY_CONTAIN, "Wheat flour, palm, salt", "Sugar, vegetable fats, palm, shea, salt", "Wheat flour, vegetable oils - palm, rapeseed, salt", "Wheat flour, palm oll, salt")
        all(NOTHING_FOUND, "coconut palm sugar, water, salt", "Hearts of palm, water, salt", "palm hearts, water, salt", "palm nectar, water, salt", "Rice, sugar, salt. Contains no palm.", "Rice, sugar, salt. Palm oil free.")
        assertEquals(NOTHING_FOUND, findingForWord("sunflower oil", facts("Oats, sunflower, salt")).verdict)
        assertEquals(MAY_CONTAIN, findingForWord("palm oil", facts("water, sugar, salt. May contain vegetable oil (palm).")).verdict)
        assertEquals(CONFLICT, findingForWord("sunflower oil", facts("Potatoes, vegetable oil (sunflower), salt")).verdict)
        assertEquals("Palm", findingForWord("palm oil", facts("Wheat flour, Vegetable Oils (Palm, Rapeseed), salt")).evidence)
    }

    @Test fun `blank words to avoid are ignored`() {
        val r = DietChecker.check(DietProfile(avoidWords = setOf("", "  ", "corn")), facts("water, corn, salt"))
        assertEquals(listOf(Concern.ForWord("corn")), r.findings.map { it.concern })
        assertEquals(DietReport(UNKNOWN, emptyList()), DietChecker.check(DietProfile(avoidWords = setOf(" ", "-")), facts("water, salt")))
    }

    // Report shape

    @Test fun `an empty profile has no findings and an unknown overall`() {
        assertEquals(DietReport(UNKNOWN, emptyList()), DietChecker.check(DietProfile(), facts("water, sugar, salt")))
    }

    @Test fun `one finding per concern, worst first`() {
        val profile = DietProfile(setOf(FISH, MILK, GLUTEN), setOf(VEGAN), setOf("corn"))
        val r = DietChecker.check(profile, facts("oats, water, butter, salt"))
        assertEquals(CONFLICT, r.overall)
        assertEquals(5, r.findings.size)
        assertEquals(5, r.findings.map { it.concern }.toSet().size)
        assertEquals(r.findings.map { it.verdict }.sortedDescending(), r.findings.map { it.verdict })
        assertEquals(NOTHING_FOUND, DietChecker.check(profile, facts("rice, water, salt")).overall)
    }

    @Test fun `evidence is short and readable`() {
        assertEquals("skimmed milk powder", finding(MILK, facts("sugar, skimmed milk powder 8,7%, salt")).evidence)
        assertEquals("whey powder", finding(MILK, facts("SUGAR, WHEY POWDER* (2.5%), SALT")).evidence)
        assertEquals("butter", finding(MILK, facts("sugar, 12% butter, salt")).evidence)
        val long = finding(MILK, facts("water, contains 2% or less of the following dried and very finely ground organic skimmed milk powder from local farms in the north, salt")).evidence
        assertTrue(long, "milk" in long && long.length <= 60)
        val may = finding(MILK, facts("sugar, salt. Made in a facility that also processes tree nuts, peanuts, wheat, soy, eggs, and milk.")).evidence
        assertTrue(may, "milk" in may && may.length <= 80)
    }

    // Label photos

    @Test fun `a photo without a sentence end is never nothing found`() {
        assertEquals(NOTHING_FOUND, finding(MILK, photo("sugar, water, palm oil, salt.")).verdict)
        for (t in listOf("sugar, water, palm oil, salt", "sugar, water, palm oil,", "sugar, water, palm oil …", "sugar, water, (palm oil", "sugar, water...")) {
            val f = finding(MILK, photo(t))
            assertEquals(t, UNKNOWN, f.verdict)
            assertEquals(t, "Part of the list may be missing", f.evidence)
        }
    }

    @Test fun `a photo tolerates one misread character in allergen words`() {
        for (t in listOf("wheal flour", "whcat flour", "peanuls", "a1monds", "haze1nuts", "cheesc", "soybcan oil", "barleg", "casetn", "crearn", "rnilk", "m1lk", "MlLK", "5oybcan oil", "whcy powder", "wbey powder", "cgg whites", "ryc flour")) {
            val r = DietChecker.check(DietProfile(allergens = Allergen.entries.toSet()), photo("sugar, water, $t, salt."))
            assertTrue("$t -> ${r.overall}", r.overall >= MAY_CONTAIN)
        }
        assertEquals(NOTHING_FOUND, finding(GLUTEN, facts("sugar, water, wheal bits, salt")).verdict)
    }

    @Test fun `every single-character misreading of a main allergen word is noticed on a photo`() {
        val words = mapOf(
            MILK to "butter cream cheese yogurt yoghurt casein caseinate lactose dairy buttermilk cheddar mozzarella parmesan",
            EGGS to "albumen mayonnaise meringue ovalbumin", PEANUTS to "peanut peanuts groundnut",
            TREE_NUTS to "almond almonds hazelnut hazelnuts walnut walnuts cashew cashews pecan pecans pistachio pistachios macadamia praline marzipan chestnut",
            SOY to "soybean soybeans edamame tempeh tamari", GLUTEN to "wheat barley malted spelt semolina couscous triticale farro kamut bulgur seitan durum gluten",
            FISH to "anchovy anchovies salmon sardine sardines mackerel haddock", CRUSTACEANS to "shrimp prawn prawns lobster crayfish crustacean crustaceans shellfish",
            MOLLUSCS to "oyster oysters mussel mussels squid scallop scallops mollusc molluscs", SESAME to "sesame tahini halva",
            MUSTARD to "mustard", CELERY to "celery celeriac", LUPIN to "lupin", SULPHITES to "sulphite sulphites sulfite sulfites metabisulfite",
        )
        val missed = ArrayList<String>()
        var tried = 0
        for ((allergen, list) in words) for (word in list.split(" ")) for (i in word.indices) {
            val before = word.substring(0, i)
            val after = word.substring(i + 1)
            for (misread in listOf("${before}x$after", "${before}e$after", before + after, "${before}t${word[i]}$after")) {
                if (misread == word || Vocabulary.isKnown(misread)) continue
                tried++
                if (finding(allergen, photo("water, sugar, $misread, salt.")).verdict < MAY_CONTAIN) missed += misread
            }
        }
        assertTrue("$tried", tried > 1500)
        assertEquals(emptyList<String>(), missed)
    }

    @Test fun `ordinary words one letter away from an allergen are not misread as one`() {
        val r = DietChecker.check(
            DietProfile(allergens = Allergen.entries.toSet()),
            photo("tomato paste, lactase, bitter orange, broad beans, corn starch, pea protein, thickener, money, grill spice, " +
                "glucono delta-lactone, spent vanilla pods, 2% daily value, cocoa bulter, colour (110), sea sall, cocoa processed with alkoli."),
        )
        assertEquals(r.findings.filter { it.verdict > UNKNOWN }.toString(), 0, r.findings.count { it.verdict > UNKNOWN })
    }

    @Test fun `an unreadable word before flour on a photo may be a gluten grain`() {
        assertEquals(MAY_CONTAIN, finding(GLUTEN, photo("water, dough (whcot flour, sugar, butter), salt.")).verdict)
        assertEquals(NOTHING_FOUND, finding(GLUTEN, photo("water, teff flour, rice flour, potato flour, salt.")).verdict)
    }

    @Test fun `corn read as com is still corn`() {
        assertEquals(CONFLICT, findingForWord("corn", photo("water, com starch, salt.")).verdict)
        assertEquals(NOTHING_FOUND, finding(GLUTEN, photo("water, com flour, salt.")).verdict)
    }

    @Test fun `a misread look-alike still protects the plain word`() {
        assertEquals(NOTHING_FOUND, finding(MILK, photo("water, c0conut milk, salt.")).verdict)
    }
}
