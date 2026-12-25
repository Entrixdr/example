package app.aisle.core.shelf

import app.aisle.core.PackSize
import app.aisle.core.SizeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tags on which the recognizer got something important wrong. The answer may be missing or doubtful, never wrong and certain. */
class MisreadTagsTest {
    private fun List<ShelfTag>.certain() = filter { it.quality == ReadQuality.GOOD }

    @Test
    fun `a pound sign read as a digit never makes a price ten pounds dearer`() {
        // The phone's recognizer returns "21.48" for £1.48 and "22.04" for £2.04.
        for (misread in listOf("21.48", "61.48", "11.48", "81.48", "212.60")) {
            val seen = Sheet().text("Elmlea Double Cream", 100, 200, 20).text(misread, 110, 226, 50)
                .text("Clover Spread", 500, 200, 20).text("£2.10", 510, 226, 50).read()
            assertEquals(misread, listOf(210L), seen.map { it.priceCents })
        }
    }

    @Test
    fun `a two digit price without a pound sign is not certain when nothing says which country it is`() {
        val seen = Sheet().text("Elmlea Double Cream", 100, 200, 20).text("21.48", 110, 226, 50).read()
        assertTrue(seen.toString(), seen.certain().isEmpty())
    }

    @Test
    fun `the unit price tells a pound sign from a digit`() {
        fun tag(price: String, unit: String) = Sheet().text("Elmlea Double Cream 500g", 100, 200, 20).text(price, 110, 226, 50).text(unit, 110, 284, 18).read().single()
        assertEquals(148L, tag("21.48", "29.6p per 100g").priceCents)
        assertEquals(2148L, tag("21.48", "£4.30 per 100g").priceCents)
        assertEquals(ReadQuality.GOOD, tag("21.48", "29.6p per 100g").quality)
    }

    @Test
    fun `American prices without a dollar sign are still read`() {
        val tag = Sheet().text("FRENCH ROAST COFFEE", 100, 200, 20).text("12 OZ", 100, 224, 18).text("17.99", 200, 226, 50).text("$1.50 PER OZ", 340, 250, 18).read().single()
        assertEquals(1799L to ReadQuality.GOOD, tag.priceCents to tag.quality)
    }

    @Test
    fun `when the large price cannot be read a smaller number does not take its place`() {
        for (garbled in listOf("$7.490", "58.390", "$7.4g0", "7.4990")) {
            val seen = Sheet().text("DILL WEED ORG", 100, 100, 26).text(garbled, 100, 130, 55).text("$9.25", 100, 188, 33)
                .text("0-89836-18604", 100, 230, 23).read()
            assertTrue("$garbled gave $seen", seen.isEmpty())
        }
        val bare = Sheet().text("DANO PREM-O", 100, 100, 18).text("626", 110, 120, 86).text("$184", 220, 190, 39).read()
        assertTrue(bare.toString(), bare.isEmpty())
    }

    @Test
    fun `a pence unit price does not become the price when its unit cannot be read`() {
        // The next tag's own price is hidden or beyond the edge of the photo.
        for (unitPrice in listOf("46p", "46p p", "46p pe", "46p pei", "46p per ot")) {
            val seen = Sheet().text("Elmlea Double Cream", 100, 200, 20).text("£2.10", 110, 226, 50)
                .text("Clover Spread", 600, 200, 20).text("500g", 600, 222, 20).text(unitPrice, 600, 250, 20).read()
            assertEquals(unitPrice, listOf(210L), seen.map { it.priceCents })
        }
        val alone = Sheet().text("Clover Spread", 600, 200, 20).text("500g", 600, 222, 20).text("46p pe", 600, 250, 20).read()
        assertTrue(alone.toString(), alone.isEmpty())
    }

    @Test
    fun `a pence price next to larger ones is still read`() {
        val seen = Sheet().text("Elmlea Double Cream", 100, 200, 20).text("£2.10", 110, 226, 50)
            .text("Clover Spread", 600, 200, 20).text("500g", 600, 222, 20).text("85p", 610, 246, 34).read()
        assertEquals(listOf(210L, 85L), seen.map { it.priceCents })
    }

