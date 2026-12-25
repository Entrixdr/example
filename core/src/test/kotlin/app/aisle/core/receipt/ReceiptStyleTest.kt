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
}
