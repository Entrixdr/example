package app.aisle.ui.check

import app.aisle.core.OcrFrame
import app.aisle.core.quality.RankBy
import app.aisle.core.quality.RatedProduct
import app.aisle.data.CheckedProduct
import app.aisle.data.ListItem
import kotlinx.serialization.Serializable

/** Where the user is within the check screen. Each step can be left with Back, down to the one it was opened on. */
@Serializable
internal sealed interface Place {
    @Serializable data object Scan : Place

    /** [isInHand] is false for a product the user only pointed at on the screen, which says nothing about where it is kept. */
    @Serializable data class Lookup(val barcode: String, val isInHand: Boolean) : Place
    @Serializable data class Product(val id: Long) : Place

    /** Photographing the ingredients of [productId], of a product only known by its [barcode], or of something else. */
    @Serializable data class Label(val barcode: String? = null, val productId: Long? = null) : Place
    @Serializable data object Compare : Place
}

internal data class CheckState(
    val view: CheckView = CheckView.Loading,
    /** Whether Back stays within this screen. */
    val hasBack: Boolean = false,
    val notice: CheckNotice? = null,
)

internal sealed interface CheckView {
    data object Loading : CheckView

    /** [checked] is how many products there are to compare. */
    data class Scan(val checked: Int, val isTyping: Boolean = false) : CheckView

    data class LookingUp(val barcode: String) : CheckView

    data class NoResult(val barcode: String, val why: Trouble) : CheckView

    data class Result(
        val id: Long,
        val product: RatedProduct,
        /** Null when no diet is set up. */
        val diet: DietWords?,
        val swaps: Swaps,
        val source: String,
        /** The same product on the list or in the trolley. */
        val listed: ListItem?,
        /** How many more products there are to compare it with. */
        val others: Int = 0,
        val naming: Naming? = null,
    ) : CheckView

    /** [productName] is the listed product whose ingredients are missing. */
    data class Label(val productName: String?, val isReading: Boolean = false, val problem: LabelProblem? = null) : CheckView

    /** Best first within each part. */
    data class Compare(
        val by: RankBy,
        val suitable: List<ComparedProduct>,
        /** Too little is known about these to hold them against the diet. */
        val unchecked: List<ComparedProduct>,
        val doubtful: List<ComparedProduct>,
        val unsuitable: List<ComparedProduct>,
    ) : CheckView {
        val size: Int get() = suitable.size + unchecked.size + doubtful.size + unsuitable.size
    }
}

/** What happens once a product has been given a name. */
internal enum class Naming { NOTHING_ELSE, ADD_TO_TROLLEY, ADD_TO_LIST }

internal data class ComparedProduct(val id: Long, val product: RatedProduct)

/** Why there is no result for a barcode. */
internal enum class Trouble { NOT_LISTED, PACKED_IN_SHOP, NO_SIGNAL, NO_ROOM, BUSY, SERVER, PHONE_FULL }

internal enum class LabelProblem { NO_LIST, NO_PICTURE }

internal sealed interface Swaps {
    /** The product gives no reason to look for another. */
    data object NotNeeded : Swaps
    data object Looking : Swaps

    /** Best first, and empty when nothing similar does better. */
    data class Found(val products: List<RatedProduct>) : Swaps
}

/** Something that happened, said once at the bottom of the screen. */
internal sealed interface CheckNotice {
    /** [undo] puts things back as they were. */
    data class Added(val text: String, val undo: UndoAdd) : CheckNotice
    data class Removed(val products: List<CheckedProduct>) : CheckNotice

    /** Nothing can be added before there is a shop. */
    data object NoShop : CheckNotice

    /** The phone has no space left. */
    data object NotSaved : CheckNotice
}

/** Other packs may have joined the line since. They stay where they are. */
internal sealed interface UndoAdd {
    /** Takes one pack back, and the line with the last one. */
    data class Remove(val itemId: Long) : UndoAdd
    data class PutBack(val itemId: Long, val packs: Int) : UndoAdd
    data class OneLess(val itemId: Long) : UndoAdd
}

/** Everything the check screen can ask for. */
internal class CheckActions(
    /** The barcodes in view. Returns whether one of them counts. */
    val see: (barcodes: List<String>) -> Boolean = { false },
    val openTyping: () -> Unit = {},
    val closeTyping: () -> Unit = {},
    val type: (digits: String) -> Unit = {},
    val lookUpTyped: () -> Unit = {},
    val tryAgain: () -> Unit = {},
    val scanAnother: () -> Unit = {},
    val photographLabel: () -> Unit = {},
    val readLabel: (read: suspend () -> OcrFrame) -> Unit = {},
    val addToTrolley: () -> Unit = {},
    val addToList: () -> Unit = {},
    val openNaming: () -> Unit = {},
    val closeNaming: () -> Unit = {},
    val rename: (name: String) -> Unit = {},
    val openSwap: (barcode: String) -> Unit = {},
    val openCompare: () -> Unit = {},
    val sortBy: (by: RankBy) -> Unit = {},
    val openProduct: (id: Long) -> Unit = {},
    val remove: (id: Long) -> Unit = {},
    val clear: () -> Unit = {},
    val undo: () -> Unit = {},
    val noticeSeen: () -> Unit = {},
    val back: () -> Unit = {},
    val openDiet: () -> Unit = {},
    val openList: () -> Unit = {},
)
