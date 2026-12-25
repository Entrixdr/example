package app.aisle.core.shelf

import app.aisle.core.Dimension
import app.aisle.core.MultiBuy
import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.core.PackSize
import app.aisle.core.SizeUnit
import app.aisle.core.UnitPrice
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/** Reads the price tags in one recognized image. Tags whose price cannot be read with reasonable certainty are left out. */
object ShelfTagParser {
    fun parse(frame: OcrFrame): List<ShelfTag> {
        if (frame.lines.isEmpty()) return emptyList()
        val page = TagPage(frame)
        val reader = TagReader(page, TagAmounts(page))
        return reader.read().sortedWith(compareBy({ it.box.top / max(1, frame.height / 4) }, { it.box.left }))
    }
}

/** What one region says once its numbers have been checked against each other. */
private class Interpretation(
    val priceCents: Long,
    val memberCents: Long?,
    val multiBuy: MultiBuy?,
    val paidFor: Int?,
    val soldPer: SizeUnit?,
    val size: PackSize?,
    val unitPrice: UnitPrice?,
    val name: String,
    /** Two independent numbers on the tag agree with the price. */
    val verified: Boolean,
    val contradicted: Boolean,
    val certain: Boolean,
    /** Not [certain], but any name or size would make it so. */
    val isBare: Boolean,
    val parts: Int,
    val rivals: Int,
    /** Only a price for members was readable. */
    val loneMember: Boolean,
    val isOneLabel: Boolean,
    val words: List<Word>,
)

private class Candidate(val tag: ShelfTag, val amount: Amount, val read: Interpretation) {
    val place get() = amount.place
}

private val uncertainForms = setOf(PriceForm.BARE, PriceForm.WHOLE, PriceForm.UNSIGNED)

/** Print this much smaller than the price is not another price, unless a word says so. */
private const val SMALL_PRINT = 0.55
private val cutOffNumber = Regex("[$€£S]?[\\d.,]{2,5}")

private fun onOneLevel(a: Amount, b: Amount) = abs(a.place.centerY - b.place.centerY) < max(a.height, b.height) * 0.6

/** Prices further apart than this many price heights may well be on two tags. */
private const val SAME_TAG_GAP = 1.4

private class TagReader(private val page: TagPage, private val amounts: TagAmounts) {
    private val names = TagNames(page)

    /** Prices of one that everybody pays, as far as the words beside them tell. */
    private val plain = amounts.prices.filter { it.multiBuy == null && !isLabelled(it, Label.MEMBER) }

    private fun lineOf(a: Amount): Phrase? = page.phrases.firstOrNull { a.words.first() in it.words }

    private fun isNameLine(phrase: Phrase) = phrase.words.none(amounts::explains) && names.isName(phrase)

    /** Lines with an offer or a card price on top of a label: its name begins closer below than anything ends above. */
    private val headings: Set<Phrase> = (amounts.prices - plain.toSet()).mapNotNull(::lineOf).filter { line ->
        val strip = line.place
        val around = strip.copy(left = strip.left - 4 * strip.height, right = strip.right + 4 * strip.height)
        val above = page.phrases.filter { it.place.centerY < strip.top && it.place.overlapX(around) > 0 }.minOfOrNull { strip.top - it.place.bottom }
        val below = page.phrases.filter { it.place.centerY > strip.bottom && it.place.overlapX(strip) > 0 && isNameLine(it) }.minOfOrNull { it.place.top - strip.bottom }
        below != null && below < min(strip.height, above ?: Double.MAX_VALUE)
    }.toSet()

    /** Offers and card prices in a strip over or under all of a label, wherever in the strip they are printed, and the price they are for. */
    private val strips: Map<Amount, Amount> = amounts.prices.mapNotNull { a -> priceOf(a)?.let { a to it } }.toMap()

    /** Prices that share a tag with a more important price of about the same size, such as a card price next to it. */
    private val partOf: Map<Amount, Amount> = strips + amounts.prices.mapNotNull { a -> leaderOf(a)?.let { a to it } }

