package app.aisle.core.diet

import app.aisle.core.OcrFrame
import app.aisle.core.OcrLine
import kotlin.math.abs

/** Reads the ingredients list out of a photo of a package. */
object LabelText {
    /** The label tags a photo can give. */
    val MARKS = setOf("en:vegetarian")

    /**
     * Null when no ingredients heading was found. The text keeps the punctuation that was read and never adds a full stop, because
     * [DietChecker] relies on a missing one to notice that a list may go on outside the photo. Statements found away from the list
     * follow it after a blank line, so that their full stop does not make the list look complete. Parts of a product with a list of
     * their own are separated the same way.
     */
    fun toFacts(frame: OcrFrame): ProductFacts? {
        val lines = readingOrder(frame.lines.filter { it.text.isNotBlank() }).map(::Line)
        for ((line, next) in lines.zipWithNext()) if (follows(line, next)) {
            line.next = next
            next.previous = line
        }
        val all = lines.indices.mapNotNull { i -> lines[i].heading?.let { readList(frame, lines, i, it) } }.filter { it.text.any(Char::isLetter) }
        if (all.isEmpty()) return null
        val lists = all.filter { englishShare(it.text) >= 0.5 }.ifEmpty { all }
        val statements = readStatements(lines, lists.flatMap { it.used }.toSet())
        return ProductFacts(
            barcode = null,
            name = "Scanned label",
            ingredientsText = (lists.map { it.text } + statements).joinToString("\n\n"),
            source = FactsSource.LABEL_PHOTO,
            labelTags = if (IngredientsText.saysVegetarian(lines.flatMap { it.tokens })) MARKS else emptySet(),
        )
    }

    private class Line(val source: OcrLine) {
        val text = source.text.trim()
        val box get() = source.box
        val tokens = tokenize(text).map(Misreadings::correct)

        /** The lines right above and below in the same column, for phrases broken over two lines. */
        var previous: Line? = null
        var next: Line? = null

        private val headingWord: Int? by lazy(LazyThreadSafetyMode.NONE) { tokens.indices.firstOrNull(::isHeading) }

        /** Where the list starts on this line, just past the heading. */
        val heading: Int? by lazy(LazyThreadSafetyMode.NONE) {
            headingWord?.let { i ->
                val end = tokens[i + explanationAfter(i)].end
                end + text.substring(end).takeWhile { it in " :;.-–)]" }.length
            }
        }

        /** What belongs to the list before this one, without the title in "salt. Sauce ingredients:". */
        val beforeHeading: String get() {
            val before = text.substring(0, tokens[headingWord ?: return text].start)
            return before.substring(0, before.indexOfLast { it in ".,;)]" } + 1)
        }

        private fun isHeading(i: Int): Boolean {
            val t = tokens[i]
            if (HEADINGS.none { Misreadings.withinOneEdit(Misreadings.shape(t.norm), Misreadings.shape(it)) }) return false
            if (hasColonAfter(i) || i == 0 && explanationAfter(i) > 0) return true
            if (i > 0) return false
            val following = tokens.getOrNull(1) ?: next?.tokens?.firstOrNull() ?: return true
            if (following.norm in POINTING && (tokens.size == 1 || !following.startsItem)) return false
            val inCapitals = text.substring(t.start, t.end).none { it.isLowerCase() }
            return tokens.size == 1 || inCapitals || (!following.startsItem && ',' in text)
        }

        private fun hasColonAfter(i: Int) = text.substring(tokens[i].end).trimStart(' ', ')', ']').startsWith(":")

        /** The number of words in a remark such as "(allergens in bold):" between the heading and the list. */
        private fun explanationAfter(i: Int): Int {
            val words = tokens.drop(i + 1).takeWhile { it.norm in EXPLAINING }.size
            val last = (i + words downTo i + 1).firstOrNull(::hasColonAfter)
            return if (last != null) last - i else if (words == 1 && tokens.size == i + 2 && tokens[i + 1].norm == "list") 1 else 0
        }

        /** Where text that is not part of the list begins, or null. */
        val stop: Int? by lazy(LazyThreadSafetyMode.NONE) {
            tokens.indices.firstOrNull { i -> STOPS.any { startsWith(i, it) } || startsSentence(i) && STATEMENTS.none { startsWith(i, it) } && SENTENCE_START_STOPS.any { startsWith(i, it) } }?.let { tokens[it].start }
        }

        /** Where allergen statements begin. */
        val statements: List<Int> by lazy(LazyThreadSafetyMode.NONE) {
            tokens.indices.filter { i ->
                (WARNINGS.any { startsWith(i, it) } || startsSentence(i) && STATEMENTS.any { startsWith(i, it) }) && !(i == 0 && previous?.tokens?.lastOrNull()?.norm in GOES_ON)
            }.map { tokens[it].start }
        }

