package app.aisle.core.shelf

import app.aisle.core.MultiBuy
import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.core.PackSize
import app.aisle.core.SizeUnit.G
import app.aisle.core.SizeUnit.KG
import app.aisle.core.UnitPrice
import java.util.Random
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfTrackerTest {
    private val granola = tag("Oat Crunchy Granola", 230, left = 100, size = PackSize(500.0, G))
    private val jam = tag("Strawberry Jam", 89, left = 500)

    private fun tag(
        name: String,
        cents: Long,
        left: Int = 100,
        top: Int = 100,
        size: PackSize? = null,
        printed: UnitPrice? = null,
        multiBuy: MultiBuy? = null,
        member: Long? = null,
        quality: ReadQuality = ReadQuality.GOOD,
    ) = ShelfTag(name, cents, size, printed, multiBuy, OcrBox(left, top, left + 200, top + 80), quality, member)

    private fun ShelfTag.moved(dx: Int, dy: Int = 0, scale: Double = 1.0) = copy(
        box = OcrBox(((box.left + dx) * scale).roundToInt(), ((box.top + dy) * scale).roundToInt(), ((box.right + dx) * scale).roundToInt(), ((box.bottom + dy) * scale).roundToInt()),
    )

    private fun ShelfTracker.feed(vararg frames: List<ShelfTag>) = frames.map { add(it) }

    @Test fun `a tag shows once the same price was read three times`() {
        val shown = ShelfTracker().feed(listOf(granola), listOf(granola), listOf(granola))
        assertEquals(listOf(0, 0, 1), shown.map { it.size })
        assertEquals(granola, shown.last().single())
    }

    @Test fun `the three readings may have gaps but must fall within the window`() {
        val n = emptyList<ShelfTag>()
        assertEquals(1, ShelfTracker().feed(listOf(granola), n, listOf(granola), n, n, listOf(granola)).last().size)
        assertEquals(0, ShelfTracker().feed(listOf(granola), n, n, listOf(granola), n, n, listOf(granola)).last().size)
    }

    @Test fun `a single misread price never shows`() {
        val tracker = ShelfTracker()
        val wrong = granola.copy(priceCents = 280)
        val shown = tracker.feed(listOf(granola), listOf(wrong), listOf(granola), listOf(granola), listOf(wrong), listOf(granola))
        assertTrue(shown.flatten().all { it.priceCents == 230L })
        assertEquals(1, shown.last().size)
    }

    @Test fun `prices that keep disagreeing do not alternate and are doubtful`() {
        val tracker = ShelfTracker()
        val other = granola.copy(priceCents = 280)
        val shown = (0 until 40).map { tracker.add(listOf(if (it / 2 % 2 == 0) granola else other)) }
        val prices = shown.flatten().map { it.priceCents }
        assertEquals(1, prices.distinct().size)
        assertTrue(shown.all { it.size <= 1 })
        assertEquals(ReadQuality.DOUBTFUL, shown.last().single().quality)
    }

    @Test fun `a first wrong price is corrected once the right one clearly wins`() {
        val tracker = ShelfTracker()
        val wrong = granola.copy(priceCents = 280)
        repeat(3) { tracker.add(listOf(wrong)) }
        val shown = (0 until 8).map { tracker.add(listOf(granola)).single() }
        assertEquals(230L, shown.last().priceCents)
        assertEquals(ReadQuality.GOOD, shown.last().quality)
        assertEquals(1, shown.zipWithNext().count { (a, b) -> a.priceCents != b.priceCents })
    }

    @Test fun `missing parts are filled in from other frames`() {
        val bare = granola.copy(name = "", size = null, quality = ReadQuality.DOUBTFUL)
        val priced = granola.copy(size = null, printedUnitPrice = UnitPrice(46.0, G, 100.0))
        val shown = ShelfTracker().feed(listOf(bare), listOf(granola), listOf(priced)).last().single()
        assertEquals("Oat Crunchy Granola", shown.name)
        assertEquals(PackSize(500.0, G), shown.size)
        assertEquals(UnitPrice(46.0, G, 100.0), shown.printedUnitPrice)
        assertEquals(ReadQuality.GOOD, shown.quality)
    }

    @Test fun `the majority settles name and size, and a draw leaves the size open`() {
        val misread = granola.copy(name = "Oat Crunohy Granola", size = PackSize(50.0, G))
        val shown = ShelfTracker().feed(listOf(granola), listOf(misread), listOf(granola)).last().single()
        assertEquals("Oat Crunchy Granola", shown.name)
        assertEquals(PackSize(500.0, G), shown.size)
        assertNull(ShelfTracker(2, 2).feed(listOf(granola), listOf(misread)).last().single().size)
    }

    @Test fun `parts from different frames that disagree make the tag doubtful`() {
        val priced = granola.copy(size = null, printedUnitPrice = UnitPrice(75.0, G, 100.0))
        val shown = ShelfTracker().feed(listOf(granola), listOf(priced), listOf(granola)).last().single()
        assertEquals(ReadQuality.DOUBTFUL, shown.quality)
    }

    @Test fun `a card price or offer needs as many readings as the price`() {
        val rich = granola.copy(memberPriceCents = 175, multiBuy = MultiBuy(2, 400))
        val once = ShelfTracker().feed(listOf(granola), listOf(rich), listOf(granola)).last().single()
        assertNull(once.memberPriceCents)
        assertNull(once.multiBuy)
        val often = ShelfTracker().feed(listOf(rich), listOf(rich), listOf(granola), listOf(rich)).last().single()
        assertEquals(175L, often.memberPriceCents)
        assertEquals(MultiBuy(2, 400), often.multiBuy)
    }

    @Test fun `a lone card price stays marked as one`() {
        val lone = granola.copy(priceCents = 175, memberPriceCents = 175, quality = ReadQuality.DOUBTFUL)
        val shown = ShelfTracker().feed(listOf(lone), listOf(lone), listOf(lone)).last().single()
        assertEquals(175L, shown.memberPriceCents)
        assertEquals(ReadQuality.DOUBTFUL, shown.quality)
    }

    @Test fun `a known card price never becomes the price for anyone`() {
        val both = granola.copy(memberPriceCents = 175)
        val cardOnly = granola.copy(priceCents = 175)
        val tracker = ShelfTracker()
        val shown = tracker.feed(listOf(both), listOf(both), listOf(both), listOf(cardOnly), listOf(cardOnly), listOf(cardOnly), listOf(cardOnly), listOf(cardOnly), listOf(cardOnly))
        assertTrue(shown.drop(2).all { it.single().priceCents == 230L && it.single().memberPriceCents == 175L })
    }

    @Test fun `a tag stays for a while after leaving the view, then goes`() {
        val tracker = ShelfTracker()
        repeat(3) { tracker.add(listOf(granola)) }
        val after = (0 until 20).map { tracker.add(emptyList()).size }
        assertTrue(after.take(8).all { it == 1 })
        assertEquals(0, after.last())
        assertEquals(1, after.zipWithNext().count { (a, b) -> a != b })
    }

    @Test fun `the order stays the same while the camera moves`() {
        val tracker = ShelfTracker()
        repeat(3) { tracker.add(listOf(granola, jam)) }
        val butter = tag("Salted Butter", 215, left = 0)
        val shown = (0 until 6).map { i -> tracker.add(listOf(butter, jam.moved(-40 * i), granola.moved(-40 * i)).shuffled(Random(i.toLong()))) }
        assertTrue(shown.all { it.map { t -> t.name }.take(2) == listOf("Oat Crunchy Granola", "Strawberry Jam") })
        assertEquals("Salted Butter", shown.last().last().name)
    }

    @Test fun `different products at the same price stay apart`() {
        val hot = tag("Hot Mango Salsa", 499, left = 100)
        val mild = tag("Mild Peach Relish", 499, left = 400)
        val shown = ShelfTracker().feed(listOf(hot, mild), listOf(hot, mild), listOf(hot), listOf(hot, mild)).last()
        assertEquals(listOf("Hot Mango Salsa", "Mild Peach Relish"), shown.map { it.name })
    }

    @Test fun `two tags that read the same are both kept`() {
        val left = tag("Soya Drink", 125, left = 100)
        val right = tag("Soya Drink", 125, left = 500)
        val shown = ShelfTracker().feed(listOf(left, right), listOf(right.moved(10), left.moved(10)), listOf(left.moved(20), right.moved(20)))
        assertEquals(2, shown.last().size)
        assertEquals(listOf(120, 520), shown.last().map { it.box.left })
    }

    @Test fun `like products at different prices do not mix`() {
        val small = tag("Bassett Black Pepper", 689, left = 100)
        val large = tag("Bassett Black Pepper", 999, left = 400)
        val shown = ShelfTracker().feed(listOf(small, large), listOf(small, large), listOf(small, large), listOf(large), listOf(large), listOf(large), listOf(large)).last()
        assertEquals(listOf(689L, 999L), shown.map { it.priceCents })
        assertTrue(shown.all { it.quality == ReadQuality.GOOD })
    }

    @Test fun `reset forgets everything`() {
        val tracker = ShelfTracker()
        repeat(3) { tracker.add(listOf(granola)) }
        tracker.reset()
        assertTrue(tracker.add(listOf(granola)).isEmpty())
    }

    @Test fun `one still image at two scales shows every tag read in both`() {
        for (photo in TagTruth.photos) {
            val frame = FixtureJson.frame("/ocr/tags/$photo.json")
            val large = ShelfTagParser.parse(frame)
            val small = large.map { it.moved(0, 0, 0.5) }
            val tracker = ShelfTracker(needed = 2, window = 2)
            assertTrue(tracker.add(small).isEmpty())
            val shown = tracker.add(large)
            assertEquals(photo, large.map { it.priceCents }.sorted(), shown.map { it.priceCents }.sorted())
            assertEquals(photo, large.map { it.box }.toSet(), shown.map { it.box }.toSet())
        }
    }

    @Test fun `text recognized at two scales gives the same tags`() {
        var read = 0
        var shown = 0
        for (photo in TagTruth.photos) {
            val frame = FixtureJson.frame("/ocr/tags/$photo.json")
            val large = ShelfTagParser.parse(frame)
            val tracker = ShelfTracker(needed = 2, window = 2)
            tracker.add(ShelfTagParser.parse(scaled(frame, 0.6)))
            val both = tracker.add(large)
            assertTrue(photo, large.map { it.priceCents }.containsAll(both.map { it.priceCents }))
            read += large.size
            shown += both.size
        }
        assertTrue("$shown of $read", shown >= read * 0.95)
    }

    private fun scaled(frame: OcrFrame, by: Double): OcrFrame {
        fun Int.scaled() = (this * by).roundToInt()
        fun OcrBox.scaled() = OcrBox(left.scaled(), top.scaled(), right.scaled(), bottom.scaled())
        return OcrFrame(frame.width.scaled(), frame.height.scaled(), frame.lines.map { line ->
            line.copy(box = line.box.scaled(), words = line.words.map { it.copy(box = it.box.scaled()) })
        })
    }

    @Test fun `small print inside a label is not another label`() {
        val tracker = ShelfTracker()
        val price = OcrBox(300, 100, 440, 160)
        val label = ShelfTag("Oat Crunchy Granola", 230, null, null, null, OcrBox(100, 60, 440, 180), ReadQuality.GOOD, print = TagPrint(price, emptyList(), 0.0))
        val small = OcrBox(110, 150, 160, 170)
        val perKilo = ShelfTag("", 46, null, null, null, small, ReadQuality.GOOD, print = TagPrint(small, emptyList(), 0.0))
        repeat(4) { tracker.add(listOf(label)) }
        repeat(12) { i ->
            val shown = tracker.add(if (i % 2 == 0) listOf(label.copy(name = "", box = price), perKilo) else listOf(label))
            assertEquals("frame $i", listOf(230L), shown.map { it.priceCents })
        }
    }

    /** A hand-held camera over real recognizer output: the view drifts, words drop out, digits are misread. */
    @Test fun `a shaky live view of real tags never shows a wrong price as certain`() {
        val (shown, wrong) = liveView(seeds = 1L..4L, dropped = 7, misread = 5)
        assertTrue("shown $shown", shown > 1000)
        assertTrue("${wrong.size} of $shown: ${wrong.take(20)}", wrong.isEmpty())
    }

    /** How many tags were shown, and which of the certain ones had a price the still photo does not have. */
    private fun liveView(seeds: LongRange, dropped: Int, misread: Int): Pair<Int, List<String>> {
        var shownTags = 0
        val wrong = mutableListOf<String>()
        for (photo in TagTruth.photos) for (seed in seeds) {
            val random = Random(seed)
            val frame = FixtureJson.frame("/ocr/tags/$photo.json")
            val real = ShelfTagParser.parse(frame).map { it.priceCents }.toSet()
            val tracker = ShelfTracker()
            for (i in 0 until 15) {
                val shown = tracker.add(ShelfTagParser.parse(shaken(frame, i, random, dropped, misread)))
                shownTags += shown.size
                shown.filter { it.quality == ReadQuality.GOOD && it.priceCents !in real }.forEach { wrong += "$photo/$seed/$i ${it.priceCents} ${it.name}" }
            }
        }
        return shownTags to wrong
    }

    private fun shaken(frame: OcrFrame, i: Int, random: Random, dropped: Int, misread: Int): OcrFrame {
        val dx = i * 6 + random.nextInt(9)
        val dy = random.nextInt(9)
        fun OcrBox.moved() = OcrBox(left + dx, top + dy, right + dx, bottom + dy)
        return frame.copy(width = frame.width + 200, lines = frame.lines.mapNotNull { line ->
            val words = line.words.filter { random.nextInt(100) >= dropped }.map { w ->
                val at = w.text.indices.filter { w.text[it].isDigit() }
                val text = if (at.isNotEmpty() && random.nextInt(100) < misread) {
                    val k = at[random.nextInt(at.size)]
                    w.text.replaceRange(k, k + 1, random.nextInt(10).toString())
                } else w.text
                w.copy(text = text, box = w.box.moved())
            }
            if (words.isEmpty()) null else line.copy(text = words.joinToString(" ") { it.text }, box = line.box.moved(), words = words)
        })
    }

    @Test fun `three for two stays three for two over several frames`() {
        val paste = tag("Colgate Toothpaste", 200, multiBuy = MultiBuy(3, 400)).copy(paidFor = 2)
        val shown = ShelfTracker().feed(listOf(paste), listOf(paste), listOf(paste.copy(multiBuy = null, paidFor = null)), listOf(paste)).last().single()
        assertEquals(MultiBuy(3, 400) to 2, shown.multiBuy to shown.paidFor)
        val inPounds = tag("Milk Chocolate", 90, multiBuy = MultiBuy(3, 200))
        assertNull(ShelfTracker().feed(listOf(inPounds), listOf(inPounds), listOf(inPounds)).last().single().paidFor)
    }

    @Test fun `a price per kilo is known as one until a size is read`() {
        val perKilo = UnitPrice(110.0, KG)
        val loose = tag("Rooster Potatoes", 110, printed = perKilo).copy(soldPer = KG)
        val withoutUnit = loose.copy(printedUnitPrice = null, soldPer = null)
        val tracker = ShelfTracker()
        assertEquals(KG, tracker.feed(listOf(loose), listOf(withoutUnit), listOf(withoutUnit)).last().single().soldPer)
        repeat(12) { assertEquals(KG, tracker.add(listOf(withoutUnit)).single().soldPer) }

        val pack = loose.copy(size = PackSize(1.0, KG), soldPer = null)
        val packs = ShelfTracker()
        assertNull("the size was not read in every frame", packs.feed(listOf(loose), listOf(pack), listOf(loose)).last().single().soldPer)
        repeat(12) { assertNull(packs.add(listOf(loose)).single().soldPer) }
    }
}
