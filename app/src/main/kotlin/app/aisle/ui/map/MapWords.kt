package app.aisle.ui.map

import androidx.compose.runtime.Composable
import app.aisle.core.map.Certainty
import app.aisle.core.map.MapProduct
import app.aisle.core.map.MapSection
import app.aisle.ui.components.money
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

internal fun onYourList(count: Int) = "$count on your list"

/** "Custard, trifle and 2 more" */
internal fun names(names: List<String>, most: Int = names.size): String {
    val shown = names.take(most).joinToString(", ")
    return if (names.size <= most) shown else "$shown and ${names.size - most} more"
}

internal fun Certainty.inWords() = when (this) {
    Certainty.SKETCH -> "No two trips agree it is here yet, so this is a sketch."
    Certainty.LIKELY -> "Two trips agree it is here."
    Certainty.SETTLED -> "Three or more trips agree it is here."
}

internal const val NOT_LATELY = "not seen lately"

internal fun Next.whereabouts(): String = when {
    stopsOn == null -> if (stop.number == 1) "First stop from the door" else "Stop ${stop.number} from the door"
    stopsOn == 0 -> "Where you were last"
    stopsOn == 1 -> "1 stop on"
    stopsOn > 0 -> "$stopsOn stops on"
    stopsOn == -1 -> "1 stop back"
    else -> "${-stopsOn} stops back"
}

/** "Dairy, Aisle 4", or "Dairy" when nobody said where it is. */
internal fun MapSection.inAisle(): String = listOfNotNull(label, aisle?.name).joinToString(", ")

/** One stop as a few short sentences, in the order they matter. */
internal fun spoken(stop: Stop, of: Int, isHere: Boolean): String = listOfNotNull(
    "${stop.section.inAisle()}, stop ${stop.number} of $of.",
    if (stop.toGet.isEmpty()) null else "${onYourList(stop.toGet.size)}: ${stop.toGet.joinToString(", ") { it.name }}.",
    "You were last here.".takeIf { isHere },
    stop.section.certainty.inWords(),
    "Not seen lately.".takeIf { stop.section.isStale },
).joinToString(" ")

/** "today", "3 weeks ago". Goes by the calendar: late yesterday evening is yesterday. */
internal fun ago(thenMillis: Long, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val then = Instant.ofEpochMilli(thenMillis).atZone(zone).toLocalDate()
    val now = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
    val days = ChronoUnit.DAYS.between(then, now)
    return when {
        days <= 0 -> "today"
        days == 1L -> "yesterday"
        days < 14 -> "$days days ago"
        days < 62 -> "${days / 7} weeks ago"
        days < 730 -> "${ChronoUnit.MONTHS.between(then, now)} months ago"
        else -> "${days / 365} years ago"
    }
}

/** "£2.00, 3 weeks ago" */
@Composable
internal fun lastSeen(product: MapProduct, nowMillis: Long): String {
    val price = product.lastPriceCents ?: return "seen ${ago(product.lastSeenAtMillis, nowMillis)}"
    return "${money(price)}, ${ago(product.lastPriceAtMillis ?: product.lastSeenAtMillis, nowMillis)}"
}
