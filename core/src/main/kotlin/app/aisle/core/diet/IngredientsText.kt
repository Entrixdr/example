package app.aisle.core.diet

internal class TextHit(val verdict: Verdict, val evidence: String)

/** An ingredients text broken into words, with what its allergen statements and "free from" claims apply to. */
internal class IngredientsText(raw: String, private val languageHint: String?, private val photo: Boolean) {
    private val text = cleanText(raw)
    private val tokens = numberedAdditives(tokenize(text)).let { if (photo) it.map(Misreadings::correct) else it }
    private val english = isEnglish(tokens, languageHint)
    private val found = HashMap<Lexicon, List<Match>>()

    /** True for words that name an allergen, whichever one it is. */
    private val allergenWord = BooleanArray(tokens.size).also { marks ->
        for (lexicon in Lexicons.allergens) for (m in matches(lexicon)) {
            if (m.kind != TermKind.LOOK_ALIKE) for (i in m.first..m.last) marks[i] = true
        }
    }
    private val negated = BooleanArray(tokens.size).also(::markNegations)

    /** The "may contain" phrase each word falls under, if any. */
    private val warnedBy = arrayOfNulls<IntRange>(tokens.size)

    /** Words belonging to allergen statements rather than to the list itself. */
    private val aside = BooleanArray(tokens.size)

    init {
        markWarnings()
        markContainsStatements()
    }

    /** Why the absence of a match would prove nothing, or null when this is a complete, readable list. */
    val problem: String? by lazy(LazyThreadSafetyMode.NONE) {
        val words = tokens.filter { it.isWord }
        val listed = tokens.indices.filter { tokens[it].isWord && !aside[it] && tokens[it].norm !in STATEMENT_WORDS }
        when {
            words.all { it.norm in Vocabulary.placeholder } || listed.isEmpty() && !isCutOff() -> NO_LIST
            !isEnglish(listed.map { tokens[it] }, languageHint) -> NOT_ENGLISH
            tokens.count { it.norm in Vocabulary.nutritionTable } >= 4 -> SCRAMBLED
            isCutOff() -> PART_MISSING
            listed.size == 1 -> SINGLE
            listed.none { it != listed.first() && tokens[it].startsItem } &&
                listed.any { i -> tokens[i].singulars.any { it in Vocabulary.composite } } -> SINGLE
            else -> null
        }
    }

    /** The worst thing this text says about any of the [lexicons]. */
    fun find(lexicons: List<Lexicon>): TextHit? = lexicons.flatMap { lexicon ->
        matches(lexicon).filter { it.kind != TermKind.LOOK_ALIKE && !negated[it.first] && !isSettled(it, lexicon) }
    }.sortedBy { it.first }.map { it to verdict(it) }.maxByOrNull { it.second }?.let { (m, v) -> TextHit(v, evidence(m)) }

    /** Whole-word search for something the user typed. */
    fun findPhrase(phrase: List<Token>): TextHit? {
        val wanted = phrase.map { it.singulars }
        val hits = tokens.indices.mapNotNull { first ->
            var misread: String? = null
            val last = first + wanted.lastIndex
            val fits = last < tokens.size && wanted.indices.all { k ->
                val t = tokens[first + k]
                (k == 0 || !t.startsItem) && (
                    t.singulars.any { it in wanted[k] } ||
                        photo && phrase[k].norm.length >= 5 && !Misreadings.isKnown(t.norm) &&
                        Misreadings.withinOneEdit(t.norm, phrase[k].norm).also { if (it) misread = phrase[k].norm }
                    )
            }
            if (fits) Match(first, last, TermKind.NAMES, misread) else null
        }
        return hits.map { it to if (it.misreadAs != null || warnedBy[it.first] != null) Verdict.MAY_CONTAIN else Verdict.CONFLICT }
            .maxByOrNull { it.second }?.let { (m, v) -> TextHit(v, evidence(m)) }
    }

    private class Match(val first: Int, val last: Int, val kind: TermKind, val misreadAs: String?)

