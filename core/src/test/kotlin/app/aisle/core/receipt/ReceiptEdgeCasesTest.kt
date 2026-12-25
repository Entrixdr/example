package app.aisle.core.receipt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.management.ManagementFactory

class ReceiptEdgeCasesTest {

    // Photos of one receipt

    private val whole = HELD_OUT.first { it.proof == "uk8106" }.receipt

    /** Lines [from] until [to] as one photo would give them. Totals only when it reaches the end. */
    private fun part(from: Int, to: Int) =
        if (to < whole.lines.size) Receipt(whole.lines.subList(from, to), null, null, null)
        else whole.copy(lines = whole.lines.drop(from))

    @Test
    fun `every cut of a real receipt into overlapping photos comes back whole`() {
        val size = whole.lines.size
        for (cut in 4..size - 2) for (overlap in 1..3) {
            assertEquals("cut at $cut, overlap $overlap", whole, ReceiptParser.merge(listOf(part(0, cut), part(cut - overlap, size))))
        }
    }

    @Test
    fun `identical items on both sides of the seam are all kept when the total says so`() {
        val wipes = line("WIPES", 100)
        val receipt = Receipt(listOf(line("ONIONS", 60), wipes, wipes, wipes, line("BAGS", 124)), null, null, 484)
        val upper = Receipt(receipt.lines.take(3), null, null, null)
        assertEquals(receipt, ReceiptParser.merge(listOf(upper, receipt.copy(lines = receipt.lines.drop(1)))))
        assertEquals(receipt, ReceiptParser.merge(listOf(upper, receipt.copy(lines = receipt.lines.drop(2)))))
        assertEquals(receipt, ReceiptParser.merge(listOf(upper, receipt.copy(lines = receipt.lines.drop(3)))))
    }

    @Test
    fun `photos taken out of order are put in order`() {
        val size = whole.lines.size
        val photos = listOf(part(0, 16), part(13, 28), part(25, size))
        for (order in listOf(listOf(1, 0, 2), listOf(2, 1, 0), listOf(2, 0, 1), listOf(0, 2, 1), listOf(1, 2, 0))) {
            assertEquals("$order", whole, ReceiptParser.merge(order.map { photos[it] }))
        }
        val apart = listOf(part(20, size), part(0, 20))
        assertEquals("the photo with the total is the last one", whole, ReceiptParser.merge(apart))
    }

    @Test
    fun `the same photo twice counts once`() {
        val size = whole.lines.size
        assertEquals(whole, ReceiptParser.merge(listOf(whole, whole)))
        assertEquals(whole, ReceiptParser.merge(listOf(part(0, 22), part(0, 22), part(20, size))))
        assertEquals(whole, ReceiptParser.merge(listOf(part(0, 22), part(20, size), part(0, 22))))
        assertEquals("a close-up of the middle", whole, ReceiptParser.merge(listOf(whole, part(10, 18))))
    }

    // Print

    private fun sketch(name: String, price: String) = ReceiptSketch().item(name, price)

    @Test
    fun `decimal commas are read like points`() {
        val receipt = sketch("PASTA 500G", "3,49 A").item("OLIVES", "1,20 A").item("TOTAL", "4,69").parse()
        assertEquals(Receipt(listOf(line("PASTA 500G", 349), line("OLIVES", 120)), null, null, 469), receipt)
    }

    @Test
    fun `an amount without decimals is not a price`() {
        val receipt = checkNotNull(sketch("BREAD", "1.85").item("MILK", "145").item("EGGS", "£3").item("BUTTER", "2.10").item("TOTAL", "8.40").parse())
        assertEquals(listOf(line("BREAD", 185), line("BUTTER", 210)), receipt.lines)
        assertEquals(840L, receipt.totalCents)
        assertEquals(false, receipt.addsUp)
    }

    @Test
    fun `a refund larger than the shopping gives a negative total`() {
        val receipt = checkNotNull(sketch("REFUND KETTLE", "-25.00").item("BREAD", "1.85").item("MILK", "1.45").item("TOTAL", "-21.70").parse())
        assertEquals(-2170L, receipt.totalCents)
        assertTrue("$receipt", receipt.lines.none { it.totalCents == 2500L })
        assertTrue("$receipt", receipt.addsUp == true || receipt.lines.none { it.name.contains("KETTLE") })
    }

