package app.aisle.core.shelf

import app.aisle.core.OcrBox
import app.aisle.core.PackSize
import app.aisle.core.UnitPrice
import app.aisle.core.itemKey
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Turns the tags read from successive frames into a steady list. A price shows only after it was read in at least
 * [needed] of the last [window] frames, and one that is showing gives way only to a price that has clearly replaced it.
 */
class ShelfTracker(private val needed: Int = 3, private val window: Int = 6) {
    private class Reading(val frame: Int, val tag: ShelfTag)

    /** The barcode on a tag. [apart] is as in [Standing], [frame] the last one it was seen in, [cents] the prices it was seen with. */
    private class Own(val digits: String, val product: ListedProduct?, val apart: Double, val frame: Int, val cents: Set<Long>)

    /** One physical tag on the shelf. [box] and [print] are where it should be in the current frame. */
    private class Track(val id: Int, var box: OcrBox, var print: TagPrint) {
        val readings = ArrayDeque<Reading>()

        /** How often each price was read since the tag came into view. */
        val votes = HashMap<Long, Int>()
        var lastSeen = 0

        /** False from when the picture moved in an unknown way until the tag is read again. */
        var isPlaced = true

        /** As it was read. The next frames are compared with this, never with a name from the product list. */
        var shown: ShelfTag? = null

        /** Barcodes from frames before this one may have been on another tag. */
        var since = 0
        var own: Own? = null

        /** Another barcode seen in the place of [own]. */
        var rival: String? = null
        var fit: NameFit? = null

        /** [shown], with what the list knows about its barcode. */
        var named: ShelfTag? = null
        val namesSoFar = mutableSetOf<String>()
    }

    /** How the picture moved since the last frame. */
    private class Motion(val scale: Double, val dx: Double, val dy: Double) {
        fun apply(b: OcrBox) = OcrBox(
            (b.left * scale + dx).toInt(), (b.top * scale + dy).toInt(), (b.right * scale + dx).toInt(), (b.bottom * scale + dy).toInt(),
        )
    }

    /** [likeness] is about what the tag says, by name too if it [isNamed], and [apart] about where it is, in widths of the tag. */
    private class Match(val track: Track, val tag: ShelfTag, val isNamed: Boolean, val likeness: Double, val apart: Double, val score: Double)

    private var frame = 0
    private var tracksSoFar = 0
    private var motionIsKnown = false
    private val hasBarcodes get() = tracks.any { it.own != null }
    private val tracks = mutableListOf<Track>()

    /** Tags in the order they were first shown, those seen earlier first. */
    private val shown = mutableListOf<Track>()

    /** Forgets everything. Barcodes found in frames from before are ignored when they arrive. */
    fun reset() {
        frame = 0
        tracks.clear()
        shown.clear()
    }

    fun add(tags: List<ShelfTag>): List<ShelfTag> {
        frame++
        val unmoved = pairs(tags, moved = false)
        val first = best(unmoved)
        val clear = first.filter { it.isClearAmong(unmoved) }
        val certain = fitted(first.filter { it.isOnlyOneAmong(tags) })
        val motion = certain ?: if (hasBarcodes) fitted(clear) else motion(first)
        if (motion != null) for (track in tracks) {
            track.box = motion.apply(track.box)
            track.print = track.print.map(motion::apply)
        }
        val pairs = if (motion != null) pairs(tags, moved = true) else unmoved
        val matched = best(pairs)
        val motionIsSure = certain != null || motion != null && (clear.isNotEmpty() || matched.count { it.apart < NEAR } >= 2)
        for (match in matched) if (!match.isClearAmong(if (motionIsSure) pairs else unmoved)) {
            forget(match.track)
            match.track.since = frame
        }
        val smallPrint = tags.filter { tag -> matched.none { it.tag === tag } && tracks.any { it.shown != null && tag.isSmallPrintOf(it) } }
        for (tag in tags) if (tag !in smallPrint) {
            val track = matched.firstOrNull { it.tag === tag }?.track ?: Track(++tracksSoFar, tag.box, tag.printOrBox).also { tracks += it }
            track.box = tag.box
            track.print = tag.printOrBox
            track.isPlaced = true
            track.lastSeen = frame
            track.readings += Reading(frame, tag)
            track.votes.merge(tag.priceCents, 1, Int::plus)
        }
        motionIsKnown = motion != null
        for (track in tracks) if (track.lastSeen != frame && tags.isNotEmpty() && !motionIsKnown) track.isPlaced = false
        for (track in tracks) {
            track.readings.removeAll { it.frame <= frame - window }
            if (track.lastSeen == frame) {
                val before = track.shown
                track.shown = settled(track)
                if (before != null && before.priceCents != track.shown?.priceCents) startAgain(track)
            }
        }
        shown += inShelfOrder(tracks.filter { it.shown != null && it !in shown }) { it.box }
        tracks.removeAll { frame - it.lastSeen >= if (it.shown != null) window * 2 else window }
        shown.removeAll { it !in tracks }
        return named()
    }

