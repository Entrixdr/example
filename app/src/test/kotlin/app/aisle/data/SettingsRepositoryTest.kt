package app.aisle.data

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.aisle.core.diet.Allergen
import app.aisle.core.diet.Diet
import app.aisle.core.diet.DietProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SettingsRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var file: File
    private lateinit var scope: CoroutineScope
    private lateinit var repo: SettingsRepository
    private var locale = Locale.US

    @Before
    fun setUp() {
        file = File(folder.root, "settings.preferences_pb")
        open()
    }

    @After
    fun tearDown() = runBlocking { scope.coroutineContext.job.cancelAndJoin() }

    private fun open() {
        scope = CoroutineScope(Dispatchers.IO + Job())
        repo = DataStoreSettingsRepository(DataStoreSettingsRepository.openStore(scope) { file }) { locale }
    }

    private suspend fun restart() {
        scope.coroutineContext.job.cancelAndJoin()
        open()
    }

    @Test
    fun `a new install has the defaults`() = runBlocking {
        assertEquals(Settings(), repo.settings.first())
    }

    @Test
    fun `everything survives a restart`() = runBlocking {
        val profile = DietProfile(setOf(Allergen.MILK, Allergen.SESAME), setOf(Diet.VEGAN), setOf("palm oil", "E120"))
        repo.setProfile(profile)
        repo.setLimit(8_000)
        repo.setCurrencySymbol(" kr ")
        repo.setDietNoticeSeen()
        restart()
        assertEquals(Settings(profile, 8_000, "kr", dietNoticeSeen = true), repo.settings.first())
    }

    @Test
    fun `the profile and the limit can be cleared`() = runBlocking {
        repo.setProfile(DietProfile(setOf(Allergen.MILK), setOf(Diet.VEGAN), setOf("palm oil")))
        repo.setLimit(8_000)
        repo.setProfile(DietProfile())
        repo.setLimit(null)
        assertTrue(repo.settings.first().profile.isEmpty)
        assertNull(repo.settings.first().limitCents)
    }

    @Test
    fun `words to avoid are trimmed and blank ones dropped`() = runBlocking {
        repo.setProfile(DietProfile(avoidWords = setOf(" palm oil ", "palm oil", " ")))
        assertEquals(setOf("palm oil"), repo.settings.first().profile.avoidWords)
    }

    @Test
    fun `the currency is pounds, or euros where the phone's region uses them, until one is chosen`() = runBlocking {
        val expected = mapOf(
            Locale.UK to "\u00a3", Locale.GERMANY to "\u20ac", Locale.US to "\u00a3",
            Locale.forLanguageTag("en-IE") to "\u20ac", Locale.ENGLISH to "\u00a3",
            Locale.forLanguageTag("en-ZZ") to "\u00a3", Locale.forLanguageTag("en-AQ") to "\u00a3",
        )
        for ((l, symbol) in expected) {
            locale = l
            assertEquals(l.toString(), symbol, repo.settings.first().currencySymbol)
        }
        locale = Locale.UK
        repo.setCurrencySymbol("$")
        assertEquals("$", repo.settings.first().currencySymbol)
        repo.setCurrencySymbol("  ")
        assertEquals("\u00a3", repo.settings.first().currencySymbol)
    }

    @Test
    fun `step tracking is off until it is turned on`() = runBlocking {
        assertEquals(false, repo.settings.first().stepTracking)
        repo.setStepTracking(true)
        assertEquals(true, repo.settings.first().stepTracking)
    }

    /** Fails to read [failures] times, then works. */
    private class Unreliable(private var failures: Int, private val real: Preferences) : DataStore<Preferences> {
        override val data = flow {
            if (failures-- > 0) throw IOException("disk is busy")
            emit(real)
        }
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences) = error("not used")
    }

    @Test
    fun `a file that cannot be read for a moment does not make the diet disappear`() = runTest {
        val saved = preferencesOf(stringSetPreferencesKey("allergens") to setOf("PEANUTS"))
        val settings = DataStoreSettingsRepository(Unreliable(2, saved)) { locale }.settings
        assertEquals(setOf(Allergen.PEANUTS), settings.first().profile.allergens)
    }

    @Test
    fun `a file that cannot be read for long gives the defaults until it can`() = runTest {
        val saved = preferencesOf(stringSetPreferencesKey("allergens") to setOf("PEANUTS"))
        val settings = DataStoreSettingsRepository(Unreliable(20, saved)) { locale }.settings
        assertEquals(
            listOf(emptySet(), setOf(Allergen.PEANUTS)),
            settings.take(2).toList().map { it.profile.allergens },
        )
    }

    @Test
    fun `a damaged file falls back to the defaults and can be written again`() = runBlocking {
        repo.setLimit(8_000)
        scope.coroutineContext.job.cancelAndJoin()
        file.writeBytes(byteArrayOf(0x7f, 0x13, 0x55, 0x01, 0x02))
        open()
        assertEquals(Settings(), repo.settings.first())
        repo.setLimit(5_000)
        assertEquals(5_000L, repo.settings.first().limitCents)
    }
}
