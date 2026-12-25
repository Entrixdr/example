package app.aisle.ui.components

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.ui.list.SMALL_PHONE
import app.aisle.ui.theme.AisleTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = SMALL_PHONE, application = Application::class)
class ButtonsTest {
    @get:Rule val compose = createComposeRule()

    private fun lines(text: String): List<String> {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.single().let { layout -> List(layout.lineCount) { text.substring(layout.getLineStart(it), layout.getLineEnd(it)).trim() } }
    }

    @Test fun `two buttons beside each other break no word, however large the letters are`() {
        compose.setContent {
            AisleTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                    for ((one, other) in listOf("Type a product" to "Next: Aisle 5", "Rename" to "Remove")) {
                        Row(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
                            SideButton(one, {}, Modifier.weight(1f))
                            MainButton(other, {}, Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        assertEquals(listOf("Type a", "product"), lines("Type a product"))
        assertEquals(listOf("Next:", "Aisle 5"), lines("Next: Aisle 5"))
        assertEquals(listOf("Rename"), lines("Rename"))
        assertEquals(listOf("Remove"), lines("Remove"))
    }
}
