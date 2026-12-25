package app.aisle.core.diet

internal class TextHit(val verdict: Verdict, val evidence: String)

/** An ingredients text broken into words, with what its allergen statements and "free from" claims apply to. */
internal class IngredientsText(raw: String, private val languageHint: String?, private val photo: Boolean) {
    private val text = cleanText(raw)
    private val tokens = numberedAdditives(tokenize(text)).map { if (photo) Misreadings.correct(it) else it }.map(::withoutStuckNumber)
    private val english = isEnglish(tokens, languageHint).also { if (it && !photo) tokens.forEach(Misreadings::guess) }
    private val found = HashMap<Lexicon, List<Match>>()

    /** True for words that name an allergen, whichever one it is. */
    private val allergenWord = BooleanArray(tokens.size).also { marks ->
        for (lexicon in Lexicons.allergens) for (m in matches(lexicon)) {
            if (m.kind != TermKind.LOOK_ALIKE) for (i in m.first..m.last) marks[i] = true
        }
    }

    /** The same for everything a free-from claim may be about, meat and honey included. */
    private val claimable = allergenWord.copyOf().also { marks ->
        for (lexicon in Lexicons.all - Lexicons.allergens.toSet()) for (m in matches(lexicon)) {
            if (m.kind != TermKind.LOOK_ALIKE) for (i in m.first..m.last) marks[i] = true
        }
    }

    /** The "may contain" phrase each word falls under, if any. */
    private val warnedBy = arrayOfNulls<IntRange>(tokens.size)

    /** Words belonging to claims and allergen statements rather than to the list itself. */
    private val aside = BooleanArray(tokens.size)
    private val negated = BooleanArray(tokens.size).also { markNegations(it); markPointers(it) }

    init {
        markWarnings()
        markContainsStatements()
    }

    private val table by lazy(LazyThreadSafetyMode.NONE) { nutritionTable() }
    private val listed by lazy(LazyThreadSafetyMode.NONE) {
        tokens.indices.filter {
            tokens[it].isWord && !aside[it] && !negated[it] && !table[it] && tokens[it].norm !in STATEMENT_WORDS && tokens[it].norm !in Vocabulary.packaging
        }
    }
    private val isOneItem get() = listed.isEmpty() || (listed.first() + 1..listed.last()).none { tokens[it].startsItem }

    /** Why the absence of a match would prove nothing, or null when this is a complete, readable list. */
    val problem: String? by lazy(LazyThreadSafetyMode.NONE) {
        val words = tokens.filter { it.isWord }
        // A bacterium, a nutrient or a claim on its own does not mean that the list was entered.
        val cultures = cultures()
        val foods = listed.filterNot { tokens[it].norm.length == 1 || AMOUNT.matches(tokens[it].norm) || tokens[it].norm in NUTRIENTS || tokens[it].norm in CLAIMED || tokens[it].norm in Vocabulary.notFoods || cultures[it] || isPrintedDate(it) }
        when {
            words.all { it.norm in Vocabulary.placeholder } || (listed.isEmpty() || listed.size > 1 && foods.isEmpty()) && !isCutOff() -> NO_LIST
            tokens.indices.count { !table[it] && tokens[it].norm in Vocabulary.nutritionTable } >= 4 -> SCRAMBLED
            !isEnglish(listed.map { tokens[it] }, languageHint) -> NOT_ENGLISH
            unreadable(raw) != null -> unreadable(raw)
            isCutOff() -> PART_MISSING
            listed.size == 1 -> SINGLE
            isOneItem && listed.any { i -> tokens[i].singulars.any { it in Vocabulary.composite } } -> SINGLE
            isOneItem && (listed.size >= 6 && text.lines().size < 3 || listed.size >= 4 && table.any { it }) -> RUN_ON
            else -> null
        }
    }

    /** Every word, in the plural too where that is how it stands. */
    val singulars: Set<String> get() = tokens.flatMapTo(HashSet()) { it.singulars }

    /**
     * The words of the only ingredient. Empty when there are more, when it says that it is all of the food, and when there are enough words for
     * a list that lost its commas: "sugar pasteurised egg white".
     */
    val onlyIngredient: Set<String> get() =
        if (!isOneItem || listed.size > 3 || "100%" in text) emptySet()
        else listed.filter { tokens[it].norm !in Vocabulary.notFoods }.flatMapTo(HashSet()) { tokens[it].singulars }

    /** "May contain nuts and other allergens" does not say which. "For other allergens, see ingredients in bold" says where to look. */
    val warnsOfUnnamed: Boolean get() = tokens.indices.any {
        warnedBy[it] != null && !negated[it] && tokens[it].norm in ALLERGEN_WORDS && tokens.getOrNull(it - 1)?.norm == "other" && tokens.getOrNull(it - 2)?.norm != "for"
    }

    val isSuitableForVegetarians: Boolean get() = saysVegetarian(tokens)

    /** The worst thing this text says about any of the [lexicons]. */
    fun find(lexicons: List<Lexicon>): TextHit? = lexicons.flatMap { lexicon ->
        val named = matches(lexicon).filter { it.kind != TermKind.LOOK_ALIKE && !negated[it.first] && !isSomethingElse(it, lexicon) && !isSettled(it, lexicon) }
            .map { it to verdict(it, lexicon) }
        named + implied(lexicon, isNamed = named.isNotEmpty()).map { it to Verdict.MAY_CONTAIN }
    }.sortedBy { it.first.first }.maxByOrNull { it.second }?.let { (m, v) -> TextHit(v, evidence(m)) }

    /** True when the only nuts named are plain "nuts", which people also call peanuts. */
    val hasOnlyPlainNuts: Boolean get() = matches(Lexicons.treeNuts).filter { it.kind != TermKind.LOOK_ALIKE && !negated[it.first] }.all { it.first == it.last && "nut" in tokens[it.first].singulars }

