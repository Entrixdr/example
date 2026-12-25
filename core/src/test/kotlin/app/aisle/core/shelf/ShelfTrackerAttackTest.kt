package app.aisle.core.shelf

import app.aisle.core.OcrBox
import app.aisle.core.PackSize
import app.aisle.core.SizeUnit
import app.aisle.core.UnitPrice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** What a hand-held camera does to the readings: shake, gaps, misreads, walking along the shelf and moving closer. */
class ShelfTrackerAttackTest {
    private val names = listOf(
        "Alpro Vanilla Yogurt", "Yakult Original", "Benecol Raspberry", "Clover Spread", "Lurpak Slightly Salted",
        "Philadelphia Light", "Cathedral City Mature", "Denny Pork Sausages", "Heinz Baked Beans", "Kelloggs Corn Flakes",
        "Weetabix Biscuits", "Punjana Tea Bags", "Tayto Cheese Onion", "Veda Malted Loaf", "Ormo Potato Bread",
        "Dale Farm Butter", "Birds Custard Powder", "McVities Digestives", "Jacobs Crackers", "Bisto Gravy Granules",
        "Colmans Mustard", "Hellmanns Mayonnaise", "Uncle Bens Rice", "Dolmio Bolognese", "Napolina Tomatoes",
        "John West Tuna", "Ambrosia Rice Pudding", "Robinsons Orange Squash", "Fairy Washing Liquid", "Andrex Toilet Tissue",
    )

    private fun tag(name: String, price: Long, x: Int, y: Int = 400, width: Int = 200, height: Int = 100, size: PackSize? = PackSize(500.0, SizeUnit.G)) =
        ShelfTag(name, price, size, null, null, OcrBox(x, y, x + width, y + height), ReadQuality.GOOD)

    private fun ShelfTag.moved(dx: Int, dy: Int) =
        copy(box = OcrBox(box.left + dx, box.top + dy, box.right + dx, box.bottom + dy))

    private fun ShelfTag.scaled(by: Double) =
        copy(box = OcrBox((box.left * by).toInt(), (box.top * by).toInt(), (box.right * by).toInt(), (box.bottom * by).toInt()))

    private fun row(count: Int, step: Int = 250) = List(count) { tag(names[it], 199L + 37 * it, 40 + step * it) }

    @Test
    fun `a shaking hand gives the same tags in the same order`() {
        val random = Random(1)
        val tracker = ShelfTracker()
        val shelf = row(5)
        repeat(40) { frame ->
            val seen = tracker.add(shelf.map { it.moved(random.nextInt(41) - 20, random.nextInt(41) - 20) }.shuffled(random))
            if (frame >= 2) assertEquals(shelf.map { it.name to it.priceCents }, seen.map { it.name to it.priceCents })
        }
    }

    @Test
    fun `tags that drop out of a third of the frames stay on screen`() {
        val random = Random(2)
        val tracker = ShelfTracker()
        val shelf = row(5)
        var before = emptyList<Long>()
        repeat(60) { frame ->
            val now = tracker.add(shelf.filter { random.nextInt(3) != 0 }).map { it.priceCents }
            assertEquals("frame $frame changed the order", before, now.take(before.size))
            if (frame >= 10) assertEquals("frame $frame", shelf.map { it.priceCents }.toSet(), now.toSet())
            before = now
        }
    }

    @Test
    fun `going from one nameless tag to the next one does not mix their prices`() {
        val tracker = ShelfTracker()
        repeat(6) { tracker.add(listOf(tag("", 260, 400, size = null))) }
        repeat(4) { tracker.add(emptyList()) }
        var seen = emptyList<ShelfTag>()
        repeat(4) { seen = tracker.add(listOf(tag("", 350, 405, size = null))) }
        assertTrue(seen.toString(), 350L in seen.map { it.priceCents })
    }

    @Test
    fun `a run of misreads does not pass for the price that was read more often`() {
        val tracker = ShelfTracker()
        var seen = emptyList<ShelfTag>()
        for (cents in listOf(384L, 384, 384, 384, 384, 384, 2384, 384, 2384, 2384, 2384)) seen = tracker.add(listOf(tag(names[0], cents, 100)))
        assertTrue(seen.toString(), seen.single().let { it.priceCents == 384L || it.quality == ReadQuality.DOUBTFUL })
    }

