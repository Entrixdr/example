package app.aisle.ui

import androidx.compose.runtime.Composable
import app.aisle.ui.components.MainButton

/** Stands in for the walk along the shelves until that screen is there. */
@Composable
internal fun AddShelvesScreen(nav: AisleNav) = MainButton("Add shelves", nav::back)