    private fun matches(lexicon: Lexicon): List<Match> = found.getOrPut(lexicon) {
        val all = ArrayList<Match>()
        for (first in tokens.indices) for (term in lexicon.startingWith(tokens[first], english)) {
            if (first + term.words.size <= tokens.size) matchAt(first, term)?.let(all::add)
        }
        all.filter { m ->
            all.none { o ->
                o.first <= m.first && o.last >= m.last &&
                    (o.last - o.first > m.last - m.first || o.kind == TermKind.LOOK_ALIKE && m.kind != TermKind.LOOK_ALIKE)
            }
        }
    }

    private fun matchAt(first: Int, term: Term): Match? {
        var misread: String? = null
        for ((k, word) in term.words.withIndex()) {
            val t = tokens[first + k]
            if (k > 0 && t.startsItem) return null
            if (word.matches(t)) continue
            if (!word.matchesMisread(t)) return null
            misread = t.misreadOf.first { it in word.stems }
        }
        return Match(first + term.contextWords, first + term.words.lastIndex, term.kind, misread)
    }

    private fun verdict(m: Match): Verdict = when {
        m.kind != TermKind.NAMES || m.misreadAs != null || warnedBy[m.first] != null || isImitation(m) -> Verdict.MAY_CONTAIN
        else -> Verdict.CONFLICT
    }

    private fun isImitation(m: Match): Boolean {
        val item = itemAround(m.first, m.last)
        val before = (item.first until m.first).map { tokens[it].norm }
        val after = (m.last + 1..item.last).map { tokens[it].norm }
        return "imitation" in before || ("artificial" in before || "artificially" in before) && after.any { it.startsWith("flavo") }
    }

    private fun isSettled(m: Match, lexicon: Lexicon): Boolean {
        val item = itemAround(m.first, m.last)
        val details = bracketAfter(item.last)
        return when (m.kind) {
            TermKind.RECIPE -> details.count { tokens[it].startsItem } >= 3
            TermKind.SOURCE_UNSTATED -> (item + details).any { tokens[it].norm in lexicon.statedSources }
            else -> false
        }
    }

    private fun itemAround(first: Int, last: Int): IntRange {
        var s = first
        while (s > 0 && !tokens[s].startsItem) s--
        var e = last
        while (e + 1 < tokens.size && !tokens[e + 1].startsItem) e++
        return s..e
    }

    /** The words in the bracket that opens right after the item ending at [last], skipping a percentage. */
    private fun bracketAfter(last: Int): List<Int> {
        var i = last + 1
        while (i < tokens.size && !tokens[i].isWord && tokens[i].gap.none { it in OPEN }) i++
        if (i >= tokens.size || tokens[i].gap.trimStart(' ', '%', '*').firstOrNull()?.let { it in OPEN } != true) return emptyList()
        val depth = tokens[i].depth
        var level = depth
        return buildList {
            add(i)
            for (k in i + 1 until tokens.size) {
                for (c in tokens[k].gap) {
                    if (c in CLOSE) level--
                    if (level < depth) return@buildList
                    if (c in OPEN) level++
                }
                add(k)
            }
        }
    }

    // Free-from claims

    private fun markNegations(out: BooleanArray) {
        for (i in tokens.indices) {
            val norm = tokens[i].norm
            when {
                norm == "non" -> if (tokens.getOrNull(i + 1)?.startsItem == false && allergenWord[i + 1]) out[i + 1] = true
                isListNegation(i) -> negateList(i + 1, out)
                norm in NO_WORDS -> {
                    val opensSentence = i == 0 || tokens[i].sentence != tokens[i - 1].sentence
                    if (opensSentence) negateList(i + 1, out) else negateRun(skipFillers(i + 1), out)
                }
                (norm == "free" || norm == "frei") && !tokens[i].startsItem -> negateBefore(i, out)
            }
        }
    }

    /** True at the last word of "contains no", "does not contain", "free from" and the like. */
    private fun isListNegation(i: Int): Boolean {
        val before = tokens.getOrNull(i - 1)?.norm ?: return false
        return when (tokens[i].norm) {
            "no" -> before in CONTAIN_WORDS
            "contain", "containing", "contains", "contiene", "enthalten" -> before in setOf("not", "no", "non", "never")
            "from", "of" -> before == "free"
            "de" -> before in setOf("libre", "exempt", "pas")
            "von" -> before == "frei"
            else -> false
        }
    }

    private fun skipFillers(from: Int): Int {
        var i = from
        while (i < tokens.size && !tokens[i].startsItem && tokens[i].norm in FILLERS) i++
        return i
    }

