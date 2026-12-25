package app.aisle.ui.settings

import app.aisle.core.diet.Allergen
import app.aisle.core.diet.Diet
import app.aisle.core.diet.DietProfile
import app.aisle.data.Settings
import app.aisle.data.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class DietViewModelTest {
    private val main = StandardTestDispatcher()
    private val settings = SlowSettings()

    @Before fun setUp() = Dispatchers.setMain(main)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun test(body: suspend TestScope.(DietViewModel) -> Unit) = runTest(main) {
        val model = DietViewModel(settings)
        backgroundScope.launch { model.state.collect {} }
        advanceUntilIdle()
        body(model)
    }

    @Test
    fun `it shows what is stored, and nothing before that is known`() = runTest(main) {
        settings.state.update { it.copy(profile = DietProfile(setOf(Allergen.MILK), setOf(Diet.VEGAN), setOf("sugar", "Palm oil"))) }
        val model = DietViewModel(settings)
        assertNull(model.state.value)
        backgroundScope.launch { model.state.collect {} }
        advanceUntilIdle()
        val state = model.state.value!!
        assertEquals(setOf(Allergen.MILK), state.allergens)
        assertEquals(setOf(Diet.VEGAN), state.diets)
        assertEquals(listOf("Palm oil", "sugar"), state.avoidWords)
    }

    @Test
    fun `quick taps one after another all count`() = test { model ->
        model.set(Allergen.MILK, true)
        model.set(Allergen.EGGS, true)
        model.set(Allergen.MILK, false)
        model.set(Diet.VEGETARIAN, true)
        model.addWords("palm oil")
        advanceUntilIdle()
        assertEquals(DietProfile(setOf(Allergen.EGGS), setOf(Diet.VEGETARIAN), setOf("palm oil")), settings.state.value.profile)
    }

    @Test
    fun `words are split at commas, not repeated, and can be removed`() = test { model ->
        model.addWords("palm oil, aspartame, , !")
        model.addWords("Palm Oil,msg")
        advanceUntilIdle()
        assertEquals(listOf("aspartame", "msg", "palm oil"), model.state.value!!.avoidWords)
        model.removeWord("palm oil")
        advanceUntilIdle()
        assertEquals(listOf("aspartame", "msg"), model.state.value!!.avoidWords)
    }

    @Test
    fun `the first choice brings the notice, until it was acknowledged once`() = test { model ->
        assertFalse(model.state.value!!.mustSeeNotice)
        assertTrue(model.state.value!!.isNoticeToCome)
        model.set(Allergen.MILK, true)
        advanceUntilIdle()
        assertTrue(model.state.value!!.mustSeeNotice)
        model.noticeSeen()
        advanceUntilIdle()
        assertFalse(model.state.value!!.mustSeeNotice)
        model.set(Allergen.MILK, false)
        advanceUntilIdle()
        assertFalse(model.state.value!!.isNoticeToCome)
        model.set(Allergen.EGGS, true)
        advanceUntilIdle()
        assertFalse(model.state.value!!.mustSeeNotice)
    }

    @Test
    fun `a full phone is said instead of closing the app, and the next choice counts again`() = test { model ->
        settings.isFull = true
        model.set(Allergen.MILK, true)
        advanceUntilIdle()
        assertTrue(model.state.value!!.isNotSaved)
        assertEquals(emptySet<Allergen>(), model.state.value!!.allergens)
        model.notSavedSeen()
        advanceUntilIdle()
        assertFalse(model.state.value!!.isNotSaved)
        settings.isFull = false
        model.set(Allergen.MILK, true)
        advanceUntilIdle()
        assertEquals(setOf(Allergen.MILK), model.state.value!!.allergens)
        assertFalse(model.state.value!!.isNotSaved)
    }

    /** Takes a moment to store, like the real one. */
    private class SlowSettings : SettingsRepository {
        val state = MutableStateFlow(Settings())
        var isFull = false
        override val settings = state

        override suspend fun setProfile(p: DietProfile) {
            delay(50)
            if (isFull) throw IOException("No space left on device")
            state.update { it.copy(profile = p) }
        }

        override suspend fun setLimit(cents: Long?) = error("not used")
        override suspend fun setCurrencySymbol(s: String) = error("not used")
        override suspend fun setDietNoticeSeen() = state.update { it.copy(dietNoticeSeen = true) }
        override suspend fun setStepTracking(on: Boolean) = error("not used")
    }
}
