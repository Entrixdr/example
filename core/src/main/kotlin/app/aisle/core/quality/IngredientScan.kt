package app.aisle.core.quality

/** Additives and factory-only ingredients named in English ingredient text. */
internal class IngredientScan(raw: String) {
    private val label = LabelText(raw)
    private val text = label.text
    private val found = mutableListOf<Found>()

    /** True when the text names an ingredient that only industrial recipes use. */
    var hasFactoryIngredient = false
        private set

    /** True when it names something from [COSMETIC_WORDS] or an additive with [AdditiveRow.marksHighlyProcessed]. */
    var hasCosmeticIngredient = false
        private set

    /** Synthetic additives that are in the food itself, not only in its packaging. */
    var hasArtificialAdditive = false
        private set

    private val leftOut = mutableSetOf<String>()

    /** Named only to say they are not in it. */
    val leftOutKeys: Set<String> get() = leftOut - found.map { it.row.key }.toSet()

    /** In label order, each once. */
    val rows: List<AdditiveRow>

    private class Found(val row: AdditiveRow, val position: Int)

    init {
        findPhrases()
        findColorNumbers()
        findColorsAndFlavors()
        findStarch()
        if (COLOR_HEADING.containsMatchIn(text)) hasCosmeticIngredient = true
        rows = withoutGeneralNames(found.sortedBy { it.position }.map { it.row }.distinctBy { it.key })
    }

    private fun add(row: AdditiveRow, start: Int, end: Int) {
        if (label.isLeftOut(start, end) || (isCuringSaltOrSulfite(row) && label.isThereByNature(start, end))) {
            leftOut += row.key
            return
        }
        found += Found(row, start)
        if (row.factoryOnly) hasFactoryIngredient = true
        if (row.marksHighlyProcessed) hasCosmeticIngredient = true
        if (row.additive.isArtificial && !label.isInPackaging(end)) hasArtificialAdditive = true
    }

    private fun isCuringSaltOrSulfite(row: AdditiveRow) = row.key == SULFITES || row.number in 220..228 || row.number in 249..252

    private fun add(key: String, start: Int, end: Int) = add(Additives.row(key), start, end)

    private fun findPhrases() {
        var i = 0
        while (i < text.length) {
            if (!text[i].isLetterOrDigit() || (i > 0 && text[i - 1].isLetterOrDigit())) { i++; continue }
            val hit = ADDITIVE_WORDS.matchAt(text, i)
            if (hit == null) { i++; continue }
            accept(hit.value, i, hit.end)
            i = hit.end
        }
    }

    private fun accept(phrase: Phrase, start: Int, end: Int) {
        val row = phrase.row
        when {
            phrase.onlyAsColor && !label.isForColor(start, end) -> Unit
            row == null -> if (!label.isLeftOut(start, end)) {
                hasFactoryIngredient = hasFactoryIngredient || phrase.factoryOnly
                hasCosmeticIngredient = hasCosmeticIngredient || phrase.factoryOnly || phrase.isCosmetic
            }
            row.key == SULFITES && label.isInAllergenNote(start) -> Unit
            else -> add(row, start, end)
        }
    }

    private fun findColorNumbers() {
        for (match in COLOR_NUMBER.findAll(text)) {
            val (color, first, others) = match.destructured
            val numbers = listOf(first) + DIGITS.findAll(others).map { it.value }
            for (number in numbers) CERTIFIED_COLORS[color + number]?.let { add(it, match.range.first, match.range.last + 1) }
        }
        for (match in E_NUMBER.findAll(text)) {
            val row = Additives.rowForTag("e" + match.groupValues[1])
            if (row != null) add(row, match.range.first, match.range.last + 1)
        }
    }

    private fun findColorsAndFlavors() {
        for (match in GENERAL_COLOR.findAll(text)) add(ARTIFICIAL_COLOR, match.range.first, match.range.last + 1)
        for (pattern in listOf(FLAVOR, FLAVOR_REVERSED)) for (match in pattern.findAll(text)) {
            val kinds = listOf(match.groupValues[1], match.groupValues[2])
            val end = match.range.last + 1
            if (kinds.any { it == "natural" }) add(NATURAL_FLAVOR, match.range.first, end)
            if (kinds.any { it.isNotEmpty() && it != "natural" } && !describesVanillin(match.range.first, end)) add(ARTIFICIAL_FLAVOR, match.range.first, end)
        }
        for (match in PLAIN_FLAVORING.findAll(text)) add(PLAIN_FLAVOR, match.range.first, match.range.last + 1)
    }

    /** "vanillin (an artificial flavor)" and "artificial flavor (vanillin)" are one ingredient. */
    private fun describesVanillin(start: Int, end: Int): Boolean =
        VANILLIN_BEFORE.containsMatchIn(text.substring(maxOf(0, start - 20), start)) || VANILLIN_AFTER.matchesAt(text, end)

    private fun findStarch() {
        for (match in STARCH.findAll(text)) add(MODIFIED_STARCH, match.range.first, match.range.last + 1)
    }

