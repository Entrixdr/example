package app.aisle.ui.receipt

import android.app.Application
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.data.AppContainer
import app.aisle.ui.AisleNav
import app.aisle.ui.shelf.Page
import app.aisle.ui.theme.AisleTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi", application = Application::class)
class ReceiptScreenTest {
    @get:Rule val compose = createComposeRule()

    private val opened = mutableListOf<String>()
    private val nav = object : AisleNav {
        override fun toList() { opened += "list" }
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
    private val model = ReceiptViewModel(AppContainer(ApplicationProvider.getApplicationContext()).shopping, SavedStateHandle())
    private lateinit var systemBack: OnBackPressedDispatcher

    private fun show() = compose.setContent {
        systemBack = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
        AisleTheme(false) { ReceiptScreen(model, nav) }
    }

    private fun photograph() = runBlocking {
        model.takingPhoto()
        model.photoTaken(ImageBitmap(9, 9))
        model.readPhoto {
            Page(900, 400).text("Whole Milk", 60, 60, 34).text("1.45", 700, 60, 34).text("Bananas", 60, 110, 34).text("1.00", 700, 110, 34).frame()
        }
    }

    @Test fun `leaving a receipt that was read in part has to be confirmed`() {
        photograph()
        show()
        compose.runOnIdle { systemBack.onBackPressed() }
        compose.onNodeWithText("Leave the receipt?").assertIsDisplayed()
        compose.onNodeWithText("Stay").performClick()
        compose.onNodeWithText("2 lines read").assertIsDisplayed()
        assertEquals(emptyList<String>(), opened)

        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Leave").performClick()
        assertEquals(listOf("back"), opened)
    }

    @Test fun `turning the phone keeps the question and what was read`() {
        photograph()
        val turned = StateRestorationTester(compose)
        turned.setContent {
            systemBack = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            AisleTheme(false) { ReceiptScreen(model, nav) }
        }
        compose.runOnIdle { systemBack.onBackPressed() }
        turned.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Leave the receipt?").assertIsDisplayed()
        compose.onNodeWithText("Stay").performClick()
        compose.onNodeWithText("2 lines read").assertIsDisplayed()
        assertEquals(emptyList<String>(), opened)
    }

    @Test fun `with nothing read there is nothing to ask`() {
        show()
        compose.runOnIdle { assertFalse(systemBack.hasEnabledCallbacks()) }
        compose.onNodeWithText("Go back").performClick()
        assertEquals(listOf("back"), opened)
    }
}
