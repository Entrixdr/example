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
