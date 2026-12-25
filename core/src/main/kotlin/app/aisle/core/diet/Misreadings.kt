package app.aisle.core.diet

/** Repairs and guesses for words a camera got slightly wrong. */
internal object Misreadings {
    private val longNames: List<Pair<String, String>> =
        Lexicons.all.flatMap { l -> l.nameWords.filter { it.length >= 5 } + l.phraseWords.filter { it.length >= 6 } }.distinct().map { it to shape(it) }
    private val namesByLength: Map<Int, List<String>> = longNames.map { it.first }.filter { it.length >= LONG }.groupBy { it.length }
    private val namesByRoundShape: Map<String, List<String>> = Lexicons.all.flatMap { it.nameWords }.distinct().filter { it.length >= 3 }.groupBy(::roundShape)
    private val lexiconWords: Set<String> = Lexicons.all.flatMap { it.vocabulary }.toSet()
    private val knownByShape: Map<String, String> =
        (Vocabulary.english + Vocabulary.neutral + lexiconWords).filter { it.length >= 3 }.associateBy(::shape)

    /** In texts people typed: makers and foods one letter away from an allergen, and common slips in "regulator", "serving" and "coconut". */
    private val harmless = setOf(
        "bailey", "binder", "carley", "carlin", "carlsberg", "conut", "foxtail", "kinder", "lacto", "mallet", "muller", "oignon", "pantry", "pedano", "pigeon", "proline", "regator", "sering", "sheese", "sulphide",
    )

    fun isKnown(word: String): Boolean = Vocabulary.isKnown(word) || singulars(word).any { it in lexiconWords }

    fun correct(t: Token): Token {
        if (!t.isWord || t.norm.length < 3 || isKnown(t.norm)) return t
        val sameShape = t.singulars.firstNotNullOfOrNull { knownByShape[shape(it)] }
        val fixed = Token(sameShape ?: t.norm, t.start, t.end, t.gap, t.startsItem, t.depth, t.sentence)
        if (sameShape == null) {
            val forms = t.singulars.map { it to shape(it) }
            val shape = shape(t.norm)
            val mayBeStaple = STAPLES.any { it.length == shape.length && it.take(2) == shape.take(2) && withinOneEdit(it, shape) }
            fixed.misreadOf = longNames.filter { (name, nameShape) ->
                !(mayBeStaple && name.length != t.norm.length) && forms.any { withinOneEdit(it.first, name) || withinOneEdit(it.second, nameShape) }
            }.map { it.first }.toSet() + t.singulars.flatMap { namesByRoundShape[roundShape(it)].orEmpty() }
        }
        return fixed
    }

    /** For texts people typed or corrected, where only a long name is unlikely to be a word of its own. */
    fun guess(t: Token) {
        if (!t.isWord || t.norm.length < LONG - 1 || isKnown(t.norm) || t.singulars.any { it in harmless }) return
        t.misreadOf = t.singulars.flatMap { form -> (form.length - 1..form.length + 1).flatMap { namesByLength[it].orEmpty() }.filter { withinOneEdit(it, form) } }.toSet()
    }

    /** Equal for words whose letters look alike to a camera: "rnilk", "m1lk" and "milk". */
    fun shape(word: String): String = word.replace("rn", "m").replace("vv", "w").map {
        when (it) {
            '0' -> 'o'
            '1', 'l' -> 'i'
            '5' -> 's'
            '8' -> 'b'
            'q' -> 'g'
            else -> it
        }
    }.joinToString("")

    /** Also mixes up "c" and "f" with "e", "b" with "h" and "6" with "G". A weaker clue, but the only one that short words such as "egg" and "whey" allow. */
    private fun roundShape(word: String): String = shape(word).map {
        when (it) {
            'c', 'f', '3' -> 'e'
            'b' -> 'h'
            '6', '9' -> 'g'
            '4' -> 'a'
            else -> it
        }
    }.joinToString("")

    /** True when [word], too short to say what it was, may have been one of the short [names]. */
    fun mayBeOneOf(names: Set<String>, word: String): Boolean =
        word.length in 2..5 && word.all { it.isLetter() } && !isKnown(word) && names.any { withinOneEdit(it, shape(word)) || withinOneEdit(it, word) }

    /** On nearly every list, so "sall" is "salt" and not a "snail" with a letter missing. */
    private val STAPLES = setOf("salt", "sugar", "water", "starch", "alkali", "spices").map(::shape)

    /** One letter wrong, missing or too many, or two neighbours in the wrong order. */
    fun withinOneEdit(a: String, b: String): Boolean {
        if (a == b) return true
        val (short, long) = if (a.length <= b.length) a to b else b to a
        if (long.length - short.length > 1) return false
        val same = short.commonPrefixWith(long).length
        if (short.length != long.length) return short.substring(same) == long.substring(same + 1)
        return short.substring(same + 1) == long.substring(same + 1) ||
            same + 1 < short.length && short[same] == long[same + 1] && short[same + 1] == long[same] && short.substring(same + 2) == long.substring(same + 2)
    }

    private const val LONG = 6
}