    private fun priceOf(strip: Amount): Amount? {
        val line = lineOf(strip) ?: return null
        val level = plain.filter { it !== strip && it.height > strip.height * 1.05 }.filter {
            if (line in headings) it.place.centerY - strip.place.centerY in it.height * 0.8..it.height * 3.5
            else strip.place.centerY - it.place.centerY in it.height * 0.6..it.height * 2.3
        }
        if (level.isEmpty()) return null
        // Beside a price it takes some words, even if they were misread, to make it one of these.
        if (strip.multiBuy == null && (line.words.sumOf { it.letters } < 4 || isLabelled(strip, Label.SALE) || isLabelled(strip, Label.REGULAR))) return null
        val price = level.filter { it.place.right > line.place.left && it.place.left - line.place.right < it.height * 8 }.minByOrNull { it.place.right } ?: return null
        if (strip.multiBuy == null && strip.cents < price.cents && !isPlausibleOffer(strip, price.cents)) return null
        if (price.place.overlapX(line.place) > 0) return price
        val row = plain.filter { it.height > max(price.height * 0.7, strip.height * 1.05) && abs(it.place.centerY - price.place.centerY) < price.height }.sortedBy { it.place.left }
        val starts = page.startsLeftOf(row.map { it.place })?.lefts ?: return null
        return price.takeIf { line.place.left > starts[row.indexOf(it)] - it.height * 0.6 }
    }

    private fun leaderOf(a: Amount): Amount? = amounts.prices.firstOrNull { b ->
        val gap = max(a.place.left - b.place.right, b.place.left - a.place.right)
        when {
            a === b || !onOneLevel(a, b) -> false
            labelledTogether(a, b) -> isLabelled(a, Label.REGULAR)
            gap !in -a.height * 0.2..max(a.height, b.height) * SAME_TAG_GAP -> false
            a.multiBuy != null || b.multiBuy != null -> a.multiBuy != null && b.multiBuy == null && isPlausibleOffer(a, b.cents)
            a.cents >= b.cents -> a.cents > b.cents && isLabelled(a, Label.REGULAR) && !isLabelled(b, Label.REGULAR)
            else -> isPlausibleOffer(a, b.cents) && (cardLabelUnder(a) || sharedHeading(a, b))
        }
    }

    private fun isLabelled(a: Amount, label: Label) = amounts.labels.any { it.label == label && a.words.any { w -> w in it.line } }

    /** "was £3 now £2" in one phrase. */
    private fun labelledTogether(a: Amount, b: Amount) = a.words.first().line == b.words.first().line &&
        (isLabelled(a, Label.REGULAR) && isLabelled(b, Label.SALE) || isLabelled(a, Label.SALE) && isLabelled(b, Label.REGULAR))

    private fun cardLabelUnder(a: Amount) = amounts.labels.any { label ->
        label.label == Label.MEMBER && isRightUnder(label, a) && amounts.prices.none { it !== a && it.words.any { w -> w in label.line } }
    }

    private fun isRightUnder(label: LabelReading, a: Amount) =
        label.place.overlapX(a.place) > 0 && label.place.top - a.place.bottom in -a.height * 0.3..a.height * 1.4

    /** "Member Price!" beside or over another price, which the split may have left to another tag. */
    private fun hasOwnPrice(label: LabelReading) = amounts.prices.any {
        it.words.any { w -> w in label.line } || it.place.overlapX(label.place) > 0 && it.place.top - label.place.bottom in -label.place.height * 0.5..it.height * 0.8
    }

    /** One line of ordinary words running over both prices. */
    private fun sharedHeading(a: Amount, b: Amount): Boolean {
        val (left, right) = if (a.place.left < b.place.left) a.place to b.place else b.place to a.place
        return page.phrases.any { p ->
            p.words.sumOf { it.letters } >= 8 && p.place.left < left.centerX && p.place.right > right.left + right.width * 0.3 &&
                left.top - p.place.bottom in -p.height * 0.5..left.height * 1.2
        }
    }

    private fun isPlausibleOffer(offer: Amount, full: Long) = offer.cents < full && offer.cents * 3 >= full

    /** Prices that already belong to a tag, and all words of those tags. */
    private val settled = mutableSetOf<Amount>()
    private val taken = mutableSetOf<Word>()

    private fun Region.has(words: List<Word>) = words.all { it !in taken && holds(it.place) }

