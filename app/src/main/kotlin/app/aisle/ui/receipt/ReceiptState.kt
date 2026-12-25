package app.aisle.ui.receipt

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import app.aisle.core.receipt.ReceiptLine
import kotlinx.serialization.Serializable

@Immutable
data class ReceiptState(
    /** One for each photo that could be read, top to bottom. */
    val parts: List<PartRead> = emptyList(),
    /** The camera is on for the first or the next photo. */
    val isAiming: Boolean = true,
    val isTakingPhoto: Boolean = false,
    /** The photo being read. Dropped as soon as that is done. */
    val photo: ImageBitmap? = null,
    val problem: PhotoProblem? = null,
    val check: ReceiptCheck? = null,
    val edit: LineEdit? = null,
    val removed: RemovedLine? = null,
    /** How many prices were kept for next time. Null until the user asked for it. */
    val savedPrices: Int? = null,
    val isBusy: Boolean = false,
    val isFinished: Boolean = false,
    /** The prices or the end of the trip could not be stored, which only happens when the phone has no space left. */
    val isNotSaved: Boolean = false,
    /** Taking the last photo again would lose everything, as corrections made one receipt of several photos. */
    val retakesAll: Boolean = false,
) {
    val linesRead: Int get() = parts.sumOf { it.lines }

    /** Whether Back stays on this screen. */
    val canStepBack: Boolean get() = edit != null || check != null || isAiming && parts.isNotEmpty()
}

enum class PhotoProblem { NOT_TAKEN, NOTHING_READ }

/** [lastLine] is where the next photo has to overlap. */
@Immutable
data class PartRead(val lines: Int, val hasTotal: Boolean, val lastLine: ReceiptLine?)

@Immutable
@Serializable
data class LineEdit(val index: Int, val name: String, val quantity: Int, val price: String, val isUnreadable: Boolean = false)

@Immutable
data class RemovedLine(val index: Int, val line: ReceiptLine)

enum class Comparison {
    /** There is something to compare, whatever came of it. */
    DONE,
    NOTHING_IN_TROLLEY,
    NO_PRICES,
}

/** The receipt next to the trolley as it was when the check began. */
@Immutable
data class ReceiptCheck(
    val comparison: Comparison,
    val lines: List<ReceiptLine>,
    val totalCents: Long?,
    val trolleyCents: Long,
    val trolleyWithoutPrice: Int,
    /** What the lines add up to and what is printed, when those differ. */
    val mismatch: Mismatch?,
    val overcharged: List<Difference>,
    val undercharged: List<Difference>,
    val worthChecking: List<Difference>,
    val pricesMatched: Int,
    /** In the trolley and on the receipt, but with no price to compare. */
    val foundWithoutPrice: List<Found>,
    val notOnReceipt: List<String>,
    /** On the receipt and on the list, but never ticked. */
    val notTicked: List<ReceiptLine>,
    val notOnList: List<ReceiptLine>,
    val toSave: List<PriceToSave>,
    val stillOnList: Int,
) {
    val overchargedCents: Long get() = overcharged.sumOf { it.differenceCents }
    val underchargedCents: Long get() = -undercharged.sumOf { it.differenceCents }
}

@Immutable
data class Found(val name: String, val line: ReceiptLine)

@Immutable
data class Mismatch(val linesCents: Long, val printedCents: Long)

@Immutable
data class Difference(
    val name: String,
    val nameOnReceipt: String,
    val quantity: Int,
    val chargedCents: Long,
    val expectedCents: Long,
    /** The expected price is what it cost another time, not what the shelf said today. */
    val isFromLastTime: Boolean,
    /** Which line to correct if it was misread. Null when it was charged on several lines. */
    val lineIndex: Int?,
) {
    val differenceCents: Long get() = chargedCents - expectedCents
}

@Immutable
data class PriceToSave(val itemId: Long, val priceCents: Long, val keepsOffer: Boolean)
