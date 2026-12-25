package app.aisle.core

import kotlin.math.abs

/** Formats [cents] for display, e.g. `$3.49` or `-$0.50`. Money is always Long cents in this app. */
fun formatCents(cents: Long, symbol: String = "$"): String {
    val sign = if (cents < 0) "-" else ""
    val a = abs(cents)
    return "$sign$symbol${a / 100}.${(a % 100).toString().padStart(2, '0')}"
}
