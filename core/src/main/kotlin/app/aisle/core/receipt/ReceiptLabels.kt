package app.aisle.core.receipt

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

internal enum class RowKind {
    SUBTOTAL, TAX, TOTAL_TAX,
    /** British and Irish prices include VAT, so what these rows say is never added to anything. */
    VAT_TABLE,
    TOTAL, TENDER, HEADING_OR_COUNT, REGULAR_PRICE, DISCOUNT, OTHER,
}

private val SUBTOTALS = setOf("SUBTOTAL", "NETSUBTOTAL", "MERCHANDISESUBTOTAL", "SUBTTL")
private val BEFORE_OFFERS = Regex("(SUB)?(TOTAL|BALANCE)BEF[OC]RE.*")
private val TOTALS = setOf(
    "TOTAL", "TOTALDUE", "TOTALSALE", "TOTALAMOUNT", "TOTALAMOUNTDUE", "TOTALTOPAY", "TOTALPURCHASE", "GRANDTOTAL",
    "ORDERTOTAL", "AMOUNTDUE", "AMOUNTTOPAY", "BALANCE", "BALANCEDUE", "BALANCETOPAY",
)
private val TENDERS = setOf(
    "VISA", "MASTERCARD", "AMEX", "DISCOVER", "DEBIT", "DEBITCARD", "CREDIT", "CREDITCARD", "CARD", "EBT", "PAYMENT",
    "VISADEBIT", "VISACREDIT", "DEBITTEND", "CREDITTEND", "CASH", "CASHTEND", "CHANGE", "CHANGEDUE", "CREDITDEBIT",
    "DEBITCREDIT", "CARDSALE", "CARDSALES", "CARDPAYMENT", "MAESTRO", "CONTACTLESS", "APPLEPAY", "GOOGLEPAY",
)
private val TENDERED = Regex("(.*TENDERED|(CARD|VISA|DEBIT|CREDIT|MASTERCARD|CONTACTLESS).*(SALES?|PAYMENT|PAID))[A-Z]{0,3}")
private val VAT_WORD = Regex("\\bVAT\\b", RegexOption.IGNORE_CASE)
private val RATE_TABLE = Regex("\\d\\s?%.*(\\bNET\\b|NET\\d|\\bGROSS\\b)|^[A-Z*]\\s?\\d{1,2}[.,]\\d{1,2}\\s?%[\\d\\s.,£€]*$", RegexOption.IGNORE_CASE)
private val TAX = Regex("([A-Z]|SALES|STATE|LOCAL|CITY|COUNTY|FOOD|STATESALES)?TAX(ES|ABLE)?[A-Z]?|HST|GST|PST|GSTHST")
private val TOTAL_TAX = setOf("TOTALTAX", "TOTALSALESTAX", "TAXTOTAL")
private val HEADING_OR_COUNT =
    Regex(".*(ITEMSIN|ITEMSSOLD|NUMBEROFITEMS|ITEMCOUNT|TOTALITEMS).*|ITEMS?|(QTY|QUANTITY|ITEM|DESCRIPTION){1,3}(EACH|UNIT|PRICE|AMOUNT|TOTAL)*")
private val COUNT_BEFORE_LABEL = Regex("^ITEMS?(?=TOTAL|BALANCE|AMOUNT)")
private val REGULAR_PRICE = Regex("(REG|REGULAR|ORIGINAL|WAS|LIST)PRICE")
private val DISCOUNT_WORDS = listOf("DISCOUNT", "COUPON", "SAVINGS", "SAVED", "PROMOTION", "MARKDOWN")
private val REDUCTION = Regex(
    "%|\\b(SAV(E|ING)|OFF|DISC|REDUC|REDUCED|REDUCTION|PROMO|OFFER|DEAL|VOUCHER|MEMBER|CLUBCARD|NECTAR|LIDL PLUS|LOYALTY|REFUND|PRICE|CC)\\b",
)

/** Words that say why something was taken off, as opposed to the name of a product with a stray mark after its price. */
internal fun namesAReduction(text: String): Boolean = REDUCTION.containsMatchIn(text.uppercase())

private val COUNTED_OFFER = Regex("\\b\\d{1,2}\\s?FOR\\s?.?\\s?(\\d{1,3})(?:[.,](\\d{2}))?\\b")

/** What "3 for £10" asks for the lot, in cents. */
internal fun offerPrice(text: String): Long? = COUNTED_OFFER.find(text.uppercase())?.let { m ->
    m.groupValues[1].toLong() * 100 + (m.groupValues[2].toLongOrNull() ?: 0)
}

/** "T0TAL": a nought between letters is an O. */
private fun plain(text: String) = text.uppercase().replace(NOUGHT_IN_WORD, "O")
private val NOUGHT_IN_WORD = Regex("(?<=[A-Z])0(?=[A-Z])")

