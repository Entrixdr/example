package app.aisle.data

import app.aisle.core.MultiBuy
import kotlinx.coroutines.flow.first

/** Whether a pack at [price] and on [offer] may be one more of this. What it cost last time is only a guess at today's price. */
internal fun ListItem.mayCost(price: Long?, offer: MultiBuy?): Boolean =
    (price == null || priceCents == null || priceIsRemembered || priceCents == price) && (offer == null || multiBuy == null || multiBuy == offer)

/**
 * The lines in the trolley as the till counts them: an offer takes in every pack of a thing, also those that were ticked off on
 * a line of their own.
 */
internal fun List<ListItem>.asTheTillCounts(): List<ListItem> {
    val lines = mutableListOf<ListItem>()
    // Last time's prices give way to today's, so they come after them.
    for (item in sortedBy { it.priceIsRemembered }) {
        val i = lines.indexOfFirst { it.countsWith(item) }
        if (i < 0) lines += item else lines[i] = lines[i].let { line ->
            line.copy(
                quantity = plus(line.quantity, item.quantity),
                priceCents = line.priceCents ?: item.priceCents,
                multiBuy = line.multiBuy ?: item.multiBuy,
                priceIsRemembered = if (line.priceCents == null) item.priceIsRemembered else line.priceIsRemembered,
            )
        }
    }
    return lines
}

/** Every line that is counted with the one that has [id]. */
internal fun List<ListItem>.countedWith(id: Long): List<ListItem> {
    val line = find { it.id == id } ?: return emptyList()
    return filter { it.id == id || line.countsWith(it) }
}

private fun ListItem.countsWith(other: ListItem): Boolean = when {
    key != other.key || pickedAtMillis == null || other.pickedAtMillis == null -> false
    priceCents == null && multiBuy == null || other.priceCents == null && other.multiBuy == null -> false
    priceCents == other.priceCents && multiBuy == other.multiBuy -> true
    // Without an offer each line can keep its own price, as two weighed bags have to.
    else -> (multiBuy != null || other.multiBuy != null) && mayCost(other.priceCents.takeUnless { other.priceIsRemembered }, other.multiBuy)
}

internal suspend fun ShoppingRepository.line(id: Long): ListItem? = activeTrip.first()?.items?.find { it.id == id }

/** Takes back one pack of [line], as it is now, and with the last one the line. */
internal suspend fun ShoppingRepository.takeOneBack(line: ListItem) =
    if (line.quantity > 1) updateItem(line.id, line.name, line.quantity - 1) else removeItem(line.id)

/** Puts the [packs] that were ticked off back on the list. What was added to [line], as it is now, since then stays in the trolley. */
internal suspend fun ShoppingRepository.putBack(line: ListItem, packs: Int) {
    if (line.pickedAtMillis == null || line.quantity <= packs) return untick(line.id)
    atOnce {
        updateItem(line.id, line.name, line.quantity - packs)
        addItem(line.name, packs, barcode = line.barcode)
    }
}
