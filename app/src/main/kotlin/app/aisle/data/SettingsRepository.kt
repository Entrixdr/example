package app.aisle.data

import app.aisle.core.diet.DietProfile
import kotlinx.coroutines.flow.Flow

data class Settings(
    val profile: DietProfile = DietProfile(),
    val limitCents: Long? = null,
    val currencySymbol: String = "£",
    val dietNoticeSeen: Boolean = false,
    /** Whether trips may be tracked by step counting to give the store map its shape. */
    val stepTracking: Boolean = false,
)

interface SettingsRepository {
    val settings: Flow<Settings>
    suspend fun setProfile(p: DietProfile)
    suspend fun setLimit(cents: Long?)

    /** Blank goes back to the default: £, or € when the phone's region uses it. */
    suspend fun setCurrencySymbol(s: String)
    suspend fun setDietNoticeSeen()
    suspend fun setStepTracking(on: Boolean)
}
