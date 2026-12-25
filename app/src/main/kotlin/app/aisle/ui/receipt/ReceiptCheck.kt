package app.aisle.ui.receipt

import app.aisle.core.CartMath
import app.aisle.core.MultiBuy
import app.aisle.core.PricedItem
import app.aisle.core.receipt.CartEntry
import app.aisle.core.receipt.PriceDifference
import app.aisle.core.receipt.Receipt
import app.aisle.core.receipt.ReceiptLine
import app.aisle.core.receipt.ReceiptMatcher
import app.aisle.core.receipt.ReceiptReport

/** What the check needs to know about something on the list. */
data class Expected(
    val id: Long,
    val name: String,
    val quantity: Int,
    val priceCents: Long?,
    val offer: MultiBuy?,
    val isFromLastTime: Boolean,
    val inTrolley: Boolean,
) {
    val hasPrice get() = priceCents != null || offer != null

    /** What it should cost is partly a guess. An offer is always from this trip, so where it covers everything nothing is. */
    val costsAsLastTime get() = isFromLastTime && (offer == null || quantity % offer.quantity != 0)
    fun toEntry() = CartEntry(id, name, quantity, priceCents, offer)
}

fun checkReceipt(receipt: Receipt, list: List<Expected>): ReceiptCheck {
    val (trolley, waiting) = list.partition { it.inTrolley }
    val byId = list.associateBy { it.id }
    val report = ReceiptMatcher.match(trolley.map { it.toEntry() }, receipt)
    val (certain, doubtful) = report.differences.partition { it.certain && !byId.getValue(it.entry.id).costsAsLastTime }

    // An amount taken off for an offer is no thing that could be on a list.
    val unknown = report.notInCart.filter { it.totalCents >= 0 }
    val forgotten = ReceiptMatcher.match(waiting.map { it.toEntry().copy(priceCents = null, multiBuy = null) }, Receipt(unknown, null, null, null))
        .matches.filter { it.certain }.map { it.line }
    val totals = CartMath.totals(trolley.map { PricedItem(it.quantity, it.priceCents, it.offer, inCart = true) }, null)

    fun difference(d: PriceDifference) = Difference(
        name = d.entry.name, nameOnReceipt = d.line.name, quantity = d.line.quantity, chargedCents = d.line.totalCents,
        expectedCents = d.expectedCents, isFromLastTime = byId.getValue(d.entry.id).costsAsLastTime,
        lineIndex = receipt.lines.indexOf(d.line).takeIf { it >= 0 },
    )
    return ReceiptCheck(
        comparison = when {
            trolley.isEmpty() -> Comparison.NOTHING_IN_TROLLEY
            trolley.none { it.hasPrice } -> Comparison.NO_PRICES
            else -> Comparison.DONE
        },
        lines = receipt.lines,
        totalCents = receipt.totalCents ?: receipt.subtotalCents,
        trolleyCents = totals.inCartCents,
        trolleyWithoutPrice = totals.inCartWithoutPrice,
        mismatch = if (receipt.addsUp != false) null else {
            Mismatch(receipt.lines.sumOf { it.totalCents }, receipt.subtotalCents ?: (receipt.totalCents!! - (receipt.taxCents ?: 0)))
        },
        overcharged = certain.filter { it.differenceCents > 0 }.map(::difference),
        undercharged = certain.filter { it.differenceCents < 0 }.map(::difference),
        worthChecking = doubtful.map(::difference),
        pricesMatched = report.matches.count { m -> byId.getValue(m.entry.id).hasPrice && report.differences.none { it.entry.id == m.entry.id } },
        foundWithoutPrice = report.matches.filter { !byId.getValue(it.entry.id).hasPrice }.map { Found(it.entry.name, it.line) },
        notOnReceipt = report.notOnReceipt.map { it.name },
        notTicked = forgotten,
        notOnList = unknown.minusEach(forgotten),
        toSave = pricesIn(report, receipt.addsUp, byId),
        stillOnList = waiting.size,
    )
}

/** Unlike `minus`, takes away one line for each and not all that are equal. */
private fun List<ReceiptLine>.minusEach(others: List<ReceiptLine>): List<ReceiptLine> = toMutableList().apply { others.forEach { remove(it) } }

/** Single prices that can be relied on: the item is certain, and so is what was charged for it. */
private fun pricesIn(report: ReceiptReport, addsUp: Boolean?, byId: Map<Long, Expected>): List<PriceToSave> = report.matches.mapNotNull { match ->
    val expected = byId.getValue(match.entry.id)
    val difference = report.differences.find { it.entry.id == match.entry.id }
    val line = match.line
    val each = (line.totalCents / line.quantity).takeIf { line.totalCents > 0 && line.totalCents % line.quantity == 0L }
    when {
        !match.certain -> null
        expected.hasPrice && difference == null -> (expected.priceCents ?: return@mapNotNull null).let { PriceToSave(expected.id, it, keepsOffer = true) }
        each == null -> null
        addsUp == true || difference?.certain == true || !expected.hasPrice && addsUp == null -> PriceToSave(expected.id, each, keepsOffer = false)
        else -> null
    }
}
