package app.aisle.core.receipt

import app.aisle.core.trip.Categories
import java.util.IdentityHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** How well a cart name and a receipt name agree. */
internal data class NameEvidence(
    /** 0..1. Below [PLAUSIBLE] they are different things. */
    val score: Double,
    /** Every word that matters is accounted for, so a difference in price would be a real one. */
    val strong: Boolean,
) {
    companion object {
        const val PLAUSIBLE = 0.55

        /** Enough only together with exactly the expected price. */
        const val HALF = 0.4
        val NONE = NameEvidence(0.0, false)
    }
}

/** What is left of two names once every word was paired with its like. */
internal class NameDifference(
    val onlyWanted: List<String>,
    /** Without those that are a mangled form of one in [onlyWanted]. */
    val onlyRead: List<String>,
    /** Words such as "large" and "organic", which are in neither of the other two. */
    val alsoRead: List<String>,
    /** The words that matter and are in both. */
    val shared: List<String>,
    /** 0..1: how much of the letters found their like. */
    val wantedShare: Double,
    val readShare: Double,
    /** One is "whole" and the other "skimmed", whatever else they share. */
    val contradict: Boolean,
)

/** [weight] is how much the word says about what the product is. [aside] is set after "in" or "with". */
private class Token(val text: String, val weight: Double, val aside: Boolean) {
    val matters: Boolean get() = weight >= 1.0
}

/**
 * Compares names. One instance remembers the words it has seen, which is what makes a whole cart quick. [marks] are
 * short words the receipt puts in front of many names, such as "CP" or "JS".
 */
internal class NameMatcher(private val marks: Set<String> = emptySet()) {
    private val likenessOf = HashMap<Triple<String, String, Boolean>, Double>()
    private val formOf = HashMap<String, Boolean>()
    private val wordsOf = HashMap<String, List<Pair<String, Boolean>>>()
    private val runsOf = IdentityHashMap<List<Pair<String, Boolean>>, List<List<Pair<String, List<String>>>>>()
    private val alternativeOf = HashMap<String, Pair<Int, String>>()

    /** The words of two names, and for each how much like its partner in the other name it is: 0 when it has none. */
    private class Pairing(
        val wantedWords: List<Pair<String, Boolean>>, val printedWords: List<Pair<String, Boolean>>,
        val wanted: List<Token>, val read: List<Token>,
        val wantedFound: DoubleArray, val readFound: DoubleArray,
    )

    private fun pair(cartName: String, receiptName: String): Pairing {
        val wantedWords = wordsOf.getOrPut(cartName) { words(cartName) }
        val printedWords = wordsOf.getOrPut(receiptName) { words(receiptName.replace(WEIGHT, ""), marks) }
        val readWords = regroup(printedWords, wantedWords.map { it.first })
        val wanted = tokens(joinSplit(wantedWords, readWords.map { it.first }), forCart = true)
        val read = tokens(readWords, forCart = false)
        val wantedFound = DoubleArray(wanted.size)
        val readFound = DoubleArray(read.size)
        val pairs = wanted.indices.flatMap { i ->
            read.indices.map { j -> Triple(i, j, likeness(wanted[i], read[j], isLast = j == read.lastIndex)) }
        }
        for ((i, j, likeness) in pairs.filter { it.third > 0 }.sortedByDescending { it.third }) {
            if (wantedFound[i] > 0 || readFound[j] > 0) continue
            wantedFound[i] = likeness
            readFound[j] = likeness
        }
        return Pairing(wantedWords, printedWords, wanted, read, wantedFound, readFound)
    }

    fun difference(cartName: String, receiptName: String): NameDifference {
        val p = pair(cartName, receiptName)
        fun missing(tokens: List<Token>, found: DoubleArray) =
            tokens.filterIndexed { i, token -> token.matters && found[i] < ALIKE }.map { it.text }
        fun share(tokens: List<Token>, missing: List<String>): Double {
            val letters = tokens.filter { it.matters }.sumOf { it.text.length }
            return if (letters == 0) 0.0 else 1 - missing.sumOf { it.length }.toDouble() / letters
        }
        val onlyWanted = missing(p.wanted, p.wantedFound)
        val onlyRead = missing(p.read, p.readFound)
        return NameDifference(
            onlyWanted = onlyWanted,
            onlyRead = onlyRead.filter { word -> onlyWanted.none { isMangled(it, word) } },
            alsoRead = p.read.filterIndexed { i, token -> !token.matters && p.readFound[i] < ALIKE }.map { it.text },
            shared = p.wanted.filterIndexed { i, token -> token.matters && p.wantedFound[i] >= ALIKE }.map { it.text },
            wantedShare = share(p.wanted, onlyWanted),
            readShare = share(p.read, onlyRead),
            contradict = contradict(p.wantedWords, p.printedWords),
        )
    }

