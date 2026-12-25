package app.aisle.ui.check

/**
 * Decides when a barcode in the live view counts. One frame can misread a digit, so it takes the same reading twice in
 * a row. The one that counted last is ignored until it has been out of view for a moment: it is still in front of the
 * camera when the user comes back from its result, and a shaking hand loses it for a frame or two.
 */
internal class BarcodeGate(private val clock: () -> Long) {
    private var last: String? = null
    private var shown: String? = null
    private var goneSince: Long? = null

    /** Give it the barcodes of every frame, biggest first. Returns the one that counts now. */
    fun see(barcodes: List<String>): String? {
        val now = clock()
        if (shown != null) {
            if (shown in barcodes) {
                goneSince = null
            } else {
                val since = goneSince ?: now.also { goneSince = it }
                if (now - since >= AWAY_MILLIS) shown = null
            }
        }
        val code = barcodes.firstOrNull() ?: return null
        val isSame = code == last
        last = code
        if (!isSame || code == shown) return null
        show(code)
        return code
    }

    /** Ignores [barcode] from now on, until it has left the view. */
    fun show(barcode: String) {
        shown = barcode
        last = null
        goneSince = null
    }

    private companion object {
        const val AWAY_MILLIS = 800L
    }
}
