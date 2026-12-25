package app.aisle.core.shelf

import app.aisle.core.Dimension
import app.aisle.core.MultiBuy
import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.core.PackSize
import app.aisle.core.UnitPrice
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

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
    val size: PackSize?,
    val unitPrice: UnitPrice?,
    val name: String,
    /** Two independent numbers on the tag agree with the price. */
    val verified: Boolean,
    val contradicted: Boolean,
    val certain: Boolean,
    val parts: Int,
    val rivals: Int,
    /** Only a price for members was readable. */
    val loneMember: Boolean,
    val words: List<Word>,
)

private class Candidate(val tag: ShelfTag, val place: Place, val read: Interpretation)

private val uncertainForms = setOf(PriceForm.BARE, PriceForm.WHOLE)

private class TagReader(private val page: TagPage, private val amounts: TagAmounts) {
    private val names = TagNames(page)

    fun read(): List<ShelfTag> {
        val out = mutableListOf<Candidate>()
        val claimed = mutableListOf<Place>()
        var typicalHeight = 0.0
        var waiting = amounts.prices.let { it - inLists(it) }
        // Smaller prices near a larger one are read as part of its tag first; those no tag claimed get their own turn.
        while (waiting.isNotEmpty()) {
            val leading = waiting.filter { a -> waiting.none { b -> leads(b, a) } }
            if (typicalHeight == 0.0) typicalHeight = leading.filter { it.form !in uncertainForms }.map { it.height }.median()
            val anchors = leading.map { Anchor(it.place, it) }
            val taken = leading.toMutableSet()
            TagRegions(page) { score(it) }.split(anchors + cutOffNumbers(anchors), claimed.toList()) { regions ->
                val places = mutableListOf<Place>()
                for (region in regions) {
                    val read = interpret(region) ?: continue
                    places += read.words.map { it.place }
                    taken += waiting.filter { a -> a.words.any { it in read.words } }
                    toTag(region, read, typicalHeight)?.let { out += Candidate(it, region.anchor.place, read) }
                }
                claimed += places
                places
            }
            // The same price again in small print is the same tag, even when the split left it on the wrong side.
            waiting = waiting.filter { a -> a !in taken && leading.none { it.cents == a.cents && leads(it, a) } }
        }
        return withoutLooseOffers(out)
    }

