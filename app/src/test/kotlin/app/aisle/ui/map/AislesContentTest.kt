package app.aisle.ui.map

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.core.map.Aisle
import app.aisle.ui.list.LargeText
import app.aisle.ui.list.LargeTextRule
import app.aisle.ui.list.PHONE
import app.aisle.ui.list.SMALL_PHONE
import app.aisle.ui.list.shoot
import app.aisle.ui.theme.AisleTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE, application = Application::class)
class AislesContentTest {
    @get:Rule(order = 0) val largeText = LargeTextRule()
    @get:Rule(order = 1) val compose = createComposeRule()

    private val done = mutableListOf<Any?>()
    private val names = listOf("Aisle 1", "Aisle 2 left", "Aisle 2 right", "Aisle 3", "Freezers", "Butcher", "The long shelf by the tills with the magazines")
    private var state by mutableStateOf<AislesState?>(null)
    private val actions = AislesActions(
        add = { done += "add $it" }, move = { id, by -> done += "$id by $by" },
        startRenaming = { id -> done += "rename $id"; state = state!!.copy(renaming = id?.let(::Renaming)) },
        rename = { done += "to $it" }, remove = { done += "remove $it" }, notSavedSeen = { done += "not saved" },
    )

    private fun show(names: List<String> = this.names, dark: Boolean = false) {
        state = AislesState(names.mapIndexed { i, name -> Aisle(i + 1L, name) })
        compose.setContent { AisleTheme(dark) { Surface(color = MaterialTheme.colorScheme.background) { AislesContent(state, { done += "back" }, actions) } } }
    }

    private fun button(name: String) = compose.onNode(hasClickAction() and hasText(name) and !hasSetTextAction())

    @Test
    fun `an aisle is picked, and what can be done with it stays where it is`() {
        show()
        button("Aisle 2 left").performClick().assertIsSelected()
        button("Move down").performClick()
        button("Move up").performClick()
        state = state!!.copy(aisles = listOf(state!!.aisles[1], state!!.aisles[0]) + state!!.aisles.drop(2))
        button("Aisle 2 left").assertIsSelected()
        button("Move up").assertIsNotEnabled()
        button("Freezers").performClick()
        button("Remove").performClick()
        compose.onNodeWithText("Remove Freezers?").assertIsDisplayed()
        button("Keep it").performClick()
        button("Remove").performClick()
        compose.onNode(hasText("Remove") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        assertEquals(listOf<Any?>("2 by 1", "2 by -1", "remove 5"), done)
        state = state!!.copy(aisles = state!!.aisles.filter { it.id != 5L })
        button("Add Aisle 4").assertIsDisplayed()
        compose.onNodeWithText("Remove Freezers?").assertDoesNotExist()
    }

    @Test
    fun `a name that is taken is said, and nothing typed is lost`() {
        show()
        button("Aisle 3").performClick()
        button("Rename").performClick()
        val field = compose.onNode(hasSetTextAction() and hasText("Name of the aisle"))
        field.performTextReplacement("Freezers")
        compose.onNode(hasText("Rename") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        state = state!!.copy(renaming = Renaming(4, isTaken = true))
        compose.onNodeWithText("Another aisle has that name. Give this one a different name.", useUnmergedTree = true).assertExists()
        compose.onNode(hasSetTextAction() and hasText("Freezers")).assertExists()
        assertEquals(listOf<Any?>("rename 4", "to Freezers"), done)
    }

    @Test
    fun `the next aisle is suggested, and any other can be typed`() {
        show()
        button("Add Aisle 4").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Bakery")
        button("Add Bakery").performClick()
        button("Add Aisle 4").assertIsDisplayed()
        assertEquals(listOf<Any?>("add Aisle 4", "add Bakery"), done)
    }

    private fun shootEach(name: String, dark: Boolean = false) {
        show(dark = dark)
        shoot("${name}_none_picked")
        button("Aisle 2 right").performClick()
        compose.waitForIdle()
        for (tool in listOf("Move up", "Move down", "Rename", "Remove")) {
            val size = button(tool).assertIsDisplayed().fetchSemanticsNode().size
            assertTrue("$tool is $size", size.height >= 48 * compose.density.density && size.width >= 48 * compose.density.density)
        }
        shoot(name)
    }

    @Test fun `picture`() = shootEach("aisles")
    @Test fun `picture, dark`() = shootEach("aisles_dark", dark = true)
    @Config(qualifiers = SMALL_PHONE) @LargeText
    @Test fun `picture, small phone, large letters`() = shootEach("aisles_large")
    @Config(qualifiers = "w891dp-h411dp-land-mdpi")
    @Test fun `picture, on its side`() = shootEach("aisles_side")
    @Config(qualifiers = "w891dp-h411dp-land-mdpi") @LargeText
    @Test fun `picture, on its side, large letters, dark`() = shootEach("aisles_side_large_dark", dark = true)

    @Test fun `picture without any`() {
        show(emptyList())
        button("Add Aisle 1").assertIsDisplayed()
        shoot("aisles_empty")
    }

    @Test fun `pictures of the questions`() {
        show()
        button("Aisle 2 right").performClick()
        button("Remove").performClick()
        compose.waitForIdle()
        shoot("aisles_remove")
        button("Keep it").performClick()
        button("Rename").performClick()
        state = state!!.copy(renaming = Renaming(3, isTaken = true))
        compose.waitForIdle()
        shoot("aisles_rename")
    }
}