    fun read(): List<ShelfTag> {
        val out = mutableListOf<Candidate>()
        val claimed = mutableListOf<Place>()
        var typicalHeight = 0.0
        val listed = inLists(amounts.prices - strips.keys)
        var waiting = amounts.prices.let { it - listed - strips.filterValues(listed::contains).keys - differences(it) - besideUnreadable(it) }
        // Smaller prices near a larger one are read as part of its tag first; those no tag claimed get their own turn.
        while (waiting.isNotEmpty()) {
            // Three prices can each lead the next; the tallest then goes first, so that every pass settles at least one.
            val leading = waiting.filter { a -> waiting.none { b -> leads(b, a) } }.ifEmpty { listOf(waiting.maxBy { it.height }) }
            if (typicalHeight == 0.0) typicalHeight = leading.filter { it.form !in uncertainForms }.map { it.height }.median()
            val anchors = leading.map { Anchor(it.place, it, isExtra = it !in plain) }
            val done = mutableSetOf<Amount>()
            val doneWords = mutableSetOf<Word>()
            TagRegions(page, { it in headings || isNameLine(it) }) { score(it) }.split(anchors + cutOffNumbers(anchors), claimed.toList()) { regions ->
                val places = mutableListOf<Place>()
                for (region in regions) {
                    val read = interpret(region) ?: continue
                    places += read.words.map { it.place }
                    done += waiting.filter { a -> a.words.any { it in read.words } }
                    val tag = toTag(region, read, typicalHeight)
                    done += waiting.filter { a -> isSmallPrintUnder(a, region.anchor.amount!!) }
                    if (tag == null) done += waiting.filter { a -> isLeftover(a, region) }
                    else {
                        out += Candidate(tag, region.anchor.amount!!, read)
                        doneWords += read.words
                    }
                }
                claimed += places
                settled += done
                places
            }
            taken += doneWords
            // The same price again in small print is the same tag, even when the split left it on the wrong side.
            waiting = waiting.filter { a -> a !in settled && a !in leading && strips[a] !in settled && leading.none { it.cents == a.cents && leads(it, a) } }
        }
        return withoutLooseOffers(out.filter { a -> out.none { b -> b !== a && isCardPriceOf(b, a.amount) } })
    }

    private fun isCardPriceOf(tag: Candidate, a: Amount) = a !== tag.amount && a.cents == tag.read.memberCents && tag.read.words.containsAll(a.words)

    /** A much smaller number right under the price is a unit price or a saving whose words could not be read. */
    private fun isSmallPrintUnder(a: Amount, main: Amount) = a.height < main.height * 0.7 && a.place.overlapX(main.place) > 0 &&
        a.place.top - main.place.bottom in -main.height * 0.3..main.height * 0.8

    /** With the large price unreadable, "$1.43" below it is a unit price or a saving and must not take its place. */
    private fun isLeftover(a: Amount, refused: Region): Boolean {
        val main = refused.anchor.amount!!
        return a !== main && a.height < main.height * 0.8 && refused.holds(a.words) &&
            (main.hasSign || main.form == PriceForm.UNSIGNED || a.form in uncertainForms || a.form == PriceForm.SIGNED)
    }

    /** The same for a price that is not even a number any more, such as "$7.4g0". */
    private fun besideUnreadable(prices: List<Amount>): Set<Amount> = prices.filter { a ->
        amounts.unreadable.any { w ->
            val h = w.place.height
            h >= a.height * 1.05 && abs(w.place.centerX - a.place.centerX) < 1.5 * h + w.place.width / 2 &&
                a.place.centerY - w.place.centerY in -1.5 * h..1.6 * h
        }
    }.toSet()

    /**
     * A lower price with no words of its own right beside another price is an offer on that same item, usually one that
     * needs a card. Without a readable reason for it, only the higher price is kept.
     */
    private fun withoutLooseOffers(found: List<Candidate>): List<ShelfTag> {
        fun needsCard(f: Candidate) = f.read.loneMember || cardLabelUnder(f.amount)
        val offers = found.filter { it.read.parts == 0 || needsCard(it) }.mapNotNull { offer ->
            val h = offer.place.height
            found.filter { it !== offer && it.tag.priceCents > offer.tag.priceCents && it.tag.memberPriceCents == null }
                .firstOrNull { offer.place.left - it.place.right in 0.0..h * SAME_TAG_GAP && onOneLevel(it.amount, offer.amount) }
                ?.let { offer to it }
        }
        return found.filter { f -> offers.none { it.first === f } }.map { f ->
            val offer = offers.firstOrNull { it.second === f }?.first ?: return@map f.tag
            if (offer.tag.multiBuy != null) f.tag.copy(quality = ReadQuality.DOUBTFUL, isBare = false)
            else if (needsCard(offer)) f.tag.copy(memberPriceCents = offer.tag.priceCents, box = f.tag.box + offer.tag.box, print = f.tag.printOrBox + offer.tag.printOrBox)
            else f.tag.copy(quality = ReadQuality.DOUBTFUL, isBare = false)
        }
    }

