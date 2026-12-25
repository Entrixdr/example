package app.aisle.core.shelf

import app.aisle.core.OcrBox
import app.aisle.core.PackSize
import app.aisle.core.SizeUnit.G
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** Names that come from a barcode, some frames after the price was first read. */
class ShelfTrackerBarcodeTest {
    private val cream = ListedProduct("Elmlea Double Cream", PackSize(270.0, G))
    private val custard = ListedProduct("Avonmore Fresh Custard", PackSize(500.0, G))

    private fun tag(cents: Long, left: Int = 100, name: String = "", top: Int = 400) =
        ShelfTag(name, cents, null, null, null, OcrBox(left, top, left + 180, top + 64), ReadQuality.DOUBTFUL, isBare = name.isEmpty())

    /** Under the price of [tag], to the right. */
    private fun under(tag: ShelfTag, digits: String) =
        SeenBarcode(digits, OcrBox(tag.box.left + 100, tag.box.bottom + 14, tag.box.right + 40, tag.box.bottom + 44))

    private fun ShelfTracker.learn(barcodes: List<SeenBarcode>, products: Map<String, ListedProduct?>) =
        learn(inView().join(barcodes).associateWith { products[it.digits] })

    private val products = mapOf("cream" to cream, "custard" to custard)

    private fun ShelfTag.moved(dx: Int, dy: Int = 0) = copy(box = OcrBox(box.left + dx, box.top + dy, box.right + dx, box.bottom + dy))

    @Test fun `a barcode seen once names its tag for as long as the tag is shown`() {
        val tracker = ShelfTracker()
        val random = Random(1)
        tracker.add(listOf(tag(270)))
        tracker.learn(listOf(under(tag(270), "cream")), products)
        repeat(60) { i ->
            val seen = tracker.add(if (random.nextInt(4) == 0) emptyList() else listOf(tag(270).moved(random.nextInt(30) - 15)))
            if (i >= 6) assertEquals("frame $i", listOf(Triple(cream.name, cream.size, 270L)), seen.map { Triple(it.name, it.size, it.priceCents) })
        }
        assertEquals(ReadQuality.GOOD, tracker.tags().single().quality)
    }

    @Test fun `a name that appears halfway changes nothing else`() {
        val names = listOf("", "ELMEA DOUB", "", "ELMLEA")
        val tracker = ShelfTracker()
        val shown = (0 until 30).map { i ->
            val shelf = listOf(tag(270, 100, names[i % 4]), tag(410, 500, "MADEIRA CAKE"), tag(99, 900))
            val seen = tracker.add(shelf)
            if (i == 9) tracker.learn(listOf(under(shelf[0], "cream"), under(shelf[2], "custard")), products)
            seen
        }
        assertTrue("no tag twice, none lost", shown.drop(2).all { frame -> frame.map { it.priceCents } == listOf(270L, 410L, 99L) })
        assertTrue(shown.drop(10).all { frame -> frame.map { it.name } == listOf(cream.name, "MADEIRA CAKE", custard.name) })
    }

    @Test fun `the readings from before the barcode still count`() {
        val tracker = ShelfTracker()
        repeat(2) { assertTrue(tracker.add(listOf(tag(270, name = "ELMLEA DOUBLE"))).isEmpty()) }
        tracker.learn(listOf(under(tag(270), "cream")), products)
        assertEquals(cream.name, tracker.add(listOf(tag(270, name = "ELMLEA DOUBLE"))).single().name)
    }

    @Test fun `a barcode read from an older frame goes to the tag that was there then`() {
        val tracker = ShelfTracker()
        tracker.add(listOf(tag(270, 100), tag(99, 500)))
        val then = tracker.inView()
        val barcodes = listOf(under(tag(270, 100), "cream"), under(tag(99, 500), "custard"))
        // The phone moves on by exactly one tag while the barcodes are being read.
        for (i in 1..10) tracker.add(listOf(tag(270, 100), tag(99, 500)).map { it.moved(-40 * i) })
        tracker.learn(then.join(barcodes).associateWith { products[it.digits] })
        assertEquals(mapOf(270L to cream.name, 99L to custard.name), tracker.tags().associate { it.priceCents to it.name })
    }

    @Test fun `the closest barcode ever seen is the tag's own`() {
        val tracker = ShelfTracker()
        val far = SeenBarcode("custard", OcrBox(340, 440, 460, 470))
        repeat(3) { tracker.add(listOf(tag(270))) }
        tracker.learn(listOf(far), products)
        assertEquals(custard.name, tracker.tags().single().name)
        tracker.learn(listOf(under(tag(270), "cream")), products)
        assertEquals(cream.name, tracker.tags().single().name)
        repeat(5) {
            tracker.learn(listOf(far), products)
            assertEquals(cream.name, tracker.add(listOf(tag(270))).single().name)
        }
    }

