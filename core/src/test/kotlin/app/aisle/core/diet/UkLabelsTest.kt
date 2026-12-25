package app.aisle.core.diet

import app.aisle.core.diet.Allergen.*
import app.aisle.core.diet.Diet.VEGAN
import app.aisle.core.diet.Diet.VEGETARIAN
import app.aisle.core.diet.Verdict.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wording and foods found on packs sold in Northern Ireland and the rest of the UK. */
class UkLabelsTest {
    private fun assertAfterList(allergen: Allergen, expected: Verdict, vararg sentences: String) {
        val wrong = sentences.map { it to finding(allergen, facts("Rice, sugar, salt. $it")) }.filter { it.second.verdict != expected }
        assertEquals("expected $expected", emptyList<String>(), wrong.map { "${it.first} -> ${it.second.verdict} (${it.second.evidence})" })
    }

    // The line under nearly every list

    private val boldLines = arrayOf(
        "For allergens, including cereals containing gluten, see ingredients in bold.",
        "Allergy advice: For allergens, including Cereals containing Gluten, see ingredients in BOLD.",
        "ALLERGY ADVICE FOR ALLERGENS INCLUDING CEREALS CONTAINING GLUTEN SEE INGREDIENTS IN BOLD.",
        "Allergy advice: for allergens, including cereals containing gluten, see ingredients highlighted in bold.",
        "For cereals containing gluten, see ingredients in bold.",
        "For allergens, see ingredients in bold, including cereals containing gluten.",
        "Allergens (including cereals containing gluten) are shown in capitals.",
    )

    @Test fun `the line pointing to the bold ingredients names no allergen`() {
        assertAfterList(GLUTEN, NOTHING_FOUND, *boldLines)
        assertAfterList(MILK, NOTHING_FOUND, *boldLines)
        for (line in boldLines) assertEquals(line, NOTHING_FOUND, finding(GLUTEN, photo("Rice, sugar, salt. $line")).verdict)
    }

    @Test fun `the gluten the list names is still found next to that line`() {
        val f = finding(GLUTEN, facts("Rice, barley malt extract, salt. ${boldLines[0]}"))
        assertEquals(CONFLICT, f.verdict)
        assertEquals("barley malt extract", f.evidence)
        assertAfterList(GLUTEN, MAY_CONTAIN, "${boldLines[0]} May also contain wheat.", "May also contain cereals containing gluten. For allergens, see ingredients in bold.")
    }

    @Test fun `a statement about cereals containing gluten still counts`() {
        assertAfterList(GLUTEN, CONFLICT,
            "Contains cereals containing gluten.", "Contains: Cereals containing Gluten, Milk.", "Contains wheat and other cereals containing gluten.",
            "Contains milk and cereals containing gluten. For allergens, see ingredients in bold.",
            "Contains cereals containing gluten, see ingredients in bold.")
        assertAfterList(GLUTEN, MAY_CONTAIN, "May also contain other cereals containing gluten.", "Made in a factory that handles cereals containing gluten.")
    }

    @Test fun `all fourteen allergens under their official names`() {
        val names = "Celery, Cereals containing gluten, Crustaceans, Eggs, Fish, Lupin, Milk, Molluscs, Mustard, Nuts, Peanuts, Sesame seeds, Soya, Sulphur dioxide"
        val all = DietProfile(allergens = Allergen.entries.toSet())
        val contains = DietChecker.check(all, facts("Rice, sugar, salt. Contains: $names."))
        assertEquals(emptyList<Finding>(), contains.findings.filter { it.verdict != CONFLICT })
        val may = DietChecker.check(all, facts("Rice, sugar, salt. May also contain $names."))
        assertEquals(emptyList<Finding>(), may.findings.filter { it.verdict != MAY_CONTAIN })
    }

    // Marked allergens

    @Test fun `underscores around allergens do not get in the way`() {
        assertEach(GLUTEN, CONFLICT, "_wheat_ flour", "_WHEAT_flour", "fortified _wheat_ flour (_wheat_ flour, iron)")
        assertEach(MILK, CONFLICT, "skimmed _MILK_ powder", "_Milk_", "whey powder (_milk_)", "__milk__")
        assertEach(SOY, CONFLICT, "emulsifier (_soya_ lecithin)", "_soy_beans")
        assertEquals("skimmed milk powder", finding(MILK, facts("Sugar, skimmed _milk_ powder, salt")).evidence)
    }

