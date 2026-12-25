package app.aisle.core.shelf

import app.aisle.core.Dimension
import app.aisle.core.MultiBuy
import app.aisle.core.OcrBox
import app.aisle.core.PackSize
import app.aisle.core.SizeUnit
import app.aisle.core.UnitPrice
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong

/** How a price was printed, from the most to the least certain way of reading it. */
internal enum class PriceForm {
    /** "7.49", "7,49 €" */
    POINT,

    /** "75p", "99¢" */
    CENTS,

    /** Large units with smaller raised cents next to them. */
    RAISED,

    /** "$358": a currency sign shows it is a price, the point was lost. */
    SIGNED,

    /** "$5": might be a round price, might have lost its cents. */
    WHOLE,

    /** "1099": a large number that is only a price if the rest of the tag says so. */
    BARE,
}

internal class Amount(
    val cents: Long,
    val form: PriceForm,
    val words: List<Word>,
    val multiBuy: MultiBuy? = null,
) {
    val place: Place = words.map { it.place }.reduce(Place::plus)
    val box: OcrBox = words.map { it.box }.reduce(OcrBox::plus)
    val height: Double = words.maxOf { it.place.height }
}

/**
 * A size as printed. [afterDash] is the size with a case count such as "6-" left out, [shifted] are other ways to read
 * it when the recognizer may have dropped a point. Neither may be used unless the rest of the tag confirms it.
 */
internal class SizeReading(val printed: PackSize?, val afterDash: PackSize?, val shifted: List<PackSize>, val words: List<Word>) {
    val place: Place = words.map { it.place }.reduce(Place::plus)
}

/** A printed price per unit. [printed] is null when the text alone does not settle it; [shifted] are the other readings. */
internal class UnitReading(
    val printed: UnitPrice?,
    val shifted: List<UnitPrice>,
    val words: List<Word>,
    val centsPerUnknownUnit: Double? = null,
) {
    val place: Place = words.map { it.place }.reduce(Place::plus)
}

internal class SaveReading(val cents: Long, val words: List<Word>)

internal enum class Label { MEMBER, SALE, REGULAR, EACH }

internal class LabelReading(val label: Label, val words: List<Word>, val line: List<Word> = words) {
    val place: Place = words.map { it.place }.reduce(Place::plus)
}

/** Finds everything on the page that carries a number with a meaning, and the words that explain it. */
internal class TagAmounts(private val page: TagPage) {
    private val used = HashSet<Word>()
    val unitPrices: List<UnitReading> = findUnitPrices()
    val saves: List<SaveReading> = findSaves()
    val sizes: List<SizeReading> = withoutDoubtfulCaseCounts(findSizes())
    val prices: List<Amount> = findMultiBuys() + findPrices()
    val labels: List<LabelReading> = findLabels()

    // --- unit prices -------------------------------------------------------------------------------------------

    private fun findUnitPrices(): List<UnitReading> {
        val out = mutableListOf<UnitReading>()
        for (line in page.lines) {
            for ((i, word) in line.withIndex()) {
                val (gluedAmount, rest) = perPattern.matchEntire(word.upper)?.destructured ?: continue
                if (rest.isEmpty() && i + 1 < line.size && line[i + 1].place.left - word.place.right > word.place.height * 2) continue
                val following = line.drop(i + 1).takeWhile { it.place.left - word.place.right < word.place.height * 6 }.take(2)
                val (unit, unitWords) = perUnit(rest, following)
                val label = listOf(word) + unitWords
                val previous = line.getOrNull(i - 1)?.takeIf { it.digits > 0 && word.place.left - it.place.right < it.place.height * 2.5 }
                val amount = when {
                    gluedAmount.isNotEmpty() -> rawAmount(gluedAmount, listOf(word))
                    previous != null -> amountBefore(line, i)
                    else -> amountNear(label)
                } ?: continue
                used += amount.words
                used += label
                out += reading(amount, unit, (amount.words + label).distinct())
            }
            // Only prices per unit have fractions of a cent, so "89.9¢" is one even when "per ounce" was too small to read.
            for (word in line.filter { it !in used && fractionalCents.matches(it.text) }) {
                used += word
                out += UnitReading(null, emptyList(), listOf(word), centsPerUnknownUnit = word.text.dropLast(1).replace(',', '.').toDouble())
            }
            for (i in line.indices.filter { '/' in line[it].text && line[it] !in used }) {
                val words = line.subList(max(0, i - 2), min(line.size, i + 3)).filter { it !in used }
                val printed = SizeParser.parseUnitPrice(words.joinToString(" ") { it.text }) ?: continue
                used += words
                out += UnitReading(printed, emptyList(), words)
            }
        }
        return out
    }