    /** Crisps are mostly potato or maize, so that comes first. */
    val isCrisps: Boolean get() = tokens.isNotEmpty() && itemAround(0, 0).any { i -> tokens[i].singulars.any { it in MADE_INTO_CRISPS } }

    /** What an allergen statement can only mean, although it does not say it outright. */
    private fun implied(lexicon: Lexicon, isNamed: Boolean): List<Match> = when {
        lexicon === Lexicons.milk || lexicon === Lexicons.treeNuts || lexicon === Lexicons.eggs ->
            matches(lexicon).filter { it.kind == TermKind.LOOK_ALIKE && isTwoAllergens(it) }.map { Match(it.last, it.last, TermKind.AMBIGUOUS, null, 0) }
        lexicon === Lexicons.gluten -> tokens.indices.filter(::isUnreadableCereal).map { Match(it, it, TermKind.AMBIGUOUS, null, 0) }
        lexicon === Lexicons.sesame && !isNamed -> tokens.indices.filter(::isAnySeed).map { Match(it, it, TermKind.AMBIGUOUS, null, 0) }
        lexicon === Lexicons.peanuts && !isNamed -> matches(Lexicons.treeNuts).filter(::isAnyNut)
        else -> emptyList()
    }

    /**
     * "May contain nuts, soya milk and fish": soya and milk, with a comma missing. In a list of ingredients it is one food.
     * "May contain VEGAN milk" is a mark that was read into the warning.
     */
    private fun isTwoAllergens(m: Match): Boolean {
        if (tokens[m.last].singulars.none { it == "milk" || it == "nut" || it == "egg" } || negated[m.first]) return false
        if (warnedBy[m.first] != null && (m.first until m.last).all { tokens[it].norm in PLANT_MARKS }) return true
        return m.last == m.first + 1 && isStated(m.first) &&
            Lexicons.allergens.any { l -> matches(l).any { it.kind != TermKind.LOOK_ALIKE && it.first == m.first && it.last == m.first } }
    }

    /** "Cereals containing" followed by anything but a readable "gluten", and "may contain cereals". */
    private fun isUnreadableCereal(i: Int): Boolean = reads(i, CEREAL) &&
        if (i < tokens.lastIndex && reads(i + 1, CONTAINING)) isStated(i) && tokens.getOrNull(i + 2)?.let { it.norm == "gluten" || "gluten" in it.misreadOf } != true
        else warnedBy[i] != null && !negated[i] && tokens.getOrNull(i + 1)?.let { it.startsItem || it.norm in LIST_WORDS } != false

    /** "May contain nuts and seeds", or "sesan e seeds". Sesame is the seed that packs have to name, but not all do. */
    private fun isAnySeed(i: Int): Boolean {
        val warning = warnedBy[i]?.takeIf { "seed" in tokens[i].singulars && !negated[i] } ?: return false
        if (!tokens[i].startsItem && (maxOf(warning.last + 1, i - 2) until i).any { tokens[it].norm.startsWith("ses") }) return true
        return (warning.last == i - 1 || tokens[i].startsItem || tokens[i - 1].norm in LIST_WORDS) &&
            tokens.indices.any { allergenWord[it] && !negated[it] && tokens[it].sentence == tokens[i].sentence }
    }

    /** "May contain nuts", which some packs print when they mean peanuts too. "Tree nuts" and "Brazil nuts" say what they mean. */
    private fun isAnyNut(m: Match): Boolean =
        m.kind == TermKind.NAMES && m.first == m.last && "nut" in tokens[m.first].singulars && warnedBy[m.first] != null && !negated[m.first] &&
            (tokens[m.first].startsItem || tokens[m.first - 1].singulars.none { it in NUTS }) &&
            matches(Lexicons.peanuts).none { it.kind != TermKind.LOOK_ALIKE && tokens[it.first].sentence == tokens[m.first].sentence }

    /** True in a "may contain" warning, and in a "contains" statement that has named nothing but allergens so far. */
    private fun isStated(i: Int): Boolean {
        if (warnedBy[i] != null) return true
        fun isSameSentence(k: Int) = k >= 0 && tokens[k].sentence == tokens[i].sentence
        var k = i - 1
        while (isSameSentence(k) && (allergenWord[k] || tokens[k].norm in LIST_WORDS || tokens[k].norm == "milk")) k--
        if (!isSameSentence(k) || tokens[k].norm !in STATEMENT_STARTS && !(tokens[k].norm in ADVICE && isSameSentence(k - 1) && tokens[k - 1].norm in ALLERGEN_WORDS)) return false
        return tokens[k + 1].gap.trimStart().startsWith(":") || (k - 1 downTo 0).takeWhile(::isSameSentence).all { tokens[it].norm in STATEMENT_WORDS }
    }

    /** What to say about a short word on a photo that may have been "egg" or "milk", or null when there is none. */
    fun unclearWord(lexicons: List<Lexicon>): String? {
        if (!photo) return null
        val names = SHORT_NAMES.filterTo(HashSet()) { name -> lexicons.any { name in it.nameWords } }
        return tokens.firstOrNull { it.isWord && Misreadings.mayBeOneOf(names, it.norm) }?.let { "A word could not be read: ${text.substring(it.start, it.end)}" }
    }

    /** Whole-word search for something the user typed. */
    fun findPhrase(phrase: List<Token>): TextHit? {
        val hits = tokens.indices.mapNotNull { phraseAt(it, phrase) }.toMutableList()
        if (phrase.size > 1 && phrase.last().isOil) {
            hits += tokens.indices.mapNotNull { phraseAt(it, phrase.dropLast(1)) }.mapNotNull { asOil(it) ?: asPalm(it) }
            if (phrase.size == 2) hits += tokens.indices.filter { i -> PARTS_OF_OIL.any { tokens[i].norm == phrase[0].norm + it } && !isDenied(i, i) }.map { Match(it, it, TermKind.NAMES, null, 0) }
        }
        return hits.sortedBy { it.first }.map { it to if (it.misreadAs != null || it.kind == TermKind.AMBIGUOUS || warnedBy[it.first] != null) Verdict.MAY_CONTAIN else Verdict.CONFLICT }
            .maxByOrNull { it.second }?.let { (m, v) -> TextHit(v, evidence(m)) }
    }

