package app.aisle.ui.shelf

import android.util.Log
import app.aisle.core.OcrFrame
import app.aisle.core.shelf.ListedProduct
import app.aisle.core.shelf.SeenBarcode
import app.aisle.core.shelf.ShelfTag
import app.aisle.core.shelf.ShelfTagParser
import app.aisle.core.shelf.ShelfTracker
import app.aisle.core.shelf.TagsInView
import app.aisle.core.shelf.barcodesOn
import app.aisle.core.shelf.listedProduct
import app.aisle.data.ProductsOnPhone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Follows the labels in the live picture and names them, by their print and by their barcodes. All calls come from the main thread. */
class LiveShelf(private val scope: CoroutineScope, private val products: ProductsOnPhone, private val worker: CoroutineDispatcher) {
    /** What one frame added to what was known. Those of [settled] that are in the frame are [visible]. */
    class Look internal constructor(
        val settled: List<ShelfTag>, val visible: List<ShelfTag>, val renamed: Map<String, String>,
        internal val inView: TagsInView, internal val tracker: ShelfTracker,
    ) {
        val hasLabels: Boolean get() = !inView.isEmpty
    }

    /** A new one for each stretch of scanning, so a frame that comes in late cannot disturb the next. */
    private var tracker = ShelfTracker()

    /** Frames and barcodes reach the tracker from two sides, and it takes one call at a time. */
    private val tracking = worker.limitedParallelism(1)
    private var barcodeSearch: Job? = null
    private var lastSearchAt: Long? = null

    /** By the digits of the barcode, null for one that is not in the list. */
    private val known = HashMap<String, ListedProduct?>()

    fun startAgain() {
        tracker = ShelfTracker()
    }

    fun isCurrent(look: Look): Boolean = look.tracker === tracker

    /** Takes one frame at a time. Never waits for barcodes. */
    suspend fun read(text: OcrFrame, onScreen: OnScreen): Look {
        val current = tracker
        return withContext(tracking) {
            val inView = ShelfTagParser.parse(text).filter { onScreen.shows(it.box) }
            val settled = current.add(inView)
            Look(settled, settled.filter { tag -> inView.any { it.box == tag.box } }, current.renamed(), current.inView(), current)
        }
    }

    /**
     * Reads the barcodes of the frame while the next ones come in, and only if the search before has finished. [onFound] gets
     * those that are on the screen, and the labels as they are called now if any barcode was on one.
     */
    suspend fun lookForBarcodes(
        look: Look, picture: LivePicture, onScreen: OnScreen, now: Long, onFound: suspend (List<SeenBarcode>, List<ShelfTag>?) -> Unit,
    ) {
        val waited = lastSearchAt?.let { now - it } ?: Long.MAX_VALUE
        if (waited < if (barcodeSearch?.isActive == true) STUCK_MILLIS else SEARCH_MILLIS) return
        barcodeSearch?.cancel()
        lastSearchAt = now
        val kept = orNull("A frame could not be copied") { withContext(worker) { picture.keep() } } ?: return
        barcodeSearch = scope.launch {
            orNull("Barcodes could not be read") {
                val seen = kept.barcodes().filter { onScreen.shows(it.box) }
                val found = withContext(worker) { look.inView.join(seen) }.associateWith { listed(it.digits) }
                if (isCurrent(look)) {
                    val named = if (found.isEmpty()) null else withContext(tracking) { look.tracker.learn(found) }
                    if (isCurrent(look)) onFound(seen, named)
                }
            }
        }
    }

    /** Null when it could not be read. */
    suspend fun readPhoto(picture: KeptPicture?, photo: PhotoText): PhotoRead? = try {
        coroutineScope {
            val barcodes = async { picture?.let { orNull("Barcodes in a photo could not be read") { it.barcodes() } }.orEmpty() }
            val read = withContext(worker) { readTwice(photo) }
            PhotoRead(named(read, barcodes.await()), barcodes.await())
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("Aisle", "A photo could not be read", e)
        null
    }

    private suspend fun named(read: PhotoTags, barcodes: List<SeenBarcode>): PhotoTags {
        val joined = withContext(worker) { barcodesOn(read.all, barcodes) }
        val found = orNull("The product list could not be read") { joined.mapValues { (_, barcode) -> listed(barcode.digits) } } ?: return read
        return withContext(worker) { read.with(found) }
    }

    suspend fun listed(digits: String): ListedProduct? {
        if (digits !in known) known[digits] = products.find(digits)?.let(::listedProduct)
        return known[digits]
    }

    private companion object {
        /** Reading barcodes takes time from reading prices. */
        const val SEARCH_MILLIS = 500L

        /** A reader that was closed may never answer. */
        const val STUCK_MILLIS = 5_000L
    }
}

/** What a photo says, with the labels named by their barcodes already. */
class PhotoRead(val tags: PhotoTags, val barcodes: List<SeenBarcode>)

/** Barcodes only add to what the prices say, so nothing stops when they fail. A reader that is closed says "cancelled" too. */
internal suspend fun <T> orNull(failure: String, work: suspend () -> T): T? = try {
    work()
} catch (e: Exception) {
    currentCoroutineContext().ensureActive()
    Log.w("Aisle", failure, e)
    null
}