    private class RawAmount(val digits: String, val dollars: Boolean, val cents: Boolean, val words: List<Word>)

    private fun rawAmount(words: List<Word>): RawAmount? = rawAmount(words.joinToString("") { it.text }, words)

    private fun rawAmount(text: String, words: List<Word>): RawAmount? {
        val m = rawAmountPattern.matchEntire(text) ?: return null
        val digits = m.groupValues[2].replace('O', '0').replace('o', '0').replace(',', '.')
        if (digits.none { it.isDigit() }) return null
        val tail = m.groupValues[3]
        return RawAmount(digits, m.groupValues[1].isNotEmpty() || tail in listOf("€", "$", "£"), tail.isNotEmpty() && tail !in listOf("€", "$", "£"), words)
    }

    private fun amountBefore(line: List<Word>, per: Int): RawAmount? {
        val previous = line[per - 1]
        val pair = line.getOrNull(per - 2)?.takeIf { previous.place.left - it.place.right < it.place.height * 0.6 }
        return pair?.let { rawAmount(listOf(it, previous)) } ?: rawAmount(listOf(previous))
    }

    /** The amount stands above "per CT", or to the left when "UNIT PRICE" is stacked on top of "PER OZ". */
    private fun amountNear(label: List<Word>): RawAmount? {
        val place = label.map { it.place }.reduce(Place::plus)
        val size = place.height
        val title = page.phrases.firstOrNull {
            unitPriceTitle.containsMatchIn(it.text.uppercase()) && it.place.overlapX(place) > 0 &&
                place.top - it.place.bottom in -size..size * 1.2
        }
        val candidates = page.words.filter { it !in label && it.digits > 0 && it !in used }.mapNotNull { w -> rawAmount(listOf(w)) }
        fun at(a: RawAmount) = a.words.first().place
        val above = candidates.filter { at(it).overlapX(place) > 0 && place.top - at(it).bottom in -size..size * 1.8 }.maxByOrNull { at(it).bottom }
        if (title == null || (above != null && at(above).centerY > title.place.bottom)) return above
        val block = place + title.place
        return candidates.filter { block.left - at(it).right in 0.0..block.height * 4 && at(it).overlapY(block) > size * 0.5 }
            .maxByOrNull { at(it).right }
    }

    private fun perUnit(rest: String, following: List<Word>): Pair<UnitPrice?, List<Word>> {
        for (count in 0..following.size) {
            val words = following.take(count)
            val text = (listOf(rest) + words.map { it.upper }).joinToString(" ").trim().replace(Regex("^[IL](?=00)"), "1")
            val m = perUnitPattern.matchEntire(text) ?: continue
            val per = m.groupValues[1].toDoubleOrNull() ?: 1.0
            val (unit, factor) = perUnitOf(m.groupValues[2]) ?: continue
            if (count < following.size && m.groupValues[2] == "FL") continue
            return UnitPrice(0.0, unit, per * factor) to words
        }
        return null to emptyList()
    }

    private fun perUnitOf(text: String): Pair<SizeUnit, Double>? = when {
        Regex("F.*").matches(text) -> SizeUnit.FL_OZ to 1.0
        Regex("W?[0OQ][Z2]?|W[0O].*|[0O]UN.*").matches(text) -> SizeUnit.OZ to 1.0
        text == "CL" -> SizeUnit.ML to 10.0
        Regex("C[A-Z0-9]?|COUNT|EA|EACH|ROLL|SHEETS?|TABLETS?").matches(text) -> SizeUnit.COUNT to 1.0
        Regex("LB|L8|1B|POUND").matches(text) -> SizeUnit.LB to 1.0
        text.startsWith("K") -> SizeUnit.KG to 1.0
        text.startsWith("GAL") -> SizeUnit.GAL to 1.0
        Regex("G|GM|GR|GRAMS?").matches(text) -> SizeUnit.G to 1.0
        text.startsWith("M") -> SizeUnit.ML to 1.0
        Regex("PT|PINT").matches(text) -> SizeUnit.PT to 1.0
        Regex("QT|QUART").matches(text) -> SizeUnit.QT to 1.0
        Regex("L|LT|LTR|LIT(RE|ER)").matches(text) -> SizeUnit.L to 1.0
        else -> null
    }

