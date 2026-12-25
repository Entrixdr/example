package app.aisle.core.receipt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Causes found by reading receipts the parser was not built on. Each test is one of them, reduced. */
class ReceiptHardeningTest {

    private fun ReceiptSketch.read() = checkNotNull(parse())

    // A currency sign read as a digit

    @Test
    fun `a pound sign read as a digit does not make a dearer item`() {
        // The signs were lost on most rows, but the first glyph of 63.07 stands where the sign stands on the others.
        val sketch = ReceiptSketch()
        fun e(name: String, price: String) = sketch.rowSpanning(4 to name, PRICE_WITH_SIGN to price, glyphs = 5)
        e("B EYE Wings", "63.07")
        e("Turnover", "2.00")
        e("Chik Skewers", "3.78")
        e("Gyoza", "3.25")
        e("Salad Cream", "21.51")
        e("Soft Cheese", "1.65")
        val receipt = sketch.read()
        assertEquals(
            listOf(line("Turnover", 200), line("Chik Skewers", 378), line("Gyoza", 325), line("Soft Cheese", 165)),
            receipt.lines,
        )
    }

    @Test
    fun `a longer price that takes more room is really dearer`() {
        val receipt = ReceiptSketch()
            .item("Turkey Crown", "24.99").item("Gammon Joint", "3.50").item("Carrots", "0.69").item("Champ", "2.25")
            .row(4 to "TOTAL", PRICE_WITH_SIGN - 1 to "31.43").read()
        assertEquals(line("Turkey Crown", 2499), receipt.lines.first())
        assertEquals(true, receipt.addsUp)
    }

    @Test
    fun `among prices with a sign a short one without it is still that price`() {
        val receipt = ReceiptSketch()
            .item("Turnover", "£2.00").item("Gyoza", "3.25").item("Soft Cheese", "£1.65").item("Mushrooms", "£1.67").read()
        assertEquals(listOf(200L, 325L, 165L, 167L), receipt.lines.map { it.totalCents })
    }

    @Test
    fun `a zero in front of the price is the sign, and E or C stands for pounds`() {
        val receipt = ReceiptSketch()
            .item("Black Bean Sauce", "01.30").item("Coffee BBQ Sauce", "E1.05").item("Salad Cream", "C1.51").item("Rye Bread", "1.90").read()
        assertEquals(listOf(130L, 105L, 151L, 190L), receipt.lines.map { it.totalCents })
    }

    // Unit price and amount

    @Test
    fun `an amount its unit price does not explain is left out, never corrected`() {
        val sketch = ReceiptSketch()
        fun e(name: String, unit: String, amount: String) = sketch.row(3 to name, 24 to unit, 34 to amount)
        e("CP MINESTRONE SO", "0.75", "60.75")
        e("CP SPINACH SALAD", "1.15", "1.15")
        e("CP CARROTS", "0.60", "0.60")
        e("CP ONIONS", "1.10", "61.10")
        assertEquals(listOf(line("CP SPINACH SALAD", 115), line("CP CARROTS", 60)), sketch.read().lines)
    }

    @Test
    fun `a quantity column without unit prices is not part of the name`() {
        val receipt = ReceiptSketch()
            .row(1 to "1 WHEATEN BREAD", 34 to "£1.85").row(1 to "2 PEPSI MAX 2L", 34 to "£4.00")
            .row(1 to "1 SODA FARLS", 34 to "£1.30").row(1 to "1 2 PINT MILK", 34 to "£1.35").row(1 to "TOTAL", 34 to "£8.50").read()
        assertEquals(
            listOf(line("WHEATEN BREAD", 185), line("PEPSI MAX 2L", 400, 2), line("SODA FARLS", 130), line("2 PINT MILK", 135)),
            receipt.lines,
        )
    }

    @Test
    fun `a unit price alone under an item tells how many were bought`() {
        val receipt = ReceiptSketch()
            .item("Avocado Oil Chips", "5.98").row(2 to "2 x", 14 to "2.99")
            .item("Liquid Wtr Enhancr", "5.85").row(14 to "1.95")
            .item("TOTAL", "11.83").read()
        assertEquals(listOf(line("Avocado Oil Chips", 598, 2), line("Liquid Wtr Enhancr", 585, 3)), receipt.lines)
    }

