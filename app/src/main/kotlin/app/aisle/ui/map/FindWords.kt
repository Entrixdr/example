package app.aisle.ui.map

import app.aisle.core.map.Aisle
import app.aisle.core.map.Found
import app.aisle.core.map.Guess
import app.aisle.core.map.SeenPlace
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** "Plain flour and Baking powder" */
internal fun both(names: List<String>): String = names.joinToString(" and ")

/** "Next to Plain flour and Baking powder". Null for something that was noticed by itself. */
internal fun SeenPlace.nextTo(): String? = beside.takeIf { it.isNotEmpty() }?.let { "Next to ${both(it)}" }

/** "Seen today", or when it was not, from when on it may be somewhere else. */
internal fun SeenPlace.seenInWords(nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    if (mayHaveMoved) "Not seen since ${dayInWords(lastSeenAtMillis, nowMillis, zone)}, so it may have moved" else "Seen ${ago(lastSeenAtMillis, nowMillis, zone)}"

/** Where else it was seen, in one line. */
internal fun SeenPlace.alsoInWords(nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val where = aisle?.let { "in ${it.name}" } ?: "somewhere else"
    return if (mayHaveMoved) "Was also $where, not seen there since ${dayInWords(lastSeenAtMillis, nowMillis, zone)}" else "Also $where, seen ${ago(lastSeenAtMillis, nowMillis, zone)}"
}

/** "3 November", with the year when it is not this one. */
private fun dayInWords(thenMillis: Long, nowMillis: Long, zone: ZoneId): String {
    val then = Instant.ofEpochMilli(thenMillis).atZone(zone).toLocalDate()
    val now = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
    return when {
        then >= now -> "earlier today"
        then == now.minusDays(1) -> "yesterday"
        else -> then.format(if (then.year == now.year) DAY else DAY_AND_YEAR)
    }
}

private val DAY = DateTimeFormatter.ofPattern("d MMMM", Locale.UK)
private val DAY_AND_YEAR = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.UK)

/** "Aisle 3", "was in Aisle 3" for one that may have moved, null when nobody said which. */
private fun SeenPlace.aisleInWords(): String? = aisle?.let { if (mayHaveMoved) "was in ${it.name}" else it.name }

/** The answer as someone would say it. [under] is the section on the map, for something without an aisle. */
internal fun spoken(found: Found, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault(), under: String? = null): String {
    val where = listOfNotNull(found.place.aisleInWords() ?: "no aisle given", found.place.nextTo()?.replaceFirstChar(Char::lowercase)).joinToString(", ")
    return listOfNotNull(
        "Close match".takeIf { found.isOnlyClose }, found.name, where.replaceFirstChar(Char::uppercase),
        under?.takeIf { found.place.aisle == null }?.let { "On the map under $it" }, found.place.seenInWords(nowMillis, zone), *found.otherPlaces.map { it.alsoInWords(nowMillis, zone) }.toTypedArray(),
    ).joinToString(". ") + "."
}

internal fun Guess.why(): String = "Things like it are there: ${both(like)}"

internal fun spoken(guess: Guess): String =
    if (guess.aisle == null) "A guess: maybe near ${both(guess.like)}. Nobody has seen it there."
    else "A guess: maybe ${guess.aisle!!.name}. ${guess.why()}. Nobody has seen it there."

/** "1 product", "12 products" */
internal fun products(count: Int) = if (count == 1) "1 product" else "$count products"

/** For "Taken out of Aisle 3". */
internal fun takenFrom(aisle: Aisle?) = if (aisle == null) "Taken off the map" else "Taken out of ${aisle.name}"
