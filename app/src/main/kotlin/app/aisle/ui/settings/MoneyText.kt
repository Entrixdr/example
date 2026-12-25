package app.aisle.ui.settings

/** Reads an amount as people type it: "50", "£49.50", "49,5" or "1,200". Null when it is not an amount above zero. */
internal fun centsFrom(text: String): Long? {
    val bare = text.filterNot { it.isWhitespace() || it in SYMBOLS }
    val (whole, part) = when {
        THOUSANDS.matches(bare) -> bare.replace(",", "").let { it.substringBefore('.') to it.substringAfter('.', "") }
        PLAIN.matches(bare) -> bare.replace(',', '.').let { it.substringBefore('.') to it.substringAfter('.', "") }
        else -> return null
    }
    return (whole.toLong() * 100 + part.padEnd(2, '0').toLong()).takeIf { it > 0 }
}

private const val SYMBOLS = "£€$"
private val PLAIN = Regex("""\d{1,6}([.,]\d{0,2})?""")
private val THOUSANDS = Regex("""\d{1,3}(,\d{3})+(\.\d{0,2})?""")
