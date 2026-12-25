package app.aisle.core.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class AislesTest {
    private fun next(current: String?, vararg names: String) = AisleNames.next(names.toList(), current)

    @Test fun `the next aisle has the next number`() {
        assertEquals("Aisle 5", next("Aisle 4", "Aisle 4"))
        assertEquals("aisle 10", next("aisle 9", "aisle 9"))
        assertEquals("12", next("11", "11"))
        assertEquals("4 Wines", next("3 Wines", "3 Wines"))
        assertEquals("Row 2 Bay 4", next("Row 2 Bay 3", "Row 2 Bay 3"))
        assertEquals("Aisle 08", next("Aisle 07", "Aisle 07"))
    }

    @Test fun `the other side of an aisle comes before the next aisle`() {
        assertEquals("Aisle 4 right", next("Aisle 4 left", "Aisle 4 left"))
        assertEquals("Aisle 5 left", next("Aisle 4 right", "Aisle 4 left", "Aisle 4 right"))
        assertEquals("Aisle 4 Right", next("Aisle 4 Left", "Aisle 4 Left"))
        assertEquals("Left 4", next("Right 3", "Left 3", "Right 3"))
        assertEquals("4R", next("4L", "4L"))
        assertEquals("Aisle 5a", next("Aisle 4b", "Aisle 4a", "Aisle 4b"))
    }

    @Test fun `someone who starts on the right goes on on the right`() {
        assertEquals("Aisle 4 left", next("Aisle 4 right", "Aisle 4 right"))
        assertEquals("Aisle 5 right", next("Aisle 4 left", "Aisle 4 right", "Aisle 4 left"))
    }

    @Test fun `a name the shop has already is not suggested`() {
        assertEquals("Aisle 6", next("Aisle 4", "Aisle 4", "Aisle 5"))
        assertEquals("Aisle 5 right", next("Aisle 4 left", "Aisle 4 left", "Aisle 4 right", "Aisle 5 left"))
        assertEquals("Aisle 6", next("Aisle 4", "Aisle 4", "AISLE  5"))
    }

    @Test fun `a place without a number is left out of the count`() {
        assertEquals("Aisle 3", next("Freezers", "Aisle 1", "Aisle 2", "Freezers"))
        assertEquals("Aisle 1", next("Butcher", "Butcher"))
        assertEquals("Aisle 1", next(null))
        assertEquals("Aisle 4", next(null, "Aisle 2", "Aisle 3", "Butcher"))
        assertEquals("A number no aisle has", "Aisle 1", next("Till 99999999999999999999", "Till 99999999999999999999"))
        assertEquals("Aisle 2", next("Behind the 1st pillar", "Aisle 1", "Behind the 1st pillar"))
    }

    private fun after(current: String?, vararg names: String) = AisleNames.after(names.toList(), current)

    @Test fun `someone who is done with an aisle goes on to the one after it, whether the shop has it already or not`() {
        assertEquals("Aisle 2", after("Aisle 1", "Aisle 1", "Aisle 2", "Aisle 3"))
        assertEquals("Aisle 4", after("Aisle 3", "Aisle 1", "Aisle 2", "Aisle 3"))
        assertEquals("one was left out", "Aisle 2", after("Aisle 1", "Aisle 1", "Aisle 3"))
        assertEquals("Aisle 4 right", after("Aisle 4 left", "Aisle 4 left", "Aisle 4 right", "Aisle 5 left"))
        assertEquals("Aisle 5 left", after("Aisle 4 right", "Aisle 4 left", "Aisle 4 right", "Aisle 5 left"))
    }

    @Test fun `after a place without a number comes the one the shop has next`() {
        assertEquals("Bakery", after("Freezers", "Aisle 1", "Freezers", "Bakery"))
        assertEquals("Aisle 2", after("Bakery", "Aisle 1", "Freezers", "Bakery"))
        assertEquals("Aisle 3", after(null, "Aisle 1", "Aisle 2", "Bakery"))
        assertEquals("Aisle 1", after(null))
    }

    private val shop = 1L
    private val zone = ZoneId.of("Europe/London")
    private fun at(day: Int, hour: Int, minute: Int) = LocalDateTime.of(2026, 12, day, hour, minute).atZone(zone).toInstant().toEpochMilli()
    private fun stay(at: Long) = AisleStay(shop, aisleId = 7, lastScanAtMillis = at)

    @Test fun `an aisle counts until twenty minutes go by without a scan`() {
        val stay = stay(at(25, 10, 0))
        assertFalse(stay.isOver(shop, at(25, 10, 0), zone))
        assertFalse(stay.isOver(shop, at(25, 10, 19), zone))
        assertTrue(stay.isOver(shop, at(25, 10, 20), zone))
        assertFalse(stay.copy(lastScanAtMillis = at(25, 10, 15)).isOver(shop, at(25, 10, 30), zone))
    }

    @Test fun `an aisle does not count in another shop or on another day`() {
        assertTrue(stay(at(25, 10, 0)).isOver(2, at(25, 10, 1), zone))
        assertTrue(stay(at(25, 23, 55)).isOver(shop, at(26, 0, 5), zone))
        assertFalse(stay(at(25, 23, 55)).isOver(shop, at(25, 23, 59), zone))
    }

    @Test fun `a clock that is set back a long way ends it, one that is put right by a second does not`() {
        assertTrue(stay(at(25, 10, 0)).isOver(shop, at(25, 9, 0), zone))
        assertFalse(stay(at(25, 10, 0)).isOver(shop, at(25, 10, 0) - 1_000, zone))
    }

    private val four = 4L
    private val five = 5L
    private val six = 6L

    private fun hunch(vararg reads: Pair<String, Long?>) = AisleHunch(four).also { hunch ->
        reads.forEachIndexed { i, (name, last) -> hunch.read(name, last, 1_000L * i) }
    }

    @Test fun `three products in a row from one other aisle say that the user has moved on`() {
        val hunch = hunch("jam" to four, "tea" to five, "coffee" to five)
        assertNull(hunch.elsewhere)
        hunch.read("oats", five, 9_000)
        assertEquals(five, hunch.elsewhere)
        assertEquals("the first of them was read in the other aisle already", 1_000L, hunch.sinceMillis)
    }

    @Test fun `what was never seen says nothing either way`() {
        assertEquals(five, hunch("tea" to five, "new" to null, "coffee" to five, "newer" to null, "oats" to five).elsewhere)
        assertNull(hunch("a" to null, "b" to null, "c" to null, "d" to null).elsewhere)
    }

    @Test fun `a product of this aisle or of a third one starts the count again`() {
        assertNull(hunch("tea" to five, "coffee" to five, "jam" to four, "oats" to five).elsewhere)
        assertNull(hunch("tea" to five, "coffee" to five, "soap" to six, "oats" to five).elsewhere)
        assertEquals(six, hunch("tea" to five, "soap" to six, "bleach" to six, "foil" to six).elsewhere)
    }

    @Test fun `reading the same three labels again and again is not three products`() {
        assertNull(hunch("tea" to five, "tea" to five, "coffee" to five, "tea" to five).elsewhere)
        // By the second time they are known from this aisle, because that is where they were just written down.
        assertEquals(five, hunch("tea" to five, "coffee" to five, "tea" to four, "coffee" to four, "oats" to five).elsewhere)
    }

    @Test fun `once the user says they are still here, that aisle is not asked about again`() {
        val hunch = hunch("tea" to five, "coffee" to five, "oats" to five)
        hunch.ruleOut()
        assertNull(hunch.elsewhere)
        for (i in 0..5) hunch.read("more $i", five, 20_000L + i)
        assertNull(hunch.elsewhere)
        for (i in 0..2) hunch.read("soap $i", six, 30_000L + i)
        assertEquals(six, hunch.elsewhere)
    }

    @Test fun `an aisle can be ruled out before anything was read`() {
        val hunch = AisleHunch(four)
        hunch.ruleOut(five)
        for (i in 0..5) hunch.read("more $i", five, 20_000L + i)
        assertNull(hunch.elsewhere)
    }

    private fun round(at: Long, vararg minutes: Int) =
        TripTrace(at, minutes.map { Sighting("p$it", "P$it", null, at + it * MINUTE, SightingSource.SHELF, it.toLong()) }, tripId = 3)

    @Test fun `a gap of more than three hours starts a new round of the same trip`() {
        val trip = round(NOW, 5, 100, 280, 461, 470)
        assertEquals(
            listOf(NOW to listOf("p5", "p100", "p280"), NOW + 461 * MINUTE to listOf("p461", "p470")),
            trip.rounds().map { round -> round.startedAtMillis to round.sightings.map { it.itemKey } },
        )
        assertEquals(setOf(3L), trip.rounds().map { it.tripId }.toSet())
    }

    @Test fun `a trip without such a gap stays as it is`() {
        val trip = round(NOW, 5, 100, 280)
        assertEquals(listOf(trip), trip.rounds())
        assertEquals(listOf(TripTrace(NOW, emptyList())), TripTrace(NOW, emptyList()).rounds())
    }

    @Test fun `the newest round begins after the last long gap`() {
        assertNull(Rounds.newestStart(emptyList()))
        assertEquals(5 * HOUR, Rounds.newestStart(listOf(6 * HOUR, 0L, HOUR, 5 * HOUR)))
        assertEquals(0L, Rounds.newestStart(listOf(0L, 3 * HOUR)))
    }

    @Test fun `the hours in which anything was noticed tell from when on to look for the newest rounds`() {
        assertEquals(0L, Rounds.hourToStartFrom(emptyList(), 2))
        assertEquals("one round after the other", 100L, Rounds.hourToStartFrom(listOf(102, 101, 100), 2))
        assertEquals("three hours are not yet a gap", 94L, Rounds.hourToStartFrom(listOf(100, 97, 94, 90, 80), 1))
        assertEquals(90L, Rounds.hourToStartFrom(listOf(100, 97, 94, 90, 80), 2))
        assertEquals("fewer rounds than asked for", 80L, Rounds.hourToStartFrom(listOf(100, 97, 94, 90, 80), 9))
    }

    @Test fun `a scan with an aisle counts as in the shop, however long after everything else`() {
        fun scan(name: String, at: Long, aisle: Aisle?) = Sighting(name, name, null, at, SightingSource.PRODUCT_SCAN, aisle = aisle)
        val trip = TripTrace(NOW, listOf(scan("bran", NOW, Aisle(1, "Aisle 1")), scan("beans", NOW + 10 * MINUTE, null), scan("home", NOW + 2 * HOUR, null)))
        assertEquals("and so does what is looked up soon after it", listOf("bran", "beans"), trip.inShop().map { it.itemKey })
    }
}