    /** Too far apart to be called alike, but [read] is no word of its own either. */
    private fun isMangled(wanted: String, read: String): Boolean =
        min(wanted.length, read.length) >= 6 && Categories.of(read) == null &&
            misreadCost(wanted, read) * 3 <= max(wanted.length, read.length)

    fun evidence(cartName: String, receiptName: String): NameEvidence {
        val p = pair(cartName, receiptName)
        val (wanted, read) = p.wanted to p.read
        val (wantedFound, readFound) = p.wantedFound to p.readFound
        if (wantedFound.none { it > 0 }) return NameEvidence.NONE

        val wantedCover = cover(wanted, wantedFound)
        val readCover = cover(read, readFound)
        val head = wanted.indices.last { wanted[it].matters }
        val wantedMain = wanted.indices.filter { wanted[it].matters }
        val fullName = wantedMain.size >= 2 && wantedMain.all { wantedFound[it] >= CLEAR }
        val lastFound = if (fullName) read.size else read.indices.lastOrNull { readFound[it] > 0 } ?: -1
        val penalty = maxOf(
            if (wantedFound[head] == 0.0) formPenalty(wanted[head].text, mild = false) else 0.0,
            read.indices.filter { readFound[it] == 0.0 && read[it].matters }
                .maxOfOrNull { formPenalty(read[it].text, mild = it < lastFound) } ?: 0.0,
            if (contradict(p.wantedWords, p.printedWords)) DIFFERENT_KIND else 0.0,
        )
        val score = (0.65 * max(wantedCover, readCover) + 0.35 * min(wantedCover, readCover) - penalty).coerceAtLeast(0.0)

        val readMain = read.indices.filter { read[it].matters }
        val unexplained = readMain.count { readFound[it] < CLEAR }
        val allWanted = wantedMain.all { wantedFound[it] >= CLEAR } && wantedCover >= 0.8 &&
            (if (wantedMain.size == 1) unexplained == 0 else readCover >= 0.4)
        val allRead = readMain.size >= 2 && unexplained == 0 && wantedCover >= 0.75 && wantedFound[head] >= CLEAR
        return NameEvidence(score, strong = penalty == 0.0 && (allWanted || allRead) && !sizesDiffer(cartName, receiptName))
    }

    /** "Semi-skimmed" on one side and "whole" on the other: they share the other words and are still two products. */
    private fun contradict(wanted: List<Pair<String, Boolean>>, read: List<Pair<String, Boolean>>): Boolean {
        fun kinds(words: List<Pair<String, Boolean>>) = words.filter { !it.second }.map { kindIn(it.first) }.filter { it != NO_KIND }
        val here = kinds(wanted)
        if (here.isEmpty()) return false
        val there = kinds(read)
        return here.any { (set, _) -> there.any { it.first == set } && here.none { it.first == set && it in there } }
    }

    /** Which set of [ALTERNATIVES] a word belongs to, and what it is there. */
    private fun kindIn(word: String): Pair<Int, String> = alternativeOf.getOrPut(word) {
        ALTERNATIVES.indices.firstNotNullOfOrNull { set ->
            ALTERNATIVES[set].firstOrNull { it == word || word.length >= 3 && it !in COMPLETE && alike(it, word) >= CERTAINLY }?.let { set to it }
        } ?: NO_KIND
    }

    /**
     * An unmatched word like "chips" after the ingredient makes another product. It weighs less in front, where it is
     * often the store's category ("SALAD ARUGULA"), after a full name, where it is often a flavour ("POTATO CHIPS
     * BUTTER"), and when it only names the kind ("CHEDDAR CHEESE").
     */
    private fun formPenalty(word: String, mild: Boolean): Double = when {
        !isForm(word) -> 0.0
        mild || word in KINDS -> RELATED_FORM
        else -> DIFFERENT_FORM
    }

    fun isForm(word: String): Boolean = formOf.getOrPut(word) {
        word in FORMS || word.length >= 3 && word != "vine" && FORMS.any { it.length >= 4 && alike(it, word) >= CLEAR }
    }

