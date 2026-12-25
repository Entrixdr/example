package app.aisle.core.receipt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** British receipts as the on-device recognizer read them, checked against what the photos say. */
class ReceiptBritishPhotoTest {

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
    fun `show-through from the back costs lines but puts no wrong price on any`() {
        val (_, score) = read("uk58135")
        assertEquals("${score.notes}", listOf(0, 0, 0), score.run { listOf(wrongPrice, invented, wrongQuantity) })
        assertTrue("$score", score.right >= 13)
    }

    @Test
    fun `losing any line of a photo never puts a price on the wrong name`() {
        for (proof in listOf("uk8106", "uk119908", "uk12346", "uk58135")) {
            val frame = receiptFixture("receipt_$proof")
            for (lost in frame.lines) {
                val score = ParseScore(HELD_OUT.first { it.proof == proof }, ReceiptParser.parse(frame.copy(lines = frame.lines - lost)))
                // Losing a coupon's amount leaves its item out; losing "TOTAL" makes the offers after it lines of their own.
                val wrong = score.notes.filter { it.startsWith("WRONG PRICE") || it.startsWith("INVENTED") && " -" !in it }
                assertEquals("$proof without ${lost.text}", emptyList<String>(), wrong)
            }
        }
    }
}