    private fun negateRun(from: Int, out: BooleanArray) {
        var i = from
        while (i < tokens.size && !tokens[i].startsItem && allergenWord[i]) out[i++] = true
    }

    /**
     * "Contains no milk, eggs or nuts." covers the whole list, but only when nothing except allergens follows until the sentence ends.
     * Otherwise the text may have gone back to listing ingredients, so only the first food is covered.
     */
    private fun negateList(from: Int, out: BooleanArray) {
        val sentence = tokens[from - 1].sentence
        var end = from
        while (end < tokens.size && tokens[end].sentence == sentence && (allergenWord[end] || tokens[end].norm in LIST_WORDS)) end++
        if (end == tokens.size || tokens[end].sentence != sentence || tokens[end].norm in CLAUSE_STARTS) {
            for (i in from until end) if (allergenWord[i]) out[i] = true
        } else {
            negateRun(skipFillers(from), out)
        }
    }

    /** "nut free" covers "nut"; "peanut and nut free" on its own covers both. */
    private fun negateBefore(free: Int, out: BooleanArray) {
        val next = tokens.getOrNull(free + 1)?.takeIf { !it.startsItem }?.norm
        if (next in NOT_A_CLAIM) return
        var i = free - 1
        while (i >= 0 && allergenWord[i]) {
            out[i] = true
            if (tokens[i].startsItem) return
            i--
        }
        if (next != null) return
        val item = itemAround(free, free).first
        if ((item until free).all { allergenWord[it] || tokens[it].norm in LIST_WORDS }) {
            for (k in item until free) if (allergenWord[k]) out[k] = true
        }
    }

    // Statements

    private fun markWarnings() {
        for (i in tokens.indices) {
            val phrase = warningEndingAt(i) ?: continue
            for (k in phrase) aside[k] = true
            if (tokens[i].norm == "present") {
                val item = itemAround(i, i).first
                for (k in item until phrase.first) {
                    if (warnedBy[k] == null) warnedBy[k] = phrase
                    aside[k] = true
                }
                continue
            }
            var k = i + 1
            while (k < tokens.size && tokens[k].sentence == tokens[i].sentence && tokens[k].depth >= tokens[i].depth && !startsStatement(k)) {
                if (warnedBy[k] == null) warnedBy[k] = phrase
                aside[k] = true
                k++
            }
        }
    }

    /** The warning phrase whose last word is [i], such as "may contain" or "made in a facility". */
    private fun warningEndingAt(i: Int): IntRange? {
        fun word(k: Int) = tokens.getOrNull(k)?.takeIf { it.sentence == tokens[i].sentence }?.norm
        fun after(vararg words: String): IntRange? {
            for (k in i - 1 downTo maxOf(0, i - 2)) if (word(k) in words) return k..i
            return null
        }
        return when (tokens[i].norm) {
            "contain", "include" -> after("may", "can", "could", "might")
            "present" -> if (word(i - 1) == "be") after("may") else null
            "contenir" -> after("peut", "peuvent")
            "contener", "tener" -> after("puede", "pueden")
            "contenere" -> after("puo", "possono")
            "traces", "trazas", "tracce", "spuren" -> i..i
            "trace" -> if (word(i + 1) in setOf("of", "amounts")) i..i else null
            "kann", "konnen" -> if ((i + 1 until tokens.size).any { word(it) == "enthalten" }) i..i else null
            "for" -> if (word(i - 1) == "suitable" && word(i - 2) == "not") i - 2..i else if (word(i - 1) == "unsuitable") i - 1..i else null
            "guarantee" -> after("cannot", "not")
            "contact", "contamination" -> after("cross")
            in FACILITIES -> facilityPhrase(i, ::word)
            in LOOSE_FACILITIES -> if ((1..3).any { word(i - it) in setOf("in", "at", "same", "shared") }) facilityPhrase(i, ::word) else null
            "line", "lines" -> if ((1..3).any { word(i - it) in setOf("production", "processing", "packing", "packaging", "same", "shared", "on") }) facilityPhrase(i, ::word) else null
            else -> null
        }
    }

    private fun facilityPhrase(i: Int, word: (Int) -> String?): IntRange? {
        val start = (i - 8 until i).filter { it >= 0 && word(it) in PROCESSING }.minOrNull() ?: return null
        return start..i
    }