    @Test fun `a barcode moves to the tag it stands on once that one can be read`() {
        val tracker = ShelfTracker()
        val mine = tag(270, 100)
        val hidden = tag(99, 400)
        val between = SeenBarcode("custard", OcrBox(335, 480, 455, 510))
        repeat(3) { tracker.add(listOf(mine)) }
        tracker.learn(listOf(between), products)
        assertEquals(custard.name, tracker.tags().single().name)
        repeat(3) { tracker.add(listOf(mine, hidden)) }
        tracker.learn(listOf(between), products)
        assertEquals(mapOf(270L to "", 99L to custard.name), tracker.tags().associate { it.priceCents to it.name })
    }

    @Test fun `another tag that turns up in the same spot does not inherit the name`() {
        val tracker = ShelfTracker()
        repeat(4) { tracker.add(listOf(tag(270))) }
        val before = tracker.inView()
        tracker.learn(listOf(under(tag(270), "cream")), products)
        repeat(8) { tracker.add(listOf(tag(199))) }
        assertEquals(listOf(199L to ""), tracker.tags().map { it.priceCents to it.name })
        tracker.learn(before.join(listOf(under(tag(270), "cream"))).associateWith { cream })
        assertEquals("nor from a picture taken before", "", tracker.tags().single().name)
        tracker.learn(listOf(under(tag(199), "custard")), products)
        assertEquals(custard.name, tracker.tags().single().name)
    }

    @Test fun `a price that was misread at first keeps the barcode seen with the right one`() {
        val tracker = ShelfTracker()
        repeat(3) { tracker.add(listOf(tag(2700))) }
        repeat(8) { i ->
            tracker.add(listOf(tag(270)))
            if (i == 1) tracker.learn(listOf(under(tag(270), "cream")), products)
        }
        assertEquals(listOf(270L to cream.name), tracker.tags().map { it.priceCents to it.name })
    }

    @Test fun `another barcode has to be seen twice in the same place`() {
        val tracker = ShelfTracker()
        repeat(4) { tracker.add(listOf(tag(270))) }
        fun names(vararg digits: String) = digits.map { tracker.learn(listOf(under(tag(270), it)), products).single().name }
        assertEquals(List(4) { cream.name }, names("cream", "custard", "cream", "custard"))
        assertEquals(custard.name, names("custard").single())
    }

    @Test fun `a barcode that is not listed changes nothing`() {
        val tracker = ShelfTracker()
        val plain = ShelfTracker()
        repeat(8) {
            tracker.learn(listOf(under(tag(270), "unknown")), products)
            assertEquals(plain.add(listOf(tag(270, name = "ELMLEA"))), tracker.add(listOf(tag(270, name = "ELMLEA"))))
        }
    }

    @Test fun `labels for one product stay one row when only one of their barcodes was read`() {
        val tracker = ShelfTracker()
        val pair = listOf(tag(270, 100, "ELMLEA DOUBLE"), tag(270, 500, "ELMLEA DOUBLE"))
        repeat(3) { tracker.add(pair) }
        assertEquals(1, ShelfComparer.rank(tracker.tags(), false).ranked.size)
        tracker.learn(listOf(under(pair[0], "cream")), products)
        assertEquals(listOf(cream.name), ShelfComparer.rank(tracker.tags(), false).ranked.map { it.tag.name })
    }

    @Test fun `nameless tags at one price do not share a product`() {
        val tracker = ShelfTracker()
        val pair = listOf(tag(270, 100), tag(270, 500))
        repeat(3) { tracker.add(pair) }
        tracker.learn(listOf(under(pair[0], "cream")), products)
        assertEquals(listOf(cream.name, ""), tracker.tags().map { it.name })
    }

    @Test fun `a clear name of another product is not overruled, however often the barcode is read`() {
        val tracker = ShelfTracker()
        val plain = ShelfTracker()
        val names = listOf("MADEIRA CAKE", "", "MADEIRA CAKE", "MADEIRA", "XK ZR")
        repeat(40) { i ->
            val shelf = listOf(tag(270, name = names[i % names.size]))
            assertEquals("frame $i", plain.add(shelf), tracker.add(shelf))
            assertEquals("frame $i", plain.tags(), tracker.learn(listOf(under(tag(270), "cream")), products))
        }
    }

    @Test fun `once the listed name shows, single odd readings do not take it away`() {
        val tracker = ShelfTracker()
        val names = listOf("ELMEA DOUBL", "ROSEMARY", "ELMEA DOUBL", "", "ELMLEA DOUBLE NEW RECIPE", "ELMEA DOUBL")
        repeat(4) { tracker.add(listOf(tag(270, name = "ELMEA DOUBL"))) }
        tracker.learn(listOf(under(tag(270), "cream")), products)
        repeat(30) { i ->
            val name = names[i % names.size]
            assertEquals(cream.name, tracker.add(listOf(tag(270, name = name))).single().name)
        }
    }

