package app.aisle.core.shelf

import app.aisle.core.OcrBox
import app.aisle.core.PackSize
import app.aisle.core.SizeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TagBarcodesTest {
    private fun tag(left: Int, top: Int, right: Int, bottom: Int, cents: Long = 250) =
        ShelfTag("", cents, null, null, null, OcrBox(left, top, right, bottom), ReadQuality.GOOD)

    private fun barcode(left: Int, top: Int, right: Int, bottom: Int, digits: String = CUSTARD) = SeenBarcode(digits, OcrBox(left, top, right, bottom))

    private fun joined(tags: List<ShelfTag>, vararg barcodes: SeenBarcode) =
        barcodesOn(tags, barcodes.toList()).map { (tag, barcode) -> tag.priceCents to barcode.digits }.toMap()

    /** Price only, 176 by 64. */
    private val price = tag(100, 100, 276, 164)

    @Test fun `a tilted electronic label with nothing but its price read gets the barcode under it`() {
        for (degrees in listOf(-15.0, -8.0, 0.0, 8.0, 15.0)) {
            val shelf = TiltedShelf(degrees).label("£2.50", CUSTARD)
            val tag = shelf.tags().single()
            assertEquals("$degrees", "" to 250L, tag.name to tag.priceCents)
            assertEquals("$degrees", mapOf(tag to shelf.products.single()), barcodesOn(listOf(tag), shelf.barcodes))
        }
    }

    @Test fun `a tilted electronic label can be compared once its product is known`() {
        val shelf = TiltedShelf(15.0).label("£2.50", CUSTARD).label("£1.80", CREAM, column = 1)
        val listed = mapOf(
            CUSTARD to ListedProduct("Avonmore Fresh Custard", PackSize(500.0, SizeUnit.G)),
            CREAM to ListedProduct("Avonmore Custard", PackSize(300.0, SizeUnit.G)),
        )
        val tags = shelf.tags()
        assertTrue(ShelfComparer.rank(tags, false).ranked.all { it.unitPrice == null })
        val named = withProducts(tags, barcodesOn(tags, shelf.barcodes).mapValues { listed[it.value.digits] })
        val ranked = ShelfComparer.rank(named, false).ranked
        assertEquals(listOf("Avonmore Fresh Custard" to true, "Avonmore Custard" to false), ranked.map { it.tag.name to it.isBest })
        assertEquals(listOf(50.0, 60.0), ranked.map { it.unitPrice!!.cents })
        assertTrue(ranked.all { it.tag.quality == ReadQuality.GOOD })
    }

    @Test fun `a row of tilted labels keeps its barcodes apart`() {
        val prices = listOf("£2.50" to 250L, "£1.99" to 199L, "£145.00" to 14500L)
        for (degrees in listOf(-15.0, 0.0, 15.0)) {
            val shelf = TiltedShelf(degrees)
            prices.forEachIndexed { i, (text, _) -> shelf.label(text, "500016819849$i", column = i) }
            val tags = shelf.tags()
            assertEquals("$degrees", prices.mapIndexed { i, (_, cents) -> cents to "500016819849$i" }.toMap(), joined(tags, *shelf.barcodes.toTypedArray()))
        }
    }

    @Test fun `a barcode inside the tag belongs to it`() {
        assertEquals(mapOf(250L to CUSTARD), joined(listOf(tag(100, 100, 400, 260)), barcode(260, 200, 390, 250)))
    }

    @Test fun `a barcode right beside or right below belongs to the tag`() {
        assertEquals(mapOf(250L to CUSTARD), joined(listOf(price), barcode(284, 120, 400, 160)))
        assertEquals(mapOf(250L to CUSTARD), joined(listOf(price), barcode(120, 180, 240, 210)))
    }

    @Test fun `a barcode further away belongs to nothing`() {
        assertEquals(emptyMap<Long, String>(), joined(listOf(price), barcode(120, 300, 240, 340)))
        assertEquals(emptyMap<Long, String>(), joined(listOf(price), barcode(420, 120, 540, 160)))
        assertEquals("what stands left of a price is the end of the next label", emptyMap<Long, String>(), joined(listOf(price), barcode(-60, 160, 60, 190)))
    }

    @Test fun `distances grow with the tag`() {
        fun OcrBox.times(by: Int) = OcrBox(left * by, top * by, right * by, bottom * by)
        val near = barcode(280, 170, 400, 200)
        val far = barcode(300, 170, 420, 200)
        for (by in 1..4) {
            val tag = price.copy(box = price.box.times(by))
            assertEquals("$by", 1, joined(listOf(tag), near.copy(box = near.box.times(by))).size)
            assertEquals("$by", 0, joined(listOf(tag), far.copy(box = far.box.times(by))).size)
        }
    }

    @Test fun `a barcode above the tag is on a pack on the shelf`() {
        assertEquals(emptyMap<Long, String>(), joined(listOf(price), barcode(120, 60, 240, 96)))
    }

    @Test fun `a barcode standing on end is not the product's`() {
        assertEquals(emptyMap<Long, String>(), joined(listOf(price), barcode(84, 90, 98, 220)))
        assertEquals(mapOf(250L to CUSTARD), joined(listOf(price), barcode(84, 90, 98, 220, "5000168198491"), barcode(180, 180, 290, 210)))
    }

    @Test fun `a barcode that could be on two tags is on neither`() {
        val left = tag(100, 100, 276, 164, 250)
        val right = tag(330, 100, 506, 164, 199)
        assertEquals("in the middle", emptyMap<Long, String>(), joined(listOf(left, right), barcode(283, 180, 323, 200)))
        assertEquals("inside both", emptyMap<Long, String>(), joined(listOf(left, tag(150, 90, 300, 180, 199)), barcode(180, 130, 260, 160)))
        assertEquals("between two rows", emptyMap<Long, String>(), joined(listOf(left, tag(100, 200, 276, 264, 199)), barcode(120, 172, 240, 194)))
    }

    @Test fun `a barcode belongs to the tag it is clearly closer to`() {
        val left = tag(100, 100, 276, 164, 250)
        val right = tag(420, 100, 596, 164, 199)
        assertEquals(mapOf(250L to CUSTARD), joined(listOf(left, right), barcode(220, 176, 340, 200)))
        assertEquals(mapOf(199L to CUSTARD), joined(listOf(left, right), barcode(440, 176, 560, 200)))
    }

    @Test fun `of two barcodes at one tag the closer one counts, and neither when they are as close`() {
        assertEquals(mapOf(250L to CUSTARD), joined(listOf(price), barcode(150, 168, 260, 190), barcode(150, 230, 260, 244, "5000168198491")))
        assertEquals(emptyMap<Long, String>(), joined(listOf(price), barcode(100, 180, 180, 200), barcode(190, 180, 270, 200, "5000168198491")))
        assertEquals("the same one found twice is one", mapOf(250L to CUSTARD), joined(listOf(price), barcode(150, 170, 260, 190), barcode(152, 172, 262, 192)))
    }

    @Test fun `nothing to join gives nothing`() {
        assertTrue(barcodesOn(emptyList(), listOf(barcode(0, 0, 100, 30))).isEmpty())
        assertTrue(barcodesOn(listOf(price), emptyList()).isEmpty())
    }

    private companion object {
        const val CUSTARD = "5011004012347"
        const val CREAM = "5011004012354"
    }
}
