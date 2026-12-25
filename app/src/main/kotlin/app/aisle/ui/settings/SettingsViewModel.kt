package app.aisle.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aisle.data.SettingsRepository
import app.aisle.data.ShoppingRepository
import app.aisle.data.Store
import app.aisle.data.StoreMapRepository
import app.aisle.walk.WalkController
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
    /** Steps are being counted right now. */
    val isWalking: Boolean = false,
    val areStepsDeleted: Boolean = false,
)

internal class SettingsViewModel(
    private val settings: SettingsRepository,
    private val shopping: ShoppingRepository,
    private val storeMap: StoreMapRepository,
    private val walk: WalkController,
) : ViewModel() {
    private val stepsDeleted = MutableStateFlow(false)
    private val isAllowed = MutableStateFlow(walk.isAllowed)
    private val isWalking = walk.live.map { it != null }.distinctUntilChanged()

    /** Null until the first read. */
    val state: StateFlow<SettingsState?> = combine(
        settings.settings, shopping.stores, isAllowed, isWalking, stepsDeleted,
    ) { settings, shops, isAllowed, isWalking, deleted ->
        SettingsState(
            limitCents = settings.limitCents,
            currencySymbol = settings.currencySymbol,
            shops = shops,
            diet = settings.profile.summary(),
            isTrackingSteps = settings.stepTracking && isAllowed,
            canCountSteps = walk.isPossible,
            isWalking = isWalking,
            areStepsDeleted = deleted,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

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
        // The walk that is going on is deleted too, and nothing more could be added to it.
        walk.stop()
        storeMap.deleteSteps()
        stepsDeleted.value = true
    }

    /** To the end, even when the user leaves the screen at once. */
    private fun write(change: suspend () -> Unit) {
        viewModelScope.launch { withContext(NonCancellable) { change() } }
    }
}
