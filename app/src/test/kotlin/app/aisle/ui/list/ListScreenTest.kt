package app.aisle.ui.list

import android.app.Application
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyChild
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.data.AppContainer
import app.aisle.ui.AisleNav
import app.aisle.ui.theme.AisleTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/** The whole screen on the app's real storage, from the first start to a finished trip. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = PHONE, application = Application::class)
class ListScreenTest {
    @get:Rule val compose = createComposeRule()

    private val opened = mutableListOf<String>()
    private val nav = object : AisleNav {
        override fun toList() = Unit
        override fun toShelf() = Unit
        override fun toCheck(barcode: String?) = Unit
        override fun toMap() = Unit
        override fun toAddShelves() = Unit
        override fun toAisles() = Unit
        override fun toReceipt() { opened += "receipt" }
        override fun toDiet() = Unit
        override fun toSettings() { opened += "settings" }
        override fun back() = Unit
    }

    private fun await(matcher: SemanticsMatcher) = compose.waitUntil(10_000) {
        compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    }

    private fun tap(text: String) {
        await(hasText(text) and hasClickAction())
        compose.onNode(hasText(text) and hasClickAction()).performClick()
    }

    @Test
    fun `from the first start to a finished trip`() {
        val container = AppContainer(ApplicationProvider.getApplicationContext<Application>())
        compose.setContent { AisleTheme(dark = false) { ListScreen(container, nav) } }
        await(hasText("Which shop are you going to?"))
        compose.onNode(hasSetTextAction()).performTextInput("Corner Shop")
        tap("Start my list")
        await(hasText("Your list is empty"))

        compose.onNode(hasSetTextAction()).performTextInput("2 milk, bread")
        compose.onNode(hasSetTextAction()).performImeAction()
        tap("2 × Milk")
        for (key in listOf("1", "2", "0")) tap(key)
        tap("Save £1.20")
        await(hasText("In the trolley: 1"))
        ShadowSystemClock.advanceBy(Duration.ofSeconds(1))

        compose.onNode(hasSetTextAction()).performClick()
        tap("Bread")
        tap("Skip")
        await(hasText("That’s everything"))
        tap("Finish trip")
        await(hasText("2 things in the trolley, £2.40. 1 of them has no price."))
        compose.onNode(hasText("Finish trip") and hasClickAction() and isOnSheet()).performClick()
        await(hasText("Trip finished: 2 things, £2.40"))

        val bought = runBlocking { container.shopping.history(container.shopping.stores.first().single().id).first().single() }
        assertEquals(listOf("milk", "bread"), bought.ticks.map { it.itemKey })
        assertEquals(emptyList<String>(), opened)
    }

    private fun isOnSheet() = hasAnyAncestor(hasAnyChild(hasText("Finish this trip?")))
}
