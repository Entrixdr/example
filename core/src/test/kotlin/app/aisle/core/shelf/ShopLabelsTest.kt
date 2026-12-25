package app.aisle.core.shelf

import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.core.OcrLine
import app.aisle.core.OcrWord
import app.aisle.core.PackSize
import app.aisle.core.SizeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

/** Electronic shelf labels and packs priced in the shop, laid out by hand, level and photographed at an angle. */
class ShopLabelsTest {
    /** Lays text out in a tag's own coordinates and tilts it: [slope] is the drop per pixel to the right. */
    private class Shelf(val slope: Double = 0.0) {
        val lines = mutableListOf<OcrLine>()

        fun label(x: Int, y: Int, vararg rows: Row): Shelf = apply {
            for (row in rows) {
                val letter = row.size * 0.55
                val words = Regex("\\S+").findAll(row.text).map { m ->
                    val left = x + row.dx + m.range.first * letter
                    val right = x + row.dx + (m.range.last + 1) * letter
                    val top = y + row.dy + slope * (left - x)
                    val bottom = y + row.dy + row.size + slope * (right - x)
                    OcrWord(m.value, OcrBox(left.roundToInt(), minOf(top, bottom - row.size).roundToInt(), right.roundToInt(), maxOf(bottom, top + row.size).roundToInt()))
                }.toList()
                val box = OcrBox(words.minOf { it.box.left }, words.minOf { it.box.top }, words.maxOf { it.box.right }, words.maxOf { it.box.bottom })
                lines += OcrLine(row.text, box, words)
            }
        }

        fun read() = ShelfTagParser.parse(OcrFrame(1600, 1200, lines))
    }

    private class Row(val text: String, val dx: Int, val dy: Int, val size: Int)

    private fun electronic(name: String, price: String, barcode: String = "8720389012345", per: String = "$price per ITEM") = arrayOf(
        Row(name, 0, 0, 16), Row("ITEM", 230, 0, 14), Row(price, 20, 24, 56), Row(per, 120, 86, 14), Row(barcode, 120, 130, 14),
    )

    private fun pack(name: String, price: String) = arrayOf(
        Row("CORNER FOODS", 10, 0, 22), Row(name, 14, 36, 18), Row(price, 18, 62, 30), Row("Use By 28/12/2026", 14, 98, 11),
        Row("PACKED 0.982 kg", 10, 126, 10), Row("2 041234 048498", 20, 160, 10),
    )

    private val slopes = listOf(0.0, 0.08, -0.08, 0.2, -0.2)

    @Test
    fun `an electronic label gives its name and price`() {
        for (slope in slopes) {
            val seen = Shelf(slope).label(300, 400, *electronic("BARLOW BEER MACHINE", "£145.00")).read()
            assertEquals("slope $slope", listOf("BARLOW BEER MACHINE" to 14500L), seen.map { it.name to it.priceCents })
            assertEquals("slope $slope", ReadQuality.GOOD, seen.single().quality)
        }
    }

    @Test
    fun `every price on an electronic label agrees with itself`() {
        for (cents in 100L..999L) {
            val price = "£%d.%02d".format(cents / 100, cents % 100)
            val seen = Shelf().label(300, 400, *electronic("BARLOW BEER MACHINE", price)).read()
            assertEquals(price, listOf(cents to ReadQuality.GOOD), seen.map { it.priceCents to it.quality })
        }
    }

    @Test
    fun `an electronic label whose two prices disagree is doubtful`() {
        val seen = Shelf().label(300, 400, *electronic("BARLOW BEER MACHINE", "£13.00", per = "£145.00 per ITEM")).read()
        assertTrue(seen.toString(), seen.all { it.quality == ReadQuality.DOUBTFUL })
    }

    @Test
    fun `an electronic label for loose goods is known to be for a kilo`() {
        for (slope in slopes) {
            val seen = Shelf(slope).label(300, 400, *electronic("ROOSTER POTATOES LOOSE", "£1.10", per = "£1.10 per KG")).read()
            assertEquals("slope $slope", listOf(110L to SizeUnit.KG), seen.map { it.priceCents to it.soldPer })
        }
        val pack = Shelf().label(300, 400, *electronic("CARROTS 1KG", "£0.69", per = "£0.69 per KG")).read()
        assertEquals(listOf(69L to null), pack.map { it.priceCents to it.soldPer })
    }

    @Test
    fun `a row of electronic labels keeps names and prices apart`() {
        for (slope in slopes) {
            val shelf = Shelf(slope)
            val truth = listOf("ELMLEA DOUBLE" to 270L, "MADEIRA CAKE" to 410L, "FRESH CUSTARD" to 99L)
            truth.forEachIndexed { i, (name, price) ->
                val text = if (price < 100) "${price}p" else "£${price / 100}.${price % 100}"
                val y = 500 + (slope * 420 * i).toInt()
                shelf.label(80 + 420 * i, y, *electronic(name, text, "50110040${1000 + i}7"))
            }
            assertEquals("slope $slope", truth, shelf.read().map { it.name to it.priceCents })
        }
    }

