package app.aisle.core.shelf

import app.aisle.core.Dimension
import app.aisle.core.MultiBuy
import app.aisle.core.OcrBox
import app.aisle.core.PackSize
import app.aisle.core.SizeUnit
import app.aisle.core.UnitPrice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Random

class ShelfComparerAttackTest {
    private var next = 0

    private fun tag(
        name: String,
        price: Long,
        size: PackSize? = null,
        unit: UnitPrice? = null,
        member: Long? = null,
        multi: MultiBuy? = null,
        quality: ReadQuality = ReadQuality.GOOD,
    ) = ShelfTag(name, price, size, unit, multi, OcrBox(300 * next, 100, 300 * next++ + 200, 200), quality, member)

    private fun g(amount: Double, packs: Int = 1) = PackSize(amount, SizeUnit.G, packs)
    private fun rank(vararg tags: ShelfTag, member: Boolean = false) = ShelfComparer.rank(tags.toList(), member).ranked

    @Test
    fun `price per 100 is exact to the penny shown`() {
        val random = Random(7)
        repeat(3000) {
            val price = 1L + random.nextInt(9000)
            val grams = 1 + random.nextInt(5000)
            val packs = 1 + random.nextInt(12)
            val exact = BigDecimal(price * 100).divide(BigDecimal(grams.toLong() * packs), 4, RoundingMode.HALF_UP)
            val got = rank(tag("a", price, g(grams.toDouble(), packs)), tag("b", 5000, g(100.0))).single { it.tag.name == "a" }.unitPrice!!
            assertEquals(SizeUnit.G, got.unit)
            assertEquals(100.0, got.per, 0.0)
            assertEquals("$price for $packs x $grams g", exact.toDouble(), got.cents, 0.00006)
        }
    }

    @Test
    fun `kilos and litres are shown per 100 so rows can be read side by side`() {
        val seen = rank(tag("big", 450, PackSize(1.5, SizeUnit.KG)), tag("small", 180, g(500.0)), tag("printed", 210, null, UnitPrice(420.0, SizeUnit.KG)))
        assertEquals(listOf("big" to 30.0, "small" to 36.0, "printed" to 42.0), seen.map { it.tag.name to Math.round(it.unitPrice!!.cents * 1e6) / 1e6 })
        assertTrue(seen.all { it.unitPrice!!.unit == SizeUnit.G && it.unitPrice.per == 100.0 })
        val drinks = rank(tag("litre", 125, PackSize(1.0, SizeUnit.L)), tag("cans", 330, PackSize(330.0, SizeUnit.ML, 6)))
        assertTrue(drinks.all { it.unitPrice!!.unit == SizeUnit.ML && it.unitPrice.per == 100.0 })
        assertEquals(12.5, drinks[0].unitPrice!!.cents, 1e-9)
    }

    @Test
    fun `ounce tags stay in ounces`() {
        val seen = rank(tag("a", 1799, PackSize(12.0, SizeUnit.OZ)), tag("b", 600, PackSize(1.0, SizeUnit.LB)))
        assertTrue(seen.all { it.unitPrice!!.unit == SizeUnit.OZ && it.unitPrice.per == 1.0 })
        assertEquals(37.5, seen[0].unitPrice!!.cents, 1e-6)
        assertEquals(1799 / 12.0, seen[1].unitPrice!!.cents, 1e-6)
    }

    @Test
    fun `mixed kinds are never ranked against each other`() {
        val seen = rank(
            tag("yogurt", 230, g(500.0)), tag("milk", 100, PackSize(1.0, SizeUnit.L)), tag("eggs", 90, PackSize(6.0, SizeUnit.COUNT)),
            tag("cheese", 400, g(350.0)), tag("unknown", 50),
        )
        assertEquals(listOf("yogurt", "cheese"), seen.take(2).map { it.tag.name })
        assertEquals("unknown", seen.last().tag.name)
        assertNull(seen.last().unitPrice)
        assertEquals(listOf("yogurt"), seen.filter { it.isBest }.map { it.tag.name })
    }

