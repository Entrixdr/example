package app.aisle.core.quality

import app.aisle.core.diet.withoutWebCode
import java.text.Normalizer
import java.util.Locale

/**
 * Ingredient text reduced to lowercase words and the few marks that carry meaning: `,` between ingredients, `.` between
 * sentences, brackets, `:`, `/`, `#` and `%`. Everything else, line breaks and hyphens included, is a space.
 */
internal class LabelText(raw: String) {
    val text: String = normalize(raw)

    private val leftOut: List<IntRange> by lazy(LazyThreadSafetyMode.NONE) { leftOutRanges() }

    /** True when the label says this is not in the product: "no BHT", "MSG-free", "non-hydrogenated". */
    fun isLeftOut(start: Int, end: Int): Boolean =
        leftOut.any { start in it } ||
            FREE_AFTER.matchesAt(text, end) ||
            NON_BEFORE.containsMatchIn(text.substring(maxOf(0, start - 6), start))

    /** True for "naturally occurring sulfites" and "nitrites naturally occurring in celery". */
    fun isThereByNature(start: Int, end: Int): Boolean =
        OCCURS_NATURALLY.containsMatchIn(text.substring(maxOf(0, start - 60), start)) || NATURALLY_AFTER.matchesAt(text, end)

    /** True for "BHT is added to the packaging material". */
    fun isInPackaging(end: Int): Boolean = PACKAGING_AFTER.matchesAt(text, end)

    /** True when the words are named as a color: "colored with beet juice", "paprika (color)", "colors (turmeric)". */
    fun isForColor(start: Int, end: Int): Boolean {
        if (COLOR_AFTER.matchesAt(text, end)) return true
        val sentence = text.substring(text.lastIndexOf('.', start - 1) + 1, start)
        if (COLORED_WITH.containsMatchIn(sentence)) return true
        val opening = openBracketBefore(start)
        if (opening >= 0) return COLOR_HEADING.containsMatchIn(text.substring(maxOf(0, opening - 40), opening))
        return COLOR_LIST.containsMatchIn(sentence)
    }

    /** True inside an allergen note such as "Contains: milk, sulfites", as opposed to "contains 2% or less of". */
    fun isInAllergenNote(start: Int): Boolean {
        val from = maxOf(text.lastIndexOf('.', start - 1), text.lastIndexOf('(', start - 1)) + 1
        return ALLERGEN_NOTE.containsMatchIn(text.substring(from, start))
    }

    private fun openBracketBefore(position: Int): Int {
        var depth = 0
        for (i in position - 1 downTo 0) when (text[i]) {
            ')' -> depth++
            '(' -> if (depth == 0) return i else depth--
        }
        return -1
    }

    private fun leftOutRanges(): List<IntRange> = NO.findAll(text).flatMap { match -> leftOutBy(match.range.last + 1) }.toList()

    /**
     * What one "no" covers. It reaches over "or" always, and over a comma only when the list is clearly still part of the
     * claim, because "no salt added tomatoes, citric acid" does contain citric acid.
     */
    private fun leftOutBy(from: Int): List<IntRange> {
        val end = CLAIM_END.find(text, from)?.range?.first ?: text.length
        val claim = text.substring(from, end)
        val parts = mutableListOf<Part>()
        var start = 0
        var joiner = ""
        for (separator in LIST_SEPARATOR.findAll(claim)) {
            parts += Part(joiner, claim.substring(start, separator.range.first), from + start)
            joiner = separator.value.trim()
            start = separator.range.last + 1
        }
        parts += Part(joiner, claim.substring(start), from + start)

        val covered = mutableListOf<IntRange>()
        val firstIsClaim = isClaim(parts.first().words)
        if (firstIsClaim) covered += parts.first().range
        for (i in 1 until parts.size) {
            val part = parts[i]
            val orComes = (i until minOf(parts.size, i + MAX_LIST)).any { "or" in parts[it].joiner }
            val reaches = when {
                "or" in part.joiner -> true
                part.joiner == "," -> (firstIsClaim || parts.first().wordCount <= 1) && (orComes || isGeneral(part.words))
                else -> firstIsClaim && isClaim(part.words)
            }
            if (!reaches) break
            covered += part.range
        }
        return covered
    }

