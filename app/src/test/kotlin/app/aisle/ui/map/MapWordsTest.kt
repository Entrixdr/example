package app.aisle.ui.map

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import app.aisle.core.map.Aisle
import app.aisle.core.map.Certainty
import app.aisle.core.map.MapSection
import app.aisle.ui.map.MadeUpShop.Companion.item
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class MapWordsTest {
    private val belfast = ZoneId.of("Europe/London")
    private fun at(text: String) = LocalDateTime.parse(text).atZone(belfast).toInstant().toEpochMilli()

    @Test
    fun `how long ago goes by the calendar`() {
        val now = at("2026-12-19T09:00")
        val expected = listOf(
            "2026-12-19T00:01" to "today", "2026-12-18T23:59" to "yesterday", "2026-12-16T12:00" to "3 days ago",
            "2026-12-05T12:00" to "2 weeks ago", "2026-10-25T12:00" to "7 weeks ago", "2026-09-18T12:00" to "3 months ago",
            "2024-12-01T12:00" to "2 years ago", "2027-01-01T00:00" to "today",
        )
        assertEquals(expected.map { it.second }, expected.map { ago(at(it.first), now, belfast) })
    }

    @Test
    fun `two long months in a row are never one month`() {
        val now = at("2026-09-01T09:00")
        assertEquals("8 weeks ago", ago(at("2026-07-02T09:00"), now, belfast))
        assertEquals("2 months ago", ago(at("2026-07-01T09:00"), now, belfast))
    }

    private fun stop(number: Int, vararg wanted: String, certainty: Certainty = Certainty.SETTLED, isStale: Boolean = false) = Stop(
        MapSection("s$number", "Section $number", null, emptyList(), certainty, isStale, 0), number,
        wanted.mapIndexed { i, name -> item(number * 10L + i, name) },
    )

    private val stops = listOf(stop(1, "Bananas"), stop(2), stop(3, "Milk"), stop(4), stop(5), stop(6, "Bleach", "Foil"), stop(7))

    @Test
    fun `the next stop is the nearest one ahead with something to get`() {
        assertEquals("s3" to "Where you were last", nextStop(stops, "s3")!!.let { it.stop.id to it.whereabouts() })
        assertEquals("s6" to "2 stops on", nextStop(stops, "s4")!!.let { it.stop.id to it.whereabouts() })
        assertEquals("s3" to "1 stop on", nextStop(stops, "s2")!!.let { it.stop.id to it.whereabouts() })
    }

    @Test
    fun `when nothing is left ahead it is the nearest one back`() {
        assertEquals("s6" to "1 stop back", nextStop(stops, "s7")!!.let { it.stop.id to it.whereabouts() })
        assertEquals("s1" to "3 stops back", nextStop(stops.map { if (it.number > 1) it.copy(toGet = emptyList()) else it }, "s4")!!.let { it.stop.id to it.whereabouts() })
    }

    @Test
    fun `before the first scan it counts from the door`() {
        assertEquals("First stop from the door", nextStop(stops, null)!!.whereabouts())
        assertEquals("Stop 3 from the door", nextStop(stops.drop(1), null)!!.whereabouts())
        assertNull(nextStop(stops.map { it.copy(toGet = emptyList()) }, "s1"))
        assertNull(nextStop(emptyList(), null))
    }

    @Test
    fun `a stop is described in words, with what matters first`() {
        assertEquals(
            "Section 6, stop 6 of 7. 2 on your list: Bleach, Foil. You were last here. No two trips agree it is here yet, so this is a sketch. Not seen lately.",
            spoken(stop(6, "Bleach", "Foil", certainty = Certainty.SKETCH, isStale = true), 7, isHere = true),
        )
        assertEquals("Section 2, stop 2 of 7. Three or more trips agree it is here.", spoken(stops[1], 7, isHere = false))
        val inAisle = stops[1].copy(section = stops[1].section.copy(aisle = Aisle(4, "Aisle 4")))
        assertEquals("Section 2, Aisle 4, stop 2 of 7. Three or more trips agree it is here.", spoken(inAisle, 7, isHere = false))
    }

    @Test
    fun `long lists of names are cut short`() {
        assertEquals("a, b", names(listOf("a", "b"), most = 2))
        assertEquals("a, b and 2 more", names(listOf("a", "b", "c", "d"), most = 2))
        assertEquals("Yogurts", shorter("Yogurts and desserts"))
        assertEquals("Cheese", shorter("Cheese, butter and spreads"))
        assertNull(shorter("Butcher"))
    }

    private val block = Size(30f, 20f)

    private fun rects(names: List<PlanName>, scale: Float) = PlanLabels(names, 2f).at(scale, block, Rect(-20f, -40f, 40f, 20f)).mapIndexed { i, placed ->
        placed?.let {
            val size = if (it.isShort) names[i].short!! else names[i].whole
            Rect(Offset((names[i].x * scale).toFloat(), (-names[i].y * scale).toFloat()) + it.from, size)
        }
    }

    @Test
    fun `names on the plan never cover each other or a block, and the important ones stay`() {
        val names = List(24) { PlanName((it * 7 % 6) * 3.0, (it * 5 % 4) * 3.0 + it * 0.1, Size(90f, 34f), Size(40f, 17f)) }
        for (scale in listOf(8f, 14f, 25f, 60f)) {
            val rects = rects(names, scale)
            val shown = rects.filterNotNull()
            for ((i, a) in shown.withIndex()) for (b in shown.drop(i + 1)) assertTrue("$scale $a $b", !a.overlaps(b))
            for (name in names) {
                val middle = Offset((name.x * scale).toFloat(), (-name.y * scale).toFloat())
                val covered = Rect(middle - Offset(15f, 10f), block)
                assertTrue(shown.none(covered::overlaps))
            }
            assertNotNull("the most important one", rects[0])
        }
        assertTrue("closer shows more", rects(names, 60f).count { it != null } > rects(names, 8f).count { it != null })
        assertEquals(24, rects(names, 60f).count { it != null })
    }

    @Test
    fun `a name with something on the list lies over a quiet block before it is left out`() {
        val around = listOf(-1.0 to 0.0, 1.0 to 0.0, 0.0 to 1.0, 0.0 to -1.0, -1.0 to 1.0, 1.0 to 1.0, -1.0 to -1.0, 1.0 to -1.0)
        fun placed(isWanted: Boolean, areOthersWanted: Boolean) = PlanLabels(
            listOf(PlanName(0.0, 0.0, Size(40f, 16f), null, isWanted)) + around.map { (x, y) -> PlanName(x, y, Size(500f, 16f), null, areOthersWanted) }, 2f,
        ).at(34f, block, Rect(-5f, -5f, 5f, 5f)).first()
        assertNull(placed(isWanted = false, areOthersWanted = false))
        assertNotNull(placed(isWanted = true, areOthersWanted = false))
        assertNull("not over another one that is wanted", placed(isWanted = true, areOthersWanted = true))
    }

    @Test
    fun `names do not run off the edge`() {
        val names = listOf(PlanName(0.0, 0.0, Size(90f, 30f), null), PlanName(9.0, 0.0, Size(90f, 30f), null))
        val placed = PlanLabels(names, 2f).at(20f, block, reach = Rect(-1f, -5f, 15f, 5f))
        assertTrue("to the right, as the left edge is near", placed[0]!!.from.x > 0)
        assertEquals("in the middle below", -45f, placed[1]!!.from.x, 0f)
    }

    private val bounds = PlanBounds(0.0, 0.0, 20.0, 10.0)
    private fun camera() = PlanCamera(bounds, PlanMargins(50f, 40f, 60f), largestScale = 100f).apply { screen = IntSize(500, 700) }

    @Test
    fun `the whole plan is on screen at first, the door at the bottom`() {
        val camera = camera()
        val corners = listOf(0.0 to 0.0, 20.0 to 10.0).map { (x, y) -> camera.toScreen(x, y) }
        assertEquals(20f, camera.scale, 0f)
        assertTrue("$corners", corners[0].x >= 50 && corners[1].x <= 450 && corners[1].y >= 40 && corners[0].y <= 640)
        assertTrue(corners[0].y > corners[1].y)
    }

    @Test
    fun `pinching keeps the place under the fingers and cannot lose the plan`() {
        val camera = camera()
        val before = camera.toScreen(5.0, 5.0)
        camera.pinch(before, Offset.Zero, 2f)
        assertEquals(before.x, camera.toScreen(5.0, 5.0).x, 0.5f)
        assertEquals(40f, camera.scale, 0f)
        camera.pinch(before, Offset(9_000f, 9_000f), 1f)
        assertTrue(camera.toScreen(0.0, 0.0).x <= 100.5f)
        camera.pinch(before, Offset.Zero, 0.01f)
        assertTrue("never smaller than the whole", camera.isWhole)
        assertEquals(before, camera.toScreen(5.0, 5.0))
        camera.pinch(before, Offset.Zero, 1_000f)
        assertEquals(100f, camera.scale, 0.01f)
    }

    @Test
    fun `the scale bar is a round number that fits`() {
        assertEquals(listOf(10, 5, 2, 1, 1), listOf(9f, 15f, 40f, 80f, 150f).map { scaleBarMetres(it, 96f) })
    }

    @Test
    fun `the sample shop is what the screenshots say it is`() = runBlocking {
        val state = MadeUpShop.afterEightTrips().state(MadeUpShop.list)
        assertEquals(8, state.map.tripsUsed)
        assertTrue(state.stops.any { it.section.isStale })
        assertEquals(setOf("Veda", "Nappies"), state.missing.map { it.item.name }.toSet())
    }
}
