package app.aisle.ui.list

import app.aisle.core.CartTotals
import app.aisle.data.ListItem
import app.aisle.data.Store
import kotlinx.serialization.Serializable

internal sealed interface ListState {
    /** Before the first read. Nothing is shown, so the first-run question does not flash up on every start. */
    data object Loading : ListState

    data object NoShop : ListState

    data class Ready(
        val shop: Store,
        val shops: List<Store>,
        /** In walking order. */
        val toGet: List<ListItem>,
        /** Last one first. */
        val trolley: List<ListItem>,
        val totals: CartTotals,
        val isTrolleyOpen: Boolean = true,
        val pad: OpenPad? = null,
        val sheet: ListSheet? = null,
        val suggestions: List<String> = emptyList(),
        /** What was just added, until the list has shown where it went. */
        val added: Set<Long> = emptySet(),
        val notice: Notice? = null,
    ) : ListState {
        val withoutPrice: Int get() = totals.inCartWithoutPrice + totals.remainingWithoutPrice
        val isEmpty: Boolean get() = toGet.isEmpty() && trolley.isEmpty()
        val isAllPicked: Boolean get() = toGet.isEmpty() && trolley.isNotEmpty()
    }
}

internal data class OpenPad(val item: ListItem, val pad: PricePad)

/** What opens over the list. Only one at a time. */
@Serializable
internal sealed interface ListSheet {
    @Serializable data object Shops : ListSheet
    @Serializable data object AddShop : ListSheet
    @Serializable data class RenameShop(val id: Long) : ListSheet
    @Serializable data class DeleteShop(val id: Long) : ListSheet

    /** Whether the user is going on to this shop, or was there all along. */
    @Serializable data class ChangeShop(val id: Long) : ListSheet
    @Serializable data class EditItem(val id: Long) : ListSheet
    @Serializable data object FinishTrip : ListSheet
}

/** Something that happened, said once at the bottom of the screen. */
internal sealed interface Notice {
    data class Deleted(val item: ListItem) : Notice
    data class Finished(val items: Int, val cents: Long) : Notice

    /** The phone has no space left. */
    data object NotSaved : Notice
}

/** Everything the list can ask for. */
internal class ListActions(
    val addFirstShop: (name: String) -> Unit = {},
    val draft: (text: String) -> Unit = {},
    val add: () -> Unit = {},
    val addSuggestion: (name: String) -> Unit = {},
    val addedShown: () -> Unit = {},
    val tick: (id: Long) -> Unit = {},
    val putBack: (id: Long) -> Unit = {},
    val openPad: (id: Long) -> Unit = {},
    val changePad: (change: (PricePad) -> PricePad) -> Unit = {},
    val savePad: () -> Unit = {},
    val closePad: () -> Unit = {},
    val toggleTrolley: () -> Unit = {},
    val open: (sheet: ListSheet?) -> Unit = {},
    val saveItem: (id: Long, name: String, quantity: Int) -> Unit = { _, _, _ -> },
    val deleteItem: (id: Long) -> Unit = {},
    val undoDelete: () -> Unit = {},
    val noticeSeen: () -> Unit = {},
    val addShop: (name: String) -> Unit = {},
    val renameShop: (id: Long, name: String) -> Unit = { _, _ -> },
    val deleteShop: (id: Long) -> Unit = {},
    val switchShop: (id: Long) -> Unit = {},
    val moveOn: (id: Long) -> Unit = {},
    val correctShop: (id: Long) -> Unit = {},
    val finishTrip: (keepUnticked: Boolean) -> Unit = {},
    val checkReceipt: () -> Unit = {},
    val openSettings: () -> Unit = {},
)