    private fun phraseAt(first: Int, phrase: List<Token>): Match? {
        val wanted = phrase.map { it.singulars }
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
        return if (fits && !isDenied(first, last)) Match(first, last, TermKind.NAMES, misread, 0) else null
    }

    private val Token.isOil: Boolean get() = "oil" in singulars || "fat" in singulars
    private val Token.isMadeOfOil: Boolean get() = isOil || norm == "margarine" || norm == "shortening"

    /** The whole of "palm fat", "palm kernel oil" or "palm and rapeseed oil" for its first word, or the "palm" in "vegetable oils (palm, rapeseed)". */
    private fun asOil(m: Match): Match? {
        val rest = (m.last + 1..itemAround(m.first, m.last).last).toList()
        val next = rest.dropWhile { tokens[it].norm in PARTS_OF_FRUIT }
        val shared = if (next.firstOrNull()?.let { tokens[it].norm } in setOf("and", "or")) next.drop(1).take(3) else next.take(1)
        val oil = shared.firstOrNull { tokens[it].isMadeOfOil } ?: rest.firstOrNull()?.takeIf { tokens[it].norm in PARTS_OF_OIL } ?: return m.takeIf(::isInOils)
        return if (isDenied(m.first, oil)) null else Match(m.first, oil, m.kind, m.misreadAs, m.precision)
    }

    /** "Palm" on its own, which in a list is the oil unless sugar or another food made from the tree follows. */
    private fun asPalm(m: Match): Match? = Match(m.first, m.last, TermKind.AMBIGUOUS, m.misreadAs, m.precision).takeIf {
        tokens[m.last].norm == "palm" && tokens.getOrNull(m.first - 2)?.singulars?.contains("heart") != true &&
            (m.last + 1..itemAround(m.first, m.last).last).none { i -> tokens[i].isMadeOfOil || tokens[i].singulars.any { it in FOODS_FROM_PALM } }
    }

    private fun isInOils(m: Match): Boolean = headingOf(m).map { tokens[it] }.lastOrNull { it.isWord && it.norm !in PROPORTIONS }?.isMadeOfOil == true

    /** The words before the colon or the bracket that [m] comes after. */
    private fun headingOf(m: Match): IntRange {
        val item = itemAround(m.first, m.last).first
        val heading = if (tokens[item].gap.trim() == ":") item - 1 else (m.first - 1 downTo 0).firstOrNull { tokens[it].depth < tokens[m.first].depth } ?: return IntRange.EMPTY
        return itemAround(heading, heading)
    }

    /** [precision] counts the letters the term spells out, so that "wheatgrass" is preferred to anything with "wheat" in it. */
    private class Match(val first: Int, val last: Int, val kind: TermKind, val misreadAs: String?, val precision: Int)

    private fun matches(lexicon: Lexicon): List<Match> = found.getOrPut(lexicon) {
        val all = ArrayList<Match>()
        for (first in tokens.indices) for (term in lexicon.startingWith(tokens[first], english)) {
            if (first + term.words.size <= tokens.size) matchAt(first, term)?.let(all::add)
        }
        all.filter { m ->
            all.none { o ->
                o.first <= m.first && o.last >= m.last &&
                    (o.last - o.first > m.last - m.first || m.kind != TermKind.LOOK_ALIKE && (o.kind == TermKind.LOOK_ALIKE || o.precision > m.precision))
            }
        }
    }

    private fun matchAt(first: Int, term: Term): Match? {
        var misread: String? = null
        var precision = 0
        if (term.endsItem && tokens.getOrNull(first + term.words.size)?.let { it.isWord && !it.startsItem } == true) return null
        for ((k, word) in term.words.withIndex()) {
            val t = tokens[first + k]
            if (k > 0 && t.startsItem) return null
            if (word.matches(t)) {
                precision += word.precision(t)
                continue
            }
            if (!word.matchesMisread(t)) return null
            misread = t.misreadOf.first { it in word.stems }
        }
        return Match(first, first + term.words.lastIndex, term.kind, misread, precision)
    }

    private fun verdict(m: Match, lexicon: Lexicon): Verdict = when {
        m.misreadAs != null || warnedBy[m.first] != null || isImitation(m) || isFlavour(m, lexicon) -> Verdict.MAY_CONTAIN
        m.kind == TermKind.NAMES || m.kind == TermKind.NAMED_RECIPE && !hasOwnList(m) -> Verdict.CONFLICT
        else -> Verdict.MAY_CONTAIN
    }

    /** "prawn cocktail flavour", "roast chicken seasoning". Mustard, celery and malt flavourings really are made from the food they name. */
    private fun isFlavour(m: Match, lexicon: Lexicon): Boolean {
        if (!lexicon.isAnimal && lexicon !== Lexicons.treeNuts && lexicon !== Lexicons.peanuts) return false
        val item = itemAround(m.first, m.last)
        if ((item.first until m.first).any { tokens[it].norm == "natural" }) return false
        val next = (m.last + 1..minOf(item.last, m.last + 4)).map { tokens[it].norm }
        return next.takeWhile { it !in NOT_IN_A_FLAVOUR }.any { it in FLAVOURS }
    }