    private class Part(val joiner: String, val words: String, val start: Int) {
        /** Only the first few words: past that, a label with lost punctuation has moved on to something else. */
        val range: IntRange get() = start..(start + (FIFTH_WORD.find(words)?.range?.last ?: words.length))
        val wordCount: Int get() = words.split(' ').count { it.isNotEmpty() }
    }

    private fun isClaim(words: String): Boolean {
        val rest = FILLER.replace(words.trim(), "")
        return GENERAL_WORD.matchesAt(rest, 0) || ADDITIVE_WORDS.matchAt(rest, 0) != null
    }

    private fun isGeneral(words: String): Boolean = GENERAL_ONLY.matches(words.trim())

    companion object {
        /** Longer than any US label on file; past it, text is a scanning accident and would take seconds to search. */
        private const val LONGEST_LABEL = 10_000
        private const val MAX_LIST = 5
        private val FIFTH_WORD = Regex("""^ ?(?:[^ ]+ ){4}""")

        private val FDC = Regex("""\b(?:f\.?\s?)?d\.?\s?(?:&|\+|/|and)\s?c\b\.?|\bfdc\b""")
        private val NUMBER_SIGN = Regex("""\bno\s?[.,]?\s?(?=\d)|\bnos?\.\s?(?=#?\d)|n[°º]\s?(?=\d)""")
        private val POINT_IN_NUMBER = Regex("""(?<=\d)[.,](?=\d)""")
        private val COMBINING = Regex("""\p{M}+""")
        private val SPACES = Regex(""" {2,}""")
        private val BRITISH = listOf("colour" to "color", "flavour" to "flavor", "sulph" to "sulf", "aluminium" to "aluminum", "hydrolys" to "hydrolyz", "fibre" to "fiber")

        /** "not" only counts with a verb: "not from concentrate" leaves nothing out. */
        private val NO = Regex("""\b(?:no|without|never(?: any)?|free (?:of|from)|(?:does|do|is|are)? ?not (?:contain|include|use|have)(?:ing|s)?|zero(?= (?:artificial|preservative|additive|added))|neither)(?: ?: ?| )(?!\d|#)""")
        private val CLAIM_END = Regex("""[.()]|\b(?:but|except|other than|only|contains?|made with|ingredients)\b""")
        private val LIST_SEPARATOR = Regex(""",? ?\b(?:or|nor|and or|and)\b ?|,""")
        private val FILLER = Regex("""^(?:(?:added|any|use of|other|detectable|organic) )+""")
        private const val GENERAL = "artificial(?:ly)?|synthetic|chemicals?|preservatives?|additives?|colou?r(?:s|ing|ings|ed)?|flavor(?:s|ing|ings|ed)?|sweeteners?|dyes?|" +
            "nitrates?|nitrites?|sulfites?|high fructose|hydrogenated|partially hydrogenated|trans fats?|msg|gmos?|gluten|fillers?|antibiotics|hormones"
        private val GENERAL_WORD = Regex("""(?:$GENERAL)\b""")
        private val GENERAL_ONLY = Regex("""(?:(?:$GENERAL|added|ingredients|any|of any kind) ?)+""")

        private val FREE_AFTER = Regex(""" free\b(?! (?:of|from|flowing)\b)""")
        private val NON_BEFORE = Regex("""\bnon $""")
        private val OCCURS_NATURALLY = Regex("""\bnatural(?:ly)? occurring (?:[a-z]+ ){0,3}$""")
        private val NATURALLY_AFTER = Regex(""" (?:that |which |are )*(?:naturally occurring|occurs? naturally|naturally occurs?)""")

        private val PACKAGING_AFTER = Regex(""" ?\)?,? ?(?:(?:is|are|has been|as a preservative|preservative) )*(?:added )?(?:to|in) (?:the )?(?:packag|liner|inner)""")

        private const val BY_COLOR = "colou?r(?:s|ing|ings|ed|ant|ants)?"
        private val COLOR_AFTER = Regex(""" ?(?:(?:juice|extract|powder|concentrate|root|puree|oil|oleoresin) ){0,2}\(?(?:(?:for|as|a|an|added|natural|provides?|used|vegetable|to|enhance) ){0,4}$BY_COLOR\b""")
        private val COLORED_WITH = Regex("""\bcolored (?:[a-z]+ )?(?:with|by|using) (?:[a-z]+ ){0,6}$|\bcolors? (?:from|of|with) (?:[a-z]+ ){0,4}$""")
        private val COLOR_HEADING = Regex("""\b$BY_COLOR(?: added)?(?: (?:including|includes?|with|from))? ?:? ?$""")
        private val COLOR_LIST = Regex("""\b$BY_COLOR(?: added)? ?:[a-z0-9, ]*$""")

        private val ALLERGEN_NOTE = Regex("""^ ?(?:may )?contains?\b(?!.*(?:%|\bless\b|\bfollowing\b|\bmore\b))""")

        fun normalize(raw: String): String {
            var s = withoutWebCode(raw.take(LONGEST_LABEL)).lowercase(Locale.ROOT)
            s = FDC.replace(s, " ")
            s = NUMBER_SIGN.replace(s, " ")
            s = POINT_IN_NUMBER.replace(s, " ")
            s = COMBINING.replace(Normalizer.normalize(s, Normalizer.Form.NFKD), "")
            val out = StringBuilder(s.length + 16)
            for (c in s) when (c) {
                ',', ';', '•', '|', '·' -> out.append(',')
                '.', '!', '?' -> out.append('.')
                '(', '[', '{', '<' -> out.append(" (")
                ')', ']', '}', '>' -> out.append(") ")
                '&' -> out.append(" and ")
                ':', '/', '#', '%' -> out.append(c)
                else -> out.append(if (c.isLetterOrDigit()) c else ' ')
            }
            s = SPACES.replace(out, " ")
            for ((british, american) in BRITISH) s = s.replace(british, american)
            return s
        }
    }
}

