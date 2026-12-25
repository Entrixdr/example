package app.aisle.ui

import android.app.Application
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class AisleNavTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var nav: ControllerNav

    private fun start() = compose.setContent {
        val controller = rememberNavController()
        nav = remember(controller) { ControllerNav(controller) }
        NavHost(controller, startDestination = ListRoute) {
            composable<ListRoute> { Text("list") }
            composable<ShelfRoute> { Text("shelf") }
            composable<ReceiptRoute> { Text("receipt") }
            composable<MapRoute> { Text("map") }
            composable<AislesRoute> { Text("aisles") }
            composable<AddShelvesRoute> { Text("add shelves, ${it.destination.route}") }
        }
    }

    private fun go(there: ControllerNav.() -> Unit) {
        compose.runOnUiThread { nav.there() }
        compose.waitForIdle()
    }

    @Test fun `the list can be reached from another tab`() {
        start()
        go { toShelf() }
        compose.onNodeWithText("shelf").assertExists()
        go { toList() }
        compose.onNodeWithText("list").assertExists()
    }

    @Test fun `the list can be reached from the receipt`() {
        start()
        go { toReceipt() }
        compose.onNodeWithText("receipt").assertExists()
        go { toList() }
        compose.onNodeWithText("list").assertExists()
    }

    @Test fun `a question for a product always gets to the map itself`() {
        start()
        go { toFind() }
        compose.onNodeWithText("map").assertExists()
        go { toFind() }
        compose.onNodeWithText("map").assertExists()
        go { toAisles() }
        go { toFind() }
        compose.onNodeWithText("map").assertExists()
        go { toAisles() }
        go { toShelf() }
        go { toFind() }
        compose.onNodeWithText("map").assertExists()
        go { back() }
        compose.onNodeWithText("list").assertExists()
    }

    @Test fun `going back twice at once does not close the list too`() {
        start()
        go { toReceipt() }
        go { back(); back() }
        compose.onNodeWithText("list").assertExists()
    }

    @Test fun `adding shelves leads back to where it was opened`() {
        start()
        go { toShelf() }
        go { toAddShelves(); toAddShelves() }
        compose.onNodeWithText("add shelves, add-shelves").assertExists()
        go { back() }
        compose.onNodeWithText("shelf").assertExists()
    }
}
