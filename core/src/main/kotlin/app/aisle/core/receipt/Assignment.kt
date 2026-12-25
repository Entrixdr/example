package app.aisle.core.receipt

/**
 * Pairs rows with columns one to one so that the summed [worth] is as large as possible. Returns the column for each
 * row, or null where leaving it alone is at least as good. Hungarian method, O(rows² × columns).
 */
internal fun bestAssignment(worth: List<List<Double>>): List<Int?> {
    val rows = worth.size
    if (rows == 0) return emptyList()
    val real = worth.first().size
    // One spare column per row lets every row stay unpaired at no cost.
    val columns = real + rows
    fun cost(i: Int, j: Int) = if (j <= real) -worth[i - 1][j - 1] else 0.0

    val rowLevel = DoubleArray(rows + 1)
    val columnLevel = DoubleArray(columns + 1)
    val rowOf = IntArray(columns + 1)
    val cameFrom = IntArray(columns + 1)
    for (i in 1..rows) {
        rowOf[0] = i
        var column = 0
        val slack = DoubleArray(columns + 1) { Double.POSITIVE_INFINITY }
        val done = BooleanArray(columns + 1)
        do {
            done[column] = true
            val row = rowOf[column]
            var step = Double.POSITIVE_INFINITY
            var next = 0
            for (j in 1..columns) {
                if (done[j]) continue
                val reduced = cost(row, j) - rowLevel[row] - columnLevel[j]
                if (reduced < slack[j]) {
                    slack[j] = reduced
                    cameFrom[j] = column
                }
                if (slack[j] < step) {
                    step = slack[j]
                    next = j
                }
            }
            for (j in 0..columns) {
                if (done[j]) {
                    rowLevel[rowOf[j]] += step
                    columnLevel[j] -= step
                } else {
                    slack[j] -= step
                }
            }
            column = next
        } while (rowOf[column] != 0)
        while (column != 0) {
            val previous = cameFrom[column]
            rowOf[column] = rowOf[previous]
            column = previous
        }
    }
    val result = arrayOfNulls<Int>(rows)
    for (j in 1..real) if (rowOf[j] != 0 && worth[rowOf[j] - 1][j - 1] > 0) result[rowOf[j] - 1] = j - 1
    return result.toList()
}
