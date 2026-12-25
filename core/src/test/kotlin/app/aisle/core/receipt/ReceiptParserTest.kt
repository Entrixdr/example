package app.aisle.core.receipt

import app.aisle.core.OcrFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ReceiptParserTest {

    private fun lines(sketch: ReceiptSketch): List<ReceiptLine> = checkNotNull(sketch.parse()).lines

    private fun simple(sketch: ReceiptSketch) = sketch
        .item("Ground Beef", "7.99")
        .item("Diced Tomatoes", "0.87")
        .item("Tomato Sauce", "0.48")
        .item("Asian Sauces", "3.49")
        .item("Dill Spears", "2.75")
        .item("Gyoza", "5.19")
        .item("Sub Total", "20.77")
        .item("Sales Tax", "1.04")
        .item("Total Due", "21.81")

    private val simpleReceipt = Receipt(
        lines = listOf(
            line("Ground Beef", 799),
            line("Diced Tomatoes", 87),
            line("Tomato Sauce", 48),
            line("Asian Sauces", 349),
            line("Dill Spears", 275),
            line("Gyoza", 519),
        ),
        subtotalCents = 2077,
        taxCents = 104,
        totalCents = 2181,
    )

    // Geometry

    @Test
    fun `names and prices recognized separately are put back on their rows`() {
        val receipt = simple(ReceiptSketch()).parse()
        assertEquals(simpleReceipt, receipt)
        assertEquals(true, receipt?.addsUp)
    }

    @Test
    fun `a tilted receipt still pairs each price with its own name`() {
        for (slope in listOf(-0.05, -0.025, 0.025, 0.05)) {
            assertEquals("slope $slope", simpleReceipt, simple(ReceiptSketch(slope)).parse())
        }
    }

    @Test
    fun `a curling receipt whose prices drift down and then up still pairs up`() {
        val curl = { x: Int, y: Int -> if (x < 600) 0.0 else 17.0 * kotlin.math.cos(y / 110.0) }
        assertEquals(simpleReceipt, simple(ReceiptSketch(curl = curl)).parse())
    }

    @Test
    fun `lines without word boxes are read too`() {
        assertEquals(simpleReceipt, simple(ReceiptSketch(slope = 0.01, withWords = false)).parse())
    }

    @Test
    fun `a name and price recognized as one line are split`() {
        val sketch = ReceiptSketch()
            .row(4 to "Plain Bagels                  1.89 F")
            .item("Red Onions", "1.99 F")
            .item("SUBTOTAL", "3.88")
        assertEquals(listOf(line("Plain Bagels", 189), line("Red Onions", 199)), lines(sketch))
    }

    @Test
    fun `show-through text between a name and its price is not part of the name`() {
        val sketch = ReceiptSketch()
            .item("Plain Bagels", "1.89F")
            .row(4 to "Red Onions", 24 to "pIVse s1.99F")
            .item("SUBTOTAL", "3.88")
        assertEquals(listOf(line("Plain Bagels", 189), line("Red Onions", 199)), lines(sketch))
    }

    // Prices and flags

    @Test
    fun `tax flags and dollar signs are not part of the price`() {
        val sketch = ReceiptSketch()
            .item("Chicken Sausage", "2.89 FA")
            .item("Valentines Kitchen", "3.99 NC")
            .item("Mild Salsa", "1.99F")
            .row(4 to "Raspberries", 34 to "2.69", 41 to "T")
            .item("Seaweed Snacks", "1.99 N")
        assertEquals(listOf(289L, 399L, 199L, 269L, 199L), lines(sketch).map { it.totalCents })
        assertEquals("Raspberries", lines(sketch)[3].name)
    }

    @Test
    fun `a decimal comma from the recognizer is a decimal point`() {
        val sketch = ReceiptSketch().item("CARROTS WHOLE ORG", "$0,99").item("MUSHROOM RISOTTO", "$3.99")
        assertEquals(listOf(99L, 399L), lines(sketch).map { it.totalCents })
    }

    @Test
    fun `leading item codes and E flags are dropped but sizes in the name stay`() {
        val sketch = ReceiptSketch()
            .row(0 to "E", 4 to "121288 ORG BELLAS", 34 to "6.99")
            .row(0 to "E 1594072 A2YOGURT", 34 to "8.99")
            .row(4 to "4165769 KS3PLYTISSUE", 34 to "15.99 A")
            .row(0 to "E", 6 to "7923", 11 to "4LB OG HONEY", 34 to "10.49")
        assertEquals(
            listOf(line("ORG BELLAS", 699), line("A2YOGURT", 899), line("KS3PLYTISSUE", 1599), line("4LB OG HONEY", 1049)),
            lines(sketch),
        )
    }

    @Test
    fun `an outdented tax letter before the name is dropped`() {
        val sketch = ReceiptSketch()
            .item("ORGANIC SOY BEVERAGE", "$2.29")
            .row(2 to "T HAND SOAP BERGAMOT AND V", 34 to "$3.99")
            .item("MACADAMIAS DRY ROASTED &", "$7.99")
        assertEquals("HAND SOAP BERGAMOT AND V", lines(sketch)[1].name)
    }

    @Test
    fun `a name that starts with a number is kept when the receipt has no code column`() {
        val sketch = ReceiptSketch()
            .item("1000 ISLAND DRESSING", "2.99")
            .item("50% LESS SALT DRY RS PIS", "6.99")
            .item("COFFEE BLAST ICE CREAM", "4.99")
        assertEquals("1000 ISLAND DRESSING", lines(sketch)[0].name)
        assertEquals("50% LESS SALT DRY RS PIS", lines(sketch)[1].name)
    }

    // Quantities

    @Test
    fun `a quantity row below the item sets the quantity`() {
        val traderJoes = ReceiptSketch()
            .item("BANANA ORG EACH", "$2.32").row(3 to "8 @ $0.29")
            .item("PLANTAIN CHIPS", "$1.99")
            .item("BURRITO BREAKFAST CHICKE", "$8.98").row(3 to "2 @ S4.49")
        assertEquals(
            listOf(line("BANANA ORG EACH", 232, 8), line("PLANTAIN CHIPS", 199), line("BURRITO BREAKFAST CHICKE", 898, 2)),
            lines(traderJoes),
        )
        val aldi = ReceiptSketch()
            .item("417003 Org Whole Omega-3", "8.78 FA").row(2 to "2 x", 14 to "4.39")
            .item("399358 Chicken Sausage", "2.89 FA")
            .item("365435 Liquid Wtr Enhancr", "5.85 FC").row(2 to "3 x        1.95")
        assertEquals(
            listOf(line("Org Whole Omega-3", 878, 2), line("Chicken Sausage", 289), line("Liquid Wtr Enhancr", 585, 3)),
            lines(aldi),
        )
        val lidl = ReceiptSketch().item("Mild Chili Beans", "1.88 F").row(8 to "2.0@ 0.94").item("Diced Tomatoes", "0.87 F")
        assertEquals(listOf(line("Mild Chili Beans", 188, 2), line("Diced Tomatoes", 87)), lines(lidl))
    }

    @Test
    fun `a quantity row above the item belongs to the item whose price it explains`() {
        val sketch = ReceiptSketch()
            .item("WHOLE MILK", "3.49")
            .row(6 to "3 @ 0.99").item("LEMONS", "2.97")
            .row(6 to "2 @ 1.25").item("GREEK YOGURT", "2.50")
        assertEquals(listOf(line("WHOLE MILK", 349), line("LEMONS", 297, 3), line("GREEK YOGURT", 250, 2)), lines(sketch))
    }

    @Test
    fun `an item whose price is printed on its quantity row is one line`() {
        val sketch = ReceiptSketch()
            .item("WHOLE MILK", "3.49 F")
            .row(4 to "SPARKLING WATER").row(6 to "4 @ 0.89", 34 to "3.56 T")
            .row(4 to "BANANAS").row(6 to "1.24 lb @ 0.59/lb", 34 to "0.73 F")
            .item("SUBTOTAL", "7.78")
        assertEquals(
            listOf(line("WHOLE MILK", 349), line("SPARKLING WATER", 356, 4), line("BANANAS 1.24 lb", 73)),
            lines(sketch),
        )
    }

    @Test
    fun `a weighed item is one unit and keeps its weight in the name`() {
        val sketch = ReceiptSketch()
            .item("Tomatoes on Vine", "0.95 F").row(8 to "0.64 lb @ $ 1.49/lb")
            .item("Red Onions", "1.99 F")
        assertEquals(listOf(line("Tomatoes on Vine 0.64 lb", 95), line("Red Onions", 199)), lines(sketch))
    }

    @Test
    fun `an item is left out when its quantity row contradicts its price`() {
        val sketch = ReceiptSketch()
            .item("BANANA ORG EACH", "$2.32").row(3 to "8 @ $0.29")
            .item("PLANTAIN CHIPS", "$1.99")
            .item("BURRITO BREAKFAST CHICKE", "$3.98").row(3 to "2 @ $4.49")
            .item("Balance to pay", "$13.29")
        val receipt = checkNotNull(sketch.parse())
        assertEquals(listOf(line("BANANA ORG EACH", 232, 8), line("PLANTAIN CHIPS", 199)), receipt.lines)
        assertEquals(false, receipt.addsUp)
    }

    @Test
    fun `a misread quantity does not cost the item when the receipt adds up`() {
        val sketch = ReceiptSketch()
            .item("BANANA ORG EACH", "$2.32").row(3 to "3 @ $0.29")
            .item("PLANTAIN CHIPS", "$1.99")
            .item("Balance to pay", "$4.31")
        assertEquals(listOf(line("BANANA ORG EACH", 232, 8), line("PLANTAIN CHIPS", 199)), lines(sketch))
    }

    // Discounts and fees

    @Test
    fun `a discount is taken off the item above it`() {
        val sketch = ReceiptSketch()
            .item("Ground Beef", "7.99 F").row(6 to "Lidl Plus Discount", 34 to "-1.50")
            .item("Red Onions", "1.99 F")
            .item("Sub Total", "8.48")
        assertEquals(listOf(line("Ground Beef", 649), line("Red Onions", 199)), lines(sketch))
    }

    @Test
    fun `a discount that names an item code belongs to that item wherever it is printed`() {
        val sketch = ReceiptSketch()
            .item("1875256 PE GRANOLA", "10.99")
            .item("1202791 KS ORG WALNU", "11.59")
            .row(1 to "0000382544 / 1875256", 34 to "3.00-")
            .item("1826117 RN PROBIOTIC", "34.99 A")
            .row(1 to "0000372927 /1826117", 34 to "15.00-A")
            .item("SUBTOTAL", "39.57")
        assertEquals(
            listOf(line("PE GRANOLA", 799), line("KS ORG WALNU", 1159), line("RN PROBIOTIC", 1999)),
            lines(sketch),
        )
    }

    @Test
    fun `two of the same item each keep their own discount`() {
        val sketch = ReceiptSketch()
            .item("1875256 PE GRANOLA", "10.99").row(1 to "0000382544 / 1875256", 34 to "3.00-")
            .item("1875256 PE GRANOLA", "10.99").row(1 to "0000382544 / 1875256", 34 to "3.00-")
            .item("24587 ORG ROMAINE", "6.99")
        assertEquals(listOf(line("PE GRANOLA", 799), line("PE GRANOLA", 799), line("ORG ROMAINE", 699)), lines(sketch))
    }

    @Test
    fun `an item is left out when its discount could not be read`() {
        val sketch = ReceiptSketch()
            .item("Ground Beef", "7.99 F").row(6 to "Lidl Plus Discount")
            .item("Red Onions", "1.99 F")
            .item("Plain Bagels", "1.89 F")
        assertEquals(listOf(line("Red Onions", 199), line("Plain Bagels", 189)), lines(sketch))
    }

    @Test
    fun `a coupon worth more than the item above it is a line of its own`() {
        val sketch = ReceiptSketch()
            .item("Ground Beef", "7.99")
            .item("Red Onions", "1.99")
            .item("Store coupon", "-5.00")
            .item("SUBTOTAL", "4.98")
        assertEquals(listOf(line("Ground Beef", 799), line("Red Onions", 199), line("Store coupon", -500)), lines(sketch))
    }

    @Test
    fun `money off the whole shop is a line of its own, not a cheaper last item`() {
        for (label in listOf("£1 OFF YOUR SHOP", "VOUCHER £1 OFF £10", "£1 OFF £10", "STAFF DISCOUNT 10%", "TOTAL SAVINGS", "10% OFF YOUR SHOPPING",
            "10% OFF SHOP", "BASKET DISCOUNT", "1 OFF 10", "£1 off when you spend £10", "SPEND £10 SAVE £1", "COLLEAGUE DISCOUNT", "STUDENT DISCOUNT", "TOTAL DISCOUNT", "Total coupon savings", "LOYALTY POINTS", "T0TAL SAVINGS")) {
            val sketch = ReceiptSketch().item("Cheddar", "4.50").item("Bread", "1.45").item("Butter", "4.75").item(label, "-1.00").item("TOTAL", "9.70")
            val receipt = checkNotNull(sketch.parse())
            assertEquals(label, listOf(450L, 145L, 475L, -100L), receipt.lines.map { it.totalCents })
            assertEquals(label, listOf("Cheddar", "Bread", "Butter"), receipt.lines.map { it.name }.take(3))
            assertEquals(label, true, receipt.addsUp)
        }
    }

    @Test
    fun `an offer for buying two is not taken off one of them`() {
        for (label in listOf("BUY ONE GET ONE FREE", "BUY 1 GET 1 HALF PRICE", "BOGOF", "CHEAPEST FREE", "2ND HALF PRICE", "BUY 2 SAVE £2")) {
            val sketch = ReceiptSketch().item("Bread", "1.45").item("Shampoo", "4.00").item("Shower Gel", "4.00").item(label, "-2.00").item("TOTAL", "7.45")
            assertEquals(label, listOf(145L, 400L, 400L, -200L), lines(sketch).map { it.totalCents })
        }
    }

    @Test
    fun `a refund is not taken off the item above it`() {
        for (label in listOf("REFUND Soup", "REFUND", "DEPOSIT REFUND")) {
            val sketch = ReceiptSketch().item("Cheddar", "4.50").item(label, "-1.00").item("Butter", "4.75").item("TOTAL", "8.25")
            assertEquals(label, listOf(450L, -100L, 475L), lines(sketch).map { it.totalCents })
        }
    }

    @Test
    fun `nothing costs less than nothing after two reductions`() {
        val sketch = ReceiptSketch().item("Bread", "1.45").item("Cheddar", "4.50").item("Butter", "4.05").item("Price cut", "-1.25").item("Reduced", "-3.90").item("TOTAL", "4.85")
        assertEquals(listOf(line("Bread", 145), line("Cheddar", 450), line("Butter", 280), line("Reduced", -390)), lines(sketch))
        assertEquals(true, sketch.parse()?.addsUp)
    }

    @Test
    fun `money off the whole shop that was not read leaves the last item as it is`() {
        val sketch = ReceiptSketch().item("Cheddar", "4.50").item("Bread", "1.45").item("Butter", "4.75").item("STAFF DISCOUNT 10%", "").item("TOTAL", "9.63")
        assertEquals(listOf(line("Cheddar", 450), line("Bread", 145), line("Butter", 475)), lines(sketch))
        assertEquals(false, sketch.parse()?.addsUp)
    }

    @Test
    fun `total savings that repeat what came off the items are not taken off again`() {
        for (label in listOf("TOTAL SAVINGS", "TOTAL DISCOUNT", "YOU SAVED", "Your savings today")) for (again in listOf("0.50", "-0.50")) for (total in listOf("10.20", "")) {
            val sketch = ReceiptSketch().item("Cheddar", "4.50").item("Store coupon", "-0.50").item("Bread", "1.45").item("Butter", "4.75")
                .item(label, again).item("TOTAL", total)
            assertEquals("$label $again, $total", listOf(line("Cheddar", 400), line("Bread", 145), line("Butter", 475)), lines(sketch))
        }
    }

    @Test
    fun `a coupon under the last item still comes off that item`() {
        val sketch = ReceiptSketch().item("Cheddar", "4.50").item("Bread", "1.45").item("Fried Chicken", "2.59").row(9 to "15% off coupon", 34 to "-0.39").item("TOTAL", "8.15")
        assertEquals(listOf(line("Cheddar", 450), line("Bread", 145), line("Fried Chicken", 220)), lines(sketch))
    }

    @Test
    fun `a gift voucher that was bought is an item`() {
        val sketch = ReceiptSketch().item("Cheddar", "4.50").item("GIFT VOUCHER", "10.00").item("TOTAL", "14.50")
        assertEquals(listOf(line("Cheddar", 450), line("GIFT VOUCHER", 1000)), lines(sketch))
    }

    @Test
    fun `products whose names look like savings are items`() {
        for (name in listOf("HAM SHAVINGS 120G", "SHAVED HAM", "VISCOUNT BISCUITS", "SAVER YOGHURTS", "GREY POUPON")) {
            val sketch = ReceiptSketch().item("KERRYGOLD BUTTER", "4.50").item(name, "2.00").item("MILK", "1.65").item("TOTAL", "8.15")
            assertEquals(name, listOf(line("KERRYGOLD BUTTER", 450), line(name, 200), line("MILK", 165)), lines(sketch))
            assertEquals(name, true, sketch.parse()?.addsUp)
        }
    }

    @Test
    fun `a savings label with a letter misread still takes its amount off`() {
        for ((label, amount) in listOf("SAVlNGS" to "-0.50", "Discouut" to "-0.50", "Savings" to "0.50", "Saving" to "0.50", "Coupons" to "0.50")) {
            val sketch = ReceiptSketch().item("KERRYGOLD BUTTER", "4.50").item("MILK", "1.65").item(label, amount).item("BREAD", "1.45").item("TOTAL", "7.10")
            assertEquals(label, listOf(line("KERRYGOLD BUTTER", 450), line("MILK", 115), line("BREAD", 145)), lines(sketch))
        }
    }

    @Test
    fun `savings that only explain a price already reduced are not taken off twice`() {
        val sketch = ReceiptSketch()
            .item("SIG SELECT EGGS", "3.99 S")
            .row(6 to "Regular Price", 34 to "5.49")
            .row(6 to "Card Savings", 34 to "1.50-")
            .item("LUCERNE BUTTER", "4.49 S")
            .item("SUBTOTAL", "8.48")
        assertEquals(listOf(line("SIG SELECT EGGS", 399), line("LUCERNE BUTTER", 449)), lines(sketch))
    }

    @Test
    fun `a deposit is a line of its own`() {
        val sketch = ReceiptSketch()
            .item("1465518 SUJA GINGER", "12.99").row(1 to "0000372112 / 1465518", 34 to "4.00-")
            .row(1 to "0600000000 CA REDEMP VA", 34 to "0.30")
            .item("13752 FIGS", "6.99")
        assertEquals(listOf(line("SUJA GINGER", 899), line("CA REDEMP VA", 30), line("FIGS", 699)), lines(sketch))
    }

    // What is not an item

    @Test
    fun `totals, payment, savings and item counts are not items`() {
        val sketch = ReceiptSketch()
            .item("Org Whole Omega-3", "8.78 FA")
            .item("Liquid Wtr Enhancr", "5.85 FC")
            .item("SUBTOTAL", "14.63")
            .item("C:Taxable @8.750%", "0.51")
            .item("A:Taxable @0.00%", "0.00")
            .item("AMOUNT DUE", "15.14")
            .item("T O T A L", "15.14")
            .item("18 ITEMS", "")
            .item("Debit Card", "$ 15.14")
            .item("Change", "0.00")
            .item("Total Savings", "1.50")
        assertEquals(
            Receipt(listOf(line("Org Whole Omega-3", 878), line("Liquid Wtr Enhancr", 585)), 1463, 51, 1514),
            sketch.parse(),
        )
    }

    @Test
    fun `tax printed with its own arithmetic is read from the price column`() {
        val sketch = ReceiptSketch()
            .item("T HAND SOAP BERGAMOT", "$3.99")
            .item("EGGPLANT EACH", "$1.59")
            .blank()
            .row(12 to "Tax:", 19 to "$3.99 @ 9.125%", 34 to "$0.36")
            .blank()
            .row(1 to "Items in Transaction:2")
            .item("Balance to pay", "$5.94")
            .item("VISA", "$5.94")
        val receipt = checkNotNull(sketch.parse())
        assertEquals(36L, receipt.taxCents)
        assertEquals(594L, receipt.totalCents)
        assertNull(receipt.subtotalCents)
        assertEquals(true, receipt.addsUp)
    }

    @Test
    fun `a product with total in its name is an item`() {
        val sketch = ReceiptSketch()
            .item("FAGE TOTAL 0% YOGURT", "5.99")
            .item("COLGATE TOTAL", "3.49")
            .item("TOTAL", "9.48")
        assertEquals(listOf("FAGE TOTAL 0% YOGURT", "COLGATE TOTAL"), lines(sketch).map { it.name })
    }

    @Test
    fun `a subtotal whose label was garbled is not taken for an item`() {
        val sketch = ReceiptSketch()
            .item("Org Whole Omega-3", "8.78")
            .item("Strawberries", "2.89")
            .item("Mild Salsa", "1.99")
            .item("SIJBTOTM", "13.66")
            .item("Debit Card", "13.66")
        assertEquals(listOf("Org Whole Omega-3", "Strawberries", "Mild Salsa"), lines(sketch).map { it.name })
    }

    @Test
    fun `an item that costs as much as everything above it is an item`() {
        val prices = listOf("Spaghetti" to "1.00", "Tomatoes" to "1.50", "Onions" to "0.50", "Chicken" to "3.00", "Bread" to "1.45", "Butter" to "4.75")
        val sketch = ReceiptSketch().apply { prices.forEach { (name, price) -> item(name, price) } }.item("TOTAL", "12.20").item("CARD", "12.20")
        assertEquals(prices.map { it.first }, lines(sketch).map { it.name })
        assertEquals(true, sketch.parse()?.addsUp)

        val reduced = ReceiptSketch().item("Spaghetti", "1.00").item("Tomatoes", "1.50").item("Store coupon", "-0.50").item("Onions", "0.50")
            .item("Chicken", "2.50").item("Bread", "1.45").item("TOTAL", "6.45")
        assertEquals(listOf(100L, 100L, 50L, 250L, 145L), lines(reduced).map { it.totalCents })

        val last = ReceiptSketch().item("Bread", "1.00").item("Milk", "1.50").item("Cheese", "2.00").item("Ham", "4.50").item("TOTAL", "9.00").item("CARD", "9.00")
        assertEquals("the total counts it", listOf("Bread", "Milk", "Cheese", "Ham"), lines(last).map { it.name })
    }

    @Test
    fun `a garbled subtotal above a garbled total is not an item either`() {
        val sketch = ReceiptSketch().item("Org Whole Omega-3", "8.78").item("Strawberries", "2.89").item("Mild Salsa", "1.99")
            .item("SIJBTOTM", "13.66").item("TQTM", "13.66").item("Debit Card", "13.66")
        assertEquals(listOf("Org Whole Omega-3", "Strawberries", "Mild Salsa"), lines(sketch).map { it.name })
    }

    @Test
    fun `payment rows are not items when the totals above them were not read`() {
        val sketch = ReceiptSketch()
            .item("ORG BELLAS", "6.99")
            .item("AVOCADOS", "5.99")
            .item("SUBTOTAL", "")
            .item("Loyalty points earned", "12.00")
            .item("Change", "0.00")
        assertEquals(listOf(line("ORG BELLAS", 699), line("AVOCADOS", 599)), lines(sketch))
        val noLabels = ReceiptSketch().item("ORG BELLAS", "6.99").item("AVOCADOS", "5.99").item("Change", "0.00")
        assertEquals(listOf(line("ORG BELLAS", 699), line("AVOCADOS", 599)), lines(noLabels))
    }

    @Test
    fun `a column heading does not take the price of an item whose name was not read`() {
        val sketch = ReceiptSketch()
            .row(4 to "Description", 34 to "7.99")
            .item("Red Onions", "1.99")
            .item("Plain Bagels", "1.89")
            .item("3 ITEMS", "11.87")
        assertEquals(listOf(line("Red Onions", 199), line("Plain Bagels", 189)), lines(sketch))
    }

    // Never inventing a price

    @Test
    fun `a name without a price and a price without a name are left out`() {
        val sketch = ReceiptSketch()
            .item("CABBAGE HEAD GREEN EACH", "$")
            .item("MILK LACTOSE FREE HG WHO", "")
            .item("YOGURT UNSWEETENED PLAIN", "$4.99")
            .item("CAULIFLOWER EACH", "$2.")
            .item("ONIONS RED ORG 2 LB", "$3.99")
            .item("", "$6.99")
            .item("MUSHROOM RISOTTO", "$3.99")
        assertEquals(
            listOf(line("YOGURT UNSWEETENED PLAIN", 499), line("ONIONS RED ORG 2 LB", 399), line("MUSHROOM RISOTTO", 399)),
            lines(sketch),
        )
    }

    @Test
    fun `a price stuck to stray letters is kept only when the receipt adds up`() {
        fun sketch(subtotal: String) = ReceiptSketch()
            .item("Tomato Sauce", "0.48")
            .item("Diced Tomatoes", "wonb0.87n")
            .item("Asian Sauces", "3.49")
            .item("Sub Total", subtotal)
        assertEquals(listOf(48L, 87L, 349L), lines(sketch("4.84")).map { it.totalCents })
        assertEquals(listOf(48L, 349L), lines(sketch("14.84")).map { it.totalCents })
    }

    @Test
    fun `a missing dollar sign may have been read as a digit`() {
        fun sketch(total: String) = ReceiptSketch()
            .item("PLANTAIN CHIPS", "$1.99")
            .item("COFFEE BLAST ICE CREAM", "84.99")
            .item("DARK CHOCOLATE THINS NO", "$2.99")
            .item("Balance to pay", total)
        assertEquals(listOf(199L, 299L), lines(sketch("$9.97")).map { it.totalCents })
        assertEquals(listOf(199L, 8499L, 299L), lines(sketch("$89.97")).map { it.totalCents })
    }

    @Test
    fun `a total that contradicts subtotal and tax by one lookalike digit is withheld`() {
        val sketch = ReceiptSketch()
            .item("ORG BELLAS", "6.99")
            .item("AVOCADOS", "5.99")
            .item("SUBTOTAL", "12.98")
            .item("TAX", "0.80")
            .item("TOTAL", "13.76")
        val receipt = checkNotNull(sketch.parse())
        assertEquals(1298L, receipt.subtotalCents)
        assertNull(receipt.taxCents)
        assertNull(receipt.totalCents)
        assertEquals(true, receipt.addsUp)
    }

    @Test
    fun `a missing line shows as a receipt that does not add up`() {
        val sketch = ReceiptSketch()
            .item("ORG BELLAS", "6.99")
            .item("AVOCADOS", "")
            .item("FIGS", "6.99")
            .item("SUBTOTAL", "19.97")
        assertEquals(false, sketch.parse()?.addsUp)
    }

    // What is a receipt

    @Test
    fun `something that is not a receipt gives nothing`() {
        assertNull(ReceiptParser.parse(OcrFrame(800, 600, emptyList())))
        assertNull(ReceiptSketch().row(4 to "Ingredients: wheat flour, water").row(4 to "salt, yeast").parse())
        assertNull(ReceiptSketch().item("Italian Roast Coffee", "8.99").parse())
    }

    @Test
    fun `the bottom of a long receipt counts even with no items on it`() {
        val receipt = ReceiptSketch().item("TAX", "0.80").item("TOTAL", "13.78").parse()
        assertNotNull(receipt)
        assertEquals(1378L, receipt?.totalCents)
    }
}
