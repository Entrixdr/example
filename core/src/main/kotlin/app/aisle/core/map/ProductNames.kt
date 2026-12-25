package app.aisle.core.map

import app.aisle.core.itemKey
import app.aisle.core.trip.Category
import app.aisle.core.trip.Categories
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.ln

/** One way a product's name was read, taken apart for comparing. */
internal class Reading(
    val key: String,
    val name: String,
    /** Without sizes. */
    val words: List<String>,
    /** Plain numbers in the name that are not a size, such as the 3 in "Size 3". */
    val numbers: List<String>,
    /** In base units, such as "2000.0 ml". Null when none was read, or one that can't be right. */
    val size: String?,
    /** The digits and the unit of [size] as they were read, such as "2" to "l". */
    val sizeAsRead: Pair<String, String>?,
) {
    /** [words] with the letters that text recognition confuses written the same way. */
    val shapes: List<String> = words.map(::shape)

    val letters: String = shapes.joinToString("")

    /** Which letters occur. One misread letter changes at most two bits, so most pairs are told apart by this alone. */
    val signature: Int = signatureOf(letters)

    /** What the sign over its shelf would say, null when the name does not tell. */
    val kind: String? by lazy(LazyThreadSafetyMode.NONE) { Kinds.of(this) }
    val category: Category? by lazy(LazyThreadSafetyMode.NONE) { Kinds.categoryOf(this) }

    /** What a slip or two are likely to leave whole. Names that have none of these in common are different products. */
    fun parts(): List<String> =
        (shapes.filter { it.length >= 3 } + "<${letters.take(4)}" + "${letters.takeLast(4)}>").distinct().map { "$it $numbers" }

    companion object {
        private val LOOKALIKES = mapOf('0' to 'o', '1' to 'l', 'i' to 'l', '5' to 's')

        fun shape(word: String): String = withoutLookalikes(singular(word))

        fun withoutLookalikes(word: String): String = word.map { LOOKALIKES[it] ?: it }.joinToString("")

        fun signatureOf(letters: String): Int = letters.fold(0) { bits, c -> bits or (1 shl (c.code % 31)) }

        /** Only has to treat two spellings of a word alike, not produce real words. */
        fun singular(word: String): String = withoutPlural(word).let { SPELLINGS[it] ?: it }

        /** Without the s at the end, whether it means several or not. */
        private val SPELLINGS = mapOf("yoghurt" to "yogurt", "hummu" to "houmou", "doughnut" to "donut", "whisky" to "whiskey", "pita" to "pitta")

        private fun withoutPlural(word: String): String = when {
            word.length <= 3 || word.endsWith("ss") -> word
            word.endsWith("ies") -> word.dropLast(3) + "y"
            word.endsWith("oes") || word.endsWith("ches") || word.endsWith("shes") -> word.dropLast(2)
            word.endsWith("s") -> word.dropLast(1)
            else -> word
        }
    }
}

/**
 * Tells misreadings of one product from different products. Leans towards different: two entries for one product are untidy,
 * one entry for two products is wrong. Remembers what it looked up, so use one instance for one batch of names.
 */
internal class ProductNames {
    /** A name that appeared so many [times], in [view] the last time. Those with the same view were read off one shelf. */
    class Seen(val key: String, val name: String, val view: Long, val priceCents: Long?, val times: Int = 1)

    class Product(val key: String, val name: String, val category: Category?, val readings: List<Reading>)

    class Grouped(val products: List<Product>, val indexOfKey: Map<String, Int>)

    private val known = HashMap<String, Boolean>()
    private val categories = HashMap<String, Category?>()

    private fun categoryOf(key: String): Category? = categories.getOrPut(key) { Categories.of(key) }

