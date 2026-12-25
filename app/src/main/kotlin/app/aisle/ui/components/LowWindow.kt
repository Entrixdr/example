package app.aisle.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/**
 * A phone on its side: what usually stands one below the other has to go side by side. Before Android 15 the phone's own
 * buttons are not counted in the width, which leaves 592 of the 640 dp of a small phone.
 */
@Composable
@ReadOnlyComposable
internal fun isLowWindow() = LocalConfiguration.current.run { screenHeightDp < 480 && screenWidthDp >= 560 }

/** For the few places that neither grow nor scroll: there larger letters would be cut off. */
@Composable
internal fun LettersUpTo(largest: Float, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides if (density.fontScale > largest) Density(density.density, largest) else density, content)
}
