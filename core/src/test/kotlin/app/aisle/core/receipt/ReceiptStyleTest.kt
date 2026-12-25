package app.aisle.core.receipt

import org.junit.Assert.assertEquals
import org.junit.Test

/** Whole receipts typed from photos that have no recognizer output, laid out on tilted paper. */
class ReceiptStyleTest {

    @Test
    fun `Costco receipt with repeated items, code discounts and a deposit`() {
        val sketch = ReceiptSketch(slope = -0.02)
        fun e(text: String, price: String) = sketch.row(0 to "E", (17 - text.substringBefore(' ').length) to text, 36 to price)
        fun off(codes: String, price: String) = sketch.row(0 to "E", 2 to codes, 36 to price)
        sketch.row(12 to "SELF-CHECKOUT")
        e("2852 BLACK GRAPE", "7.99")
        e("121288 ORG BELLAS", "6.99")
        e("2534 CHERRIES", "8.99")
        e("1847072 ALVARADO ST", "8.99")
        e("1875256 PE GRANOLA", "10.99")
        off("0000382544 / 1875256", "3.00-")
        e("1875256 PE GRANOLA", "10.99")
        off("0000382544 / 1875256", "3.00-")
        e("1202791 KS ORG WALNU", "11.59")
        e("1491866 PUMPKIN SEED", "10.79")
        off("0000383302 / 1491866", "2.80-")
        e("24587 ORG ROMAINE", "6.99")
        e("25595 COCKTAIL TOM", "5.99")
        e("9158 HAMI MELON", "4.99")
        e("1937273 LAOBAN CHIX", "11.99")
        e("1792879 POM JUICE", "9.69")
        off("0000383179 / 1792879", "3.00-")
        off("8700000000 CA REDEMP VA", "0.10")
        e("40538 BLACK COD", "10.97")
        e("16783 SHRIMP", "12.16")
        e("1931570 CKNSSGBURITO", "15.99")
        e("1477967 BABY DILL", "5.49")
        e("1059995 ORG GRN GRPS", "8.49")
        e("647465 AVOCADOS", "8.99")
        e("1268247 ORG 2% MILK", "12.89")
        e("7113 LYCHEE", "6.99")
        e("2619 ORG BANANAS", "2.49")
        e("1018249 ORG ATAULFO", "7.99")
        sketch.row(9 to "SUBTOTAL", 35 to "197.72")
            .row(9 to "TAX", 36 to "0.00")
            .row(4 to "**** TOTAL", 35 to "197.72")
            .blank(4.0)
            .row(9 to "Visa", 35 to "197.72")
            .row(9 to "CHANGE", 36 to "0.00")
            .row(1 to "TOTAL NUMBER OF ITEMS SOLD =", 36 to "23")
            .row(1 to "INSTANT SAVINGS", 33 to "$ 11.80")
        assertEquals(
            Receipt(
                lines = listOf(
                    line("BLACK GRAPE", 799), line("ORG BELLAS", 699), line("CHERRIES", 899), line("ALVARADO ST", 899),
                    line("PE GRANOLA", 799), line("PE GRANOLA", 799), line("KS ORG WALNU", 1159),
                    line("PUMPKIN SEED", 799), line("ORG ROMAINE", 699), line("COCKTAIL TOM", 599),
                    line("HAMI MELON", 499), line("LAOBAN CHIX", 1199), line("POM JUICE", 669), line("CA REDEMP VA", 10),
                    line("BLACK COD", 1097), line("SHRIMP", 1216), line("CKNSSGBURITO", 1599), line("BABY DILL", 549),
                    line("ORG GRN GRPS", 849), line("AVOCADOS", 899), line("ORG 2% MILK", 1289), line("LYCHEE", 699),
                    line("ORG BANANAS", 249), line("ORG ATAULFO", 799),
                ),
                subtotalCents = 19772, taxCents = 0, totalCents = 19772,
            ),
            sketch.parse(),
        )
    }

