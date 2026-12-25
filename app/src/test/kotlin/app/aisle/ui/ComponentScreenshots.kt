package app.aisle.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.core.diet.Verdict
import app.aisle.ui.components.MainButton
import app.aisle.ui.components.PriceText
import app.aisle.ui.components.SideButton
import app.aisle.ui.components.VerdictBanner
import app.aisle.ui.theme.AisleTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
class ComponentScreenshots {
    @get:Rule val compose = createComposeRule()

    private fun shoot(name: String, dark: Boolean) {
        compose.setContent {
            AisleTheme(dark) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        PriceText(3140, style = MaterialTheme.typography.displaySmall)
                        PriceText(499)
                        PriceText(850, prefix = "~", style = MaterialTheme.typography.titleLarge)
                        VerdictBanner(Verdict.CONFLICT, "Contains milk", "skimmed milk powder")
                        VerdictBanner(Verdict.MAY_CONTAIN, "May contain soy", "lecithin")
                        VerdictBanner(Verdict.UNKNOWN, "Can't tell", "No ingredients list")
                        VerdictBanner(Verdict.NOTHING_FOUND, "Nothing found, check the label", "")
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            MainButton("Add to cart", {})
                            SideButton("Skip", {})
                        }
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage("build/shots/$name.png")
    }

    @Test fun light() = shoot("components_light", false)

    @Test fun dark() = shoot("components_dark", true)
}