    /** True for a name that belongs to a plant version of the food, or to a mushroom, whatever the words between them. */
    private fun isSomethingElse(m: Match, lexicon: Lexicon): Boolean {
        if (lexicon === Lexicons.treeNuts || lexicon === Lexicons.molluscs) return isMushroom(m)
        if (warnedBy[m.first] != null && m.first == m.last && tokens[m.first].singulars.any { it in WARNED_OF }) return false
        // "VEGAN MAY CONTAIN MILK": a mark that ran into the warning says nothing about the food after it.
        val warned = warnedBy[m.first]?.last?.takeIf { it < m.first } ?: -1
        val before = (maxOf(itemAround(m.first, m.last).first, warned + 1) until m.first).map { tokens[it].norm }.takeLast(5).takeLastWhile { it !in NOT_IN_A_FLAVOUR }
        fun says(first: String, second: String) = before.zipWithNext().any { it.first == first && it.second == second }
        return when {
            lexicon === Lexicons.gluten -> m.kind != TermKind.NAMES && m.kind != TermKind.AMBIGUOUS && (says("gluten", "free") || says("wheat", "free"))
            !lexicon.isAnimal || lexicon === Lexicons.milk && m.kind == TermKind.AMBIGUOUS -> false
            "vegan" in before || says("plant", "based") || says("alternative", "to") || says("substitute", "for") -> true
            lexicon === Lexicons.milk -> says("dairy", "free") || says("non", "dairy")
            lexicon === Lexicons.eggs -> false
            else -> before.any { it in setOf("vegetarian", "veggie", "meatless", "meatfree") } || says("meat", "free")
        }
    }

    /** "chestnut and oyster mushrooms", "mushrooms (white, chestnut)", but not "chestnut and mushroom stuffing". */
    private fun isMushroom(m: Match): Boolean {
        if (tokens[m.first].singulars.none { it in MUSHROOMS }) return false
        val next = (m.last + 1..itemAround(m.first, m.last).last).map { tokens[it] }.dropWhile { it.norm == "and" || it.norm == "or" || it.singulars.any { w -> w in MUSHROOMS } }
        val isPlainMix = tokens.getOrNull(m.last + 1)?.norm in setOf("and", "or") && tokens.getOrNull(m.last + 2)?.singulars?.contains("mushroom") == true
        if (!isPlainMix && next.firstOrNull()?.singulars?.contains("mushroom") == true) return true
        val outside = (m.first - 1 downTo 0).firstOrNull { tokens[it].depth < tokens[m.first].depth } ?: return false
        return itemAround(outside, outside).any { "mushroom" in tokens[it].singulars }
    }

    private fun isImitation(m: Match): Boolean {
        val item = itemAround(m.first, m.last)
        val before = (item.first until m.first).map { tokens[it].norm }
        val after = (m.last + 1..item.last).map { tokens[it].norm }
        return "imitation" in before || ("artificial" in before || "artificially" in before) && after.any { it.startsWith("flavo") }
    }

    private fun isSettled(m: Match, lexicon: Lexicon): Boolean = when (m.kind) {
        // Added to wheat flour by law in the UK, so a bracket of these is not the list of what a flour was milled from.
        TermKind.RECIPE -> hasOwnList(m) && !(tokens[m.last].norm == "flour" && detailsOf(m).any { tokens[it].norm in FLOUR_VITAMINS })
        TermKind.NAMED_RECIPE -> hasOwnList(m) && detailsOf(m).any { tokens[it].norm in lexicon.statedSources }
        TermKind.SOURCE_UNSTATED -> (itemAround(m.first, m.last) + detailsOf(m) + besideEmulsifier(m)).any { tokens[it].norm in lexicon.statedSources }
        // A flavouring has to name the allergens in it, but not the meat.
        TermKind.NAMES -> isFlavour(m, lexicon) && hasOwnList(m) && (lexicon !== Lexicons.meat || detailsOf(m).none { "flavouring" in tokens[it].singulars || "flavoring" in tokens[it].singulars })
        else -> false
    }

    /** The words that say what "E471" is made from in "vegetable emulsifiers (E471)", "emulsifier of vegetable origin (E471)" and "E471 - vegetable". */
    private fun besideEmulsifier(m: Match): List<Int> {
        val heading = headingOf(m)
        val emulsifier = heading.firstOrNull { "emulsifier" in tokens[it].singulars }
        val next = itemAround(m.first, m.last).last + 1
        val isRemark = tokens.getOrNull(next)?.gap?.trim() in DASHES && itemAround(next, next).count() == 1
        return (if (emulsifier != null) heading.filter { it >= emulsifier - 1 } else emptyList()) + if (isRemark) listOf(next) else emptyList()
    }

