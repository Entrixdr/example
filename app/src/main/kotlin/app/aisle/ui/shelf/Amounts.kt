package app.aisle.ui.shelf

import app.aisle.core.Dimension
import app.aisle.core.MultiBuy
import app.aisle.core.PackSize
import app.aisle.core.SizeUnit
import app.aisle.core.UnitPrice
import app.aisle.core.formatCents
import kotlin.math.roundToLong

/** "46p", as on a shelf tag. From one pound up, and where there is no such short form, "£1.25". */
fun shortMoney(cents: Long, symbol: String): String = small(cents.toDouble(), symbol) ?: formatCents(cents, symbol)

/** "45.8p per 100 g", "£1.25 per 100 g", "52p each". */
fun unitPriceText(price: UnitPrice, symbol: String): String {
    val amount = small(price.cents, symbol) ?: formatCents(price.cents.roundToLong(), symbol)
    if (price.dimension == Dimension.COUNT) return "$amount each"
    val per = if (price.per == 1.0) "" else plain(price.per) + " "
    return "$amount per $per${price.unit.label}"
}

private fun small(cents: Double, symbol: String): String? {
    val sign = when (symbol) {
        "£" -> "p"
        "€" -> "c"
        else -> return null
    }
    val tenths = (cents * 10).roundToLong()
    if (cents < 0 || tenths >= 1000) return null
    return (if (tenths % 10 == 0L) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}") + sign
}

/** "500 g", "1 kg", "6 x 330 ml", "12 pack". */
fun sizeText(size: PackSize): String = when {
    size.unit == SizeUnit.G && size.amount >= 1000 -> sizeText(size.copy(amount = size.amount / 1000, unit = SizeUnit.KG))
    size.unit == SizeUnit.ML && size.amount >= 1000 -> sizeText(size.copy(amount = size.amount / 1000, unit = SizeUnit.L))
    size.unit != SizeUnit.COUNT -> (if (size.packs > 1) "${size.packs} x " else "") + "${plain(size.amount)} ${size.unit.label}"
    size.baseAmount == 1.0 -> "single"
    else -> "${plain(size.baseAmount)} pack"
}

private fun plain(x: Double): String {
    val hundredths = (x * 100).roundToLong()
    return if (hundredths % 100 == 0L) (hundredths / 100).toString() else (hundredths / 100.0).toString()
}

/** "3 for £10.00". */
fun offerText(offer: MultiBuy, symbol: String): String = "${offer.quantity} for ${formatCents(offer.totalCents, symbol)}"

/** "3 for 2", where the third is free. */
fun countOfferText(quantity: Int, paidFor: Int): String = "$quantity for $paidFor"

private val PRICE = Regex("""[£€$]?\s*(\d{1,5})(?:[.,](\d{0,2}))?""")
private val PENCE = Regex("""(\d{1,3})\s*[pc]""")

/** What the user typed, "2.50", "2,5" or "99p". Null when it is not a price. */
fun parsePrice(text: String): Long? {
    val typed = text.trim().lowercase()
    PENCE.matchEntire(typed)?.let { return it.groupValues[1].toLong() }
    val (whole, part) = PRICE.matchEntire(typed)?.destructured ?: return null
    return whole.toLong() * 100 + part.padEnd(2, '0').toLong()
}

/** For a price field, without the currency. */
fun priceInput(cents: Long?): String = cents?.let { formatCents(it, "") }.orEmpty()
