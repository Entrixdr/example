package app.aisle.core.receipt

import app.aisle.core.MultiBuy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiptMatcherTest {

    private var nextId = 1L

    private fun want(name: String, priceCents: Long? = null, quantity: Int = 1, multiBuy: MultiBuy? = null) =
        CartEntry(nextId++, name, quantity, priceCents, multiBuy)

    private fun receipt(vararg lines: ReceiptLine, subtotal: Long? = lines.sumOf { it.totalCents }) =
        Receipt(lines.toList(), subtotal, null, null)

    private fun match(cart: List<CartEntry>, vararg lines: ReceiptLine) = ReceiptMatcher.match(cart, receipt(*lines))

    /** Pairs as "cart name -> receipt name", with "?" when uncertain. */
    private fun ReceiptReport.pairs() =
        matches.associate { it.entry.name to it.line.name + if (it.certain) "" else "?" }

    private fun pairs(cart: List<String>, vararg lines: String): Map<String, String> =
        match(cart.map { want(it) }, *lines.map { line(it, 100) }.toTypedArray()).pairs()

    // Names

    @Test
    fun `abbreviated, truncated and vowel-dropped names are recognized`() {
        assertEquals(
            mapOf(
                "Chicken thighs" to "BNLS CHKN THGH",
                "Strawberries" to "ORG STRWBRRY",
                "Giant beans" to "GINT BKD BEANS IN TOMATO",
                "Almond butter" to "KS ALMND BTR",
                "Tortilla crusted tilapia" to "TORT TILAPIA?",
                "Water enhancer" to "Liquid Wtr Enhancr",
                "Chicken tenders" to "Orgnc GF Chkn tndr",
            ),
            pairs(
                listOf(
                    "Chicken thighs", "Strawberries", "Giant beans", "Almond butter", "Tortilla crusted tilapia",
                    "Water enhancer", "Chicken tenders",
                ),
                "Orgnc GF Chkn tndr", "GINT BKD BEANS IN TOMATO", "KS ALMND BTR", "ORG STRWBRRY", "Liquid Wtr Enhancr",
                "TORT TILAPIA", "BNLS CHKN THGH",
            ),
        )
    }

    @Test
    fun `recognizer mistakes in the receipt name do not hide the item`() {
        assertEquals(
            mapOf(
                "Mild chili beans" to "Mild Ch1li Be ans",
                "Diced tomatoes" to "Di ced Tomatoes",
                "Flour tortillas" to "Flour Torti l l as",
                "Red onions" to "Red Oni ons",
                "Breakfast burrito" to "BURRITOBREAKFAST CHICKE",
            ),
            pairs(
                listOf("Mild chili beans", "Diced tomatoes", "Flour tortillas", "Red onions", "Breakfast burrito"),
                "Mild Ch1li Be ans", "Di ced Tomatoes", "Flour Torti l l as", "Red Oni ons", "BURRITOBREAKFAST CHICKE",
            ),
        )
    }

    @Test
    fun `words that look alike but are different foods do not match`() {
        for ((cart, read) in listOf(
            "Beans" to "HOT DOG BUNS", "Soup" to "HAND SOAP", "Butter" to "SQUASH BUTTERNUT EACH", "Peas" to "PEANUTS",
            "Beef" to "BEETS", "Ham" to "HAMBURGER BUNS", "Eggs" to "EGGPLANT EACH", "Grapes" to "GRAPEFRUIT",
            "Raspberries" to "BLACKBERRIES", "Water" to "WATERMELON", "Corn" to "POPCORN", "Peach" to "PEAS",
            "Blackberries" to "BLACK GRAPE", "Tilapia" to "SPANISH TAPAS SAMPLER", "Seaweed" to "PUMPKIN SEED",
        )) {
            assertEquals("$cart / $read", emptyMap<String, String>(), pairs(listOf(cart), read))
        }
    }

    @Test
    fun `a product made from an item is not that item`() {
        for ((cart, read) in listOf(
            "Avocados" to "Avocado Oil Chips", "Tomatoes" to "Tomato Sauce", "Mushrooms" to "MUSHROOM RISOTTO",
            "Tomatoes" to "GINT BKD BEANS IN TOMATO", "Potatoes" to "POTATO CHIPS BUTTER GARL", "Milk" to "MILK CHOC BAR",
            "Bread" to "Bread Dumplings", "Chicken noodle soup" to "CHICKEN BREAST", "Red onions" to "ONIONS YELLOW 3LB",
        )) {
            assertEquals("$cart / $read", emptyMap<String, String>(), pairs(listOf(cart), read))
        }
    }

    @Test
    fun `a kind or category word on one side only leaves the match uncertain`() {
        for ((cart, read) in listOf(
            "Arugula" to "R-SALAD ARUGULA WILD 7 0", "Tortillas" to "Flour Tortillas", "Calzone" to "ENTREE MEATBALL CALZONE",
        )) {
            assertEquals("$cart / $read", mapOf(cart to "$read?"), pairs(listOf(cart), read))
        }
    }

    @Test
    fun `a flavour after the full name is still that product`() {
        assertEquals(
            mapOf("Potato chips" to "POTATO CHIPS BUTTER GARL?"),
            pairs(listOf("Potato chips"), "POTATO CHIPS BUTTER GARL"),
        )
    }

    @Test
    fun `half and half is a product although both words are sizes`() {
        assertEquals(mapOf("Half and half" to "HALF & HALF ORG"), pairs(listOf("Half and half"), "MILK ORGANIC HALF GALLON", "HALF & HALF ORG"))
    }

    @Test
    fun `a detail the receipt does not confirm leaves the match uncertain`() {
        for ((cart, read) in listOf(
            "Whole milk" to "MILK ORGANIC HALF GALLON", "Spicy jalapeño chicken sausage" to "Chicken Sausage",
            "Organic raspberries" to "Raspberries", "2% milk" to "MILK ORGANIC HALF GALLON",
        )) {
            assertEquals("$cart / $read", mapOf(cart to "$read?"), pairs(listOf(cart), read))
        }
    }

    @Test
    fun `stray letters at the end of a name do not hide it`() {
        assertEquals(mapOf("Tomatoes on vine" to "Tomatoes on Vineoeio?"), pairs(listOf("Tomatoes on vine"), "Tomatoes on Vineoeio"))
        assertEquals(emptyMap<String, String>(), pairs(listOf("Bagels"), "HOL ALMOST A KILO OF BEL"))
    }

    @Test
    fun `an equal price is not a match`() {
        val report = match(listOf(want("Dish soap", 399)), line("MUSHROOM RISOTTO", 399), line("PLANTAIN CHIPS", 199))
        assertEquals(emptyList<ReceiptMatch>(), report.matches)
        assertEquals(listOf("Dish soap"), report.notOnReceipt.map { it.name })
        assertEquals(2, report.notInCart.size)
    }

    // Certainty

    @Test
    fun `a generic name that fits several lines is uncertain`() {
        val report = match(listOf(want("milk", 399)), line("MILK ORGANIC HALF GALLON", 399), line("MILK LACTOSE FREE HG WHO", 429))
        assertEquals(mapOf("milk" to "MILK ORGANIC HALF GALLON?"), report.pairs())
        assertEquals(listOf("MILK LACTOSE FREE HG WHO"), report.notInCart.map { it.name })
    }

    @Test
    fun `a generic name is certain when the only line for it adds nothing but size and organic`() {
        assertEquals(mapOf("milk" to "MILK ORGANIC HALF GALLON"), pairs(listOf("milk"), "MILK ORGANIC HALF GALLON", "FIGS"))
        assertEquals(mapOf("milk" to "MILK LACTOSE FREE HG WHO?"), pairs(listOf("milk"), "MILK LACTOSE FREE HG WHO", "FIGS"))
    }

    @Test
    fun `two cart entries that could both be the line leave it uncertain`() {
        val report = pairs(listOf("Cherry tomatoes", "Tomatoes cherry"), "TOMATOES CHERRY PINT")
        assertEquals(listOf("TOMATOES CHERRY PINT?"), report.values.toList())
    }

    @Test
    fun `the best pairing overall wins over the first good one`() {
        assertEquals(
            mapOf("milk" to "MILK ORGANIC HALF GALLON?", "lactose free milk" to "MILK LACTOSE FREE HG WHO"),
            pairs(listOf("milk", "lactose free milk"), "MILK LACTOSE FREE HG WHO", "MILK ORGANIC HALF GALLON"),
        )
        assertEquals(
            mapOf("tomatoes" to "Tomatoes on Vine?", "diced tomatoes" to "Diced Tomatoes"),
            pairs(listOf("tomatoes", "diced tomatoes"), "Diced Tomatoes", "Tomatoes on Vine"),
        )
    }

    // Differences

    @Test
    fun `an overcharge is reported with what was expected`() {
        val report = match(
            listOf(want("Chicken thighs", 899), want("Strawberries", 499), want("Figs", 699)),
            line("BNLS CHKN THGH", 949), line("ORG STRWBRRY", 649), line("FIGS", 699),
        )
        assertEquals(
            listOf(Triple("Strawberries", 499L, 150L), Triple("Chicken thighs", 899L, 50L)),
            report.differences.map { Triple(it.entry.name, it.expectedCents, it.differenceCents) },
        )
        assertTrue(report.differences.all { it.certain })
    }

    @Test
    fun `undercharges come after overcharges`() {
        val report = match(
            listOf(want("Figs", 699), want("Avocados", 599), want("Lychee", 699)),
            line("FIGS", 499), line("AVOCADOS", 649), line("LYCHEE", 599),
        )
        assertEquals(listOf(50L, -100L, -200L), report.differences.map { it.differenceCents })
    }

    @Test
    fun `an item without an expected price is matched but never a difference`() {
        val report = match(listOf(want("Figs")), line("FIGS", 699))
        assertEquals(mapOf("Figs" to "FIGS"), report.pairs())
        assertEquals(emptyList<PriceDifference>(), report.differences)
    }

    @Test
    fun `an uncertain match is an uncertain difference`() {
        val report = match(listOf(want("milk", 349)), line("MILK ORGANIC HALF GALLON", 399), line("MILK LACTOSE FREE HG WHO", 429))
        assertFalse(report.differences.single().certain)
    }

    @Test
    fun `a receipt that does not add up accuses no one for certain`() {
        val lines = arrayOf(line("FIGS", 799), line("LYCHEE", 699))
        val cart = listOf(want("Figs", 649), want("Lychee", 699))
        assertTrue(ReceiptMatcher.match(cart, receipt(*lines, subtotal = 1498)).differences.single().certain)
        val report = ReceiptMatcher.match(cart, receipt(*lines, subtotal = 1348))
        assertFalse(report.differences.single().certain)
        assertTrue(report.matches.all { it.certain })
    }

    @Test
    fun `a difference is uncertain unless the receipt adds up`() {
        val cart = listOf(want("Figs", 199), want("Lychee", 699))
        val lines = arrayOf(line("FIGS", 799), line("LYCHEE", 699))
        assertFalse(ReceiptMatcher.match(cart, receipt(*lines, subtotal = null)).differences.single().certain)
    }

    @Test
    fun `a price more than twice the expected one is more likely another product`() {
        val report = match(listOf(want("Giant beans", 199)), line("GINT BKD BEANS IN TOMATO", 549))
        assertFalse(report.differences.single().certain)
    }

    // Quantities

    @Test
    fun `two of an item may be one line or two`() {
        val beans = "GINT BKD BEANS IN TOMATO"
        val together = match(listOf(want("Giant beans", 199, quantity = 2)), line(beans, 398, 2))
        assertEquals(emptyList<PriceDifference>(), together.differences)

        val apart = match(listOf(want("Giant beans", 199, quantity = 2)), line(beans, 199), line(beans, 199))
        assertEquals(emptyList<PriceDifference>(), apart.differences)
        assertEquals(line(beans, 398, 2), apart.matches.single().line)
        assertTrue(apart.matches.single().certain)
        assertEquals(emptyList<ReceiptLine>(), apart.notInCart)
    }

    @Test
    fun `an overcharge on two single lines is added up`() {
        val beans = "GINT BKD BEANS IN TOMATO"
        val report = match(listOf(want("Giant beans", 199, quantity = 2)), line(beans, 229), line(beans, 229))
        val difference = report.differences.single()
        assertEquals(398L, difference.expectedCents)
        assertEquals(60L, difference.differenceCents)
        assertTrue(difference.certain)
    }

    @Test
    fun `an identical line the cart does not have is left over`() {
        val berries = line("R-BLUEBERRIES REALLY BIG", 499)
        val report = match(listOf(want("Blueberries", 499)), berries, berries)
        assertEquals(listOf(berries), report.matches.map { it.line })
        assertEquals(listOf(berries), report.notInCart)
        assertEquals(emptyList<PriceDifference>(), report.differences)
    }

    @Test
    fun `a multi-buy offer is part of what was expected`() {
        val report = match(
            listOf(want("Lychee", 299, quantity = 2, multiBuy = MultiBuy(2, 500))),
            line("LYCHEE", 598, 2),
        )
        assertEquals(500L, report.differences.single().expectedCents)
        assertEquals(98L, report.differences.single().differenceCents)
    }

    @Test
    fun `an overcharge that an offer elsewhere on the receipt could explain is not certain`() {
        val cart = listOf(want("Ready salted crisps", 90), want("Wheaten bread", 109))
        val lines = arrayOf(line("Ready Salted Crisps", 110), line("Wheaten Bread", 149), line("Multi-save", -30))
        val report = ReceiptMatcher.match(cart, receipt(*lines, subtotal = 229))
        assertEquals(
            listOf("Wheaten bread" to true, "Ready salted crisps" to false),
            report.differences.map { it.entry.name to it.certain },
        )
    }

    @Test
    fun `offers taken off after the total make the overcharges they could explain uncertain too`() {
        val lines = listOf(line("Ready Salted Crisps", 110), line("Wheaten Bread", 149))
        val report = ReceiptMatcher.match(listOf(want("Ready salted crisps", 90)), Receipt(lines, 259, null, 229))
        assertEquals(listOf(false), report.differences.map { it.certain })
    }

    @Test
    fun `a multi-buy taken off on its own row is not an overcharge`() {
        val cart = listOf(want("Greek yogurt", 200, quantity = 3, multiBuy = MultiBuy(3, 500)))
        val report = ReceiptMatcher.match(cart, receipt(line("Greek Yogurt", 600, 3), line("3 for £5.00", -100), subtotal = 500))
        assertEquals(emptyList<PriceDifference>(), report.differences)
    }

    @Test
    fun `an offer that was taken off once does not explain two that were missed`() {
        val cart = listOf(
            want("Ginger nuts", 125, quantity = 2, multiBuy = MultiBuy(2, 200)),
            want("Tomato soup", 150, quantity = 2, multiBuy = MultiBuy(2, 250)),
        )
        val lines = arrayOf(line("Ginger Nuts", 250, 2), line("Tomato Soup", 300, 2), line("Multibuy saving", -50))
        val once = ReceiptMatcher.match(cart, receipt(*lines, subtotal = 500))
        assertEquals(listOf(50L to false), once.differences.map { it.differenceCents to it.certain })
        val twice = ReceiptMatcher.match(cart, receipt(*lines, lines.last(), subtotal = 450))
        assertEquals(emptyList<PriceDifference>(), twice.differences)
    }

    @Test
    fun `an offer row is never the item someone wanted`() {
        val report = match(listOf(want("Meal deal", 350)), line("Meal Deal", -120), line("Chicken Wrap", 325))
        assertEquals(emptyList<ReceiptMatch>(), report.matches)
        assertEquals(listOf(-120L, 325L), report.notInCart.map { it.totalCents })
    }

    @Test
    fun `a different quantity on the receipt is worth checking, not an accusation`() {
        val more = match(listOf(want("Breakfast burrito", 449)), line("BURRITO BREAKFAST CHICKE", 898, 2))
        assertTrue(more.matches.single().certain)
        assertEquals(449L, more.differences.single().differenceCents)
        assertFalse(more.differences.single().certain)

        val unreadQuantity = match(listOf(want("Breakfast burrito", 449)), line("BURRITO BREAKFAST CHICKE", 898, 1))
        assertFalse(unreadQuantity.differences.single().certain)
    }

    @Test
    fun `a price per pound is compared by weight`() {
        val perPound = match(listOf(want("Vine tomatoes", 149)), line("Tomatoes on Vine 0.64 lb", 95))
        assertEquals(emptyList<PriceDifference>(), perPound.differences)

        val unclear = match(listOf(want("Vine tomatoes", 129)), line("Tomatoes on Vine 1.64 lb", 244))
        assertFalse(unclear.differences.single().certain)
    }

    @Test
    fun `an empty cart or an empty receipt gives a plain report`() {
        assertEquals(ReceiptReport(emptyList(), emptyList(), emptyList(), listOf(line("FIGS", 699))), match(emptyList(), line("FIGS", 699)))
        val figs = want("Figs", 699)
        assertEquals(ReceiptReport(emptyList(), emptyList(), listOf(figs), emptyList()), match(listOf(figs)))
    }

    @Test
    fun `names without letters are left alone`() {
        val report = match(listOf(want("???"), want("123")), line("FIGS", 699))
        assertEquals(emptyList<ReceiptMatch>(), report.matches)
    }

    @Test
    fun `one bought where the shelf only gave a price for two is no certain overcharge`() {
        val twoForFive = MultiBuy(2, 500)
        fun difference(quantity: Int, priceCents: Long?, charged: Long) =
            match(listOf(want("Orange juice", priceCents, quantity, twoForFive)), line("ORANGE JUICE", charged, quantity)).differences.single()
        assertFalse("nobody knows what one costs", difference(1, null, 275).certain)
        assertFalse(difference(3, null, 775).certain)
        assertTrue("the offer itself was read", difference(2, null, 550).certain)
        assertTrue("so was the price of one", difference(1, 250, 275).certain)
    }
}
