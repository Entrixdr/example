package app.aisle.ui.shelf

import app.aisle.core.itemKey
import app.aisle.data.SeenProduct
import app.aisle.data.StoreMapRepository
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Tells the store map what stood together on a shelf. Products share a view while the phone stays where it is; the
 * view ends when all of the tags it began with were replaced by others, or when nothing was seen for [AWAY_MILLIS].
 */
class ShelfSightings(private val map: StoreMapRepository) {
    private class View(val startedAt: Long) {
        var id: Long? = null
        /** What was there at the start. Keeping everything would let one view stretch along a whole aisle. */
        val start = mutableMapOf<String, SeenProduct>()
        val pending = linkedMapOf<String, Waiting>()
        val written = mutableSetOf<String>()
    }

    private class Waiting(val product: SeenProduct, val since: Long)

    private val writing = Mutex()
    private val views = ArrayDeque<View>()
    private var lastSeenAt = 0L
    private var lastWriteAt: Long? = null

    /** Seen without any of the tags the view began with, so either further along or on the next shelf. */
    private val strangers = linkedMapOf<String, SeenProduct>()
    private var strangersSince = 0L

    /** Forgets everything, for when another trip or shop begins. */
    fun reset() {
        views.clear()
        strangers.clear()
    }

    /**
     * [products] were read in one picture. A null price is one that is not certain. A photo [isWhole]: what it shows
     * needs no second look to tell where the phone is.
     */
    fun saw(products: List<SeenProduct>, atMillis: Long, isWhole: Boolean = false) {
        val seen = products.filter { itemKey(it.name).isNotEmpty() }.associateBy { itemKey(it.name) }
        if (seen.isEmpty()) return
        val current = views.lastOrNull()?.takeIf { atMillis - lastSeenAt < AWAY_MILLIS }
        if (current == null) settleStrangers(lastSeenAt)
        lastSeenAt = atMillis
        when {
            current == null -> begin(seen, atMillis)
            seen.values.any { one -> current.start.values.any { it.isSameTagAs(one) } } -> {
                if (atMillis - current.startedAt < SETTLING_MILLIS) current.start += seen
                current.add(strangers + seen, atMillis)
                strangers.clear()
            }
            else -> {
                if (strangers.isEmpty()) strangersSince = atMillis
                strangers += seen
                if (isWhole || atMillis - strangersSince >= REPLACED_MILLIS) settleStrangers(atMillis)
            }
        }
    }

    /** Tags that were seen under one name and now have another, old names to new ones. They stay one product each. */
    fun rename(names: Map<String, String>) {
        for ((before, now) in names) {
            val from = itemKey(before)
            val to = itemKey(now)
            if (from == to || to.isEmpty()) continue
            for (seen in views.map { it.start } + listOf(strangers)) {
                seen.remove(from)?.let { seen.putIfAbsent(to, it.copy(name = now)) }
            }
            for (view in views) {
                val waiting = view.pending.remove(from) ?: continue
                if (to !in view.written) view.pending.putIfAbsent(to, Waiting(waiting.product.copy(name = now), waiting.since))
            }
        }
    }

    private fun settleStrangers(atMillis: Long) {
        if (strangers.isNotEmpty()) begin(strangers.toMap(), atMillis)
    }

    private fun begin(seen: Map<String, SeenProduct>, atMillis: Long) {
        strangers.clear()
        views.removeAll { it.pending.isEmpty() }
        views += View(atMillis).also {
            it.start += seen
            it.add(seen, atMillis)
        }
    }

    private fun View.add(seen: Map<String, SeenProduct>, atMillis: Long) {
        for ((key, product) in seen) {
            if (key in written) continue
            val waiting = pending[key]
            // The map keeps the first price it gets, so an uncertain one must not get in the way of a certain one.
            if (waiting == null || product.priceCents != null) pending[key] = Waiting(product, waiting?.since ?: atMillis)
        }
    }

    /**
     * Writes what is due: one view at a time and at most once in [WRITE_MILLIS], unless this [isLast]. Goes on to the end when the
     * caller is cancelled, as what is being written is no longer among what waits.
     */
    suspend fun write(atMillis: Long, isLast: Boolean = false) = withContext(NonCancellable) { writing.withLock { writeDue(atMillis, isLast) } }

    private suspend fun writeDue(atMillis: Long, isLast: Boolean) {
        if (isLast) settleStrangers(lastSeenAt)
        if (!isLast && lastWriteAt.let { it != null && atMillis - it < WRITE_MILLIS }) return
        for (view in views.toList()) {
            val isOver = isLast || view !== views.last()
            val due = view.pending.filterValues {
                isOver || atMillis - it.since >= if (it.product.priceCents != null) NAME_MILLIS else PRICE_MILLIS
            }
            if (due.isEmpty()) continue
            view.pending -= due.keys
            view.written += due.keys
            lastWriteAt = atMillis
            view.id = map.sawOnShelf(due.values.map { it.product }, view.id)
            if (!isLast) return
        }
    }

    private fun SeenProduct.isSameTagAs(other: SeenProduct): Boolean {
        val a = itemKey(name)
        val b = itemKey(other.name)
        // Names are misread by a letter now and then; the price seldom is in the same way.
        return a == b || priceCents != null && priceCents == other.priceCents && a.split(' ').any { it.length >= 4 && it in b.split(' ') }
    }

    companion object {
        const val AWAY_MILLIS = 4_000L
        const val WRITE_MILLIS = 1_000L
        const val SETTLING_MILLIS = 2_000L
        const val REPLACED_MILLIS = 1_000L

        /** How long a tag may take to get a better name from its barcode. The map cannot take a name back. */
        const val NAME_MILLIS = 1_000L

        /** How long an uncertain price may become certain. */
        const val PRICE_MILLIS = 3_000L
    }
}