    @Test
    fun `pounds whose pence are cut off after the point are no round price`() {
        fun beside(price: String, unitPrice: String) = Sheet(width = 720).text("Elmlea Double Cream", 100, 200, 20).text("£2.10", 110, 226, 50)
            .text("Clover Spread 500g", 420, 200, 20).text(unitPrice, 420, 240, 16).text(price, 630, 210, 50).read().map { it.priceCents }
        assertEquals(listOf(210L), beside("£2.", "46p per ot"))
        assertEquals(listOf(210L), beside("£2.", "46p per 100g"))
        assertEquals("the unit price shows that the point was a speck", listOf(210L, 200L), beside("£2.", "40p per 100g"))
    }

    @Test
    fun `a unit price in cents whose sign was read as a digit is not a second price`() {
        val tag = Sheet().text("S SEL COND SOUP CREAM OF CHICKEN", 100, 100, 16).text("10.5 OZ", 100, 124, 18).text("199", 190, 130, 46)
            .text("25010067", 280, 124, 18).text("19.00", 290, 150, 23).read().single()
        assertEquals(199L to null, tag.priceCents to tag.memberPriceCents)
        assertEquals(PackSize(10.5, SizeUnit.OZ), tag.size)
        assertEquals(19.0, tag.printedUnitPrice!!.cents, 0.01)
        assertEquals(ReadQuality.GOOD, tag.quality)
    }

    @Test
    fun `pence from a unit price are not the price of a tag cut in two`() {
        val seen = Sheet().text("Alpr", 60, 262, 14).text("46p", 60, 297, 17).text("£2.30", 160, 250, 32)
            .text("Alpro Big Pot", 280, 246, 15).text("£2.30", 390, 250, 32).text("Vanilla Yog", 280, 264, 15).read()
        assertEquals(listOf(230L, 230L), seen.map { it.priceCents })
    }

    @Test
    fun `a unit price beyond another price belongs to that one`() {
        val seen = Sheet(720, 475).text("Alpro Big Pot", 274, 209, 15).text("£2.30", 356, 211, 30).text("4.6p per OZ", 276, 249, 17)
            .text("£2.65", 516, 213, 42).text("£1.75", 640, 207, 32).read()
        assertTrue(seen.toString(), seen.none { it.priceCents == 175L && it.quality == ReadQuality.GOOD })
        assertTrue(seen.toString(), seen.none { it.priceCents != 230L && it.printedUnitPrice != null })
    }

    @Test
    fun `the jar above the shelf does not name the tag below it`() {
        val seen = Sheet().text("ROSEMARY", 120, 150, 34).text("NET 10-8507", 130, 270, 22).text("$7.65", 200, 300, 60).text("9.00 PER OZ", 100, 306, 22).read()
        assertEquals(listOf(""), seen.map { it.name })
    }

    @Test
    fun `a card price is known by its label even when the words ran together`() {
        for (label in listOf("MemberPrice!", "MemberPrioe!", "ClubcardPrice", "NectarPrice")) {
            val seen = Sheet().text("ORGNC COFFEE ITALIAN ROAST", 100, 100, 20).text(label, 100, 190, 36).text("8.49", 100, 230, 90).read()
            assertTrue("$label gave $seen", seen.all { it.memberPriceCents == 849L && it.quality == ReadQuality.DOUBTFUL })
            assertEquals(label, 1, seen.size)
        }
    }

    @Test
    fun `a size that may have lost its point is not used when the unit price says so`() {
        // .12 OZ at $116.58 an ounce, with both points lost.
        val tag = Sheet().text("SPICE ISLAND VANILLA BEAN", 100, 100, 24).text("12 OZ", 120, 130, 22).text("11658 PER OZ", 100, 156, 20).text("$13.99", 280, 130, 60).read().single()
        assertEquals(1399L, tag.priceCents)
        assertTrue(tag.toString(), tag.size == null || tag.size == PackSize(0.12, SizeUnit.OZ))
    }

    @Test
    fun `packs weighed as one or each are settled by the unit price`() {
        fun size(name: String, price: String, unit: String) = Sheet().text(name, 100, 200, 20).text(price, 110, 226, 50).text(unit, 110, 284, 18).read().single().size!!.baseAmount
        assertEquals(1660.0, size("Heinz Baked Beans 4 pack 415g", "£3.75", "22.6p per 100g"), 0.1)
        assertEquals(150.0, size("Tayto Cheese Onion 6 pack 150g", "£2.00", "£1.33 per 100g"), 0.1)
    }

