package app.aisle.core.receipt

import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

/** Real recognizer output for photographed receipts. Names are asserted as the recognizer read them. */
class ReceiptPhotoTest {

    private fun parse(name: String) = checkNotNull(ReceiptParser.parse(receiptFixture(name)))

    @Test
    fun `Lidl receipt on curled paper with show-through is read completely`() {
        val receipt = parse("receipt_121083")
        assertEquals(
            listOf(
                line("Ground Beef", 649),
                line("Mild Ch1li Be ans", 188, 2),
                line("Di ced Tomatoes", 87),
                line("Tomato Sauce", 48),
                line("Asian Sauces", 349),
                line("Sundried Tomato", 249),
                line("Dill Spears", 275),
                line("Flour Torti l l as", 175),
                line("Beetroot Slices", 219),
                line("Mi xed Vegetables", 255),
                line("Classic Franks", 99),
                line("Kritharaki Pasta", 109),
                line("Gyoza", 519),
                line("Bread Dumplings", 149),
                line("Honey Turkey", 375),
                line("Sharp Cheddar", 149),
                line("Hot Dog Buns", 135),
                line("WW Country Bread", 269),
                line("Romaine Hearts", 399),
                line("Plain Bagels", 189),
                line("Peppers Sweet Bell", 359),
                line("Tomatoes on Vineoeio 0.64 lb", 95),
                line("Red Oni ons", 199),
            ),
            receipt.lines,
        )
        assertEquals(5539L, receipt.subtotalCents)
        assertEquals(0L, receipt.taxCents)
        assertEquals(5539L, receipt.totalCents)
        assertEquals(true, receipt.addsUp)
    }

    @Test
    fun `Trader Joe's receipt loses only the four items whose price the recognizer missed`() {
        val receipt = parse("receipt_56083")
        assertEquals(
            listOf(
                line("HOL ALMOST A KILO OF BEL", 1499),
                line("BLACKBERRIES ORGANIC 6 0", 499),
                line("MILK ORGANIC HALF GALLON", 399),
                line("ENTREE MEATBALL CALZONE", 699),
                line("SQUASH BUTTERNUT EACH", 199),
                line("A-PIE PUMPKIN EACH", 229),
                // CABBAGE HEAD GREEN EACH, MILK LACTOSE FREE HG WHO, YOGURT UNSWEETENED PLAIN and
                // CAULIFLOWER EACH came back with no price or a cut-off one.
                line("ONIONS RED ORG 2 LB", 399),
                line("CARROTS WHOLE ORG 1 LB", 99),
                line("R-SALAD ARUGULA WILD 7 0", 229),
                line("R- LETTUCE GEM LITTLE", 349),
                line("GINT BKD BEANS IN TOMATO", 199),
                line("GINT BKD BEANS IN TOMATO", 199),
                line("LIGHTLY SMOKED MUSSELS I", 249),
                line("SAUSAGE PORK NAT CRATE F", 649),
                line("50% LESS SALT DRY RS PIS", 699),
                line("COFFEE BLAST ICE CREAM", 499),
                line("MUSHROOM RISOTTO", 399),
                line("FRIES SEASONED WAFFLE CU", 379),
                line("BANANA ORG EACH", 232, 8),
                line("PERSIMMONS EACH FUYU", 445, 5),
                line("R-BLUEBERRIES REALLY BIG", 499),
                line("R-BLUEBERRIES REALLY BIG", 499),
                line("PLANTAIN CHIPS", 199),
                line("POTATO BAG TEENY TINY 1", 229),
                line("DARK CHOCOLATE THINS NO", 299),
                line("BURRITOBREAKFAST CHICKE", 898, 2),
            ),
            receipt.lines,
        )
        // Printed 125.68, recognized as 125.66. The missing lines make addsUp false, so it is never shown as checked.
        assertEquals(12566L, receipt.totalCents)
        assertEquals(false, receipt.addsUp)
    }

    @Test
    fun `losing any two neighbouring lines never puts a price on the wrong name`() {
        for (name in listOf("receipt_121083", "receipt_56083")) {
            val frame = receiptFixture(name)
            val right = parse(name).lines.toSet()
            val sorted = frame.lines.sortedBy { it.box.centerY }
            for (gap in 1..2) for (i in 0..sorted.size - gap) {
                val lost = sorted.subList(i, i + gap).map { it.text }
                val damaged = frame.copy(lines = sorted.take(i) + sorted.drop(i + gap))
                if (lost.containsAll(listOf("-1.50", "Lidl Pius Discount"))) {
                    // Nothing on the photo tells of the discount any more. Only the sum does.
                    assertEquals(false, ReceiptParser.parse(damaged)?.addsUp)
                    continue
                }
                assertOnlyKnownLines("$name without $lost", right, damaged)
            }
        }
    }

    @Test
    fun `losing every price in a stretch never puts a price on the wrong name`() {
        for (name in listOf("receipt_121083", "receipt_56083")) {
            val frame = receiptFixture(name)
            val right = parse(name).lines.toSet()
            for (top in 0 until frame.height step 60) {
                val damaged = frame.copy(
                    lines = frame.lines.filterNot { it.box.left > 0.55 * frame.width && it.box.centerY in top..top + 260 },
                )
                assertOnlyKnownLines("$name without prices from $top", right, damaged)
            }
        }
    }

    @Test
    fun `tilting the photo a little does not change what is read`() {
        for (name in listOf("receipt_121083", "receipt_56083")) {
            val frame = receiptFixture(name)
            for (slope in listOf(-0.05, -0.03, -0.015, 0.015, 0.03, 0.05)) {
                assertEquals("$name tilted $slope", parse(name), ReceiptParser.parse(tilt(frame, slope)))
            }
        }
    }

    /** A damaged photo may lose lines, a quantity or a weight, but what it reports as a price must be the real one. */
    private fun assertOnlyKnownLines(what: String, right: Set<ReceiptLine>, damaged: OcrFrame) {
        val known = right.map { it.name.removeSuffix(" 0.64 lb") to it.totalCents }.toSet()
        for (line in ReceiptParser.parse(damaged)?.lines.orEmpty()) {
            assertTrue("$what gave $line", line.name.removeSuffix(" 0.64 lb") to line.totalCents in known)
        }
    }

    private fun tilt(frame: OcrFrame, slope: Double): OcrFrame {
        fun move(b: OcrBox) = (slope * b.centerX).roundToInt().let { b.copy(top = b.top + it, bottom = b.bottom + it) }
        return frame.copy(lines = frame.lines.map { l ->
            val words = l.words.map { it.copy(box = move(it.box)) }
            l.copy(words = words, box = words.map { it.box }.reduce(::union))
        })
    }
}
