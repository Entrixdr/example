package app.aisle.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import app.aisle.core.formatCents

/** The user's currency symbol, provided once at the top of the app. */
val LocalCurrency = staticCompositionLocalOf { "£" }

@Composable
fun money(cents: Long): String = formatCents(cents, LocalCurrency.current)