    @Test fun `a marked word that cannot be read prevents nothing found`() {
        for (marked in listOf("_whear_ flour", "_ffsh_", "_mjölk_")) {
            val f = finding(PEANUTS, facts("Water, sugar, $marked, salt"))
            assertEquals(marked, UNKNOWN, f.verdict)
            assertTrue(f.evidence, marked.substringAfter('_').substringBefore('_') in f.evidence)
        }
        assertEach(PEANUTS, NOTHING_FOUND, "_wheat_ flour", "_rapeseed oil_", "_organic coconut_", "_milk_ (5%)")
    }

    @Test fun `flour fortified the way British wheat flour is by law may contain gluten`() {
        assertEach(GLUTEN, MAY_CONTAIN,
            "flour (calcium carbonate, iron, niacin, thiamin)", "wheak flour (with calcium carbonate, iron, niacin, thiamin)", "fortified flour [flour, calcium carbonate, iron, thiamine, nicotinic acid]",
            "breaded coating (flour, water, salt, yeast)", "batter (flour, calcium carbonate, iron, niacin, thiamin, water)")
        assertEach(GLUTEN, NOTHING_FOUND, "batter (rice flour, maize starch, salt, water)", "gluten free flour (rice, potato, tapioca, maize)", "rice flour (rice, calcium carbonate, iron, niacin, thiamin)")
    }

    @Test fun `flour with an unreadable grain may contain gluten`() {
        assertEach(GLUTEN, MAY_CONTAIN, "whear flour", "wneat flour", "heat flour", "strong bakers flour")
        assertEach(GLUTEN, NOTHING_FOUND, "gram flour", "urid flour", "jowar flour", "chickpea flour", "tapioca flour", "maize flour")
    }

    // Warnings

    @Test fun `British wordings of may contain`() = assertAfterList(TREE_NUTS, MAY_CONTAIN,
        "May also contain nuts.", "May occasionally contain nuts.", "Nuts may also be present.",
        "Not suitable for nut allergy sufferers.", "Not suitable for people with a nut allergy.", "Unsuitable for nut allergy sufferers.",
        "May not be suitable for nut allergy sufferers.", "Not suitable nut allergy sufferers.", "Not for those with a nut allergy.",
        "Not recommended for nut allergy sufferers.",
        "Made in a factory that handles nuts.", "Made in a bakery that uses nuts.", "Packed in an environment where nuts are handled.",
        "Our kitchen also handles nuts.", "We use nuts in our factory.", "We also use nuts.", "Nuts are handled on this site.", "Packed at locations where nuts are present.",
        "Made on a line that also handles nuts.", "Made in our chocolaterie which also handles nuts.")

    @Test fun `no promise of being free from something is a warning, not a claim`() = assertAfterList(TREE_NUTS, MAY_CONTAIN,
        "We cannot guarantee nut free.", "We cannot guarantee _nut_ free.", "We cannot guarantee nut-free.", "Factory: cannot guarantee nut free.",
        "We cannot guarantee that this product is free from nuts.", "Cannot guarantee nut free.", "Cannot be guaranteed nut free.",
        "This product is not guaranteed to be free from nuts.",
        "Recipe: No nuts. Ingredients: Cannot guarantee nut free. Factory: Made in a nut free area, but nuts used elsewhere.")

    @Test fun `the long statement on in-store bakery packs warns about everything it names`() {
        val f = facts(
            "Wheat Flour, Water, Yeast, Salt. Products from our in store bakery are not suitable for customers with an allergy to Cereals containing gluten " +
                "(Wheat, Rye, Barley, Oats, Spelt, Kamut), Egg, Peanut, Soya, Milk, Nuts, Celery, Mustard, Sesame or Sulphites due to the way these products are prepared.",
        )
        for (a in listOf(EGGS, PEANUTS, SOY, MILK, TREE_NUTS, CELERY, MUSTARD, SESAME, SULPHITES)) assertEquals("$a", MAY_CONTAIN, finding(a, f).verdict)
        assertEquals(CONFLICT, finding(GLUTEN, f).verdict)
        assertEquals(NOTHING_FOUND, finding(FISH, f).verdict)
    }