        val endsSentence: Boolean get() = text.endsWith(".")

        private fun startsSentence(i: Int) = i == 0 || tokens[i].sentence != tokens[i - 1].sentence

        private fun startsWith(i: Int, phrase: List<String>) =
            phrase.indices.all { (tokens.getOrNull(i + it) ?: next?.tokens?.getOrNull(i + it - tokens.size))?.norm == phrase[it] }
    }

    private class Listing(val text: String, val used: List<Int>)

    private fun readList(frame: OcrFrame, lines: List<Line>, start: Int, from: Int): Listing {
        val used = arrayListOf(start)
        val parts = ArrayList<String>()
        val first = lines[start]
        val firstStop = first.stop?.takeIf { it >= from }
        parts += first.text.substring(from, firstStop ?: first.text.length).trim()
        var stopped = firstStop != null
        var i = start + 1
        while (!stopped && i < lines.size) {
            val line = lines[i]
            if (line.heading != null) {
                if (follows(lines[used.last()], line)) parts += line.beforeHeading.trim()
                break
            }
            // Only a list that is clearly unfinished goes on in another column. Unrelated text could end in a full stop and hide the gap.
            val previous = lines[used.last()]
            if (!follows(previous, line) && !(line.box.top < previous.box.top && UNFINISHED.containsMatchIn(parts.last()))) break
            val stop = line.stop
            if (stop == 0) break
            parts += line.text.substring(0, stop ?: line.text.length).trim()
            used += i
            stopped = stop != null
            i++
        }
        val text = join(parts)
        val read = used.map { lines[it] }
        val isIncomplete = runsOffTheEdge(frame, read) || skipsALine(read, isHeadingAlone = parts.first().isEmpty())
        return Listing(if (isIncomplete) unfinished(text) else text, used)
    }

    /** True when [next] sits right below [previous], or beside it, in the same column. */
    private fun follows(previous: Line, next: Line): Boolean {
        val a = previous.box
        val b = next.box
        val gap = b.top - a.bottom
        if (gap > 2 * a.height) return false
        val overlap = minOf(a.right, b.right) - maxOf(a.left, b.left)
        return gap > -a.height * 3 && (isBeside(previous, next) || overlap > 0 || b.left < a.left)
    }

    private fun isBeside(previous: Line, next: Line): Boolean {
        val a = previous.box
        val b = next.box
        return abs(b.centerY - a.centerY) < a.height / 2 && b.left >= a.right
    }

    /**
     * True when two lines are so much further apart than the others that one between them was probably not read. A tilted photo moves the tops of long
     * lines or their bottoms, but not both. Packs leave a space of their own under a heading, after a full stop and before an allergy statement.
     */
    private fun skipsALine(read: List<Line>, isHeadingAlone: Boolean = false): Boolean {
        val rows = read.filterIndexed { i, line -> i == 0 || !isBeside(read[i - 1], line) }
        val pairs = rows.zipWithNext().filter { (a, b) -> b.box.top > a.box.top && b.box.bottom > a.box.bottom }
        fun isHeading(line: Line) = isHeadingAlone && line === read[0]
        val height = rows.map { it.box.height }.sorted()[rows.size / 2]
        fun step(edge: (Line) -> Int): Double {
            val steps = pairs.filterNot { isHeading(it.first) }.map { (a, b) -> edge(b) - edge(a) }.sorted()
            val median = steps.getOrNull((steps.size - 1) / 2)?.toDouble() ?: Double.MAX_VALUE
            return if (steps.size < 3) minOf(median, 1.3 * height) else median
        }
        val topStep = step { it.box.top }
        val bottomStep = step { it.box.bottom }
        return pairs.any { (a, b) ->
            val limit = if (isHeading(a)) 1.85 else 1.6
            val isParagraph = a.endsSentence && !b.text.first().isLowerCase() || b.statements.firstOrNull() == 0 && !UNFINISHED.containsMatchIn(a.text)
            !isParagraph && b.box.top - a.box.top >= limit * topStep && b.box.bottom - a.box.bottom >= limit * bottomStep
        }
    }

    private fun unfinished(text: String) = "${text.trimEnd('.')} …"