    /** The recognizer breaks words up ("Torti l l as") and runs them together ("BURRITOBREAKFAST"). */
    private fun regroup(read: List<Pair<String, Boolean>>, wanted: List<String>): List<Pair<String, Boolean>> {
        val runs = runsOf.getOrPut(read) { runs(read.map { it.first }) }
        val result = mutableListOf<Pair<String, Boolean>>()
        var i = 0
        while (i < read.size) {
            val (word, aside) = read[i]
            val joined = runs[i].firstOrNull { (whole, parts) -> wanted.any { w -> sameWord(w, whole) && w !in parts } }
            if (joined != null) {
                result += joined.first to aside
                i += joined.second.size
                continue
            }
            val cut = wanted.filter { it.length >= 5 && word.length >= it.length + 2 && word.length >= 8 }.firstNotNullOfOrNull { w ->
                when (w) {
                    word.take(w.length) -> listOf(w, word.drop(w.length))
                    word.takeLast(w.length) -> listOf(word.dropLast(w.length), w)
                    else -> null
                }
            }?.takeUnless { parts -> parts.first() in COMPLETE }
            result += cut?.map { it to aside } ?: listOf(word to aside)
            i++
        }
        return result
    }

    /** From each word on: the next four, three and two run together. */
    private fun runs(words: List<String>): List<List<Pair<String, List<String>>>> = words.indices.map { i ->
        (4 downTo 2).filter { i + it <= words.size }.map { n -> words.subList(i, i + n).let { singular(it.joinToString("")) to it } }
    }

    /** "Sun dried" in the cart, "SUNDRIED" on the receipt. */
    private fun joinSplit(wanted: List<Pair<String, Boolean>>, read: List<String>): List<Pair<String, Boolean>> {
        val result = mutableListOf<Pair<String, Boolean>>()
        var i = 0
        while (i < wanted.size) {
            val both = wanted.getOrNull(i + 1)?.let { singular(wanted[i].first + it.first) }
            if (both != null && both.length >= 6 && read.any { sameWord(both, it) }) {
                result += both to wanted[i].second
                i += 2
            } else {
                result += wanted[i++]
            }
        }
        return result
    }

    private fun likeness(wanted: Token, read: Token, isLast: Boolean): Double {
        val alike = if (KIND_OF[wanted.text] == read.text || KIND_OF[read.text] == wanted.text) 0.7 else alike(wanted.text, read.text, isLast)
        return if (read.aside && !wanted.aside) 0.4 * alike else alike
    }

    /** Two readings of one whole word, as opposed to a word and its abbreviation. */
    private fun sameWord(a: String, b: String): Boolean =
        min(a.length, b.length) >= 4 && abs(a.length - b.length) <= 1 && alike(a, b) >= CLEAR

    private fun alike(wanted: String, read: String, isLast: Boolean = false): Double =
        likenessOf.getOrPut(Triple(wanted, read, isLast)) { wordLikeness(wanted, read, isLast) }
}

private const val CLEAR = 0.85

/** Abbreviations included. */
private const val ALIKE = 0.6
private const val CERTAINLY = 0.92
private val NO_KIND = -1 to ""
private const val DIFFERENT_FORM = 0.3
private const val DIFFERENT_KIND = 0.5
private const val RELATED_FORM = 0.15

private fun cover(tokens: List<Token>, found: DoubleArray): Double =
    tokens.indices.sumOf { tokens[it].weight * found[it] } / tokens.sumOf { it.weight }

// Words

private val CONNECTORS = setOf("in", "with", "w")
private val FILLERS = setOf("the", "a", "an", "of", "and", "or", "for", "to", "on", "no", "n")

/** Receipt shorthand that dropping vowels or cutting off the end does not explain. */
private val SHORTHAND = mapOf(
    "org" to "organic", "og" to "organic", "orgnc" to "organic", "chix" to "chicken", "ckn" to "chicken",
    "chk" to "chicken", "chx" to "chicken", "bf" to "beef", "gf" to "gluten free", "ks" to "kirkland",
    "hg" to "half gallon", "ww" to "whole wheat", "pb" to "peanut butter", "oj" to "orange juice",
    "evoo" to "olive oil", "ff" to "fat free", "lf" to "low fat", "nf" to "non fat", "ssg" to "sausage",
    "veg" to "vegetable", "veggie" to "vegetable", "veggies" to "vegetable", "blk" to "black", "bkd" to "baked",
    "chik" to "chicken", "tom" to "tomato", "toms" to "tomato", "yog" to "yogurt", "yogs" to "yogurt", "dig" to "digestive",
    "digs" to "digestive", "choc" to "chocolate", "brit" to "british", "brtish" to "british", "sprng" to "spring",
    "pots" to "potato", "spuds" to "potato", "yoghurt" to "yogurt", "yoghurts" to "yogurt",
    "eggplant" to "aubergine", "zucchini" to "courgette", "arugula" to "rocket", "cilantro" to "coriander", "shrimp" to "prawn",
    "doughnut" to "donut", "doughnuts" to "donut", "scallions" to "spring onion", "beetroot" to "beet", "parmigiano" to "parmesan",
    "diapers" to "nappy", "teabags" to "tea bag",
)

