package app.aisle.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration

/**
 * A phone on its side: what usually stands one below the other has to go side by side. Before Android 15 the phone's own
 * buttons are not counted in the width, which leaves 592 of the 640 dp of a small phone.
 */
@Composable
@ReadOnlyComposable
internal fun isLowWindow() = LocalConfiguration.current.run { screenHeightDp < 480 && screenWidthDp >= 560 }
