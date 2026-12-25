package app.aisle.core.quality

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdditivesTest {
    private fun names(text: String) = Additives.fromIngredients(text).map { it.name }
    private fun artificial(text: String) = Additives.fromIngredients(text).filter { it.isArtificial }.map { it.name }

    // Looking up a tag

    @Test fun `a color tag gets its name`() {
        assertEquals(Additive("Allura Red (E129)", "artificial colour", true), Additives.find("en:e129"))
        assertEquals("tartrazine (E102)", Additives.find("en:e102")?.name)
        assertEquals("Brilliant Blue (E133)", Additives.find("en:e133")?.name)
    }

    @Test fun `citric acid says what it does and is not artificial`() =
        assertEquals(Additive("citric acid (E330)", "sharpens taste", false), Additives.find("en:e330"))

    @Test fun `a numbered variant is the same additive as its parent`() {
        assertEquals(Additives.find("en:e322"), Additives.find("en:e322i"))
        assertEquals(Additives.find("en:e160b"), Additives.find("en:e160bii"))
        assertEquals(Additives.find("en:e960"), Additives.find("en:e960a"))
    }

    @Test fun `letters that name a different additive are kept apart`() {
        assertEquals("annatto (E160b)", Additives.find("en:e160b")?.name)
        assertEquals("beta-carotene (E160a)", Additives.find("en:e160a")?.name)
        assertEquals("beta-carotene (E160a)", Additives.find("en:e160ai")?.name)
    }

    @Test fun `tags are read in any case, with or without the language`() {
        for (tag in listOf("e129", "E129", " en:E129 ", "e-129", "E 129")) assertEquals(tag, "Allura Red (E129)", Additives.find(tag)?.name)
    }

    @Test fun `an unknown number is shown as the number`() =
        assertEquals(Additive("E9999", "food additive", false), Additives.find("en:e9999"))

    @Test fun `something that is not an additive tag finds nothing`() {
        for (tag in listOf("", "  ", "en:", "en:sugar", "e", "en:e", "e12", "banana")) assertNull(tag, Additives.find(tag))
    }

    @Test fun `every additive in twenty or more US products has a plain name and purpose`() {
        for (tag in COMMON_US_TAGS) {
            val found = Additives.find(tag)
            assertNotNull(tag, found)
            assertFalse("$tag has no plain name", Regex("""[Ee]\d+.*""").matches(found!!.name))
            assertFalse("$tag has no purpose", found.purpose == "food additive" || found.purpose.isBlank())
        }
    }

    @Test fun `synthetic colors, sweeteners and preservatives are artificial`() {
        val tags = listOf(
            "e102", "e110", "e127", "e129", "e132", "e133", "e143", "e950", "e951", "e954", "e955", "e961", "e969",
            "e319", "e320", "e321", "e310", "e211", "e202", "e250", "e220", "e223", "e282", "e385",
        )
        for (tag in tags) assertTrue(tag, Additives.find(tag)!!.isArtificial)
    }

    @Test fun `vitamins, minerals, gums and plant extracts are not artificial`() {
        val tags = listOf(
            "e300", "e306", "e330", "e322", "e440", "e415", "e412", "e410", "e407", "e500", "e160b", "e162", "e960", "e170",
            "e101", "e341", "e100", "e406",
        )
        for (tag in tags) assertFalse(tag, Additives.find(tag)!!.isArtificial)
    }

    // Names printed on US labels

    @Test fun `every way of printing a color number is read`() {
        val ways = listOf(
            "Red 40", "Red #40", "red no. 40", "RED NO.40", "FD&C Red No. 40", "FD&C RED #40", "Red 40 Lake", "Red Lake #40",
            "F.D.&C. Red No. 40", "fd and c red 40 aluminum lake", "Red#40", "Red40", "red dye 40", "Allura Red", "E129",
        )
        for (way in ways) assertEquals(way, listOf("Allura Red (E129)"), names("sugar, $way, salt"))
    }

    @Test fun `color numbers that share one color word are all read`() {
        assertEquals(listOf("tartrazine (E102)", "Sunset Yellow (E110)"), names("salt, yellow #5 and #6"))
        assertEquals(listOf("tartrazine (E102)", "Sunset Yellow (E110)"), names("salt, Yellow 5 & 6 Lake"))
        assertEquals(listOf("tartrazine (E102)", "Sunset Yellow (E110)"), names("salt, yellows 5, 6"))
        assertEquals(listOf("erythrosine (E127)", "Allura Red (E129)"), names("Red 3 & 40"))
        assertEquals(listOf("Brilliant Blue (E133)", "Indigo Carmine (E132)"), names("Blue 1 & 2 Lake."))
    }

    @Test fun `a percentage after a color is not another color`() =
        assertEquals(listOf("tartrazine (E102)"), names("yellow 5, 6% cream"))

    @Test fun `yellow 5 lake is Yellow 5`() = assertEquals(listOf("tartrazine (E102)"), names("Yellow 5 Lake"))

    @Test fun `preservative initials are read`() =
        assertEquals(listOf("BHA (E320)", "BHT (E321)", "TBHQ (E319)"), names("beef, BHA, BHT, soybean oil with TBHQ added to protect flavor"))

    @Test fun `natural and artificial flavors are two entries`() {
        assertEquals(
            listOf(Additive("artificial flavour", "added flavour", true), Additive("natural flavour", "added flavour", false)),
            Additives.fromIngredients("sugar, natural and artificial flavors, salt"),
        )
        for (way in listOf("Natural & Artificial Flavor", "artificial and natural flavors", "natural and artificial vanilla flavor", "flavors (natural and artificial)"))
            assertEquals(way, listOf("artificial flavour", "natural flavour"), names(way))
    }

    @Test fun `a natural flavor of something is a natural flavor`() {
        for (way in listOf("natural hickory smoke flavor", "Natural Flavoring", "organic natural flavors", "natural lemon flavor with other natural flavors"))
            assertEquals(way, listOf("natural flavour"), names(way))
    }

    @Test fun `natural color next to artificial flavor does not make a natural flavor`() =
        assertEquals(listOf("artificial flavour", "annatto (E160b)"), names("natural color annatto and artificial flavor"))

    @Test fun `vanillin explained as an artificial flavor is one entry`() {
        for (way in listOf("vanillin (an artificial flavor)", "vanillin [artificial flavor]", "vanillin - an artificial flavor", "vanillin, an artificial flavor", "artificial flavor (vanillin)", "vanillin: an artificial flavor"))
            assertEquals(way, listOf(Additive("vanillin", "artificial vanilla flavour", true)), Additives.fromIngredients("sugar, $way"))
    }

    @Test fun `artificial colors are listed by name when the label names them`() {
        assertEquals(listOf("Allura Red (E129)", "Brilliant Blue (E133)"), names("artificial colors (Red 40, Blue 1)"))
        assertEquals(listOf("artificial colour"), names("sugar, artificial colors"))
        assertEquals(listOf("artificial flavour", "artificial colour"), names("sugar, artificial flavors and colors").sortedDescending())
    }

    @Test fun `modified starch is read in either word order`() {
        for (way in listOf("modified corn starch", "modified food starch", "food starch-modified", "Food Starch - Modified (corn)", "modified cornstarch", "cornstarch-modified", "modified tapioca starch", "modified corn and tapioca starch"))
            assertEquals(way, listOf("modified starch"), names("water, $way"))
    }

    @Test fun `everyday additives keep their label order`() =
        assertEquals(
            listOf("lecithin (E322)", "mono- and diglycerides (E471)", "xanthan gum (E415)", "guar gum (E412)", "bicarbonate of soda (E500)"),
            names("sugar, soy lecithin (an emulsifier), mono - and diglycerides, xanthan and guar gums, baking soda"),
        )

    @Test fun `artificial ones come first and otherwise keep their order`() =
        assertEquals(
            listOf("Allura Red (E129)", "BHT (E321)", "citric acid (E330)", "pectin (E440)"),
            names("citric acid, pectin, Red 40, BHT added to packaging material to preserve freshness"),
        )

    @Test fun `the same additive under two names is listed once`() {
        assertEquals(listOf("lecithin (E322)"), names("soy lecithin, sunflower lecithin, lecithin, E322"))
        assertEquals(listOf("bicarbonate of soda (E500)"), names("baking soda, sodium bicarbonate, bicarbonate of soda"))
        assertEquals(listOf("vitamin C (E300)"), names("vitamin C (ascorbic acid)"))
    }

    // Context

    @Test fun `vitamin C is a vitamin and not a preservative`() {
        val vitaminC = Additives.fromIngredients("vitamin C (ascorbic acid)").single()
        assertFalse(vitaminC.isArtificial)
        assertTrue(vitaminC.purpose, vitaminC.purpose.startsWith("vitamin"))
    }

    @Test fun `what a label says it leaves out is not listed`() {
        val claims = listOf(
            "no artificial flavors", "Contains no BHT.", "contains no BHA, BHT or TBHQ", "No artificial colors, flavors or preservatives",
            "no artificial flavors, colors, and sweeteners.", "without artificial colors", "free of artificial flavors", "MSG-free", "BHT free",
            "does not contain aspartame", "no MSG added", "no added msg", "no salt, sugar, or MSG added", "zero artificial sweeteners",
            "never any artificial colors", "no sodium nitrite added", "No high fructose corn syrup, Red 40, or artificial flavors",
        )
        for (claim in claims) assertEquals(claim, emptyList<String>(), names("oats, salt. $claim"))
    }

    @Test fun `what follows a left-out ingredient is still listed`() {
        assertEquals(listOf("citric acid (E330)"), names("no salt added tomatoes, citric acid, salt"))
        assertEquals(listOf("citric acid (E330)"), names("tomatoes (no salt added), citric acid"))
        assertEquals(listOf("lecithin (E322)", "lactic acid (E270)"), names("natural extract (no msg, no alcohol, no gluten), soy lecithin, lactic acid"))
        assertEquals(listOf("sucralose (E955)"), names("no sugar added, sucralose"))
        assertEquals(listOf("sucralose (E955)"), names("zero calorie sweetener (sucralose)"))
        assertEquals(listOf("Allura Red (E129)"), names("No artificial flavors. Contains Red 40."))
        assertEquals(listOf("citric acid (E330)"), names("not from concentrate orange juice, citric acid"))
        assertEquals(listOf("BHT (E321)"), names("no artificial colors but contains BHT"))
    }

    @Test fun `non-GMO and fat-free do not cancel the ingredient they describe`() {
        assertEquals(listOf("lecithin (E322)"), names("non-GMO soy lecithin"))
        assertEquals(listOf("carrageenan (E407)"), names("fat free milk, carrageenan"))
        assertEquals(listOf("lecithin (E322)"), names("gluten free soy lecithin"))
        assertEquals(listOf("sucralose (E955)"), names("sucralose (non nutritive sweetener)"))
    }

    @Test fun `nitrites that occur naturally in celery are not an additive`() =
        assertEquals(
            emptyList<String>(),
            names("pork, sea salt, celery powder. No nitrates or nitrites added except for those naturally occurring in celery powder"),
        )

    @Test fun `only curing salts and sulfites can be there by nature`() =
        assertEquals(listOf("erythritol (E968)", "monk fruit"), names("sparkling water, naturally occurring erythritol, monk fruit"))

    @Test fun `a no does not reach far into the words that follow`() =
        assertEquals(listOf("lecithin (E322)"), names("do not use if bag is torn or open other product information soy lecithin, sucrose"))

    @Test fun `riboflavin is a color only where the label says so`() {
        assertEquals(listOf("vitamin B2 (E101)"), names("popping corn, salt, riboflavin (color)"))
        assertEquals(emptyList<String>(), names("wheat flour, niacin, riboflavin"))
    }

    @Test fun `sulfites are listed when they are an ingredient and not when they are an allergen note`() {
        assertEquals(listOf("sulphites"), artificial("dried apricots, sulfites (to preserve color)"))
        assertEquals(emptyList<String>(), names("grapes. Contains sulfites."))
        assertEquals(emptyList<String>(), names("wine with naturally occurring sulfites"))
        assertEquals(listOf("sulphur dioxide (E220)"), artificial("dried apricots, sulphur dioxide. Contains: sulfites"))
    }

    @Test fun `ingredients after contains two percent or less are listed`() =
        assertEquals(listOf("BHT (E321)", "lecithin (E322)"), names("Flour. Contains 2% or less of: soy lecithin, BHT."))

    @Test fun `color from beets is not artificial`() {
        val beet = Additives.fromIngredients("sugar, colored with beet juice").single()
        assertEquals(false, beet.isArtificial)
        assertTrue(beet.name, "beet" in beet.name)
    }

    @Test fun `a spice or vegetable is only a color when the label says so`() {
        assertEquals(emptyList<String>(), names("chicken, paprika, turmeric, beet juice, caramel"))
        assertEquals(listOf("paprika extract (E160c)", "curcumin (E100)"), names("cheese, paprika (color), turmeric for color"))
        assertEquals(listOf("beetroot red (E162)", "curcumin (E100)"), names("colors (beet juice, turmeric)"))
        assertEquals(listOf("caramel colour (E150)"), names("water, caramel color"))
    }

    @Test fun `a bacterial culture is not lactic acid`() =
        assertEquals(emptyList<String>(), names("pork, salt, lactic acid starter culture"))

    @Test fun `amaranth the grain is not the banned color`() = assertEquals(emptyList<String>(), names("amaranth, quinoa"))

    @Test fun `text wrapped or marked up by a label still reads`() {
        assertEquals(listOf("maltitol (E965)"), names("malti-\ntol"))
        assertEquals(listOf("potassium sorbate (E202)", "monosodium glutamate (E621)"), names("POTASSIUM\nSORBATE*, MONOSODIUM\n  GLUTAMATE"))
        assertEquals(listOf("lecithin (E322)"), names("_soy_ lecithin"))
    }

    @Test fun `ordinary food has no additives`() {
        for (food in listOf("", "   ", "water", "whole grain oats", "tomatoes, onion, garlic, sea salt", "milk, cheese cultures, salt, enzymes", "sugar, high fructose corn syrup", "enriched flour (wheat flour, niacin, reduced iron, thiamine mononitrate, riboflavin, folic acid)"))
            assertEquals(food, emptyList<String>(), names(food))
    }

    @Test fun `no two rows claim the same words`() {
        val claimed = ADDITIVE_ROWS.flatMap { row -> row.words.map { it.filter(Char::isLetterOrDigit) to row.key } }
        assertEquals(emptyList<String>(), claimed.groupBy({ it.first }, { it.second }).filterValues { it.distinct().size > 1 }.keys.toList())
    }

    private companion object {
        val COMMON_US_TAGS = """
            e14xx e100 e101 e101i e102 e110 e120 e124 e127 e129 e132 e133 e140 e140i e140ii e141 e141ii e143 e150 e150a e150c e150d e153
            e160 e160a e160ai e160b e160bii e160c e160d e160e e161b e161g e161h e161j e162 e163 e164 e170 e170i e171 e172 e173 e175 e200
            e202 e210 e211 e212 e216 e218 e220 e221 e222 e223 e224 e234 e235 e246 e250 e251 e252 e260 e261 e262 e262i e262ii e263 e270
            e280 e281 e282 e290 e296 e297 e300 e301 e304 e304i e306 e307 e307b e310 e315 e316 e319 e320 e321 e322 e322i e324 e325 e326
            e327 e329 e330 e331 e331iii e332 e332ii e333 e334 e336 e336i e338 e339 e339i e339ii e339iii e340 e340i e340ii e340iii e341
            e341i e341ii e341iii e342 e343 e343i e343ii e350 e350i e350ii e355 e363 e364 e364ii e375 e385 e392 e401 e403 e404 e405 e406
            e407 e410 e412 e413 e414 e415 e416 e417 e418 e420 e420i e420ii e421 e422 e425 e425i e428 e432 e433 e435 e436 e440 e442 e443
            e444 e445 e450 e450i e450iii e450v e451 e451i e452 e452i e452vi e460 e460i e460ii e461 e462 e463 e464 e466 e470b e471 e472b
            e472e e473 e475 e476 e477 e481 e482 e482i e487 e491 e492 e500 e500i e500ii e501 e501i e501ii e502 e503 e503i e503ii e504 e508
            e509 e510 e514 e515 e516 e517 e520 e521 e523 e524 e530 e535 e539 e541 e551 e552 e553 e553b e554 e559 e570 e572 e575 e576 e579
            e585 e620 e621 e627 e631 e635 e636 e637 e640 e640i e641 e900 e900a e901 e902 e903 e904 e905 e905a e905b e905c e905ci e913
            e916 e917 e920 e924a e925 e927 e927a e927b e928 e930 e941 e942 e943b e944 e950 e951 e952 e953 e954 e955 e957 e960 e960a e961
            e962 e963 e964 e965 e965ii e966 e967 e968 e999 e1100 e1101 e1102 e1103 e1104 e1105 e1200 e1201 e1202 e1203 e1204 e1210 e1400
            e1412 e1414 e1422 e1442 e1450 e1503 e1505 e1510 e1518 e1519 e1520 e1521 amino-acids organic-acids potassium-iodide
        """.trim().split(Regex("""\s+""")).map { "en:$it" }
    }
}
