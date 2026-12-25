package app.aisle.ui.shelf

import app.aisle.core.Dimension
import app.aisle.core.MultiBuy
import app.aisle.core.OcrBox
import app.aisle.core.PackSize
import app.aisle.core.SizeUnit
import app.aisle.core.UnitPrice
import app.aisle.core.shelf.ReadQuality
import app.aisle.core.shelf.ShelfTag
import app.aisle.core.shelf.ShelfTagParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfReadingTest {
    private fun tag(
        name: String, cents: Long, grams: Int? = null, unit: SizeUnit = SizeUnit.G, quality: ReadQuality = ReadQuality.GOOD,
        member: Long? = null, left: Int = 0, offer: MultiBuy? = null,
    ) = ShelfTag(name, cents, grams?.let { PackSize(it.toDouble(), unit) }, null, offer, OcrBox(left, 0, left + 100, 50), quality, member)

    @Test fun `the marks count on over all that can be compared and are letters for the rest`() {
        val read = readingOf(
            listOf(tag("Jam", 200, 400), tag("Honey", 300, 400), tag("Sauce", 100, 500, SizeUnit.ML), tag("Card", 50, left = 300), tag("Bow", 99)),
            hasCard = false,
        )
        assertEquals(listOf("1", "2", "3", "A", "B"), read.results.rows.map { it.mark })
        assertEquals(listOf(Dimension.WEIGHT, Dimension.VOLUME), read.results.groups.map { it.dimension })
        assertEquals(listOf("Bow", "Card"), read.results.notCompared.map { it.name })
        assertEquals("Honey", read.tags.getValue("2").name)
    }

    @Test fun `the clearly read best value is told apart from a doubtful cheaper one`() {
        val read = readingOf(
            listOf(
                tag("Blurred", 100, 500, quality = ReadQuality.DOUBTFUL), tag("Clear", 200, 500), tag("Dear", 300, 500),
                tag("Dearest and blurred", 400, 500, quality = ReadQuality.DOUBTFUL),
            ),
            hasCard = false,
        )
        assertEquals(
            listOf(RowNote.CHECK_TAG_MAYBE_BEST, RowNote.BEST_OF_CLEAR, RowNote.NONE, RowNote.CHECK_TAG),
            read.results.rows.map { it.note },
        )
        assertEquals(listOf("2"), read.outlines { androidx.compose.ui.geometry.Rect.Zero }.filter { it.isBest }.map { it.mark })
    }

    @Test fun `a doubtful tag cheaper than the only clear one leaves no best value and may be the cheapest`() {
        val read = readingOf(
            listOf(
                tag("Blurred", 100, 500, quality = ReadQuality.DOUBTFUL), tag("Clear", 200, 500),
                tag("Dear and blurred", 400, 500, quality = ReadQuality.DOUBTFUL),
            ),
            hasCard = false,
        )
        assertEquals(listOf(RowNote.CHECK_TAG_MAYBE_BEST, RowNote.NONE, RowNote.CHECK_TAG), read.results.rows.map { it.note })
    }

    @Test fun `doubtful tags alone give no best value`() {
        val read = readingOf(List(3) { tag("Jam $it", 100L + it, 500, quality = ReadQuality.DOUBTFUL) }, hasCard = false)
        assertTrue(read.results.rows.all { it.note == RowNote.CHECK_TAG })
    }

    @Test fun `card prices count only with the card`() {
        val tags = listOf(tag("Jam", 300, 500, member = 100), tag("Honey", 200, 500))
        val without = readingOf(tags, hasCard = false).results.rows
        assertEquals(listOf("Honey", "Jam"), without.map { it.name })
        assertEquals(300L, without[1].priceCents)
        assertEquals(CardPrice(100, withoutCardCents = 300, hasCard = false), without[1].card)
        val with = readingOf(tags, hasCard = true).results.rows
        assertEquals(listOf("Jam", "Honey"), with.map { it.name })
        assertEquals(100L, with[0].priceCents)
    }

    @Test fun `a price only for card holders is no price for others`() {
        val lone = listOf(tag("Jam", 100, 500, member = 100))
        val row = readingOf(lone, hasCard = false).results.notCompared.single()
        assertNull(row.priceCents)
        assertEquals(CardPrice(100, withoutCardCents = null, hasCard = false), row.card)
        assertEquals(100L, readingOf(lone, hasCard = true).results.rows.single().priceCents)
    }

    @Test fun `tags that read the same at both sizes are sure`() = runBlocking {
        val photo = jamShelf()
        val read = readTwice { scale -> photo.scaled(scale) }
        assertEquals(listOf(160L, 189L, 220L), read.sure.map { it.priceCents }.sorted())
        assertEquals(3, read.all.size)
        assertTrue(read.all.all { it.quality == ReadQuality.GOOD })
    }

    @Test fun `a tag read at one size only is there once and doubtful`() = runBlocking {
        val large = Page().tag("Strawberry Jam 340g", "£1.89", left = 40).tag("Raspberry Jam 454g", "£1.60", left = 440).frame()
        val small = Page().tag("Strawberry Jam 340g", "£1.89", left = 40).tag("Raspberry Jam 454g", "£1.80", left = 440)
            .tag("Apricot Jam 370g", "£2.20", left = 840).frame()
        val read = readTwice { scale -> (if (scale == 1.0) large else small).scaled(scale) }
        assertEquals(listOf(189L), read.sure.map { it.priceCents })
        val doubtful = read.all - read.sure.toSet()
        assertEquals(listOf(160L, 220L), doubtful.map { it.priceCents }.sorted())
        assertTrue(doubtful.all { it.quality == ReadQuality.DOUBTFUL })
    }

    @Test fun `boxes are those of the photo whatever size it was read at`() = runBlocking {
        val only = Page().tag("Apricot Jam 370g", "£2.20", left = 840).frame()
        val read = readTwice { scale -> if (scale == 1.0) Page().text("Shelf", 10, 10, 20).frame() else only.scaled(scale) }
        val expected = ShelfTagParser.parse(only).single().box
        val box = read.all.single().box
        assertTrue("$box $expected", kotlin.math.abs(box.left - expected.left) <= 2 && kotlin.math.abs(box.bottom - expected.bottom) <= 2)
    }

    @Test fun `real photos give each tag once`() = runBlocking {
        for (name in listOf("tag_65793_0", "tag_47978_0", "tag_uk12376_0", "tag_52523_0")) {
            val photo = realFrame("tags/$name")
            val read = readTwice { scale -> photo.scaled(scale) }
            assertEquals(name, ShelfTagParser.parse(photo).size, read.all.size)
        }
    }

    @Test fun `small print is read again larger and large print smaller`() {
        fun page(letters: Int, width: Int = 3000, height: Int = 2600) =
            Page(width, height).apply { repeat(5) { text("Strawberry jam", 10, it * 100, letters) } }.frame()
        assertEquals(0.5, secondScale(page(60)), 0.0)
        assertTrue(secondScale(page(20)) in 1.4..1.6)
        assertEquals(1.6, secondScale(page(20, 1500, 1000)), 0.0)
        assertTrue("a larger copy of a very large photo does not fit in memory", secondScale(page(20, 8000, 6000)) < 1)
    }

    @Test fun `amounts are written as on a British tag`() {
        assertEquals("46p per 100 g", unitPriceText(UnitPrice(46.0, SizeUnit.G, 100.0), "£"))
        assertEquals("45.8p per 100 g", unitPriceText(UnitPrice(45.83, SizeUnit.G, 100.0), "£"))
        assertEquals("£1.25 per 100 ml", unitPriceText(UnitPrice(125.4, SizeUnit.ML, 100.0), "£"))
        assertEquals("£1.00 per 100 g", unitPriceText(UnitPrice(99.99, SizeUnit.G, 100.0), "£"))
        assertEquals("12.5c each", unitPriceText(UnitPrice(12.5, SizeUnit.COUNT), "€"))
        assertEquals("$0.22 per oz", unitPriceText(UnitPrice(21.8, SizeUnit.OZ), "$"))
        assertEquals("500 g", sizeText(PackSize(500.0, SizeUnit.G)))
        assertEquals("6 x 330 ml", sizeText(PackSize(330.0, SizeUnit.ML, 6)))
        assertEquals("1 kg", sizeText(PackSize(1000.0, SizeUnit.G)))
        assertEquals("4 x 1.5 L", sizeText(PackSize(1500.0, SizeUnit.ML, 4)))
        assertEquals("1.5 L", sizeText(PackSize(1.5, SizeUnit.L)))
        assertEquals("24 pack", sizeText(PackSize(12.0, SizeUnit.COUNT, 2)))
        assertEquals("50p", shortMoney(50, "£"))
        assertEquals("£1.50", shortMoney(150, "£"))
        assertEquals("$0.50", shortMoney(50, "$"))
        assertEquals("3 for £10.00", offerText(MultiBuy(3, 1000), "£"))
    }

    @Test fun `typed prices are understood`() {
        assertEquals(listOf(250L, 250L, 200L, 99L, 1050L, 205L), listOf("2.50", "2,5", "£2", "99p", " 10.50 ", "2.05").map { parsePrice(it) })
        for (bad in listOf("", ".", "abc", "2.505", "2.5.0", "-3", "1234567")) assertNull(bad, parsePrice(bad))
        assertEquals("2.05", priceInput(205))
        assertEquals("", priceInput(null))
    }
}