    @Test
    fun `show-through after a quantity row does not make it an item`() {
        val receipt = ReceiptSketch()
            .item("CARROT 1KG", "0.69").row(2 to "2 x", 12 to "0.99", 22 to "xgnstotnoltibnos")
            .item("BRAEBURN APPLES", "1.98").item("TOTAL", "2.67").read()
        assertEquals(listOf(line("CARROT 1KG", 69), line("BRAEBURN APPLES", 198, 2)), receipt.lines)
    }

    @Test
    fun `wide margins around the paper do not widen the price column`() {
        val frame = ReceiptSketch()
            .item("SEED MIX", "1.15").row(2 to "2 x", 24 to "0.99").item("BAKING NUTS", "1.98").item("CUCUMBER", "0.99")
            .item("PASSATA", "0.49").item("TOTAL", "4.61").frame()
        val receipt = checkNotNull(ReceiptParser.parse(frame.copy(width = 4000)))
        assertEquals(listOf(line("SEED MIX", 115), line("BAKING NUTS", 198, 2), line("CUCUMBER", 99), line("PASSATA", 49)), receipt.lines)
    }

    // Codes

    @Test
    fun `a code run into the name is still a code`() {
        val receipt = ReceiptSketch()
            .item("647465AVOCADOS", "5.99").item("251680 ORG RASPBERY", "8.49").item("1465518 SUJA GINGER", "12.99")
            .item("0000372112/1465518", "4.00-").item("13752FIGS", "6.99").item("SUBTOTAL", "30.46").read()
        assertEquals(
            listOf(line("AVOCADOS", 599), line("ORG RASPBERY", 849), line("SUJA GINGER", 899), line("FIGS", 699)), receipt.lines,
        )
    }

    @Test
    fun `an item is left out when two discounts for its code land on it`() {
        // One of the two rows with this item was not read, so nobody can say which discount is whose.
        val receipt = ReceiptSketch()
            .item("2852 BLACK GRAPE", "7.99").item("1875256 PE GRANOLA", "10.99").item("0000382544 / 1875256", "3.00-")
            .item("0000382544 / 1875256", "3.00-").item("121288 ORG BELLAS", "6.99").read()
        assertEquals(listOf(line("BLACK GRAPE", 799), line("ORG BELLAS", 699)), receipt.lines)
    }

    // Marks after the price

    @Test
    fun `an offer mark read as a minus does not make the item above cheaper`() {
        // Printed "£1.85<", the shop's mark for items in a meal deal.
        val receipt = ReceiptSketch()
            .item("DUCK STIR FRY", "£5.00<").item("LENTIL NOODLES", "£1.85-").item("RYE BREAD", "£1.90").item("BBQ SAUCE", "£1.05").read()
        assertTrue("${receipt.lines}", receipt.lines.none { it.name == "DUCK STIR FRY" && it.totalCents != 500L })
        assertTrue("${receipt.lines}", receipt.lines.none { it.totalCents < 0 })
    }

    @Test
    fun `an offer whose minus was not read is not an item`() {
        val receipt = ReceiptSketch()
            .item("CHIK SKEWERS", "£3.78").item("SATAY CHIK", "£3.78").item("CHIK SKEWERS", "£3.78")
            .item("FROZEN 3 FOR £10", "£1.34").item("GYOZA", "£3.25").read()
        assertTrue("${receipt.lines}", receipt.lines.none { it.totalCents == 134L })
        assertEquals(4, receipt.lines.count { it.totalCents > 0 })
    }

    // Totals of British and Irish receipts

