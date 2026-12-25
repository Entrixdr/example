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

    /** "21.48" with no currency sign: the recognizer often returns a pound sign as a digit, so this may be £1.48. */
    UNSIGNED,

    /** "1099": a large number that is only a price if the rest of the tag says so. */
    BARE,

    /** "£1.99 per kg" in large print and nothing else: loose goods, priced by weight. */
    LOOSE,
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
    val hasSign: Boolean = words.any { w -> w.text.any { it in "$€£" } }

    /** "£2.": the pence are hidden or beyond the photo's edge. */
    val isCutOff: Boolean = form == PriceForm.WHOLE && words.last().text.last() in ".,"
}

/** "3 for 2": of [quantity] only [paid] are paid for. What that costs depends on the price of one. */
internal class CountOffer(val quantity: Int, val paid: Int, val words: List<Word>, private val isSpelledOut: Boolean = false) {
    val place: Place = words.map { it.place }.reduce(Place::plus)

    /** "5 for 4" may as well be five for £4 with the sign lost, if that would save anything. "3 for 2" is too common to doubt. */
    fun isClear(one: Long): Boolean {
        val pounds = paid * 100L
        val maySaveInPounds = one != 100L && pounds > one && pounds < quantity * one
        return isSpelledOut || quantity == 3 && paid == 2 || !maySaveInPounds && (paid * 2 > quantity || quantity == 2)
    }
}

/** "per kg" with no amount of its own. */
internal class LoneWeight(val unit: SizeUnit, val words: List<Word>)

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
    /** Those of [shifted] with a usual number of decimals: "$11658" is $116.58 or $11.658, not $1.1658. */
    val usual: List<UnitPrice> = emptyList(),
    /** "£145.00 per ITEM" states the price again. */
    val perItem: Boolean = false,
) {
    val inPence: Boolean = words.any { pence.matches(it.text) }
    val place: Place = words.map { it.place }.reduce(Place::plus)
}

private val pence = Regex("\\d[\\d.,]*[pP](?![eE][rR]).*")

internal class SaveReading(val cents: Long, val words: List<Word>)

internal enum class Label { MEMBER, SALE, REGULAR, EACH }

internal class LabelReading(val label: Label, val words: List<Word>, val line: List<Word> = words) {
    val place: Place = words.map { it.place }.reduce(Place::plus)
}

/** Finds everything on the page that carries a number with a meaning, and the words that explain it. */
internal class TagAmounts(private val page: TagPage) {
    private val used = HashSet<Word>()
    private val americanUnits = setOf(SizeUnit.OZ, SizeUnit.LB, SizeUnit.FL_OZ, SizeUnit.QT, SizeUnit.GAL)
    private val textHeight = page.words.filter { it.letters > 2 }.map { it.place.height }.median()
    private val foundLoneWeights = mutableListOf<LoneWeight>()
    val loneWeights: List<LoneWeight> get() = foundLoneWeights
    val unitPrices: List<UnitReading> = findUnitPrices()
    val saves: List<SaveReading> = findSaves()
    val sizes: List<SizeReading> = withoutDoubtfulCaseCounts(findSizes())

    /** Where prices start with a pound sign, a number without one cannot be trusted. */
    val isBritish = page.words.count { '£' in it.text } + unitPrices.count { it.inPence } > page.words.count { '$' in it.text }
    private val isAmerican = !isBritish && (page.words.any { '$' in it.text || '¢' in it.text } ||
        sizes.any { it.printed?.unit in americanUnits } || unitPrices.any { it.printed?.unit in americanUnits })

    private val foundCountOffers = mutableListOf<CountOffer>()
    val countOffers: List<CountOffer> get() = foundCountOffers

    val prices: List<Amount> = findMultiBuys() + findPrices().let { found -> found + findLoose(found) }

    /** Large numbers that must be a price, but not one that can be read. */
    val unreadable: List<Word> = page.words.filter {
        it !in used && it.digits >= 2 && (brokenPrice.matches(it.upper) || it.place.height >= textHeight * 1.5 && loneNumber.matches(it.upper))
    }
    val labels: List<LabelReading> = findLabels()