    /** Prices printed in a column, line under line, are a receipt or a menu. Shelf tags are never that close. */
    private fun inLists(prices: List<Amount>): Set<Amount> {
        val out = mutableSetOf<Amount>()
        for (first in prices) {
            val column = mutableListOf(first)
            for (next in prices.sortedBy { it.place.centerY }) {
                val last = column.last()
                val step = next.place.centerY - last.place.centerY
                val height = max(last.height, next.height)
                if (step in height * 0.6..height * 4.5 && abs(next.place.right - last.place.right) < height * 1.5 &&
                    height < min(last.height, next.height) * 1.6
                ) column += next
            }
            if (column.size >= 4) out += column
        }
        return out
    }

    /** 7.00 next to 17.99 and 10.99 is what the card saves, even when the word "save" was not read. */
    private fun differences(prices: List<Amount>): Set<Amount> = prices.filter { a ->
        val higher = prices.filter { it.cents > a.cents && a.height < it.height * 1.1 }
        higher.any { b ->
            higher.any { c ->
                val reach = max(b.height, c.height) * 3.5
                b.cents - c.cents == a.cents && listOf(b, c).all {
                    abs(a.place.centerX - it.place.centerX) < reach && abs(a.place.centerY - it.place.centerY) < reach
                }
            }
        }
    }.toSet()

    private fun leads(b: Amount, a: Amount): Boolean = partOf[a] === b || b !== a && partOf[b] !== a && b.height >= a.height * 1.25 &&
        abs(b.place.centerX - a.place.centerX) < 3 * b.height + b.place.width / 2 &&
        a.place.centerY - b.place.centerY in -4.5 * b.height..1.5 * b.height

    /** Large numbers that lost digits to the photo's edge or a neighbour: no price, but proof of another tag. */
    private fun cutOffNumbers(anchors: List<Anchor>): List<Anchor> {
        return page.words.filter { w ->
            !amounts.explains(w) && w.digits >= 1 && cutOffNumber.matches(w.upper) && anchors.any {
                w.place.height > it.height * 0.75 && abs(w.place.centerY - it.place.centerY) < it.height
            }
        }.map { Anchor(it.place, null) }
    }

    private fun score(region: Region): Double {
        val read = interpret(region) ?: return names.read(region, taken).let { if (it.text.isEmpty()) 0.0 else 1.5 }
        val leftOut = partOf.count { (part, leader) -> leader === region.anchor.amount && !region.holds(part.words) }
        return -5.0 * leftOut + (if (read.verified) 6.0 else 0.0) - (if (read.contradicted) 1.0 else 0.0) + read.parts - 4.0 * read.rivals
    }

    private fun toTag(region: Region, read: Interpretation, typicalHeight: Double): ShelfTag? {
        val amount = region.anchor.amount ?: return null
        val box = read.words.map { it.box }.reduce(OcrBox::plus)
        val margin = amount.height
        val atEdge = amount.box.left < margin * 0.1 || amount.box.right > page.frame.width - margin * 0.1
        if (atEdge && !read.verified) return null
        val smallPrint = amount.height < typicalHeight * 0.45
        val needed = if (amount.form == PriceForm.WHOLE && amount.words.any { '£' in it.text }) 1 else 2
        val needsProof = amount.isCutOff || amounts.isBritish && (amount.form == PriceForm.UNSIGNED || amount.form == PriceForm.BARE)
        if (amount.form in uncertainForms && !read.verified && (needsProof || read.parts < needed)) return null
        // Pence no larger than the rest of the tag are a unit price that has lost its "per 100g".
        val textHeight = (read.words - amount.words.toSet()).map { it.place.height }.median()
        if (amount.form == PriceForm.CENTS && !read.verified && amount.height < min(typicalHeight * 0.75, textHeight * 1.3)) return null
        if (read.parts == 0 && (smallPrint || amount.form == PriceForm.CENTS && amount.height < typicalHeight * 0.75)) return null
        val nearEdge = amount.box.left < margin * 0.6 || amount.box.right > page.frame.width - margin * 0.6
        val good = read.certain && !read.contradicted && (read.verified || !nearEdge && !smallPrint)
        return ShelfTag(
            name = read.name,
            priceCents = read.priceCents,
            size = read.size,
            printedUnitPrice = read.unitPrice,
            multiBuy = read.multiBuy,
            box = box,
            quality = if (good) ReadQuality.GOOD else ReadQuality.DOUBTFUL,
            memberPriceCents = read.memberCents,
            isBare = read.isBare && !read.contradicted && !nearEdge && !smallPrint,
            print = TagPrint(amount.box, read.words.map { it.box }, page.printedSlope, read.isOneLabel),
            soldPer = read.soldPer,
            paidFor = read.paidFor,
        )
    }