    @Test
    fun `a total before savings is the subtotal and offers above it are not items`() {
        val receipt = ReceiptSketch()
            .item("CP CHICK MINI FI", "£4.50").item("CP BRIT CHICKEN", "£5.00").item("Multi-save", "£-1.50")
            .item("CP CARROTS", "£0.60")
            .blank().item("TOTAL BEFORE SAVINGS", "£10.10").item("YOUR SAVINGS TODAY", "£1.50")
            .item("BALANCE DUE", "£8.60").item("CREDIT/DEBIT", "£8.60").read()
        assertEquals(
            Receipt(listOf(line("CP CHICK MINI FI", 450), line("CP BRIT CHICKEN", 500), line("CP CARROTS", 60)), 1010, null, 860),
            receipt,
        )
    }

    @Test
    fun `a balance before saving, a meal deal and an item count on the total row`() {
        val receipt = ReceiptSketch()
            .item("DUCK STIR FRY", "£5.00<").item("TSTEM BROC S/FR", "£3.10<").item("LENT ND", "£1.85<").item("RYE BRD", "£1.90")
            .blank().item("Balance before Saving", "£11.85").item("**STIR FRY MEAL DEAL £8**", "-£1.95")
            .row(1 to "Items: 4", 14 to "Balance to Pay", 34 to "£9.90").blank().item("Card Tendered", "£9.90").read()
        assertEquals(listOf(500L, 310L, 185L, 190L), receipt.lines.map { it.totalCents })
        assertEquals(1185L, receipt.subtotalCents)
        assertEquals(990L, receipt.totalCents)
        assertEquals(true, receipt.addsUp)
    }

    @Test
    fun `offers after the total need not all be readable`() {
        val receipt = ReceiptSketch()
            .item("M LEMONS", "£0.30").item("M RED GRAPES", "£2.00").item("M STRAWBERRIES", "£2.20").item("PEPSI MAX", "£8.00")
            .item("TOTAL", "£12.50").item("Fruit Offer 00000000", "-£1.20").item("Prep Salad Offer 000", "-20.58")
            .item("BALANCE DUE", "£10.72").item("Card", "£10.72").read()
        assertEquals(1250L, receipt.subtotalCents)
        assertEquals(1072L, receipt.totalCents)
        assertEquals(4, receipt.lines.size)
    }

    @Test
    fun `VAT is inside the prices and its table is not a list of items`() {
        val receipt = ReceiptSketch()
            .item("CASHEWS", "1.79 A").item("PASSATA 500G", "0.49 A").item("MOSER ROTH", "2.49 B").item("BASIL CUT", "0.52 A")
            .item("T o t a l", "5.29").row(1 to "18 Items").row(1 to "Card Sales", 20 to "GBP", 34 to "5.29")
            .row(1 to "A 00.0% Net", 16 to "2.80 Vat", 34 to "0.00").row(1 to "B 20.0% Net", 16 to "2.07 Vat", 34 to "0.42").read()
        assertEquals(4, receipt.lines.size)
        assertEquals(529L, receipt.totalCents)
        assertNull(receipt.taxCents)
        assertEquals(true, receipt.addsUp)
    }

    @Test
    fun `an amount the payment row repeats is the total even when its label is lost`() {
        val receipt = ReceiptSketch()
            .item("CASHEWS", "1.79").item("PASSATA 500G", "0.49").item("MOSER ROTH", "$").item("BASIL CUT", "0.52").item("RADISH", "0.56")
            .item("Tot", "5.85").item("Card Sales", "5.85").read()
        assertEquals(listOf(179L, 49L, 52L, 56L), receipt.lines.map { it.totalCents })
        assertEquals(585L, receipt.totalCents)
        assertEquals(false, receipt.addsUp)
    }

    @Test
    fun `cash and change are not items when more was handed over than owed`() {
        val receipt = ReceiptSketch()
            .item("HOVIS SOFT WHT MED", "£1.39").item("JS GRN TEA WITH LEMO", "£0.80").item("*MILK CHOC DIGS", "£0.85")
            .item("3 BALANCE DUE", "£3.04").item("CASH", "£5.00").blank().item("CHANGE", "£1.96").read()
        assertEquals(Receipt(listOf(line("HOVIS SOFT WHT MED", 139), line("JS GRN TEA WITH LEMO", 80), line("MILK CHOC DIGS", 85)), null, null, 304), receipt)
    }