    private fun reading(amount: RawAmount, unit: UnitPrice?, words: List<Word>): UnitReading {
        val value = amount.digits.toDoubleOrNull()
        val point = amount.digits.indexOf('.')
        val decimals = if (point < 0) 0 else amount.digits.length - point - 1
        val printed: Double? = when {
            value == null || value <= 0 -> null
            amount.cents -> value.takeIf { point >= 0 || amount.digits.length <= 2 }
            point >= 0 && (amount.dollars || decimals >= 2) -> value * 100
            point >= 0 -> value
            else -> null
        }
        val bare = amount.digits.replace(".", "")
        val shifted = if (value == null || (point >= 0 && amount.dollars)) emptyList() else {
            // "$1665" is $16.65; "312¢" is 31.2¢; "3124" may be "31.2¢" with the sign read as a digit.
            (0..3).map { bare.toDouble() / 10.0.pow(it) * if (amount.dollars) 100 else 1 } +
                (if (amount.dollars) emptyList() else (0..3).map { bare.toDouble() / 10.0.pow(it) * 100 }) +
                (if (amount.cents || amount.dollars || bare.length < 3) emptyList() else (0..2).map { bare.dropLast(1).toDouble() / 10.0.pow(it) })
        }
        val per = unit ?: UnitPrice(0.0, SizeUnit.OZ)
        return UnitReading(
            printed = printed?.takeIf { unit != null }?.let { per.copy(cents = it) },
            shifted = if (unit == null) emptyList() else shifted.filter { it > 0 && it != printed }.distinct().map { per.copy(cents = it) },
            words = words,
        )
    }

    // --- savings, sizes ----------------------------------------------------------------------------------------

    private fun findSaves(): List<SaveReading> = page.lines.flatMap { line ->
        val out = mutableListOf<SaveReading>()
        for ((i, word) in line.withIndex()) {
            val glued = Regex("SAVES?[$€£S]?(\\d+(?:[.,]\\d+)?)([¢CEP])?").matchEntire(word.upper)
            if (glued == null && !Regex("SAVES?|SAVINGS?|SPARE|ECONOMISEZ").matches(word.upper)) continue
            val words = listOf(word) + if (glued != null) emptyList() else line.drop(i + 1).take(1)
            used += words
            val text = glued?.let { it.groupValues[1] + it.groupValues[2] } ?: words.last().upper.takeIf { words.size > 1 } ?: continue
            val m = Regex("[$€£S]{0,2}([\\dLIO]+)(?:[.,](\\d{1,2}))?([¢CEP])?").matchEntire(text) ?: continue
            val whole = m.groupValues[1].replace('L', '1').replace('I', '1').replace('O', '0').toLongOrNull() ?: continue
            val cents = when {
                m.groupValues[2].isNotEmpty() -> whole * 100 + m.groupValues[2].padEnd(2, '0').toLong()
                m.groupValues[3].isNotEmpty() || whole >= 100 -> whole
                else -> whole * 100
            }
            out += SaveReading(cents, words)
        }
        out
    }

    private fun findSizes(): List<SizeReading> {
        val out = mutableListOf<SizeReading>()
        for (line in page.lines) {
            val isPackage = line.any { Regex("N[E3]T.?|WT\\.?|NETWT.*").matches(it.upper) } || line.any { it.text.startsWith("(") }
            if (isPackage) continue
            for (j in line.indices) {
                if (line[j] in used || !sizeUnitEnd.containsMatchIn(SizeParser.normalize(unitText(line, j)))) continue
                val from = max(0, j - 4)
                val words = line.subList(from, j + 1).takeLastWhile { it !in used }
                val text = words.joinToString(" ") { it.text }
                val m = rawSizePattern.find(SizeParser.normalize(text)) ?: continue
                val printed = SizeParser.all(text).lastOrNull()
                val tail = words.takeLast(if (words.last().digits > 0 && words.last().letters > 0 && words.last().upper != "0Z") 1 else if (words.last().upper == "OZ" && words.size > 2 && words[words.size - 2].upper.startsWith("FL")) 3 else 2)
                val amount = m.groupValues[2].substringAfterLast('-')
                val afterDash = SizeParser.all("$amount ${m.groupValues[3]}").singleOrNull()
                if (printed == null && afterDash == null) continue
                used += tail
                out += SizeReading(printed, afterDash.takeIf { it != printed }, shiftedSizes(amount, m.groupValues[3]), tail)
            }
        }
        return out
    }

