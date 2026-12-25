package app.aisle.core.map

import app.aisle.core.itemKey
import java.time.Instant
import java.time.ZoneId

/** A shop's own name for one of its places: "Aisle 4", "Aisle 4 left", "Freezers", "Butcher". */
data class Aisle(val id: Long, val name: String)

/** Which aisle someone said they are in, and when they last scanned something there. */
data class AisleStay(val storeId: Long, val aisleId: Long, val lastScanAtMillis: Long) {
    /** True when they may be anywhere by now and have to say it again. */
    fun isOver(storeId: Long, nowMillis: Long, zone: ZoneId): Boolean {
        fun dayOf(millis: Long) = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
        return storeId != this.storeId || Walks.gap(lastScanAtMillis, nowMillis) >= FORGOTTEN_MILLIS || dayOf(lastScanAtMillis) != dayOf(nowMillis)
    }

    /** How long it still counts if nothing is scanned, leaving the end of the day aside. */
    fun leftMillis(nowMillis: Long): Long = (FORGOTTEN_MILLIS - Walks.gap(lastScanAtMillis, nowMillis)).coerceAtLeast(0)

    private companion object {
        const val FORGOTTEN_MILLIS = 20 * 60_000L
    }
}

/**
 * Notices that someone who said they are in [aisle] has probably walked on: several products in a row were last seen in one
 * other aisle. It only asks. A stand at the end of an aisle has things from all over the shop.
 */
class AisleHunch(private val aisle: Long) {
    private val read = HashSet<String>()
    private val ruledOut = HashSet<Long>()
    private var other: Long? = null
    private var inARow = 0

    /** When the first of the products that say so was read, so that they can be put right. */
    var sinceMillis = 0L
        private set

    /** The aisle they are probably in, null while nothing says that they moved. */
    val elsewhere: Long? get() = other.takeIf { inARow >= SEVERAL && it !in ruledOut }

    /** [lastAisle] is where the product was last seen before now, null when it never was or without an aisle. */
    fun read(itemKey: String, lastAisle: Long?, atMillis: Long) {
        if (!read.add(itemKey) || lastAisle == null) return
        if (lastAisle != other) {
            other = lastAisle.takeIf { it != aisle }
            inARow = 0
            sinceMillis = atMillis
        }
        if (other != null) inARow++
    }

    /** For when the user says they are still here. */
    fun ruleOut() {
        other?.let(ruledOut::add)
    }

    private companion object {
        const val SEVERAL = 3
    }
}

/** What the next place in a shop is probably called. */
object AisleNames {
    private const val FIRST = "Aisle 1"

    /** The last number in the name, but not the one in "1st". */
    private val NUMBER = Regex("\\d+(?!\\d|(?:st|nd|rd|th)\\b)(?!.*\\d)", RegexOption.IGNORE_CASE)
    private val SIDE = Regex("(?<!\\p{L})(left|right)(?!\\p{L})|(?<=\\d)\\s?([lrab])(?!\\p{L})", RegexOption.IGNORE_CASE)
    private val OTHER_SIDE = mapOf("left" to "right", "right" to "left", "l" to "r", "r" to "l", "a" to "b", "b" to "a")

    /**
     * The name after [current], or after the last numbered one when that has no number. [names] are those the shop has, in
     * their order, and none of them is suggested.
     */
    fun next(names: List<String>, current: String?): String {
        val taken = names.map(::itemKey)
        var name = current?.takeIf { numberIn(it) != null } ?: names.lastOrNull { numberIn(it) != null } ?: return FIRST
        do name = after(name, taken) while (itemKey(name) in taken)
        return name
    }

    private fun after(name: String, taken: List<String>): String {
        val other = otherSide(name) ?: return oneOn(name)
        val at = taken.indexOf(itemKey(other))
        return when {
            at < 0 -> other
            at < taken.indexOf(itemKey(name)) -> oneOn(other)
            else -> oneOn(name)
        }
    }

    private fun numberIn(name: String): MatchResult? = NUMBER.find(name)?.takeIf { it.value.toLongOrNull() != null }

    private fun oneOn(name: String): String {
        val number = numberIn(name) ?: return name
        return name.replaceRange(number.range, (number.value.toLong() + 1).toString().padStart(number.value.length, '0'))
    }

    private fun otherSide(name: String): String? {
        val side = SIDE.find(name)?.groups?.let { it[1] ?: it[2] } ?: return null
        val other = OTHER_SIDE.getValue(side.value.lowercase())
        val inCase = when {
            side.value == side.value.uppercase() -> other.uppercase()
            side.value[0].isUpperCase() -> other.replaceFirstChar(Char::uppercase)
            else -> other
        }
        return name.replaceRange(side.range, inCase)
    }
}
