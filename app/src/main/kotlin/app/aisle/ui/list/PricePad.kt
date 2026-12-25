package app.aisle.ui.list

import app.aisle.core.MultiBuy
import app.aisle.data.ListItem
import kotlinx.serialization.Serializable

/** What saving the pad does. */
internal sealed interface PadResult {
    data class Price(val cents: Long) : PadResult

    /** [price] is what one costs without the offer, if that was typed as well. */
    data class Offer(val offer: MultiBuy, val price: Long? = null) : PadResult
    data object RemovePrice : PadResult
    data object RemoveOffer : PadResult
}

/**
 * The number pad that opens when something goes in the trolley. Digits fill in from the right, as on a till: 1 2 0 is
 * 1.20. An amount that was filled in and not typed behaves as if it were selected, so the next key replaces it.
 */
@Serializable
internal data class PricePad(
    val itemId: Long,
    val price: Long?,
    val isPriceTyped: Boolean = false,
    val isOffer: Boolean = false,
    val offerCount: Int = 2,
    val offerTotal: Long? = null,
    val isOfferTyped: Boolean = false,
) {
    val amount: Long? get() = if (isOffer) offerTotal else price
    val isTyped: Boolean get() = if (isOffer) isOfferTyped else isPriceTyped

    fun digit(digit: Int): PricePad {
        val next = (amount?.takeIf { isTyped } ?: 0) * 10 + digit
        return if (next > MOST_CENTS) this else typed(next)
    }

    fun erase(): PricePad = typed(amount?.takeIf { isTyped }?.div(10)?.takeIf { it > 0 })

    fun toggleOffer() = copy(isOffer = !isOffer)
    fun moreForOffer() = copy(offerCount = (offerCount + 1).coerceAtMost(MOST_FOR_OFFER))
    fun fewerForOffer() = copy(offerCount = (offerCount - 1).coerceAtLeast(2))

    /** Null when there is nothing to save. */
    fun result(item: ListItem): PadResult? {
        val cents = amount?.takeIf { it > 0 }
        return when {
            isOffer && cents != null -> PadResult.Offer(MultiBuy(offerCount, cents), price?.takeIf { isPriceTyped && it > 0 })
            isOffer -> PadResult.RemoveOffer.takeIf { item.multiBuy != null }
            cents != null -> PadResult.Price(cents)
            else -> PadResult.RemovePrice.takeIf { item.priceCents != null }
        }
    }

    /** What to keep when the user goes on to the next thing without saving. An emptied pad may be a slip. */
    fun typedResult(item: ListItem): PadResult? {
        if (isOffer && (offerTotal ?: 0) == 0L) return copy(isOffer = false).typedResult(item)
        return if (isTyped || isPriceTyped) result(item)?.takeIf { it is PadResult.Price || it is PadResult.Offer } else null
    }

    private fun typed(cents: Long?) =
        if (isOffer) copy(offerTotal = cents, isOfferTyped = true) else copy(price = cents, isPriceTyped = true)

    companion object {
        private const val MOST_CENTS = 99_999L
        private const val MOST_FOR_OFFER = 20

        fun of(item: ListItem) = PricePad(
            itemId = item.id,
            price = item.priceCents,
            isOffer = item.multiBuy != null,
            offerCount = item.multiBuy?.quantity ?: 2,
            offerTotal = item.multiBuy?.totalCents,
        )
    }
}
