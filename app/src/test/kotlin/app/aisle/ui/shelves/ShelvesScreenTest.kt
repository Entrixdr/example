package app.aisle.ui.shelves

import android.app.Application
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.data.AppContainer
import app.aisle.ui.AisleNav
import app.aisle.ui.list.PHONE
import app.aisle.ui.theme.AisleTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The whole screen on the app's real storage, for someone who did not allow the camera. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = PHONE, application = Application::class)
class ShelvesScreenTest {
    @get:Rule val compose = createComposeRule()

    private val container = AppContainer(ApplicationProvider.getApplicationContext<Application>())
    private val opened = mutableListOf<String>()
    private val nav = object : AisleNav {
        override fun toList() = Unit
        override fun toShelf() = Unit
        override fun toCheck(barcode: String?) = Unit
        override fun toMap() = Unit
        override fun toAddShelves() = Unit
        override fun toAisles() = Unit
        override fun toReceipt() = Unit
        override fun toDiet() = Unit
        override fun toSettings() = Unit
        override fun back() { opened += "back" }
    }

    private fun await(matcher: SemanticsMatcher) = compose.waitUntil(20_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(text: String) {
        await(hasText(text) and hasClickAction())
        compose.onNode(hasText(text) and hasClickAction()).performClick()
    }

    private fun type(text: String) {
        await(hasSetTextAction())
        compose.onNode(hasSetTextAction()).performTextInput(text)
        compose.onNode(hasSetTextAction()).performImeAction()
    }

    @Test
    fun `from nothing at all to products in two aisles, without the camera`() {
        val screen = StateRestorationTester(compose)
        screen.setContent { AisleTheme(dark = false) { ShelvesScreen(container, nav) } }
        await(hasText("Which shop is it?"))
        type("Corner Shop")
        await(hasText("Which aisle are you in?"))
        tap("Add Aisle 1")
        tap("Type the products")
        tap("Type a product")
        type("Cornflour")
        await(hasText("Cornflour is added in Aisle 1."))
        type("Baking powder")
        await(hasText("Baking powder is added in Aisle 1."))
        tap("Done")
        await(hasContentDescription("2 added in Aisle 1"))

        screen.emulateSavedInstanceStateRestore()
        await(hasContentDescription("2 added in Aisle 1"))
        tap("Next: Aisle 2")
        await(hasContentDescription("0 added in Aisle 2"))
        tap("Type a product")
        type("Tea")
        await(hasText("Tea is added in Aisle 2."))
        tap("Done")
        await(hasContentDescription("1 added in Aisle 2"))
        compose.onNodeWithContentDescription("Take back Tea").performClick()
        await(hasText("Put back"))

        val shop = runBlocking { container.shopping.activeTrip.first()!!.store.id }
        val shelved = runBlocking { container.storeMap.shelved(shop, 0).first() }
        assertEquals(mapOf("Cornflour" to "Aisle 1", "Baking powder" to "Aisle 1"), shelved.associate { it.name to it.aisle?.name })
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf("back"), opened)
    }
}
