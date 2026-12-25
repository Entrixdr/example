package app.aisle.core.map

import app.aisle.core.trip.Category

/**
 * Answers "where is the cornflour?" from everything that was ever seen in a shop. Making one takes a while, so keep it until
 * [EverSeen] changes and ask it on every keystroke, one at a time and away from the main thread.
 */
class ProductSearch(seen: EverSeen) {
    private val names = ProductNames()
    private val shelves = SeenPlaces(seen, names)
    private val products = shelves.products

    /** A word on the labels, in the two ways it can be written the same as what was typed, and the products that have it. */
    private class Word(val raw: String, val shape: String, val inProducts: IntArray) {
        val letters = Reading.signatureOf(shape)
    }

    private val words: List<Word> = HashMap<String, LinkedHashSet<Int>>().also { found ->
        products.forEachIndexed { p, product -> for (reading in product.readings) for (word in reading.words) found.getOrPut(word) { LinkedHashSet() } += p }
    }.map { (word, inProducts) -> Word(word, Reading.shape(word), inProducts.toIntArray()) }

    private val withShape: Map<String, List<Int>> =
        words.groupBy({ it.shape }, { it.inProducts.asList() }).mapValues { (_, all) -> all.flatten().distinct() }
    private val ofKind: Map<String?, List<Int>> = products.indices.groupBy { products[it].readings[0].kind }

    /** What is said about [query], where [map] is the drawing that the answers are to light up. */
    @Synchronized
    fun find(query: String, map: StoreMap, nowMillis: Long): Answers {
        val wanted = names.read(EverydayWords.withoutContainer(query))
        if (wanted.words.sumOf { it.length } < FEWEST_LETTERS) return Answers(emptyList(), emptyList())
        val spans = spans(wanted)
        val sections = Drawing(map)
        val hits = ranked(wanted, spans, isWithSlips = false).ifEmpty { ranked(wanted, spans, isWithSlips = true) }.ifEmpty { cutOff(wanted) }
        val found = hits.take(MOST_ANSWERS).map { answer(it.product, it.isOnlyClose, sections, nowMillis) }
        val guesses = if (hits.all { it.isOnlyClose }) Guesses(wanted, spans, sections).best() else emptyList()
        return Answers(found, guesses)
    }

    /** True when nothing was ever seen in the shop. */
    val isEmpty: Boolean get() = products.isEmpty()

    /** How many products were seen in each aisle, by its id. An aisle without any is not in it. */
    val productsIn: Map<Long, Int> = shelves.places.flatten().mapNotNull { it.aisle?.id }.groupingBy { it }.eachCount()

    /** What there is to say now about the product that was read as [itemKey]. Null when it was never seen, or was taken out. */
    @Synchronized
    fun about(itemKey: String, map: StoreMap, nowMillis: Long): Found? =
        products.indices.firstOrNull { p -> products[p].readings.any { it.key == itemKey } }?.let { answer(it, isOnlyClose = false, Drawing(map), nowMillis) }

    /** Everything seen in an aisle, by name, whether it was seen elsewhere since or not. */
    @Synchronized
    fun inAisle(aisleId: Long, map: StoreMap, nowMillis: Long): List<Found> {
        val sections = Drawing(map)
        return products.indices.filter { p -> shelves.places[p].any { it.aisle?.id == aisleId } }
            .map { answer(it, isOnlyClose = false, sections, nowMillis) }.sortedBy { it.name.lowercase() }
    }

    /** Words of the query that mean one thing, and how surely each product is meant by them. */
    private class Span(val words: IntRange, val meanings: List<EverydayWords.Meaning>, val grades: ByteArray)

    private class Hit(val product: Int, val aisle: Aisle?, val fit: Fit, val sizeAgrees: Int, val isOnlyClose: Boolean)

    /** How well a name answers the question. The best come first, and those with the same [rank] fit equally well. */
    private enum class Fit(val rank: Int) {
        EXACT(0), IS_IT(1), IS_OF_ITS_KIND(1), IS_A_SORT_OF_IT(1), HAS_THE_WORDS(2), BEGINS_LIKE_IT(3), BEGINS_LIKE_THE_WORDS(4),
        IS_CLOSE_TO_IT(5), IS_CLOSE_TO_THE_WORDS(6),
    }