    @Test fun `a warning at the start does not swallow the list after it`() {
        val heading = facts("May contain traces of sesame or milk, ingredients reconstituted potato (82%) (water, potato flakes), fortified wheat flour, egg")
        assertEquals(MAY_CONTAIN, finding(SESAME, heading).verdict)
        assertEquals(CONFLICT, finding(GLUTEN, heading).verdict)
        val sufferers = facts("Not suitable for nut allergy sufferers Sugar, dried whole milk, cocoa butter, wheat flour, salt")
        assertEquals(MAY_CONTAIN, finding(TREE_NUTS, sufferers).verdict)
        assertEquals(CONFLICT, finding(MILK, sufferers).verdict)
        val both = facts("Rice, salt. Not suitable for nut allergy sufferers or those with an allergy to milk or egg")
        for (a in listOf(TREE_NUTS, MILK, EGGS)) assertEquals("$a", MAY_CONTAIN, finding(a, both).verdict)
        val filling = facts("May also contain nuts, (23%) vanilla flavoured filling (icing sugar, vegetable oils (palm, rapeseed), water), sugar, dried egg, salt")
        assertEquals(MAY_CONTAIN, finding(TREE_NUTS, filling).verdict)
        assertEquals(CONFLICT, finding(EGGS, filling).verdict)
    }

    // Free from

    @Test fun `free from lists that go on to other claims`() {
        val claims = arrayOf(
            "FREE FROM: GLUTEN, WHEAT, MILK, NUTS AND ARTIFICIAL FLAVOURS, COLOURS AND PRESERVATIVES.",
            "Free from dairy, soya, gluten, lactose, nuts, artificial preservatives.",
            "No gluten, milk, nuts, artificial colours or GM ingredients.",
            "Not made with gluten, milk or nuts.",
        )
        for (a in arrayOf(GLUTEN, MILK, TREE_NUTS)) assertAfterList(a, NOTHING_FOUND, *claims)
    }

    @Test fun `a list that starts with other claims never clears an ingredient`() {
        assertEquals(CONFLICT, finding(MILK, facts("Rice, sugar, contains no artificial colours, milk, salt")).verdict)
        assertEquals(CONFLICT, finding(MILK, facts("Rice, salt. No artificial colours or flavours, milk.")).verdict)
    }

    @Test fun `gluten free in the languages of imported packs`() =
        assertEach(GLUTEN, NOTHING_FOUND, "glutenvrij", "glutenfri", "glutenfritt", "bezglutenowy", "glutenfrei", "buck wheat")

    // Foods

    @Test fun `British foods made with wheat`() {
        assertEach(GLUTEN, CONFLICT, "rusk", "wheat rusk", "wheaten bread", "wholemeal flour", "strong white flour", "plain flour", "self-raising flour", "atta", "semolina", "malt vinegar", "breadcrumbs")
        assertEach(GLUTEN, MAY_CONTAIN,
            "soda farls", "potato farls", "soda bread", "potato bread", "Veda", "Veda bread", "vegetable roll", "pasties", "Yorkshire puddings", "crumpets", "scones", "naan", "pitta",
            "chapati", "shortbread", "puff pastry", "tortilla", "digestive biscuits", "black pudding", "haggis", "fusilli", "penne", "tagliatelle", "ciabatta", "shortcrust pastry", "sponge fingers",
            "ale", "stout", "lager")
        assertEach(GLUTEN, NOTHING_FOUND,
            "corn tortilla", "ginger ale", "rice vermicelli", "chocolate vermicelli", "rice cakes", "gluten free rusk", "corn cakes", "yorkshire pudding (rice flour, egg, milk, salt)",
            "breadcrumbs (rice flour, gram flour, dextrose, salt)", "rusk (rice flour, maize starch, salt)")
    }

    @Test fun `British dairy foods`() {
        assertEach(MILK, CONFLICT,
            "Red Leicester", "Double Gloucester", "Wensleydale", "Caerphilly", "Stilton", "Lancashire cheese", "regato", "Grana Padano", "Parmigiano-Reggiano", "Roquefort", "Comté",
            "fromage frais", "crème fraîche", "clotted cream", "butteroil", "quark", "buttermilk")
        assertEach(MILK, MAY_CONTAIN, "champ", "fudge", "Yorkshire puddings", "custard", "toffee")
        assertEach(MILK, NOTHING_FOUND, "salad cream", "vegetable ghee", "coconut yoghurt", "soya yogurt", "cream crackers", "vegan mozzarella", "vegan ice cream",
            "dairy free alternative to cheddar cheese", "coconut oil alternative to mozzarella", "plant-based alternative to cream cheese", "coco butter")
    }

