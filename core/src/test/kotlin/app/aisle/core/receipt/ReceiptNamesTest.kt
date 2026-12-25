package app.aisle.core.receipt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Matching measured on six real receipts, by name alone. */
class ReceiptNamesTest {

    private val receipts = mapOf(
        "Trader Joe's 56083" to TRADER_JOES_56083,
        "Lidl 121083" to LIDL_121083,
        "Trader Joe's 63621" to TRADER_JOES_63621,
        "Costco 116886" to COSTCO_116886,
        "Costco 84025" to COSTCO_84025,
        "Aldi 63749" to ALDI_63749,
    )

    private fun total(names: (NamePair) -> String?): NameScore {
        val scores = receipts.values.map { scoreNames(it, names) }
        return NameScore(
            scores.sumOf { it.right }, scores.flatMap { it.wrong }, scores.flatMap { it.missed },
            scores.sumOf { it.certain }, scores.flatMap { it.certainAndWrong },
        )
    }

    @Test
    fun `no cart name is matched to another item's line`() {
        for ((store, receipt) in receipts) for (names in listOf(NamePair::product, NamePair::typed)) {
            assertEquals(store, emptyList<String>(), scoreNames(receipt, names).wrong)
        }
    }

    @Test
    fun `most names find their line`() {
        val products = total { it.product }
        assertTrue("$products", products.right >= 88 && products.missed.size <= 23)
        val typed = total { it.typed }
        assertTrue("$typed", typed.right >= 103 && typed.missed.size <= 21)
    }

    @Test
    fun `a cart from one store is never certain of a different product at another`() {
        val sameFood = listOf("red onion", "giant", "baked beans", "risotto", "burrito", "banana", "organic milk", "romaine",
            "green grapes", "avocado", "chicken sausage", "organic mini bella", "strawberr", "raspberr")
        for ((store, cart) in receipts) for ((other, receipt) in receipts) {
            if (store == other) continue
            for (names in listOf(NamePair::product, NamePair::typed)) {
                val wrong = falseMatches(cart, receipt, names).filter { m ->
                    m.certain && sameFood.none { m.entry.name.lowercase().contains(it) }
                }
                assertEquals("$store against $other", emptyList<ReceiptMatch>(), wrong)
            }
        }
    }

    @Test
    fun `a real receipt accuses only the item that rang up too high`() {
        val receipt = checkNotNull(ReceiptParser.parse(receiptFixture("receipt_121083")))
        val expected = LIDL_121083.filter { it.typed != null }.mapIndexed { i, pair ->
            when (pair.typed) {
                "chili beans" -> CartEntry(i.toLong(), "chili beans", 2, 94)
                "ground beef" -> CartEntry(i.toLong(), "ground beef", 1, 599)
                "tomatoes" -> CartEntry(i.toLong(), "tomatoes", 1, 149)
                else -> CartEntry(i.toLong(), pair.typed!!, 1, pair.cents)
            }
        }
        val report = ReceiptMatcher.match(expected, receipt)
        assertEquals(listOf("ground beef" to 50L), report.differences.map { it.entry.name to it.differenceCents })
        assertTrue(report.differences.single().certain)
    }
}
