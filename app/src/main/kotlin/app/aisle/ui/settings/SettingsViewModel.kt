package app.aisle.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aisle.data.SettingsRepository
import app.aisle.data.ShoppingRepository
import app.aisle.data.Store
import app.aisle.data.StoreMapRepository
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class SettingsState(
    val limitCents: Long? = null,
    val currencySymbol: String = "£",
    val shops: List<Store> = emptyList(),
    /** What the user avoids in a few words, or null when nothing is set up. */
    val diet: String? = null,
    val isTrackingSteps: Boolean = false,
    val areStepsDeleted: Boolean = false,
)

internal class SettingsViewModel(
    private val settings: SettingsRepository,
    private val shopping: ShoppingRepository,
    private val storeMap: StoreMapRepository,
) : ViewModel() {
    private val stepsDeleted = MutableStateFlow(false)

    /** Null until the first read. */
    val state: StateFlow<SettingsState?> = combine(settings.settings, shopping.stores, stepsDeleted) { settings, shops, deleted ->
        SettingsState(
            limitCents = settings.limitCents,
            currencySymbol = settings.currencySymbol,
            shops = shops,
            diet = settings.profile.summary(),
            isTrackingSteps = settings.stepTracking,
            areStepsDeleted = deleted,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setLimit(cents: Long?) = write { settings.setLimit(cents) }

    fun setCurrencySymbol(symbol: String) = write { settings.setCurrencySymbol(symbol) }

    fun setCard(shopId: Long, hasCard: Boolean) = write { shopping.setStoreCard(shopId, hasCard) }

    /** Only the map can turn it on, because the phone asks for permission there. */
    fun stopTracking() = write { settings.setStepTracking(false) }

    fun deleteSteps() = write {
        storeMap.deleteSteps()
        stepsDeleted.value = true
    }

    /** To the end, even when the user leaves the screen at once. */
    private fun write(change: suspend () -> Unit) {
        viewModelScope.launch { withContext(NonCancellable) { change() } }
    }
}
