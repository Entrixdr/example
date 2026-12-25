package app.aisle.ui.map

import app.aisle.core.map.Aisle
import app.aisle.core.map.Found
import app.aisle.core.map.Guess
import app.aisle.core.map.SeenPlace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class FindWordsTest {
    private val belfast = ZoneId.of("Europe/London")
    private fun at(text: String) = LocalDateTime.parse(text).atZone(belfast).toInstant().toEpochMilli()
    private val now = at("2026-12-19T15:00")

    private fun place(aisle: String? = "Aisle 3", vararg beside: String, seen: String = "2026-12-19T09:00", mayHaveMoved: Boolean = false) =
        SeenPlace(aisle?.let { Aisle(3, it) }, null, beside.toList(), at(seen), mayHaveMoved)

    private fun found(place: SeenPlace, vararg others: SeenPlace, isOnlyClose: Boolean = false) =
        Found("cornflour", "Cornflour 250g", place, others.toList(), setOf("cornflour"), isOnlyClose)

    @Test
    fun `an answer says the product, the aisle, what it stands next to and when it was seen`() {
        assertEquals(
            "Cornflour 250g. Aisle 3, next to Plain flour and Baking powder. Seen today.",
            spoken(found(place("Aisle 3", "Plain flour", "Baking powder")), now, belfast),
        )
    }

    @Test
    fun `an old answer says so before anyone is sent there`() {
        assertEquals(
            "Cornflour 250g. Was in Aisle 3, next to Plain flour. Not seen since 3 November, so it may have moved.",
            spoken(found(place("Aisle 3", "Plain flour", seen = "2026-11-03T12:00", mayHaveMoved = true)), now, belfast),
        )
        val since = listOf("2026-12-19T09:00", "2026-12-18T09:00", "2026-12-12T09:00", "2025-12-30T09:00").map { place(seen = it, mayHaveMoved = true).seenInWords(now, belfast) }
        assertEquals(listOf("earlier today", "yesterday", "12 December", "30 December 2025").map { "Not seen since $it, so it may have moved" }, since)
    }

    @Test
    fun `a second place is told apart from the first`() {
        assertEquals(
            "Cornflour 250g. Aisle 3. Seen today. Also in Offers, seen 3 days ago. Was also in Freezers, not seen there since 3 November.",
            spoken(found(place(), place("Offers", seen = "2026-12-16T12:00"), place("Freezers", seen = "2026-11-03T12:00", mayHaveMoved = true)), now, belfast),
        )
    }

    @Test
    fun `without an aisle it says so, and the neighbours and the map have to do`() {
        assertEquals("Cornflour 250g. No aisle given, next to Plain flour. Seen today.", spoken(found(place(null, "Plain flour")), now, belfast))
        assertEquals("Cornflour 250g. No aisle given. On the map under Baking. Seen today.", spoken(found(place(null)), now, belfast, under = "Baking"))
        assertEquals("the aisle says it better", "Cornflour 250g. Aisle 3. Seen today.", spoken(found(place()), now, belfast, under = "Baking"))
        assertEquals("Cornflour 250g. No aisle given. Seen today.", spoken(found(place(null)), now, belfast))
        assertNull(place().nextTo())
    }

    @Test
    fun `a close match and a guess are called that first`() {
        assertEquals("Close match. Cornflour 250g. Aisle 3. Seen today.", spoken(found(place(), isOnlyClose = true), now, belfast))
        assertEquals(
            "A guess: maybe Aisle 3. Things like it are there: Caster sugar and Plain flour. Nobody has seen it there.",
            spoken(Guess(Aisle(3, "Aisle 3"), null, listOf("Caster sugar", "Plain flour"))),
        )
        assertEquals("A guess: maybe near Caster sugar. Nobody has seen it there.", spoken(Guess(null, null, listOf("Caster sugar"))))
    }
}