    /** What the last [add] returned, with what was learned since. */
    fun tags(): List<ShelfTag> = shown.mapNotNull { it.named }

    // --- barcodes ----------------------------------------------------------------------------------------------

    /** Where the tags are now, to join barcodes from this frame to them when those have been read. */
    fun inView(): TagsInView = TagsInView(
        frame,
        tracks.filter { it.lastSeen == frame || motionIsKnown && it.isPlaced && frame - it.lastSeen < needed }
            .map { TagsInView.Tag(it.id, it.readings.last().tag.priceCents, it.print, isRead = it.lastSeen == frame) },
    )

    /**
     * Gives tags the products that [TagsInView.join] found for them, null for a barcode that is not listed. A tag keeps the
     * closest barcode seen on it, until another one is seen twice in its place.
     */
    fun learn(found: Map<TagBarcode, ListedProduct?>): List<ShelfTag> {
        for ((barcode, product) in found) {
            val track = tracks.firstOrNull { it.id == barcode.track && it.since <= barcode.frame } ?: continue
            for (other in tracks) if (other.id in barcode.others && other.own?.digits == barcode.digits) forget(other)
            val own = track.own
            when {
                own != null && own.digits == barcode.digits -> {
                    track.own = Own(own.digits, product ?: own.product, min(own.apart, barcode.apart), barcode.frame, own.cents + barcode.cents)
                    track.rival = null
                }
                own == null || own.apart == SHARED || barcode.apart < own.apart - CLEARLY ||
                    barcode.apart < own.apart + CLEARLY && (own.product == null && product != null || track.rival == barcode.digits) -> {
                    forget(track)
                    track.own = Own(barcode.digits, product, barcode.apart, barcode.frame, setOf(barcode.cents))
                }
                barcode.apart < own.apart + CLEARLY -> track.rival = barcode.digits
            }
        }
        return named()
    }

    /** Names that tags were shown under until their barcode was read, and what each of those tags is called now. */
    fun renamed(): Map<String, String> = buildMap {
        val inUse = shown.mapNotNull { it.named?.name }.toSet()
        for (track in shown) {
            val name = track.named?.name?.takeIf { track.own?.product != null && track.fit == NameFit.LISTED } ?: continue
            for (before in track.namesSoFar) if (before !in inUse) put(before, name)
        }
    }

    /** Labels that shared the product of [track] lose it too. */
    private fun forget(track: Track) {
        val digits = track.own?.digits ?: return
        for (one in tracks) if (one === track || one.own?.digits == digits && one.own?.apart == SHARED) {
            one.own = null
            one.rival = null
            one.fit = null
        }
    }

    /** Another price took over, so this is another tag or the first price was misread. A barcode seen with the new price stays. */
    private fun startAgain(track: Track) {
        track.since = track.readings.first { it.tag.priceCents == track.shown?.priceCents }.frame
        track.namesSoFar.clear()
        if (track.own.let { it != null && it.frame < track.since }) forget(track)
    }

    private fun named(): List<ShelfTag> {
        // Labels that read the same are for the same product, if they read as the whole name.
        for (track in shown) if (track.own == null) {
            val same = shown.firstOrNull { one ->
                one.own?.product?.let { ShelfComparer.isRepeat(one.shown!!, track.shown!!) && names.isWhole(track.shown!!.name, it.name) } == true
            }
            track.own = same?.own?.let { Own(it.digits, it.product, SHARED, frame = 0, it.cents) }
        }
        for (track in shown) {
            val product = track.own?.takeIf { track.shown?.priceCents in it.cents }?.product
            track.fit = product?.let { fit(track, it) }
            track.named = if (product == null) track.shown else track.shown?.with(product, track.fit!!)
            track.named?.name?.takeIf { it.isNotEmpty() }?.let { track.namesSoFar += it }
        }
        return tags()
    }