    @Test fun `mayonnaise and other British foods made with egg`() {
        assertEach(EGGS, CONFLICT, "mayonnaise", "free range egg", "pasteurised egg yolk", "mayonnaise (rapeseed oil, water, pasteurised egg, salt)")
        assertEach(EGGS, MAY_CONTAIN, "salad cream", "lemon curd", "quiche", "Yorkshire puddings", "tartare sauce", "coleslaw", "royal icing",
            "mayonnaise (rapeseed oil, water, vinegar, salt)")
    }

    @Test fun `chocolate eggs are not eggs`() {
        assertEach(EGGS, NOTHING_FOUND, "milk chocolate egg (sugar, milk, cocoa butter, cocoa mass)", "mini eggs (sugar, milk, cocoa butter, cocoa mass)")
        assertEach(EGGS, MAY_CONTAIN, "milk chocolate egg", "Easter egg", "mini eggs", "creme egg")
        assertEach(EGGS, CONFLICT, "dark chocolate egg white powder")
    }

    @Test fun `fish on British counters`() {
        assertEach(FISH, CONFLICT, "pilchards", "whiting", "coley", "whitebait", "kippers", "skate", "turbot", "sea bream", "monkfish", "taramasalata", "smoked haddock", "Alaska pollock")
        assertEach(FISH, NOTHING_FOUND, "vegan fish fingers", "fish-free fillets")
    }

    @Test fun `meat by its British names is not vegetarian`() {
        assertEach(VEGETARIAN, CONFLICT,
            "gammon", "beef dripping", "dripping", "steak", "mince", "rashers", "lardons", "black pudding", "white pudding", "haggis", "faggots", "saveloy", "chipolatas", "pastrami", "nduja", "meatballs", "oxtail")
        assertEach(VEGETARIAN, MAY_CONTAIN, "vegetable roll")
        assertEach(VEGETARIAN, NOTHING_FOUND,
            "soya mince", "mince pies", "meat-free mince", "vegan steak", "cauliflower steak", "vegetarian black pudding", "lambs lettuce", "plant-based burger", "jackfruit pepperoni",
            "meat free sausage", "vegetable suet")
    }

    @Test fun `flavours named after a food may not contain it`() {
        assertEach(CRUSTACEANS, MAY_CONTAIN, "prawn cocktail flavour", "prawn cocktail seasoning")
        assertEach(CRUSTACEANS, NOTHING_FOUND, "prawn cocktail flavour seasoning (sugar, salt, citric acid, onion powder)")
        assertEach(VEGETARIAN, MAY_CONTAIN, "smoky bacon flavour", "roast chicken flavour seasoning", "beef flavouring", "BBQ pork rib flavour")
        assertEach(VEGETARIAN, NOTHING_FOUND, "smoky bacon flavour seasoning (sugar, salt, yeast extract, onion powder)")
        assertEach(MILK, MAY_CONTAIN, "cheese flavour", "sour cream and chive flavour seasoning")
        assertEach(MILK, CONFLICT, "natural butter flavouring", "cheese flavour seasoning (cheese powder, salt, sugar, onion)", "cheese with garlic flavour", "butter (milk) flavour")
        assertEach(VEGETARIAN, CONFLICT, "natural chicken flavouring", "chicken with lemon flavour")
        assertEach(GLUTEN, CONFLICT, "barley malt flavouring")
        assertEach(MUSTARD, CONFLICT, "mustard flavouring", "mustard seed flavouring")
        assertEach(CELERY, CONFLICT, "celery flavouring")
    }

    @Test fun `a meat flavour made with unnamed flavourings may come from meat`() {
        // The law makes packs name allergens in a flavouring, but not meat.
        val crisps = facts("Potatoes, sunflower oil, beef flavour (natural flavouring, sugar, salt, onion powder), salt")
        assertEquals(MAY_CONTAIN, finding(VEGETARIAN, crisps).verdict)
        val plain = facts("Potatoes, sunflower oil, smoky bacon flavour (yeast extract, sugar, salt, onion powder), salt")
        assertEquals(NOTHING_FOUND, finding(VEGETARIAN, plain).verdict)
        val prawn = facts("Potatoes, sunflower oil, prawn cocktail flavour (flavouring, sugar, salt, onion powder), salt")
        assertEquals(NOTHING_FOUND, finding(CRUSTACEANS, prawn).verdict)
    }

