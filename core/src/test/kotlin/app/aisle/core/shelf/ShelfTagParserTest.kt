package app.aisle.core.shelf

import app.aisle.core.MultiBuy
import app.aisle.core.OcrFrame
import app.aisle.core.PackSize
import app.aisle.core.SizeUnit
import app.aisle.core.UnitPrice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfTagParserTest {
    private fun Sheet.one(): ShelfTag = read().let { tags ->
        assertEquals(tags.toString(), 1, tags.size)
        tags.single()
    }

    @Test fun `an empty image has no tags`() {
        assertTrue(ShelfTagParser.parse(OcrFrame(100, 100, emptyList())).isEmpty())
    }

    @Test fun `a UK tag gives name, price, size and price per 100 g`() {
        val tag = Sheet().text("Oat Crunchy Granola", 100, 100, 20).text("500g", 100, 125, 20)
            .text("£2.30", 320, 110, 50).text("46p per 100g", 100, 175, 16).one()
        assertEquals("Oat Crunchy Granola", tag.name)
        assertEquals(230L, tag.priceCents)
        assertEquals(PackSize(500.0, SizeUnit.G), tag.size)
        assertEquals(UnitPrice(46.0, SizeUnit.G, 100.0), tag.printedUnitPrice)
        assertEquals(ReadQuality.GOOD, tag.quality)
    }

    @Test fun `pence prices are read`() {
        val tag = Sheet().text("Strawberry Jam 454g", 100, 100, 20).text("39p", 340, 125, 50).text("8.6p per 100g", 100, 150, 16).one()
        assertEquals(39L, tag.priceCents)
        assertEquals(ReadQuality.GOOD, tag.quality)
    }

    @Test fun `a round pound price is certain only when the unit price confirms it`() {
        val plain = Sheet().text("Fruit Variety Yogurts", 100, 100, 20).text("£2", 200, 130, 50).one()
        assertEquals(200L, plain.priceCents)
        assertEquals(ReadQuality.DOUBTFUL, plain.quality)
        val confirmed = Sheet().text("Fruit Variety Yogurts 4x125g", 100, 100, 20).text("£2", 200, 130, 50).text("40p per 100g", 300, 160, 16).one()
        assertEquals(200L, confirmed.priceCents)
        assertEquals(PackSize(125.0, SizeUnit.G, 4), confirmed.size)
        assertEquals(ReadQuality.GOOD, confirmed.quality)
    }

    @Test fun `a unit price that disagrees with price and size makes the tag doubtful`() {
        val tag = Sheet().text("Oat Crunchy Granola 500g", 100, 100, 20).text("£2.30", 200, 130, 50).text("75p per 100g", 350, 160, 16).one()
        assertEquals(230L, tag.priceCents)
        assertEquals(ReadQuality.DOUBTFUL, tag.quality)
    }

    @Test fun `a pack count on the line above belongs to the size below it`() {
        val tag = Sheet().text("Yoghurt Drink Original 8X", 100, 100, 20).text("65ml", 100, 122, 20).text("£3.75", 400, 100, 45).one()
        assertEquals(PackSize(65.0, SizeUnit.ML, 8), tag.size)
        assertEquals("Yoghurt Drink Original", tag.name)
    }

    @Test fun `a pack whose count cannot be read has no size`() {
        val tag = Sheet().text("Yoghurt Drink Light & X 65ml", 100, 100, 20).text("£3.75", 400, 125, 45).one()
        assertNull(tag.size)
    }

    @Test fun `an offer for several is kept with the price of one`() {
        val tag = Sheet().text("Milk Chocolate Pieces", 100, 100, 20).text("3 for £10", 100, 130, 40).text("£4.69", 330, 140, 28).one()
        assertEquals(469L, tag.priceCents)
        assertEquals(MultiBuy(3, 1000), tag.multiBuy)
        assertNull(tag.memberPriceCents)
    }

    @Test fun `an offer smaller than the price of one is kept too`() {
        val tag = Sheet().text("Milk Chocolate Pieces", 100, 100, 20).text("£2.10", 100, 130, 50).text("Any 3 for £5", 250, 150, 24).one()
        assertEquals(210L, tag.priceCents)
        assertEquals(MultiBuy(3, 500), tag.multiBuy)
    }

    @Test fun `an offer without the price of one gives its share, rounded up`() {
        val tag = Sheet().text("Milk Chocolate Pieces", 100, 100, 20).text("3 for £10", 100, 130, 40).one()
        assertEquals(334L, tag.priceCents)
        assertEquals(MultiBuy(3, 1000), tag.multiBuy)
    }

    // The price far to the right of everything else

    /** Name, size and unit price below each other on the left, the price on the right, and a strip under all of it. */
    private fun Sheet.wide(name: String, size: String, unit: String, price: String, strip: String = "", left: Int = 40, top: Int = 100, width: Int = 440) = apply {
        text(name, left, top, 24).text(size, left, top + 34, 20).text(unit, left, top + 74, 20).text(price, left + width - price.length * 25, top + 50, 50)
        if (strip.isNotEmpty()) text(strip, left, top + 116, 32)
    }

    @Test fun `a name far from the price is read when the small print is right under it`() {
        for (width in listOf(440, 560, 640)) {
            val tag = Sheet().wide("Kenco Smooth Coffee", "100g", "£4.50 per 100g", "£4.50", width = width).one()
            assertEquals("Kenco Smooth Coffee", tag.name)
            assertEquals(PackSize(100.0, SizeUnit.G), tag.size)
            assertEquals(ReadQuality.GOOD, tag.quality)
        }
    }

    @Test fun `an offer at the other end of the strip under a label is no tag of its own`() {
        for (width in listOf(300, 440, 560)) {
            val tag = Sheet().wide("Heinz Baked Beans", "415g", "38.6p per 100g", "£1.60", "3 for £4.00", width = width).one()
            assertEquals(160L, tag.priceCents)
            assertEquals(MultiBuy(3, 400), tag.multiBuy)
            assertEquals("Heinz Baked Beans", tag.name)
            assertEquals(ReadQuality.GOOD, tag.quality)
        }
    }

    @Test fun `each strip goes to the label over it in a row of labels`() {
        val tags = Sheet(1400).wide("Heinz Baked Beans", "415g", "38.6p per 100g", "£1.60", "3 for £4.00")
            .wide("Branston Baked Beans", "410g", "24.4p per 100g", "£1.00", left = 480)
            .wide("Kenco Smooth Coffee", "100g", "£4.50 per 100g", "£4.50", "Clubcard Price £3.60", left = 920).read()
        assertEquals(listOf("Heinz Baked Beans", "Branston Baked Beans", "Kenco Smooth Coffee"), tags.map { it.name })
        assertEquals(listOf(160L, 100L, 450L), tags.map { it.priceCents })
        assertEquals(listOf(MultiBuy(3, 400), null, null), tags.map { it.multiBuy })
        assertEquals(listOf(null, null, 360L), tags.map { it.memberPriceCents })
    }

    @Test fun `labels close above each other keep their own small print`() {
        val tags = Sheet().wide("Heinz Baked Beans", "415g", "38.6p per 100g", "£1.60").wide("Branston Baked Beans", "410g", "24.4p per 100g", "£1.00", top = 215)
            .wide("Kenco Smooth Coffee", "100g", "£4.50 per 100g", "£4.50", top = 330).read()
        assertEquals(listOf(160L, 100L, 450L), tags.map { it.priceCents })
        assertEquals(listOf(415.0, 410.0, 100.0), tags.map { it.size?.amount })
        assertEquals(listOf(38.6, 24.4, 450.0), tags.map { it.printedUnitPrice?.cents })
        tags.zipWithNext { a, b -> assertTrue("${a.box} ${b.box}", a.box.bottom < b.box.top) }
    }

    @Test fun `two labels above each other with an offer each are no receipt`() {
        val tags = Sheet().text("Heinz Baked Beans", 40, 100, 24).text("415g", 40, 134, 20).text("£1.60", 355, 150, 50).text("3 for £4.00", 304, 216, 32)
            .text("Branston Baked Beans", 40, 270, 24).text("410g", 40, 304, 20).text("£1.00", 355, 320, 50).text("3 for £2.50", 304, 386, 32).read()
        assertEquals(listOf(160L, 100L), tags.map { it.priceCents })
        assertEquals(listOf(MultiBuy(3, 400), MultiBuy(3, 250)), tags.map { it.multiBuy })
    }

    @Test fun `offers in a column of prices that is no shelf are left out with it`() {
        val sheet = Sheet(1000, 1200)
        for ((i, offer) in listOf("£1.60" to "3 for £4.00", "£1.00" to "3 for £2.50", "£4.50" to "2 for £8.00", "£2.10" to "2 for £4.00").withIndex()) {
            sheet.text("Baked Beans 415g", 100, 100 + i * 160, 24).text(offer.first, 100, 130 + i * 160, 50).text(offer.second, 100, 190 + i * 160, 28)
        }
        assertEquals(emptyList<ShelfTag>(), sheet.read())
    }

    @Test fun `a strip on top of a label belongs to it and not to the label above`() {
        for (height in listOf(32, 40, 45)) for (left in listOf(40, 240)) for ((strip, offer, card) in listOf(Triple("2 for £1.50", MultiBuy(2, 150), null), Triple("Clubcard Price £0.80", null, 80L))) {
            val tags = Sheet().text("Heinz Baked Beans", 40, 100, 24).text("415g", 40, 134, 20).text("£1.60", 355, 150, 50).text(strip, left, 250, height)
                .text("Branston Baked Beans", 40, 252 + height, 24).text("410g", 40, 286 + height, 20).text("£1.00", 355, 302 + height, 50).read()
            val what = "$strip at $left, $height tall"
            assertEquals(what, listOf("Heinz Baked Beans", "Branston Baked Beans"), tags.map { it.name })
            assertEquals(what, listOf(160L, 100L), tags.map { it.priceCents })
            assertEquals(what, listOf(null, offer), tags.map { it.multiBuy })
            assertEquals(what, listOf(null, card), tags.map { it.memberPriceCents })
        }
    }

    // The price left of everything else

    @Test fun `labels with the price on the left keep their names when the picture cuts the first one off`() {
        fun Sheet.label(name: String, size: String, price: String, left: Int) = text(price, left, 106, 50).text(name, left + 145, 100, 24).text(size, left + 145, 136, 20)
        val tags = Sheet().text("Granola", 4, 100, 24).text("500g", 4, 136, 20)
            .label("Heinz Beans", "415g", "£1.60", 120).label("Kenco Coffee", "100g", "£4.50", 420).label("Oat Biscuits", "300g", "£2.10", 720).read()
        assertEquals(listOf("Heinz Beans", "Kenco Coffee", "Oat Biscuits"), tags.map { it.name })
        assertEquals(listOf(160L, 450L, 210L), tags.map { it.priceCents })
        assertEquals(listOf(415.0, 100.0, 300.0), tags.map { it.size?.amount })
    }

    @Test fun `a price between the words of two labels is certain only when the small print fits it`() {
        fun between(unit: String) = Sheet().text("Heinz Baked Beans", 40, 100, 24).text("415g", 40, 134, 20).text("£1.60", 480, 140, 50)
            .text("Kenco Coffee", 660, 100, 24).text("100g", 660, 134, 20).apply { if (unit.isNotEmpty()) text(unit, 660, 170, 20) }.one()
        assertEquals(ReadQuality.DOUBTFUL, between("").quality)
        assertEquals("Kenco Coffee" to ReadQuality.GOOD, between("£1.60 per 100g").run { name to quality })
    }

    @Test fun `a misread price per 100 g is not the size of the pack`() {
        for (unit in listOf("38.6p pen 100g", "38.6p pcr 100g", "38.6p Der 100g")) {
            val tag = Sheet().text("Heinz Baked Beans", 40, 100, 24).text(unit, 40, 174, 20).text("£1.60", 355, 150, 50).one()
            assertNull(unit, tag.size)
            assertEquals(38.6, tag.printedUnitPrice!!.cents, 1e-9)
        }
    }

    // "3 for 2"

    @Test fun `three for two is the price of two, not two pounds`() {
        for (offer in listOf("3 for 2", "Any 3 for 2", "3 FOR 2")) for (cents in listOf(80L, 150L, 200L, 250L, 499L)) {
            val price = "£%d.%02d".format(cents / 100, cents % 100)
            val tag = Sheet().text("Colgate Toothpaste 75ml", 100, 100, 20).text(price, 100, 130, 50).text(offer, 100, 190, 24).one()
            assertEquals("$price $offer", cents to MultiBuy(3, 2 * cents), tag.priceCents to tag.multiBuy)
            assertEquals("$price $offer", ReadQuality.GOOD, tag.quality)
        }
        val half = Sheet().text("Colgate Toothpaste 75ml", 100, 100, 20).text("£2.00", 100, 130, 50).text("2 for 1", 100, 190, 24).one()
        assertEquals(MultiBuy(2, 200) to 1, half.multiBuy to half.paidFor)
    }

    @Test fun `three for two is found above, beside, larger than the price and in two pieces`() {
        fun sheet() = Sheet().text("Colgate Toothpaste 75ml", 100, 100, 20)
        val layouts = mapOf(
            "above" to Sheet().text("3 FOR 2", 100, 70, 26).text("Colgate Toothpaste 75ml", 100, 100, 20).text("£2.00", 100, 130, 50),
            "beside" to sheet().text("£2.00", 100, 130, 50).text("3 for 2", 260, 145, 24),
            "larger" to sheet().text("3 for 2", 100, 130, 60).text("£2.00", 100, 200, 30),
            "larger and beside" to sheet().text("3 for 2", 100, 130, 60).text("£2.00", 330, 140, 36),
            "same size" to sheet().text("£2.00", 100, 130, 40).text("3 for 2", 100, 180, 40),
            "two pieces" to sheet().text("£2.00", 100, 130, 50).text("3 for", 250, 130, 20).text("2", 262, 152, 30),
            "with a unit price" to sheet().text("£2.00", 100, 130, 50).text("3 for 2", 260, 145, 24).text("£2.67 per 100ml", 100, 185, 14),
        )
        for ((where, sheet) in layouts) {
            val tag = sheet.one()
            assertEquals(where, 200L to MultiBuy(3, 400), tag.priceCents to tag.multiBuy)
            assertEquals(where, 2, tag.paidFor)
        }
    }

    @Test fun `three for the price of two is not three for the price below it`() {
        val tag = Sheet().text("Colgate Toothpaste 75ml", 100, 40, 20).text("3 for the price of 2", 100, 70, 24).text("£2.00", 100, 100, 50).one()
        assertEquals(200L to MultiBuy(3, 400), tag.priceCents to tag.multiBuy)
    }

    @Test fun `an offer with raised pence keeps them`() {
        for (sign in listOf("£", "")) {
            val line = Sheet().text("Milk Chocolate Pieces", 100, 60, 20).text("£1.10", 100, 90, 50)
                .text("3 for ${sign}2", 100, 160, 40).text("50", 246 + 20 * sign.length, 160, 20).one()
            assertEquals("'$sign'", 110L to MultiBuy(3, 250), line.priceCents to line.multiBuy)
            val stacked = Sheet().text("Milk Chocolate Pieces", 100, 60, 20).text("£1.10", 100, 90, 60)
                .text("3 for", 300, 80, 20).text("${sign}2", 300, 105, 40).text("50", 324 + 20 * sign.length, 105, 20).one()
            assertEquals("'$sign'", 110L to MultiBuy(3, 250), stacked.priceCents to stacked.multiBuy)
        }
    }

    @Test fun `three for two follows the price anyone pays`() {
        val sale = Sheet().text("Chicken Breast Fillets", 100, 100, 20).text("was £3.50 now £2.75", 100, 130, 36).text("3 for 2", 100, 175, 24).one()
        assertEquals(275L to MultiBuy(3, 550), sale.priceCents to sale.multiBuy)
    }

    @Test fun `three for two that needs a card is left out like any such offer`() {
        for (sheet in listOf(
            Sheet().text("Colgate Toothpaste 75ml", 100, 100, 20).text("£2.00", 100, 130, 50).text("3 for 2 Clubcard Price", 100, 190, 24),
            Sheet().text("3 for 2 with Clubcard", 100, 72, 22).text("Colgate Toothpaste 75ml", 100, 100, 20).text("£2.00", 100, 130, 50),
        )) {
            val tag = sheet.one()
            assertEquals(200L, tag.priceCents)
            assertNull(tag.multiBuy)
            assertNull(tag.memberPriceCents)
        }
    }

    @Test fun `three for two without a price is no tag`() {
        assertTrue(Sheet().text("Colgate Toothpaste 75ml", 100, 100, 20).text("3 for 2", 100, 130, 50).read().isEmpty())
        assertTrue(Sheet().text("Colgate Toothpaste 75ml", 100, 100, 20).text("2 for 1", 100, 130, 50).read().isEmpty())
        assertTrue(Sheet().text("Colgate Toothpaste 75ml", 100, 100, 20).text("3 for", 100, 130, 20).text("2", 112, 152, 50).read().isEmpty())
    }

    @Test fun `offers in pounds stay in pounds`() {
        fun offer(text: String, price: String) = Sheet().text("Milk Chocolate Pieces", 100, 100, 20).text(price, 100, 130, 50).text(text, 100, 190, 24).one().multiBuy
        assertEquals(MultiBuy(3, 200), offer("3 for £2", "£0.90"))
        assertEquals(MultiBuy(3, 200), offer("3 for 2.00", "£0.90"))
        assertEquals("only the sign was missed", MultiBuy(3, 1000), offer("3 for 10", "£4.50"))
    }

    @Test fun `a number that may be pounds or packs gives no offer, and the tag is to be checked`() {
        for (text in listOf("3 for 1", "5 for 2")) {
            val tag = Sheet().text("Milk Chocolate Pieces", 100, 100, 20).text("£0.60", 100, 130, 50).text(text, 100, 190, 24).one()
            assertEquals(text, 60L to null, tag.priceCents to tag.multiBuy)
            assertEquals(text, ReadQuality.DOUBTFUL, tag.quality)
        }
    }

    @Test fun `five for four may be five for four pounds, unless that would save nothing or the tag spells it out`() {
        fun tag(offer: String, price: String) = Sheet().text("Milk Chocolate Pieces", 100, 100, 20).text(price, 100, 130, 50).text(offer, 100, 190, 24).one()
        for ((offer, price) in listOf("5 for 4" to "£1.20", "4 for 3" to "£0.90", "6 for 5" to "£1.10", "2 for 1" to "£0.65")) {
            val tag = tag(offer, price)
            assertNull("$offer at $price", tag.multiBuy)
            assertEquals("$offer at $price", ReadQuality.DOUBTFUL, tag.quality)
        }
        assertEquals("both come to the same", MultiBuy(12, 1000), tag("12 for 10", "£1.00").multiBuy)
        assertEquals("three pounds would be less than one costs", MultiBuy(4, 1050), tag("4 for 3", "£3.50").multiBuy)
        assertEquals("four pounds would be more than five cost", MultiBuy(5, 240), tag("5 for 4", "£0.60").multiBuy)
        assertEquals(MultiBuy(5, 480), tag("5 for the price of 4", "£1.20").multiBuy)
    }

    @Test fun `buy one get one free is two for one`() {
        fun tag(offer: String) = Sheet().text(offer, 100, 70, 24).text("Colgate Toothpaste 75ml", 100, 104, 20).text("£2.00", 100, 134, 50).one()
        for (offer in listOf("Buy one get one free", "BUY 1 GET 1 FREE", "BOGOF")) {
            assertEquals(offer, listOf("Colgate Toothpaste", 200L, MultiBuy(2, 200), 1), tag(offer).run { listOf(name, priceCents, multiBuy, paidFor) })
        }
        assertEquals(MultiBuy(3, 400) to 2, tag("Buy 2 get 1 free").run { multiBuy to paidFor })
        assertNull("the second is not free", tag("Buy one get one half price").multiBuy)
    }

    @Test fun `an offer in pence is not the price of one`() {
        fun chocolate() = Sheet().text("Milk Chocolate Pieces", 100, 100, 20)
        val withPrice = chocolate().text("55p", 100, 130, 50).text("2 for 99p", 100, 190, 24).one()
        assertEquals(55L to MultiBuy(2, 99), withPrice.priceCents to withPrice.multiBuy)
        for (alone in listOf(chocolate().text("2 for 90p", 100, 130, 50), chocolate().text("2 for", 100, 130, 24).text("90p", 160, 130, 50))) {
            val tag = alone.one()
            assertEquals(45L to MultiBuy(2, 90), tag.priceCents to tag.multiBuy)
            assertEquals(false, tag.isPriceOfOne)
        }
    }

    @Test fun `an offer under the price is no price per unit, and the size stays`() {
        for ((price, offer, multiBuy) in listOf(Triple("£1.20", "2 for £2", MultiBuy(2, 200)), Triple("£1.25", "3 for £2.50", MultiBuy(3, 250)), Triple("55p", "2 for 99p", MultiBuy(2, 99)))) {
            val tag = Sheet().text("Strawberry Yoghurt 125g", 100, 100, 20).text(price, 100, 130, 50).text(offer, 100, 190, 24).one()
            assertEquals(offer, listOf(multiBuy, PackSize(125.0, SizeUnit.G), null), listOf(tag.multiBuy, tag.size, tag.printedUnitPrice))
        }
    }

    @Test fun `three for two is ranked by what three cost`() {
        val sheet = Sheet().text("Colgate Toothpaste 75ml", 60, 100, 20).text("£2.00", 60, 130, 50).text("3 for 2", 60, 190, 24)
        fun best(rival: String) = ShelfComparer.rank(sheet.text("Aquafresh Toothpaste 75ml", 500, 100, 20).text(rival, 500, 130, 50).read(), false).ranked.first()
        val best = best("£1.30")
        assertEquals("Aquafresh Toothpaste" to true, best.tag.name to best.isBest)
    }

    // Weighed at the till

    private fun potatoes(name: String = "ROOSTER POTATOES LOOSE", price: String = "£1.10", per: String = "£1.10 per KG") =
        Sheet().text(name, 100, 100, 16).text(price, 120, 124, 56).text(per, 220, 186, 14)

    @Test fun `a price that repeats the price per kilo is for a kilo`() {
        val label = potatoes().one()
        assertEquals(110L to SizeUnit.KG, label.priceCents to label.soldPer)
        assertEquals(false, label.isPriceOfOne)
        assertEquals(SizeUnit.LB, potatoes(price = "£0.89", per = "£0.89 per lb").one().soldPer)
        val large = Sheet().text("Bananas Loose", 100, 100, 20).text("£1.10 per kg", 100, 130, 45).one()
        assertEquals(SizeUnit.KG, large.soldPer)
    }

    @Test fun `a pack that weighs a kilo is not sold by the kilo`() {
        val pack = Sheet().text("Carrots 1kg", 100, 100, 20).text("£0.69", 100, 130, 50).text("69p per kg", 100, 190, 14).one()
        assertNull(pack.soldPer)
        assertTrue(pack.isPriceOfOne)
        assertNull(potatoes("ROOSTER POTATOES 2.5KG", "£2.75").one().soldPer)
        assertNull("another price than that of a kilo is for the pack", potatoes(price = "£2.75").one().soldPer)
        assertNull("coffee costs that much in many packs of 100 g", potatoes("GROUND COFFEE", "£3.50", "£3.50 per 100g").one().soldPer)
    }

    @Test fun `per kilo in small print beside or below the price is enough`() {
        fun potatoes() = Sheet().text("Rooster Potatoes", 100, 100, 20).text("£1.10", 100, 130, 50)
        for (sheet in listOf(potatoes().text("per kg", 245, 155, 20), potatoes().text("/kg", 245, 150, 24), potatoes().text("Price per kg", 100, 190, 18))) {
            val tag = sheet.one()
            assertEquals(110L to SizeUnit.KG, tag.priceCents to tag.soldPer)
            assertEquals("the number may have been missed", ReadQuality.DOUBTFUL, tag.quality)
        }
        val pack = Sheet().text("Rooster Potatoes 2.5kg", 100, 100, 20).text("£2.75", 100, 130, 50).text("per kg", 245, 155, 20).one()
        assertNull(pack.soldPer)
    }

    @Test fun `a card price that repeats the price per kilo is for a kilo too`() {
        val tag = Sheet().text("Rooster Potatoes", 100, 100, 20).text("£1.10", 100, 130, 50).text("£0.90 Clubcard Price", 100, 190, 30).text("90p per kg", 100, 230, 16).one()
        assertEquals(listOf(110L, 90L, SizeUnit.KG), listOf(tag.priceCents, tag.memberPriceCents, tag.soldPer))
    }

    // Prices per unit that are none

    @Test fun `a price per metre is no price per millilitre`() {
        for (per in listOf("10.0p per metre", "10.0p per m", "£1.00 per 10m", "10.0p per mtr", "10.0p/metre", "10.0p/m")) {
            val tag = Sheet().text("Kitchen Foil 10m", 100, 100, 20).text("£1.00", 100, 130, 50).text(per, 100, 190, 16).one()
            assertEquals(per, 100L to null, tag.priceCents to tag.printedUnitPrice)
            assertNull(per, ShelfComparer.rank(listOf(tag), false).ranked.single().unitPrice)
        }
        fun printed(per: String) = Sheet().text("Orange Squash", 100, 100, 20).text("£1.50", 100, 130, 50).text(per, 100, 190, 16).one().printedUnitPrice
        assertEquals(UnitPrice(15.0, SizeUnit.ML, 100.0), printed("15.0p per 100ml"))
        assertEquals("the l was cut off", UnitPrice(15.0, SizeUnit.ML, 100.0), printed("15.0p per 100 m"))
    }

    @Test fun `each at the price itself only repeats the price`() {
        for (each in listOf("/each", " per each", "/ea")) {
            val tags = Sheet().text("Garlic Bulb", 60, 100, 20).text("£0.25", 60, 130, 50).text("£0.25$each", 60, 190, 16)
                .text("Pineapple Extra Large", 500, 100, 20).text("£1.20", 500, 130, 50).text("£1.20$each", 500, 190, 16).read()
            assertEquals(each, listOf(25L to null, 120L to null), tags.map { it.priceCents to it.printedUnitPrice })
            assertTrue(each, ShelfComparer.rank(tags, false).ranked.none { it.isBest || it.unitPrice != null })
            assertTrue(each, tags.all { it.quality == ReadQuality.GOOD })
        }
        val eggs = Sheet().text("Free Range Eggs", 100, 100, 20).text("£2.95", 100, 130, 50).text("24.6p/each", 100, 190, 16).one()
        assertEquals(UnitPrice(24.6, SizeUnit.COUNT), eggs.printedUnitPrice)
    }

    @Test fun `tablets that are three in one are counted by the pack`() {
        fun size(name: String) = Sheet().text(name, 100, 100, 20).text("£5.00", 100, 130, 50).one().size
        assertEquals(PackSize(15.0, SizeUnit.COUNT), size("Persil 3 in 1 Capsules 15 Washes"))
        assertEquals(PackSize(42.0, SizeUnit.COUNT), size("Finish All in 1 Tablets 42 Tablets"))
        assertNull(size("Finish All in 1 Tablets"))
        for (spacing in listOf("Persil 3in 1 Capsules", "Persil Allin 1 Capsules", "Persil Three in 1 Capsules")) assertEquals(spacing, PackSize(15.0, SizeUnit.COUNT), size("$spacing 15 Washes"))
        val twoLines = Sheet().text("Finish All in 1 Tablets", 100, 78, 20).text("42 Tablets", 100, 102, 20).text("£8.00", 100, 130, 50).one()
        assertEquals(PackSize(42.0, SizeUnit.COUNT), twoLines.size)
    }

    @Test fun `was and now on one line`() {
        val tag = Sheet().text("Chicken Breast Fillets", 100, 100, 20).text("was £3.50 now £2.75", 100, 130, 36).one()
        assertEquals(275L, tag.priceCents)
        assertNull(tag.memberPriceCents)
        assertEquals(ReadQuality.GOOD, tag.quality)
    }

    @Test fun `was and now in round pounds`() {
        val tag = Sheet().text("Chicken Breast Fillets", 100, 100, 20).text("was £3 now £2", 100, 130, 36).one()
        assertEquals(200L, tag.priceCents)
        assertNull(tag.memberPriceCents)
    }

    @Test fun `half price with the old price beside it`() {
        val tag = Sheet().text("Chicken Breast Fillets", 100, 100, 20).text("Half Price", 100, 125, 22).text("£2.00", 100, 150, 50)
            .text("Was £4.00", 240, 175, 20).one()
        assertEquals(200L, tag.priceCents)
        assertNull(tag.memberPriceCents)
    }

    @Test fun `a card price is kept apart from the price anyone pays`() {
        for (label in listOf("Clubcard Price", "Nectar Price", "With Card", "Member Price", "Lidl Plus")) {
            val tag = Sheet().text("Strawberry Yogurt Pots", 100, 100, 20).text("£2.65", 100, 130, 45).text("£1.75", 240, 130, 45)
                .text(label, 235, 180, 18).one()
            assertEquals(label, 265L, tag.priceCents)
            assertEquals(label, 175L, tag.memberPriceCents)
        }
    }

    @Test fun `a card named under a price or an offer belongs to it`() {
        fun butter(price: String) = Sheet().text("Butter 250g", 100, 100, 20).text(price, 100, 130, 50)
        val alone = butter("£1.50").text("Clubcard Price", 100, 188, 20).one()
        assertEquals(listOf(150L, 150L, ReadQuality.DOUBTFUL), listOf(alone.priceCents, alone.memberPriceCents, alone.quality))
        val both = butter("£2.00").text("£1.50", 100, 188, 36).text("Clubcard Price", 100, 232, 20).text("£8.00 per kg", 100, 260, 16).one()
        assertEquals(listOf("Butter", 200L, 150L, ReadQuality.GOOD), listOf(both.name, both.priceCents, both.memberPriceCents, both.quality))
        val offer = butter("£2.00").text("2 for £3", 100, 188, 30).text("Clubcard Price", 100, 226, 20).one()
        assertEquals(listOf(200L, null), listOf(offer.priceCents, offer.multiBuy))
        val ownPrice = butter("£2.00").text("Clubcard Price £1.50", 100, 188, 30).read().first { it.name == "Butter" }
        assertEquals(listOf(200L, ReadQuality.GOOD), listOf(ownPrice.priceCents, ownPrice.quality))
    }

    @Test fun `a card price below the price is one tag with it`() {
        for (height in listOf(30, 40, 50)) {
            val tag = Sheet().text("Butter 250g", 100, 100, 20).text("£2.00", 100, 130, 50).text("Clubcard Price", 100, 188, 20).text("£1.50", 100, 214, height).one()
            assertEquals("$height", listOf(200L, 150L), listOf(tag.priceCents, tag.memberPriceCents))
        }
    }

    @Test fun `a lone card price is reported as one and is never certain`() {
        val tag = Sheet().text("Strawberry Yogurt Pots", 100, 100, 20).text("Clubcard Price", 100, 125, 20).text("£1.75", 100, 150, 45).one()
        assertEquals(175L, tag.priceCents)
        assertEquals(175L, tag.memberPriceCents)
        assertEquals(ReadQuality.DOUBTFUL, tag.quality)
    }

    @Test fun `two prices with no reason for the lower one are doubtful`() {
        val tag = Sheet().text("Strawberry Yogurt Pots", 100, 100, 20).text("£1.75", 100, 130, 60).text("£2.65", 270, 150, 30).one()
        assertEquals(265L, tag.priceCents)
        assertEquals(ReadQuality.DOUBTFUL, tag.quality)
    }

    @Test fun `raised cents need the rest of the tag to agree`() {
        val sheet = Sheet().text("Ground Coffee Dark Roast", 100, 100, 20).text("18 OZ", 100, 125, 20).text("2299", 260, 125, 60)
        assertEquals(ReadQuality.DOUBTFUL, sheet.one().quality)
        val tag = sheet.text("$1.28 PER OZ", 100, 170, 16).one()
        assertEquals(2299L, tag.priceCents)
        assertEquals(ReadQuality.GOOD, tag.quality)
    }

    @Test fun `smaller raised cents next to large units are one price`() {
        val tag = Sheet().text("Ground Coffee Dark Roast 12 OZ", 100, 100, 20).text("10", 260, 125, 60).text("99", 322, 128, 32).one()
        assertEquals(1099L, tag.priceCents)
    }

    @Test fun `a unit price is never taken for the price`() {
        assertTrue(Sheet().text("Oat Crunchy Granola", 100, 100, 20).text("46p per 100g", 100, 130, 40).read().isEmpty())
        assertTrue(Sheet().text("Beef Mince", 100, 100, 20).text("per kg £12.50", 100, 130, 24).read().isEmpty())
    }

    @Test fun `savings, codes and dates are never taken for the price`() {
        val tag = Sheet().text("Chicken Breast Fillets", 100, 100, 20).text("£5.25", 100, 130, 45).text("SAVE £1.50", 240, 135, 30)
            .text("01/22/26 480392136", 100, 185, 14).one()
        assertEquals(525L, tag.priceCents)
        assertNull(tag.memberPriceCents)
        assertTrue(Sheet().text("480392136", 100, 100, 20).text("01/22/26", 100, 130, 20).text("SAVE £1.50", 100, 160, 30).read().isEmpty())
    }

    @Test fun `neighbouring tags keep their own names and sizes`() {
        val tags = Sheet()
            .text("Salted Butter Block 250g", 60, 100, 20).text("£2.15", 100, 130, 45)
            .text("Spreadable Slightly Salted 500g", 420, 100, 20).text("£4.25", 470, 130, 45)
            .text("£1.99", 830, 130, 45)
            .read()
        assertEquals(listOf(215L, 425L, 199L), tags.map { it.priceCents })
        assertEquals(listOf("Salted Butter Block", "Spreadable Slightly Salted", ""), tags.map { it.name })
        assertEquals(listOf(250.0, 500.0, null), tags.map { it.size?.amount })
    }

    @Test fun `prices listed line under line are a receipt, not tags`() {
        val sheet = Sheet()
        listOf("Semi Skimmed Milk" to "£1.45", "Wheaten Bread" to "£1.20", "Potato Farls" to "£0.99", "Salted Butter" to "£2.15", "Free Range Eggs" to "£2.40", "TOTAL" to "£8.19")
            .forEachIndexed { i, (name, price) -> sheet.text(name, 100, 100 + i * 30, 20).text(price, 500, 100 + i * 30, 20) }
        assertTrue(sheet.read().isEmpty())
    }

    @Test fun `a price cut off by the photo's edge is left out`() {
        assertTrue(Sheet().text("Oat Crunchy", 860, 100, 20).text("£2.3", 900, 130, 50).read().isEmpty())
        assertTrue(Sheet().text("Oat Crunchy Granola", 0, 100, 20).text("2.30", 0, 130, 50).read().isEmpty())
    }

    @Test fun `loose goods by the kilo have that price for a kilo, to be checked`() {
        val tag = Sheet().text("Bananas Loose", 100, 100, 20).text("£1.10 per kg", 100, 130, 45).one()
        assertEquals(110L, tag.priceCents)
        assertEquals(PackSize(1.0, SizeUnit.KG), tag.size)
        assertEquals(ReadQuality.DOUBTFUL, tag.quality)
    }

    @Test fun `a saving is recognized without the word`() {
        val tag = Sheet().text("Ground Coffee Dark Roast", 100, 100, 20).text("17.99", 100, 130, 30).text("Member Price!", 100, 164, 16)
            .text("10.99", 100, 184, 50).text("$7.00", 100, 240, 16).one()
        assertEquals(1799L, tag.priceCents)
        assertEquals(1099L, tag.memberPriceCents)
    }

    @Test fun `no price is used for two tags`() {
        val tags = Sheet().text("Ground Coffee Dark Roast", 100, 100, 20).text("17.99", 100, 130, 30).text("Member Price 10.99", 100, 170, 40)
            .text("$7.00", 100, 220, 30).read()
        assertEquals(tags.toString(), 1, tags.count { it.priceCents == 1799L })
    }

    @Test(timeout = 20_000) fun `any jumble of prices comes to an end`() {
        val random = java.util.Random(7)
        val texts = listOf("£3", "£1.75", "2.65", "99p", "1099", "10", "99", "3 for £10", "was £3 now £2", "Clubcard Price", "Strawberry Yogurt Pots", "46p per 100g", "500g", "SALE", "£1.99 per kg")
        repeat(300) {
            val sheet = Sheet(600, 400)
            repeat(12) { sheet.text(texts[random.nextInt(texts.size)], random.nextInt(450), random.nextInt(340), 12 + random.nextInt(50)) }
            sheet.read().forEach { assertTrue(it.priceCents > 0) }
        }
    }
}
