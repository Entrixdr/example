package app.aisle.core.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MapLayoutTest {
    private fun section(id: String) =
        MapSection(id, id, null, emptyList(), Certainty.SKETCH, isStale = false, lastSeenAtMillis = 0)

    private fun map(vararg ids: String) = StoreMap(ids.map(::section), null, 1)

    private fun places(map: StoreMap, columns: Int) =
        MapLayout.place(map, columns).associate { it.section.id to (it.row to it.column) }

    @Test fun `the path winds, first row left to right and the next back again`() {
        assertEquals(
            mapOf("a" to (0 to 0), "b" to (0 to 1), "c" to (0 to 2), "d" to (1 to 2), "e" to (1 to 1), "f" to (1 to 0), "g" to (2 to 0)),
            places(map("a", "b", "c", "d", "e", "f", "g"), 3),
        )
    }

    @Test fun `neighbours in walking order are always next to each other`() {
        for (count in 0..23) for (columns in 1..6) {
            val placed = MapLayout.place(map(*Array(count) { "$it" }), columns)
            assertEquals(count, placed.map { it.row to it.column }.toSet().size)
            for ((a, b) in placed.zipWithNext()) assertEquals(1, abs(a.row - b.row) + abs(a.column - b.column))
            assertTrue(placed.all { it.column in 0 until columns })
        }
    }

    @Test fun `a new section moves nothing that comes before it`() {
        val before = places(map("a", "b", "d", "e"), 2)
        val inserted = places(map("a", "b", "c", "d", "e"), 2)
        val appended = places(map("a", "b", "d", "e", "f"), 2)
        for (id in listOf("a", "b")) assertEquals(before[id], inserted[id])
        for (id in before.keys) assertEquals(before[id], appended[id])
    }

    @Test fun `an impossible number of columns becomes one column`() {
        assertEquals(mapOf("a" to (0 to 0), "b" to (1 to 0)), places(map("a", "b"), 0))
        assertEquals(mapOf("a" to (0 to 0), "b" to (1 to 0)), places(map("a", "b"), -3))
        assertEquals(emptyList<PlacedSection>(), MapLayout.place(map(), 3))
    }
}
