package app.aisle.ui.settings

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.aisle.core.diet.Allergen
import app.aisle.core.diet.Diet
import app.aisle.core.diet.DietProfile
import app.aisle.core.walk.WalkPoint
import app.aisle.data.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Runs against the app's real storage. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SettingsViewModelTest {
    private lateinit var container: AppContainer
    private val watching = CoroutineScope(Dispatchers.Unconfined + Job())

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        container = AppContainer(ApplicationProvider.getApplicationContext<Application>())
    }

    @After
    fun tearDown() {
        watching.cancel()
        Dispatchers.resetMain()
    }

    private fun open() = SettingsViewModel(container.settings, container.shopping, container.storeMap)
        .also { model -> watching.launch { model.state.collect {} } }

    private suspend fun SettingsViewModel.await(what: (SettingsState) -> Boolean) =
        withTimeout(5_000) { state.filterNotNull().first(what) }

    @Test
    fun `limit, currency and shop cards are stored`() = runBlocking {
        val shop = container.shopping.addStore("Corner Shop")
        val model = open()
        val before = model.await { it.shops.isNotEmpty() }
        assertNull(before.limitCents)
        assertEquals(false, before.shops.single().hasCard)
        model.setLimit(5_000)
        model.setCurrencySymbol("€")
        model.setCard(shop, true)
        val after = model.await { it.limitCents == 5_000L && it.currencySymbol == "€" && it.shops.single().hasCard }
        assertEquals("Corner Shop", after.shops.single().name)
        model.setLimit(null)
        assertNull(model.await { it.limitCents == null }.limitCents)
    }

    @Test
    fun `the diet is summed up in UK words`() = runBlocking {
        val model = open()
        assertNull(model.await { true }.diet)
        container.settings.setProfile(DietProfile(setOf(Allergen.SOY, Allergen.MILK), setOf(Diet.VEGAN), setOf("Palm oil")))
        assertEquals("Milk, soya, vegan, palm oil", model.await { it.diet != null }.diet)
    }

    @Test
    fun `step tracking can be stopped and its data deleted`() = runBlocking {
        val shop = container.shopping.addStore("Corner Shop")
        container.settings.setStepTracking(true)
        val walk = container.storeMap.startWalk()!!
        container.storeMap.addSteps(walk, listOf(WalkPoint(1_000, 0.0, 0.0, 0.1)))
        val model = open()
        assertTrue(model.await { it.isTrackingSteps }.isTrackingSteps)
        model.stopTracking()
        model.await { !it.isTrackingSteps }
        model.deleteSteps()
        model.await { it.areStepsDeleted }
        assertTrue(container.storeMap.walks(shop).first().isEmpty())
    }
}