/** Names of several words, in the forms British and American receipts and shoppers use. */
private val PHRASES = listOf(
    Regex("\\bsemi[\\s-]?skim(med|d)?\\b|\\bs\\s?/\\s?skim(med|d|m)?\\b") to "semiskimmed",
    Regex("\\b(toilet|bathroom|loo)\\s(roll|paper|tissue)s?\\b|\\bt/(roll|tissue)s?\\b") to "toiletroll",
    Regex("\\bkitchen\\s(roll|towel)s?\\b|\\bpaper\\stowels?\\b") to "kitchenroll",
    Regex("\\b(tin|kitchen|aluminium|aluminum)\\sfoil\\b") to "foil",
    Regex("\\bwash(ing)?[\\s-]?up\\s(liquid|liq)\\b|\\bw/up\\s(liquid|liq)\\b|\\bdish\\ssoap\\b") to "washingupliquid",
    Regex("\\bhand\\s?(wash|soap)\\b") to "handsoap",
    Regex("\\bcoca[\\s-]?cola\\b") to "coke",
    Regex("\\bchick\\s?peas?\\b") to "garbanzo",
)

/** The kind of thing some names imply, so "cheddar" and "cheddar cheese" say the same. */
private val KIND_OF = buildMap {
    fun kind(kind: String, names: String) = names.split(' ').forEach { put(it, kind) }
    kind("cheese", "cheddar brie gouda feta mozzarella parmesan halloumi gorgonzola camembert stilton edam ricotta mascarpone gruyere emmental manchego")
    kind("pasta", "fusilli penne spaghetti macaroni tagliatelle conchiglie farfalle linguine rigatoni orzo kritharaki")
    kind("nut", "cashew macadamia pistachio almond walnut pecan hazelnut brazil pine")
    kind("fruit", "kiwi passion dragon star grapefruit")
}

/** Within a set, one word rules out the others. */
private val ALTERNATIVES = listOf(
    setOf("whole", "semiskimmed", "skimmed"),
    setOf("red", "white", "brown", "green", "yellow", "black", "blue", "purple"),
    setOf("salted", "unsalted"),
    setOf("smoked", "unsmoked"),
    setOf("chicken", "beef", "pork", "lamb", "turkey", "duck", "salmon", "tuna", "cod", "haddock", "prawn"),
)

internal val SHOPS = setOf("tesco", "asda", "aldi", "lidl", "sainsbury", "morrison", "waitrose", "coop", "iceland", "spar", "dunne", "centra")

/** Words about size, packing or quality. They rarely tell two products on one receipt apart. */
private val NOISE = setOf(
    "organic", "fresh", "each", "ea", "bag", "box", "pack", "pk", "pkg", "can", "canned", "jar", "bottle", "bunch",
    "head", "lb", "oz", "ct", "gal", "gallon", "half", "qt", "pt", "pint", "quart", "kg", "g", "ml", "l", "large",
    "lg", "medium", "small", "mini", "jumbo", "big", "really", "teeny", "tiny", "extra", "natural", "nat", "whole",
    "premium", "classic", "value", "family", "size", "boneless", "skinless", "seedless", "kirkland", "who", "frozen",
    "loose", "cut", "portion", "ripe", "ready", "eat", "british", "fairtrade", "free", "range", "multipack", "twin",
) + SHOPS

private val SIZE = Regex("x?\\d+(x\\d+)?(g|kg|ml|cl|l|lt|ltr|pk|p|s|x|m|oz|lb|ct|pt|cm)?|[sx]\\d+")
private val STUCK_SIZE = Regex("(\\p{L}{4,})[1-9]\\d*(g|kg|ml|cl|l|pk|p|s|x)")
private val MEASURE = Regex("(?<![\\d.,])(\\d+(?:[.,]\\d+)?)\\s?(kg|g|ml|cl|litres?|ltr|lt|l|pints?|pts?)\\b", RegexOption.IGNORE_CASE)

