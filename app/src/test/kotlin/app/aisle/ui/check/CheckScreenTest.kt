package app.aisle.ui.check

import android.Manifest
import android.app.Application
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.core.diet.Allergen
import app.aisle.core.diet.DietProfile
import app.aisle.data.AppContainer
import app.aisle.ui.AisleNav
import app.aisle.ui.check.Samples.frame
import app.aisle.ui.check.Samples.porridge
import app.aisle.ui.check.Samples.sweets
import app.aisle.ui.list.PHONE
import app.aisle.ui.theme.AisleTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The whole screen on the app's real storage and the products built into it, with only the camera made up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = PHONE, application = Application::class)
class CheckScreenTest {
    @get:Rule val compose = createComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val container = AppContainer(app)
    private val camera = FakeCamera()
    private val opened = mutableListOf<String>()
    private val nav = object : AisleNav {
        override fun toList() { opened += "list" }
        override fun toShelf() = Unit
        override fun toCheck(barcode: String?) = Unit
        override fun toMap() = Unit
        override fun toAddShelves() = Unit
        override fun toAisles() = Unit
        override fun toReceipt() = Unit
        override fun toDiet() { opened += "diet" }
        override fun toSettings() = Unit
        override fun back() { opened += "back" }
    }

    @Before
    fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
        runBlocking {
            container.shopping.addStore("Corner Shop")
            container.settings.setProfile(DietProfile(setOf(Allergen.GLUTEN)))
        }
    }

    private fun open(barcode: String? = null) = compose.setContent { AisleTheme(dark = false) { CheckScreen(container, nav, barcode, camera) } }

    private fun await(matcher: SemanticsMatcher) = compose.waitUntil(20_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(text: String) {
        await(hasText(text) and hasClickAction())
        compose.onNode(hasText(text) and hasClickAction()).performClick()
    }

    private fun scan(barcode: String) {
        await(hasText("Hold the barcode in the frame"))
        repeat(2) { compose.runOnIdle { camera.see(barcode) } }
    }

    @Test
    fun `from a scan to the trolley, a photographed label and a comparison`() {
        open()
        scan(BISCUITS)
        await(hasText("Contains gluten"))
        tap("Add to trolley")
        await(hasText("In the trolley: 1"))
        val bought = runBlocking { container.shopping.activeTrip.first()!!.items.single() }
        assertEquals("Digestive Biscuits" to BISCUITS, bought.name to bought.barcode)

        tap("Scan next")
        await(hasText("Hold the barcode in the frame"))
        tap("Type the barcode")
        await(hasSetTextAction())
        compose.onNode(hasSetTextAction()).performTextInput("2012345004201")
        await(hasText("One of the digits must be wrong. Compare them with the packet."))
        tap("No barcode: photograph the ingredients")
        tap("Read the label")
        await(hasText("Reading the label"))
        camera.give(frame("INGREDIENTS: Pork (72%), water,", "potato starch, salt, spices."))
        await(hasText("Read from your photo"))
        compose.onNode(hasText("Give it a name")).performScrollTo().performClick()
        await(hasSetTextAction())
        compose.onNode(hasSetTextAction()).performTextInput("Pork sausages")
        tap("Save the name")
        await(hasText("Pork sausages"))

        compose.onNode(hasText("Compare with the other product you checked")).performScrollTo().performClick()
        await(hasText("Does not suit your diet"))
        await(hasText("Digestive Biscuits") and hasText("Contains gluten"))
        await(hasText("Pork sausages"))
        compose.onNodeWithContentDescription("Back").performClick()
        await(hasText("Read from your photo"))
        assertEquals(emptyList<String>(), opened)
    }

    @Test
    fun `a barcode given by another screen opens its result, and Back leaves again`() {
        open(BISCUITS)
        await(hasText("Contains gluten"))
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf("back"), opened)
    }

    private fun isInView(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().any { it.boundsInRoot.height == it.size.height.toFloat() }

    /** All healthy, and the last one the least artificial. */
    private fun openLongComparison() {
        runBlocking {
            container.settings.setProfile(DietProfile())
            for (i in 1..12) container.compare.add(sweets.copy(barcode = "$i", name = "Muesli $i", nutriScore = 'a', nutrition = porridge.nutrition), 0)
            container.compare.add(sweets.copy(barcode = "13", name = "Sugar", ingredientsText = "Sugar", novaGroup = 1, additiveTags = emptySet()), 0)
        }
        open()
        tap("Compare 13")
        await(hasText("Checked on this trip"))
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Clear all"))
        await(hasText("Sugar"))
        assertFalse(isInView("Compare"))
    }

    @Test
    fun `another order shows the new best product, also from further down`() {
        openLongComparison()
        tap("Least artificial")
        compose.waitUntil("the best is in view", 10_000) { isInView("Sugar") && isInView("Compare") }
        compose.waitForIdle()
        val (best, next) = listOf("Sugar", "Muesli 1").map { compose.onNode(hasText(it)).getBoundsInRoot() }
        assertTrue("$best is above $next", best.bottom <= next.top)
    }

    @Test
    fun `coming back from a product finds the comparison where it was, and opening it anew starts at the top`() {
        openLongComparison()
        compose.onNode(hasText("Sugar")).performClick()
        await(hasText("Compare with 12 others you checked"))
        compose.onNodeWithContentDescription("Back").performClick()
        await(hasText("Clear all"))
        assertTrue(isInView("Sugar"))
        assertFalse(isInView("Compare"))

        tap("Scan next")
        tap("Compare 13")
        await(hasText("Checked on this trip"))
        assertTrue(isInView("Compare"))
    }

    private companion object {
        const val BISCUITS = "5000168198491"
    }
}