    @Test
    fun `Trader Joe's receipt with quantity rows, a taxed item and no subtotal`() {
        val sketch = ReceiptSketch(slope = 0.012)
            .row(9 to "SALE TRANSACTION")
            .blank()
            .item("ORGANIC SOY BEVERAGE ORI", "$2.29")
            .row(2 to "T HAND SOAP BERGAMOT AND V", 34 to "$3.99")
            .item("A-MANDARIN DEKOPON 2LB B", "$5.49")
            .item("MACADAMIAS DRY ROASTED &", "$7.99")
            .item("EGGPLANT EACH", "$1.59")
            .item("GRAPES GREEN SEEDLESS OR", "$5.99")
            .item("MILK ORGANIC HALF GALLON", "$3.99")
            .item("CHICKEN GYOZA", "$3.99")
            .item("PANCAKE THAI COCONUT - K", "$3.79")
            .item("MUSHROOM RISOTTO", "$3.99")
            .item("RISOTTO SEMPLICE", "$3.99")
            .item("GINT BKD BEANS IN TOMATO", "$3.98").row(3 to "2 @ $1.99")
            .item("BURRITO BREAKFAST CHICKE", "$8.98").row(3 to "2 @ $4.49")
            .item("TARTAR SAUCE SQUEEZE", "$3.49")
            .item("NEW ENGLAND CLAM CHOWDER", "$4.99")
            .item("SMOKED OYSTERS IN OLIVE", "$3.99")
            .item("TURKEY CLUB WRAP", "$5.49")
            .item("CHICKEN & CHEESE TAMALES", "$3.99")
            .item("AVOCADO BAG HASS TEENY T", "$3.99")
            .item("SAUSAGE CHICKEN JALAPENO", "$4.29")
            .item("ORG NO SALT WHITE TORTIL", "$3.99")
            .item("POTATO CHIPS BUTTER GARL", "$2.99")
            .item("SPANISH TAPAS SAMPLER", "$5.49")
            .blank()
            .row(12 to "Tax:", 18 to "$3.99 @ 9.125%", 34 to "$0.36")
            .blank()
            .row(1 to "Items in Transaction:25")
            .row(1 to "Balance to pay", 32 to "$103.11")
            .row(1 to "VISA", 32 to "$103.11")
        val receipt = checkNotNull(sketch.parse())
        assertEquals(23, receipt.lines.size)
        assertEquals(line("HAND SOAP BERGAMOT AND V", 399), receipt.lines[1])
        assertEquals(line("GINT BKD BEANS IN TOMATO", 398, 2), receipt.lines[11])
        assertEquals(line("BURRITO BREAKFAST CHICKE", 898, 2), receipt.lines[12])
        assertEquals(36L, receipt.taxCents)
        assertEquals(10311L, receipt.totalCents)
        assertEquals(true, receipt.addsUp)
    }

    @Test
    fun `receipt with quantity, unit price and amount columns, and offers taken off after the total`() {
        val sketch = ReceiptSketch(slope = -0.01)
        fun e(count: Int, name: String, unit: String, amount: String) =
            sketch.row(2 to "$count $name", 26 to unit, 34 to amount)
        sketch.row(1 to "QTY DESCRIPTION", 26 to "PRICE", 34 to "AMOUNT")
        e(1, "ANDREX TOILET TISSUE", "£6.95", "£6.95 A")
        e(1, "M WHOLE CHICKEN", "£5.00", "£5.00 F")
        e(2, "M CHOCOLATE SUNDAE", "E1.30", "E2.60 F")
        e(1, "M LEMONS", "£0.30", "£0.30 F")
        sketch.row(2 to "2 PEPSI MAX 8 PACK", 26 to "£4.00 £8.00 A")
            .row(3 to "TOTAL", 33 to "£22.85")
            .row(3 to "Fruit Offer 00000000", 33 to "-£1.20")
            .row(3 to "BALANCE DUE", 33 to "£21.65")
            .row(3 to "Card", 33 to "£21.65")
        val receipt = checkNotNull(sketch.parse())
        assertEquals(
            Receipt(
                listOf(
                    line("ANDREX TOILET TISSUE", 695), line("M WHOLE CHICKEN", 500), line("M CHOCOLATE SUNDAE", 260, 2),
                    line("M LEMONS", 30), line("PEPSI MAX 8 PACK", 800, 2),
                ),
                subtotalCents = 2285, taxCents = null, totalCents = 2165,
            ),
            receipt,
        )
        assertEquals(true, receipt.addsUp)
    }

    @Test
    fun `receipt with the quantity on the item's own row`() {
        val sketch = ReceiptSketch()
            .item("Southern Fried Tenders 305g", "2.59 A").row(9 to "15% off coupon", 34 to "-0.39")
            .row(4 to "Sparkling Water", 22 to "2 x £0.39", 34 to "0.78 B")
            .row(4 to "Pro Caram Flapjacks 2 x £2.39", 34 to "4.78 B")
            .item("Red Apples 0081329", "1.24 A").row(6 to "0.624 kg @ £1.99/kg")
            .item("TOTAL", "9.00")
        val receipt = checkNotNull(sketch.parse())
        assertEquals(
            listOf(
                line("Southern Fried Tenders 305g", 220), line("Sparkling Water", 78, 2),
                line("Pro Caram Flapjacks", 478, 2), line("Red Apples 0.624 kg", 124),
            ),
            receipt.lines,
        )
        assertEquals(true, receipt.addsUp)
    }