    private fun unitText(line: List<Word>, j: Int): String =
        if (line[j].digits > 0 && line[j].letters > 1) line[j].text else (line.getOrNull(j - 1)?.text ?: "") + " " + line[j].text

    /**
     * When other tags in the photo print sizes as "3 1-2.4 OZ", a "31.4 OZ" is most likely "3 1-.4 OZ" with the dash
     * lost, and a "3 1-24 OZ" may well have lost its point. Such sizes count only if the unit price confirms them.
     */
    private fun withoutDoubtfulCaseCounts(found: List<SizeReading>): List<SizeReading> {
        val counted = page.lines.flatMap { line -> caseCounted.findAll(line.joinToString(" ") { it.text }) }
        val common = counted.groupingBy { it.groupValues[1] + "1" }.eachCount().filter { it.value >= 2 }.keys
        val haveDecimals = counted.any { '.' in it.groupValues[2] }
        return found.map { size ->
            val text = size.words.joinToString("") { it.text }
            val glued = common.any { text.startsWith(it) && text.getOrNull(it.length)?.let { c -> c.isDigit() || c in ".," } == true }
            val lostPoint = haveDecimals && Regex("(?:.*1)?-\\d{2,}\\D.*|1-\\d{2,}").containsMatchIn(size.words.first().text)
            when {
                glued -> SizeReading(null, null, emptyList(), size.words)
                lostPoint -> SizeReading(null, size.printed ?: size.afterDash, size.shifted, size.words)
                else -> size
            }
        }
    }

    private fun shiftedSizes(amount: String, unitText: String): List<PackSize> =
        if ('.' in amount || ',' in amount) emptyList()
        else amount.indices.mapNotNull { SizeParser.all("${amount.substring(0, it)}.${amount.substring(it)} $unitText").singleOrNull() }

    // --- prices ------------------------------------------------------------------------------------------------

    private fun findMultiBuys(): List<Amount> {
        val out = mutableListOf<Amount>()
        for (line in page.lines) {
            for (i in line.indices) {
                for (length in 1..min(5, line.size - i)) {
                    val words = line.subList(i, i + length)
                    if (words.any { it in used }) break
                    val m = multiBuyPattern.matchEntire(words.joinToString(" ") { it.upper }) ?: continue
                    val offer = multiBuy(m.groupValues[1] + m.groupValues[3], m.groupValues[2] + m.groupValues[4]) ?: continue
                    used += words
                    out += Amount((offer.totalCents + offer.quantity - 1) / offer.quantity, PriceForm.POINT, words, offer)
                    break
                }
            }
        }
        // "2 FOR" printed beside or above a large amount.
        for (line in page.lines) {
            for (i in line.indices) {
                val words = if (Regex("\\d{1,2}F[O0]R").matches(line[i].upper)) listOf(line[i])
                else line.subList(i, min(line.size, i + 2)).takeIf { it.size == 2 && Regex("\\d{1,2} F[O0]R").matches(it[0].upper + " " + it[1].upper) }
                if (words == null || words.any { it in used }) continue
                val place = words.map { it.place }.reduce(Place::plus)
                val amount = page.words.filter { it !in used && Regex("[$€£S]?\\d{1,4}(?:[.,]\\d{2})?").matches(it.upper) && it !in words }
                    .filter {
                        (it.place.left - place.right in -place.height..it.place.height * 1.5 && it.place.overlapY(place) > 0) ||
                            (it.place.top - place.bottom in -place.height * 0.5..place.height * 1.5 && it.place.overlapX(place) > 0)
                    }
                    .maxByOrNull { it.place.height }?.takeIf { it.place.height >= place.height } ?: continue
                val offer = multiBuy(words[0].text.takeWhile { it.isDigit() }, amount.text.trimStart('$', '€', '£', 'S', 's')) ?: continue
                val all = words + amount
                used += all
                out += Amount((offer.totalCents + offer.quantity - 1) / offer.quantity, PriceForm.POINT, all, offer)
            }
        }
        return out
    }