    @Test
    fun `a wrong price is never certain while the right one is being read too`() {
        val random = Random(8)
        repeat(40) { round ->
            val tracker = ShelfTracker()
            val shelf = row(6)
            val truth = shelf.associate { it.name to it.priceCents }
            val recent = ArrayDeque<List<Long>>()
            repeat(40) {
                val view = shelf.filter { random.nextInt(5) != 0 }.map { t ->
                    val moved = t.moved(random.nextInt(21) - 10, random.nextInt(21) - 10)
                    when (random.nextInt(8)) {
                        0 -> moved.copy(priceCents = t.priceCents + 2000)
                        1 -> moved.copy(priceCents = 100L + random.nextInt(900))
                        2 -> moved.copy(name = "", size = null)
                        3 -> moved.copy(name = t.name.drop(3))
                        else -> moved
                    }
                }
                recent += view.map { it.priceCents }
                if (recent.size > 6) recent.removeFirst()
                for (t in tracker.add(view)) {
                    if (t.quality == ReadQuality.DOUBTFUL) continue
                    val right = truth.entries.single { it.key.takeLast(5) == t.name.takeLast(5) }.value
                    assertTrue("round $round shows $t", t.priceCents == right || recent.none { right in it })
                }
            }
        }
    }

    @Test
    fun `a tag misread every other frame is never shown at two prices and never as certain`() {
        for (firstWrong in listOf(true, false)) {
            val tracker = ShelfTracker()
            val shown = mutableListOf<ShelfTag>()
            repeat(30) { frame ->
                val seen = tracker.add(listOf(tag(names[0], if ((frame % 2 == 0) == firstWrong) 849 else 349, 100), tag(names[1], 225, 400)))
                val here = seen.filter { it.name == names[0] }
                assertTrue("frame $frame shows ${here.map { it.priceCents }}", here.size <= 1)
                shown += here
            }
            assertTrue("prices swap: ${shown.map { it.priceCents }}", shown.map { it.priceCents }.zipWithNext().count { (a, b) -> a != b } <= 1)
            assertTrue("shown as certain", shown.none { it.quality == ReadQuality.GOOD })
        }
    }

    @Test
    fun `an occasional misread never reaches the screen`() {
        val tracker = ShelfTracker()
        repeat(40) { frame ->
            val seen = tracker.add(listOf(tag(names[0], if (frame % 4 == 1) 849 else 349, 100)))
            assertTrue(seen.all { it.priceCents == 349L })
            if (frame >= 6) assertEquals(1, seen.size)
        }
    }

    @Test
    fun `a misread without a name does not make a second tag at the same spot`() {
        val tracker = ShelfTracker()
        repeat(30) { frame ->
            val seen = tracker.add(listOf(if (frame % 2 == 0) tag(names[0], 349, 100) else tag("", 849, 100, size = null)))
            assertTrue("frame $frame shows ${seen.map { it.priceCents }}", seen.size <= 1)
        }
    }

    @Test
    fun `two different products at one price side by side stay two`() {
        val random = Random(3)
        val tracker = ShelfTracker()
        repeat(20) { frame ->
            val seen = tracker.add(listOf(tag(names[0], 230, 100), tag(names[1], 230, 320)).map { it.moved(random.nextInt(31) - 15, 0) })
            if (frame >= 2) assertEquals(listOf(names[0], names[1]), seen.map { it.name })
        }
    }

    @Test
    fun `two nameless tags at one price side by side stay two`() {
        val random = Random(4)
        val tracker = ShelfTracker()
        repeat(20) { frame ->
            val seen = tracker.add(listOf(tag("", 125, 100, size = null), tag("", 125, 420, size = null)).map { it.moved(random.nextInt(31) - 15, 0) })
            if (frame >= 2) assertEquals(2, seen.size)
        }
    }

    @Test
    fun `packs of one product at different prices are different packs`() {
        val tracker = ShelfTracker()
        val packs = listOf(4849L, 4279L, 4729L).mapIndexed { i, price -> tag("Turkey Fillet", price, 100 + 250 * i, size = null) }
        repeat(12) { frame ->
            val seen = tracker.add(packs)
            if (frame >= 2) assertEquals(listOf(4849L, 4279L, 4729L), seen.map { it.priceCents })
        }
    }

    @Test
    fun `packs stacked close together keep their own prices when they come and go`() {
        val random = Random(5)
        val tracker = ShelfTracker()
        val packs = listOf(tag("Turkey Fillet", 4279, 400, 80, 110, 60, null), tag("Turkey Fillet", 4729, 405, 250, 110, 60, null))
        repeat(40) {
            val seen = tracker.add(packs.filter { random.nextInt(4) != 0 })
            assertTrue(seen.map { it.priceCents }.toString(), seen.map { it.priceCents }.toSet().size == seen.size)
            assertTrue(seen.all { it.priceCents == 4279L || it.priceCents == 4729L })
        }
        assertEquals(setOf(4279L, 4729L), tracker.add(packs).map { it.priceCents }.toSet())
    }

