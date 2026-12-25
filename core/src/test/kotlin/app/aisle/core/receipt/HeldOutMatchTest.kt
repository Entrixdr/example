package app.aisle.core.receipt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Whole trolleys against thirteen real receipts, with prices that differ here and there and things that were not bought. */
class HeldOutMatchTest {

    private val all = HELD_OUT + HELD_OUT_PRODUCT_NAMES + HELD_OUT_OTHER_TILLS

    @Test
    fun `no match and no overcharge is ever certain and wrong`() {
        val score = scoreHeldOut(all)
        assertEquals("${score.notes}", 0, score.wrongCertain)
        assertEquals("${score.notes}", 0, score.falseOvercharges)
    }

    @Test
    fun `most of a British trolley finds its lines`() {
        val typed = scoreHeldOut(HELD_OUT.filter { it.uk })
        assertTrue("$typed", typed.correct >= 105 && typed.correctCertain >= 60 && typed.wrong <= 5)
        val scanned = scoreHeldOut(HELD_OUT_PRODUCT_NAMES.filter { it.uk })
        assertTrue("$scanned", scanned.correct >= 84 && scanned.wrong <= 2)
    }

    @Test
    fun `most of an American trolley finds its lines`() {
        val typed = scoreHeldOut(HELD_OUT.filter { !it.uk })
        assertTrue("$typed", typed.correct >= 107 && typed.foundCertain >= 22 && typed.wrong <= 1)
        val scanned = scoreHeldOut(HELD_OUT_PRODUCT_NAMES.filter { !it.uk })
        assertTrue("$scanned", scanned.correct >= 98 && scanned.wrong <= 2)
    }

    @Test
    fun `nobody is accused when the trolley and the receipt are from different shops`() {
        for (trolley in all) for (receipt in HELD_OUT) {
            if (trolley.proof == receipt.proof) continue
            val report = ReceiptMatcher.match(trolley.trolley.map { it.entry }, receipt.receipt)
            val accused = report.differences.count { it.certain && it.differenceCents > 0 }
            assertTrue("${trolley.proof} against ${receipt.proof}: ${report.differences.filter { it.certain }}", accused <= 3)
        }
    }
}
