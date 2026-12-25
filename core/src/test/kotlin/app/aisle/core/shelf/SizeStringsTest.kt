package app.aisle.core.shelf

import app.aisle.core.Dimension
import app.aisle.core.PackSize
import app.aisle.core.SizeUnit
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Size wordings collected from tags, packs and receipts, each with the amount a person would understand. */
class SizeStringsTest {
    private val oz = SizeUnit.OZ.toBase
    private val flOz = SizeUnit.FL_OZ.toBase
    private val lb = SizeUnit.LB.toBase
    private val pint = 568.26125

    private fun g(amount: Double) = Dimension.WEIGHT to amount
    private fun ml(amount: Double) = Dimension.VOLUME to amount
    private fun count(amount: Int) = Dimension.COUNT to amount.toDouble()

    private val expected: List<Pair<String, Pair<Dimension, Double>?>> = listOf(
        // Metric, as British tags print it
        "500G" to g(500.0),
        "500 g" to g(500.0),
        "1kg" to g(1000.0),
        "1.5KG" to g(1500.0),
        "2.5 Kg" to g(2500.0),
        "330ml" to ml(330.0),
        "75cl" to ml(750.0),
        "70CL" to ml(700.0),
        "1L" to ml(1000.0),
        "1l" to ml(1000.0),
        "2 Ltr" to ml(2000.0),
        "1.5 litre" to ml(1500.0),
        "2 LITRES" to ml(2000.0),
        "2LT" to ml(2000.0),
        "1.136L" to ml(1136.0),
        "4 pints" to ml(4 * pint),
        "2 PINT" to ml(2 * pint),
        "4 PINT / 2.272L" to ml(2272.0),
        // Letters the recognizer swaps for digits, and digits for letters
        "5OOg" to g(500.0),
        "50Og" to g(500.0),
        "l50g" to g(150.0),
        "33Oml" to ml(330.0),
        "1OO ML" to ml(100.0),
        "I L" to null,
        "11" to null,
        // Decimal commas
        "0,5 L" to ml(500.0),
        "1,5l" to ml(1500.0),
        "67,5g" to g(67.5),
        "1,000g" to g(1000.0),
        // Multipacks
        "6 x 330ml" to ml(1980.0),
        "6x330ml" to ml(1980.0),
        "8 X 65ml" to ml(520.0),
        "4 x 125g" to g(500.0),
        "6x67.5g" to g(405.0),
        "4×125g" to g(500.0),
        "24 x 33cl" to ml(7920.0),
        "12 PK 12 FL OZ" to ml(144 * flOz),
        "12PK 12OZ CANS" to g(144 * oz),
        "2 x 6 x 25g" to g(300.0),
        "6 PACK 330ML" to ml(1980.0),
        "330ml 6 pack" to ml(1980.0),
        "330ml x 6" to ml(1980.0),
        "125g x 4" to g(500.0),
        // The weight of one, or of all? Beans say the first, crisps the second. Only the number of pieces is sure.
        "4pk 415g" to count(4),
        "6 pack 150g" to count(6),
        "Crisps 150g 6 pack" to count(6),
        // Counts
        "4 pack" to count(4),
        "24s" to count(24),
        "12 CT" to count(12),
        "80 Tea Bags" to count(80),
        "9 Rolls" to count(9),
        "6 eggs" to count(6),
        // Ounces, pounds, fractions
        "12 OZ" to g(12 * oz),
        "10.5OZ" to g(10.5 * oz),
        ".85 OZ" to g(0.85 * oz),
        "16.9 FL OZ" to ml(16.9 * flOz),
        "32 FZ" to ml(32 * flOz),
        "2.8 WOZ" to g(2.8 * oz),
        "1-1/2 LB" to g(1.5 * lb),
        "1 1/2 lb" to g(1.5 * lb),
        "½ lb" to g(0.5 * lb),
        "1½ LB" to g(1.5 * lb),
        "2 LB 4 OZ" to g(36 * oz),
        "0.5 GM" to g(0.5),
        // Lost their point or ran into the number before
        "081 OZ" to null,
        "8112.0 OZ" to null,
        "1124 OZ" to null,
        // Never a size
        "0g sugar" to null,
        "35% off" to null,
        "£4.30" to null,
        "0-89836-19086" to null,
        "per 100g" to null,
        "07-15-26" to null,
        "" to null,
        "0 ml" to null,
        "50% LESS SODIUM" to null,
    )

    private fun matches(got: PackSize?, want: Pair<Dimension, Double>?): Boolean =
        if (got == null || want == null) got == null && want == null
        else got.dimension == want.first && abs(got.baseAmount - want.second) <= want.second * 0.0005

    @Test
    fun `every wording gives the amount a person would understand`() {
        val wrong = expected.filter { (text, want) -> !matches(SizeParser.parse(text), want) }
            .map { (text, want) -> "'$text' gave ${SizeParser.parse(text)}, expected $want" }
        assertTrue(wrong.joinToString("\n", prefix = "${wrong.size} of ${expected.size} wrong\n"), wrong.isEmpty())
    }
}
