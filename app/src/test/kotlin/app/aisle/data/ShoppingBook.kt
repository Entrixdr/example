package app.aisle.data

import app.aisle.core.MultiBuy
import app.aisle.core.itemKey

/**
 * What the user did, kept in plain lists and following only what [ShoppingRepository] promises, to hold the storage
 * against. Ids of items and shops are those the storage gave out.
 */
internal class ShoppingBook {
    data class Line(
        val id: Long,
        val name: String,
        val quantity: Int,
        val price: Long? = null,
        val isFromLastTime: Boolean = false,
        val offer: MultiBuy? = null,
        val isTicked: Boolean = false,
    ) {
        val key: String get() = itemKey(name)
        val isPriceSeen: Boolean get() = (price != null || offer != null) && !isFromLastTime
        val one: Long? get() = price ?: offer?.let { (it.totalCents + it.quantity - 1) / it.quantity }
    }

    data class Trip(val shop: Long, val ticked: List<Line>)

    private data class Seen(val item: Long, val trip: Int, val shop: Long, val key: String, val price: Long, val order: Int)

    val shops = mutableListOf<Long>()
    var shop = 0L
        private set
    var lines = listOf<Line>()
        private set
    var past = listOf<Trip>()
        private set

    /** In the order they were ticked. */
    private var ticks = listOf<Long>()
    private var seen = listOf<Seen>()
    private var trip = 0
    private var order = 0

    val waiting get() = lines.filter { !it.isTicked }
    val inTrolley get() = lines.filter { it.isTicked }

    /** Counted out one by one, as at a till. */
    val inTrolleyCents: Long get() = piles().sumOf { cents(it) ?: 0 }
    val projectedCents: Long get() = inTrolleyCents + waiting.sumOf { cents(it) ?: 0 }

    /** The till gives an offer on all packs of a thing, unless they are known to differ in price. Prices from last time come last. */
    private fun piles(): List<Line> = inTrolley.filter { it.one != null }.sortedWith(compareBy({ it.isFromLastTime }, { it.id }))
        .fold(listOf()) { piles, line ->
            val pile = piles.find { it.key == line.key && isOnePile(it, line) } ?: return@fold piles + line
            val both = pile.copy(quantity = pile.quantity + line.quantity, price = pile.price ?: line.price, offer = pile.offer ?: line.offer)
            piles.map { if (it == pile) both else it }
        }

    private fun isOnePile(pile: Line, line: Line): Boolean {
        val offers = setOfNotNull(pile.offer, line.offer)
        val prices = setOfNotNull(pile.price, line.price.takeUnless { line.isFromLastTime })
        return pile.price == line.price && pile.offer == line.offer || offers.size == 1 && (prices.size < 2 || pile.isFromLastTime)
    }

    private fun cents(line: Line): Long? {
        var left = line.quantity
        var sum = 0L
        while (line.offer != null && left >= line.offer.quantity) {
            left -= line.offer.quantity
            sum += line.offer.totalCents
        }
        val one = line.one ?: return null
        repeat(left) { sum += one }
        return sum
    }

    fun lastTime(key: String, shop: Long = this.shop): Long? =
        seen.filter { it.key == key }.let { all -> all.filter { it.shop == shop }.ifEmpty { all } }.maxByOrNull { it.order }?.price

    private fun Line.atLastTimesPrice() = lastTime(key).let { copy(price = it, isFromLastTime = it != null) }

    private fun change(id: Long, change: (Line) -> Line) {
        lines = lines.map { if (it.id == id) change(it) else it }
    }

    private fun see(line: Line) {
        val price = line.one ?: return
        seen = seen.filterNot { it.item == line.id && it.trip == trip && it.shop == shop } +
            Seen(line.id, trip, shop, line.key, price, order++)
    }

    private fun Line.seenAt(price: Long?, offer: MultiBuy?) = copy(price = price, offer = offer, isFromLastTime = false).also(::see)

    fun addShop(id: Long) {
        shops += id
        if (shops.size == 1) shop = id
    }

    fun switch(to: Long) {
        if (to == shop) return
        shop = to
        lines = lines.map { if (it.isPriceSeen) it else it.atLastTimesPrice() }
    }

    fun moveOn(to: Long) {
        if (to == shop) return
        finish(keep = true)
        switch(to)
    }

    /** [heir] takes over the list. */
    fun deleteShop(id: Long, heir: Long) {
        shops -= id
        past = past.filter { it.shop != id }
        seen = seen.filter { it.shop != id }
        if (shop != id) return
        shop = heir
        lines = lines.map { if (it.isPriceSeen) it else it.atLastTimesPrice() }
    }