private val SHARED_OFFER = Regex(
    "MULTI-?\\s?(SAVE|BUY)|MEAL\\s?DEAL|\\bOFFER|\\bBUNDLE|MIX\\s?(&|AND|N)\\s?MATCH|\\b(ANY\\s)?\\d{1,2}\\sFOR\\b|\\bANY\\s\\d|" +
        "\\bBUY\\s(\\d|ONE|TWO|ANY)\\b|\\bBOGOF\\b|\\bCHEAPEST\\b|\\b(2ND|SECOND)\\b|\\bREFUND\\b",
)

/** An offer earned by several items together or a refund, so no one item can be said to have cost less. */
internal fun isSharedOffer(text: String): Boolean = SHARED_OFFER.containsMatchIn(plain(text))

private const val SAVINGS_SUMMED = "\\b(TOTAL (\\w+ )?|YOU |YOUR )(SAVED|SAVINGS?|DISCOUNTS?)\\b"
private val WHOLE_SHOP = Regex(
    "\\b(SHOP|SHOPPING|BASKET|SPEND)\\b|\\bVOUCHER|\\b(STAFF|COLLEAGUE|STUDENT|POINTS)\\b|$SAVINGS_SUMMED|" +
        "(?<![\\d.,])[£$€]?\\s?\\d+(?:[.,]\\d{2})?\\s?OFF\\s?[£$€]?\\s?\\d",
)

/** Money off everything that was bought. */
internal fun isForWholeShop(text: String): Boolean = WHOLE_SHOP.containsMatchIn(plain(text))

private val SUM_OF_SAVINGS = Regex(SAVINGS_SUMMED)

internal fun isSumOfSavings(text: String): Boolean = SUM_OF_SAVINGS.containsMatchIn(plain(text))

/** [cents] is what the row takes off or adds, null when that was not read. */
internal fun kindOf(text: String, cents: Long? = null): RowKind {
    val words = text.uppercase().split(' ').filter { w -> w.any { it.isLetter() } }.map { w ->
        w.map { DIGIT_TO_LETTER[it] ?: it }.filter { it.isLetter() }.joinToString("")
    }
    val label = words.joinToString("").replace(COUNT_BEFORE_LABEL, "")
    return when {
        label.isEmpty() -> RowKind.OTHER
        BEFORE_OFFERS.matches(label) -> RowKind.SUBTOTAL
        VAT_WORD.containsMatchIn(text) || RATE_TABLE.containsMatchIn(text) -> RowKind.VAT_TABLE
        HEADING_OR_COUNT.matches(label) -> RowKind.HEADING_OR_COUNT
        REGULAR_PRICE.matches(label) -> RowKind.REGULAR_PRICE
        words.any { w -> DISCOUNT_WORDS.any { w.removeSuffix("S") == it.removeSuffix("S") } } -> RowKind.DISCOUNT
        // "HAM SHAVINGS" and "VISCOUNT" are close too, but they cost something.
        (cents == null || cents < 0) && words.any { w -> DISCOUNT_WORDS.any { near(w, it) } } -> RowKind.DISCOUNT
        SUBTOTALS.any { near(label, it) } -> RowKind.SUBTOTAL
        TOTAL_TAX.any { near(label, it) } -> RowKind.TOTAL_TAX
        TAX.matches(label) -> RowKind.TAX
        TOTALS.any { near(label, it) } -> RowKind.TOTAL
        label in TENDERS || TENDERED.matches(label) -> RowKind.TENDER
        else -> RowKind.OTHER
    }
}

private val DIGIT_TO_LETTER = mapOf('0' to 'O', '1' to 'I', '5' to 'S', '8' to 'B', '6' to 'G')

private fun near(read: String, label: String): Boolean {
    val allowed = when {
        label.length >= 8 -> 2
        label.length >= 5 -> 1
        else -> 0
    }
    return abs(read.length - label.length) <= allowed && editDistance(read, label) <= allowed
}

internal fun editDistance(a: String, b: String): Int {
    var previous = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val current = IntArray(b.length + 1)
        current[0] = i
        for (j in 1..b.length) {
            val swap = previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
            current[j] = min(swap, min(previous[j], current[j - 1]) + 1)
        }
        previous = current
    }
    return previous[b.length]
}

