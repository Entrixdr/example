package app.aisle.core.shelf

import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.management.ManagementFactory
import java.util.Random

/** Processor time rather than time on the clock, so that a busy machine does not fail the build. */
class ShelfSpeedTest {
    private val clock = ManagementFactory.getThreadMXBean()

    private fun medianMillis(times: Int, work: () -> Unit): Double = List(times) {
        val start = clock.currentThreadCpuTime
        work()
        (clock.currentThreadCpuTime - start) / 1e6
    }.sorted()[times / 2]

    /** The photo repeated downwards until it has [count] lines. */
    private fun tall(frame: OcrFrame, count: Int): OcrFrame {
        fun OcrBox.down(by: Int) = copy(top = top + by, bottom = bottom + by)
        val lines = List(count) { i ->
            val line = frame.lines[i % frame.lines.size]
            val by = i / frame.lines.size * frame.height
            line.copy(box = line.box.down(by), words = line.words.map { it.copy(box = it.box.down(by)) })
        }
        return OcrFrame(frame.width, lines.maxOf { it.box.bottom } + 10, lines)
    }

    @Test
    fun `a frame with 150 lines is read in under 15 ms`() {
        val frames = TagTruth.photos.associateWith { FixtureJson.frame("/ocr/tags/$it.json") }.filterValues { it.lines.size >= 15 }.mapValues { tall(it.value, 150) }
        assertTrue(frames.size >= 20)
        repeat(30) { frames.values.forEach(ShelfTagParser::parse) }
        for ((photo, frame) in frames) {
            val ms = medianMillis(15) { ShelfTagParser.parse(frame) }
            assertTrue("$photo took $ms ms", ms < 15)
        }
    }

    @Test
    fun `following twelve tags takes under 2 ms a frame`() {
        val tags = List(12) {
            ShelfTag("Some Product Name Number $it Extra", 100L + 13 * it, null, null, null, OcrBox(130 * it, 400, 130 * it + 110, 470), ReadQuality.GOOD)
        }
        val tracker = ShelfTracker()
        repeat(300) { tracker.add(tags) }
        val ms = medianMillis(50) { tracker.add(tags) }
        assertTrue("$ms ms", ms < 2)
    }

    @Test
    fun `joining barcodes to twelve tags takes under 2 ms a frame`() {
        val (shelf, seen) = generateSequence(1L) { it + 1 }.map { seed -> LabelShelf(seed).let { it to it.snap(Random(1), missed = 0.0) } }
            .first { (_, seen) -> ShelfTagParser.parse(seen.text).size == 12 && seen.barcodes.size >= 12 }
        val tags = ShelfTagParser.parse(seen.text)
        val tracker = ShelfTracker()
        fun join() = tracker.learn(tracker.inView().join(seen.barcodes).associateWith { shelf.products[it.digits] })
        repeat(300) { tracker.add(tags); join() }
        val ms = medianMillis(50) { join() }
        assertTrue("$ms ms", ms < 2)
    }
}