    @Test fun `tells what tags were called before`() {
        val tracker = ShelfTracker()
        repeat(3) { tracker.add(listOf(tag(270, name = "ELMEA DOUBL"), tag(410, 500, "MADEIRA CAKE"))) }
        assertTrue(tracker.renamed().isEmpty())
        tracker.learn(listOf(under(tag(270), "cream")), products)
        repeat(8) { tracker.add(emptyList()) }
        assertEquals(mapOf("ELMEA DOUBL" to cream.name), tracker.renamed())
    }

    @Test fun `reset forgets the barcodes too`() {
        val tracker = ShelfTracker()
        repeat(3) { tracker.add(listOf(tag(270))) }
        val before = tracker.inView()
        tracker.reset()
        tracker.learn(before.join(listOf(under(tag(270), "cream"))).associateWith { cream })
        repeat(3) { tracker.add(listOf(tag(270))) }
        assertEquals("", tracker.tags().single().name)
    }

    /** Five labels, a hand that moves [step] pixels between frames, and a recognizer that misses one tag in five. */
    private fun namesOnAlikeLabels(step: Int, seed: Long): Pair<Double, List<String>> {
        val random = Random(seed)
        val listed = List(5) { "code$it" to ListedProduct("Product ${'A' + it}", null) }.toMap()
        val tracker = ShelfTracker()
        val wrong = mutableListOf<String>()
        var named = 0
        var seen = 0
        repeat(80) { i ->
            val camera = step * (if (i / 4 % 2 == 0) i % 4 else 4 - i % 4)
            val shelf = List(5) { tag(100, 300 * it).moved(random.nextInt(16) - camera, random.nextInt(16)) }
            val shown = tracker.add(shelf.filter { random.nextInt(5) != 0 })
            for (tag in shown) {
                val at = shelf.indexOfFirst { it.box == tag.box }
                if (at < 0) continue
                if (tag.name.isNotEmpty() && tag.name != "Product ${'A' + at}") wrong += "seed $seed, step $step, frame $i: ${tag.name} on ${'A' + at}"
                if (i >= 20) seen++
                if (i >= 20 && tag.name.isNotEmpty()) named++
            }
            if (i % 2 == 0) tracker.learn(shelf.mapIndexed { n, tag -> under(tag, "code$n") }.filter { random.nextInt(2) == 0 }, listed)
        }
        return named.toDouble() / seen to wrong
    }

    @Test fun `nameless labels at one price keep their own names`() {
        for (step in listOf(0, 40, 80)) {
            val runs = (1L..20L).map { namesOnAlikeLabels(step, it) }
            assertEquals(emptyList<String>(), runs.flatMap { it.second }.take(10))
            val share = runs.map { it.first }.average()
            assertTrue("step $step: $share", share >= if (step == 0) 0.99 else 0.9)
        }
    }

    @Test fun `nameless labels at one price are hardly ever mixed up when the picture jumps`() {
        val runs = (1L..20L).map { namesOnAlikeLabels(150, it) }
        val wrong = runs.flatMap { it.second }
        assertTrue("${wrong.size} of about 6400: ${wrong.take(10)}", wrong.size < 64)
    }

    @Test fun `walking along a shelf of nameless labels names each one once and right`() {
        val random = Random(5)
        val tracker = ShelfTracker()
        val shelf = List(20) { tag(150L + 17 * it, 300 * it) }
        val listed = List(20) { "code$it" to ListedProduct("Product ${'A' + it}", null) }.toMap()
        val everNamed = mutableSetOf<Long>()
        var camera = -800
        while (camera < 300 * 20) {
            val view = shelf.map { it.moved(-camera, random.nextInt(9)) }.filter { it.box.left >= 0 && it.box.right <= 1100 }
            val seen = tracker.add(view.filter { random.nextInt(8) != 0 })
            val barcodes = shelf.mapIndexed { i, t -> under(t.moved(-camera), "code$i") }
                .filter { it.box.left >= 0 && it.box.right <= 1100 && random.nextInt(3) == 0 }
            tracker.learn(barcodes, listed)
            assertEquals(seen.size, seen.map { it.priceCents }.toSet().size)
            for (t in seen.filter { it.name.isNotEmpty() }) {
                assertEquals(listed.getValue("code${(t.priceCents - 150) / 17}").name, t.name)
                everNamed += t.priceCents
            }
            camera += 50
        }
        assertEquals(20, everNamed.size)
        assertNotNull(tracker.tags())
    }
}
