package app.aisle.ui.receipt

import app.aisle.core.MultiBuy
import app.aisle.core.receipt.Receipt
import app.aisle.core.receipt.ReceiptLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiptCheckTest {
    private fun line(name: String, cents: Long, quantity: Int = 1) = ReceiptLine(name, quantity, cents)

    private fun receipt(vararg lines: ReceiptLine, total: Long? = lines.sumOf { it.totalCents }) = Receipt(lines.toList(), null, null, total)

    private fun item(name: String, cents: Long?, quantity: Int = 1, offer: MultiBuy? = null, lastTime: Boolean = false, inTrolley: Boolean = true) =
        Expected(name.hashCode().toLong(), name, quantity, cents, offer, lastTime, inTrolley)

    private fun id(name: String) = name.hashCode().toLong()

    @Test fun `a certain overcharge is one, with the line to correct`() {
        val check = checkReceipt(
            receipt(line("Whole Milk", 145), line("Cheddar Cheese", 250), line("Bananas", 100)),
            listOf(item("Whole milk", 145), item("Cheddar cheese", 200), item("Bananas", 120)),
        )
        val over = check.overcharged.single()
        assertEquals(listOf("Cheddar cheese", 250L, 200L, 50L, 1), listOf(over.name, over.chargedCents, over.expectedCents, over.differenceCents, over.lineIndex))
        assertEquals("Bananas", check.undercharged.single().name)
        assertEquals(50L to 20L, check.overchargedCents to check.underchargedCents)
        assertTrue(check.worthChecking.isEmpty())
        assertEquals(1, check.pricesMatched)
        assertEquals(495L to 465L, check.totalCents to check.trolleyCents)
        assertNull(check.mismatch)
    }

    @Test fun `a price from last time is never called an overcharge`() {
        val check = checkReceipt(receipt(line("Cheddar Cheese", 250), line("Bananas", 100)), listOf(item("Cheddar cheese", 200, lastTime = true), item("Bananas", 100)))
        assertTrue(check.overcharged.isEmpty())
        assertTrue(check.worthChecking.single().isFromLastTime)
    }

    @Test fun `an offer read today is no price from last time, except for what is left over at that price`() {
        val offer = MultiBuy(3, 400)
        val three = checkReceipt(receipt(line("Tomato Soup", 450, 3), line("Bananas", 100)), listOf(item("Tomato soup", 150, 3, offer, lastTime = true), item("Bananas", 100)))
        assertEquals(50L, three.overchargedCents)
        val four = checkReceipt(receipt(line("Tomato Soup", 600, 4), line("Bananas", 100)), listOf(item("Tomato soup", 150, 4, offer, lastTime = true), item("Bananas", 100)))
        assertTrue(four.overcharged.isEmpty())
        assertTrue(four.worthChecking.single().isFromLastTime)
    }

    @Test fun `an offer that could explain the difference keeps it from being an overcharge`() {
        val trolley = listOf(item("Cheddar cheese", 200), item("Bananas", 100))
        val explained = checkReceipt(receipt(line("Cheddar Cheese", 250), line("Bananas", 100), line("Meal Deal", -100)), trolley)
        assertTrue(explained.overcharged.isEmpty())
        assertEquals("Cheddar cheese", explained.worthChecking.single().name)
        val tooSmall = checkReceipt(receipt(line("Cheddar Cheese", 250), line("Bananas", 100), line("Meal Deal", -20)), trolley)
        assertEquals("Cheddar cheese", tooSmall.overcharged.single().name)
    }

    @Test fun `when the lines do not add up nothing is certain and it says so`() {
        val check = checkReceipt(receipt(line("Cheddar Cheese", 250), line("Bananas", 100), total = 500), listOf(item("Cheddar cheese", 200), item("Bananas", 100)))
        assertEquals(Mismatch(350, 500), check.mismatch)
        assertTrue(check.overcharged.isEmpty())
        assertEquals("Cheddar cheese", check.worthChecking.single().name)
    }

    @Test fun `what is missing on either side is listed, and offers are not things`() {
        val check = checkReceipt(
            receipt(line("Whole Milk", 145), line("Dishwasher Tablets", 600), line("Porridge Oats", 145), line("Meal Deal", -100)),
            listOf(item("Whole milk", 145), item("Bread", 120), item("Porridge oats", 145, inTrolley = false), item("Eggs", 200, inTrolley = false)),
        )
        assertEquals(listOf("Bread"), check.notOnReceipt)
        assertEquals(listOf("Dishwasher Tablets"), check.notOnList.map { it.name })
        assertEquals(listOf("Porridge Oats"), check.notTicked.map { it.name })
        assertEquals(2, check.stillOnList)
        assertEquals(4, check.lines.size)
    }

    @Test fun `something found on the receipt is not lost for want of a price`() {
        val check = checkReceipt(receipt(line("Brown Bread", 190), line("Bananas", 100)), listOf(item("Bread", null), item("Yogurt", 230)))
        assertEquals(listOf(Found("Bread", line("Brown Bread", 190))), check.foundWithoutPrice)
        assertEquals(0, check.pricesMatched)
        assertEquals(listOf("Yogurt"), check.notOnReceipt)
        assertEquals(listOf("Bananas"), check.notOnList.map { it.name })
    }

    @Test fun `without anything to compare it says why`() {
        val bought = receipt(line("Whole Milk", 145), line("Bread", 120))
        assertEquals(Comparison.NOTHING_IN_TROLLEY, checkReceipt(bought, listOf(item("Milk", 145, inTrolley = false))).comparison)
        assertEquals(Comparison.NOTHING_IN_TROLLEY, checkReceipt(bought, emptyList()).comparison)
        val none = checkReceipt(bought, listOf(item("Whole milk", null), item("Bread", null)))
        assertEquals(Comparison.NO_PRICES, none.comparison)
        assertEquals(0, none.pricesMatched)
        assertEquals("the receipt gives them prices", 2, none.toSave.size)
    }

    @Test fun `prices to keep are single ones of certain matches`() {
        val check = checkReceipt(
            receipt(line("Whole Milk", 290, 2), line("Cheddar Cheese", 250), line("Baked Beans", 100, 3)),
            listOf(item("Whole milk", null, 2), item("Cheddar cheese", 200), item("Baked beans", null, 3)),
        )
        assertEquals(mapOf(id("Whole milk") to 145L, id("Cheddar cheese") to 250L), check.toSave.associate { it.itemId to it.priceCents })
    }

    @Test fun `a price that matches is kept with its offer`() {
        val offer = MultiBuy(2, 300)
        val check = checkReceipt(receipt(line("Orange Juice", 300, 2), line("Bananas", 100)), listOf(item("Orange juice", 180, 2, offer), item("Bananas", 100)))
        assertTrue(check.overcharged.isEmpty() && check.undercharged.isEmpty())
        assertEquals(PriceToSave(id("Orange juice"), 180, keepsOffer = true), check.toSave.first { it.itemId == id("Orange juice") })
    }

    @Test fun `a receipt that does not add up gives no new prices`() {
        val check = checkReceipt(
            receipt(line("Whole Milk", 145), line("Cheddar Cheese", 850), line("Bread", 120), total = 515),
            listOf(item("Whole milk", 145), item("Cheddar cheese", 250), item("Bread", null)),
        )
        assertEquals("only the one that was known", listOf(id("Whole milk")), check.toSave.map { it.itemId })
    }
}
