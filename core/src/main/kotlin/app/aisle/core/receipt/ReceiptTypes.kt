package app.aisle.core.receipt

import app.aisle.core.MultiBuy

data class ReceiptLine(
    /** As printed, minus the price, codes and tax flags. */
    val name: String,
    val quantity: Int,
    /** What was charged for the whole line after discounts attached to it. */
    val totalCents: Long,
)

data class Receipt(
    val lines: List<ReceiptLine>,
    val subtotalCents: Long?,
    val taxCents: Long?,
    val totalCents: Long?,
) {
    /** Null when there is nothing to compare with. False suggests a misread or missing line. */
    val addsUp: Boolean? get() = (subtotalCents ?: totalCents?.let { it - (taxCents ?: 0) })?.let { expected ->
        lines.sumOf { it.totalCents } == expected
    }
}

data class CartEntry(
    val id: Long,
    val name: String,
    val quantity: Int,
    /** Expected single price. Null when the user never gave one. */
    val priceCents: Long?,
    val multiBuy: MultiBuy? = null,
)

data class PriceDifference(
    val entry: CartEntry,
    val line: ReceiptLine,
    val expectedCents: Long,
    /** Positive when charged more than expected. */
    val differenceCents: Long,
    /** False when the name match is uncertain; the UI says "worth checking" instead of "charged more". */
    val certain: Boolean,
)

data class ReceiptMatch(val entry: CartEntry, val line: ReceiptLine, val certain: Boolean)

data class ReceiptReport(
    val matches: List<ReceiptMatch>,
    /** Only non-zero differences, biggest overcharge first. */
    val differences: List<PriceDifference>,
    val notOnReceipt: List<CartEntry>,
    val notInCart: List<ReceiptLine>,
)
