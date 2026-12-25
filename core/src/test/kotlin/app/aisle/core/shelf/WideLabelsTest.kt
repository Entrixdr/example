package app.aisle.core.shelf

import app.aisle.core.OcrBox
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Labels with the price far to the right of everything else, and a strip under it all. See [WideShelf]. */
class WideLabelsTest {
    @Test fun `wide labels are read whole and nearly nothing wrong is shown as certain`() {
        val score = Score()
        for (seed in 1L..1500L) score.add(WideShelf(seed))
        fun share(what: String, of: Int = score.labels) = score[what].toDouble() / of
        assertTrue("$score", score.labels > 5000 && score["star"] > 1000)
        assertTrue("$score", share("fully right") >= 0.85)
        assertTrue("$score", share("right price certain") >= 0.93)
        assertTrue("$score", share("not read") <= 0.005)
        assertTrue("$score", share("name lost", score.names) <= 0.02)
        assertTrue("$score", share("wrong name", score.names) <= 0.006)
        assertTrue("$score", share("not there") <= 0.005)
        assertTrue("$score", share("wrong price certain") <= 0.002)
        assertTrue("$score", share("wrong offer certain") <= 0.003)
        assertTrue("$score", share("wrong size certain") <= 0.003)
        // Mostly where the price of the cheapest was missed or its unit misread.
        assertTrue("$score", share("wrong star", score["star"]) <= 0.04)
    }

    /** What was read of some shelves, held against what is on them. */
    private class Score {
        var labels = 0
        var names = 0
        private val counts = sortedMapOf<String, Int>()

        operator fun get(what: String) = counts[what] ?: 0
        private fun count(what: String, happened: Boolean = true) { if (happened) counts.merge(what, 1, Int::plus) }

        fun add(shelf: WideShelf) {
            val tags = ShelfTagParser.parse(shelf.frame)
            val seen = shelf.labels.filter { it.hasPrice }
            val read = mutableMapOf<ShelfTag, WideLabel>()
            for (tag in tags) {
                val price = tag.print!!.price
                // With the price not seen, the offer or the card price is all that a label says.
                if (shelf.labels.any { !it.hasPrice && it.strip?.holdsMiddleOf(price) == true && tag.name.isIn(it) && (tag.multiBuy != null && tag.multiBuy == it.offer || tag.memberPriceCents == it.card) }) continue
                val label = seen.firstOrNull { it.price.holdsMiddleOf(price) && it !in read.values }
                if (label != null) read[tag] = label
                count("not there", label == null)
                count("wrong name", !tag.name.isIn(label))
                if (tag.quality != ReadQuality.GOOD) continue
                count("wrong price certain", tag.priceCents != label?.cents)
                count("wrong offer certain", tag.multiBuy != null && tag.multiBuy != label?.offer || tag.memberPriceCents != null && tag.memberPriceCents != label?.card)
                count("wrong size certain", tag.size != null && tag.size != label?.size || tag.printedUnitPrice != null && !isNear(tag.printedUnitPrice!!.centsPerBase, label?.unitPrice?.centsPerBase))
            }
            for (label in seen) {
                labels++
                val tag = read.entries.firstOrNull { it.value === label }?.key
                val isNamed = label.name.count { it.isLetter() } >= 8
                if (isNamed) names++
                count("not read", tag == null)
                count("name lost", isNamed && tag?.name == "")
                val isRight = tag != null && tag.quality == ReadQuality.GOOD && tag.priceCents == label.cents
                count("right price certain", isRight)
                count("fully right", isRight && tag!!.name == TagNames.withoutSize(label.name) && tag.size == label.size && tag.multiBuy == label.offer && tag.memberPriceCents == label.card)
            }
            val ranked = ShelfComparer.rank(tags, useMemberPrices = false).ranked
            for ((i, best) in ranked.withIndex().filter { it.value.isBest }) {
                val cost = read[best.tag]?.perBase
                // Doubtful ones above it say themselves that they may be cheaper.
                val shown = ranked.take(i).mapNotNull { read[it.tag] }
                val cheapest = (seen - shown.toSet()).filter { it.dimension == best.unitPrice!!.dimension }.mapNotNull { it.perBase }.minOrNull()
                count("star")
                count("wrong star", cost == null || cheapest != null && cheapest < cost * 0.99)
            }
        }

        private val WideLabel.dimension get() = size?.dimension ?: unitPrice?.dimension

        private val WideLabel.perBase: Double? get() {
            val one = size?.let { cents / it.baseAmount } ?: unitPrice?.centsPerBase ?: return null
            return offer?.let { minOf(one, one * it.totalCents / it.quantity / cents) } ?: one
        }

        private fun String.isIn(label: WideLabel?) = split(' ').all { it in label?.name.orEmpty() }

        /** "2.2p" is printed for 2.15. */
        private fun isNear(a: Double, b: Double?) = b != null && abs(a - b) <= 0.05 * b

        private fun OcrBox.holdsMiddleOf(o: OcrBox) = o.centerX in left..right && o.centerY in top..bottom

        override fun toString() = "$labels labels, $names names: $counts"
    }
}