    @Test
    fun `walking along a shelf of thirty tags reads each one once and right`() {
        for (repeatPrices in listOf(false, true)) {
            val random = Random(6)
            val tracker = ShelfTracker()
            val shelf = List(30) { tag(names[it], if (repeatPrices) listOf(199L, 230L, 125L)[it % 3] else 150L + 17 * it, 260 * it) }
            val truth = shelf.associate { it.name to it.priceCents }
            val everSeen = LinkedHashSet<String>()
            var camera = -1000
            while (camera < 260 * 30) {
                val view = shelf.map { it.moved(-camera + random.nextInt(11) - 5, random.nextInt(11) - 5) }
                    .filter { it.box.left >= 0 && it.box.right <= 1000 && random.nextInt(8) != 0 }
                val seen = tracker.add(view)
                assertEquals("twice at $camera", seen.size, seen.map { it.name }.toSet().size)
                seen.forEach { assertEquals(it.name, truth[it.name], it.priceCents) }
                everSeen += seen.map { it.name }
                camera += 60
            }
            assertEquals(names.toSet(), everSeen.toSet())
        }
    }

    @Test
    fun `moving closer does not turn a tag into two`() {
        val tracker = ShelfTracker()
        val shelf = row(3)
        val scales = List(8) { 1.0 } + List(8) { 1.0 + it * 0.12 } + List(8) { 1.84 }
        scales.forEachIndexed { frame, scale ->
            val seen = tracker.add(shelf.map { it.scaled(scale) })
            if (frame >= 2) assertEquals("scale $scale", shelf.map { it.priceCents }, seen.map { it.priceCents })
        }
    }

    @Test
    fun `one photo read at two scales keeps what both readings agree on`() {
        val tracker = ShelfTracker(needed = 2, window = 2)
        val shelf = row(4) + tag("", 125, 40, 900, size = null) + tag("", 125, 400, 900, size = null)
        tracker.add(shelf + tag(names[9], 799, 1200))
        val seen = tracker.add(shelf.map { it.scaled(0.5) } + tag(names[9], 199, 600, 200, 100, 50))
        assertEquals(shelf.map { it.priceCents }, seen.map { it.priceCents })
    }

    @Test
    fun `one photo read at two scales never reports a price only one reading had`() {
        val tracker = ShelfTracker(needed = 2, window = 2)
        tracker.add(listOf(tag(names[0], 849, 100)))
        assertTrue(tracker.add(listOf(tag(names[0], 349, 100).scaled(2.0))).isEmpty())
    }

    @Test
    fun `details some frames miss are filled by what most frames say`() {
        val tracker = ShelfTracker()
        val full = tag(names[0], 230, 100).copy(printedUnitPrice = UnitPrice(46.0, SizeUnit.G, 100.0))
        val odd = full.copy(size = PackSize(50.0, SizeUnit.G))
        val bare = full.copy(name = "", size = null, printedUnitPrice = null)
        var last = emptyList<ShelfTag>()
        for (reading in listOf(full, bare, odd, full, bare, full)) last = tracker.add(listOf(reading))
        assertEquals(names[0], last.single().name)
        assertEquals(PackSize(500.0, SizeUnit.G), last.single().size)
        assertEquals(UnitPrice(46.0, SizeUnit.G, 100.0), last.single().printedUnitPrice)
    }

    @Test
    fun `a tag out of view stays a while and then goes`() {
        val tracker = ShelfTracker()
        repeat(6) { tracker.add(row(2)) }
        assertEquals(2, tracker.add(emptyList()).size)
        var frames = 1
        while (tracker.add(emptyList()).isNotEmpty()) assertTrue("still there after ${++frames} empty frames", frames < 100)
        assertTrue("gone after $frames", frames >= 6)
    }

    @Test
    fun `looking at another shelf with a different price in the same place does not mix them`() {
        val tracker = ShelfTracker()
        repeat(6) { tracker.add(listOf(tag(names[0], 230, 100))) }
        var seen = emptyList<ShelfTag>()
        repeat(6) { seen = tracker.add(listOf(tag(names[5], 175, 100, size = PackSize(180.0, SizeUnit.G)))) }
        val fresh = seen.single { it.priceCents == 175L }
        assertEquals(names[5], fresh.name)
        assertEquals(PackSize(180.0, SizeUnit.G), fresh.size)
        assertNotEquals(ReadQuality.DOUBTFUL, fresh.quality)
    }

    @Test
    fun `reset forgets everything`() {
        val tracker = ShelfTracker()
        repeat(6) { tracker.add(row(2)) }
        tracker.reset()
        assertTrue(tracker.add(row(2)).isEmpty())
    }
}