    fun read(name: String, key: String = itemKey(name)): Reading {
        val plain = Normalizer.normalize(name.lowercase(), Normalizer.Form.NFD).filterNot { it in '\u0300'..'\u036f' || it in APOSTROPHES }
        var size: String? = null
        var sizeAsRead: Pair<String, String>? = null
        val withoutSize = SIZE.replace(plain.replace(CUT_OFF_SIZE, "")) { match ->
            if (size == null) {
                size = baseSize(match)
                sizeAsRead = match.groupValues[5].filter(Char::isDigit) to match.groupValues[6]
            }
            " "
        }
        val words = ArrayList<String>()
        val numbers = ArrayList<String>()
        for (word in withoutSize.split(NOT_IN_WORDS)) when {
            word.isEmpty() || word in SAYS_NOTHING || isEach(word) -> {}
            word.all { it in '0'..'9' } -> numbers += word
            else -> words += word
        }
        return Reading(key, name, words, numbers.sorted(), size, sizeAsRead)
    }

    private fun isEach(word: String): Boolean = word.length in 3..5 && word[0] == 'e' && distance(word, "each", 1) != null

    fun sameProduct(a: Reading, b: Reading): Boolean =
        (a.size == null || b.size == null || a.size == b.size) && sameName(a, b)

    private fun sameName(a: Reading, b: Reading): Boolean {
        if (abs(a.letters.length - b.letters.length) > MOST_SLIPS || Integer.bitCount(a.signature xor b.signature) > 2 * MOST_SLIPS) return false
        if (a.key == b.key && a.key.isNotEmpty()) return true
        if (a.words.isEmpty() || b.words.isEmpty()) return false
        if (a.numbers != b.numbers) return false
        if (a.letters == b.letters) return true
        if (a.letters.length == b.letters.length && a.words.size == b.words.size && a.shapes.sorted() == b.shapes.sorted()) return true
        val alike = if (a.words.size == b.words.size) wordForWord(a, b) else onlySpacing(a, b)
        if (!alike) return false
        val one = categoryOf(a.key)
        val other = categoryOf(b.key)
        return one == null || other == null || one == other
    }

    private fun wordForWord(a: Reading, b: Reading): Boolean {
        var differ = 0
        var restIsCertain = false
        for (i in a.shapes.indices) {
            val one = a.shapes[i]
            val other = b.shapes[i]
            if (one == other) restIsCertain = restIsCertain || one.length >= 4
            else if (abs(one.length - other.length) > MOST_SLIPS || ++differ > MOST_SLIPS) return false
        }
        var slips = 0
        for (i in a.shapes.indices) {
            if (a.shapes[i] == b.shapes[i]) continue
            slips += slips(a.shapes[i], b.shapes[i], restIsCertain) ?: return false
            if (slips > MOST_SLIPS || isKnown(a.words[i]) && isKnown(b.words[i])) return false
        }
        return true
    }

    /** How many letters were misread if these are one word, or null when they are two different words. */
    private fun slips(a: String, b: String, restIsCertain: Boolean): Int? {
        val shorter = minOf(a.length, b.length)
        val longer = maxOf(a.length, b.length)
        if (longer < 4 || shorter < 4 && !restIsCertain) return null
        if (NEGATIONS.any { a == it + b || b == it + a }) return null
        return distance(a, b, if (longer < 8) 1 else 2)
    }

    /** Whether one word is the other with a letter or two wrong. */
    fun isSlip(word: String, other: String): Boolean {
        if (abs(word.length - other.length) > MOST_SLIPS + 1) return false
        val isClose = slips(word, other, false) != null || slips(Reading.shape(word), Reading.shape(other), false) != null
        return isClose && !(isKnown(word) && isKnown(other))
    }

    /** "Avonmorecustard", "Avon more Custard". A whole word more or less is another product, however short the word. */
    private fun onlySpacing(a: Reading, b: Reading): Boolean {
        val (fewer, more) = if (a.words.size < b.words.size) a to b else b to a
        if (fewer.letters.length < 8 || more.words.size - fewer.words.size > 1) return false
        val extraWord = more.words.indices.any { left -> more.shapes.filterIndexed { i, _ -> i != left } == fewer.shapes }
        return !extraWord && distance(a.letters, b.letters, 1) != null
    }

