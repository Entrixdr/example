package app.aisle.core.receipt

private const val MATCH = 1.0
private const val MISSED = -0.6
private const val MAX_COMBINATIONS = 200

/** One way to line up the end of one photo with the start of the next. */
private class Overlap(val score: Double, val matches: Int, val slots: List<Slot>, val nextUsed: Int)

/** What the overlap says about one printed line: the readings to choose from, the default first. Null leaves it out. */
private class Slot(val readings: List<ReceiptLine?>)

internal fun mergeParts(parts: List<Receipt>): Receipt {
    val subtotal = parts.lastOrNull { it.subtotalCents != null }?.subtotalCents
    val tax = parts.lastOrNull { it.taxCents != null }?.taxCents
    val total = parts.lastOrNull { it.totalCents != null }?.totalCents
    if (parts.isEmpty()) return Receipt(emptyList(), subtotal, tax, total)

    val ways = parts.drop(1).fold(listOf(parts.first().lines)) { soFar, part ->
        soFar.flatMap { joins(it, part.lines) }.distinct().take(MAX_COMBINATIONS)
    }
    val receipts = ways.map { Receipt(it, subtotal, tax, total) }
    return receipts.firstOrNull { it.addsUp == true } ?: receipts.first()
}

/** Every plausible way to continue [above] with [below], the likeliest first. */
private fun joins(above: List<ReceiptLine>, below: List<ReceiptLine>): List<List<ReceiptLine>> {
    val overlaps = above.indices.mapNotNull { start ->
        overlapAt(above.subList(start, above.size), below)?.let { start to it }
    }.sortedByDescending { it.second.score }
    val joined = overlaps.flatMap { (start, overlap) ->
        choices(overlap.slots).map { above.take(start) + it + below.drop(overlap.nextUsed) }
    }
    return joined + listOf(above + below)
}

private fun choices(slots: List<Slot>): List<List<ReceiptLine>> =
    slots.fold(listOf(emptyList<ReceiptLine>())) { soFar, slot ->
        slot.readings.flatMap { reading -> soFar.map { it + listOfNotNull(reading) } }.take(MAX_COMBINATIONS)
    }

/** Lines up all of [tail] with the start of [next]. Either may lack a line the other has. */
private fun overlapAt(tail: List<ReceiptLine>, next: List<ReceiptLine>): Overlap? {
    val best = Array(tail.size + 1) { arrayOfNulls<Overlap>(next.size + 1) }
    best[0][0] = Overlap(0.0, 0, emptyList(), 0)
    for (i in 0..tail.size) for (j in 0..next.size) {
        if (i == 0 && j == 0) continue
        val options = listOfNotNull(
            if (i > 0 && j > 0) best[i - 1][j - 1]?.let { match(it, tail[i - 1], next[j - 1], i == tail.size, j) } else null,
            if (i > 0) best[i - 1][j]?.let { Overlap(it.score + MISSED, it.matches, it.slots + Slot(listOf(tail[i - 1])), j) } else null,
            if (j > 0) best[i][j - 1]?.let { Overlap(it.score + MISSED, it.matches, it.slots + Slot(listOf(next[j - 1])), j) } else null,
        )
        best[i][j] = options.maxByOrNull { it.score }
    }
    return best[tail.size].filterNotNull().filter { it.matches > 0 && it.score > 0 }.maxByOrNull { it.score }
}

private fun match(soFar: Overlap, upper: ReceiptLine, lower: ReceiptLine, atEdge: Boolean, nextUsed: Int): Overlap? {
    if (!sameName(upper.name, lower.name)) return null
    val together = if (lower.quantity > upper.quantity) lower else upper
    return when {
        upper.totalCents == lower.totalCents ->
            Overlap(soFar.score + MATCH, soFar.matches + 1, soFar.slots + Slot(listOf(together)), nextUsed)
        // The discount under the last line of a photo may be below its edge.
        atEdge && lower.totalCents < upper.totalCents ->
            Overlap(soFar.score + MATCH / 2, soFar.matches + 1, soFar.slots + Slot(listOf(lower, upper)), nextUsed)
        else -> Overlap(soFar.score, soFar.matches, soFar.slots + Slot(listOf(null, upper, lower)), nextUsed)
    }
}
