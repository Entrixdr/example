package app.aisle.ui

import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable data object ListRoute
@Serializable data object ShelfRoute

/** [barcode] opens the result for that product straight away. */
@Serializable data class CheckRoute(val barcode: String? = null)
@Serializable data object MapRoute
@Serializable @SerialName("add-shelves") data object AddShelvesRoute
@Serializable data object AislesRoute
@Serializable data object ReceiptRoute
@Serializable data object DietRoute
@Serializable data object SettingsRoute

/** Every way to get from one screen to another. */
interface AisleNav {
    fun toList()
    fun toShelf()
    fun toCheck(barcode: String? = null)
    fun toMap()

    /** A walk along the shelves that puts what stands there on the map. */
    fun toAddShelves()

    /** Where the aisles of the shop are renamed, arranged and removed. */
    fun toAisles()
    fun toReceipt()

    /** Where allergens, diets and words to avoid are set up. */
    fun toDiet()
    fun toSettings()
    fun back()
}

internal class ControllerNav(private val controller: NavController) : AisleNav {
    /** The list is never closed, so there is nothing to restore: that would bring back the screen being left. */
    override fun toList() = tab(ListRoute, restore = false)
    override fun toShelf() = tab(ShelfRoute)
    override fun toCheck(barcode: String?) =
        if (barcode == null) tab(CheckRoute()) else controller.navigate(CheckRoute(barcode)) { launchSingleTop = true }

    override fun toMap() = tab(MapRoute)

    /** The map itself, whatever was open on top of it. */
    fun toFind() {
        if (!controller.popBackStack(MapRoute, inclusive = false)) {
            toMap()
            controller.popBackStack(MapRoute, inclusive = false)
        }
    }

    override fun toAddShelves() = open(AddShelvesRoute)
    override fun toAisles() = open(AislesRoute)
    override fun toReceipt() = open(ReceiptRoute)
    override fun toDiet() = open(DietRoute)
    override fun toSettings() = open(SettingsRoute)

    /** A second tap while the screen is still leaving must not close the one below it, or nothing is left to show. */
    override fun back() {
        if (controller.previousBackStackEntry != null) controller.popBackStack()
    }

    private fun open(route: Any) = controller.navigate(route) { launchSingleTop = true }

    /** Each tab keeps its place, and Back from any of them goes to the list. */
    private fun tab(route: Any, restore: Boolean = true) = controller.navigate(route) {
        popUpTo(controller.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = restore
    }
}