/** Grams or millilitres; a name rarely has both, and mixing them up only makes a match uncertain. */
private fun measureIn(name: String): Double? = MEASURE.find(name)?.let { m ->
    m.groupValues[1].replace(',', '.').toDouble() * when (m.groupValues[2].lowercase()) {
        "g", "ml" -> 1.0
        "cl" -> 10.0
        "pint", "pints", "pt", "pts" -> 568.0
        else -> 1000.0
    }
}

private fun sizesDiffer(a: String, b: String): Boolean {
    val x = measureIn(a) ?: return false
    val y = measureIn(b) ?: return false
    return min(x, y) < 0.97 * max(x, y)
}

/** Words that turn an ingredient into another product: avocado oil chips are not avocados. */
private val FORMS = setOf(
    "chip", "crisp", "cracker", "cookie", "cake", "pie", "muffin", "bread", "bun", "bagel", "roll", "tortilla", "sauce",
    "salsa", "soup", "broth", "stock", "juice", "drink", "soda", "water", "tea", "coffee", "milk", "yogurt", "cheese",
    "cream", "butter", "oil", "vinegar", "dressing", "dip", "hummus", "paste", "puree", "powder", "flour", "sugar",
    "syrup", "jam", "jelly", "spread", "candy", "chocolate", "bar", "cereal", "granola", "pasta", "noodle", "rice",
    "risotto", "pizza", "burrito", "wrap", "sandwich", "salad", "calzone", "dumpling", "gyoza", "sausage", "jerky",
    "nugget", "patty", "burger", "meatball", "pancake", "waffle", "fries", "seed", "soap", "shampoo", "detergent",
    "tissue", "wipe", "cup", "cone", "pickle", "kit", "mix", "seasoning", "tamale", "chowder", "breast", "wing",
    "thigh", "drumstick", "leg", "steak", "roast", "ground", "biscuit", "digestive", "flapjack", "donut", "dessert",
    "quiche", "ketchup", "mayonnaise", "cordial", "smoothie", "crumble", "curry",
)

private val KINDS = setOf("cheese", "pasta", "rice")

/** Complete words that also begin others: a pea is not a peanut or a peach. */
private val COMPLETE = setOf(
    "pea", "egg", "ham", "corn", "butter", "grape", "water", "honey", "oat", "nut", "tea", "soy", "pepper", "lemon",
    "lime", "ginger", "meat", "pan", "bar", "straw", "coco", "pine", "sea", "rye", "bean", "mint", "short", "cup",
    "beet", "crab", "cod", "black", "blue", "red", "white",
)

private val NOT_IN_WORDS = Regex("[^\\p{L}\\p{M}\\p{N}%]+")

/** Words in order with whether they follow "in" or "with". A first word in [marks] is left out. */
private fun words(name: String, marks: Set<String> = emptySet()): List<Pair<String, Boolean>> {
    var aside = false
    val result = mutableListOf<Pair<String, Boolean>>()
    val text = PHRASES.fold(name.lowercase()) { t, (phrase, word) -> phrase.replace(t, word) }
    for (piece in text.split(NOT_IN_WORDS).let { if (it[0] in marks) it.drop(1) else it }) {
        val raw = STUCK_SIZE.matchEntire(piece)?.groupValues?.get(1) ?: piece
        if (raw in CONNECTORS && result.isNotEmpty()) aside = true
        val letters = raw.count { it.isLetter() }
        if (raw.isEmpty() || raw in CONNECTORS || raw in FILLERS || (letters == 0 && '%' !in raw) || SIZE.matches(raw)) continue
        val word = if (letters > 0) raw.map { LETTER_FOR_DIGIT[it] ?: it }.joinToString("") else raw
        SHORTHAND[word]?.split(' ')?.forEach { result += it to aside } ?: run { result += singular(word) to aside }
    }
    return result
}

/** Short words that start three or more different names on [names] and are no food: a shop's mark for its own brand. */
internal fun ownBrandMarks(names: List<String>): Set<String> =
    names.map { name -> name.lowercase().split(NOT_IN_WORDS).filter { it.isNotEmpty() } }
        .filter { it.size > 1 && it[0].length <= 3 && it[0].all(Char::isLetter) && it[0] !in COMPLETE && it[0] !in SHORTHAND }
        .distinct().groupingBy { it[0] }.eachCount().filterValues { it >= 3 }.keys