    /**
     * [cut] is [whole] with the end of the tag missing: "Dr Oetker Baking Po", "Corned Beef 3". A name that stops after a whole
     * word may be complete.
     */
    fun isCutOff(cut: Reading, whole: Reading): Boolean {
        val last = cut.shapes.lastIndex
        if (cut.shapes == whole.shapes && cut.size == null && whole.numbers.isEmpty()) {
            val digits = cut.numbers.singleOrNull() ?: return false
            return cut.name.trimEnd().endsWith(digits) && whole.sizeAsRead?.first.orEmpty().startsWith(digits)
        }
        if (last < 1 || cut.size != null || whole.shapes.size <= last || cut.numbers.any { it !in whole.numbers }) return false
        val end = cut.shapes[last]
        val word = whole.shapes[last]
        return end != word && word.startsWith(end) && !isKnown(cut.words[last]) && cut.letters.length >= SHORTEST_CUT &&
            (end.length >= 2 || last >= 2) && (0 until last).all { cut.shapes[it] == whole.shapes[it] }
    }

    private fun isKnown(word: String): Boolean = known.getOrPut(word) {
        word in VARIANTS || Reading.singular(word) in VARIANTS || Categories.of(word) != null
    }

    /**
     * Sorts readings into products, starting from the most common. Each reading is compared with a product's first reading and
     * never with its misreadings, so a chain of slips cannot lead from one product to another.
     */
    fun group(seen: List<Seen>): Grouped {
        class Tally(val reading: Reading, val count: Int, val support: Double, val views: Map<Long, Long?>)
        class Group(val first: Tally) {
            val all = arrayListOf(first)
        }

        val byKey = seen.groupBy { it.key }
        val spelling = byKey.mapValues { (_, all) ->
            all.groupingBy { it.name }.fold(0) { count, one -> count + one.times }.entries
                .sortedWith(compareBy({ -it.value }, { it.key == it.key.uppercase() }, { it.key })).first().key
        }
        val readings = byKey.map { (key, all) -> read(spelling.getValue(key), key) to all }
        val wordCount = HashMap<String, Int>()
        for ((reading, all) in readings) for (word in reading.words) wordCount.merge(word, all.sumOf { it.times }, Int::plus)
        val tallies = readings.map { (reading, all) ->
            val support = reading.words.sumOf { ln(wordCount.getValue(it).toDouble()) } / maxOf(1, reading.words.size)
            Tally(reading, all.sumOf { it.times }, support, all.associate { it.view to it.priceCents })
        }
        val order = compareBy<Tally>(
            { -it.count }, { -it.support }, { it.reading.name == it.reading.name.uppercase() }, { -it.reading.letters.length }, { it.reading.key },
        )

        /** Two tags side by side on a shelf are two products when they cost differently or keep turning up together. */
        fun sideBySide(a: Tally, b: Tally): Boolean {
            val (few, many) = if (a.views.size < b.views.size) a to b else b to a
            val shared = few.views.keys.filter { it in many.views }
            return shared.size >= 2 || shared.any { view ->
                val one = few.views[view]
                val other = many.views[view]
                one != null && other != null && one != other
            }
        }

        fun matches(a: Tally, b: Tally) = sameName(a.reading, b.reading) && !sideBySide(a, b)

        /** Groups in the order they were added, found through what a name with a slip or two still has in common with them. */
        class Index {
            val groups = ArrayList<Group>()
            private val byPart = HashMap<String, MutableList<Int>>()

            fun add(group: Group) {
                for (part in group.first.reading.parts()) byPart.getOrPut(part) { ArrayList() } += groups.size
                groups += group
            }

            fun matching(tally: Tally): Sequence<Group> = tally.reading.parts().asSequence()
                .flatMap { byPart[it].orEmpty() }.distinct().map(groups::get).filter { matches(it.first, tally) }
        }

        val sized = Index()
        val unsized = Index()
        for (tally in tallies.sortedWith(order)) {
            val index = if (tally.reading.size == null) unsized else sized
            val group = index.matching(tally).filter { it.first.reading.size == tally.reading.size }.minByOrNull(index.groups::indexOf)
            if (group != null) group.all += tally else index.add(Group(tally))
        }
        val alone = ArrayList<Group>()
        for (group in unsized.groups) {
            val candidates = sized.matching(group.first).take(2).toList()
            if (candidates.size == 1) candidates[0].all += group.all else alone += group
        }

        val slips = HashSet<Group>()
        for (group in sized.groups.filter { it.all.size == 1 && it.first.count == 1 }) {
            val meant = sized.matching(group.first).filter { it !== group && it.first.count > 1 && isSizeSlip(it.first.reading, group.first.reading) }.take(2).toList()
            if (meant.size != 1) continue
            meant[0].all += group.all
            slips += group
        }
        val whole = (sized.groups.filter { it !in slips } + alone).toMutableList()
        // Only the last word can be cut off, so names of three words or more have at least the first two in common.
        val byStart = listOf(1, 2).map { length -> whole.groupBy { it.first.reading.shapes.take(length) } }
        val cut = HashSet<Reading>()
        for (group in whole.sortedBy { it.first.reading.letters.length }) {
            val shapes = group.first.reading.shapes
            val longer = byStart[if (shapes.size > 2) 1 else 0].getValue(shapes.take(if (shapes.size > 2) 2 else 1))
                .filter { isCutOff(group.first.reading, it.first.reading) && it in whole && !sideBySide(group.first, it.first) }
            if (longer.size != 1) continue
            longer[0].all += group.all
            cut += group.all.map { it.reading }
            whole -= group
        }

        val products = whole.map { group ->
            val best = group.all.sortedWith(compareBy<Tally> { it.reading in cut }.then(order))
            Product(best[0].reading.key, best[0].reading.name, best.firstNotNullOfOrNull { it.reading.category }, best.map { it.reading })
        }.sortedBy { it.key }
        val indexOfKey = HashMap<String, Int>()
        products.forEachIndexed { i, product -> product.readings.forEach { indexOfKey[it.key] = i } }
        return Grouped(products, indexOfKey)
    }