    /** True where a new statement or list begins and a warning before it no longer applies. */
    private fun startsStatement(i: Int): Boolean = when (tokens[i].norm) {
        "contains", "enthalt", "contient", "contiene" -> tokens.getOrNull(i - 1)?.norm !in NOT_A_STATEMENT
        "ingredients", "allergens", "ingredientes", "ingredienti", "zutaten" -> tokens.getOrNull(i + 1)?.gap?.trimStart()?.startsWith(":") == true
        else -> false
    }

    /** "Contains: milk, soy." says nothing about what else is in the product. */
    private fun markContainsStatements() {
        for (i in tokens.indices) {
            if (tokens[i].norm !in STATEMENT_STARTS || aside[i]) continue
            var end = i + 1
            while (end < tokens.size && tokens[end].sentence == tokens[i].sentence && !aside[end] && (allergenWord[end] || tokens[end].norm in LIST_WORDS)) end++
            if (end == tokens.size || tokens[end].sentence != tokens[i].sentence || aside[end] || startsStatement(end)) {
                for (k in i until end) aside[k] = true
            }
        }
    }

    // Can the absence of a match be trusted?

    private fun isEnglish(words: List<Token>, hint: String?): Boolean {
        val letters = text.filter { it.isLetter() }
        if (letters.count { Character.UnicodeScript.of(it.code) != Character.UnicodeScript.LATIN } * 10 > letters.length) return false
        val telling = words.filter { it.isWord && it.norm.length > 1 && it.norm !in Vocabulary.neutral && !E_NUMBER.matches(it.norm) }
        if (telling.isEmpty()) return false
        val share = telling.count { Vocabulary.isEnglish(it.norm) }.toDouble() / telling.size
        return share >= if (hint.equals("en", ignoreCase = true)) 0.5 else 0.6
    }

    private fun isCutOff(): Boolean {
        val end = text.trimEnd()
        val unfinished = end.isEmpty() || end.last() in ",;:([{-–&/…" || end.endsWith("...") ||
            tokens.lastOrNull()?.norm in UNFINISHED || end.indexOfLast { it in OPEN } > end.indexOfLast { it in CLOSE }
        return unfinished || photo && end.split(BLANK_LINE).any { !SENTENCE_END.containsMatchIn(it.trimEnd()) }
    }

    // Evidence

    private fun evidence(m: Match): String {
        var (s, e) = itemAround(m.first, m.last).let { it.first to it.last }
        (s until m.first).lastOrNull { tokens[it].norm in CONTAIN_WORDS || tokens[it].norm in STATEMENT_WORDS }?.let { s = it + 1 }
        (m.last + 1..e).firstOrNull { tokens[it].norm in CLAUSE_STARTS || tokens[it].norm in STATEMENT_WORDS }?.let { e = it - 1 }
        val whole = e - s < 7
        if (!whole) {
            s = maxOf(s, m.first - 2)
            e = minOf(e, m.last + 2)
        }
        while (s < m.first && (!tokens[s].isWord || tokens[s].norm in LEADING)) s++
        while (e > m.last && (!tokens[e].isWord || tokens[e].norm in LEADING)) e--

        val phrase = warnedBy[m.first]
        val item = quote(s, e).takeIf { it.length <= 50 } ?: quote(m.first, m.last).take(50)
        return when {
            m.misreadAs != null -> "\"$item\" (looks like ${m.misreadAs})"
            phrase != null && phrase.first < s -> quote(phrase.first, e).takeIf { it.length <= 60 } ?: "${quote(phrase.first, phrase.last).take(28)} … $item"
            else -> (if (whole) parentOf(s, e) else null)?.let { "$it ($item)" } ?: item
        }
    }

    /** "lecithins" for the "soya" in "lecithins (soya)". */
    private fun parentOf(s: Int, e: Int): String? {
        if (s == 0 || !tokens[s].startsItem || tokens[s].gap.trim() !in OPEN_STRINGS) return null
        val after = tokens.getOrNull(e + 1)?.gap ?: text.substring(tokens[e].end)
        if (after.trimStart().firstOrNull()?.let { it in CLOSE } != true) return null
        val parent = itemAround(s - 1, s - 1).first
        return if (s - parent <= 3) quote(parent, s - 1) else null
    }