    private fun multiBuy(quantity: String, total: String): MultiBuy? {
        val n = quantity.toIntOrNull()?.takeIf { it in 2..24 } ?: return null
        val cents = when {
            '.' in total || ',' in total -> (total.replace(',', '.').toDouble() * 100).roundToLong()
            total.length <= 2 -> total.toLong() * 100
            else -> total.toLong()
        }
        return MultiBuy(n, cents).takeIf { cents > 0 }
    }

    private fun findPrices(): List<Amount> {
        val out = mutableListOf<Amount>()
        val textHeight = page.words.filter { it.letters > 2 }.map { it.place.height }.median()
        for (word in page.words.sortedByDescending { it.place.height }) {
            if (word in used || word.digits == 0) continue
            val amount = raised(word) ?: single(word, textHeight) ?: continue
            used += amount.words
            out += amount
        }
        return out
    }

    private fun single(word: Word, textHeight: Double): Amount? {
        val text = word.upper.trimEnd('*', '!', ';', ':', '.').removeSuffix("EACH").removeSuffix("EA").trim()
        pointPrice.matchEntire(text)?.let {
            return Amount(it.groupValues[2].toLong() * 100 + it.groupValues[3].toLong(), PriceForm.POINT, listOf(word)).takeIf { a -> a.cents > 0 }
        }
        Regex("(\\d{1,2})[P¢]").matchEntire(text)?.let {
            return Amount(it.groupValues[1].toLong(), PriceForm.CENTS, listOf(word)).takeIf { a -> a.cents > 0 }
        }
        Regex("[$€£]([1-9]\\d{2,3})").matchEntire(text)?.let {
            return Amount(it.groupValues[1].toLong(), PriceForm.SIGNED, listOf(word))
        }
        Regex("[$€£]([1-9]\\d?)").matchEntire(text)?.let {
            return Amount(it.groupValues[1].toLong() * 100, PriceForm.WHOLE, listOf(word))
        }
        // "3-50" is how handwritten signs put it.
        Regex("S?([1-9]\\d{0,1})-?(\\d{2})").matchEntire(text)?.let {
            if (word.place.height >= textHeight * 1.5) return Amount((it.groupValues[1] + it.groupValues[2]).toLong(), PriceForm.BARE, listOf(word))
        }
        return null
    }

    /** "10" with a smaller "99" at its shoulder. */
    private fun raised(units: Word): Amount? {
        val m = Regex("([$€£S]?)([1-9]?\\d)([.,€])?").matchEntire(units.upper) ?: return null
        val at = units.place
        val sign = if (m.groupValues[1].isNotEmpty()) null else page.words.firstOrNull {
            it.text in listOf("$", "€", "£") && at.left - it.place.right in -at.height * 0.2..at.height * 0.5 && it.place.overlapY(at) > 0
        }
        val cents = page.words.filter { w ->
            w !== units && w !in used && Regex("\\d{2}(?:EA)?").matches(w.upper) &&
                w.place.height in at.height * 0.3..at.height * 0.88 &&
                w.place.left - at.right in -at.height * 0.25..at.height * 0.5 &&
                w.place.top > at.top - at.height * 0.25 && w.place.bottom < at.bottom + at.height * 0.15
        }.minByOrNull { it.place.left } ?: return null
        val value = m.groupValues[2].toLong() * 100 + cents.text.take(2).toLong()
        return Amount(value, PriceForm.RAISED, listOfNotNull(sign, units, cents)).takeIf { value > 0 }
    }

    // --- labels ------------------------------------------------------------------------------------------------

