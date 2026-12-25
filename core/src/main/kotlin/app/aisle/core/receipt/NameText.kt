package app.aisle.core.receipt

private const val SAME_NAME = 0.75
internal val WEIGHT = Regex("\\s\\d+[.,]\\d+ (lb|kg|oz)$")
internal val LETTER_FOR_DIGIT = mapOf('0' to 'o', '1' to 'l', '5' to 's', '8' to 'b')

/** The weight the parser keeps at the end of a weighed item's name. */
internal fun weightIn(name: String): String? = WEIGHT.find(name)?.value?.trim()

/** True for two readings of one printed name. */
internal fun sameName(a: String, b: String): Boolean {
    val x = squeezed(a)
    val y = squeezed(b)
    if (x.isEmpty() || y.isEmpty()) return a == b
    if (minOf(x.length, y.length) < SAME_NAME * maxOf(x.length, y.length)) return false
    return 1.0 - editDistance(x, y).toDouble() / maxOf(x.length, y.length) >= SAME_NAME
}

private fun squeezed(name: String): String = name.replace(WEIGHT, "").lowercase()
    .map { LETTER_FOR_DIGIT[it] ?: if (it == 'i') 'l' else it }
    .filter { it.isLetterOrDigit() }
    .joinToString("")