    private fun quote(s: Int, e: Int): String {
        val q = text.substring(tokens[s].start, tokens[e].end).replace(NOISE, " ").replace(SPACES, " ").trim(' ', ',', '.', ':', '-')
        return if (q.any { it.isLowerCase() }) q else q.lowercase()
    }

    companion object {
        const val NO_LIST = "No ingredients list"
        const val NOT_ENGLISH = "Ingredients are not in English"
        const val PART_MISSING = "Part of the list may be missing"
        const val SCRAMBLED = "The ingredients text is mixed up with other text"
        const val SINGLE = "Only one ingredient is listed"

        private const val OPEN = "([{（"
        private const val CLOSE = ")]}）"
        private val OPEN_STRINGS = setOf("(", "[", "{", "（")
        private val BLANK_LINE = Regex("\\n\\s*\\n")
        private val SENTENCE_END = Regex("(?<!\\.)[.!][)\\]\"'”’*]*$")
        private val NOISE = Regex("[*†‡^\"]|\\(?<?\\s*\\d+(?:[.,]\\d+)?\\s*%\\)?")
        private val SPACES = Regex("\\s+")
        private val E_NUMBER = Regex("e\\d{3,4}[a-z]?")

        private val NO_WORDS = setOf("no", "without", "sans", "sin", "ohne", "senza", "zero", "kein", "keine", "keinen")
        private val FILLERS = setOf("added", "any", "of", "de", "d", "di", "trace", "traces", "detectable", "known", "intentionally", "tree", "the", "other")
        private val LIST_WORDS = setOf("and", "or", "nor", "any", "added", "other", "tree", "of", "the", "product", "products", "ingredients", "ingredient", "derivatives", "protein", "proteins", "et", "y", "e", "und", "oder", "ou", "o")
        private val CLAUSE_STARTS = setOf("but", "may", "made", "manufactured", "produced", "packed", "packaged", "processed", "however", "contains", "ingredients")
        private val NOT_A_CLAIM = setOf("from", "of", "range", "run", "running", "flowing")
        private val CONTAIN_WORDS = setOf("contain", "contains", "containing")
        private val STATEMENT_WORDS = setOf("contains", "contain", "allergens", "allergen", "allergy", "advice", "information", "ingredients", "ingredient")
        private val STATEMENT_STARTS = setOf("contains", "contain", "allergens", "allergen", "enthalt", "contient", "contiene")
        private val NOT_A_STATEMENT = setOf("that", "which", "also", "may", "not", "facility", "equipment", "factory")
        private val FACILITIES = setOf("facility", "facilities", "equipment", "premises", "factory", "factories")
        private val LOOSE_FACILITIES = setOf("plant", "bakery", "kitchen", "site", "environment", "area", "machinery")
        private val PROCESSING = setOf("made", "manufactured", "produced", "processed", "packed", "packaged", "prepared", "baked", "roasted", "handled", "shared", "same", "in", "on", "at")
        private val UNFINISHED = setOf("and", "or", "with", "of", "from", "contains", "contain", "the", "in", "less", "than")
        private val LEADING = setOf("and", "or", "with", "of", "the", "less", "than", "following", "from", "in", "a")
        private val ADDITIVE_CLASSES = setOf("preservative", "emulsifier", "colour", "color")
        private val ADDITIVE_NUMBER = Regex("\\d{3}[a-z]?")
        private val QUANTITY = Regex("^\\s*(%|mg|g|ml|iu|ppm)")

        /** Some countries print "preservative (220)" without the E. */
        private fun numberedAdditives(tokens: List<Token>): List<Token> = tokens.mapIndexed { i, t ->
            val isAdditive = ADDITIVE_NUMBER.matches(t.norm) &&
                (1..6).any { d -> tokens.getOrNull(i - d)?.takeIf { it.sentence == t.sentence }?.let { p -> p.singulars.any { it in ADDITIVE_CLASSES } } == true } &&
                tokens.getOrNull(i + 1)?.let { QUANTITY.containsMatchIn(it.gap + it.norm) } != true
            if (isAdditive) Token("e${t.norm}", t.start, t.end, t.gap, t.startsItem, t.depth, t.sentence) else t
        }
    }
}