    @Test
    fun `a size and a unit price that fit in two ways give no size`() {
        // .85 oz at $9.00 an ounce, or 85 oz at 9.0¢: a hundredfold difference in value.
        val tag = Sheet().text("SPICE ISLAND ROSEMARY", 100, 100, 24).text("85 OZ", 120, 130, 14).text("9.00 PER OZ", 100, 150, 16).text("$7.65", 280, 130, 50).read().single()
        assertEquals(765L, tag.priceCents)
        assertTrue(tag.toString(), tag.size == null || tag.size!!.baseAmount < 30)
        assertTrue(tag.toString(), tag.printedUnitPrice == null || tag.printedUnitPrice!!.cents == 900.0)
    }

    @Test
    fun `a pound sign read as the letter C still starts a price`() {
        assertEquals(listOf(125L, 125L), Sheet().text("C1.25", 100, 200, 24).text("c1,25", 330, 196, 24).read().map { it.priceCents })
    }

    @Test
    fun `a unit price in cents without its point still confirms the price`() {
        val tag = Sheet().text("CMPBL COND SOUP CONSOMME", 100, 100, 11).text("10.5 02", 90, 118, 12).text("249", 170, 126, 45).text("238¢", 270, 150, 14).read().single()
        assertEquals(ReadQuality.GOOD, tag.quality)
        assertEquals(PackSize(10.5, SizeUnit.OZ), tag.size)
        assertEquals(23.8, tag.printedUnitPrice!!.cents, 1e-9)
    }

    @Test
    fun `pence per something unreadable are never per ounce`() {
        val tag = Sheet().text("Alpro Big Pot", 283, 259, 13).text("Yog Alt 500G", 285, 281, 14).text("£2.30", 380, 261, 25).text("46p per o", 288, 301, 10).read().single()
        assertEquals(ReadQuality.GOOD, tag.quality)
        assertEquals(SizeUnit.G to 100.0, tag.printedUnitPrice!!.let { it.unit to it.per })
    }

    @Test
    fun `a logo read as a sign behind the price does not hide it`() {
        val tag = Sheet().text("FRONTIER HERB BERBERE ORG", 100, 100, 22).text("5.99%", 110, 126, 64).text("$2.61 UNIT PRICE PER WOZ", 100, 194, 24).read().single()
        assertEquals(599L, tag.priceCents)
    }

    @Test
    fun `a lost point in the unit price alone leaves the size as printed`() {
        val tag = Sheet().text("TOASTED SESAME", 100, 100, 14).text("2 OZ", 330, 104, 14).text("$10.49", 120, 120, 50).text("$5245 PER OZ", 330, 150, 12).read().single()
        assertEquals(PackSize(2.0, SizeUnit.OZ), tag.size)
        assertEquals(524.5, tag.printedUnitPrice!!.cents, 1e-9)
    }

    @Test
    fun `a unit price below the price does not cut its tag in two`() {
        val seen = Sheet(1600, 993).text("4 OZ", 4, 413, 13).text("FRONTIER HERB", 203, 382, 23).text("PUMPKIN PIE SPICE", 200, 408, 20)
            .text("1.72 OZ", 411, 414, 15).text("5.99", 201, 432, 60).text("$3.49", 203, 493, 42).text("UNIT PRICE", 296, 498, 14).text("PER WOZ", 297, 511, 17)
            .text("FRONTIER HERB", 668, 384, 23).text("SAFFRON", 664, 404, 24).text("0.5 GM", 878, 412, 15).text("13.49", 665, 434, 60)
            .text("85", 1539, 433, 60).text("$2.86", 1543, 498, 33).read()
        assertEquals(listOf(599L, 1349L), seen.map { it.priceCents })
        assertEquals(PackSize(1.72, SizeUnit.OZ), seen[0].size)
        assertEquals("FRONTIER HERB PUMPKIN PIE SPICE", seen[0].name)
        assertEquals(PackSize(0.5, SizeUnit.G), seen[1].size)
    }

    @Test
    fun `a small number right under the price is not a tag of its own`() {
        val seen = Sheet().text("SPICY CURRY POWDER", 100, 100, 22).text("$8.39", 100, 124, 52).text("$3.00", 104, 178, 26)
            .text("CURRY PWDR", 500, 100, 22).text("749", 500, 124, 58).text("$9.25", 502, 184, 30).read()
        assertTrue(seen.toString(), seen.none { it.priceCents == 300L || it.priceCents == 925L })
        assertTrue(seen.toString(), seen.any { it.priceCents == 839L })
    }
}