    private fun findLabels(): List<LabelReading> {
        val out = mutableListOf<LabelReading>()
        val unitPriceWords = unitPrices.flatMap { it.words }.toSet()
        for (phrase in page.phrases) {
            val text = phrase.text.uppercase()
            val label = when {
                memberLabel.containsMatchIn(text) -> Label.MEMBER
                regularLabel.containsMatchIn(text) -> Label.REGULAR
                saleLabel.containsMatchIn(text) -> Label.SALE
                else -> null
            }
            val own = phrase.words.filter { it !in used }
            if (label != null && own.isNotEmpty() && phrase.words.none { it in unitPriceWords }) out += LabelReading(label, own, phrase.words)
        }
        page.words.filter { it.upper == "EA" || it.upper == "EACH" }.forEach { out += LabelReading(Label.EACH, listOf(it)) }
        // "with" stacked on "Prime".
        for (with in page.words.filter { it.upper == "WITH" }) {
            val below = page.words.firstOrNull {
                memberNoun.matches(it.upper) && it.place.overlapX(with.place) > 0 &&
                    it.place.top - with.place.bottom in -with.place.height..with.place.height * 1.5
            }
            if (below != null) out += LabelReading(Label.MEMBER, listOf(with, below))
        }
        return out
    }

    companion object {
        private val perPattern = Regex("(\\d[\\d.,]*[P¢]?)?[PD][EF]R(.*)")
        private val caseCounted = Regex("(?<!\\d)(\\d{1,2}) ?1-([.\\d]+)")
        private val fractionalCents = Regex("\\d{1,2}[.,]\\d[¢ce]")
        private val rawAmountPattern = Regex("([$€£Ss]?)([\\dOo]*[.,]?[\\dOo]+)([¢ceCEpP€£$,;]?)")
        private val perUnitPattern = Regex("(?:(\\d{2,4}|[1-9])\\s*(?=[A-Z]|0[Z2]))?([A-Z0][A-Z0-9]*(?: OZ)?)\\.?")
        val unitPriceTitle = Regex("UN[IL]T\\s*PR|PRICE PER|UNIT PRI")
        private val sizeUnitEnd = Regex("\\d\\s*(?:FL\\.?\\s*OZ|FLOZ|FLZ|FZ|WOZ|OZ|OUNCES?|KG|G|GMS?|GRAMS?|LBS?|POUNDS?|ML|CL|L|LT|LTR|LITRES?|LITERS?|PT|QT|GAL|CT|COUNT|PK|PACK)\\.?$|FL\\.? OZ\\.?$")
        private val rawSizePattern = Regex("((?<![\\dA-Z.])\\d+\\s*[X×]\\s*)?(\\d*-?\\d*[.,]?\\d+)\\s*([A-Z]+(?:\\.?\\s*OZ)?)\\.?$")
        private val pointPrice = Regex("([$€£SEF]?)(\\d{1,3})[.,](\\d{2})[€$£]?")
        private val multiBuyPattern = Regex("(?:ANY )?(\\d{1,2}) ?F[O0]R ?[$€£S]? ?(\\d{1,4}(?:[.,]\\d{2})?)|(\\d{1,2}) ?/ ?[$€£] ?(\\d{1,4}(?:[.,]\\d{2})?)")
        private val memberNoun = Regex("PRIME|CARD|MEMBER|MEMBERSHIP|LOYALTY")
        private val memberLabel = Regex("\\bME[MR]*N?BER'?S?\\b|\\bWITH (?:YOUR )?(?:PRIME|CARD|LOYALTY)|CARD PRICE|CLUB ?PRICE|CLUBCARD|LOYALTY PRICE|REWARDS? PRICE")
        private val regularLabel = Regex("\\bREG(?:ULAR)?\\b|\\bWAS\\b|EVERYDAY")
        private val saleLabel = Regex("\\bSALE\\b|\\bNOW\\b|\\bSPECIAL\\b")
    }
}

/** Whether [cents] for [size] matches a printed price per unit, allowing for rounding on the tag. */
internal fun agrees(cents: Long, size: PackSize, unitPrice: UnitPrice, tolerance: Double = 0.03, slackCents: Double = 1.0): Boolean {
    val sameUnits = matchDimension(size, unitPrice) ?: return false
    val expected = cents / sameUnits.baseAmount * unitPrice.per * unitPrice.unit.toBase
    return abs(expected - unitPrice.cents) <= max(unitPrice.cents * tolerance, slackCents)
}

/** Tags write "OZ" for fluid ounces too: the unit price or the size settles which is meant. */
internal fun matchDimension(size: PackSize, unitPrice: UnitPrice): PackSize? = when {
    size.dimension == unitPrice.dimension -> size
    size.unit == SizeUnit.OZ && unitPrice.dimension == Dimension.VOLUME -> size.copy(unit = SizeUnit.FL_OZ)
    else -> null
}