    /** Whether [word] is part of an amount, size, unit price or saving. */
    fun explains(word: Word) = word in used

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
                    else -> amountNear(label) ?: amountAfter(line, label)
                }
                if (amount == null) {
                    if (unit?.per == 1.0 && (unit.unit == SizeUnit.KG || unit.unit == SizeUnit.LB)) foundLoneWeights += LoneWeight(unit.unit, label)
                    continue
                }
                used += amount.words
                used += label
                out += reading(amount, unit, (amount.words + label).distinct())
            }
            // "721pS 100 ml": the "per" was swallowed by the sign for pence.
            for (i in 0 until line.size - 2) {
                val m = pencePattern.matchEntire(line[i].upper)
                val hundred = hundredWord.matches(line[i + 1].upper)
                val unit = perUnitOf(line[i + 2].upper)?.takeIf { it.first == SizeUnit.G || it.first == SizeUnit.ML }
                val words = line.subList(i, i + 3)
                if (m == null || !hundred || unit == null || words.any { it in used }) continue
                val amount = rawAmount(m.groupValues[1] + "P", words.take(1)) ?: continue
                used += words
                out += reading(amount, UnitPrice(0.0, unit.first, 100.0), words)
            }
            // "16.1p pen 100g": taken for a size, it would be that of every pack.
            for (i in 0 until line.size - 2) {
                val words = line.subList(i, i + 3)
                if (words[0].digits == 0 || words[2].upper.length !in 3..5 || words.any { it in used }) continue
                val m = perHundred.matchEntire(words.joinToString(" ") { it.upper }) ?: continue
                val amount = rawAmount(words.take(1)) ?: continue
                val unitWords = if (m.groupValues[1].isEmpty()) line.subList(i + 3, min(i + 4, line.size)) else emptyList()
                val unit = perUnitOf(m.groupValues[1] + unitWords.joinToString("") { it.upper }).takeIf { it?.first == SizeUnit.G || it?.first == SizeUnit.ML } ?: continue
                used += words + unitWords
                out += reading(amount, UnitPrice(0.0, unit.first, 100.0), words + unitWords)
            }
            // "46p pe": the rest of "per 100g" is hidden or was not recognized.
            for ((word, next) in line.zipWithNext()) {
                val m = wholePence.matchEntire(word.upper) ?: continue
                if (word in used || next in used || !brokenPer.matches(next.upper) || next.place.left - word.place.right > word.place.height) continue
                used += listOf(word, next)
                out += UnitReading(null, emptyList(), listOf(word, next), centsPerUnknownUnit = m.groupValues[1].toDouble())
            }
            // Only prices per unit have fractions of a cent, so "89.9¢" is one even when "per ounce" was too small to read.
            for (word in line.filter { it !in used && fractionalCents.matches(it.text) }) {
                used += word
                val cents = word.text.dropLast(1).replace(',', '.').toDouble()
                // "238¢" is 23.8¢: from a dollar up it would be in dollars.
                out += UnitReading(null, emptyList(), listOf(word), centsPerUnknownUnit = if (cents >= 100) cents / 10 else cents)
            }
            for (i in line.indices.filter { '/' in line[it].text && line[it] !in used }) {
                val words = line.subList(max(0, i - 2), min(line.size, i + 3)).filter { it !in used }
                val printed = SizeParser.parseUnitPrice(words.joinToString(" ") { it.text }) ?: continue
                used += words
                out += UnitReading(printed, emptyList(), words)
            }
            for (word in line.filter { it !in used && slashWeight.matches(it.upper) }) {
                foundLoneWeights += LoneWeight(if (word.upper == "/LB") SizeUnit.LB else SizeUnit.KG, listOf(word))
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

    /** "per kg £12.50", all in one size of print. */
    private fun amountAfter(line: List<Word>, label: List<Word>): RawAmount? {
        val last = label.last()
        val next = line.getOrNull(line.indexOf(last) + 1) ?: return null
        val close = next.place.left - last.place.right < last.place.height * 1.5 && next.place.height < last.place.height * 1.3
        return if (close && next !in used) rawAmount(listOf(next)) else null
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
            val text = (listOf(rest) + words.map { it.upper }).joinToString(" ").trim().replace(letterForOne, "1")
            val m = perUnitPattern.matchEntire(text) ?: continue
            val per = m.groupValues[1].toDoubleOrNull() ?: 1.0
            // "per 100 m" lost its l, but foil and cling film are priced by the metre.
            if (metres.matches(m.groupValues[2]) || m.groupValues[2] == "M" && per != 100.0) return null to words
            val (unit, factor) = perUnitOf(m.groupValues[2]) ?: continue
            if (count < following.size && m.groupValues[2] == "FL") continue
            return UnitPrice(0.0, unit, per * factor) to words
        }
        return null to emptyList()
    }

    private fun perUnitOf(text: String): Pair<SizeUnit, Double>? = when {
        fluidOunces.matches(text) -> SizeUnit.FL_OZ to 1.0
        ounces.matches(text) -> SizeUnit.OZ to 1.0
        text == "CL" -> SizeUnit.ML to 10.0
        pieces.matches(text) -> SizeUnit.COUNT to 1.0
        pounds.matches(text) -> SizeUnit.LB to 1.0
        text.startsWith("K") -> SizeUnit.KG to 1.0
        text.startsWith("GAL") -> SizeUnit.GAL to 1.0
        grams.matches(text) -> SizeUnit.G to 1.0
        text.startsWith("M") -> SizeUnit.ML to 1.0
        pints.matches(text) -> SizeUnit.ML to SizeParser.BRITISH_PINT_ML
        quarts.matches(text) -> SizeUnit.QT to 1.0
        litres.matches(text) -> SizeUnit.L to 1.0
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
        val inPence = words.any { pence.matches(it.text) }
        if (unit == null || inPence && unit.unit == SizeUnit.OZ) {
            return UnitReading(null, emptyList(), words, centsPerUnknownUnit = printed.takeIf { amount.cents || amount.dollars })
        }
        return UnitReading(
            printed = printed?.let { unit.copy(cents = it) },
            shifted = shifted.filter { it > 0 && it != printed }.distinct().map { unit.copy(cents = it) },
            words = words,
            usual = if (value == null) emptyList() else buildList {
                // Two or three decimals in dollars and pounds; one in cents and pence, which stop at a hundred.
                if (!amount.cents) addAll(listOf(bare.toDouble(), bare.toDouble() / 10))
                if (!amount.dollars && bare.toDouble() <= 1000) add(bare.toDouble() / 10)
                if (!amount.dollars && !amount.cents && bare.length in 3..4) add(bare.dropLast(1).toDouble() / 10)
            }.map { unit.copy(cents = it) },
            perItem = words.any { perItemWord.matches(it.upper) },
        )
    }

    // --- savings, sizes ----------------------------------------------------------------------------------------

    private fun findSaves(): List<SaveReading> = page.lines.flatMap { line ->
        val out = mutableListOf<SaveReading>()
        for ((i, word) in line.withIndex()) {
            val glued = Regex("SAVES?[$€£S]?(\\d+(?:[.,]\\d+)?)([¢CEP])?").matchEntire(word.upper)
            if (glued == null && !saveWord.matches(word.upper)) continue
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
            val isPackage = line.any { netWeight.matches(it.upper) } || line.any { it.text.startsWith("(") }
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
                val unsettled = SizeParser.unsettled(line.joinToString(" ") { it.text }).filter { it.amount.toString().toDouble() == (amount.replace(',', '.').toDoubleOrNull() ?: 0.0) }
                if (unsettled.isNotEmpty()) {
                    used += tail
                    out += SizeReading(null, null, unsettled, tail)
                    continue
                }
                if (printed == null && afterDash == null) continue
                val wrapped = if (tail.first() === line.first() && printed?.packs == 1) packCountAbove(tail) else null
                used += tail
                if (wrapped != null) {
                    used += wrapped.second
                    out += SizeReading(printed!!.copy(packs = wrapped.first), null, emptyList(), wrapped.second + tail)
                } else {
                    out += SizeReading(printed, afterDash.takeIf { it != printed }, shiftedSizes(amount, m.groupValues[3]), tail)
                }
            }
        }
        return out
    }

    /** "Yoghurt Drink 8X" with "65ml" wrapped onto the next line. */
    private fun packCountAbove(size: List<Word>): Pair<Int, List<Word>>? {
        val place = size.map { it.place }.reduce(Place::plus)
        return page.lines.firstNotNullOfOrNull { line ->
            val above = line.filter { place.top - it.place.bottom in -place.height * 0.6..place.height * 0.8 }
            val start = above.indexOfFirst { abs(it.place.left - place.left) < place.height }.takeIf { it >= 0 } ?: return@firstNotNullOfOrNull null
            val gap = (start + 1 until above.size).firstOrNull { above[it].place.left - above[it - 1].place.right > place.height } ?: above.size
            val run = above.subList(start, gap)
            val end = run.takeLast(if (run.last().digits > 0) 1 else 2)
            val count = Regex("(\\d{1,2})[X×]").matchEntire(end.joinToString("") { it.upper })?.groupValues?.get(1)?.toInt()
            if (count != null && count >= 2) count to end else null
        }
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
            val lostPoint = haveDecimals && dashForPoint.containsMatchIn(size.words.first().text)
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
                if (line[i].digits == 0 && line[i].upper != "ANY") continue
                for (length in 1..min(7, line.size - i)) {
                    val words = line.subList(i, i + length)
                    if (words.any { it in used }) break
                    val m = multiBuyPattern.matchEntire(words.joinToString(" ") { it.upper }) ?: continue
                    val (quantity, priceOf, sign, total, slashQuantity, slashTotal) = m.destructured
                    if (priceOf.isNotEmpty() || sign.isEmpty() && slashTotal.isEmpty()) {
                        val offer = countOffer(quantity, total, words, isSpelledOut = priceOf.isNotEmpty())
                        if (offer != null) {
                            used += words
                            foundCountOffers += offer
                            break
                        }
                        if (priceOf.isNotEmpty()) continue
                    }
                    out += multiBuy(quantity + slashQuantity, total + slashTotal, words) ?: continue
                    break
                }
            }
        }
        for (line in page.lines) for (i in line.indices) {
            val words = line.drop(i).take(if (line[i].upper == "BUY") 5 else if (line[i].upper == "BOGOF") 1 else continue)
            val m = oneFree.matchEntire(words.joinToString(" ") { it.upper }) ?: continue
            val (bought, free) = m.groupValues.drop(1).map { if (it == "2" || it == "TWO") 2 else 1 }
            used += words
            foundCountOffers += CountOffer(bought + free, bought, words, isSpelledOut = true)
        }
        // "2 FOR" printed beside or above a large amount.
        for (line in page.lines) {
            for (i in line.indices) {
                val words = if (countFor.matches(line[i].upper)) listOf(line[i])
                else line.subList(i, min(line.size, i + 2)).takeIf { it.size == 2 && countThenFor.matches(it[0].upper + " " + it[1].upper) }
                if (words == null || words.any { it in used }) continue
                val place = words.map { it.place }.reduce(Place::plus)
                val amount = page.words.filter { it !in used && offerAmount.matches(it.upper) && it !in words }
                    .filter {
                        (it.place.left - place.right in -place.height..it.place.height * 1.5 && it.place.overlapY(place) > 0) ||
                            (it.place.top - place.bottom in -place.height * 0.5..place.height * 1.5 && it.place.overlapX(place) > 0)
                    }
                    .maxByOrNull { it.place.height }?.takeIf { it.place.height >= place.height } ?: continue
                val quantity = words[0].text.takeWhile { it.isDigit() }
                val offer = countOffer(quantity, amount.text, words + amount)
                if (offer != null) {
                    used += offer.words
                    foundCountOffers += offer
                } else {
                    out += multiBuy(quantity, amount.upper.trimStart('$', '€', '£', 'S'), words + amount) ?: continue
                }
            }
        }
        return out
    }

    /** Null when [paid] is an amount of money: it has a sign or a point, more digits, or raised pence beside it. */
    private fun countOffer(quantity: String, paid: String, words: List<Word>, isSpelledOut: Boolean = false): CountOffer? {
        val n = quantity.toIntOrNull()?.takeIf { it in 2..24 } ?: return null
        val m = paid.toIntOrNull()?.takeIf { it in 1 until n } ?: return null
        return CountOffer(n, m, words, isSpelledOut).takeIf { raised(words.last()) == null }
    }

    private fun multiBuy(quantity: String, total: String, words: List<Word>): Amount? {
        val withPence = raised(words.last())
        val offer = if (withPence == null) multiBuy(quantity, total) else multiBuy(quantity, "1")?.copy(totalCents = withPence.cents)
        val all = (words + withPence?.words.orEmpty()).distinct()
        return offer?.let {
            used += all
            Amount((it.totalCents + it.quantity - 1) / it.quantity, PriceForm.POINT, all, it)
        }
    }

    private fun multiBuy(quantity: String, total: String): MultiBuy? {
        val n = quantity.toIntOrNull()?.takeIf { it in 2..24 } ?: return null
        val cents = when {
            total.endsWith('P') -> total.dropLast(1).toLong()
            '.' in total || ',' in total -> (total.replace(',', '.').toDouble() * 100).roundToLong()
            total.length <= 2 -> total.toLong() * 100
            else -> total.toLong()
        }
        return MultiBuy(n, cents).takeIf { cents > 0 }
    }

    /** Prices by the kilo or pound in print too large for a mere unit price, with no other price of that size around. */
    private fun findLoose(prices: List<Amount>): List<Amount> = unitPrices.mapNotNull { unit ->
        val printed = unit.printed?.takeIf { it.per == 1.0 && (it.unit == SizeUnit.KG || it.unit == SizeUnit.LB) } ?: return@mapNotNull null
        val words = unit.words.filter { it.digits > 0 }.ifEmpty { return@mapNotNull null }
        Amount(printed.cents.roundToLong(), PriceForm.LOOSE, words).takeIf { a ->
            a.height >= textHeight * 1.5 && prices.none { it.height > a.height * 0.7 && abs(it.place.centerX - a.place.centerX) < a.height * 6 }
        }
    }

    private fun findPrices(): List<Amount> {
        val out = mutableListOf<Amount>()
        for (word in page.words.sortedByDescending { it.place.height }) {
            if (word in used || word.digits == 0) continue
            val amount = raised(word) ?: single(word, textHeight) ?: continue
            used += amount.words
            out += amount
        }
        return out
    }

    private fun single(word: Word, textHeight: Double): Amount? {
        val text = word.upper.trimEnd { !it.isLetterOrDigit() && it !in "$€£¢" }.removeSuffix("EACH").removeSuffix("EA").trim()
        pointPrice.matchEntire(text)?.let {
            val (sign, whole, rest, after) = it.destructured
            val cents = whole.toLong() * 100 + rest.toLong()
            val unsigned = sign.isEmpty() && after.isEmpty() && whole.length >= 2 && !isAmerican
            return when {
                cents == 0L -> null
                !unsigned -> Amount(cents, PriceForm.POINT, listOf(word))
                else -> unsigned(word, cents, slipped = whole.drop(1).toLong() * 100 + rest.toLong())
            }
        }
        centsPrice.matchEntire(text)?.let {
            return Amount(it.groupValues[1].toLong(), PriceForm.CENTS, listOf(word)).takeIf { a -> a.cents > 0 }
        }
        signedPrice.matchEntire(text)?.let {
            return Amount(it.groupValues[1].toLong(), PriceForm.SIGNED, listOf(word))
        }
        wholePrice.matchEntire(text)?.let {
            return Amount(it.groupValues[1].toLong() * 100, PriceForm.WHOLE, listOf(word))
        }
        // "3-50" is how handwritten signs put it.
        barePrice.matchEntire(text)?.let {
            if (word.place.height >= textHeight * 1.5) return Amount((it.groupValues[1] + it.groupValues[2]).toLong(), PriceForm.BARE, listOf(word))
        }
        return null
    }

    /** The unit price can tell whether the first digit was a pound sign. */
    private fun unsigned(word: Word, cents: Long, slipped: Long): Amount {
        val h = word.place.height
        fun isNear(p: Place) = p.centerX in word.place.left - 5 * h..word.place.right + 5 * h && p.centerY in word.place.top - 2.5 * h..word.place.bottom + 1.5 * h
        val nearSizes = sizes.filter { isNear(it.place) }.flatMap { listOfNotNull(it.printed) + it.shifted.takeIf { _ -> it.printed == null }.orEmpty() }
        val nearUnits = unitPrices.filter { isNear(it.place) }
        fun fits(price: Long) = price > 0 && nearUnits.any { u ->
            u.perItem && u.printed?.cents?.roundToLong() == price || nearSizes.any { s -> u.printed != null && agrees(price, s, u.printed) }
        }
        return when {
            fits(cents) -> Amount(cents, PriceForm.POINT, listOf(word))
            fits(slipped) -> Amount(slipped, PriceForm.POINT, listOf(word))
            else -> Amount(cents, PriceForm.UNSIGNED, listOf(word))
        }
    }

    /** "10" with a smaller "99" at its shoulder. */
    private fun raised(units: Word): Amount? {
        val m = raisedUnits.matchEntire(units.upper) ?: return null
        val at = units.place
        val sign = if (m.groupValues[1].isNotEmpty()) null else page.words.firstOrNull {
            it.text in listOf("$", "€", "£") && at.left - it.place.right in -at.height * 0.2..at.height * 0.5 && it.place.overlapY(at) > 0
        }
        val cents = page.words.filter { w ->
            w !== units && w !in used && raisedCents.matches(w.upper) &&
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
        for (part in page.phrases.flatMap(::byPrice)) {
            val text = part.joinToString(" ") { it.upper }
            val label = when {
                memberLabel.containsMatchIn(text) -> Label.MEMBER
                regularLabel.containsMatchIn(text) -> Label.REGULAR
                saleLabel.containsMatchIn(text) -> Label.SALE
                else -> null
            }
            val own = part.filter { it !in used }
            if (label != null && own.isNotEmpty() && part.none { it in unitPriceWords }) out += LabelReading(label, own, part)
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

    /** "was £3 now £2" is two statements, each ending in its price. */
    private fun byPrice(phrase: Phrase): List<List<Word>> {
        val ends = prices.map { it.words.last() }.filter { it in phrase.words }.map { phrase.words.indexOf(it) }.sorted()
        if (ends.size < 2) return listOf(phrase.words)
        val starts = listOf(0) + ends.dropLast(1).map { it + 1 }
        return starts.zip(ends.dropLast(1) + (phrase.words.size - 1)) { from, to -> phrase.words.subList(from, to + 1) }
    }

    companion object {
        private val perPattern = Regex("(\\d[\\d.,]*[P¢]?)?[PD][EF]R(.*)")
        private val pencePattern = Regex("(\\d[\\d.,]*)[P¢][A-Z]{0,3}")
        private val perHundred = Regex("[$€£SE]?\\d[\\d.,]*[P¢]? (?:[PD][A-Z0-9]{1,2}|[A-Z0-9]ER) [1IL][0O]{2}([A-Z]{0,2})")
        private val wholePence = Regex("(\\d{1,2})P")
        private val brokenPer = Regex("P|P[EC][A-Z]?")
        private val caseCounted = Regex("(?<!\\d)(\\d{1,2}) ?1-([.\\d]+)")
        private val fractionalCents = Regex("\\d{1,2}[.,]\\d[¢ce]|\\d{3}¢")
        private val letterForOne = Regex("^[IL](?=00)")
        private val fluidOunces = Regex("F.*")
        private val ounces = Regex("W?[0OQ][Z2]?|W[0O].*|[0O]UN.*")
        private val pieces = Regex("C[A-Z0-9]?|COUNT|EA|EACH|[I1]TEM|ROLL|SHEETS?|TABLETS?")
        private val pounds = Regex("LB|L8|1B|POUND")
        private val grams = Regex("G|GM|GR|GRAMS?")
        private val pints = Regex("PT|PINT")
        private val quarts = Regex("QT|QUART")
        private val litres = Regex("L|LT|LTR|LIT(RE|ER)")
        private val metres = Regex("M(?:2|²|TS?|TRS?|ET(?:RE|ER)S?)")
        private val perItemWord = Regex("(?:[PD][EF]R)?[I1]TEM")
        private val hundredWord = Regex("[1IL][0O]{2}")
        private val saveWord = Regex("SAVES?|SAVINGS?|SPARE|ECONOMISEZ")
        private val netWeight = Regex("N[E3]T.?|WT\\.?|NETWT.*")
        private val dashForPoint = Regex("(?:.*1)?-\\d{2,}\\D.*|1-\\d{2,}")
        private val countFor = Regex("\\d{1,2}F[O0]R")
        private val countThenFor = Regex("\\d{1,2} F[O0]R")
        private val offerAmount = Regex("[$€£S]?\\d{1,4}(?:[.,]\\d{2})?|\\d{2}P")
        private val oneFree = Regex("BUY (1|2|ONE|TWO) GET (1|ONE) FREE|BOGOF")
        private val slashWeight = Regex("/(?:KG|KILO|LB)")
        private val centsPrice = Regex("(\\d{1,2})[P¢]")
        private val signedPrice = Regex("[$€£]([1-9]\\d{2,3})")
        private val wholePrice = Regex("[$€£]([1-9]\\d?)")
        private val barePrice = Regex("S?([1-9]\\d{0,1})-?(\\d{2})")
        private val raisedCents = Regex("\\d{2}(?:EA)?")
        private val raisedUnits = Regex("([$€£S]?)([1-9]?\\d)([.,€])?")
        private val rawAmountPattern = Regex("([$€£SsE]?)([\\dOo]*[.,]?[\\dOo]+)([¢ceCEpP€£$,;]?)")
        private val perUnitPattern = Regex("(?:(\\d{2,4}|[1-9])\\s*(?=[A-Z]|0[Z2]))?([A-Z0][A-Z0-9]*(?: OZ)?)\\.?")
        val unitPriceTitle = Regex("UN[A-Z]T\\s*PR|PRICE PER|[NMI][ITL]{1,2}\\s*PR[IL1][CO]")
        private val sizeUnitEnd = Regex("\\d\\s*(?:FL\\.?\\s*OZ|FLOZ|FLZ|FZ|WOZ|OZ|OUNCES?|KG|G|GMS?|GRAMS?|LBS?|POUNDS?|ML|CL|L|LT|LTR|LITRES?|LITERS?|PT|QT|GAL|CT|COUNT|PK|PACK)\\.?$|FL\\.? OZ\\.?$")
        private val rawSizePattern = Regex("((?<![\\dA-Z.])\\d+\\s*[X×]\\s*)?(\\d*-?\\d*[.,]?\\d+)\\s*([A-Z]+(?:\\.?\\s*OZ)?)\\.?$")
        /** A pound or dollar sign also comes back as one of these letters. */
        private const val SIGN = "[$€£SEFRLC]"
        private val pointPrice = Regex("($SIGN?)(\\d{1,3})[.,](\\d{2})([€$£E]?)")
        private val loneNumber = Regex("$SIGN?[\\d.,]{2,6}")
        private val brokenPrice = Regex("$SIGN?\\d{1,3}[.,](?=.*\\d)[\\dA-Z]{2,4}[€$£]?")
        private val multiBuyPattern = Regex("(?:ANY )?(\\d{1,2}) ?(?:F[O0]R|(?:F[O0].|F.R|.[O0]R)(?= ?[$€£])) ?(THE PRICE OF ?)?([$€£S]?) ?(\\d{2}P|\\d{1,4}(?:[.,]\\d{2})?)|(\\d{1,2}) ?/ ?[$€£] ?(\\d{1,4}(?:[.,]\\d{2})?)")
        private val memberNoun = Regex("PRIME|CARD|CLUBCARD|NECTAR|MEMBER|MEMBERSHIP|LOYALTY")
        private val memberLabel = Regex("\\bME[MR]*N?BER(?:'?S?\\b|\\s?PR)|\\bWITH (?:YOUR |A )?(?:PRIME|CARD|LOYALTY|NECTAR)|" +
            "CARD ?PRICE|CLUB ?PRICE|CLUBCARD|NECTAR ?PRICE|LIDL PLUS|PLUS PRICE|LOYALTY ?PRICE|REWARDS? ?PRICE")
        private val regularLabel = Regex("\\bREG(?:ULAR)?\\b|\\bWAS\\b|EVERYDAY")
        private val saleLabel = Regex("\\bSALE\\b|\\bNOW\\b|\\bSPECIAL\\b|HALF PRICE|\\bREDUCED\\b|\\bONLY\\b")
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
