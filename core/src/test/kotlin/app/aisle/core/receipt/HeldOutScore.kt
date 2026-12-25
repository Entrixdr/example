package app.aisle.core.receipt

/** How the matcher did on one or more trolleys whose true answers are known. */
class MatchScore {
    var items = 0
    var correct = 0
    var correctCertain = 0
    var wrong = 0
    var wrongCertain = 0
    var unmatched = 0
    var absent = 0
    var absentMatched = 0
    var falseOvercharges = 0
    var realOvercharges = 0
    var foundCertain = 0
    var foundWorthChecking = 0
    var missedOvercharges = 0
    val notes = mutableListOf<String>()

    fun add(proof: String, trolley: List<Expected>, report: ReceiptReport) {
        for (e in trolley) {
            val matches = report.matches.filter { it.entry.id == e.entry.id }
            val differences = report.differences.filter { it.entry.id == e.entry.id }
            val right = matches.isNotEmpty() && matches.all { e.wasChargedAs(it.line) }
            if (e.lines.isEmpty()) absent++ else items++
            when {
                matches.isEmpty() -> if (e.lines.isNotEmpty()) {
                    unmatched++
                    notes += "$proof unmatched: ${e.entry.name} = ${e.lines.first().name}"
                }
                right -> {
                    correct++
                    if (matches.all { it.certain }) correctCertain++ else notes += "$proof right, unsure: ${e.entry.name} = ${matches.first().line.name}"
                }
                else -> {
                    wrong++
                    if (e.lines.isEmpty()) absentMatched++
                    val certain = matches.any { it.certain && !e.wasChargedAs(it.line) }
                    if (certain) wrongCertain++
                    notes += "$proof ${if (certain) "WRONG CERTAIN" else "wrong"}: ${e.entry.name} -> ${matches.map { it.line.name }}"
                }
            }
            val real = e.difference?.takeIf { it > 0 }
            val told = differences.filter { it.differenceCents > 0 }
            // By amount, because a parsed name may differ from the printed one by a letter.
            if (told.any { it.certain } && told.sumOf { it.differenceCents } != real) {
                falseOvercharges++
                notes += "$proof FALSE OVERCHARGE: ${e.entry.name} ${told.map { it.line.name to it.differenceCents }} really $real"
            }
            if (real != null) {
                realOvercharges++
                val exact = right && told.sumOf { it.differenceCents } == real
                when {
                    exact && told.all { it.certain } -> foundCertain++
                    exact -> foundWorthChecking++
                    else -> {
                        missedOvercharges++
                        notes += "$proof missed overcharge: ${e.entry.name} $real"
                    }
                }
            }
        }
    }

    override fun toString() = "bought $items: right $correct ($correctCertain certain), unmatched $unmatched, wrong $wrong " +
        "($wrongCertain certain); not bought $absent, matched anyway $absentMatched; overcharges $realOvercharges: " +
        "certain $foundCertain, worth checking $foundWorthChecking, missed $missedOvercharges; false overcharges $falseOvercharges"
}

fun scoreHeldOut(cases: List<HeldOut>): MatchScore = MatchScore().also { s ->
    for (c in cases) s.add(c.proof, c.trolley, ReceiptMatcher.match(c.trolley.map { it.entry }, c.receipt))
}

/** Several single lines may be reported as one line that adds them up. */
private fun Expected.wasChargedAs(line: ReceiptLine): Boolean =
    line in lines || lines.isNotEmpty() && line.name == lines.first().name && line.totalCents == chargedCents

/** How the parser did on one photo whose printed lines are known. */
class ParseScore(truth: HeldOut, parsed: Receipt?) {
    val notes = mutableListOf<String>()
    var right = 0
    var wrongPrice = 0
    var wrongQuantity = 0
    val trueLines = truth.lines.size
    val invented: Int
    val missing: Int
    val totalsRight = parsed != null && parsed.subtotalCents == truth.subtotal && parsed.taxCents == truth.tax && parsed.totalCents == truth.total
    val addsUp = parsed?.addsUp

    init {
        val left = parsed?.lines.orEmpty().toMutableList()
        val rest = mutableListOf<ReceiptLine>()
        for (t in truth.lines) {
            val same = left.filter { it.totalCents == t.totalCents && alike(it.name, t.name) >= 0.6 }.maxByOrNull { alike(it.name, t.name) }
            if (same == null) {
                rest += t
                continue
            }
            left.remove(same)
            right++
            if (same.quantity != t.quantity) {
                wrongQuantity++
                notes += "quantity ${t.name}: ${same.quantity}, printed ${t.quantity}"
            }
        }
        var lost = 0
        for (t in rest) {
            val near = left.maxByOrNull { alike(it.name, t.name) }?.takeIf { alike(it.name, t.name) >= 0.7 }
            if (near == null) {
                lost++
                notes += "missing ${t.name} ${t.totalCents}"
            } else {
                left.remove(near)
                wrongPrice++
                notes += "WRONG PRICE ${t.name}: ${near.totalCents}, printed ${t.totalCents}"
            }
        }
        left.removeAll { l -> truth.offers.any { it.totalCents == l.totalCents && alike(it.name, l.name) >= 0.6 } }
        left.forEach { notes += "INVENTED ${it.name} ${it.totalCents}" }
        if (!totalsRight) {
            notes += "totals ${parsed?.subtotalCents}/${parsed?.taxCents}/${parsed?.totalCents}, printed ${truth.subtotal}/${truth.tax}/${truth.total}"
        }
        invented = left.size
        missing = lost
    }

    override fun toString() = "lines $right/$trueLines, wrong price $wrongPrice, missing $missing, invented $invented, " +
        "wrong quantity $wrongQuantity, totals ${if (totalsRight) "right" else "WRONG"}, addsUp $addsUp"
}

/** 1 for the same letters and digits, 0 for nothing in common. */
private fun alike(a: String, b: String): Double {
    val x = a.lowercase().filter { it.isLetterOrDigit() }
    val y = b.lowercase().filter { it.isLetterOrDigit() }
    if (x.isEmpty() || y.isEmpty()) return 0.0
    var row = IntArray(y.length + 1) { it }
    for (i in 1..x.length) {
        val next = IntArray(y.length + 1)
        next[0] = i
        for (j in 1..y.length) {
            next[j] = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + if (x[i - 1] == y[j - 1]) 0 else 1)
        }
        row = next
    }
    return 1 - row[y.length].toDouble() / maxOf(x.length, y.length)
}
