package app.aisle.core.receipt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Real receipts, most of them British, as the on-device recognizer read them, checked against what the photos say. */
class ReceiptDevicePhotoTest {

    private fun read(proof: String): Pair<Receipt, ParseScore> {
        val receipt = checkNotNull(ReceiptParser.parse(receiptFixture("receipt_$proof")))
        return receipt to ParseScore(HELD_OUT.first { it.proof == proof }, receipt)
    }

    @Test
    fun `forty items and three offers after the total are read completely`() {
        val (receipt, score) = read("uk8106")
        assertEquals("${score.notes}", listOf(40, 0, 0, 0), score.run { listOf(right, wrongPrice, invented, wrongQuantity) })
        assertEquals("total before offers and what was left to pay", listOf(10187L, 9909L), listOf(receipt.subtotalCents, receipt.totalCents))
        assertEquals(true, receipt.addsUp)
    }

    @Test
    fun `coupons printed under an item come off that item`() {
        val (receipt, score) = read("uk119908")
        assertEquals("${score.notes}", listOf(22, 0, 0, 0), score.run { listOf(right, wrongPrice, invented, wrongQuantity) })
        assertEquals("the total is not in the photo", null, receipt.addsUp)
    }

    @Test
    fun `a balance with the number of items in front is the total`() {
        val (receipt, score) = read("uk12346")
        assertEquals("${score.notes}", listOf(7, 0, 0, 0), score.run { listOf(right, wrongPrice, invented, wrongQuantity) })
        assertEquals(978L, receipt.totalCents)
        assertEquals(true, receipt.addsUp)
    }

    @Test
    fun `a price whose pound sign was read as a 2 is left out, neither kept nor corrected`() {
        val (receipt, score) = read("uk115161")
        assertEquals("${score.notes}", listOf(0, 0, 0), score.run { listOf(wrongPrice, invented, wrongQuantity) })
        assertTrue("£6.50 beside 26.50", receipt.lines.none { "TORRONTES" in it.name })
        assertTrue("$score", score.right >= 20)
        assertEquals("total before savings and balance due", listOf(4545L, 4395L), listOf(receipt.subtotalCents, receipt.totalCents))
    }

    @Test
    fun `prices that slid against their names at a fold are left out, not moved to a neighbour`() {
        val (_, score) = read("uk108099")
        assertEquals("${score.notes}", listOf(0, 0, 0), score.run { listOf(wrongPrice, invented, wrongQuantity) })
        assertTrue("$score", score.right >= 12)
    }

    @Test
    fun `show-through from the back costs lines but puts no wrong price on any`() {
        val (_, score) = read("uk58135")
        assertEquals("${score.notes}", listOf(0, 0, 0), score.run { listOf(wrongPrice, invented, wrongQuantity) })
        assertTrue("$score", score.right >= 13)
    }

    @Test
    fun `a meal deal taken off after the balance leaves every item at its own price`() {
        val (receipt, score) = read("uk108097")
        assertEquals("${score.notes}", listOf(9, 0, 0, 0), score.run { listOf(right, wrongPrice, invented, wrongQuantity) })
        assertEquals(listOf(2050L, 1725L), listOf(receipt.subtotalCents, receipt.totalCents))
        assertEquals(true, receipt.addsUp)
    }

    @Test
    fun `American receipts with codes, coupons and tax are read completely`() {
        for ((proof, lines) in listOf("84025" to 18, "63749" to 14)) {
            val (receipt, score) = read(proof)
            assertEquals("${score.notes}", listOf(lines, 0, 0, 0), score.run { listOf(right, wrongPrice, invented, wrongQuantity) })
            assertTrue("${score.notes}", score.totalsRight)
            assertEquals(true, receipt.addsUp)
        }
    }

    @Test
    fun `losing any line of a photo never puts a price on the wrong name`() {
        for (proof in listOf("uk8106", "uk119908", "uk12346", "uk58135", "uk115161", "uk108097", "84025", "63749")) {
            val frame = receiptFixture("receipt_$proof")
            for (lost in frame.lines) {
                val score = ParseScore(HELD_OUT.first { it.proof == proof }, ReceiptParser.parse(frame.copy(lines = frame.lines - lost)))
                // Losing a coupon's amount leaves its item out; losing "TOTAL" makes the offers after it lines of their own.
                val wrong = score.notes.filter { it.startsWith("WRONG PRICE") || it.startsWith("INVENTED") && " -" !in it }
                assertEquals("$proof without ${lost.text}", emptyList<String>(), wrong)
            }
        }
    }

    @Test
    fun `from photo to verdict, every overcharge called certain is a real one`() {
        var certain = 0
        var real = 0
        for (truth in HELD_OUT) {
            if (javaClass.getResource("/ocr/receipts/receipt_${truth.proof}.json") == null) continue
            for (trolley in (HELD_OUT + HELD_OUT_PRODUCT_NAMES).filter { it.proof == truth.proof }.map { it.trolley }) {
                val report = ReceiptMatcher.match(trolley.map { it.entry }, read(truth.proof).first)
                real += trolley.count { (it.difference ?: 0) > 0 }
                for (d in report.differences.filter { it.certain && it.differenceCents > 0 }) {
                    assertEquals("${truth.proof} $d", trolley.single { it.entry.id == d.entry.id }.difference, d.differenceCents)
                    certain++
                }
            }
        }
        assertTrue("$certain of $real", certain >= 14)
    }
}
