package app.aisle.core.diet

import app.aisle.core.OcrFrame
import app.aisle.core.OcrLine
import kotlin.math.abs

/** Reads the ingredients list out of a photo of a package. */
object LabelText {
    /**
     * Null when no ingredients heading was found. The text keeps the punctuation that was read and never adds a full stop, because
     * [DietChecker] relies on a missing one to notice that a list may go on outside the photo. Statements found away from the list
     * follow it after a blank line, so that their full stop does not make the list look complete.
     */
    fun toFacts(frame: OcrFrame): ProductFacts? {
        val lines = readingOrder(frame.lines.filter { it.text.isNotBlank() }).map(::Line)
        val lists = lines.indices.mapNotNull { i -> lines[i].heading?.let { readList(frame, lines, i, it) } }.filter { it.text.any(Char::isLetter) }
        val list = lists.maxByOrNull { englishShare(it.text) } ?: return null
        val statements = readStatements(lines, list.used.toSet())
        return ProductFacts(
            barcode = null,
            name = "Scanned label",
            ingredientsText = (listOf(list.text) + statements).joinToString("\n\n"),
            source = FactsSource.LABEL_PHOTO,
        )
    }

    private class Line(val source: OcrLine) {
        val text = source.text.trim()
        val box get() = source.box
        val tokens = tokenize(text).map(Misreadings::correct)

        /** Where the list starts on this line, just past the heading. */
        val heading: Int? = tokens.withIndex().firstOrNull { (i, t) -> isHeading(i, t) }?.let { (_, t) ->
            t.end + text.substring(t.end).takeWhile { it in " :;.-–" }.length
        }

        private fun isHeading(i: Int, t: Token): Boolean {
            if (HEADINGS.none { Misreadings.withinOneEdit(Misreadings.shape(t.norm), Misreadings.shape(it)) }) return false
            val followedByColon = text.substring(t.end).trimStart().startsWith(":")
            if (followedByColon) return true
            if (i > 0) return false
            val inCapitals = text.substring(t.start, t.end).none { it.isLowerCase() }
            return tokens.size == 1 || inCapitals || (!tokens[1].startsItem && ',' in text)
        }

        /** Where text that is not part of the list begins, or null. */
        val stop: Int? = tokens.indices.firstOrNull { i -> STOPS.any { startsWith(i, it) } || i == 0 && LINE_START_STOPS.any { startsWith(0, it) } }
            ?.let { tokens[it].start }

        /** Where allergen statements begin. */
        val statements: List<Int> = tokens.indices.filter { i ->
            (i == 0 || tokens[i].sentence != tokens[i - 1].sentence) && STATEMENTS.any { startsWith(i, it) } && !isAdvertising(i)
        }.map { tokens[it].start }

        val endsSentence: Boolean get() = text.endsWith(".")

        private fun startsWith(i: Int, phrase: List<String>) = phrase.indices.all { tokens.getOrNull(i + it)?.norm == phrase[it] }

        /** "Contains 6 servings" and "contains real fruit" are not about allergens. */
        private fun isAdvertising(i: Int): Boolean {
            val rest = text.substring(tokens[i].end)
            return tokens[i].norm in setOf("contains", "contain") && !rest.trimStart().startsWith(":") &&
                IngredientsText(rest, null, photo = true).find(Lexicons.allergens) == null
        }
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
            if (line.heading != null) break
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
        return Listing(if (runsOffTheEdge(frame, used.map { lines[it] })) "${text.trimEnd('.')} …" else text, used)
    }

    /** True when [next] sits right below [previous], or beside it, in the same column. */
    private fun follows(previous: Line, next: Line): Boolean {
        val a = previous.box
        val b = next.box
        val gap = b.top - a.bottom
        if (gap > 2 * a.height) return false
        val beside = abs(b.centerY - a.centerY) < a.height / 2 && b.left >= a.right
        val overlap = minOf(a.right, b.right) - maxOf(a.left, b.left)
        return gap > -a.height * 3 && (beside || overlap > 0 || b.left < a.left)
    }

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
            val parts = arrayListOf(lines[i].text.substring(from, lines[i].stop?.takeIf { it > from } ?: lines[i].text.length).trim())
            while (i + 1 < lines.size && i + 1 !in used && !lines[i].endsSentence && follows(lines[i], lines[i + 1]) &&
                lines[i + 1].stop != 0 && lines[i + 1].statements.isEmpty() && lines[i + 1].heading == null
            ) {
                i++
                parts += lines[i].text.substring(0, lines[i].stop ?: lines[i].text.length).trim()
            }
            out += join(parts)
            i++
        }
        return out
    }

    /** Joins lines, putting words split by a hyphen back together. */
    private fun join(parts: List<String>): String = parts.filter { it.isNotEmpty() }.reduceOrNull { text, next ->
        val head = LAST_PIECE.find(text)?.groupValues?.get(1)
        val tail = FIRST_PIECE.find(next)?.value
        when {
            head == null || tail == null -> "$text $next"
            // "gluten-" and "free" are words of their own; "pea-" and "nut" are too, but together they are a known word.
            !isWord(head + tail) && isWord(head) && isWord(tail) -> text + next
            else -> text.dropLast(1) + next
        }
    }.orEmpty()

    private fun isWord(text: String) = Misreadings.isKnown(normalizeWord(text)) || normalizeWord(text) in setOf("free", "non")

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

    private val HEADINGS = setOf("ingredients", "ingredientes", "ingredienti", "zutaten")

    private val STOPS = phrases(
        """
        nutrition facts, nutrition information, nutritional information, nutritional values, nutrition declaration, typical values, serving size, servings per container, amount per serving
        distributed by, manufactured by, manufactured for, produced by, produced for, packed by, packed for, imported by, dist by, mfd by, mfg by, marketed by
        store in, store at, keep refrigerated, keep frozen, keep in a, keep cool, refrigerate after, best before, best by, use by, sell by, once opened, after opening, storage instructions
        cooking instructions, cooking directions, preparation instructions, net wt, net weight, www, http, https, all rights reserved, questions or comments
        valeurs nutritionnelles, information nutritionnelle, a conserver, conserver, a consommer, informacion nutricional, valores nutricionales, conservar en, consumir preferentemente
        nahrwerte, nahrwertangaben, durchschnittliche nahrwerte, kuhl und trocken, trocken lagern, mindestens haltbar, valori nutrizionali, dichiarazione nutrizionale, conservare in
        da consumarsi
        """,
    )
    private val LINE_START_STOPS = phrases("nutrition, nutritional, directions, preparation, storage, calories, energy, product of, made in usa, made in the usa, made in canada, serving, recyclable, please recycle, visit")
    private val STATEMENTS = phrases(
        """
        contains, contain, may contain, may also contain, allergens, allergen information, allergy advice, allergy information, traces of, made in a facility, made on equipment, made on shared
        manufactured in a, manufactured on, produced in a, produced on, processed in a, processed on, packaged in a, packed in a, not suitable for
        contient, peut contenir, contiene, puede contener, enthalt, kann, puo contenere
        """,
    )
    private val UNFINISHED = Regex("([,;:(\\[\\-]|\\b(and|or|of|with))$", RegexOption.IGNORE_CASE)
    private val LAST_PIECE = Regex("([\\p{L}\\p{M}]+)[-\u2010\u00AD]$")
    private val FIRST_PIECE = Regex("^[\\p{L}\\p{M}]+")
}
