package app.aisle.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.aisle.core.diet.Allergen
import app.aisle.core.diet.Diet
import app.aisle.core.diet.DietProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import java.io.File
import java.io.IOException
import java.util.Currency
import java.util.Locale

class DataStoreSettingsRepository(
    private val store: DataStore<Preferences>,
    private val locale: () -> Locale = Locale::getDefault,
) : SettingsRepository {
    override val settings: Flow<Settings> = store.data
        .retryWhen { cause, attempt ->
            if (cause !is IOException) return@retryWhen false
            if (attempt >= QUIET_RETRIES) emit(emptyPreferences())
            delay(RETRY_MILLIS * (attempt + 1).coerceAtMost(10))
            true
        }
        .map(::read)
        .distinctUntilChanged()

    override suspend fun setProfile(p: DietProfile) = save {
        it[ALLERGENS] = p.allergens.mapTo(mutableSetOf()) { a -> a.name }
        it[DIETS] = p.diets.mapTo(mutableSetOf()) { d -> d.name }
        it[AVOID_WORDS] = p.avoidWords.map(String::trim).filterTo(mutableSetOf(), String::isNotEmpty)
    }

    override suspend fun setLimit(cents: Long?) = save {
        if (cents == null) it.remove(LIMIT_CENTS) else it[LIMIT_CENTS] = cents
    }

    override suspend fun setCurrencySymbol(s: String) = save {
        if (s.isBlank()) it.remove(CURRENCY_SYMBOL) else it[CURRENCY_SYMBOL] = s.trim()
    }

    override suspend fun setDietNoticeSeen() = save { it[DIET_NOTICE_SEEN] = true }

    override suspend fun setStepTracking(on: Boolean) = save { it[STEP_TRACKING] = on }

    private suspend fun save(change: (MutablePreferences) -> Unit) {
        store.edit { change(it) }
    }

    private fun read(p: Preferences) = Settings(
        profile = DietProfile(
            allergens = Allergen.entries.filterTo(mutableSetOf()) { it.name in p[ALLERGENS].orEmpty() },
            diets = Diet.entries.filterTo(mutableSetOf()) { it.name in p[DIETS].orEmpty() },
            avoidWords = p[AVOID_WORDS].orEmpty(),
        ),
        limitCents = p[LIMIT_CENTS],
        currencySymbol = p[CURRENCY_SYMBOL] ?: localSymbol(locale()),
        dietNoticeSeen = p[DIET_NOTICE_SEEN] ?: false,
        stepTracking = p[STEP_TRACKING] ?: false,
    )

    companion object {
        /** Defaults look like "no diet set up", so they are only shown when the file stays unreadable. */
        private const val QUIET_RETRIES = 3
        private const val RETRY_MILLIS = 200L

        private val ALLERGENS = stringSetPreferencesKey("allergens")
        private val DIETS = stringSetPreferencesKey("diets")
        private val AVOID_WORDS = stringSetPreferencesKey("avoid_words")
        private val LIMIT_CENTS = longPreferencesKey("limit_cents")
        private val CURRENCY_SYMBOL = stringPreferencesKey("currency_symbol")
        private val DIET_NOTICE_SEEN = booleanPreferencesKey("diet_notice_seen")
        private val STEP_TRACKING = booleanPreferencesKey("step_tracking")

        /** A file may only be open in one store at a time. A damaged file is replaced by an empty one. */
        fun openStore(scope: CoroutineScope, file: () -> File): DataStore<Preferences> =
            PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                scope = scope,
                produceFile = file,
            )
    }
}

/**
 * Phones used in the UK are often left on US English, so only the euro is taken from the region. A locale can have no
 * country, or a country without a currency of its own such as Antarctica.
 */
private fun localSymbol(locale: Locale): String {
    val code = try {
        Currency.getInstance(locale)?.currencyCode
    } catch (_: IllegalArgumentException) {
        null
    }
    return if (code == "EUR") "€" else "£"
}