    /** What stands level with one price. The splits of a row differ only in where the tag begins and ends sideways. */
    private inner class Level(region: Region) {
        private fun <T> List<T>.level(region: Region, words: (T) -> List<Word>) = filter { item -> words(item).all { it.place.centerY in region.top..region.bottom } }
        val prices = amounts.prices.level(region) { it.words }
        val sizes = amounts.sizes.level(region) { it.words }
        val unitPrices = amounts.unitPrices.level(region) { it.words }
        val saves = amounts.saves.level(region) { it.words }
        val countOffers = amounts.countOffers.level(region) { it.words }
        val loneWeights = amounts.loneWeights.level(region) { it.words }
    }

    private val levels = HashMap<Anchor, Level>()

    private fun interpret(region: Region): Interpretation? {
        val main = region.anchor.amount ?: return null
        val level = levels.getOrPut(region.anchor) { Level(region) }
        val (near, far) = level.prices.filter { it !== main && it !in settled && region.has(it.words) && strips.getOrDefault(it, main) === main && (partOf[it] === main || it.height <= main.height * 1.15) }
            .partition { partOf[it] === main || abs(it.place.centerX - main.place.centerX) < main.height * 3.2 }
        val sizes = level.sizes.filter { region.has(it.words) }
        val (repeats, units) = level.unitPrices.filter { region.has(it.words) }.partition { it.perItem }
        val saves = level.saves.filter { region.has(it.words) }
        // Only then is a name far to the left sure not to be a neighbour's.
        val isOwnPrint = region.endsLabel == true || units.any { u -> sizes.any { s -> u.printed != null && s.printed != null && agrees(main.cents, s.printed, u.printed) } }
        val name = names.read(region, taken, sizes, if (isOwnPrint) sizes.map { it.place } + units.map { it.place } else emptyList())
        // "19.00" in small print is 19.0¢ with its sign read as a digit.
        val inCents = near.filter { it.height < main.height * 0.65 && it.form == PriceForm.POINT && !it.hasSign && it.multiBuy == null && partOf[it] !== main }
            .firstNotNullOfOrNull { a -> unitPriceIn(a, main.cents, sizes) }
        val unreadable = near.filter { it.form == PriceForm.UNSIGNED && amounts.isBritish }
        val others = near - unreadable.toSet() - setOfNotNull(inCents?.unlabelled)
        val unexplained = others.filter { it.multiBuy == null }
        val countOffers = level.countOffers.filter { region.has(it.words) }
        val countOffer = countOffers.minByOrNull { abs(it.place.centerY - main.place.centerY) }
        val found = labelled(region, others + main)
        val offerLabels = found.keys.filter { label -> countOffers.any { o -> o.words.any { it in label.line } } }.toSet()
        val labels = found - offerLabels

        val all = listOf(main) + others.filter { it.form != PriceForm.LOOSE }
        val singles = all.filter { it.multiBuy == null }
        val offered = all.firstOrNull { it.multiBuy != null }
        val single = singles.firstOrNull { it === main } ?: singles.maxByOrNull { it.height }
        val needsCard = offered != null && labels.any { it.key.label == Label.MEMBER && it.value === offered }
        val roles = if (single == null) Roles(main, null, null, clear = !needsCard)
        else roles(single, singles - single, labels.filterValues { it !== offered }, saves)
        // An offer that needs a card has no place in the result, and one that saves nothing was misread.
        val priced = offered?.takeIf { single == null || !needsCard && isPlausibleOffer(it, roles.price.cents) }?.multiBuy
        val confirmed = listOfNotNull(roles.price, roles.member, roles.regular)
        val sizeCheck = if (main.form == PriceForm.LOOSE) amounts.unitPrices.first { u -> main.words.any { it in u.words } }.printed!!
            .let { SizeCheck(PackSize(1.0, it.unit), it, agrees = true, contradicts = false) }
        else inCents ?: check(confirmed.map { it.cents }, sizes + listOfNotNull(name.size), units, unexplained)
        // An unexplained number under the price is most likely its unit price. If the size does not fit it, the size is wrong.
        val size = sizeCheck.size.takeIf { sizeCheck.agrees || units.isNotEmpty() || unexplained.none { labels.isEmpty() && isSmallPrintUnder(it, main) } }
        val hasSize = sizes.isNotEmpty() || name.size != null
        val lonePer = level.loneWeights.firstOrNull { units.isEmpty() && !hasSize && region.has(it.words) }?.unit
        val soldPer = if (main.form == PriceForm.LOOSE) sizeCheck.size?.unit
        else lonePer ?: units.firstNotNullOfOrNull { it.printed?.takeIf { u -> isPerWeight(u) && u.cents.roundToLong() in listOf(roles.price.cents, roles.member?.cents) } }?.unit
            ?.takeIf { !hasSize }
        val paidFor = countOffer?.takeIf {
            offered == null && single != null && soldPer == null && roles.price !== roles.member && it.isClear(roles.price.cents) && !needsCard(it, offerLabels + labels.keys)
        }
        val multiBuy = priced ?: paidFor?.let { MultiBuy(it.quantity, it.paid * roles.price.cents) }
        // "£0.25/each" says no more than the price, and does not make a bulb of garlic comparable with a pineapple.
        val unitPrice = sizeCheck.unitPrice?.takeUnless {
            size == null && it.unit == SizeUnit.COUNT && it.per == 1.0 && it.cents.roundToLong() == roles.price.cents
        }
        val saveCheck = roles.regular != null && saves.any { roles.regular.cents - it.cents == (roles.member ?: roles.price).cents }

        val repeated = repeats.mapNotNull { it.printed?.cents?.roundToLong() }
        val verified = sizeCheck.agrees || saveCheck || confirmed.any { it.cents in repeated }
        val parts = listOf(name.text.isNotEmpty(), size != null, units.isNotEmpty() || sizeCheck.unitPrice != null).count { it } +
            (if (labels.values.any { it != null } || saves.isNotEmpty() || countOffers.isNotEmpty() || others.any { it.cents == main.cents }) 1 else 0)
        val formOk = confirmed.all { amount ->
            when (amount.form) {
                PriceForm.POINT, PriceForm.CENTS -> parts >= 1
                PriceForm.RAISED, PriceForm.SIGNED -> parts >= 2
                PriceForm.WHOLE, PriceForm.BARE, PriceForm.UNSIGNED, PriceForm.LOOSE -> false
            }
        }
        val allClear = roles.clear && unreadable.isEmpty() && main.form != PriceForm.LOOSE && (offered == null || needsCard || priced != null) &&
            countOffer?.isClear(roles.price.cents) != false && lonePer == null
        // Between the words of two labels a price may be for either.
        val isSettled = region.endsLabel != null || name.words.any { it.place.overlapX(main.place) > 0 }
        val used = (listOf(main) + listOfNotNull(roles.price, roles.member, roles.regular, offered, sizeCheck.unlabelled)).flatMap { it.words } + name.words +
            sizes.flatMap { it.words } + units.flatMap { it.words } + saves.flatMap { it.words } + found.keys.flatMap { it.words } +
            countOffers.flatMap { it.words }
        return Interpretation(
            priceCents = roles.price.cents,
            memberCents = roles.member?.cents,
            multiBuy = multiBuy,
            paidFor = paidFor?.paid,
            soldPer = soldPer,
            size = size,
            unitPrice = unitPrice,
            name = name.text,
            verified = verified,
            contradicted = sizeCheck.contradicts && !saveCheck || repeated.isNotEmpty() && confirmed.none { it.cents in repeated },
            certain = allClear && (verified || formOk && isSettled),
            isBare = allClear && !verified && parts == 0 && confirmed.all { it.form == PriceForm.POINT || it.form == PriceForm.CENTS },
            parts = parts,
            rivals = rivalSizes(sizes) + rivals(units.map { it.place }) + rivals(countOffers.map { it.place }) + far.size + (if (hasColumnBeyond(region)) 1 else 0),
            loneMember = roles.price === roles.member,
            isOneLabel = roles.price === main || roles.clear,
            words = used.distinct(),
        )
    }

