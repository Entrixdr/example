package app.aisle.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aisle.data.SettingsRepository
import app.aisle.data.ShoppingRepository
import app.aisle.data.Store
import app.aisle.data.StoreMapRepository
import app.aisle.data.isStored
import app.aisle.walk.WalkController
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class SettingsState(
    val limitCents: Long? = null,
    val currencySymbol: String = "£",
    val shops: List<Store> = emptyList(),
    /** What the user avoids in a few words, or null when nothing is set up. */
    val diet: String? = null,
    /** Switched on, and the phone allows it. */
    val isTrackingSteps: Boolean = false,
    /** False on phones without the sensors. */
    val canCountSteps: Boolean = true,
    val areStepsDeleted: Boolean = false,
    /** The last change could not be stored, which only happens when the phone has no space left. */
    val isNotSaved: Boolean = false,
)

internal class SettingsViewModel(
    private val settings: SettingsRepository,
    private val shopping: ShoppingRepository,
    private val storeMap: StoreMapRepository,
    private val walk: WalkController,
) : ViewModel() {
    private val stepsDeleted = MutableStateFlow(false)
    private val notSaved = MutableStateFlow(false)
    private val isAllowed = MutableStateFlow(walk.isAllowed)

    /** Null until the first read. */
    val state: StateFlow<SettingsState?> = combine(
        settings.settings, shopping.stores, isAllowed, stepsDeleted, notSaved,
    ) { settings, shops, isAllowed, deleted, isNotSaved ->
        SettingsState(
            limitCents = settings.limitCents,
            currencySymbol = settings.currencySymbol,
            shops = shops,
            diet = settings.profile.summary(),
            isTrackingSteps = settings.stepTracking && isAllowed,
            canCountSteps = walk.isPossible,
            areStepsDeleted = deleted,
            isNotSaved = isNotSaved,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun notSavedSeen() {
        notSaved.value = false
    }

    fun setLimit(cents: Long?) = write { settings.setLimit(cents) }

    fun setCurrencySymbol(symbol: String) = write { settings.setCurrencySymbol(symbol) }

    fun setCard(shopId: Long, hasCard: Boolean) = write { shopping.setStoreCard(shopId, hasCard) }

    /** Only the map can turn it on, because the phone asks for permission there. */
    fun stopTracking() = write { settings.setStepTracking(false) }

    /** Call when the screen comes back: the phone's settings can have changed the permission either way. */
    fun lookAtPermission() {
        isAllowed.value = walk.isAllowed
    }

    fun deleteSteps() = write {
        // The walk that is going on is deleted too, and otherwise the next scan or tick would start one on the same trip.
        if (settings.settings.first().stepTracking) walk.stop(shopping.activeTrip.first()?.id)
        storeMap.deleteSteps()
        stepsDeleted.value = true
    }

    /** To the end, even when the user leaves the screen at once. */
    private fun write(change: suspend () -> Unit) {
        viewModelScope.launch { withContext(NonCancellable) { if (!isStored(change)) notSaved.value = true } }
    }
}