    /** Several lines touching the same side of the photo, at least one of them ending in a piece of a word there. */
    private fun runsOffTheEdge(frame: OcrFrame, lines: List<Line>): Boolean {
        val margin = frame.width / 200
        fun cut(touching: List<Line>, word: (Line) -> Token?) =
            touching.size >= 2 && touching.any { l -> word(l)?.let { it.isWord && !Misreadings.isKnown(it.norm) } == true }
        return cut(lines.filter { it.box.right >= frame.width - margin && !it.text.endsWith("-") }) { it.tokens.lastOrNull() } ||
            cut(lines.filter { it.box.left <= margin }) { it.tokens.firstOrNull() }
    }

    private fun readStatements(lines: List<Line>, used: Set<Int>): List<String> {
        val out = ArrayList<String>()
        var i = 0
        while (i < lines.size) {
            val from = lines[i].statements.firstOrNull { i !in used || lines[i].stop?.let { stop -> it > stop } == true }
            if (from == null) {
                i++
                continue
            }
            val first = i
            val parts = arrayListOf(lines[i].text.substring(from, lines[i].stop?.takeIf { it > from } ?: lines[i].text.length).trim())
            while (i + 1 < lines.size && i + 1 !in used && !lines[i].endsSentence && follows(lines[i], lines[i + 1]) &&
                lines[i + 1].stop != 0 && lines[i + 1].statements.isEmpty() && lines[i + 1].heading == null
            ) {
                i++
                parts += lines[i].text.substring(0, lines[i].stop ?: lines[i].text.length).trim()
            }
            join(parts).takeIf(::isAboutFood)?.let { out += if (skipsALine(lines.subList(first, i + 1))) unfinished(it) else it }
            i++
        }
        return out
    }

    /** "Contains 6 servings", "packed in a protective atmosphere" and "not suitable for home freezing" are not. */
    private fun isAboutFood(statement: String): Boolean {
        val words = tokenize(statement).map { it.norm }
        return words.firstOrNull() == "may" || CONTAINS_COLON.containsMatchIn(statement) || words.any { w -> ALLERGY.any { w.startsWith(it) } } ||
            IngredientsText(statement, null, photo = true).find(Lexicons.all + Lexicons.notVegetarian + Lexicons.notVegan) != null
    }

    /** Joins lines, putting words split by a hyphen back together. */
    private fun join(parts: List<String>): String = parts.filter { it.isNotEmpty() }.reduceOrNull { text, next ->
        val head = LAST_PIECE.find(text)?.groupValues?.get(1)
        val tail = FIRST_PIECE.find(next)?.value
        when {
            head == null || tail == null -> "$text $next"
            tail.lowercase() in SECOND_HALVES -> text + next
            // "wheat-" and "rice" are words of their own; "pea-" and "nut" are too, but together they are a known word.
            !isWord(head + tail) && isWord(head) && isWord(tail) -> text + next
            else -> text.dropLast(1) + next
        }
    }.orEmpty()

    private fun isWord(text: String) = Misreadings.isKnown(normalizeWord(text))

    private fun englishShare(text: String): Double {
        val words = tokenize(text).filter { it.isWord && it.norm.length > 1 }
        return if (words.isEmpty()) 0.0 else words.count { Vocabulary.isEnglish(it.norm) }.toDouble() / words.size
    }

    // Reading order

    /** Top to bottom, except that text set in columns is read one column at a time. */
    private fun readingOrder(lines: List<OcrLine>): List<OcrLine> {
        if (lines.size < 2) return lines
        val rows = rows(lines)
        for (size in rows.size downTo 2) for (start in 0..rows.size - size) {
            val block = rows.subList(start, start + size).flatten()
            val (left, right) = splitAtGutter(block) ?: continue
            return readingOrder(rows.take(start).flatten()) + readingOrder(left) + readingOrder(right) + readingOrder(rows.drop(start + size).flatten())
        }
        return rows.flatten()
    }

    private fun rows(lines: List<OcrLine>): List<List<OcrLine>> {
        val rows = ArrayList<MutableList<OcrLine>>()
        for (line in lines.sortedBy { it.box.centerY }) {
            val row = rows.lastOrNull()
            if (row != null && line.box.centerY - row.last().box.centerY < minOf(line.box.height, row.last().box.height) / 2) row += line
            else rows += mutableListOf(line)
        }
        return rows.map { row -> row.sortedBy { it.box.left } }
    }

    /** Splits at an empty vertical strip clearly wider than a word gap, when both sides have several lines. */
    private fun splitAtGutter(block: List<OcrLine>): Pair<List<OcrLine>, List<OcrLine>>? {
        val height = block.map { it.box.height }.sorted()[block.size / 2]
        val byLeft = block.sortedBy { it.box.left }
        var right = byLeft.first().box.right
        for (i in 1 until byLeft.size) {
            if ((byLeft[i].box.left - right) * 2 >= height * 3 && i >= 2 && byLeft.size - i >= 2) return byLeft.take(i) to byLeft.drop(i)
            right = maxOf(right, byLeft[i].box.right)
        }
        return null
    }

