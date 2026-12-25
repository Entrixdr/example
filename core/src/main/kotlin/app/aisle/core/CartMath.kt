package app.aisle.core

/** What the totals need to know about one list item. [priceCents] is per single unit. */
data class PricedItem(
    val quantity: Int,
    val priceCents: Long?,
    val multiBuy: MultiBuy? = null,
    val inCart: Boolean,
)

data class CartTotals(
    val inCartCents: Long,
    /** In cart plus every unticked item with a known price. */
    val projectedCents: Long,
    val inCartWithoutPrice: Int,
    val remainingWithoutPrice: Int,
    val limitCents: Long?,
) {
    /** Positive when what is already in the cart is over the limit. */
    val overLimitCents: Long get() = limitCents?.let { (inCartCents - it).coerceAtLeast(0) } ?: 0
    val projectedOverLimitCents: Long get() = limitCents?.let { (projectedCents - it).coerceAtLeast(0) } ?: 0
}

object CartMath {
    /**
     * Cost of [quantity] units. Full multi-buy groups use the offer; leftovers use the single price, or the
     * offer's per-unit share (rounded up) when no single price is known. Null when nothing is known.
     */
    fun lineCents(quantity: Int, priceCents: Long?, multiBuy: MultiBuy?): Long? {
        require(quantity >= 0) { "quantity must not be negative" }
        if (multiBuy == null || multiBuy.quantity <= 0) return priceCents?.let { it * quantity }
        val groups = quantity / multiBuy.quantity
        val rest = quantity % multiBuy.quantity
        val single = priceCents ?: ((multiBuy.totalCents + multiBuy.quantity - 1) / multiBuy.quantity)
        return groups * multiBuy.totalCents + rest * single
    }

    fun totals(items: List<PricedItem>, limitCents: Long?): CartTotals {
        var cart = 0L
        var rest = 0L
        var cartUnknown = 0
        var restUnknown = 0
        for (i in items) {
            val c = lineCents(i.quantity, i.priceCents, i.multiBuy)
            when {
                i.inCart && c != null -> cart += c
                i.inCart -> cartUnknown++
                c != null -> rest += c
                else -> restUnknown++
            }
        }
        return CartTotals(cart, cart + rest, cartUnknown, restUnknown, limitCents)
    }
}
