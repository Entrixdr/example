package app.aisle.core.receipt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Receipts with known prices and every usual kind of money off. A difference called certain has to be a real one. */
class MadeUpReceiptsTest {
    private val names = listOf(
        "Mature Cheddar", "Wholemeal Bread", "Kerry Butter", "Ham Shavings", "Viscount Biscuits", "Offcuts Bacon", "Basket Of Plums", "Orange Juice", "Tomato Soup",
        "Basmati Rice", "Free Range Eggs", "Washing Powder", "Total Greek Yogurt", "Red Onions", "Gift Voucher",
    )
    private val onOne = listOf("Price cut", "Reduced", "50P OFF", "20% OFF", "15% off coupon", "CLUBCARD PRICE", "HALF PRICE")
    private val onSeveral = listOf(
        "BUY ONE GET ONE FREE", "3 FOR 2", "MULTISAVE", "MEAL DEAL", "2ND HALF PRICE", "REFUND", "DEPOSIT RETURN", "DEPOSIT REFUND",
        "£1 OFF YOUR SHOP", "VOUCHER £2 OFF £20", "STAFF DISCOUNT", "BASKET DISCOUNT", "TOTAL SAVINGS", "SPEND £20 SAVE £1", "10% OFF SHOP",
    )

    private fun money(cents: Long) = (if (cents < 0) "-" else "") + "%d.%02d".format(kotlin.math.abs(cents) / 100, kotlin.math.abs(cents) % 100)

    @Test
    fun `no made-up receipt claims a difference that is none`() {
        var real = 0
        var found = 0
        for (seed in 1..400) {
            val random = Random(seed)
            val sketch = ReceiptSketch()
            val shelf = mutableListOf<CartEntry>()
            val truth = mutableMapOf<String, Long>()
            var total = 0L
            fun print(name: String, cents: Long) {
                sketch.item(name, money(cents))
                total += cents
            }
            for ((i, name) in names.shuffled(random).take(random.nextInt(3, 9)).withIndex()) {
                val charged = random.nextLong(60, 800)
                var said = charged
                if (random.nextInt(6) == 0) said = charged * random.nextLong(70, 130) / 100
                print(name, charged)
                val off = if (random.nextInt(5) == 0) charged / 4 else 0
                if (off > 0) print(onOne.random(random), -off)
                shelf += CartEntry(i.toLong(), name, 1, said)
                truth[name] = charged - off - said
            }
            if (random.nextInt(2) == 0 && total > 300) print(onSeveral.random(random), -random.nextLong(20, 200))
            val receipt = checkNotNull(sketch.item("TOTAL", money(total)).parse()) { "seed $seed" }
            val certain = ReceiptMatcher.match(shelf, receipt).differences.filter { it.certain }
            for (d in certain) assertEquals("seed $seed, ${d.entry.name}: ${receipt.lines}", truth[d.entry.name], d.differenceCents)
            real += truth.values.count { it != 0L }
            found += certain.size
        }
        assertTrue("only $found of $real real differences are certain", found * 10 >= real * 8)
    }
}