    /** Splits "heinz red sauce" into "heinz" and "red sauce", and "loo ro" not at all. */
    private fun spans(wanted: Reading): List<Span> {
        val found = ArrayList<Span>()
        var from = 0
        while (from < wanted.shapes.size) {
            val rest = wanted.shapes.drop(from)
            val length = (minOf(EverydayWords.LONGEST, rest.size) downTo 2).firstOrNull { EverydayWords.of(rest.take(it)) != null }
                ?: if (EverydayWords.startingWith(rest).isEmpty()) 1 else rest.size
            found += span(wanted, from until from + length)
            from += length
        }
        return found
    }

    private fun span(wanted: Reading, at: IntRange): Span {
        val shapes = wanted.shapes.slice(at)
        val isUnfinished = at.last == wanted.shapes.lastIndex
        val meaning = EverydayWords.of(shapes)
        val grades = ByteArray(products.size)
        fun atLeast(product: Int, grade: Byte) {
            if (grades[product] < grade) grades[product] = grade
        }
        val inAll = at.map { wordGrades(wanted.words[it], wanted.shapes[it]) }
        for (p in products.indices) atLeast(p, inAll.minOf { it[p] })
        if (meaning != null) forEachMeant(meaning, ::atLeast)
        val begun = if (meaning == null && isUnfinished) EverydayWords.startingWith(shapes) else emptyList()
        for (other in begun) forEachMeant(other) { p, _ -> atLeast(p, START) }
        return Span(at, listOfNotNull(meaning), grades)
    }

    private fun wordGrades(word: String, shape: String): ByteArray {
        val grades = ByteArray(products.size)
        val letters = Reading.signatureOf(shape)
        val plain = Reading.withoutLookalikes(word)
        for (other in words) {
            val grade = when {
                other.shape == shape || other.raw == word -> WORD
                other.shape.startsWith(shape) || other.raw.startsWith(word) || other.shape.startsWith(plain) -> START
                Integer.bitCount(letters and other.letters.inv()) <= 2 && isSlip(word, shape, other) -> SLIP
                else -> continue
            }
            for (p in other.inProducts) if (grades[p] < grade) grades[p] = grade
        }
        return grades
    }

    /** A letter or two away, or from the start of a longer word when the user is still typing. */
    private fun isSlip(word: String, shape: String, other: Word): Boolean =
        names.isSlip(word, other.raw) || shape.length >= LONG_ENOUGH_TO_BEGIN && other.shape.length > shape.length &&
            ProductNames.distance(shape, other.shape.take(shape.length), 1) != null

    /** Labels count when they are of the kind that was asked for: a "bap" can be a roll, but not a kitchen roll. */
    private fun forEachMeant(meaning: EverydayWords.Meaning, mark: (product: Int, grade: Byte) -> Unit) {
        for (name in meaning.names + meaning.brands) for (p in withShape[name[0]].orEmpty()) {
            val product = products[p]
            val isKind = meaning.kind == null || product.readings[0].kind == null || product.readings[0].kind == meaning.kind
            if (isKind && product.readings.any { it.shapes.windowed(name.size).any(name::equals) }) mark(p, WORD)
        }
        for (label in meaning.kinds) for (p in ofKind[label].orEmpty()) mark(p, KIND)
        if (meaning.category != null) for (p in products.indices) if (products[p].readings[0].category == meaning.category) mark(p, KIND)
    }

    private val readings = HashMap<List<String>, Reading>()

    private fun read(words: List<String>): Reading = readings.getOrPut(words) { names.read(words.joinToString(" ")) }

    /**
     * Best first. Of things that fit equally well, those come first that stand where most of them do: whoever asks for tea wants
     * the shelf of teas, not the one that is on offer by the till. After that it goes by when they were last seen.
     */
    private fun ranked(wanted: Reading, spans: List<Span>, isWithSlips: Boolean): List<Hit> {
        val lowest = if (isWithSlips) SLIP else START
        val hits = products.indices.filter { p -> spans.all { it.grades[p] >= lowest } }.map { p ->
            val grade = spans.minOf { it.grades[p] }
            val fit = fit(wanted, spans, p, grade)
            val isOnlyClose = grade == SLIP || isAnotherThing(wanted, spans, products[p].readings[0], fit)
            Hit(p, shelves.places[p][0].aisle, fit, sizeAgrees(wanted, products[p]), isOnlyClose)
        }
        val alike = hits.groupingBy { it.fit.rank to it.aisle }.eachCount()
        return hits.sortedWith(
            compareBy<Hit>({ it.fit.rank }, { it.isOnlyClose }, { it.aisle == null }, { -it.sizeAgrees }, { -alike.getValue(it.fit.rank to it.aisle) }, { it.fit })
                .thenByDescending { shelves.places[it.product][0].lastSeenAtMillis }.thenByDescending { shelves.times[it.product] },
        )
    }