    companion object {
        private const val MOST_SLIPS = 2

        /** A name shorter than this that breaks off could be too many things. */
        private const val SHORTEST_CUT = 9

        private const val PACK = "p(?:[ao]{1,2}c{0,2}k{0,2}|c?k{1,2})s?"
        private const val UNIT = "k[gq]|[gq]|ml?|cl|ltr|litres?|liters?|l|pints?|pt|oz|lbs?|$PACK|pcs?|s"

        /** "Plums400g": the space before a size is easily lost, but "b12 g" is no size. */
        private const val NOT_IN_A_WORD = "(?<![\\p{N}.,])(?<!(?<!\\p{L}{3})\\p{L})"
        private val SIZE = Regex(
            "(?:(?<![\\p{L}\\p{N}])(?:pack of (\\d+)|x\\s*(\\d+)|(\\d+)\\s*x(?!\\s*\\d))|" +
                "$NOT_IN_A_WORD(?:(\\d+)\\s*x\\s*)?(\\d[\\doil]*(?:[.,]\\d[\\doil]*)?)\\s*($UNIT))(?![\\p{L}\\p{N}])",
        )

        /** "Pears 610", "Flour 1.5": a number this long or exact at the end of a name is a size that lost its unit. */
        private val CUT_OFF_SIZE = Regex("(?<=\\p{L}\\s)\\s*(?:\\d{3,4}|\\d+\\.\\d+)\\s*$")
        private val NOT_IN_WORDS = Regex("[^\\p{L}\\p{M}\\p{N}]+")
        private val APOSTROPHES = setOf('\'', '\u2019', '\u2018', '`')
        private val SAYS_NOTHING = setOf("each", "per", "item", "the", "and", "only", "of")
        private val NEGATIONS = listOf("un", "de", "non")

        /** Words that make a product a different one, so one of them is never taken for a misreading of another. */
        private val VARIANTS: Set<String> = (
            "plain original classic light lightly slightly lite salted unsalted smoked unsmoked skimmed semi whole white brown " +
                "black red green blue gold silver pink purple yellow mild medium mature strong extra mini maxi large small " +
                "smooth crunchy chunky creamy thick thin sweet sour spicy hot cold fresh dark diet zero free sliced grated " +
                "natural greek vanilla strawberry raspberry blackberry blueberry cherry peach mango lemon lime orange apple " +
                "melon berry banana coconut toffee caramel honey mint fudge hazelnut almond ginger garlic chilli tropical " +
                "bio bold cool warm wild mixed double single triple summer winter unsweetened sweetened salt vinegar bacon " +
                "prawn cheese onion batter butter bitter tomato basil herb smoky roast roasted toasted malted seeded"
            ).split(' ').toSet()

        /** One digit too many or too few, which makes a size many times too large or small: 41g for 415g. */
        private fun isSizeSlip(right: Reading, odd: Reading): Boolean {
            val (digits, unit) = right.sizeAsRead ?: return false
            val (oddDigits, oddUnit) = odd.sizeAsRead ?: return false
            val (short, long) = if (digits.length < oddDigits.length) digits to oddDigits else oddDigits to digits
            return unit == oddUnit && unit in WEIGHED && long.length == short.length + 1 && long.indices.any { long.removeRange(it, it + 1) == short } &&
                long.toDouble() >= 4 * short.toDouble()
        }

        private val WEIGHED = setOf("g", "ml")

        private fun baseSize(match: MatchResult): String? {
            val (packOf, by, count, times, amount, unit) = match.destructured
            (packOf + by + count).toDoubleOrNull()?.let { return "$it pack" }
            val number = amount.map { LOOKALIKE_DIGITS[it] ?: it }.joinToString("").toDoubleOrNull() ?: 0.0
            val (factor, base) = when (unit.trimEnd('s').ifEmpty { "s" }) {
                "kg", "kq" -> 1000.0 to "g"
                "g", "q" -> 1.0 to "g"
                "oz" -> 28.35 to "g"
                "lb" -> 453.6 to "g"
                "ml", "m" -> 1.0 to "ml"
                "cl" -> 10.0 to "ml"
                "l", "ltr", "litre", "liter" -> 1000.0 to "ml"
                "pint", "pt" -> 568.0 to "ml"
                else -> 1.0 to "pack"
            }
            val isPossible = base == "pack" || number * factor >= SMALLEST
            return if (isPossible) "${(times.toDoubleOrNull() ?: 1.0) * number * factor} $base" else null
        }

        /** Grams or millilitres. */
        private const val SMALLEST = 5.0

        private val LOOKALIKE_DIGITS = mapOf('o' to '0', 'i' to '1', 'l' to '1', ',' to '.')

        /** Letters to insert, drop, change or swap with their neighbour to get from [a] to [b], or null when over [limit]. */
        fun distance(a: String, b: String, limit: Int): Int? {
            if (abs(a.length - b.length) > limit) return null
            var beforeLast = IntArray(b.length + 1)
            var last = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                val row = IntArray(b.length + 1)
                row[0] = i
                var best = i
                for (j in 1..b.length) {
                    val change = if (a[i - 1] == b[j - 1]) 0 else 1
                    var cost = minOf(last[j - 1] + change, last[j] + 1, row[j - 1] + 1)
                    if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) cost = minOf(cost, beforeLast[j - 2] + 1)
                    row[j] = cost
                    best = minOf(best, cost)
                }
                if (best > limit) return null
                beforeLast = last
                last = row
            }
            return last[b.length].takeIf { it <= limit }
        }
    }
}
