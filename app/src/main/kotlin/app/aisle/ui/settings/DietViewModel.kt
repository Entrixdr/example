package app.aisle.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aisle.core.diet.Allergen
import app.aisle.core.diet.Diet
import app.aisle.core.diet.DietProfile
import app.aisle.data.SettingsRepository
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

internal data class DietState(
    val allergens: Set<Allergen> = emptySet(),
    val diets: Set<Diet> = emptySet(),
    /** In alphabetical order. */
    val avoidWords: List<String> = emptyList(),
    /** Whether the user still has to be told that the packet is what counts. */
    val mustSeeNotice: Boolean = false,
    /** Whether the first choice will bring that up. */
    val isNoticeToCome: Boolean = false,
    /** Whether the last change could not be stored, which only happens when the phone has no space left. */
    val isNotSaved: Boolean = false,
)

internal class DietViewModel(private val settings: SettingsRepository) : ViewModel() {
    private val writes = Mutex()
    private val notSaved = MutableStateFlow(false)

    /** Null until the first read, so nobody sees their allergens switched off for a moment. */
    val state: StateFlow<DietState?> = settings.settings
        .combine(notSaved) { (profile, _, _, noticeSeen), isNotSaved ->
            DietState(
                profile.allergens, profile.diets, profile.avoidWords.sortedBy(String::lowercase),
                mustSeeNotice = !profile.isEmpty && !noticeSeen, isNoticeToCome = profile.isEmpty && !noticeSeen, isNotSaved,
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun set(allergen: Allergen, avoid: Boolean) =
        change { it.copy(allergens = if (avoid) it.allergens + allergen else it.allergens - allergen) }

    fun set(diet: Diet, follow: Boolean) = change { it.copy(diets = if (follow) it.diets + diet else it.diets - diet) }

    fun addWords(text: String) = change { profile ->
        val known = profile.avoidWords.map(String::lowercase).toSet()
        profile.copy(avoidWords = profile.avoidWords + wordsFrom(text).filter { it.lowercase() !in known })
    }

    fun removeWord(word: String) = change { it.copy(avoidWords = it.avoidWords - word) }

    fun notSavedSeen() {
        notSaved.value = false
    }

    fun noticeSeen() = write { settings.setDietNoticeSeen() }

    /**
     * Starts from what is stored, not from what is on screen, so two quick taps cannot undo each other. Finishes even
     * when the user leaves at once: a lost allergen would be dangerous.
     */
    private fun change(change: (DietProfile) -> DietProfile) = write { settings.setProfile(change(settings.settings.first().profile)) }

    private fun write(change: suspend () -> Unit) {
        viewModelScope.launch {
            withContext(NonCancellable) {
                writes.withLock {
                    try {
                        change()
                    } catch (_: IOException) {
                        notSaved.value = true
                    }
                }
            }
        }
    }
}

/** Several words or phrases can be typed at once, with commas. One without a letter or digit could never be found. */
internal fun wordsFrom(text: String): List<String> =
    text.split(',', '\n').map(String::trim).filter { it.any(Char::isLetterOrDigit) }.distinctBy(String::lowercase)