    private fun isPerWeight(unit: UnitPrice) = unit.per == 1.0 && (unit.unit == SizeUnit.KG || unit.unit == SizeUnit.LB)

    /** A card named in the offer's own line or right under it. */
    private fun needsCard(offer: CountOffer, labels: Set<LabelReading>) = labels.any { label ->
        label.label == Label.MEMBER && (offer.words.any { it in label.line } ||
            label.place.overlapX(offer.place) > 0 && label.place.top - offer.place.bottom in -offer.place.height * 0.3..offer.place.height * 1.4)
    }

    /** Two of a kind side by side on one level belong to two tags. */
    private fun rivals(places: List<Place>): Int = places.withIndex().count { (i, a) ->
        places.drop(i + 1).any { b -> abs(a.centerY - b.centerY) < max(a.height, b.height) * 1.2 && a.overlapX(b) < 0 }
    }

    /** Four or more left-aligned lines that start right of the price are the next tag, even if its own price is hidden. */
    private fun hasColumnBeyond(region: Region): Boolean {
        val h = region.anchor.height
        val starts = page.band(region.top, region.bottom).phrases.filter { it.place.left > region.anchor.place.right && region.holds(it.words.first().place) }.map { it.place.left }
        return starts.any { a -> starts.count { b -> abs(a - b) < h * 0.2 } >= 4 }
    }

