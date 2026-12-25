package app.aisle.ui.shelves

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import app.aisle.data.FailReason
import app.aisle.ui.aisles.AisleChoice
import kotlinx.serialization.Serializable

enum class ShelvesPage { LOADING, WHICH_SHOP, WHICH_AISLE, SHELVES }

@Immutable
data class ShelvesState(
    val page: ShelvesPage = ShelvesPage.LOADING,
    val aisle: AisleChoice = AisleChoice(),
    /** Newest first, those of the aisles before included. */
    val finds: List<Find> = emptyList(),
    /** How many products are new in the aisle the user is in. */
    val addedHere: Int = 0,
    /** Whether what was added just before the user picked another aisle belongs there as well. */
    val together: Together? = null,
    /** Why nothing is being added. Null while something can be read. */
    val hint: ShelvesHint? = ShelvesHint.MOVE_CLOSER,
    /** For someone who does not want to use the camera, or cannot. */
    val isTypingOnly: Boolean = false,
    val isTakingPhoto: Boolean = false,
    /** One that is being read. */
    val photo: ImageBitmap? = null,
    /** What the camera read could not be stored. Nothing is read until the user tries again. */
    val isFull: Boolean = false,
    val sheet: ShelvesSheet? = null,
    /** The last change could not be stored, which only happens when the phone has no space left. */
    val isNotSaved: Boolean = false,
) {
    val isReading: Boolean
        get() = page == ShelvesPage.SHELVES && !isTypingOnly && !isTakingPhoto && photo == null && !isFull && sheet == null &&
            !aisle.isOpen && !isNotSaved
}

@Immutable
data class Together(val count: Int, val from: String, val to: String)

enum class ShelvesHint { MOVE_CLOSER, TRY_PHOTO, PHOTO_FAILED, NOTHING_IN_PHOTO }

/** Something that was found on the shelves. */
sealed interface Find {
    val id: String

    /** The name of its aisle, null when it has none. */
    val place: String?

    /** It has no aisle until the user has said whether they walked on. */
    val isWaiting: Boolean

    @Immutable
    data class Product(
        val name: String,
        override val place: String?,
        val status: FindStatus,
        override val isWaiting: Boolean,
        internal val itemKey: String,
        internal val aisleId: Long?,
        internal val atMillis: Long,
    ) : Find {
        override val id get() = "product $itemKey $aisleId"
    }

    /** One that is not in the product list on the phone. */
    @Immutable
    data class Unnamed(
        val digits: String,
        override val place: String?,
        val lookUp: LookUp,
        override val isWaiting: Boolean,
        internal val aisleId: Long?,
        internal val atMillis: Long,
    ) : Find {
        override val id get() = "barcode $digits $aisleId"
    }
}

enum class FindStatus { NEW, KNOWN, TAKEN_BACK }

@Immutable
data class LookUp(val isRunning: Boolean = false, val isNotListed: Boolean = false, val failure: FailReason? = null)

@Serializable
sealed interface ShelvesSheet {
    /** Stays open for the next product. [added] is the one before. */
    @Serializable data class Type(val added: String? = null) : ShelvesSheet

    @Serializable data class NameBarcode(val digits: String) : ShelvesSheet
    @Serializable data class ChangeName(val itemKey: String, val aisleId: Long?, val name: String) : ShelvesSheet
}

interface ShelvesActions {
    fun nameShop(name: String)
    fun open(sheet: ShelvesSheet?)
    fun type(name: String)
    fun changeName(sheet: ShelvesSheet.ChangeName, name: String)
    fun nameBarcode(digits: String, name: String)
    fun lookUp(digits: String)
    fun takeBack(find: Find)
    fun putBack(find: Find.Product)
    fun typeOnly(isTypingOnly: Boolean)

    /** The answer to [ShelvesState.together]. */
    fun moveTogether(isYes: Boolean)

    /** After the phone had no space left. */
    fun tryAgain()
    fun notSavedSeen()
}