    @Test
    fun `unit price and amount columns are told apart`() {
        val receipt = ReceiptSketch()
        for ((name, unit, amount) in listOf(
            Triple("BREAD", "1.85", "1.85"), Triple("2 PEPSI MAX", "2.00", "4.00"), Triple("EGGS", "2.60", "2.60"), Triple("3 WIPES", "1.00", "3.00"),
        )) receipt.row(2 to name, 24 to unit, 34 to amount)
        receipt.row(2 to "TOTAL", 34 to "11.45")
        assertEquals(
            Receipt(listOf(line("BREAD", 185), line("PEPSI MAX", 400, 2), line("EGGS", 260), line("WIPES", 300, 3)), null, null, 1145),
            receipt.parse(),
        )
    }

    @Test
    fun `nothing that is not a receipt becomes one`() {
        assertNull(ReceiptSketch().parse())
        assertNull(ReceiptSketch().row(4 to "Opening hours").row(4 to "Mon - Sat 8.00 - 22.00").row(4 to "Sun 13.00 - 18.00").parse())
        assertNull(sketch("BREAD", "1.85").parse())
    }

    // Size

    @Test
    fun `a receipt of 150 lines is read and matched at once`() {
        val names = HELD_OUT.flatMap { it.lines }.distinctBy { it.name }.take(150)
        assertEquals(150, names.size)
        val sketch = ReceiptSketch(slope = 0.03)
        for (l in names) sketch.item(l.name, "${l.totalCents / 100}.${(l.totalCents % 100).toString().padStart(2, '0')}")
        val frame = sketch.frame()
        val cart = HELD_OUT.flatMap { it.trolley }.take(150).mapIndexed { i, e -> e.entry.copy(id = i + 1L) }
        val receipt = checkNotNull(ReceiptParser.parse(frame))
        assertTrue("${receipt.lines.size}", receipt.lines.size >= 145)
        repeat(5) { ReceiptMatcher.match(cart, checkNotNull(ReceiptParser.parse(frame))) }
        val times = List(9) { cpuNanos { ReceiptMatcher.match(cart, checkNotNull(ReceiptParser.parse(frame))) } / 1e6 }.sorted()
        println("SCA 150 lines: $times")
        assertTrue("$times", times[0] < 200)

        val photos = names.chunked(50).mapIndexed { i, chunk -> Receipt((if (i > 0) names.subList(i * 50 - 5, i * 50) else emptyList()) + chunk, null, null, null) }
        repeat(3) { ReceiptParser.merge(photos) }
        val merging = List(5) { cpuNanos { assertEquals(150, ReceiptParser.merge(photos).lines.size) } / 1e6 }.sorted()
        println("SCA merge: $merging")
        assertTrue("$merging", merging[0] < 500)
    }

    /** Time this thread was really running, so a busy build machine does not decide the outcome. */
    private fun cpuNanos(work: () -> Unit): Long {
        val clock = ManagementFactory.getThreadMXBean()
        val start = clock.currentThreadCpuTime
        work()
        return clock.currentThreadCpuTime - start
    }

    // Trolley

    @Test
    fun `an empty trolley accuses no one`() {
        val report = ReceiptMatcher.match(emptyList(), whole)
        assertEquals(ReceiptReport(emptyList(), emptyList(), emptyList(), whole.lines), report)
    }

    @Test
    fun `the same thing added twice takes one line each and no more`() {
        val cart = listOf(CartEntry(1, "wipes", 1, 100), CartEntry(2, "wipes", 1, 100))
        val two = Receipt(listOf(line("WIPES", 100), line("ONIONS", 60), line("WIPES", 100)), null, null, 260)
        val report = ReceiptMatcher.match(cart, two)
        assertEquals(setOf(1L, 2L), report.matches.map { it.entry.id }.toSet())
        assertEquals(emptyList<PriceDifference>(), report.differences)
        assertEquals(listOf(line("ONIONS", 60)), report.notInCart)

        val together = ReceiptMatcher.match(cart, Receipt(listOf(line("WIPES", 200, 2), line("ONIONS", 60)), null, null, 260))
        assertTrue("$together", together.differences.none { it.certain })
        val once = ReceiptMatcher.match(cart, Receipt(listOf(line("WIPES", 100), line("ONIONS", 60)), null, null, 160))
        assertEquals(1, once.matches.size)
        assertEquals(1, once.notOnReceipt.size)
    }
}
