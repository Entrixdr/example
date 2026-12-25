package app.aisle.ui.shelf

import app.aisle.core.itemKey
import app.aisle.core.receipt.CartEntry
import app.aisle.core.receipt.Receipt
import app.aisle.core.receipt.ReceiptLine
import app.aisle.core.receipt.ReceiptMatcher
import app.aisle.core.trip.Categories
import app.aisle.data.ListItem

private const val MAX_LIKELY = 4

/** Finds what a tag called [name] may be on the list. Things already in the trolley do not count. */
fun matchesOnList(name: String, items: List<ListItem>): ListMatches {
    val waiting = items.filter { it.pickedAtMillis == null }
    val key = itemKey(name)
    if (key.isEmpty()) return ListMatches(others = waiting.map { it.toOption() })

    val alike = alike(name, waiting)
    val certain = alike.filter { it.second }.map { it.first }
    val same = waiting.firstOrNull { it.key == key } ?: certain.singleOrNull()
    val kind = Categories.of(key)
    val sameKind = if (kind == null) emptyList() else waiting.filter { Categories.of(it.key) == kind }
    val likely = (certain + alike.map { it.first } + sameKind).distinct().filter { it != same }.take(MAX_LIKELY)
    return ListMatches(
        same = same?.toOption(),
        likely = likely.map { it.toOption() },
        others = waiting.filter { it != same && it !in likely }.map { it.toOption() },
    )
}

/** What is in the trolley already and surely the same as a tag called [name], the likeliest first. */
fun sameInTrolley(name: String, items: List<ListItem>): List<ListItem> {
    val key = itemKey(name)
    if (key.isEmpty()) return emptyList()
    val picked = items.filter { it.pickedAtMillis != null }
    return (picked.filter { it.key == key } + alike(name, picked).filter { it.second }.map { it.first }).distinct()
}

/** Those of [items] that [name] may stand for, and whether that is certain. A tag shortens and misprints names much as a receipt does. */
private fun alike(name: String, items: List<ListItem>): List<Pair<ListItem, Boolean>> {
    val asLine = Receipt(listOf(ReceiptLine(name, quantity = 1, totalCents = 0)), null, null, null)
    return items.mapNotNull { item ->
        ReceiptMatcher.match(listOf(CartEntry(item.id, item.name, 1, priceCents = null)), asLine).matches.firstOrNull()?.let { item to it.certain }
    }
}

private fun ListItem.toOption() = ListOption(id, name, quantity)