    private fun phrases(text: String): List<List<String>> = text.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }.map { it.split(' ') }

    private val HEADINGS = setOf("ingredients", "ingredientes", "ingredienti", "zutaten", "ingredienten", "ingredienser", "comhabhair", "skladniki")

    /** Follow the word in "see ingredients in bold", which is not a heading. */
    private val POINTING = setOf("in", "highlighted", "shown", "listed", "marked", "printed", "above", "below", "that", "which")
    private val EXPLAINING = setOf("list", "allergens", "allergen", "are", "in", "bold", "capitals", "caps", "shown", "highlighted", "listed", "marked", "descending", "order", "of", "weight")

    private val STOPS = phrases(
        """
        nutrition facts, nutrition information, nutritional information, nutritional values, nutrition declaration, typical values, serving size, servings per container, amount per serving
        dietary advice, dietary information, average values, average nutritional values, not suitable for home freezing, not suitable for freezing, not suitable for microwave, not suitable for children, country of origin
        packaged in a protective, packed in a protective, consume within, eat within, use within, cooking guidelines, drained weight, customer care, customer careline, customer services
        distributed by, manufactured by, manufactured for, produced by, produced for, packed by, packed for, imported by, dist by, mfd by, mfg by, marketed by
        store in, store at, keep refrigerated, keep frozen, keep in a, keep cool, refrigerate after, best before, best by, use by, sell by, once opened, after opening, storage instructions
        cooking instructions, cooking directions, preparation instructions, net wt, net weight, www, http, https, all rights reserved, questions or comments
        valeurs nutritionnelles, information nutritionnelle, a conserver, conserver, a consommer, informacion nutricional, valores nutricionales, conservar en, consumir preferentemente
        nahrwerte, nahrwertangaben, durchschnittliche nahrwerte, kuhl und trocken, trocken lagern, mindestens haltbar, valori nutrizionali, dichiarazione nutrizionale, conservare in
        da consumarsi
        """,
    )
    private val SENTENCE_START_STOPS = phrases(
        """
        nutrition, nutritional, directions, preparation, storage, calories, energy, product of, produce of, made in usa, made in the usa, made in canada, serving, serves, recyclable, please recycle, visit
        suitable for, produced in the, produced in northern, produced in ireland, produced in great, produced in england, produced in scotland, produced in wales
        made in the, made in northern, made in ireland, made in great, made in england, made in scotland, made in wales, made in britain
        oven, oven cook, microwave, to cook, to microwave, cook from, cooking, defrost, best served, for best before, freeze by, freeze on, recycle, recycling, caution, safety, warning, quality guarantee
        tesco, asda, sainsbury, sainsburys, marks and spencer, morrisons, wm morrison, aldi, lidl, waitrose, iceland foods, dunnes stores, musgrave
        """,
    )
    private val STATEMENTS = phrases(
        """
        contains, contain, warning contains, caution contains, allergens, allergen information, allergen advice, allergen warning, allergy advice, allergy information, allergy warning, traces of, made in a facility, made on equipment, made on shared
        manufactured in a, manufactured on, produced in a, produced on, processed in a, processed on, packaged in a, packed in a, prepared in a, baked in a
        contient, peut contenir, contiene, puede contener, enthalt, kann, puo contenere
        """,
    )
    /** Count wherever they are in a sentence. */
    private val WARNINGS = phrases(
        """
        may contain, may also contain, not suitable for, unsuitable for, cannot guarantee, cannot be guaranteed, not guaranteed, also handles, also handle, also uses, also use, also processes, also produces, also packs
        """,
    )

    /** The first half of a phrase whose second half, on the next line, does not start a statement of its own. */
    private val GOES_ON = setOf("may", "also", "not", "can", "might", "could")
    private val ALLERGY = listOf("allerg", "intoleran", "coeliac", "guarantee")
    private val CONTAINS_COLON = Regex("^contains?\\s*:", RegexOption.IGNORE_CASE)
    private val UNFINISHED = Regex("([,;:(\\[\\-]|\\b(and|or|of|with))$", RegexOption.IGNORE_CASE)
    /** Words that keep their hyphen: "gluten-free", "plant-based". */
    private val SECOND_HALVES = setOf("free", "based", "style", "reduced", "fat")
    private val LAST_PIECE = Regex("([\\p{L}\\p{M}]+)[-\u2010\u00AD]$")
    private val FIRST_PIECE = Regex("^[\\p{L}\\p{M}]+")
}
