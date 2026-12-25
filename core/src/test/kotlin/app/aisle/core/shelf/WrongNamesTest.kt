package app.aisle.core.shelf

import app.aisle.core.OcrBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** A wrong name on a price is worse than none: the shopper would take the wrong thing for a bargain. */
class WrongNamesTest {
    private class Score {
        var tags = 0
        var right = 0
        val wrong = mutableListOf<String>()

        override fun toString() = "$tags tags, $right right, ${wrong.size} wrong: ${wrong.take(10)}"
    }

    /** [shift] moves the barcodes against the text, in widths of a label. */
    private fun photos(seeds: LongRange, tilt: Double? = null, shift: Double = 0.0): Score {
        val score = Score()
        for (seed in seeds) {
            val shelf = LabelShelf(seed, tilt)
            val seen = shelf.snap(Random(seed), shift = shift * shelf.pitch)
            val tags = ShelfTagParser.parse(seen.text)
            val joined = barcodesOn(tags, seen.barcodes)
            for (tag in tags) {
                score.tags++
                val given = joined[tag]?.digits ?: continue
                val label = seen.labelOf(tag)
                if (given == label?.digits) score.right++ else score.wrong += "seed $seed, ${label?.style?.name}, ${tag.priceCents}: $given"
            }
        }
        return score
    }

    private enum class Hand { STILL, PANNING, JUMPING }

    /** Forty frames. Barcodes are looked for in every second one and come up to three frames later. */
    private fun live(seeds: LongRange, hand: Hand): Score {
        val score = Score()
        for (seed in seeds) {
            val shelf = LabelShelf(seed)
            val random = Random(seed * 31)
            val tracker = ShelfTracker()
            val waiting = mutableListOf<Triple<Int, TagsInView, List<SeenBarcode>>>()
            var dx = if (hand == Hand.PANNING) -2.0 * shelf.pitch else 0.0
            val speed = (0.1 + random.nextDouble() * 0.4) * shelf.pitch
            repeat(40) { i ->
                when (hand) {
                    Hand.STILL -> dx = random.nextInt(13) - 6.0
                    Hand.PANNING -> dx += speed * (0.7 + 0.6 * random.nextDouble())
                    Hand.JUMPING -> if (i % 5 == 4) dx += (random.nextDouble() * 1.6 - 0.8) * shelf.pitch
                }
                val seen = shelf.snap(random, dx, random.nextInt(13) - 6.0)
                val tags = ShelfTagParser.parse(seen.text)
                tracker.add(tags)
                if (i % 2 == 0) waiting += Triple(i + random.nextInt(4), tracker.inView(), seen.barcodes)
                val done = waiting.filter { it.first <= i }
                waiting -= done.toSet()
                for ((_, inView, barcodes) in done) tracker.learn(inView.join(barcodes).associateWith { shelf.products[it.digits] })
                for (tag in tracker.tags()) {
                    val read = tags.firstOrNull { it.box == tag.box } ?: continue
                    score.tags++
                    if (tag.readAs == null) continue
                    val label = seen.labelOf(read.copy(priceCents = tag.priceCents))
                    val isTrue = label?.product?.name == tag.name || label?.cents != tag.priceCents && shelf.labels.any { it.cents == tag.priceCents && it.product.name == tag.name }
                    if (isTrue) score.right++ else score.wrong += "seed $seed, frame $i, ${label?.style?.name}, ${tag.priceCents}: ${tag.name}"
                }
            }
        }
        return score
    }

    @Test fun `on made-up shelves no price gets the barcode of another label or of a pack`() {
        val score = photos(1L..1500L)
        assertTrue("$score", score.tags > 7000 && score.right > 2000)
        assertEquals("$score", 0, score.wrong.size)
    }

    @Test fun `however the picture is tilted`() {
        for (tilt in listOf(-20.0, -15.0, -10.0, -5.0, 0.0, 5.0, 10.0, 15.0, 20.0)) {
            val score = photos(1L..300L, tilt)
            assertTrue("$tilt: $score", score.right > 300)
            assertTrue("$tilt: $score", score.wrong.size * 500 < score.tags)
        }
    }

    @Test fun `hardly any name is wrong while the camera is held still, moved along or jerked`() {
        for (hand in Hand.entries) {
            val score = live(1L..80L, hand)
            assertTrue("$hand: $score", score.right > 1000)
            assertTrue("$hand: $score", score.wrong.size * 1000 < score.tags)
        }
    }

    // One label at a time

    private fun price(left: Int, top: Int, cents: Long = 250, words: List<OcrBox> = emptyList()): ShelfTag {
        val price = OcrBox(left, top, left + 176, top + 64)
        return ShelfTag("", cents, null, null, null, (words + price).reduce(OcrBox::plus), ReadQuality.GOOD, print = TagPrint(price, words, 0.0))
    }

    private fun digitsOn(tag: ShelfTag, vararg others: ShelfTag, barcode: OcrBox) =
        barcodesOn(listOf(tag, *others), listOf(SeenBarcode("pack", barcode)))[tag]?.digits

    @Test fun `a pack right above the label does not name it, whatever was read on the label`() {
        val name = OcrBox(100, 70, 300, 88)
        for (gap in listOf(2, 10, 30, 60)) for (left in listOf(60, 100, 160, 240)) {
            assertEquals(null, digitsOn(price(100, 100), barcode = OcrBox(left, 100 - gap - 40, left + 120, 100 - gap)))
            assertEquals(null, digitsOn(price(100, 100, words = listOf(name)), barcode = OcrBox(left, 70 - gap - 40, left + 120, 70 - gap)))
        }
    }

    @Test fun `a barcode between the name and the price is on the label`() {
        val name = OcrBox(100, 40, 300, 58)
        assertEquals("pack", digitsOn(price(100, 100, words = listOf(name)), barcode = OcrBox(110, 64, 240, 92)))
        assertEquals("one as tall as the price is on a pack", null, digitsOn(price(100, 100, words = listOf(name)), barcode = OcrBox(110, 40, 240, 100)))
    }

    @Test fun `the barcode of a label whose price was not read names neither neighbour`() {
        val neighbour = OcrBox(300, 176, 420, 206)
        assertEquals(null, digitsOn(price(100, 100), barcode = neighbour))
        assertEquals(null, digitsOn(price(420, 100), barcode = neighbour))
        assertEquals(null, digitsOn(price(100, 100), price(420, 100), barcode = neighbour))
    }

    @Test fun `a tag that may be two labels in one gets no barcode`() {
        val tag = price(100, 100)
        assertEquals("pack", digitsOn(tag, barcode = OcrBox(110, 176, 240, 206)))
        assertEquals(null, digitsOn(tag.copy(print = tag.print!!.copy(isOneLabel = false)), barcode = OcrBox(110, 176, 240, 206)))
    }
}