    @Test
    fun `sizes that cannot be true are ignored`() {
        val absurd = listOf(g(0.0), g(-5.0), g(Double.NaN), g(Double.POSITIVE_INFINITY), g(500.0, 0), g(1e-9), g(1e12))
        for (size in absurd) {
            val seen = rank(tag("odd", 100, size), tag("a", 230, g(500.0)), tag("b", 260, g(500.0)))
            assertEquals("$size", listOf("a"), seen.filter { it.isBest }.map { it.tag.name })
            assertEquals("$size", listOf("a", "b", "odd"), seen.map { it.tag.name })
            assertNull("$size", seen.last().unitPrice)
        }
        for (unit in listOf(UnitPrice(0.0, SizeUnit.G, 100.0), UnitPrice(46.0, SizeUnit.G, 0.0), UnitPrice(Double.NaN, SizeUnit.G, 100.0))) {
            assertNull("$unit", rank(tag("odd", 100, null, unit)).single().unitPrice)
        }
    }

    @Test
    fun `a free or negative price is never the best value`() {
        val seen = rank(tag("zero", 0, g(500.0)), tag("a", 230, g(500.0)), tag("b", 260, g(500.0)))
        assertEquals(listOf("a"), seen.filter { it.isBest }.map { it.tag.name })
    }

    @Test
    fun `card prices count only with the card`() {
        val a = tag("a", 265, g(500.0), member = 175)
        val b = tag("b", 230, g(500.0))
        assertEquals(listOf("b", "a"), rank(a, b).map { it.tag.name })
        assertEquals(53.0, rank(a, b)[1].unitPrice!!.cents, 1e-9)
        assertEquals(listOf("a", "b"), rank(a, b, member = true).map { it.tag.name })
        assertEquals(35.0, rank(a, b, member = true)[0].unitPrice!!.cents, 1e-9)
    }

    @Test
    fun `without a size the printed unit price is not used for the other kind of price`() {
        val both = tag("a", 265, null, UnitPrice(53.0, SizeUnit.G, 100.0), member = 175)
        val other = tag("b", 200, g(500.0))
        assertEquals(53.0, rank(both, other).single { it.tag.name == "a" }.unitPrice!!.cents, 1e-9)
        val cheaper = rank(both, other, member = true).single { it.tag.name == "a" }.unitPrice!!.cents
        assertTrue("$cheaper", cheaper in 34.99..53.01)
    }

    @Test
    fun `offers count at their share and never raise the price`() {
        val seen = rank(tag("single", 400, g(500.0)), tag("offer", 400, g(500.0), multi = MultiBuy(3, 1000)), tag("silly", 390, g(500.0), multi = MultiBuy(2, 900)))
        assertEquals(listOf("offer", "silly", "single"), seen.map { it.tag.name })
        assertEquals(1000 / 3.0 / 5.0, seen[0].unitPrice!!.cents, 1e-9)
        assertEquals(78.0, seen[1].unitPrice!!.cents, 1e-9)
        assertEquals(80.0, rank(tag("x", 400, g(500.0), multi = MultiBuy(0, 100)))[0].unitPrice!!.cents, 1e-9)
    }

    @Test
    fun `ties within half a percent share the star and wider gaps do not`() {
        val tied = rank(tag("a", 1000, g(500.0)), tag("b", 1004, g(500.0)), tag("c", 1006, g(500.0)))
        assertEquals(listOf(true, true, false), tied.map { it.isBest })
    }

    @Test
    fun `doubtful tags are ranked but never best and never make a lone tag best`() {
        val seen = rank(tag("sure", 300, g(500.0)), tag("unsure", 100, g(500.0), quality = ReadQuality.DOUBTFUL))
        assertEquals(listOf("unsure", "sure"), seen.map { it.tag.name })
        assertFalse(seen[0].isBest)
    }

    @Test
    fun `one tag alone gets no star and no tags give no rows`() {
        assertFalse(rank(tag("a", 100, g(500.0))).single().isBest)
        assertEquals(0, rank().size)
    }

    @Test
    fun `the dimension with most tags comes first and tags without a unit price keep shelf order`() {
        fun at(name: String, x: Int, y: Int) = ShelfTag(name, 100, null, null, null, OcrBox(x, y, x + 100, y + 60), ReadQuality.GOOD)
        val seen = ShelfComparer.rank(
            listOf(at("low", 0, 500), at("right", 600, 112), tag("w", 100, g(100.0)), at("left", 0, 100), tag("v1", 100, PackSize(1.0, SizeUnit.L)), tag("v2", 90, PackSize(1.0, SizeUnit.L))),
            false,
        ).ranked
        assertEquals(listOf("v2", "v1", "w", "left", "right", "low"), seen.map { it.tag.name })
        assertEquals(Dimension.VOLUME, seen[0].unitPrice!!.dimension)
    }
}