    private fun rivalSizes(sizes: List<SizeReading>): Int = sizes.withIndex().count { (i, a) ->
        sizes.drop(i + 1).any { b ->
            a.place.overlapX(b.place) < 0 && (a.printed ?: a.afterDash)?.dimension == (b.printed ?: b.afterDash)?.dimension
        }
    }

    // --- which price is which ----------------------------------------------------------------------------------

    private class Roles(
        val price: Amount,
        val member: Amount?,
        val regular: Amount?,
        /** Every price on the tag has a known meaning. */
        val clear: Boolean,
    )

    private fun labelled(region: Region, prices: List<Amount>): Map<LabelReading, Amount?> =
        amounts.labels.filter { region.has(it.words) || it.line.any { w -> prices.any { p -> w in p.words } } }.associateWith { label ->
            prices.firstOrNull { p -> p.words.any { it in label.line } } ?: prices.minByOrNull { p ->
                val beside = p.place.overlapY(label.place) > 0 && label.place.right <= p.place.left + p.height * 0.3
                val above = label.place.centerY < p.place.centerY
                when {
                    beside -> 0.0
                    above -> p.place.top - label.place.bottom
                    else -> Double.MAX_VALUE
                }
            }?.takeIf { p -> p.place.centerY > label.place.top }
                ?: prices.filter { p -> label.label == Label.MEMBER && isRightUnder(label, p) && (partOf[p] in prices || amounts.isBritish && !hasOwnPrice(label)) }
                    .maxByOrNull { it.place.bottom }
        }

    private fun roles(main: Amount, others: List<Amount>, labels: Map<LabelReading, Amount?>, saves: List<SaveReading>): Roles {
        fun with(label: Label) = labels.entries.filter { it.key.label == label }.mapNotNull { it.value }.minByOrNull { it.cents }
        val member = with(Label.MEMBER)
        val sale = with(Label.SALE)
        val regular = with(Label.REGULAR)
        val plain = others.filter { it !== member && it !== sale && it !== regular && it.cents != main.cents && it.cents > main.cents }
            .filter { it.form != PriceForm.WHOLE && (it.height > main.height * SMALL_PRINT || labels.isNotEmpty() || saves.isNotEmpty()) }.maxByOrNull { it.height }
        if (member != null) {
            val anyone = sale?.takeIf { it !== member } ?: plain ?: regular?.takeIf { it !== member } ?: main.takeIf { it !== member }
                ?: return Roles(member, member, null, clear = false)
            if (anyone.cents <= member.cents) return Roles(anyone, null, null, clear = false)
            return Roles(anyone, member, regular ?: anyone, clear = true)
        }
        if (sale != null) return Roles(sale, null, regular ?: plain, clear = plain == null || plain.cents > sale.cents)
        // Two prices and no readable reason for the lower one. It may need a card, so the higher one counts.
        if (plain != null) return Roles(plain, main, plain, clear = false)
        others.firstOrNull { partOf[it] === main && it.cents < main.cents }?.let { return Roles(main, it, main, clear = false) }
        return Roles(main, null, regular?.takeIf { it !== main }, clear = regular !== main || saves.isEmpty())
    }

