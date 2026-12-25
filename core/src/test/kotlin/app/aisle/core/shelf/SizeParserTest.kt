package app.aisle.core.shelf

import app.aisle.core.PackSize
import app.aisle.core.SizeUnit
import app.aisle.core.SizeUnit.COUNT
import app.aisle.core.SizeUnit.FL_OZ
import app.aisle.core.SizeUnit.G
import app.aisle.core.SizeUnit.GAL
import app.aisle.core.SizeUnit.KG
import app.aisle.core.SizeUnit.L
import app.aisle.core.SizeUnit.LB
import app.aisle.core.SizeUnit.ML
import app.aisle.core.SizeUnit.OZ
import app.aisle.core.UnitPrice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SizeParserTest {
    private fun size(text: String, amount: Double, unit: SizeUnit, packs: Int = 1) =
        assertEquals(text, PackSize(amount, unit, packs), SizeParser.parse(text))

    private fun noSize(vararg texts: String) = texts.forEach { assertNull(it, SizeParser.parse(it)) }

    private fun unitPrice(text: String, cents: Double, unit: SizeUnit, per: Double = 1.0) {
        val read = SizeParser.parseUnitPrice(text)
        assertEquals(text, UnitPrice(cents, unit, per), read?.copy(cents = Math.round(read.cents * 1000) / 1000.0))
    }

    private fun noUnitPrice(vararg texts: String) = texts.forEach { assertNull(it, SizeParser.parseUnitPrice(it)) }

    @Test fun `reads plain weights volumes and counts`() {
        size("12 OZ", 12.0, OZ)
        size("1.1 OZ", 1.1, OZ)
        size("10.5OZ", 10.5, OZ)
        size(".85 OZ", 0.85, OZ)
        size("16.9 FL OZ", 16.9, FL_OZ)
        size("0.5 GM", 0.5, G)
        size("500G", 500.0, G)
        size("500\u00A0g", 500.0, G)
        size("500\u202Fg", 500.0, G)
        size("1.5 kg", 1.5, KG)
        size("750 ml", 750.0, ML)
        size("2 L", 2.0, L)
        size("75 cl", 750.0, ML)
        size("1 GAL", 1.0, GAL)
        size("12 CT", 12.0, COUNT)
        size("15 Count", 15.0, COUNT)
    }

    @Test fun `reads shelf tag abbreviations`() {
        size("3 WOZ", 3.0, OZ)
        size("16.9 FZ", 16.9, FL_OZ)
        size("64 FLZ", 64.0, FL_OZ)
        size("12 fl. oz.", 12.0, FL_OZ)
        size("32 FLOZ", 32.0, FL_OZ)
    }

    @Test fun `reads multipacks`() {
        size("6 x 330ml", 330.0, ML, 6)
        size("8 X 65ml", 65.0, ML, 8)
        size("6x67.5g", 67.5, G, 6)
        size("12 PK 12 FL OZ", 12.0, FL_OZ, 12)
        size("4-pack 16 fl oz", 16.0, FL_OZ, 4)
        size("6 PK", 6.0, COUNT)
    }

    @Test fun `reads fractions and mixed units`() {
        size("1-1/2 LB", 1.5, LB)
        size("1 1/2 LB", 1.5, LB)
        size("1/2 GAL", 0.5, GAL)
        size("SAFFRON 1/2 GRAM", 0.5, G)
        size("2 LB 4 OZ", 36.0, OZ)
        size("1 LB. 2 OZ.", 18.0, OZ)
    }

    @Test fun `finds the size inside other text`() {
        size("STRBKS COFFEE SUMATRA 18 OZ", 18.0, OZ)
        size("Tieguanyin Oolong Tea 15 Count", 15.0, COUNT)
        size("12 CT 6/CS", 12.0, COUNT)
        size("0.8 OZ 6/CS", 0.8, OZ)
        size("1 FL OZ 1/CS", 1.0, FL_OZ)
        size("NET WT 12 OZ (340 g)", 12.0, OZ)
        size("16 OZ (1 LB) 454g", 16.0, OZ)
    }

    @Test fun `forgives a zero for the letter O and a comma for a point`() {
        size("12 0Z", 12.0, OZ)
        size("1.1 0z", 1.1, OZ)
        size("O.5 GM", 0.5, G)
        size("1,5 L", 1.5, L)
    }

    @Test fun `a single pack prefix is not part of the amount`() {
        size("1-16 OZ", 16.0, OZ)
        size("3 1-1.2 OZ", 1.2, OZ)
        size("3 1-.7 OZ", 0.7, OZ)
    }

    @Test fun `a case count in front of a size is not guessed at`() {
        noSize("6-16 OZ", "12/12 OZ")
    }

    @Test fun `does not take prices codes or unit prices for a size`() {
        noSize(
            "", "OZ", "94¢ per 100 ml", "46p per 100g", "8,99 € / 1 kg", "€2.50/100g", "$2.50 PER OZ", "10.99 ea",
            "SAVE $7.00", "0-89836-18763", "98% FAT FREE", "4x POINTS", "0 g", "RST GR", "$5 LB",
        )
    }

    @Test fun `reads printed unit prices`() {
        unitPrice("$2.50 UNIT PRICE PER WOZ", 250.0, OZ)
        unitPrice("94¢ per CT", 94.0, COUNT)
        unitPrice("$14.11 per OUNCE", 1411.0, OZ)
        unitPrice("UNIT PRICE 53.7¢ PER OZ", 53.7, OZ)
        unitPrice("91.6c PER OUNCE", 91.6, OZ)
        unitPrice("72.1p per 100 ml", 72.1, ML, 100.0)
        unitPrice("46p per 100g", 46.0, G, 100.0)
        unitPrice("£1.06 per 100 G", 106.0, G, 100.0)
        unitPrice("$5.995 PER OZ", 599.5, OZ)
        unitPrice("9.00 PER OZ", 900.0, OZ)
        unitPrice("8,99 €/kg", 899.0, KG)
        unitPrice("0,45 € / 100 ml", 45.0, ML, 100.0)
        unitPrice("$0.12/fl oz", 12.0, FL_OZ)
        unitPrice("26.98 UNIT PRICE PER GM", 2698.0, G)
    }

    @Test fun `forgives a letter S for the dollar sign`() {
        unitPrice("S9.536 PER 0Z", 953.6, OZ)
    }

    @Test fun `does not guess where the point goes in a unit price`() {
        noUnitPrice("$5992 PER OZ", "S1900 PER 0Z", "143 PER OZ")
    }

    @Test fun `needs both an amount and a unit`() {
        noUnitPrice("", "53.7¢", "UNIT PRICE", "PER OZ", "$24.97 PER", "SAVE $7.00", "$10.99 ea", "per 100g", "12 OZ")
    }

    @Test fun `British sizes`() {
        assertEquals(PackSize(125.0, SizeUnit.G, 4), SizeParser.parse("4 x 125g"))
        assertEquals(PackSize(330.0, SizeUnit.ML, 6), SizeParser.parse("6 x 330ml"))
        assertEquals(PackSize(750.0, SizeUnit.ML), SizeParser.parse("75cl"))
        assertEquals(PackSize(4.0, SizeUnit.COUNT), SizeParser.parse("Soda Farls 4 pack"))
        assertEquals(PackSize(24.0, SizeUnit.COUNT), SizeParser.parse("Wheat Biscuits 24s"))
    }

    @Test fun `pints are British pints`() {
        assertEquals(2272.0, SizeParser.parse("Semi Skimmed Milk 4 Pints")!!.baseAmount, 0.1)
        assertEquals(1136.0, SizeParser.parse("Whole Milk 2pt")!!.baseAmount, 0.1)
        assertEquals(2272.0, SizeParser.parse("Semi Skimmed Milk 4 Pints 2.272L")!!.baseAmount, 0.1)
    }

    @Test fun `a pack with an unreadable count has no size`() {
        assertNull(SizeParser.parse("Light & X 65ml"))
        assertNull(SizeParser.parse("x 65ml"))
    }

    @Test fun `British unit prices`() {
        assertEquals(UnitPrice(46.0, SizeUnit.G, 100.0), SizeParser.parseUnitPrice("46p per 100g"))
        assertEquals(UnitPrice(125.0, SizeUnit.L), SizeParser.parseUnitPrice("£1.25 per litre"))
        assertEquals(UnitPrice(199.0, SizeUnit.KG), SizeParser.parseUnitPrice("£1.99/kg"))
        assertEquals(UnitPrice(72.1, SizeUnit.ML, 100.0), SizeParser.parseUnitPrice("(72.1p/100ml)"))
    }

    @Test fun `three in one is no count`() {
        size("Persil 3 in 1 Capsules 15 Washes", 15.0, COUNT)
        size("Bold 3 in 1 Pods 40 Washes", 40.0, COUNT)
        size("Finish All in 1 Tablets 42 Tablets", 42.0, COUNT)
        size("Peaches in 410g juice", 410.0, G)
        noSize("Finish All in 1 Tablets", "Persil 3 in 1 Capsules")
    }
}