    /** Judged over several readings, and kept until most of them say otherwise, so that one odd reading changes nothing. */
    private fun fit(track: Track, product: ListedProduct): NameFit {
        val votes = track.readings.map { it.tag.name }.filter { it.isNotEmpty() }.map { names.fit(it, product.name) }
        val most = votes.groupingBy { it }.eachCount().maxByOrNull { it.value }
        return most?.takeIf { it.value * 2 > votes.size }?.key ?: track.fit ?: names.fit(track.shown?.name.orEmpty(), product.name)
    }

    /** A price per 100 g is taken for a tag of its own when the text beside it was not recognized. */
    private fun ShelfTag.isSmallPrintOf(track: Track): Boolean {
        val price = printOrBox.price
        return price.height * 2 < track.print.price.height &&
            price.centerX in track.box.left..track.box.right && price.centerY in track.box.top..track.box.bottom
    }

    // --- which tag is which ------------------------------------------------------------------------------------

    private fun pairs(tags: List<ShelfTag>, moved: Boolean): List<Match> =
        tracks.flatMap { track -> tags.mapNotNull { tag -> compare(track, tag, moved) } }

    /**
     * Labels without a name all look the same if their price is. A mix-up between them does not matter for the price, but the
     * barcode of one would name the other.
     */
    private fun Match.isClearAmong(pairs: List<Match>): Boolean {
        val here = pairs.firstOrNull { it.track === track && it.tag === tag } ?: return false
        val reach = if (track.lastSeen == frame - 1) 0.8 else NEAR
        return (isNamed || track.isPlaced && here.apart < reach) && pairs.none { other ->
            (other.track === track) != (other.tag === tag) && other.likeness > likeness - 0.5 && other.apart < 2 * here.apart
        }
    }

    private fun best(pairs: List<Match>): List<Match> {
        val out = mutableListOf<Match>()
        for (pair in pairs.sortedByDescending { it.score }) {
            if (out.none { it.track === pair.track || it.tag === pair.tag }) out += pair
        }
        return out
    }

    /** Null when [tag] cannot be the tag that [track] follows. */
    private fun compare(track: Track, tag: ShelfTag, moved: Boolean): Match? {
        val reach = max(max(track.box.width, tag.box.width), 2 * max(track.box.height, tag.box.height)).toDouble()
        fun between(a: OcrBox, b: OcrBox) = hypot((a.centerX - b.centerX).toDouble(), (a.centerY - b.centerY).toDouble()) / reach
        // Tags differ in how much of them was read, so where the price is says more than the middle of it all. When another number
        // was taken for the price, it is the other way round.
        val apart = between(track.print.price, tag.printOrBox.price)
        val nearest = min(apart, between(track.box, tag.box))
        val distance = if (moved) apart else null
        if (distance != null && distance > 0.8) return null
        // Without a tag to tell how the picture moved, only what was in the same spot a moment ago can be the same tag.
        val isHere = if (moved) nearest < NEAR else nearest < 0.2 && frame - track.lastSeen <= 2
        val known = track.readings.map { it.tag } + listOfNotNull(track.shown)
        val names = known.map { it.name }.filter { it.isNotEmpty() }.distinct()
        val alike = if (tag.name.isEmpty() || names.isEmpty()) null else names.maxOf { similarity(it, tag.name) }
        val samePrice = known.any { it.priceCents == tag.priceCents || it.memberPriceCents == tag.priceCents || it.priceCents == tag.memberPriceCents }
        val sizes = known.mapNotNull { it.size }
        val sizeFits = if (tag.size == null || sizes.isEmpty()) null else sizes.any { sameSize(it, tag.size) }
        val sameProduct = alike != null && alike >= 0.75 && sizeFits != false
        if (!samePrice && !(isHere && (alike == null || alike >= 0.4)) && !(sameProduct && !(moved && !isHere))) return null
        if (samePrice && alike != null && alike < 0.4 && !isHere) return null
        val likeness = (if (samePrice) 2.0 else 0.0) + (alike ?: 0.4) * 2 + when (sizeFits) {
            true -> 0.5
            false -> -0.5
            null -> 0.0
        }
        // Of tags that are just as much alike the nearest is meant.
        val far = if (distance != null) distance * 2 else min(apart, 5.0) * 0.01
        return Match(track, tag, alike != null, likeness, apart, likeness - far)
    }

    /** No other label, in this frame or before, could be meant. One without a name could be any at its price. */
    private fun Match.isOnlyOneAmong(tags: List<ShelfTag>): Boolean {
        fun isLike(other: ShelfTag) = other.priceCents == tag.priceCents &&
            (other.name.isEmpty() || tag.name.isEmpty() || similarity(other.name, tag.name) > 0.4)
        return track.readings.lastOrNull()?.tag?.priceCents == tag.priceCents && tags.none { it !== tag && isLike(it) } &&
            tracks.none { it !== track && it.readings.lastOrNull()?.tag?.let(::isLike) == true }
    }