    // --- price against size and unit price ---------------------------------------------------------------------

    private class SizeCheck(
        val size: PackSize?,
        val unitPrice: UnitPrice?,
        val agrees: Boolean,
        val contradicts: Boolean,
        /** A small amount that turned out to be the unit price. */
        val unlabelled: Amount? = null,
    )

    private fun unitPriceIn(small: Amount, cents: Long, sizes: List<SizeReading>): SizeCheck? {
        val size = sizes.firstNotNullOfOrNull { it.printed } ?: return null
        val implied = UnitPrice(small.cents / 10 / 10.0, size.unit)
        return SizeCheck(size, implied, agrees = true, contradicts = false, unlabelled = small)
            .takeIf { agrees(cents, size, implied, tolerance = 0.012, slackCents = 0.1) }
    }

    private fun check(prices: List<Long>, sizes: List<SizeReading>, units: List<UnitReading>, others: List<Amount>): SizeCheck {
        for (cents in prices) for (unit in units) for (size in sizes) {
            val s = size.printed ?: continue
            val u = unit.printed ?: continue
            if (agrees(cents, s, u)) return SizeCheck(matchDimension(s, u), u, agrees = true, contradicts = false)
        }
        // A reading with a restored point or a dropped case count needs a much closer match to count.
        for (cents in prices) for (unit in units) for (size in sizes) {
            val sizeReadings = listOfNotNull(size.printed, size.afterDash).map { it to 0 } + size.shifted.map { it to 1 }
            val unitReadings = listOfNotNull(unit.printed).map { it to 0 } + unit.shifted.map { it to if (it in unit.usual) 1 else 3 }
            val fitting = sizeReadings.flatMap { s -> unitReadings.map { u -> Triple(s.first, u.first, s.second + u.second) } }
                .filter { (s, u) -> agrees(cents, s, u, tolerance = 0.006, slackCents = 0.0) }
            val fewest = fitting.minOfOrNull { it.third } ?: continue
            val likely = fitting.filter { it.third == fewest }
            val amounts = likely.map { it.first.baseAmount }
            // "85 OZ" at "9.00" may be 85 oz at 9.0¢ or .85 oz at $9.00. The price is right either way, the size is anyone's guess.
            if (fewest >= 3 || amounts.max() > amounts.min() * 1.01) return SizeCheck(null, null, agrees = true, contradicts = false)
            return likely.first().let { (s, u) -> SizeCheck(matchDimension(s, u), u, agrees = true, contradicts = false) }
        }
        val size = sizes.firstOrNull { s -> s.printed != null && units.any { u -> u.printed != null && matchDimension(s.printed, u.printed) != null } }?.printed
            ?: sizes.mapNotNull { it.printed }.let { all -> all.firstOrNull { it.dimension != Dimension.COUNT } ?: all.firstOrNull() }
        val unit = units.firstNotNullOfOrNull { it.printed }
        if (size != null && unit == null) {
            // The words "per ounce" are often too small to read, the amount next to the price is not.
            for (cents in prices) for (other in others) {
                val implied = UnitPrice(other.cents.toDouble(), size.unit)
                if (other.cents < cents && other.form != PriceForm.BARE && agrees(cents, size, implied, tolerance = 0.012, slackCents = 0.6)) {
                    return SizeCheck(size, implied, agrees = true, contradicts = false, unlabelled = other)
                }
            }
        }
        if (size != null && unit == null) {
            val per = if (size.unit == SizeUnit.G || size.unit == SizeUnit.ML) 100.0 else 1.0
            for (cents in prices) for (perUnit in units.mapNotNull { it.centsPerUnknownUnit }) {
                val implied = UnitPrice(perUnit, size.unit, per)
                if (agrees(cents, size, implied)) return SizeCheck(size, implied, agrees = true, contradicts = false)
            }
        }
        val contradicts = size != null && units.any { u -> (u.printed ?: u.shifted.firstOrNull())?.let { matchDimension(size, it) } != null }
        return SizeCheck(size?.let { s -> unit?.let { matchDimension(s, it) } ?: s }, unit, agrees = false, contradicts = contradicts)
    }
}
