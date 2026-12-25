package app.aisle.ui.shelf

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import app.aisle.core.Dimension
import app.aisle.core.MultiBuy
import app.aisle.core.PackSize
import app.aisle.core.SizeUnit
import app.aisle.core.UnitPrice
import kotlinx.serialization.Serializable

enum class ShelfMode {
    LIVE,

    /** The list stands still so that it can be tapped. Nothing is read. */
    HELD,

    /** Results and picture come from one photo. */
    PHOTO,
}

@Immutable
data class ShelfState(
    val mode: ShelfMode = ShelfMode.LIVE,
    val results: ShelfResults = ShelfResults(),
    /** The results are of a shelf the phone no longer points at. They stay until another one was read. */
    val resultsAreOld: Boolean = false,
    /** Around the tags in the picture: in pixels of the view when live, of the photo otherwise. */
    val outlines: List<Outline> = emptyList(),
    /** What to do while no tag can be read. Null while one can. */
    val help: ShelfHelp? = ShelfHelp.MOVE_CLOSER,
    val isTakingPhoto: Boolean = false,
    val photo: ShelfPhoto? = null,
    val choice: Choice? = null,
    val added: Added? = null,
    /** The last change could not be stored, which only happens when the phone has no space left. */
    val isNotSaved: Boolean = false,
)

enum class ShelfHelp {
    MOVE_CLOSER,

    /** Nothing could be read for a while. */
    TRY_PHOTO,
    PHOTO_FAILED,
}

enum class PhotoStatus { READING, READ, FAILED }

@Immutable
data class ShelfPhoto(val image: ImageBitmap, val status: PhotoStatus = PhotoStatus.READING)

@Immutable
data class Outline(val mark: String, val box: Rect, val isBest: Boolean)

/** [groups] can be compared within themselves only. */
@Immutable
data class ShelfResults(val groups: List<ShelfGroup> = emptyList(), val notCompared: List<ShelfRow> = emptyList()) {
    val rows: List<ShelfRow> get() = groups.flatMap { it.rows } + notCompared
    val isEmpty: Boolean get() = groups.isEmpty() && notCompared.isEmpty()
}

/** Cheapest per unit first. */
@Immutable
data class ShelfGroup(val dimension: Dimension, val rows: List<ShelfRow>)

@Immutable
data class ShelfRow(
    /** Stands on the tag in the picture as well. Numbers for what can be ranked, letters for what cannot. */
    val mark: String,
    /** Empty when none could be read. */
    val name: String,
    /** What this shopper pays. Null when only a price for card holders was read and they have no card. */
    val priceCents: Long?,
    val size: PackSize?,
    val unitPrice: UnitPrice?,
    val offer: MultiBuy?,
    val card: CardPrice?,
    val note: RowNote,
    /** Of an offer like "3 for 2" the 2. */
    val paidFor: Int? = null,
    /** A kilo or a pound when the price is for that much of something weighed at the till. */
    val soldPer: SizeUnit? = null,
)

/** A tag with a price for card holders. */
@Immutable
data class CardPrice(
    val cents: Long,
    /** Null when it was not read. */
    val withoutCardCents: Long?,
    val hasCard: Boolean,
)

enum class RowNote {
    NONE,
    BEST,

    /** Best of the prices that read clearly: a doubtful one is lower. */
    BEST_OF_CLEAR,
    CHECK_TAG,

    /** Doubtful, and would be the best value if it is right. */
    CHECK_TAG_MAYBE_BEST,
    ;

    val isBest get() = this == BEST || this == BEST_OF_CLEAR
    val isDoubtful get() = this == CHECK_TAG || this == CHECK_TAG_MAYBE_BEST
}

@Immutable
data class ListOption(val id: Long, val name: String, val quantity: Int)

/** A result the user picked, on its way to the trolley or the list. */
@Immutable
@Serializable
data class Choice(
    val name: String,
    /** As typed. Blank means no price. */
    val price: String,
    val isDoubtful: Boolean,
    val offerQuantity: Int? = null,
    val offerCents: Long? = null,
    /** "3 for 2" has 2 here: the offer costs that many times the price for one. */
    val paidFor: Int? = null,
    /** What the tag asks for a kilo or a pound of something weighed at the till. */
    val soldPer: SizeUnit? = null,
    val soldPerCents: Long? = null,
    val isEditingName: Boolean = false,
    val isEditingPrice: Boolean = false,
    /** The user said it is not [target]. */
    val isAnother: Boolean = false,
    val showsWholeList: Boolean = false,
    val nameIsMissing: Boolean = false,
    /** Something waiting on the list is called that, and this is something else. */
    val nameIsTaken: Boolean = false,
    val priceIsUnreadable: Boolean = false,
    @kotlinx.serialization.Transient val matches: ListMatches = ListMatches(),
    @kotlinx.serialization.Transient val hasShop: Boolean = true,
    /** Added without a [target], it raises the quantity of what is in the trolley. */
    @kotlinx.serialization.Transient val isOneMore: Boolean = false,
    @kotlinx.serialization.Transient val isSaving: Boolean = false,
) {
    val offer: MultiBuy? get() = offerQuantity?.let { q ->
        val cents = if (paidFor == null) offerCents else parsePrice(price)?.let { paidFor * it }
        cents?.let { MultiBuy(q, it) }
    }

    /** What gets ticked off. Null when it goes in as a new item or the user has to pick. */
    val target: ListOption? get() = matches.same.takeUnless { isAnother }
}

/** What on the list a tag may be. */
@Immutable
data class ListMatches(
    /** Surely this one. */
    val same: ListOption? = null,
    /** Likeliest first. */
    val likely: List<ListOption> = emptyList(),
    /** Everything else that is still to get. */
    val others: List<ListOption> = emptyList(),
)

enum class AddedWhere { TROLLEY, LIST, PRICE_ON_LIST, OFFER_ON_LIST, TAKEN_BACK }

@Immutable
data class Added(
    /** Differs each time, so that the same product twice shows twice. */
    val id: Int,
    val name: String,
    val where: AddedWhere,
    val trolleyCents: Long,
    val withoutPrice: Int,
)