    @Test
    fun `receipt with quantity rows above the items`() {
        val sketch = ReceiptSketch(slope = 0.01)
            .row(20 to "GBP")
            .item("297252 MOSER ROTH 125G", "2.49 B")
            .item("310513 SUNFLOWER/SEED MIX", "1.15 A")
            .row(2 to "2 x", 20 to "0.99")
            .item("496633 BAKING NUTS", "1.98 A")
            .item("339791 CARROT 1KG", "0.69 A")
            .row(2 to "2 x", 20 to "0.99")
            .item("339768 BRAEBURN APPLES", "1.98 A")
            .item("384094 CASHEWS", "1.79 A")
            .item("T o t a l", "10.08")
        val receipt = checkNotNull(sketch.parse())
        assertEquals(
            listOf(
                line("MOSER ROTH 125G", 249), line("SUNFLOWER/SEED MIX", 115), line("BAKING NUTS", 198, 2),
                line("CARROT 1KG", 69), line("BRAEBURN APPLES", 198, 2), line("CASHEWS", 179),
            ),
            receipt.lines,
        )
        assertEquals(true, receipt.addsUp)
    }

    @Test
    fun `steeply tilted Costco receipt with stray flag letters keeps every price on its row`() {
        for (slope in listOf(-0.06, -0.045, 0.045)) {
            val sketch = ReceiptSketch(slope)
            fun e(text: String, price: String, flag: String = "") =
                sketch.row(0 to "E", (17 - text.substringBefore(' ').length) to text, 34 to price, 40 to flag)
            e("121288 ORG BELLAS", "6.99")
            e("1594072 A2YOGURT", "8.99")
            e("251680 ORG RASPBERY", "8.49")
            e("904984 ORG STRWBRRY", "11.99")
            e("1481822 ALLEGRA 110", "38.49", "A")
            e("1826117 RN PROBIOTIC", "34.99", "A")
            sketch.row(2 to "0000372927 /1826117", 34 to "15.00-A")
            e("1465518 SUJA GINGER", "12.99")
            sketch.row(0 to "E", 2 to "0000372112 / 1465518", 35 to "4.00-")
            sketch.row(0 to "E", 2 to "0600000000 CA REDEMP VA", 35 to "0.30")
            e("13752 FIGS", "6.99")
            sketch.row(9 to "SUBTOTAL", 33 to "111.22").row(9 to "TAX", 35 to "4.68").row(4 to "**** TOTAL", 33 to "115.90")
            val receipt = checkNotNull(sketch.parse())
            assertEquals(
                "slope $slope",
                Receipt(
                    listOf(
                        line("ORG BELLAS", 699), line("A2YOGURT", 899), line("ORG RASPBERY", 849), line("ORG STRWBRRY", 1199),
                        line("ALLEGRA 110", 3849), line("RN PROBIOTIC", 1999), line("SUJA GINGER", 899),
                        line("CA REDEMP VA", 30), line("FIGS", 699),
                    ),
                    11122, 468, 11590,
                ),
                receipt,
            )
        }
    }

    @Test
    fun `an offer across several items is a line of its own, not a cheaper last item`() {
        for (offer in listOf("Multi-save", "Multibuy", "Meal Deal", "3 for £5.00", "Any 3 for £4", "Mix & Match", "Fruit Offer")) {
            val sketch = ReceiptSketch()
                .item("Chicken Wrap", "£3.25 A").item("Ready Salted Crisps", "£1.10 B").item("Still Water 500ml", "£0.85 B")
                .item(offer, "-£1.20")
                .item("Wheaten Bread", "£1.49 <").item("Washing Up Liquid", "£1.15 *")
                .item("TOTAL", "£6.64")
            val receipt = checkNotNull(sketch.parse())
            assertEquals(
                offer,
                listOf(
                    line("Chicken Wrap", 325), line("Ready Salted Crisps", 110), line("Still Water 500ml", 85), line(offer, -120),
                    line("Wheaten Bread", 149), line("Washing Up Liquid", 115),
                ),
                receipt.lines,
            )
            assertEquals(offer, true, receipt.addsUp)
        }
    }

    @Test
    fun `a member price or reduction under an item still comes off that item`() {
        val sketch = ReceiptSketch()
            .item("Semi Skimmed Milk 2L", "£1.65").item("Cc £1.45", "-£0.20")
            .item("Turkey Mince", "£4.00").item("Reduced to clear", "-£1.00")
            .item("TOTAL", "£4.45")
        assertEquals(listOf(line("Semi Skimmed Milk 2L", 145), line("Turkey Mince", 300)), checkNotNull(sketch.parse()).lines)
    }
}