/** "2 @ $4.49", "2 x 4.39", "3 @ 2/$5.00", "0.64 lb @ $1.49/lb" or a unit price alone. */
internal data class QuantityRow(
    /** Null when only a unit price was read, so the item's own price has to tell. */
    val count: Int?,
    /** "0.64 lb" for something sold by weight; [count] is 1 then. */
    val weight: String?,
    /** What the item should cost before discounts. Null when no single price was read. */
    val expectedCents: Long?,
    val unitCents: Long?,
    /** False when the "@" was read as something else, so only the arithmetic can tell what this is. */
    val sure: Boolean,
) {
    fun explains(cents: Long): Boolean = when {
        expectedCents != null -> abs(expectedCents - cents) <= if (weight != null) 1 else 0
        count == null && unitCents != null -> impliedCount(cents, unitCents)?.let { it > 1 } == true
        else -> false
    }
}

/** How many at [unitCents] make [cents], if that comes out even and could be a shopper's number. */
internal fun impliedCount(cents: Long, unitCents: Long): Int? =
    if (unitCents > 0 && cents % unitCents == 0L) (cents / unitCents).toInt().takeIf { it in 1..24 } else null

private const val AMOUNT = "(?:[$£€]|\\p{L})?\\s?(\\d{1,4})\\s?[.,]\\s?(\\d{2})"
private val COUNTED = Regex("^(\\d{1,2})(?:[.,]0{1,3})?\\s?([@xX\u00d7©®]|[QGOaeo0])\\s?(?:(\\d{1,2})\\s?(?:/|[Ff][Oo][Rr])\\s?)?$AMOUNT(?:\\s?(?:ea|EA|each|EACH))?(\\s\\S.*)?$")
private val UNIT_ONLY = Regex("^$AMOUNT$")
private val COUNT_ONLY = Regex("^(\\d{1,2})\\s?[xX\u00d7@]$")
private val WEIGHED = Regex("^(?:WT\\s)?(\\d{1,3})[.,](\\d{1,3})\\s?(lb|1b|Ib|kg|oz)s?\\s?.{0,3}?$AMOUNT\\s?(?:/\\s?\\S{1,3})?(?:\\s.{0,3})?$", RegexOption.IGNORE_CASE)

internal fun quantityRow(text: String): QuantityRow? {
    COUNT_ONLY.matchEntire(text)?.let { m ->
        val count = m.groupValues[1].toInt()
        return QuantityRow(count, null, null, null, sure = false).takeIf { count > 0 }
    }
    UNIT_ONLY.matchEntire(text)?.let { m ->
        return QuantityRow(null, null, null, m.groupValues[1].toLong() * 100 + m.groupValues[2].toLong(), sure = false)
    }
    COUNTED.matchEntire(text)?.let { m ->
        val count = m.groupValues[1].toInt()
        val price = m.groupValues[4].toLong() * 100 + m.groupValues[5].toLong()
        val per = m.groupValues[3].toIntOrNull() ?: 1
        if (count == 0 || per == 0) return null
        val total = (count * price).toDouble() / per
        val sure = m.groupValues[2][0] !in "QGOaeo0" && m.groupValues[6].isEmpty()
        return QuantityRow(count, null, total.roundToLong(), price.takeIf { per == 1 }, sure)
    }
    WEIGHED.matchEntire(text)?.let { m ->
        val (whole, part, unit, dollars, cents) = m.destructured
        val price = dollars.toLong() * 100 + cents.toLong()
        val total = "$whole.$part".toDouble() * price
        val label = if (unit.lowercase() in setOf("1b", "ib")) "lb" else unit.lowercase()
        return QuantityRow(1, "$whole.$part $label", total.roundToLong(), null, sure = true)
    }
    return null
}

/** An item row that also tells how many: "2 PEPSI MAX 4.00 | 8.00" or "Sparkling Water 2 x 0.39 | 0.78". */
internal data class CountedItem(val nameStart: Int, val nameWords: Int, val count: Int?, val unitCents: Long?)

private val COUNT_AFTER_NAME = Regex("^(.+?)\\s(\\d{1,2})\\s?[xX\u00d7@]\\s?$AMOUNT$")
private val UNIT_COLUMN = Regex("^(?:(\\d{1,2})\\s)?(.+?)\\s$AMOUNT$")

internal fun countedItem(text: String): CountedItem? {
    COUNT_AFTER_NAME.matchEntire(text)?.let { m ->
        val (name, count, whole, cents) = m.destructured
        return CountedItem(0, name.split(' ').size, count.toInt(), whole.toLong() * 100 + cents.toLong())
    }
    val (count, name, whole, cents) = UNIT_COLUMN.matchEntire(text)?.destructured ?: return null
    val start = if (count.isEmpty()) 0 else 1
    return CountedItem(start, name.split(' ').size, count.toIntOrNull(), whole.toLong() * 100 + cents.toLong())
}

internal fun closeCodes(a: String, b: String): Boolean =
    a == b || (min(a.length, b.length) >= 5 && editDistance(a, b) <= max(1, a.length / 7))
