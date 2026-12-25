package app.aisle.data

import app.aisle.core.diet.DietProfile
import kotlinx.coroutines.flow.Flow

data class Settings(
    val profile: DietProfile = DietProfile(),
    val limitCents: Long? = null,
    val currencySymbol: String = "$",
    val dietNoticeSeen: Boolean = false,
)

interface SettingsRepository {
    val settings: Flow<Settings>
    suspend fun setProfile(p: DietProfile)
    suspend fun setLimit(cents: Long?)

    /** Blank goes back to the symbol for the phone's region. */
    suspend fun setCurrencySymbol(s: String)
    suspend fun setDietNoticeSeen()
}