    private companion object {
        const val PRICE_WITH_SIGN = 34
    }

    @Test
    fun `an accented tax letter is still a tax letter`() {
        val receipt = ReceiptSketch().item("SEED MIX", "1.15 \u00c5").item("BASIL", "0.52 A").item("TOTAL", "1.67").read()
        assertEquals(listOf(line("SEED MIX", 115), line("BASIL", 52)), receipt.lines)
    }

    @Test
    fun `a count whose unit price was not read goes where the other counts go`() {
        val receipt = ReceiptSketch()
            .item("LARGE CUCUMBER", "0.99 A")
            .row(2 to "2 X", 14 to "i0.99").item("BAKING NUTS", "1.98 A")
            .row(2 to "2 X").item("BRAEBURN APPLES", "1.98 A")
            .item("TOTAL", "4.95").read()
        assertEquals(listOf(line("LARGE CUCUMBER", 99), line("BAKING NUTS", 198, 2), line("BRAEBURN APPLES", 198, 2)), receipt.lines)
    }

    @Test
    fun `a total whose label was not read is known by the payment of the same amount`() {
        val receipt = ReceiptSketch()
            .item("RADISH", "0.56 A").item("CASHEWS", "1.79 A").item("CARROT 1KG", "0.69 A")
            .row(34 to "3.04").row(4 to "18 Items").item("Card Sales GBP", "3.04").read()
        assertEquals(Receipt(listOf(line("RADISH", 56), line("CASHEWS", 179), line("CARROT 1KG", 69)), null, null, 304), receipt)
    }

    @Test
    fun `a coupon under an item whose name was not read does not come off the item above`() {
        val receipt = ReceiptSketch()
            .item("Southern Fried Tenders", "2.59 A").item("15% off coupon", "-0.39")
            .row(34 to "0.89 B").item("15% off coupon", "-0.13")
            .item("Fusilli", "1.19 A").read()
        assertEquals(listOf(line("Southern Fried Tenders", 220), line("Fusilli", 119)), receipt.lines)
    }

    @Test
    fun `a minus without a label may be an offer on several items, so the item above is left out`() {
        val receipt = ReceiptSketch()
            .item("BRIT CHICKEN", "5.00").row(34 to "-1.50").item("ONIONS", "1.10").item("CARROTS", "0.60").item("TOTAL", "5.20").read()
        assertEquals(listOf(line("ONIONS", 110), line("CARROTS", 60)), receipt.lines)
        assertEquals(false, receipt.addsUp)
    }

    @Test
    fun `five for the price beside them are five`() {
        val receipt = ReceiptSketch()
            .row(3 to "SPARKLING WATER", 24 to "2.50", 34 to "12.50").row(3 to "ONIONS", 24 to "1.10", 34 to "1.10")
            .row(3 to "TOTAL", 34 to "13.60").read()
        assertEquals(listOf(line("SPARKLING WATER", 1250, 5), line("ONIONS", 110)), receipt.lines)
    }

    @Test
    fun `a minus the recognizer kept in the line but not in its words is still a minus`() {
        val frame = ReceiptSketch().item("SUJA GINGER", "12.99").item("FIGS", "6.99").item("MEMBER DISCOUNT", "4.00-").item("KS WALNUTS", "11.59").frame()
        val halved = frame.copy(lines = frame.lines.map { l -> if (l.text == "4.00-") l.copy(words = l.words.map { it.copy(text = "4.00") }) else l })
        assertEquals(
            listOf(line("SUJA GINGER", 1299), line("FIGS", 299), line("KS WALNUTS", 1159)), checkNotNull(ReceiptParser.parse(halved)).lines,
        )
    }

    @Test
    fun `a column of codes may stand far from the names`() {
        val receipt = ReceiptSketch()
            .row(1 to "29492398", 16 to "RYE BRD", 34 to "1.90").row(1 to "29492381", 16 to "OTY BRD", 34 to "1.75").read()
        assertEquals(listOf(line("RYE BRD", 190), line("OTY BRD", 175)), receipt.lines)
    }
}
