package app.aisle.core.shelf

import app.aisle.core.Dimension
import app.aisle.core.MultiBuy
import app.aisle.core.OcrBox
import app.aisle.core.PackSize
import app.aisle.core.SizeUnit
import app.aisle.core.SizeUnit.COUNT
import app.aisle.core.SizeUnit.FL_OZ
import app.aisle.core.SizeUnit.G
import app.aisle.core.SizeUnit.KG
import app.aisle.core.SizeUnit.L
import app.aisle.core.SizeUnit.ML
import app.aisle.core.SizeUnit.OZ
import app.aisle.core.UnitPrice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfComparerTest {
    private fun tag(
        name: String,
        cents: Long,
        size: PackSize? = null,
        printed: UnitPrice? = null,
        multiBuy: MultiBuy? = null,
        member: Long? = null,
        quality: ReadQuality = ReadQuality.GOOD,
        left: Int = 0,
        top: Int = 0,
    ) = ShelfTag(name, cents, size, printed, multiBuy, OcrBox(left, top, left + 100, top + 50), quality, member)

    private fun size(amount: Number, unit: SizeUnit, packs: Int = 1) = PackSize(amount.toDouble(), unit, packs)
    private fun rank(vararg tags: ShelfTag, member: Boolean = false) = ShelfComparer.rank(tags.toList(), member).ranked
    private fun List<RankedTag>.names() = map { it.tag.name }
    private fun List<RankedTag>.best() = filter { it.isBest }.map { it.tag.name }

    @Test fun `nothing to compare`() {
        assertTrue(ShelfComparer.rank(emptyList(), false).ranked.isEmpty())
    }

    @Test fun `cheapest per 100 g comes first and gets the star`() {
        val ranked = rank(tag("small", 150, size(250, G)), tag("large", 450, size(1, KG)), tag("middle", 275, size(500, G)))
        assertEquals(listOf("large", "middle", "small"), ranked.names())
        assertEquals(listOf("large"), ranked.best())
        assertEquals(45.0, ranked[0].unitPrice!!.cents, 1e-9)
        assertEquals(G, ranked[0].unitPrice!!.unit)
        assertEquals(100.0, ranked[0].unitPrice!!.per, 0.0)
    }

    @Test fun `packs count in full and volume is per 100 ml`() {
        val ranked = rank(tag("cans", 330, size(330, ML, 6)), tag("bottle", 200, size(2, L)))
        assertEquals(listOf("bottle", "cans"), ranked.names())
        assertEquals(listOf(ML, ML), ranked.map { it.unitPrice!!.unit })
        assertEquals(330 / 19.8, ranked[1].unitPrice!!.cents, 1e-9)
    }

    @Test fun `American shelves are compared per ounce`() {
        val ranked = rank(tag("a", 480, size(12, OZ)), tag("b", 800, size(1, SizeUnit.LB)))
        assertEquals(listOf(OZ, OZ), ranked.map { it.unitPrice!!.unit })
        assertEquals(40.0, ranked[0].unitPrice!!.cents, 1e-9)
        assertEquals(1.0, ranked[0].unitPrice!!.per, 0.0)
    }

    @Test fun `mixed shelves are metric unless most tags are not`() {
        assertEquals(G, rank(tag("a", 480, size(12, OZ)), tag("b", 200, size(500, G)))[0].unitPrice!!.unit)
        assertEquals(OZ, rank(tag("a", 480, size(12, OZ)), tag("b", 200, size(500, G)), tag("c", 480, size(10, OZ)))[0].unitPrice!!.unit)
    }

    @Test fun `ounces are fluid when the unit price says so`() {
        val ranked = rank(tag("a", 400, size(16, OZ), UnitPrice(25.0, FL_OZ)), tag("b", 400, size(20, FL_OZ)))
        assertEquals(listOf("b", "a"), ranked.names())
        assertEquals(listOf(Dimension.VOLUME, Dimension.VOLUME), ranked.map { it.unitPrice!!.dimension })
    }

    @Test fun `the printed unit price fills in for a missing size`() {
        val ranked = rank(tag("printed", 300, printed = UnitPrice(4.6, KG, 0.1)), tag("sized", 300, size(500, G)))
        assertEquals(listOf("printed", "sized"), ranked.names())
        assertEquals(4.6, ranked[0].unitPrice!!.cents, 1e-9)
    }

    @Test fun `an offer for several counts at its share`() {
        val ranked = rank(tag("offer", 469, size(100, G), multiBuy = MultiBuy(3, 1000)), tag("plain", 400, size(100, G)))
        assertEquals(listOf("offer", "plain"), ranked.names())
        assertEquals(1000 / 3.0, ranked[0].unitPrice!!.cents, 1e-9)
    }

    @Test fun `an offer dearer than one at a time is ignored`() {
        assertEquals(100.0, rank(tag("a", 100, size(100, G), multiBuy = MultiBuy(2, 300)))[0].unitPrice!!.cents, 1e-9)
    }

    @Test fun `card prices count only with the card`() {
        val tags = arrayOf(tag("card", 265, size(500, G), member = 175), tag("plain", 230, size(500, G)))
        assertEquals(listOf("plain", "card"), rank(*tags).names())
        assertEquals(listOf("card", "plain"), rank(*tags, member = true).names())
        assertEquals(35.0, rank(*tags, member = true)[0].unitPrice!!.cents, 1e-9)
    }

    @Test fun `a lone card price is not ranked without the card`() {
        val tags = arrayOf(tag("card only", 175, size(500, G), member = 175, quality = ReadQuality.DOUBTFUL), tag("plain", 230, size(500, G)))
        val without = rank(*tags)
        assertEquals(listOf("plain", "card only"), without.names())
        assertNull(without[1].unitPrice)
        assertEquals(listOf("card only", "plain"), rank(*tags, member = true).names())
    }

    @Test fun `a doubtful tag is ranked but never gets the star`() {
        val ranked = rank(tag("doubtful", 100, size(500, G), quality = ReadQuality.DOUBTFUL), tag("a", 200, size(500, G)), tag("b", 300, size(500, G)))
        assertEquals(listOf("doubtful", "a", "b"), ranked.names())
        assertEquals(listOf("a"), ranked.best())
    }

    @Test fun `the only certain tag gets the star unless a doubtful one is cheaper`() {
        fun doubtful(cents: Long) = tag("doubtful", cents, size(500, G), quality = ReadQuality.DOUBTFUL)
        val sure = tag("sure", 200, size(500, G))
        assertTrue(rank(doubtful(100), sure).best().isEmpty())
        assertTrue(rank(doubtful(100), sure, doubtful(300)).best().isEmpty())
        assertEquals(listOf("sure"), rank(sure, doubtful(300)).best())
        assertEquals(listOf("sure"), rank(sure, tag("volume", 50, size(500, ML), quality = ReadQuality.DOUBTFUL), doubtful(300)).best())
    }

    @Test fun `one comparable tag gets no star`() {
        assertTrue(rank(tag("only", 200, size(500, G))).best().isEmpty())
        assertTrue(rank(tag("weight", 200, size(500, G)), tag("volume", 100, size(500, ML)), tag("none", 50)).best().isEmpty())
    }

    @Test fun `ties within half a percent share the star`() {
        val ranked = rank(tag("a", 1000, size(500, G)), tag("b", 1004, size(500, G)), tag("c", 1010, size(500, G)))
        assertEquals(listOf("a", "b"), ranked.best())
    }

    @Test fun `the most common kind comes first, then others, then tags without a unit price in shelf order`() {
        val ranked = rank(
            tag("lower left", 100, left = 10, top = 300),
            tag("upper right", 100, left = 500, top = 20),
            tag("upper left", 100, left = 10, top = 30),
            tag("tablets", 100, size(20, COUNT)),
            tag("dear", 900, size(500, G)),
            tag("cheap", 300, size(500, G)),
        )
        assertEquals(listOf("cheap", "dear", "tablets", "upper left", "upper right", "lower left"), ranked.names())
        assertEquals(UnitPrice(5.0, COUNT), ranked[2].unitPrice)
        assertTrue(ranked.takeLast(3).all { it.unitPrice == null && !it.isBest })
    }
}