    @Test
    fun `offers on electronic labels are the price and ONLY is not the name`() {
        val seen = Shelf().label(100, 300, Row("ONLY £2", 0, 0, 40)).label(700, 300, Row("ONLY £1.40", 0, 0, 40))
            .label(100, 800, Row("SHERRY TRIFLE", 0, 0, 14), Row("ONLY £3.40", 0, 26, 44), Row("5011004012347", 60, 84, 12)).read()
        assertEquals(listOf("" to 200L, "" to 140L, "SHERRY TRIFLE" to 340L), seen.map { it.name to it.priceCents })
        assertTrue(seen.all { it.memberPriceCents == null })
    }

    @Test
    fun `packs from the counter have the product's name and their own price`() {
        for (slope in slopes) {
            val prices = listOf(4849L, 4279L, 4729L)
            val shelf = Shelf(slope)
            prices.forEachIndexed { i, price -> shelf.label(80 + 420 * i, 500 + (slope * 420 * i).toInt(), *pack("Turkey Fillet", "£${price / 100}.${price % 100}")) }
            val seen = shelf.read()
            assertEquals("slope $slope", prices, seen.map { it.priceCents })
            assertEquals("slope $slope", setOf("Turkey Fillet"), seen.map { it.name }.toSet())
        }
    }

    @Test
    fun `packs stacked on top of each other do not share a price`() {
        val seen = Shelf().label(400, 100, *pack("Turkey Fillet", "£42.79")).label(396, 300, *pack("Turkey Fillet", "£47.29")).read()
        assertEquals(listOf(4279L, 4729L), seen.map { it.priceCents })
        assertTrue(seen.all { it.memberPriceCents == null && it.name == "Turkey Fillet" })
    }

    @Test
    fun `identical labels are one row in the comparison and earn no star by themselves`() {
        val shelf = Shelf()
        repeat(3) { i -> shelf.label(80 + 420 * i, 500, Row("Butchers Stuffing 400g", 0, 0, 20), Row("£3.50", 10, 28, 44), Row("87.5p per 100g", 10, 80, 16)) }
        val ranked = ShelfComparer.rank(shelf.read(), false).ranked
        assertEquals(1, ranked.size)
        assertFalse(ranked.single().isBest)
    }

    @Test
    fun `a handwritten price with a dash is never read as another price`() {
        val seen = Shelf().label(300, 300, Row("Wreaths", 0, 0, 50), Row("3-50 each", 0, 70, 60)).read()
        assertTrue(seen.toString(), seen.isEmpty() || seen.single().let { it.priceCents == 350L && it.quality == ReadQuality.DOUBTFUL })
    }

    @Test
    fun `a price hidden behind glare is left out or doubtful`() {
        for (text in listOf("£4.", "£4.1", "£.10", "£ .99", "4 10 7", "£4.105")) {
            val seen = Shelf().label(300, 300, Row("MADEIRA CAKE", 0, 0, 16), Row(text, 20, 24, 56), Row("5011004012347", 120, 130, 14)).read()
            assertTrue("$text gave $seen", seen.all { it.quality == ReadQuality.DOUBTFUL })
        }
    }

    @Test
    fun `British offers`() {
        val any3 = Shelf().label(300, 300, Row("McVities Digestives 400g", 0, 0, 20), Row("£2.25", 0, 26, 60), Row("56.3p per 100g", 0, 92, 16), Row("Any 3 for £5", 0, 120, 30)).read().single()
        assertEquals(225L, any3.priceCents)
        assertEquals(3 to 500L, any3.multiBuy?.let { it.quantity to it.totalCents })
        assertEquals("McVities Digestives", any3.name)
        assertEquals(PackSize(400.0, SizeUnit.G), any3.size)

        val was = Shelf().label(300, 300, Row("Tayto Cheese & Onion 6 pack", 0, 0, 20), Row("Now £2", 0, 26, 60), Row("Was £3", 0, 96, 26)).read().single()
        assertEquals(200L, was.priceCents)
        assertEquals("Tayto Cheese & Onion", was.name)

        val card = Shelf().label(300, 300, Row("Lurpak Slightly", 0, -22, 18), Row("Salted 400g", 0, 0, 18), Row("£4.50", 0, 26, 56), Row("£1.13 per 100g", 0, 90, 14))
            .label(500, 300, Row("£3.50", 0, 10, 56), Row("88p per 100g", 0, 76, 14), Row("Clubcard Price", 0, 100, 22)).read().single()
        assertEquals(450L to 350L, card.priceCents to card.memberPriceCents)

        for (scheme in listOf("Nectar Price", "Lidl Plus", "with Nectar", "Clubcard Price")) {
            val seen = Shelf().label(300, 300, Row("Lurpak Slightly Salted 400g", 0, 0, 20), Row("£4.50", 0, 26, 56), Row("£3.50 $scheme", 0, 96, 40)).read().single()
            assertEquals(scheme, 450L to 350L, seen.priceCents to seen.memberPriceCents)
        }
    }

    @Test
    fun `an order of lines that changes nothing on the shelf changes nothing in the result`() {
        val shelf = Shelf(0.08).label(80, 500, *electronic("ELMLEA DOUBLE", "£2.70")).label(500, 534, *electronic("MADEIRA CAKE", "£4.10"))
        val expected = shelf.read()
        repeat(20) { seed ->
            assertEquals(expected, ShelfTagParser.parse(OcrFrame(1600, 1200, shelf.lines.shuffled(java.util.Random(seed.toLong())))))
        }
    }
}