/** Finds the longest known phrase starting at a position, whatever spaces, hyphens or line breaks the label put inside it. */
internal class PhraseMatcher<T>(phrases: List<Pair<String, T>>) {
    private class Node<T> {
        val next = HashMap<Char, Node<T>>(2)
        var value: T? = null
    }

    data class Hit<T>(val value: T, val end: Int)

    private val root = Node<T>()

    init {
        for ((phrase, value) in phrases) {
            add(phrase, value)
            if (!phrase.endsWith('s')) add(phrase + "s", value)
        }
    }

    private fun add(phrase: String, value: T) {
        var node = root
        for (c in phrase) if (c.isLetterOrDigit()) node = node.next.getOrPut(c) { Node() }
        if (node.value == null) node.value = value
    }

    fun matchAt(text: String, start: Int): Hit<T>? {
        var node = root
        var best: Hit<T>? = null
        for (i in start until text.length) {
            val c = text[i]
            if (!c.isLetterOrDigit()) {
                if (c == ' ' || c == '/' || c == '(' || c == ':') continue
                return best
            }
            node = node.next[c] ?: return best
            val atWordEnd = i + 1 == text.length || !text[i + 1].isLetterOrDigit()
            if (atWordEnd) node.value?.let { best = Hit(it, i + 1) }
        }
        return best
    }
}

/** What a known phrase stands for: an additive, an ingredient that says how the food was made, or neither for a [LOOKALIKES] entry. */
internal class Phrase(val row: AdditiveRow?, val factoryOnly: Boolean, val onlyAsColor: Boolean = false, val isCosmetic: Boolean = false)

internal val ADDITIVE_WORDS: PhraseMatcher<Phrase> by lazy {
    PhraseMatcher(
        ADDITIVE_ROWS.flatMap { row ->
            row.words.map { it to Phrase(row, row.factoryOnly) } + row.colorWords.map { it to Phrase(row, row.factoryOnly, onlyAsColor = true) }
        } + FACTORY_WORDS.map { it to Phrase(null, true) } + COSMETIC_WORDS.map { it to Phrase(null, false, isCosmetic = true) } + LOOKALIKES.map { it to Phrase(null, false) },
    )
}