    /**
     * "Gin" is no "Ginsters Cornish Pasty", and nobody who asks for "oranges" wants orange squash. Whoever is still typing gets
     * them all the same, but not as if that had been asked for.
     */
    private fun isAnotherThing(wanted: Reading, spans: List<Span>, product: Reading, fit: Fit): Boolean {
        if (wanted.category == null || product.category == wanted.category) return false
        if (spans.any { span -> span.meanings.any { product.kind in it.kinds } }) return false
        // Tinned pineapple is pineapple, but tomato soup is no tomato.
        if (product.category in KEPT && (product.kind == null || product.kind in KEPT_KINDS[wanted.category].orEmpty())) return false
        val isTaste = product.category == null && wanted.words.any { it.endsWith("s") && it !in product.words }
        return fit == Fit.BEGINS_LIKE_THE_WORDS || fit == Fit.HAS_THE_WORDS && (product.category != null || isTaste)
    }

    /** Products whose label was only read as far as "Good Pantry Cooked H". */
    private fun cutOff(wanted: Reading): List<Hit> = products.indices
        .filter { products[it].readings[0].shapes.size == wanted.shapes.size && names.isCutOff(products[it].readings[0], wanted) }
        .map { Hit(it, shelves.places[it][0].aisle, Fit.IS_CLOSE_TO_IT, sizeAgrees = 0, isOnlyClose = true) }

    private fun fit(wanted: Reading, spans: List<Span>, p: Int, grade: Byte): Fit {
        val isExact = products[p].readings.any { it.shapes.size == wanted.shapes.size && it.shapes.toSet() == wanted.shapes.toSet() }
        return when {
            isExact -> Fit.EXACT
            grade == KIND -> if (EverydayWords.isNamedIn(products[p].readings[0])) Fit.IS_A_SORT_OF_IT else Fit.IS_OF_ITS_KIND
            isWhatIsAsked(wanted, spans, p) -> if (grade == WORD) Fit.IS_IT else if (grade == START) Fit.BEGINS_LIKE_IT else Fit.IS_CLOSE_TO_IT
            else -> if (grade == WORD) Fit.HAS_THE_WORDS else if (grade == START) Fit.BEGINS_LIKE_THE_WORDS else Fit.IS_CLOSE_TO_THE_WORDS
        }
    }

    /** Whether it is that thing, or only has it in its name as "Butter Beans" have butter. Unfinished words are taken as finished. */
    private fun isWhatIsAsked(wanted: Reading, spans: List<Span>, p: Int): Boolean {
        val product = products[p].readings[0]
        val asked = spans.filter { it.grades[p] != KIND }.flatMap { span ->
            // None when the label calls it something else, which only counts when it is the same thing.
            span.words.mapNotNull { meantBy(wanted.words[it], wanted.shapes[it], product) }.takeIf { it.size == span.words.count() }.orEmpty()
        }.distinct().sorted()
        if (asked.isEmpty()) return true
        // "Apples" are fruit, but "Apple" alone could be the taste of anything.
        val isPlural = wanted.words.any { it.endsWith("s") }
        val inOrder = read(asked.map { product.words[it].let { word -> if (isPlural && !word.endsWith("s")) word + "s" else word } })
        return Locator.stands(inOrder, inOrder.category, product, null)
    }

    /** The place in the label of the word that was typed, begun or misspelt. */
    private fun meantBy(word: String, shape: String, product: Reading): Int? = product.shapes.indexOf(shape).takeIf { it >= 0 }
        ?: product.words.indices.firstOrNull { product.shapes[it].startsWith(shape) || product.words[it].startsWith(word) }
        ?: product.words.indices.firstOrNull { names.isSlip(word, product.words[it]) }

    private fun sizeAgrees(wanted: Reading, product: ProductNames.Product): Int =
        product.readings.maxOf { reading -> (if (wanted.size != null && wanted.size == reading.size) 1 else 0) + wanted.numbers.count { it in reading.numbers } }

