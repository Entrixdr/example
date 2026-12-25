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
}

private val MARKS = Regex("\\p{M}+")
private val TOKEN = Regex("\\d+(?:[.,]\\d+)+|[\\p{L}\\p{M}\\p{N}]+")
private val ITEM_BREAK = Regex("[,;:()\\[\\]\\{\\}.•·|/=!?、。，；：（）]|\\s[-–—]+\\s|\\n\\s*\\n")
private val SENTENCE_BREAK = Regex("[.!?。](?=[\\s)\\]\"'”’*]|$)|\\n\\s*\\n")
private val AND = Regex("[&+]")
private val ENTITY = Regex("&(quot|amp|lt|gt|nbsp|#39);")
private val SPAN = Regex("<span\\b[^<>]*>([^<>]*)</span>", RegexOption.IGNORE_CASE)

/** Only tags that exist, because "<milk>" and "<1%" are text. */
private val TAG = Regex("</?(?:span|b|strong|i|em|u|small|sub|sup|br|p|div|font|ul|li)\\b[^<>]*>", RegexOption.IGNORE_CASE)

internal fun normalizeWord(word: String): String =
    MARKS.replace(Normalizer.normalize(word.lowercase(), Normalizer.Form.NFD), "")
        .replace("ß", "ss").replace("œ", "oe").replace("æ", "ae").replace("ø", "o")

/** Undoes web code and markup that turn up in crowd-sourced text, and spells it in ordinary letters. */
internal fun cleanText(raw: String): String = unescaped(raw).replace('_', ' ').trim()

/** Like [cleanText], but keeps the underscores that mark allergens. */
internal fun unescaped(raw: String): String = plainLetters(withoutWebCode(raw))

/** Undoes HTML entities and tags. An allergen set apart by `<span class="allergen">` gets the underscores other records have. */
fun withoutWebCode(raw: String): String {
    val text = ENTITY.replace(raw) {
        when (it.groupValues[1]) {
            "quot" -> "\""
            "amp" -> "&"
            "lt" -> "<"
            "gt" -> ">"
            "#39" -> "'"
            else -> " "
        }
    }
    if ('<' !in text) return text
    val marked = SPAN.replace(text) { span -> span.groupValues[1].trim(' ', '_').let { if (it.isEmpty()) " " else "_${it}_" } }
    return TAG.replace(marked, " ")
}

/** Some records set allergens in Unicode's bold letters, or mix in Cyrillic and Greek letters that look like Latin ones. */
private fun plainLetters(text: String): String {
    val plain = buildString(text.length) {
        text.codePoints().forEach { c ->
            when {
                c == 0xAD || c in 0x200B..0x200F || c == 0x2060 || c == 0xFEFF -> Unit
                // Raised digits and circled letters are footnote and trade marks, not part of the word before them.
                c == 0xB2 || c == 0xB3 || c == 0xB9 || c in 0x2070..0x2089 || c in 0x2460..0x24FF -> append(' ')
                c in 0x1D400..0x1D7FF || c in 0xFF01..0xFF5E || c in 0xFB00..0xFB06 ->
                    append(Normalizer.normalize(String(Character.toChars(c)), Normalizer.Form.NFKC))
                else -> appendCodePoint(c)
            }
        }
    }
    return LETTERS.replace(plain) { m ->
        if (m.value.any(::isLatin) && !m.value.all(::isLatin)) m.value.map { LATIN_TWINS[it] ?: it }.joinToString("") else m.value
    }
}

internal fun isLatin(c: Char): Boolean = Character.UnicodeScript.of(c.code) == Character.UnicodeScript.LATIN

private val LETTERS = Regex("\\p{L}+")
private val LATIN_TWINS: Map<Char, Char> =
    ("АВЕКМНОРСТУХаеорсухіјѕ".toList() zip "ABEKMHOPCTYXaeopcyxijs".toList()).toMap() + ("ΑΒΕΖΗΙΚΜΝΟΡΤΥΧο".toList() zip "ABEZHIKMNOPTYXo".toList())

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
