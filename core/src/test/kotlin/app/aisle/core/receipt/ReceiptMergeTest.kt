package app.aisle.core.receipt

import org.junit.Assert.assertEquals
import org.junit.Test

class ReceiptMergeTest {

    private val persimmons = line("PERSIMMONS EACH FUYU", 445, 5)
    private val blueberries = line("R-BLUEBERRIES REALLY BIG", 499)
    private val plantain = line("PLANTAIN CHIPS", 199)
    private val potato = line("POTATO BAG TEENY TINY 1", 229)
    private val chocolate = line("DARK CHOCOLATE THINS NO", 299)
    private val risotto = line("MUSHROOM RISOTTO", 399)

    private fun part(vararg lines: ReceiptLine, subtotal: Long? = null, tax: Long? = null, total: Long? = null) =
        Receipt(lines.toList(), subtotal, tax, total)

    private fun merged(vararg parts: Receipt) = ReceiptParser.merge(parts.toList()).lines

    @Test
    fun `one photo stays as it is and none gives an empty receipt`() {
        val only = part(risotto, plantain, subtotal = 598, tax = 0, total = 598)
        assertEquals(only, ReceiptParser.merge(listOf(only)))
        assertEquals(part(), ReceiptParser.merge(emptyList()))
    }

    @Test
    fun `lines both photos show are kept once`() {
        assertEquals(
            listOf(risotto, persimmons, plantain, potato, chocolate),
            merged(part(risotto, persimmons, plantain, potato), part(plantain, potato, chocolate)),
        )
    }

    @Test
    fun `the same line read slightly differently is still the same line`() {
        val misread = line("P0TAT0 BAG TEENYTINY 1", 229)
        assertEquals(listOf(risotto, plantain, potato, chocolate), merged(part(risotto, plantain, potato), part(misread, chocolate)))
    }

    @Test
    fun `photos that do not overlap are joined end to end`() {
        assertEquals(listOf(risotto, plantain, potato, chocolate), merged(part(risotto, plantain), part(potato, chocolate)))
    }

    @Test
    fun `equal prices on different names are not an overlap`() {
        val sausage = line("CHICKEN SAUSAGE", 289)
        val strawberries = line("STRAWBERRIES", 289)
        assertEquals(listOf(risotto, sausage, strawberries, potato), merged(part(risotto, sausage), part(strawberries, potato)))
    }

    @Test
    fun `an item bought twice stays twice`() {
        val whole = listOf(persimmons, blueberries, blueberries, plantain, potato)
        assertEquals(whole, merged(part(persimmons, blueberries, blueberries), part(blueberries, blueberries, plantain, potato)))
        assertEquals(whole, merged(part(persimmons, blueberries), part(blueberries, blueberries, plantain, potato)))
        assertEquals(whole, merged(part(persimmons, blueberries, blueberries), part(blueberries, plantain, potato)))
    }

    @Test
    fun `the subtotal decides whether equal neighbours are one line or two`() {
        val top = part(persimmons, blueberries)
        assertEquals(
            listOf(persimmons, blueberries, blueberries, plantain),
            merged(top, part(blueberries, plantain, subtotal = 445 + 499 + 499 + 199)),
        )
        assertEquals(
            listOf(persimmons, blueberries, plantain),
            merged(top, part(blueberries, plantain, subtotal = 445 + 499 + 199)),
        )
    }

    @Test
    fun `a line one photo missed is taken from the other`() {
        assertEquals(
            listOf(risotto, persimmons, plantain, potato, chocolate),
            merged(part(risotto, persimmons, plantain, potato), part(persimmons, potato, chocolate)),
        )
        assertEquals(
            listOf(risotto, persimmons, plantain, potato, chocolate),
            merged(part(risotto, persimmons, potato), part(persimmons, plantain, potato, chocolate)),
        )
    }

    @Test
    fun `a line the photos disagree about is left out unless the subtotal settles it`() {
        val misread = plantain.copy(totalCents = 799)
        val top = part(risotto, persimmons, misread, potato)
        assertEquals(listOf(risotto, persimmons, potato, chocolate), merged(top, part(persimmons, plantain, potato, chocolate)))
        assertEquals(
            listOf(risotto, persimmons, plantain, potato, chocolate),
            merged(top, part(persimmons, plantain, potato, chocolate, subtotal = 399 + 445 + 199 + 229 + 299)),
        )
    }

    @Test
    fun `an item whose discount fell below the edge of the first photo takes its price from the second`() {
        val full = line("RN PROBIOTIC", 3499)
        val reduced = line("RN PROBIOTIC", 1999)
        assertEquals(listOf(risotto, reduced, plantain), merged(part(risotto, full), part(reduced, plantain)))
    }

    @Test
    fun `a quantity seen in only one photo is kept`() {
        val withoutQuantity = persimmons.copy(quantity = 1)
        assertEquals(listOf(risotto, persimmons, plantain), merged(part(risotto, withoutQuantity), part(persimmons, plantain)))
        assertEquals(listOf(risotto, persimmons, plantain), merged(part(risotto, persimmons), part(withoutQuantity, plantain)))
    }

    @Test
    fun `totals come from the last photo that has them`() {
        val receipt = ReceiptParser.merge(
            listOf(
                part(risotto, plantain, subtotal = 111),
                part(plantain, potato, subtotal = 827, tax = 36),
                part(total = 863),
            ),
        )
        assertEquals(part(risotto, plantain, potato, subtotal = 827, tax = 36, total = 863), receipt)
        assertEquals(true, receipt.addsUp)
    }

    @Test
    fun `a real receipt cut into three overlapping photos comes back whole`() {
        val whole = checkNotNull(ReceiptParser.parse(receiptFixture("receipt_56083")))
        val receipt = ReceiptParser.merge(threePhotos("receipt_56083"))
        assertEquals(whole.lines.map { it.name to it.totalCents }, receipt.lines.map { it.name to it.totalCents })
        assertEquals(whole.totalCents, receipt.totalCents)
    }

    @Test
    fun `prices only the whole receipt's sum can vouch for are left out when it is cut up`() {
        val whole = checkNotNull(ReceiptParser.parse(receiptFixture("receipt_121083")))
        val receipt = ReceiptParser.merge(threePhotos("receipt_121083"))
        val stuckToStrayLetters = setOf("Di ced Tomatoes", "Tomatoes on Vineoeio 0.64 lb", "Red Oni ons")
        assertEquals(whole.lines.filter { it.name !in stuckToStrayLetters }, receipt.lines)
        assertEquals(false, receipt.addsUp)
    }

    private fun threePhotos(name: String): List<Receipt> {
        val frame = receiptFixture(name)
        return listOf(0.0 to 0.45, 0.35 to 0.75, 0.6 to 1.0).map { (from, to) ->
            val band = (from * frame.height).toInt()..(to * frame.height).toInt()
            checkNotNull(ReceiptParser.parse(frame.copy(lines = frame.lines.filter { it.box.top in band && it.box.bottom in band })))
        }
    }
}