    /** Fitted to pairs that are not confused with each other. */
    private fun motion(pairs: List<Match>): Motion? {
        val sure = pairs.filter { p ->
            pairs.none { it !== p && it.tag.priceCents == p.tag.priceCents && similarity(it.tag.name, p.tag.name) > 0.4 } &&
                p.track.readings.lastOrNull()?.tag?.priceCents == p.tag.priceCents
        }
        return fitted(sure)
    }

    private fun fitted(sure: List<Match>): Motion? {
        if (sure.isEmpty()) return null
        fun from(p: Match) = p.track.print.price
        fun to(p: Match) = p.tag.printOrBox.price
        val scales = sure.flatMapIndexed { i, a ->
            sure.drop(i + 1).mapNotNull { b ->
                val before = hypot((from(a).centerX - from(b).centerX).toDouble(), (from(a).centerY - from(b).centerY).toDouble())
                val after = hypot((to(a).centerX - to(b).centerX).toDouble(), (to(a).centerY - to(b).centerY).toDouble())
                if (before > 0 && after > 0) after / before else null
            }
        }
        val scale = if (scales.isNotEmpty()) scales.median() else {
            sure.map { to(it).height.toDouble() / max(1, from(it).height) }.median().takeIf { it in 0.8..1.25 }?.let { 1.0 } ?: return null
        }
        return Motion(
            scale,
            sure.map { to(it).centerX - from(it).centerX * scale }.median(),
            sure.map { to(it).centerY - from(it).centerY * scale }.median(),
        )
    }

    // --- what a tag says ---------------------------------------------------------------------------------------

    private fun settled(track: Track): ShelfTag? {
        val all = track.readings.map { it.tag }
        val cardPrices = (all + listOfNotNull(track.shown)).filter { it.priceCents > (it.memberPriceCents ?: Long.MAX_VALUE) }.map { it.memberPriceCents }
        // Known from other frames to need a card, so it says nothing about what anyone pays.
        val readings = all.filter { it.priceCents !in cardPrices }.ifEmpty { return track.shown?.copy(box = track.box, print = track.readings.last().tag.print) }
        val counts = readings.groupingBy { it.priceCents }.eachCount()
        val now = track.shown?.priceCents
        val leader = counts.entries.maxWith(compareBy({ it.value }, { if (it.key == now) 1 else 0 })).key
        val votes = counts.getValue(leader)
        val price = when {
            now == null -> leader.takeIf { votes >= needed && counts.none { it.key != leader && it.value == votes } } ?: return null
            // A rival that merely draws level would make the price flicker.
            leader != now && votes >= needed && (counts[now] ?: 0) * 4 <= votes -> leader
            else -> now
        }
        val own = readings.filter { it.priceCents == price }.ifEmpty { return track.shown?.copy(box = track.box, print = track.readings.last().tag.print, quality = ReadQuality.DOUBTFUL, isBare = false) }
        // One rival reading in five is a slip. Judged over all readings so far too, so that a slip does not unsettle a
        // tag that was read well for a while, nor a run of slips pass for the price it interrupts.
        val ever = track.votes.getValue(price)
        val disputed = counts.any { (rival, votes) ->
            val rivalEver = track.votes.getValue(rival)
            rival != price && (rivalEver * 2 >= ever || votes * 4 > own.size && rivalEver * 4 > ever)
        }

        val printed = majority(own.mapNotNull { it.printedUnitPrice }, ::sameUnitPrice)
        val size = majority(own.mapNotNull { it.size }, ::sameSize)
        val member = agreed(own) { it.memberPriceCents } ?: track.shown?.takeIf { it.priceCents == price && own.size < needed }?.memberPriceCents
        val offer = agreed(own) { it.multiBuy } ?: track.shown?.takeIf { it.priceCents == price && own.size < needed }?.multiBuy
        val fitted = size?.let { s -> printed?.let { matchDimension(s, it) } ?: s }
        val comparable = fitted != null && printed != null && fitted.dimension == printed.dimension
        val fits = comparable && listOfNotNull(price, member).any { agrees(it, fitted!!, printed!!) }
        val before = track.shown?.takeIf { it.priceCents == price }
        val soldPer = own.firstNotNullOfOrNull { it.soldPer } ?: before?.soldPer
        // A pack of a kilo costs what a kilo costs, and its size is not read in every frame.
        val isPack = own.any { it.size != null && it.soldPer == null } || own.none { it.size != null } && before?.size != null && before.soldPer == null
        val clear = !disputed && member != price
        val good = clear && if (comparable) fits else own.count { it.quality == ReadQuality.GOOD } * 2 >= own.size
        return ShelfTag(
            name = own.map { it.name }.filter { it.isNotEmpty() }.let(::typicalName) ?: track.shown?.name.orEmpty(),
            priceCents = price,
            size = fitted ?: track.shown?.size?.takeIf { own.none { it.size != null } },
            printedUnitPrice = printed ?: track.shown?.printedUnitPrice?.takeIf { own.none { it.printedUnitPrice != null } },
            multiBuy = offer,
            box = track.box,
            quality = if (good) ReadQuality.GOOD else ReadQuality.DOUBTFUL,
            memberPriceCents = member,
            isBare = clear && !good && !comparable && own.count { it.quality == ReadQuality.GOOD || it.isBare } * 2 >= own.size,
            print = track.readings.last().tag.print,
            soldPer = soldPer.takeUnless { isPack },
            paidFor = (own + listOfNotNull(before)).filter { it.multiBuy == offer }.firstNotNullOfOrNull { it.paidFor },
        )
    }

