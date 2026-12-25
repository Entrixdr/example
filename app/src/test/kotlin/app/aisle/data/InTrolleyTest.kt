package app.aisle.data

import app.aisle.core.MultiBuy
import org.junit.Assert.assertEquals
import org.junit.Test

class InTrolleyTest {
    private val offer = MultiBuy(3, 400)
    private var id = 0L

    private fun line(quantity: Int, price: Long?, offer: MultiBuy? = null, lastTime: Boolean = false, isPicked: Boolean = true, name: String = "Soup") =
        ListItem(
            id = ++id, name = name, key = keyOf(name), quantity = quantity, priceCents = price, multiBuy = offer, priceIsRemembered = lastTime,
            pickedAtMillis = if (isPicked) id else null, addedAtMillis = id, barcode = null, tripId = 1,
        )

    private fun counted(vararg lines: ListItem) = lines.toList().asTheTillCounts().map { Triple(it.quantity, it.priceCents, it.multiBuy) }

    @Test
    fun `packs on several lines share the offer of one of them`() {
        assertEquals(listOf(Triple(3, 150L, offer)), counted(line(1, 150, offer), line(2, 150)))
        assertEquals(listOf(Triple(3, 150L, offer)), counted(line(2, 150), line(1, 150, offer)))
        assertEquals(listOf(Triple(3, 150L, offer)), counted(line(2, null, offer), line(1, 150)))
    }

    @Test
    fun `today's price goes before last time's when they share an offer`() {
        val lines = listOf(line(1, 140, offer, lastTime = true), line(2, 150))
        assertEquals(listOf(Triple(3, 150L, offer)), counted(*lines.toTypedArray()))
        assertEquals(listOf(lines[1].id to false), lines.asTheTillCounts().map { it.id to it.priceIsRemembered })
    }

    @Test
    fun `what may be another thing, or is not picked yet, stays apart`() {
        fun staysApart(a: ListItem, b: ListItem) = assertEquals(2, listOf(a, b).asTheTillCounts().size)
        staysApart(line(1, 150, offer), line(1, 160))
        staysApart(line(1, 150, offer), line(1, 150, MultiBuy(2, 250)))
        staysApart(line(1, 150, offer), line(1, 150, name = "Bread"))
        staysApart(line(1, 150, offer), line(1, 150, isPicked = false))
        staysApart(line(1, 150, offer), line(1, null))
        staysApart(line(1, 275, lastTime = true), line(1, 210))
    }
}