    /** [id] is what the storage says it became. A corrected name can put two lines for one thing on the list, and then either will do. */
    fun add(id: Long, name: String, quantity: Int, price: Long? = null, offer: MultiBuy? = null) {
        val same = waiting.filter { it.key == itemKey(name) }
        if (same.isEmpty()) {
            check(lines.none { it.id == id }) { "$name became a line that was there" }
            lines += Line(id, name, quantity).atLastTimesPrice()
        } else {
            check(same.any { it.id == id }) { "$name was on the list and became another line" }
            change(id) { it.copy(quantity = it.quantity + quantity) }
        }
        price(id, price, offer)
    }

    private fun price(id: Long, price: Long?, offer: MultiBuy?) = change(id) {
        when {
            price != null -> it.seenAt(price, offer ?: it.offer.takeIf { _ -> it.price == null || it.price == price })
            offer == null -> it
            it.price == null -> it.seenAt(null, offer)
            else -> it.copy(offer = offer)
        }
    }

    fun rename(id: Long, name: String, quantity: Int) = change(id) { old ->
        val new = old.copy(name = name, quantity = quantity)
        if (new.key == old.key) return@change new
        seen = seen.map { if (it.item == id && it.trip == trip) it.copy(key = new.key) else it }
        if (new.isPriceSeen) new else new.atLastTimesPrice()
    }

    fun tick(id: Long, price: Long? = null, offer: MultiBuy? = null) {
        if (lines.none { it.id == id }) return
        if (id !in ticks) ticks += id
        change(id) { it.copy(isTicked = true) }
        price(id, price, offer)
    }

    fun untick(id: Long) {
        ticks -= id
        change(id) { it.copy(isTicked = false) }
    }

    fun setPrice(id: Long, price: Long?, offer: MultiBuy? = null) {
        if (price == null && offer == null) forget(id)
        change(id) { it.seenAt(price, offer) }
    }

    fun removeOffer(id: Long) {
        if (lines.first { it.id == id }.price == null) forget(id)
        change(id) { if (it.price != null) it.copy(offer = null) else it.copy(offer = null).atLastTimesPrice() }
    }

    private fun forget(id: Long) {
        seen = seen.filterNot { it.item == id && it.trip == trip }
    }

    /** A line that was taken off, for [undo]. */
    class Removed(val line: Line, val trip: Int, val place: Int)

    fun remove(id: Long): Removed {
        val line = lines.first { it.id == id }
        lines -= line
        return Removed(line, trip, ticks.indexOf(id)).also { ticks -= id }
    }

    /** When there is a line for the same thing again, the two become one, which [stored] has. */
    fun undo(removed: Removed, stored: (Long) -> Line?) {
        val line = removed.line
        val back = when {
            removed.trip != trip -> line.copy(isTicked = false, offer = null).atLastTimesPrice()
            line.isFromLastTime -> line.atLastTimesPrice()
            else -> line
        }
        val same = waiting.filter { it.key == back.key && !back.isTicked }
        if (same.isEmpty()) {
            lines += back
            if (back.isTicked) ticks = ticks.toMutableList().apply { add(removed.place.coerceAtMost(size), back.id) }
            return
        }
        val again = checkNotNull(same.singleOrNull { stored(it.id) == null }) { "$back came back next to $same" }
        lines -= again
        seen = seen.filterNot { it.item == back.id && it.trip == trip && seen.any { other -> other.item == again.id && other.trip == trip && other.shop == it.shop } }
            .map { if (it.item == again.id && it.trip == trip) it.copy(item = back.id) else it }
        val both = checkNotNull(stored(back.id)) { "${back.name} is gone" }
        check(both.quantity == back.quantity + again.quantity) { "$back and $again became $both" }
        check(listOf(back, again).any { Triple(it.price, it.offer, it.isFromLastTime) == Triple(both.price, both.offer, both.isFromLastTime) }) {
            "$back and $again became $both"
        }
        lines += both
    }

    fun finish(keep: Boolean) {
        val bought = ticks.map { id -> lines.first { it.id == id } }
        for (line in bought) {
            val known = seen.find { it.item == line.id && it.trip == trip && it.shop == shop }?.price
            if (line.isPriceSeen && known != line.one) see(line)
        }
        if (bought.isNotEmpty()) past += Trip(shop, bought)
        trip++
        ticks = emptyList()
        lines = if (keep) waiting.map { it.copy(offer = null).atLastTimesPrice() } else emptyList()
    }
}