    companion object {
        private val CERTIFIED_COLORS = mapOf(
            "red2" to "123", "red3" to "127", "red4" to "125", "red40" to "129", "yellow5" to "102", "yellow6" to "110", "yellow10" to "104",
            "blue1" to "133", "blue2" to "132", "green3" to "143",
        )
        private val DIGITS = Regex("""\d+""")

        /** "red 40 lake", "yellow lake #5", "yellow 5 and #6"; the numbers after the first need no color word of their own. */
        private val COLOR_NUMBER = Regex(
            """\b(red|yellow|blue|green)s?(?: ?(?:lakes?|dye|color|aluminum|number|num|no|nos|#))* ?(\d{1,2})(?![\da-z]| ?%)""" +
                """((?: ?(?:aluminum )?(?:lakes?)?(?: ?(?:,|/|and|or))+ ?#? ?\d{1,2}(?![\da-z]| ?%| [a-z]*% )(?= ?(?:$|[,.()/#]|and\b|or\b|lakes?\b|aluminum\b)))*)""",
        )
        private val E_NUMBER = Regex("""(?<!vitamin )\b(?:e|ins) ?(\d{3,4}(?:[a-h]?(?:x|ix|iv|v?i{0,3})))\b""")

        private const val KIND = "natural|artificial|imitation|nature identical|synthetic"
        private const val NOT_A_KIND = "(?!natural|artificial|imitation|colors?\\b|colored\\b|coloring)"
        private const val FLAVORS = "flavor(?:s|ing|ings|ed)?"
        private val FLAVOR = Regex("""\b($KIND)(?:ly)?(?: ?(?:and or|and|or|/) ?($KIND))? (?:colors? (?:and|or) )?(?:$NOT_A_KIND[a-z0-9]+ ){0,4}$FLAVORS\b""")
        private val FLAVOR_REVERSED = Regex("""\b$FLAVORS ?[(:]? ?($KIND)(?: ?(?:and|or|/|,) ?($KIND))?(?= ?(?:$|[,.)]))""")
        private const val FLAVOR_OF = "(?:organic|vegan|smoke|vanilla|butter|cheese|chicken|beef) "
        private val PLAIN_FLAVORING = Regex(
            """(?:^|[,.:(]) ?(?:$FLAVOR_OF)?flavor(?:s|ing|ings)?(?= ?(?:$|[,.()]))""" +
                """|(?:^|[,.:(]) ?(?:$FLAVOR_OF)?flavorings?(?= (?:may|contains?|containing|including|with|substances?|colors?|emulsifiers?|stabili[sz]ers?|thickeners?|""" +
                """acidity|acids?|antioxidants?|sweeteners?|preservatives?|allergy|allergens?|nutrition|for|suitable|\d)\b)""",
        )

        /** "Colour (", "Colours:" as UK packs head them. */
        private val COLOR_HEADING = Regex("""\bcolors? ?[:(]""")
        private val GENERAL_COLOR = Regex("""\b(?:artificial(?:ly)?|synthetic)(?: (?:flavors?|flavorings?|food|sweeteners?|and|or|certified|natural))* colou?r(?:s|ed|ing|ings)?\b|\b(?:artificial|synthetic) dyes?\b""")
        private val VANILLIN_BEFORE = Regex("""vanillin ?[(,:]? ?(?:an )?$""")
        private val VANILLIN_AFTER = Regex(""" ?[(:] ?(?:ethyl )?vanillin\b""")
        private val STARCH = Regex(
            """(?<!genetically )\bmodified (?:and unmodified )?\(?(?:(?!oil|atmosphere|palm|milk)[a-z]+\)? ){0,4}?(?:corn)?starch(?:es)?\b""" +
                """|\b(?:corn)?starch(?:es)?,? ?\(?modified\b""",
        )

        private val GENERAL_NAMES = mapOf(
            ARTIFICIAL_COLOR to { row: AdditiveRow -> row.additive.isArtificial && row.number in 100..181 },
            ARTIFICIAL_SWEETENER to { row: AdditiveRow -> row.additive.purpose == "artificial sweetener" },
            PLAIN_FLAVOR to { row: AdditiveRow -> row.key == NATURAL_FLAVOR || row.key == ARTIFICIAL_FLAVOR },
            SULFITES to { row: AdditiveRow -> row.number in 220..228 },
            // "Mono- and diglycerides of fatty acids" is often tagged as fatty acids too.
            FATTY_ACIDS to { row: AdditiveRow -> row.number in 470..495 },
        )

        private val WITHOUT_NUMERAL = Regex("""\d+[a-h]?""")

        /** Drops "artificial color" when Red 40 is named, and "e450" when "e450i" is. */
        fun withoutGeneralNames(rows: List<AdditiveRow>): List<AdditiveRow> = rows.filterNot { row ->
            val isSpecific = GENERAL_NAMES[row.key]
            rows.any { other -> other !== row && (isSpecific?.invoke(other) == true || isVariant(other.key, of = row.key)) }
        }

        private fun isVariant(key: String, of: String): Boolean =
            key.length > of.length && WITHOUT_NUMERAL.matches(of) && key.startsWith(of) && key.substring(of.length).all { it.isLetter() }
    }
}