    @Test fun `sulphur whose second half is damaged may be sulphur dioxide`() {
        assertEach(SULPHITES, MAY_CONTAIN, "coconut (sulphur)", "preservative: sulphur dionide", "sulphur dioxyde")
        assertEach(SULPHITES, NOTHING_FOUND, "ferrous sulphate", "zinc sulphate")
    }

    @Test fun `sulphites and the caramel named after them`() {
        assertEach(SULPHITES, CONFLICT, "preservative: sulphur dioxide", "sodium metabisulphite", "potassium metabisulphate", "sulphites")
        assertEach(SULPHITES, MAY_CONTAIN, "colour (sulphite ammonia caramel)", "caustic sulphite caramel")
    }

    @Test fun `mushrooms named after nuts and shellfish`() {
        assertEach(TREE_NUTS, NOTHING_FOUND, "mushrooms (white, chestnut, oyster)", "chestnut and oyster mushrooms", "mixed mushrooms (chestnut mushrooms, shiitake)", "almond mushroom")
        assertEach(MOLLUSCS, NOTHING_FOUND, "mushrooms (white, chestnut, oyster)", "king oyster", "abalone mushrooms", "oyster and shiitake mushrooms")
        assertEach(TREE_NUTS, CONFLICT, "chestnut and mushroom stuffing")
        assertEach(MOLLUSCS, CONFLICT, "oysters")
    }

    // Diets

    @Test fun `claims about meat are read like claims about allergens`() {
        for (t in listOf("Free from gelatine.", "Contains no meat.", "Gelatine free.", "Free from milk and pork fats.")) {
            assertEquals(t, NOTHING_FOUND, finding(VEGETARIAN, facts("Rice, sugar, salt. $t")).verdict)
        }
        assertEach(VEGETARIAN, NOTHING_FOUND, "gelatine-free", "vitamin C which contributes to normal collagen formation")
        assertEach(VEGETARIAN, CONFLICT, "free range chicken", "gelatine")
        assertEach(VEGAN, NOTHING_FOUND, "no honey")
        assertEach(VEGETARIAN, CONFLICT, "beef collagen casing")
        assertEach(VEGETARIAN, NOTHING_FOUND, "sausage casing (sodium alginate)")
    }

    @Test fun `a word to avoid in a free from claim is not in the product`() {
        for (t in listOf("No palm oil.", "Free from palm oil.", "Palm oil free.", "Contains no palm oil.")) {
            assertEquals(t, NOTHING_FOUND, findingForWord("palm oil", facts("Rice, sugar, salt. $t")).verdict)
        }
        assertEquals(CONFLICT, findingForWord("palm oil", facts("Rice, no added sugar, palm oil, salt")).verdict)
        assertEquals(CONFLICT, findingForWord("sugar", facts("Rice, sugar free chocolate, sugar, salt")).verdict)
    }

    @Test fun `statements for people with coeliac disease`() {
        assertAfterList(GLUTEN, CONFLICT, "Not suitable for coeliacs.", "Unsuitable for coeliacs.", "Not suitable for people with coeliac disease.")
        assertAfterList(GLUTEN, NOTHING_FOUND, "Suitable for coeliacs.", "Suitable for vegetarians and coeliacs.", "Suitable for people with coeliac disease.")
    }

    @Test fun `plants and packaging that share a name with meat are vegetarian`() {
        assertEach(VEGETARIAN, NOTHING_FOUND, "marshmallow root", "marshmallow root extract", "pea protein mince (water, pea protein)", "tofu nduja", "chicken egg white powder", "free range chicken eggs", "Quorn mince")
        assertEach(VEGETARIAN, MAY_CONTAIN, "marshmallows")
        val casing = "Water, mushroom, pea protein, salt. Sausages filled into sodium alginate casings."
        assertEquals(MAY_CONTAIN, finding(VEGETARIAN, facts(casing)).verdict)
        assertEquals(CONFLICT, finding(VEGETARIAN, facts("Pork (90%), water, salt. Sausages filled into sodium alginate casings.")).verdict)
        assertEach(EGGS, CONFLICT, "chicken egg white powder")
    }

    @Test fun `flours that are named after neither a grain nor wheat`() {
        assertEach(GLUTEN, NOTHING_FOUND, "carob germ flour", "maize polenta flour", "grain-free flour", "gram pulse flour", "moong dall flour", "chickpea and rice flour")
        assertEach(TREE_NUTS, CONFLICT, "hazels", "roasted hazels")
        assertEach(TREE_NUTS, NOTHING_FOUND, "witch hazel")
    }
}
