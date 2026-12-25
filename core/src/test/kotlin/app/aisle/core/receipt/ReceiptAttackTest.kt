package app.aisle.core.receipt

import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.core.OcrLine
import app.aisle.core.OcrWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** The thirteen real receipts printed again on paper that is tilted, curled, folded and badly read. */
class ReceiptAttackTest {

    private class Damage(
        val slope: Double = 0.0,
        /** Vertical swing across the page, in rows. */
        val curl: Double = 0.0,
        /** How far the prices slip up at one fold, in rows. The fold squeezes them to half their distance. */
        val fold: Double = 0.0,
        val lost: Double = 0.0,
        val signAsDigit: Double = 0.0,
        val jitter: Double = 0.05,
    )

    /** What the photo of [h] would be read as. Lost lines are returned too, so nobody expects them back. */
    private fun photo(h: HeldOut, damage: Damage, random: Random): OcrFrame {
        val sign = if (h.uk && h.proof !in setOf("uk119908", "uk58135") || h.proof in setOf("56083", "63621")) "£" else ""
        val rows = mutableListOf<List<Pair<Int, String>>>()
        fun row(name: String, cents: Long) {
            val price = sign + "${cents / 100}.${(cents % 100).toString().padStart(2, '0')}"
            rows += listOf(4 to name, 44 - price.length to price)
        }
        rows += listOf(12 to "SALE TRANSACTION")
        for (l in h.lines) {
            row(l.name, l.totalCents)
            if (l.quantity > 1) rows += listOf(6 to "${l.quantity} x $sign${"%.2f".format(java.util.Locale.ROOT, l.totalCents / 100.0 / l.quantity)}")
        }
        h.subtotal?.let { row("SUBTOTAL", it) }
        h.tax?.let { row("TAX", it) }
        (h.total?.takeIf { it == (h.subtotal ?: h.lines.sumOf { l -> l.totalCents }) + (h.tax ?: 0) })?.let {
            row("TOTAL", it)
            row("CARD", it)
        }
        val foldAt = random.nextInt(4, rows.size + 4)
        val lines = rows.flatMapIndexed { i, pieces ->
            pieces.mapNotNull { (column, text) ->
                if (i > 0 && random.nextDouble() < damage.lost) return@mapNotNull null
                val read = if (text.startsWith("£") && random.nextDouble() < damage.signAsDigit) "6" + text.drop(1) else text
                val words = Regex("\\S+").findAll(read).map { m ->
                    val left = (column + m.range.first) * CHAR
                    val x = left + m.value.length * CHAR / 2
                    var y = (i + 1.0) * PITCH + damage.slope * x
                    y += damage.curl * PITCH * sin(PI * i / rows.size * 2) * x / (44.0 * CHAR)
                    if (x > 30 * CHAR && i >= foldAt) y -= PITCH * minOf(damage.fold / (1 + (i - foldAt) / 8.0), 0.5 * (i - foldAt + 1))
                    y += (random.nextDouble() - 0.5) * 2 * damage.jitter * PITCH
                    OcrWord(m.value, OcrBox(left, (y - 16).roundToInt(), left + m.value.length * CHAR, (y + 16).roundToInt()))
                }.toList()
                OcrLine(words.joinToString(" ") { it.text }, words.map { it.box }.reduce(::union), words)
            }
        }
        return OcrFrame(1000, (rows.size + 3) * PITCH, lines.shuffled(random))
    }

    internal class Tally(var lines: Int = 0, var right: Int = 0, var wrong: Int = 0, var invented: Int = 0, var vouchedWrong: Int = 0) {
        var accused = 0
        var falselyAccused = 0
        val notes = mutableListOf<String>()
        override fun toString() = "$right of $lines right, $wrong wrong, $invented invented"
    }

    private fun sweep(rounds: Int, damage: (Random) -> Damage): Tally {
        val tally = Tally()
        for (h in HELD_OUT) for (round in 1..rounds) {
            val random = Random(h.proof.hashCode() * 31 + round)
            val parsed = ReceiptParser.parse(photo(h, damage(random), random))
            val score = ParseScore(h, parsed)
            tally.lines += score.trueLines
            tally.right += score.right
            tally.wrong += score.wrongPrice
            tally.invented += score.invented
            if (parsed != null) {
                val report = MatchScore().also { it.add(h.proof, h.trolley, ReceiptMatcher.match(h.trolley.map { e -> e.entry }, parsed)) }
                tally.falselyAccused += report.falseOvercharges
                tally.accused += report.foundCertain
            }
            if (parsed?.addsUp == true && (score.wrongPrice > 0 || score.invented > 0)) tally.vouchedWrong++
            tally.notes += score.notes.filter { it.startsWith("WRONG") || it.startsWith("INV") }.map { "${h.proof}/$round $it" }
        }
        return tally
    }

    internal fun tallies(rounds: Int) = mapOf(
        "fold" to sweep(rounds) { Damage(slope = it.nextDouble(-0.06, 0.06), fold = it.nextDouble(0.3, 1.2)) },
        "lost lines" to sweep(rounds) { Damage(slope = it.nextDouble(-0.06, 0.06), lost = 0.12) },
        "misread signs" to sweep(rounds) { Damage(slope = it.nextDouble(-0.06, 0.06), signAsDigit = 0.4) },
        "everything" to sweep(2 * rounds) {
            Damage(it.nextDouble(-0.08, 0.08), it.nextDouble(-0.5, 0.5), it.nextDouble(0.0, 1.0), 0.1, 0.2, 0.1)
        },
    )

    @Test
    fun `every line survives tilt and curl`() {
        for (slope in listOf(-0.12, -0.08, -0.04, 0.0, 0.04, 0.08, 0.12)) for (curl in listOf(-0.6, 0.0, 0.6)) {
            val tally = sweep(1) { Damage(slope, curl) }
            assertEquals("slope $slope curl $curl ${tally.notes}", 0, tally.wrong + tally.invented)
            assertTrue("slope $slope curl $curl: $tally", tally.right >= 0.97 * tally.lines)
        }
    }

    @Test
    fun `damage costs lines, hardly ever misplaces a price, and never while the sum agrees`() {
        val tallies = tallies(20)
        val allowed = mapOf("fold" to 0.006, "lost lines" to 0.002, "misread signs" to 0.0, "everything" to 0.01)
        for ((what, t) in tallies) {
            assertEquals("$what ${t.notes}", 0, t.vouchedWrong)
            assertEquals("$what: overcharges called certain that were none", 0, t.falselyAccused)
            assertTrue("$what: $t ${t.notes.take(20)}", t.wrong + t.invented <= allowed.getValue(what) * t.lines)
        }
    }

    private companion object {
        const val CHAR = 20
        const val PITCH = 40
    }
}