    private fun detailsOf(m: Match): List<Int> = bracketAfter(itemAround(m.first, m.last).last)
    private fun hasOwnList(m: Match): Boolean = detailsOf(m).count { tokens[it].startsItem } >= 3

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
                isPromiseDenied(i) -> Unit
                norm == "non" -> if (tokens.getOrNull(i + 1)?.startsItem == false && claimable[i + 1]) out[i + 1] = true
                isListNegation(i) -> negateList(i + 1, out)
                norm in NO_WORDS -> {
                    val opensSentence = i == 0 || tokens[i].sentence != tokens[i - 1].sentence
                    if (opensSentence) negateList(i + 1, out) else negateRun(skipFillers(i + 1), out)
                }
                norm in FREE && !tokens[i].startsItem && !isNotFree(i) -> negateBefore(i, out)
            }
        }
    }

    /** "We cannot guarantee that this is free from nuts" is the opposite of a claim. */
    private fun isPromiseDenied(i: Int): Boolean = (i - 1 downTo maxOf(0, i - 12)).takeWhile { tokens[it].sentence == tokens[i].sentence }
        .any { tokens[it].norm in GUARANTEES && (1..3).any { d -> tokens.getOrNull(it - d)?.norm in DENIALS } }

    /** "This is not a nut free product" and "not made in a nut free factory" are warnings. */
    private fun isNotFree(free: Int): Boolean {
        var i = free - 1
        while (i >= 0 && tokens[i].sentence == tokens[free].sentence && !tokens[i + 1].startsItem && (claimable[i] || tokens[i].norm in LIST_WORDS || tokens[i].norm in BEFORE_FREE)) i--
        return i >= 0 && !tokens[i + 1].startsItem && (tokens[i].norm == "not" || tokens[i].norm == "cannot")
    }

    /** True when the words [first]..[last] are what a claim such as "no palm oil" or "palm oil free" is about. */
    private fun isDenied(first: Int, last: Int): Boolean {
        val free = tokens.getOrNull(last + 1)
        if (free != null && free.norm in FREE && !free.startsItem) {
            return !isPromiseDenied(last + 1) && tokens.getOrNull(last + 2)?.takeIf { !it.startsItem }?.norm !in NOT_A_CLAIM
        }
        var i = first - 1
        while (i >= 0 && tokens[i].norm in FILLERS && !tokens[i + 1].startsItem) i--
        return i >= 0 && !isPromiseDenied(i) && (isListNegation(i) || tokens[i].norm in NO_WORDS && !tokens[i + 1].startsItem)
    }

    /** "For allergens, including cereals containing gluten, see ingredients in bold" says where to look, not what is inside. */
    private fun markPointers(out: BooleanArray) {
        for (i in tokens.indices) {
            if (tokens[i].norm != "gluten" && "gluten" !in tokens[i].misreadOf) continue
            val lead = (i - 1 downTo maxOf(0, i - 3)).firstOrNull { reads(it, POINTER_STARTS) } ?: continue
            if ((lead + 1 until i).none { reads(it, CEREALS) } || (maxOf(0, lead - 3) until lead).any { reads(it, CONTAIN_WORDS) }) continue
            val around = maxOf(0, i - 12)..minOf(tokens.lastIndex, i + 12)
            if (around.any { reads(it, EMPHASIS) } || around.any { reads(it, SEE) } && around.any { reads(it, INGREDIENTS) }) {
                out[i] = true
                for (k in lead..i) aside[k] = true
            }
        }
    }

    /** True when word [i] is one of [words], give or take a letter on a photo. */
    private fun reads(i: Int, words: Set<String>): Boolean {
        val norm = tokens[i].norm
        return norm in words || photo && !Misreadings.isKnown(norm) && words.any { it.length >= 7 && Misreadings.withinOneEdit(it, Misreadings.shape(norm)) }
    }

    /** True at the last word of "contains no", "does not contain", "free from" and the like. */
    private fun isListNegation(i: Int): Boolean {
        val before = tokens.getOrNull(i - 1)?.norm ?: return false
        return when (tokens[i].norm) {
            "no" -> before in CONTAIN_WORDS
            "contain", "containing", "contains", "contiene", "enthalten" -> before in setOf("not", "no", "non", "never")
            "with" -> before in MAKING && (2..3).any { tokens.getOrNull(i - it)?.norm == "not" }
            "from", "of" -> before == "free"
            "de" -> before in setOf("libre", "exempt", "pas", "isento", "exento", "livre")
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
        while (i < tokens.size && !tokens[i].startsItem && claimable[i]) out[i++] = true
    }

    /**
     * "Contains no milk, eggs, nuts or artificial colours." covers the whole list, but only when nothing except allergens and then other
     * claims follows until the sentence ends. Otherwise the text may have gone back to listing ingredients, so only the first food is covered.
     */
    private fun negateList(from: Int, out: BooleanArray) {
        val sentence = tokens[from - 1].sentence
        fun runFrom(start: Int, belongs: (Int) -> Boolean): Int {
            var end = start
            while (end < tokens.size && tokens[end].sentence == sentence && belongs(end)) end++
            return end
        }
        val foodsEnd = runFrom(from) { claimable[it] || tokens[it].norm in LIST_WORDS }
        val end = runFrom(foodsEnd) { tokens[it].norm in CLAIMED || tokens[it].norm in LIST_WORDS }
        if (end == tokens.size || tokens[end].sentence != sentence || tokens[end].norm in CLAUSE_STARTS) {
            for (i in from - 1 until end) {
                aside[i] = true
                if (claimable[i]) out[i] = true
            }
        } else {
            negateRun(skipFillers(from), out)
        }
    }

    /**
     * "nut free" covers "nut"; "peanut and nut free" on its own covers both. In "may contain nuts gluten free" a mark follows the warning without a
     * full stop, so of two foods with nothing between them only the second is covered.
     */
    private fun negateBefore(free: Int, out: BooleanArray) {
        val next = tokens.getOrNull(free + 1)?.takeIf { !it.startsItem }?.norm
        if (next in NOT_A_CLAIM) return
        // "MILK WHEAT GLUTEN FREE FREE FREE" was three marks side by side.
        var first = free
        for (k in (free..tokens.lastIndex).takeWhile { tokens[it].norm in FREE }) if (first > 0 && !tokens[first].startsItem && claimable[first - 1]) first = nameEndingAt(first - 1)
        for (k in first..<free) out[k] = true
        if (next != null) return
        val item = itemAround(free, free).first
        val foods = (item until free).filter { claimable[it] }
        val areJoined = foods.all { it == item || !claimable[it - 1] || nameEndingAt(it) < it }
        if (areJoined && (item until free).all { claimable[it] || tokens[it].norm in LIST_WORDS }) for (k in foods) out[k] = true
    }

    /** The first word of the food whose last word is [last]. */
    private fun nameEndingAt(last: Int): Int {
        if (last > 0 && !tokens[last].startsItem && tokens[last].norm in GLUTEN_NAMES && tokens[last - 1].norm in GLUTEN_NAMES) return last - 1
        return Lexicons.all.flatMap { matches(it) }.filter { it.kind != TermKind.LOOK_ALIKE && it.last == last }.minOfOrNull { it.first } ?: last
    }

    // Statements

    private fun markWarnings() {
        for (i in tokens.indices) {
            val phrase = warningEndingAt(i) ?: continue
            for (k in phrase) aside[k] = true
            if (tokens[i].norm in LOOKING_BACK) {
                val item = itemAround(i, i).first
                for (k in item until phrase.first) {
                    if (warnedBy[k] == null) warnedBy[k] = phrase
                    aside[k] = true
                    // "Free from gluten and wheat, milk may be present."
                    if (tokens[i].norm == "present") negated[k] = false
                }
                continue
            }
            var k = i + 1
            while (k < tokens.size && tokens[k].sentence == tokens[i].sentence && tokens[k].depth >= tokens[i].depth && !startsStatement(k) && !followsSufferers(k)) {
                if (warnedBy[k] == null) warnedBy[k] = phrase
                aside[k] = true
                k++
            }
        }
    }

    /** True for the first word after "not suitable for nut allergy sufferers" when no full stop was read. */
    private fun followsSufferers(i: Int): Boolean =
        tokens[i - 1].norm in ALLERGIES && !tokens[i].startsItem && tokens[i].norm !in ALLERGIES && tokens[i].norm !in STILL_WARNING

    /** The warning phrase whose last word is [i], such as "may contain" or "made in a facility". */
    private fun warningEndingAt(i: Int): IntRange? {
        fun word(k: Int) = tokens.getOrNull(k)?.takeIf { it.sentence == tokens[i].sentence }?.norm
        fun after(vararg words: String): IntRange? {
            for (k in i - 1 downTo maxOf(0, i - 3)) if (word(k) in words) return k..i
            return null
        }
        fun sentenceHas(words: Set<String>, from: Int = 0) = tokens.indices.any { it >= from && word(it) in words }
        return when (tokens[i].norm) {
            "contain", "include" -> after("may", "can", "could", "might")
            "present" -> after("may", "can", "could", "might") ?: if (word(i - 1) in ARE && after("where") != null) i - 1..i else null
            "handled" -> if (word(i - 1) in ARE) i - 1..i else null
            "used" -> if (word(i + 1) == "elsewhere" || word(i - 1) in ARE && sentenceHas(FACILITIES + LOOSE_FACILITIES, i)) i..i else null
            "contenir" -> after("peut", "peuvent")
            "contener", "tener" -> after("puede", "pueden")
            "contenere" -> after("puo", "possono")
            "conter" -> after("pode", "podem")
            "traces", "trazas", "tracce", "spuren", "vestigios", "contaminated" -> i..i
            "trace" -> if (word(i + 1) in setOf("of", "amounts")) i..i else null
            "kann", "konnen" -> if (sentenceHas(setOf("enthalten"), i + 1)) i..i else null
            "suitable" -> if (word(i + 1) == "for") null else after("not")
            "for" -> when (word(i - 1)) {
                "suitable", "recommended" -> (2..4).firstOrNull { word(i - it) == "not" }?.let { i - it..i }
                "unsuitable" -> i - 1..i
                "not" -> if (sentenceHas(ALLERGIES, i)) i - 1..i else null
                else -> null
            }
            "to", "aux", "au", "a", "al" -> if (word(i - 1)?.startsWith("allerg") == true) i - 1..i else null
            "guarantee", "guaranteed" -> after("cannot", "not", "t", "unable")
            in FREE -> if (isNotFree(i)) i..i else null
            "contact", "contamination" -> after("cross")
            in FACILITIES -> facilityPhrase(i, ::word)
            in LOOSE_FACILITIES -> if ((1..3).any { word(i - it) in setOf("in", "at", "same", "shared") }) facilityPhrase(i, ::word) else null
            "line", "lines" -> if ((1..3).any { word(i - it) in setOf("production", "processing", "packing", "packaging", "same", "shared", "on") }) facilityPhrase(i, ::word) else null
            in HANDLING -> after("also") ?: after("we", "our").takeIf { sentenceHas(FACILITIES + LOOSE_FACILITIES) }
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
        "ingredients", "allergens", "ingredientes", "ingredienti", "zutaten" -> tokens.getOrNull(i + 1)?.gap?.trimStart()?.startsWith(":") == true ||
            tokens[i].norm == "ingredients" && tokens[i].startsItem && tokens.getOrNull(i + 1)?.norm !in ABOUT_INGREDIENTS
        // "May contain nuts, (23%) filling …": only a list gives percentages.
        else -> !tokens[i].isWord && tokens.getOrNull(i + 1)?.gap?.trimStart()?.startsWith("%") == true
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

    /** Marks "contains live cultures: Lactobacillus bulgaricus, …" up to the end of the sentence. */
    private fun cultures(): BooleanArray {
        val marks = BooleanArray(tokens.size)
        for (i in tokens.indices) {
            if (tokens[i].norm !in CONTAIN_WORDS) continue
            val sentence = (i until tokens.size).takeWhile { tokens[it].sentence == tokens[i].sentence }
            if (sentence.take(5).any { "culture" in tokens[it].singulars }) for (k in sentence) marks[k] = true
        }
        return marks
    }

    private fun isPrintedDate(i: Int): Boolean = tokens[i].norm == "date" && tokens.getOrNull(i - 1)?.norm in setOf("before", "by", "end")

    private fun isEnglish(words: List<Token>, hint: String?): Boolean {
        val letters = text.filter { it.isLetter() }
        if (letters.count { !isLatin(it) } * 10 > letters.length) return false
        val telling = words.filter { it.isWord && it.norm.length > 1 && it.norm !in Vocabulary.neutral && it.norm !in Vocabulary.packaging && !E_NUMBER.matches(it.norm) }
        if (telling.isEmpty()) return false
        val share = telling.count { Vocabulary.isEnglish(it.norm) }.toDouble() / telling.size
        return share >= if (hint.equals("en", ignoreCase = true)) 0.5 else 0.6
    }

    /** What is wrong when a word cannot be read at all, or an ingredient is marked as an allergen and it is not clear which. */
    private fun unreadable(raw: String): String? {
        if (GARBLED.containsMatchIn(text) || LETTERS.findAll(text).any { it.value.length > 2 && it.value.none(::isLatin) }) return GARBLED_WORD
        val marked = MARKED.findAll(unescaped(raw)).map { it.groupValues[1] }.firstOrNull { mark ->
            tokenize(mark).any { it.norm.length > 2 && !Misreadings.isKnown(it.norm) } && IngredientsText(mark, languageHint, photo).find(Lexicons.allergens) == null
        }
        return marked?.let { "A marked allergen could not be read: $it" }
    }

    /** Marks the nutrition table that is often printed, and copied, right after the list. */
    private fun nutritionTable(): BooleanArray {
        val table = BooleanArray(tokens.size)
        fun names(i: Int, words: Set<String>) = tokens[i].norm in words || UNIT_ENDING.containsMatchIn(tokens[i].norm)
        var i = 0
        while (i < tokens.size) {
            var last = i
            if (names(i, Vocabulary.nutritionHeadings)) {
                var k = i + 1
                while (k < tokens.size && k <= last + 8 && tokens[k].norm != "ingredients") {
                    if (names(k, Vocabulary.nutritionSummary)) last = k
                    k++
                }
                while (last + 1 < tokens.size && AMOUNT.matches(tokens[last + 1].norm)) last++
                if ((i..last).mapNotNull { n -> tokens[n].norm.takeIf { it in Vocabulary.nutritionSummary } }.distinct().size >= 4) for (n in i..last) table[n] = true
            }
            i = last + 1
        }
        return table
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
        const val RUN_ON = "The ingredients are not listed one by one"
        const val GARBLED_WORD = "Some of the words could not be read"

        /** True for "suitable for vegetarians" and "suitable for coeliacs and vegans". */
        fun saysVegetarian(tokens: List<Token>): Boolean = tokens.indices.any { i ->
            tokens[i].norm == "suitable" && tokens.getOrNull(i + 1)?.norm == "for" && (1..3).none { tokens.getOrNull(i - it)?.norm in DENIALS } &&
                tokens.drop(i + 2).takeWhile { t -> t.singulars.any { it in DINERS } }.any { t -> t.singulars.any { it == "vegetarian" || it == "vegan" } }
        }

        private const val OPEN = "([{（"
        private const val CLOSE = ")]}）"
        private val OPEN_STRINGS = setOf("(", "[", "{", "（")
        private val BLANK_LINE = Regex("\\n\\s*\\n")
        private val SENTENCE_END = Regex("(?<!\\.)[.!][)\\]\"'”’*]*$")
        private val NOISE = Regex("[*†‡^\"]|\\(?<?\\s*\\d+(?:[.,]\\d+)?\\s*%\\)?")
        private val SPACES = Regex("\\s+")
        private val E_NUMBER = Regex("e\\d{3,4}[a-z]?")

        private val LETTERS = Regex("[\\p{L}\\p{M}]+")
        private val GARBLED = Regex("\\p{L}[?\uFFFD]+\\p{L}|\uFFFD\\p{L}|\\p{L}\uFFFD")
        private val MARKED = Regex("_(\\p{L}[\\p{L}\\p{M}' -]*\\p{L})_")
        private val AMOUNT = Regex("[\\d.,]+(g|mg|kj|kcal)?|g|mg")
        private val UNIT_ENDING = Regex("\\d(kj|kcal)$")

        private val NO_WORDS = setOf("no", "without", "sans", "sin", "ohne", "senza", "zero", "kein", "keine", "keinen", "sem", "bez", "utan", "uten", "uden", "zonder")
        private val FREE = setOf("free", "frei", "vrij", "fri")
        private val GUARANTEES = setOf("guarantee", "guaranteed", "guarantees")
        private val DENIALS = setOf("cannot", "not", "t", "no", "never", "unable")
        private val DINERS = setOf("vegetarian", "vegan", "coeliac", "and", "or", "a", "both", "all")
        private val MAKING = setOf("made", "manufactured", "produced", "prepared", "processed")

        private val NUTRIENTS = Vocabulary.nutritionSummary + "omega"

        /** What free-from lists go on to after the allergens. */
        private val CLAIMED = setOf(
            "artificial", "colour", "colours", "color", "colors", "colouring", "colourings", "flavour", "flavours", "flavor", "flavors", "flavouring", "flavourings", "preservative", "preservatives",
            "additive", "additives", "sweetener", "sweeteners", "enhancer", "enhancers", "gm", "gmo", "gmos", "msg", "genetically", "modified", "hydrogenated", "fat", "fats", "trans",
        )
        private val SHORT_NAMES = setOf(
            "egg", "milk", "whey", "ghee", "curd", "brie", "feta", "nut", "soy", "soya", "tofu", "miso", "rye", "malt", "fish", "cod", "tuna", "hake", "bass", "crab", "clam", "beef", "pork", "ham", "lamb", "meat", "duck", "lard",
        )
        private val FLOUR_VITAMINS = setOf("thiamin", "thiamine", "niacin", "nicotinic", "nicotinamide")
        private val SEE = setOf("see")
        private val INGREDIENTS = setOf("ingredients")
        private val POINTER_STARTS = setOf("including", "include", "includes", "incl", "inc", "for")
        private val CEREALS = setOf("cereal", "cereals", "containing")
        private val CEREAL = setOf("cereal", "cereals")
        private val CONTAINING = setOf("containing")
        private val EMPHASIS = setOf("bold", "capital", "capitals", "caps", "uppercase", "underlined", "highlighted", "emphasised", "italics")
        private val FLAVOURS = setOf("flavour", "flavor", "flavoured", "flavored", "flavouring", "flavoring", "seasoning", "style", "type", "taste")
        private val NOT_IN_A_FLAVOUR = setOf("with", "contains", "containing", "from", "in", "natural", "powder", "protein", "suitable", "not")
        private val MUSHROOMS = setOf("chestnut", "oyster", "abalone", "shiitake", "shitake", "button", "portobello", "portobellini", "porcini", "enoki", "shimeji", "white", "closed", "cup")
        private val NUTS = setOf("tree", "brazil", "brasil", "pine", "cashew", "hazel", "pecan", "pistachio", "macadamia", "queensland", "almond", "walnut", "chestnut")
        private val PARTS_OF_FRUIT = setOf("kernel", "fruit", "seed")
        private val FOODS_FROM_PALM = setOf("sugar", "syrup", "nectar", "jaggery", "candy", "heart", "vinegar", "wine", "extract")
        private val PARTS_OF_OIL = setOf("olein", "stearin")
        private val PROPORTIONS = setOf("in", "varying", "variable", "proportion", "proportions")
        private val FILLERS = setOf("added", "any", "of", "de", "d", "di", "trace", "traces", "detectable", "known", "intentionally", "tree", "the", "other")
        private val LIST_WORDS = setOf("and", "or", "nor", "any", "added", "other", "tree", "of", "the", "product", "products", "ingredients", "ingredient", "derivatives", "protein", "proteins", "et", "y", "e", "und", "oder", "ou", "o")
        private val BEFORE_FREE = setOf("a", "an", "in", "made", "produced", "manufactured", "prepared", "packed", "be", "suitable", "for")
        private val GLUTEN_NAMES = setOf("gluten", "wheat")
        private val PLANT_MARKS = setOf("vegan", "plant", "based")

        /** The names that a warning uses for foods from animals. */
        private val WARNED_OF = setOf("milk", "dairy", "egg", "fish", "crustacean", "mollusc")
        private val MADE_INTO_CRISPS = setOf("potato", "maize", "corn", "cornflour")
        private val DASHES = setOf("-", "–", "—")
        private val CLAUSE_STARTS = setOf("but", "may", "made", "manufactured", "produced", "packed", "packaged", "processed", "however", "contains", "ingredients")
        private val NOT_A_CLAIM = setOf("from", "of", "range", "run", "running", "flowing")
        private val CONTAIN_WORDS = setOf("contain", "contains", "containing")
        private val STATEMENT_WORDS = setOf("contains", "contain", "allergens", "allergen", "allergy", "advice", "information", "ingredients", "ingredient")
        private val ALLERGEN_WORDS = setOf("allergy", "allergen", "allergens")
        private val ADVICE = setOf("advice", "information", "info", "warning")
        private val STATEMENT_STARTS = setOf("contains", "contain", "allergens", "allergen", "enthalt", "contient", "contiene")
        private val NOT_A_STATEMENT = setOf("that", "which", "also", "may", "not", "facility", "equipment", "factory")
        private val ABOUT_INGREDIENTS = setOf("in", "that", "which", "containing", "from", "with", "shown", "listed", "marked", "highlighted", "above", "below", "and", "or")
        private val FACILITIES = setOf("facility", "facilities", "equipment", "premises", "factory", "factories")
        private val LOOSE_FACILITIES = setOf("plant", "bakery", "kitchen", "site", "environment", "area", "machinery", "location", "locations", "unit", "workshop", "chocolaterie")
        private val HANDLING = setOf("handle", "handles", "handling", "process", "processes", "use", "uses", "using", "pack", "packs", "produces")
        private val ARE = setOf("are", "is", "be")
        private val ALLERGIES = setOf("allergy", "allergies", "allergic", "intolerance", "intolerant", "sufferers")

        private val STILL_WARNING = setOf("to", "or", "and", "due", "because", "as", "with", "should", "must", "please")

        /** Warnings that come after the food: "nuts may be present", "not nut free". */
        private val LOOKING_BACK = setOf("present", "handled", "used") + FREE
        private val PROCESSING = setOf("made", "manufactured", "produced", "processed", "packed", "packaged", "prepared", "baked", "roasted", "handled", "shared", "same", "in", "on", "at")
        private val UNFINISHED = setOf("and", "or", "with", "of", "from", "contains", "contain", "containing", "the", "in", "less", "than")
        private val LEADING = setOf("and", "or", "with", "of", "the", "less", "than", "following", "from", "in", "a")
        private val ADDITIVE_CLASSES = setOf("preservative", "emulsifier", "colour", "color")
        private val ADDITIVE_NUMBER = Regex("\\d{3}[a-f]?")
        private val QUANTITY = Regex("^\\s*(%|mg|g|ml|iu|ppm)")

        private val STUCK_NUMBER = Regex("\\d+(\\p{L}{3,})|(\\p{L}{3,})\\d+")

        /** "12egg" and "cream25%" lost a space, and "eggs1" its raised footnote number. */
        private fun withoutStuckNumber(t: Token): Token {
            val word = STUCK_NUMBER.matchEntire(t.norm)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() } ?: return t
            return if (Misreadings.isKnown(word)) Token(word, t.start, t.end, t.gap, t.startsItem, t.depth, t.sentence) else t
        }

        /** Some countries print "preservative (220)" without the E. */
        private fun numberedAdditives(tokens: List<Token>): List<Token> = tokens.mapIndexed { i, t ->
            val isAdditive = ADDITIVE_NUMBER.matches(t.norm) &&
                (1..6).any { d -> tokens.getOrNull(i - d)?.takeIf { it.sentence == t.sentence }?.let { p -> p.singulars.any { it in ADDITIVE_CLASSES } } == true } &&
                tokens.getOrNull(i + 1)?.let { QUANTITY.containsMatchIn(it.gap + it.norm) } != true
            if (isAdditive) Token("e${t.norm}", t.start, t.end, t.gap, t.startsItem, t.depth, t.sentence) else t
        }
    }
}