    /**
     * A lower price with no words of its own right beside another price is an offer on that same item, usually one that
     * needs a card. Without a readable reason for it, only the higher price is kept.
     */
    private fun withoutLooseOffers(found: List<Candidate>): List<ShelfTag> {
        fun needsCard(f: Candidate) = f.read.loneMember || amounts.labels.any { label ->
            label.label == Label.MEMBER && label.place.overlapX(f.place) > 0 && label.place.top - f.place.bottom in -f.place.height * 0.3..f.place.height * 1.4
        }
        val offers = found.filter { it.read.parts == 0 || needsCard(it) }.mapNotNull { offer ->
            val h = offer.place.height
            found.filter { it !== offer && it.tag.priceCents > offer.tag.priceCents && it.tag.memberPriceCents == null }
                .firstOrNull { offer.place.left - it.place.right in 0.0..h * 1.4 && abs(it.place.centerY - offer.place.centerY) < h * 0.6 }
                ?.let { offer to it }
        }
        return found.filter { f -> offers.none { it.first === f } }.map { f ->
            val offer = offers.firstOrNull { it.second === f }?.first ?: return@map f.tag
            if (needsCard(offer)) f.tag.copy(memberPriceCents = offer.tag.priceCents, box = f.tag.box + offer.tag.box)
            else f.tag.copy(quality = ReadQuality.DOUBTFUL)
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
                if (step in height * 0.6..height * 3.0 && abs(next.place.right - last.place.right) < height * 1.5 &&
                    height < min(last.height, next.height) * 1.6
                ) column += next
            }
            if (column.size >= 5) out += column
        }
        return out
    }

    private fun leads(b: Amount, a: Amount): Boolean = b !== a && b.height >= a.height * 1.25 &&
        abs(b.place.centerX - a.place.centerX) < 3 * b.height + b.place.width / 2 &&
        a.place.centerY - b.place.centerY in -4.5 * b.height..1.5 * b.height

    /** Large numbers that lost digits to the photo's edge or a neighbour: no price, but proof of another tag. */
    private fun cutOffNumbers(anchors: List<Anchor>): List<Anchor> {
        val taken = amounts.prices.flatMap { it.words }.toSet()
        return page.words.filter { w ->
            w !in taken && w.digits >= 1 && Regex("[$€£S]?[\\d.,]{2,5}").matches(w.upper) && anchors.any {
                w.place.height > it.height * 0.75 && abs(w.place.centerY - it.place.centerY) < it.height
            }
        }.map { Anchor(it.place, null) }
    }

    private fun score(region: Region): Double {
        val read = interpret(region) ?: return names.read(region).let { if (it.text.isEmpty()) 0.0 else 1.5 }
        return (if (read.verified) 6.0 else 0.0) - (if (read.contradicted) 1.0 else 0.0) + read.parts - 4.0 * read.rivals
    }

    private fun toTag(region: Region, read: Interpretation, typicalHeight: Double): ShelfTag? {
        val amount = region.anchor.amount ?: return null
        val box = read.words.map { it.box }.reduce(OcrBox::plus)
        val margin = amount.height
        val atEdge = amount.box.left < margin * 0.1 || amount.box.right > page.frame.width - margin * 0.1
        if (atEdge && !read.verified) return null
        if (amount.form in uncertainForms && !read.verified && read.parts < 2) return null
        if (read.parts == 0 && amount.height < typicalHeight * 0.6) return null
        val nearEdge = amount.box.left < margin * 0.6 || amount.box.right > page.frame.width - margin * 0.6
        val good = read.certain && !read.contradicted && (read.verified || !nearEdge)
        return ShelfTag(
            name = read.name,
            priceCents = read.priceCents,
            size = read.size,
            printedUnitPrice = read.unitPrice,
            multiBuy = read.multiBuy,
            box = box,
            quality = if (good) ReadQuality.GOOD else ReadQuality.DOUBTFUL,
            memberPriceCents = read.memberCents,
        )
    }

    private fun interpret(region: Region): Interpretation? {
        val main = region.anchor.amount ?: return null
        val (others, far) = amounts.prices.filter { it !== main && region.holds(it.words) && it.height <= main.height * 1.15 }
            .partition { abs(it.place.centerX - main.place.centerX) < main.height * 3.2 }
        val sizes = amounts.sizes.filter { region.holds(it.words) }
        val units = amounts.unitPrices.filter { region.holds(it.words) }
        val saves = amounts.saves.filter { region.holds(it.words) }
        val labels = labelled(region, others + main)
        val name = names.read(region, sizes)

        val roles = roles(main, others, labels, saves)
        val confirmed = listOfNotNull(roles.price, roles.member, roles.regular)
        val sizeCheck = check(confirmed.map { it.cents }, sizes + listOfNotNull(name.size), units, others)
        val saveCheck = roles.regular != null && saves.any { roles.regular.cents - it.cents == (roles.reduced ?: roles.price).cents }

        val verified = sizeCheck.agrees || saveCheck
        val parts = listOf(name.text.isNotEmpty(), sizeCheck.size != null, units.isNotEmpty() || sizeCheck.unitPrice != null).count { it } +
            (if (labels.values.any { it != null } || saves.isNotEmpty() || others.any { it.cents == main.cents }) 1 else 0)
        val formOk = confirmed.all { amount ->
            when (amount.form) {
                PriceForm.POINT, PriceForm.CENTS -> parts >= 1
                PriceForm.RAISED, PriceForm.SIGNED -> parts >= 2
                PriceForm.WHOLE, PriceForm.BARE -> false
            }
        }
        val used = (listOf(main) + listOfNotNull(roles.price, roles.member, roles.regular, sizeCheck.unlabelled)).flatMap { it.words } + name.words +
            sizes.flatMap { it.words } + units.flatMap { it.words } + saves.flatMap { it.words } + labels.keys.flatMap { it.words }
        return Interpretation(
            priceCents = roles.price.cents,
            memberCents = roles.member?.cents,
            multiBuy = main.multiBuy,
            size = sizeCheck.size,
            unitPrice = sizeCheck.unitPrice,
            name = name.text,
            verified = verified,
            contradicted = sizeCheck.contradicts && !saveCheck,
            certain = roles.clear && (verified || formOk),
            parts = parts,
            rivals = rivalSizes(sizes) + rivals(units.map { it.place }) + far.size + (if (hasColumnBeyond(region)) 1 else 0),
            loneMember = roles.price === roles.member,
            words = used.distinct(),
        )
    }

    /** Two of a kind side by side on one level belong to two tags. */
    private fun rivals(places: List<Place>): Int = places.withIndex().count { (i, a) ->
        places.drop(i + 1).any { b -> abs(a.centerY - b.centerY) < max(a.height, b.height) * 1.2 && a.overlapX(b) < 0 }
    }

    /** Four or more left-aligned lines that start right of the price are the next tag, even if its own price is hidden. */
    private fun hasColumnBeyond(region: Region): Boolean {
        val h = region.anchor.height
        val starts = page.phrases.filter { it.place.left > region.anchor.place.right && region.holds(it.words.first().place) }.map { it.place.left }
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
    ) {
        val reduced: Amount? get() = member
    }

    private fun labelled(region: Region, prices: List<Amount>): Map<LabelReading, Amount?> =
        amounts.labels.filter { region.holds(it.words) || it.line.any { w -> prices.any { p -> w in p.words } } }.associateWith { label ->
            prices.firstOrNull { p -> p.words.any { it in label.line } } ?: prices.minByOrNull { p ->
                val beside = p.place.overlapY(label.place) > 0 && label.place.right <= p.place.left + p.height * 0.3
                val above = label.place.centerY < p.place.centerY
                when {
                    beside -> 0.0
                    above -> p.place.top - label.place.bottom
                    else -> Double.MAX_VALUE
                }
            }?.takeIf { p -> p.place.centerY > label.place.top }
        }

    private fun roles(main: Amount, others: List<Amount>, labels: Map<LabelReading, Amount?>, saves: List<SaveReading>): Roles {
        fun with(label: Label) = labels.entries.filter { it.key.label == label }.mapNotNull { it.value }.minByOrNull { it.cents }
        val member = with(Label.MEMBER)
        val sale = with(Label.SALE)
        val regular = with(Label.REGULAR)
        val plain = others.filter { it !== member && it !== sale && it !== regular && it.cents != main.cents && it.cents > main.cents }
            .filter { it.form != PriceForm.WHOLE }.maxByOrNull { it.height }
        if (member != null) {
            val anyone = sale?.takeIf { it !== member } ?: plain ?: regular?.takeIf { it !== member }
                ?: return Roles(member, member, null, clear = false)
            if (anyone.cents <= member.cents) return Roles(anyone, null, null, clear = false)
            return Roles(anyone, member, regular ?: anyone, clear = true)
        }
        if (sale != null) return Roles(sale, null, regular ?: plain, clear = plain == null || plain.cents > sale.cents)
        if (plain != null) {
            // Two prices and no readable reason for the lower one. It may need a card, so the higher one counts.
            return Roles(plain, main, plain, clear = false)
        }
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

    private fun check(prices: List<Long>, sizes: List<SizeReading>, units: List<UnitReading>, others: List<Amount>): SizeCheck {
        for (cents in prices) for (unit in units) for (size in sizes) {
            val s = size.printed ?: continue
            val u = unit.printed ?: continue
            if (agrees(cents, s, u)) return SizeCheck(matchDimension(s, u), u, agrees = true, contradicts = false)
        }
        // A reading with a restored point or a dropped case count needs a much closer match to count.
        fun close(cents: Long, s: PackSize, u: UnitPrice) = agrees(cents, s, u, tolerance = 0.006, slackCents = 0.0)
        for (cents in prices) for (unit in units) for (size in sizes) {
            val plainSizes = listOfNotNull(size.printed, size.afterDash)
            val pairs = plainSizes.flatMap { s -> (listOfNotNull(unit.printed) + unit.shifted).map { s to it } } +
                size.shifted.flatMap { s -> listOfNotNull(unit.printed).map { s to it } }
            pairs.firstOrNull { (s, u) -> close(cents, s, u) }?.let { (s, u) ->
                return SizeCheck(matchDimension(s, u), u, agrees = true, contradicts = false)
            }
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
            for (cents in prices) for (perUnit in units.mapNotNull { it.centsPerUnknownUnit }) {
                val implied = UnitPrice(perUnit, size.unit)
                if (agrees(cents, size, implied)) return SizeCheck(size, implied, agrees = true, contradicts = false)
            }
        }
        val contradicts = size != null && units.any { u -> (u.printed ?: u.shifted.firstOrNull())?.let { matchDimension(size, it) } != null }
        return SizeCheck(size?.let { s -> unit?.let { matchDimension(s, it) } ?: s }, unit, agrees = false, contradicts = contradicts)
    }
}
