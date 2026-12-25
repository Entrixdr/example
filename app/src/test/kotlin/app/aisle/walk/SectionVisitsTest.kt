package app.aisle.walk

import app.aisle.core.map.Sighting
import app.aisle.core.map.SightingSource
import app.aisle.core.map.StoreMapper
import app.aisle.core.map.TripTrace
import app.aisle.core.walk.WalkPoint
import app.aisle.data.Walk
import app.aisle.data.keyOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SectionVisitsTest {
    private val start = 1_000_000_000L
    private var views = 0L

    private fun shelf(at: Long, vararg names: String): List<Sighting> {
        val view = ++views
        return names.map { Sighting(keyOf(it), it, 100, start + at, SightingSource.SHELF, view) }
    }

    private fun tick(at: Long, name: String) = Sighting(keyOf(name), name, null, start + at, SightingSource.PICKED_UP)
    private fun product(at: Long, name: String) = Sighting(keyOf(name), name, null, start + at, SightingSource.PRODUCT_SCAN)

    private val fruit = arrayOf("Bananas", "Gala apples", "Red grapes")
    private val desserts = arrayOf("Avonmore custard", "Sherry trifle", "Chocolate mousse")
    private val crisps = arrayOf("Tortilla chips", "Cheese and onion crisps", "Salted popcorn")

    private fun trip(vararg sightings: List<Sighting>) = TripTrace(start, sightings.toList().flatten().sortedBy { it.atMillis })
    private val shelves = trip(shelf(0, *fruit), shelf(200_000, *desserts), shelf(400_000, *crisps))
    private val finder = SectionFinder(StoreMapper.build(listOf(shelves), start + 500_000))
    private val walk = Walk(7, start + 1_000, listOf(0L, 100_000, 420_000).map { WalkPoint(start + 1_000 + it, it / 1e4, 0.0, 0.1) })

    private fun visits(vararg trips: TripTrace, walk: Walk = this.walk) = SectionVisits.of(walk, trips.toList(), finder).visits.map {
        finder.map.sections.single { section -> section.id == it.sectionId }.products.first().itemKey to it.atMillis - start
    }

    private fun first(names: Array<String>) = finder.map.sections.single { s -> s.products.any { it.itemKey == keyOf(names[0]) } }.products.first().itemKey

    @Test
    fun `everything read in one view is one visit, at the moment it was first read`() {
        assertEquals(listOf(first(fruit) to 0L, first(desserts) to 200_000L, first(crisps) to 400_000L), visits(shelves))
        val walked = SectionVisits.of(walk, listOf(shelves), finder)
        assertEquals(walk.startedAtMillis, walked.startedAtMillis)
        assertEquals(walk.path, walked.path)
    }

    @Test
    fun `ticks and product scans are visits too, and things that are nowhere on the map are not`() {
        val seen = visits(TripTrace(start, listOf(tick(10_000, "Bananas"), product(210_000, "Custard"), tick(220_000, "Nappies"), product(230_000, "Pears"))))
        assertEquals(listOf(first(fruit) to 10_000L, first(desserts) to 210_000L), seen)
        assertEquals("a packet checked at home", emptyList<Any>(), visits(trip(listOf(product(210_000, "Custard")))))
    }

    @Test
    fun `a misread name still counts`() {
        assertEquals(listOf(first(desserts) to 5_000L), visits(trip(shelf(5_000, "Avonmre Custard"))))
    }

    @Test
    fun `ticking everything at the till is no walk through the shop`() {
        val till = listOf("Bananas", "Custard", "Tortilla chips", "Sherry trifle").mapIndexed { i, name -> tick(410_000L + i * 1_500, name) }
        assertEquals(listOf(first(fruit) to 0L), visits(trip(shelf(0, *fruit), till)))
        assertEquals("three in a row can be one shelf", 3, visits(trip(till.take(3))).size)
    }

    @Test
    fun `only what happened during the walk counts, give or take two minutes`() {
        val before = trip(shelf(-130_000, *crisps), shelf(-100_000, *fruit))
        val after = trip(shelf(530_000, *desserts), shelf(560_000, *crisps))
        assertEquals(listOf(first(fruit) to -100_000L, first(desserts) to 530_000L), visits(before, after))
        assertEquals("a walk without a step", 1, visits(before, walk = Walk(8, start, emptyList())).size)
    }

    @Test
    fun `the finder tells seen from probably near`() {
        assertNotNull(finder.sectionOf("custard"))
        assertNull(finder.sectionOf(keyOf("Pears")))
        assertNotNull("fruit goes with fruit", finder.find(keyOf("Pears")))
        assertNull(finder.find(keyOf("Nappies")))
        assertNull("remembered as well", finder.find(keyOf("Nappies")))
    }
}
