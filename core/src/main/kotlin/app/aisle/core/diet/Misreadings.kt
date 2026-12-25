package app.aisle.core.diet

/** Repairs and guesses for words a camera got slightly wrong. */
internal object Misreadings {
    private val longNames: List<Pair<String, String>> = Lexicons.all.flatMap { it.nameWords }.distinct().filter { it.length >= 5 }.map { it to shape(it) }
    private val namesByRoundShape: Map<String, List<String>> = Lexicons.all.flatMap { it.nameWords }.distinct().filter { it.length >= 3 }.groupBy(::roundShape)
    private val lexiconWords: Set<String> = Lexicons.all.flatMap { it.vocabulary }.toSet()
    private val knownByShape: Map<String, String> =
        (Vocabulary.english + Vocabulary.neutral + lexiconWords).filter { it.length >= 3 }.associateBy(::shape)

    fun isKnown(word: String): Boolean = Vocabulary.isKnown(word) || singulars(word).any { it in lexiconWords }

    fun correct(t: Token): Token {
        if (!t.isWord || t.norm.length < 3 || isKnown(t.norm)) return t
        val sameShape = t.singulars.firstNotNullOfOrNull { knownByShape[shape(it)] }
        val fixed = Token(sameShape ?: t.norm, t.start, t.end, t.gap, t.startsItem, t.depth, t.sentence)
        if (sameShape == null) {
            fixed.isUnreadable = true
            val forms = t.singulars.map { it to shape(it) }
            val shape = shape(t.norm)
            val mayBeStaple = STAPLES.any { it.length == shape.length && it.take(2) == shape.take(2) && withinOneEdit(it, shape) }
            fixed.misreadOf = longNames.filter { (name, nameShape) ->
                !(mayBeStaple && name.length != t.norm.length) && forms.any { withinOneEdit(it.first, name) || withinOneEdit(it.second, nameShape) }
            }.map { it.first }.toSet() + t.singulars.flatMap { namesByRoundShape[roundShape(it)].orEmpty() }
        }
        return fixed
    }

    /** Equal for words whose letters look alike to a camera: "rnilk", "m1lk" and "milk". */
    fun shape(word: String): String = word.replace("rn", "m").map {
        when (it) {
            '0' -> 'o'
            '1', 'l' -> 'i'
            '5' -> 's'
            '8' -> 'b'
            else -> it
        }
    }.joinToString("")

    /** Also mixes up "c" with "e" and "b" with "h". A weaker clue, but the only one that short words such as "egg" and "whey" allow. */
    private fun roundShape(word: String): String = shape(word).replace('c', 'e').replace('b', 'h')

    /** On nearly every list, so "sall" is "salt" and not a "snail" with a letter missing. */
    private val STAPLES = setOf("salt", "sugar", "water", "starch", "alkali", "spices").map(::shape)

    fun withinOneEdit(a: String, b: String): Boolean {
        if (a == b) return true
        val (short, long) = if (a.length <= b.length) a to b else b to a
        if (long.length - short.length > 1) return false
        val same = short.commonPrefixWith(long).length
        return if (short.length == long.length) short.substring(same + 1) == long.substring(same + 1)
        else short.substring(same) == long.substring(same + 1)
    }
}