private fun tokens(words: List<Pair<String, Boolean>>, forCart: Boolean): List<Token> {
    val implied = words.mapNotNull { KIND_OF[it.first] }
    val tokens = words.filter { (w, _) -> w.length > 1 }.map { (w, aside) ->
        val weight = when {
            aside -> 0.25
            w in implied -> 0.15
            forCart && (w == "organic" || w == "whole") -> 0.4
            w in NOISE -> 0.15
            else -> 1.0
        }
        Token(w, weight, aside)
    }
    // "Half & half" has nothing else to go by.
    return if (tokens.any { it.matters }) tokens else tokens.map { Token(it.text, 1.0, it.aside) }
}

internal fun singular(word: String): String = when {
    word.length <= 3 || !word.endsWith("s") || word.endsWith("ss") || word.endsWith("us") -> word
    word == "fries" -> word
    word.endsWith("ies") && word.length > 4 -> word.dropLast(3) + "y"
    listOf("oes", "shes", "ches", "xes", "sses").any { word.endsWith(it) } -> word.dropLast(2)
    else -> word.dropLast(1)
}

// Likeness of two words

/** [isLast] when the receipt may have cut the word off at the end of the line. */
private fun wordLikeness(wanted: String, read: String, isLast: Boolean): Double {
    if (wanted == read) return 1.0
    val short = min(wanted.length, read.length)
    val long = max(wanted.length, read.length)
    val prefix = wanted.startsWith(read) || read.startsWith(wanted)
    if (prefix && (if (wanted.length < read.length) wanted else read) in COMPLETE) return 0.0

    val misread = if (long - short <= 2) misreadCost(wanted, read) else Double.POSITIVE_INFINITY
    val spelled = when {
        short >= 7 && misread <= 2.0 || short >= 5 && misread <= 1.0 || short >= 4 && misread <= 0.7 -> 1 - misread / long
        else -> 0.0
    }
    val shortened = when {
        read.length < wanted.length -> abbreviation(wanted, read, isLast)
        wanted.length >= 4 && read.startsWith(wanted) -> 0.7
        wanted.length >= 3 && read.length >= 5 -> 0.8 * abbreviation(read, wanted, isLast = false)
        else -> 0.0
    }
    return max(spelled, shortened)
}

/** How plausible [short] is as receipt shorthand for [full]. */
private fun abbreviation(full: String, short: String, isLast: Boolean): Double {
    if (short.length < 2 || short[0] != full[0]) return 0.0
    if (full.startsWith(short)) return when {
        short.length >= 4 -> 0.9
        short.length == 3 -> 0.8
        else -> if (isLast) 0.6 else 0.4
    }
    if (!isSubsequence(short, full)) return 0.0
    val sameConsonants = skeleton(short) == skeleton(full)
    return when {
        sameConsonants && short.length >= 3 -> 0.92
        sameConsonants -> 0.6
        short.length >= 4 && skeleton(short).length >= 0.75 * skeleton(full).length -> 0.8
        else -> 0.0
    }
}

private fun skeleton(word: String): String {
    val kept = word.filterIndexed { i, c -> i == 0 || c !in "aeiouy" }.replace("ck", "k")
    return kept.filterIndexed { i, c -> i == 0 || c != kept[i - 1] }
}

private fun isSubsequence(short: String, full: String): Boolean {
    var i = 0
    for (c in full) if (i < short.length && short[i] == c) i++
    return i == short.length
}

private val MIX_UPS = listOf("il", "it", "lt", "ij", "ce", "co", "eo", "uv", "bh", "hn", "mn", "gq", "cg", "cd", "ao")
    .flatMap { listOf(it, it.reversed()) }.map { it[0].code * 128 + it[1].code }.let { pairs -> BooleanArray(128 * 128) { it in pairs } }

private fun mixedUp(x: Char, y: Char) = x.code < 128 && y.code < 128 && MIX_UPS[x.code * 128 + y.code]

private const val MIX_UP_COST = 0.35

/** Edit distance where letters a recognizer confuses cost less. */
private fun misreadCost(a: String, b: String): Double {
    var previous = DoubleArray(b.length + 1) { it.toDouble() }
    for (i in 1..a.length) {
        val current = DoubleArray(b.length + 1)
        current[0] = i.toDouble()
        for (j in 1..b.length) {
            val x = a[i - 1]
            val y = b[j - 1]
            val swap = if (x == y) 0.0 else if (mixedUp(x, y)) MIX_UP_COST else 1.0
            current[j] = min(previous[j - 1] + swap, min(previous[j], current[j - 1]) + 1)
        }
        previous = current
    }
    return previous[b.length]
}
