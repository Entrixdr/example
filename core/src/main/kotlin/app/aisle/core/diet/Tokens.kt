package app.aisle.core.diet

import java.text.Normalizer

/** One word or number. [norm] is lower case without accents; [start] and [end] point into the text it came from. */
internal class Token(
    val norm: String,
    val start: Int,
    val end: Int,
    /** Everything between the previous token and this one. */
    val gap: String,
    /** True when a comma, bracket or similar separates this from the previous token, so no phrase spans the two. */
    val startsItem: Boolean,
    /** How many brackets are open at this token. */
    val depth: Int,
    val sentence: Int,
) {
    val isWord: Boolean = norm.any { it.isLetter() }
    val singulars: Set<String> = singulars(norm)

    /** Allergen words this could be with one misread character. Only filled for photos. */
    var misreadOf: Set<String> = emptySet()

    /** True for a word on a photo that is not known, whatever it may resemble. */
    var isUnreadable: Boolean = false
}

private val MARKS = Regex("\\p{M}+")
private val TOKEN = Regex("\\d+(?:[.,]\\d+)+|[\\p{L}\\p{M}\\p{N}]+")
private val ITEM_BREAK = Regex("[,;:()\\[\\]\\{\\}.•·|/=!?、。，；：（）]|\\s[-–—]+\\s|\\n\\s*\\n")
private val SENTENCE_BREAK = Regex("[.!?。](?=[\\s)\\]\"'”’*]|$)|\\n\\s*\\n")
private val AND = Regex("[&+]")
private val ENTITY = Regex("&(quot|amp|lt|gt|nbsp|#39);")

internal fun normalizeWord(word: String): String =
    MARKS.replace(Normalizer.normalize(word.lowercase(), Normalizer.Form.NFD), "")
        .replace("ß", "ss").replace("œ", "oe").replace("æ", "ae").replace("ø", "o")

/** Undoes HTML entities and markup that turn up in crowd-sourced text, and drops soft hyphens. */
internal fun cleanText(raw: String): String =
    ENTITY.replace(raw) {
        when (it.groupValues[1]) {
            "quot" -> "\""
            "amp" -> "&"
            "lt" -> "<"
            "gt" -> ">"
            "#39" -> "'"
            else -> " "
        }
    }.replace("\u00AD", "").replace('_', ' ').trim()

internal fun tokenize(text: String): List<Token> {
    val out = ArrayList<Token>()
    var depth = 0
    var sentence = 0
    var last = 0
    val matches = TOKEN.findAll(text).toList()
    var i = 0
    while (i < matches.size) {
        val m = matches[i]
        val gap = text.substring(last, m.range.first)
        for (c in gap) {
            if (c in "([{（") depth++
            if (c in ")]}）" && depth > 0) depth--
        }
        if (out.isNotEmpty() && SENTENCE_BREAK.containsMatchIn(gap)) sentence++
        var norm = normalizeWord(m.value)
        var end = m.range.last + 1

        // "confectioner's" is one word, "d'amande" is two.
        val next = matches.getOrNull(i + 1)
        if (next != null) {
            val between = text.substring(end, next.range.first)
            val nextNorm = normalizeWord(next.value)
            if (between in APOSTROPHES && nextNorm == "s") {
                norm += "s"
                end = next.range.last + 1
                i++
            } else if ((norm == "e" || norm == "ins") && between.length <= 1 && between.all { it in " -" } && E_DIGITS.matches(nextNorm)) {
                norm = "e$nextNorm"
                end = next.range.last + 1
                i++
            }
        }
        val startsItem = out.isEmpty() || ITEM_BREAK.containsMatchIn(gap)
        if (AND.containsMatchIn(gap)) {
            val at = last + AND.find(gap)!!.range.first
            out += Token("and", at, at + 1, text.substring(last, at), startsItem, depth, sentence)
            out += Token(norm, m.range.first, end, "", false, depth, sentence)
        } else {
            out += Token(norm, m.range.first, end, gap, startsItem, depth, sentence)
        }
        last = end
        i++
    }
    return out
}

private val APOSTROPHES = setOf("'", "’", "`", "´")
private val E_DIGITS = Regex("\\d{3,4}[a-z]?")

/** The forms a word may take in the singular, itself included. */
internal fun singulars(word: String): Set<String> = buildSet {
    add(word)
    if (word.length >= 4 && word.endsWith("s") && !word.endsWith("ss")) {
        add(word.dropLast(1))
        if (word.endsWith("es")) add(word.dropLast(2))
        if (word.endsWith("ies")) add(word.dropLast(3) + "y")
    }
}
