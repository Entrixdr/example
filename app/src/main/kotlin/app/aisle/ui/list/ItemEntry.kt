package app.aisle.ui.list

/** One thing to put on the list, as it was typed. */
internal data class Entry(val name: String, val quantity: Int)

/** Reads what was typed or pasted into the add field: "2 milk", "milk x2", or a whole list. */
internal object ItemEntry {
    fun read(text: String): List<Entry> = pieces(text)
        .map { entry(it) }
        .filter { it.name.any(::isVisible) }
        .map { it.copy(name = it.name.replaceFirstChar(Char::uppercase)) }

    /** The piece being typed right now, for suggestions. Its name is empty between two items. */
    fun current(text: String): Entry = entry(pieces(text).last())

    /** [name] in place of the piece being typed right now, with the quantity that was typed unless the name has it too. */
    fun completed(text: String, name: String): Entry {
        val (typed, quantity) = current(text)
        val hasNoTimes = NUMBER_BEFORE.matchEntire(pieces(text).last())?.groupValues?.get(2) == typed
        return when {
            name.startsWith("$quantity ") -> Entry(name, 1)
            hasNoTimes && !name.first().isDigit() && isPack(quantity, name) -> Entry("$quantity $name", 1)
            else -> Entry(name, quantity)
        }
    }

    /** Everything before the piece being typed right now. */
    fun beforeCurrent(text: String): List<Entry> = read(pieces(text).dropLast(1).joinToString("\n"))

    private fun pieces(text: String) = text.split(SEPARATOR).map { it.replace(BULLET, "").trim() }

    private fun entry(piece: String): Entry {
        for (pattern in listOf(TIMES_BEHIND, NUMBER_TIMES_BEHIND)) {
            pattern.matchEntire(piece)?.let { return Entry(it.groupValues[1].trim(), it.groupValues[2].toInt()) }
        }
        TIMES_BEFORE.matchEntire(piece)?.destructured?.let { (count, name) -> return Entry(name, count.toInt()) }
        NUMBER_BEFORE.matchEntire(piece)?.destructured?.let { (count, name) ->
            if (name.lowercase().substringBefore(' ') !in PART_OF_NAME && !isPack(count.toInt(), name)) return Entry(name, count.toInt())
        }
        return Entry(piece, 1)
    }

    private fun isPack(count: Int, name: String) = count > MOST_LOOSE || count >= SMALLEST_PACK && PACKED.containsMatchIn(name)

    private fun isVisible(c: Char) = !c.isWhitespace() && c.category != CharCategory.FORMAT && c.category != CharCategory.CONTROL

    /** A comma between digits is a decimal comma. */
    private val SEPARATOR = Regex("""[\r\n;]+|(?<!\d),|,(?!\d)""")
    private val BULLET = Regex("""^\s*(?:[-*•·–—▪◦‣]+\s*|\[[ xX]?]\s*|[☐☑☒✓✔]\s*|\d{1,2}[.)]\s+)+""")

    private const val COUNT = """([1-9]\d?)"""
    private val TIMES_BEHIND = Regex("""(.+?)\s+[xX×]\s*$COUNT""")
    private val NUMBER_TIMES_BEHIND = Regex("""(.+?)\s+$COUNT\s*[xX×]""")

    /** "6 x 330ml" is the size of a pack, so what follows must not be a number. */
    private val TIMES_BEFORE = Regex("""$COUNT\s*[xX×]\s+(\D.*)""")
    private val NUMBER_BEFORE = Regex("""$COUNT\s+(\p{L}.*)""")

    /** "80 tea bags" and "9 toilet rolls" are one thing to buy; "6 bags of crisps" and "6 boxes of eggs" are six. */
    private val PACKED = Regex("""^(?!.*\bof\b).*\b(?:eggs|bags|rolls|fingers|wipes|nappies)\b""", RegexOption.IGNORE_CASE)
    private const val SMALLEST_PACK = 6
    private const val MOST_LOOSE = 12

    /** After a number these make it a size or a name: "6 x 330ml", "2 pints milk", "4 pack crisps", "7 up". */
    private val PART_OF_NAME = (
        "x g gram grams kg kilo kilos mg ml cl l litre litres liter liters pint pints pt lb lbs oz pack pk ply inch cm " +
            "percent in a up spice bean grain seed"
        ).split(' ').toSet()
}