    /** A card price or an offer is a price too, and needs as many readings. */
    private fun <T : Any> agreed(tags: List<ShelfTag>, part: (ShelfTag) -> T?): T? =
        tags.mapNotNull(part).groupingBy { it }.eachCount().entries.filter { it.value >= needed }.maxByOrNull { it.value }?.key

    /** Null when two readings are equally common: neither can be trusted. */
    private fun <T : Any> majority(values: List<T>, same: (T, T) -> Boolean): T? {
        val votes = values.map { v -> v to values.count { same(it, v) } }
        val top = votes.maxOfOrNull { it.second } ?: return null
        val leaders = votes.filter { it.second == top }.map { it.first }
        return leaders.last().takeIf { last -> leaders.all { same(it, last) } }
    }

    /** The reading most like all the others. */
    private fun typicalName(names: List<String>): String? = names.maxByOrNull { name -> names.sumOf { similarity(it, name) } }

    /** Names repeat from frame to frame, and comparing them is the slowest part of following a tag. */
    private val compared = object : LinkedHashMap<Pair<String, String>, Double>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Pair<String, String>, Double>) = size > 2_000
    }

    private val names = TagNameCheck()

    /** 1 for equal names, 0 for unrelated ones; a letter misread here and there costs little. */
    private fun similarity(a: String, b: String): Double = if (a == b) 1.0 else compared.getOrPut(a to b) { compare(a, b) }

    private companion object {
        /** Of a product that was read on another label: further than any barcode of the tag itself. */
        const val SHARED = 2.0

        /** In widths of a tag: about how much its middle shifts when more or less of it is read. */
        const val NEAR = 0.35

        fun sameSize(a: PackSize, b: PackSize) = a.dimension == b.dimension && abs(a.baseAmount - b.baseAmount) <= 0.01 * max(a.baseAmount, b.baseAmount)

        fun sameUnitPrice(a: UnitPrice, b: UnitPrice) =
            a.dimension == b.dimension && abs(a.centsPerBase - b.centsPerBase) <= 0.01 * max(a.centsPerBase, b.centsPerBase)

        fun compare(a: String, b: String): Double {
            val x = itemKey(a)
            val y = itemKey(b)
            if (x == y) return 1.0
            if (x.isEmpty() || y.isEmpty()) return 0.0
            val words = max(shared(x.split(' '), y.split(' ')), shared(y.split(' '), x.split(' ')))
            return min(1.0, words)
        }

        /** Share of the letters in [a] that stand in words also found in [b]. */
        private fun shared(a: List<String>, b: List<String>): Double {
            val found = a.filter { w -> b.any { v -> distance(w, v) <= max(w.length, v.length) / 4 } }
            return found.sumOf { it.length }.toDouble() / a.sumOf { it.length }
        }

        private fun distance(a: String, b: String): Int {
            var row = IntArray(b.length + 1) { it }
            for (i in a.indices) {
                val next = IntArray(b.length + 1)
                next[0] = i + 1
                for (j in b.indices) next[j + 1] = minOf(next[j] + 1, row[j + 1] + 1, row[j] + if (a[i] == b[j]) 0 else 1)
                row = next
            }
            return row[b.length]
        }
    }
}
