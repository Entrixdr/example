package app.aisle.ui.shelf

import app.aisle.core.itemKey
import app.aisle.data.SeenProduct
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Tells the store map what stood together on a shelf. Products share a view while the phone stays where it is; the
 * view ends when all of the tags it began with were replaced by others, or when nothing was seen for [AWAY_MILLIS].
 */
class ShelfSightings(
    /** Takes what was seen and the view it goes to, null for a new one, and returns that view. */
    private val note: suspend (List<SeenProduct>, Long?) -> Long?,
    /** How long an uncertain price may become certain. */
    private val priceMillis: Long = PRICE_MILLIS,
) {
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

    /** What was in view when the user said that they are in another aisle. The phone may still point at the one before. */
    private var behind = emptySet<String>()
    private var behindSeenAt = 0L

    /** Forgets everything, for when another trip or shop begins. */
    fun reset() {
        views.clear()
        strangers.clear()
        behind = emptySet()
    }

    /** What was not written yet may stand on either side, so it is left out. */
    fun leaveAisle(atMillis: Long) {
        val inView = views.lastOrNull()?.takeIf { atMillis - lastSeenAt < AWAY_MILLIS }
        val left = inView?.let { it.start.keys + it.written + it.pending.keys }.orEmpty() + strangers.keys
        reset()
        behind = left
        behindSeenAt = atMillis
    }

    /** Whether the phone may still point at the shelf before. */
    fun isBehind(atMillis: Long): Boolean = behind.isNotEmpty() && atMillis - behindSeenAt < AWAY_MILLIS

    /** Whether the phone still points at the shelf before, as long as anything from there is among [keys]. */
    private fun isStillBehind(keys: Set<String>, atMillis: Long): Boolean {
        if (atMillis - behindSeenAt >= AWAY_MILLIS) behind = emptySet()
        if (keys.none { it in behind }) return false
        behindSeenAt = atMillis
        return true
    }

    /**
     * [products] were read in one picture. A null price is one that is not certain. A photo [isWhole]: what it shows
     * needs no second look to tell where the phone is.
     */
    fun saw(products: List<SeenProduct>, atMillis: Long, isWhole: Boolean = false) {
        if (isWhole) behind = emptySet()
        val seen = products.filter { itemKey(it.name).isNotEmpty() }.associateBy { itemKey(it.name) }
        if (seen.isEmpty() || isStillBehind(seen.keys, atMillis)) return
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
            // The user went to another aisle while the view before was written.
            if (view !in views) return
            val isOver = isLast || view !== views.last()
            val due = view.pending.filterValues {
                isOver || atMillis - it.since >= if (it.product.priceCents != null) NAME_MILLIS else priceMillis
            }
            if (due.isEmpty()) continue
            view.pending -= due.keys
            view.written += due.keys
            lastWriteAt = atMillis
            view.write(due.values.map { it.product }) { view.pending += due }
            if (!isLast) return
        }
    }

    private suspend fun View.write(products: List<SeenProduct>, putBack: () -> Unit) {
        var isWritten = false
        try {
            id = note(products, id)
            isWritten = true
        } finally {
            if (!isWritten) {
                written -= products.map { itemKey(it.name) }.toSet()
                putBack()
            }
        }
    }

    /**
     * Writes a product that needs no second look, such as one known by its barcode. It goes with the labels that are in view. When
     * there are none, only what is scanned within [AWAY_MILLIS] shares a view.
     */
    suspend fun writeNow(product: SeenProduct, atMillis: Long) = writing.withLock {
        val key = itemKey(product.name)
        if (key.isEmpty() || isStillBehind(setOf(key), atMillis)) return@withLock
        val view = views.lastOrNull()?.takeIf { atMillis - lastSeenAt < AWAY_MILLIS } ?: View(atMillis).also {
            views += it
            lastSeenAt = atMillis
        }
        if (!view.written.add(key)) return@withLock
        view.start[key] = product
        val waiting = view.pending.remove(key)
        view.write(listOf(waiting?.product ?: product)) { if (waiting != null) view.pending[key] = waiting }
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

        /** How long a tag may take to get a better name from its barcode. */
        const val NAME_MILLIS = 1_000L

        const val PRICE_MILLIS = 3_000L
    }
}