    private fun answer(p: Int, isOnlyClose: Boolean, sections: Drawing, nowMillis: Long): Found {
        val product = products[p]
        val places = shelves.places[p].map { place ->
            SeenPlace(
                place.aisle, sections.of(p, place), shelves.namesBeside(p, place), place.lastSeenAtMillis,
                shelves.mayHaveMoved(p, place, nowMillis),
            )
        }
        return Found(product.key, product.name, places[0], places.drop(1), product.readings.mapTo(LinkedHashSet()) { it.key }, isOnlyClose)
    }

    /** Finds products on the drawing, which has each of them once and leaves out what was not seen for long. */
    private inner class Drawing(map: StoreMap) {
        private val sectionOf by lazy {
            HashMap<String, MapSection>().apply { for (section in map.sections) for (product in section.products) for (key in product.itemKeys) put(key, section) }
        }

        fun of(product: Int, place: SeenPlaces.Place): String? {
            fun drawnIn(p: Int) = products[p].readings.firstNotNullOfOrNull { sectionOf[it.key] }
                ?.takeIf { it.aisle == null || place.aisle == null || it.aisle == place.aisle }
            drawnIn(product)?.let { return it.id }
            val beside = shelves.besideOf(product, place).mapNotNull(::drawnIn).filter { it.aisle == place.aisle }
            return beside.groupingBy { it.id }.eachCount().maxByOrNull { it.value }?.key
        }
    }

    /** Where things like [wanted] stand: those called the same, then those of its kind, then those of its part of the shop. */
    private inner class Guesses(private val wanted: Reading, private val spans: List<Span>, private val sections: Drawing) {
        private val kinds = spans.last().meanings.flatMapTo(HashSet()) { it.kinds }.apply { wanted.kind?.let(::add) }

        private fun likeness(p: Int): Int {
            val product = products[p].readings[0]
            val isKind = product.kind in kinds
            val isPart = wanted.category != null && product.category == wanted.category
            val isCalledSo = spans.last().grades[p] >= KIND
            if (!isKind && !isPart && !(isCalledSo && wanted.category == null && product.shapes.last() == wanted.shapes.last())) return 0
            val shared = spans.count { it.grades[p] >= KIND }
            return when {
                isCalledSo && (isKind || kinds.isEmpty()) -> CALLED_SO
                isKind -> OF_ITS_KIND
                else -> OF_ITS_PART
            } + shared
        }

        fun best(): List<Guess> {
            val like = products.indices.associateWith(::likeness).filterValues { it > 0 }
            if (like.isEmpty()) return emptyList()
            val closest = like.values.max()
            // Things of its kind say where it is, and then the whole part of the shop would only blur that.
            val telling = like.filterValues { it >= OF_ITS_KIND || closest < OF_ITS_KIND }
            val byAisle = telling.keys.groupBy { shelves.places[it][0].aisle }
            val hasAisles = byAisle.keys.any { it != null }
            val votes = byAisle.filterKeys { it != null || !hasAisles }.mapValues { (_, there) -> there.sumOf(telling::getValue) }
            val most = votes.values.max()
            return votes.filterValues { it * 2 >= most }.entries.sortedByDescending { it.value }.take(MOST_GUESSES).map { (aisle, _) ->
                val there = byAisle.getValue(aisle).sortedWith(compareBy({ -telling.getValue(it) }, { -shelves.times[it] }))
                val section = there.take(ENOUGH_TO_TELL).mapNotNull { sections.of(it, shelves.places[it][0]) }.groupingBy { it }.eachCount().maxByOrNull { it.value }
                Guess(aisle, section?.key, there.map { products[it].name }.distinct().take(2))
            }
        }
    }

    private companion object {
        /** From the second letter on. */
        const val FEWEST_LETTERS = 2
        const val LONG_ENOUGH_TO_BEGIN = 5
        const val MOST_ANSWERS = 20
        const val MOST_GUESSES = 2
        const val ENOUGH_TO_TELL = 30

        /** Fresh food that also comes in tins and out of the freezer. */
        val KEPT = setOf(Category.CANNED, Category.FROZEN)
        val KEPT_KINDS = mapOf(
            Category.PRODUCE to setOf("Tinned fruit", "Tinned vegetables", "Tinned tomatoes", "Frozen vegetables"),
            Category.SEAFOOD to setOf("Tinned fish", "Frozen fish"),
        )

        const val SLIP: Byte = 1
        const val START: Byte = 2
        const val KIND: Byte = 3
        const val WORD: Byte = 4

        const val CALLED_SO = 9
        const val OF_ITS_KIND = 5
        const val OF_ITS_PART = 1
    }
}
