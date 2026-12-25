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

    /** One physical tag on the shelf. [box] is where it should be in the current frame. */
    private class Track(var box: OcrBox) {
        val readings = ArrayDeque<Reading>()

        /** How often each price was read since the tag came into view. */
        val votes = HashMap<Long, Int>()
        var lastSeen = 0
        var shown: ShelfTag? = null
    }

    /** How the picture moved since the last frame. */
    private class Motion(val scale: Double, val dx: Double, val dy: Double) {
        fun apply(b: OcrBox) = OcrBox(
            (b.left * scale + dx).toInt(), (b.top * scale + dy).toInt(), (b.right * scale + dx).toInt(), (b.bottom * scale + dy).toInt(),
        )
    }

    private class Match(val track: Track, val tag: ShelfTag, val score: Double)

    private var frame = 0
    private val tracks = mutableListOf<Track>()

    /** Tags in the order they were first shown, those seen earlier first. */
    private val shown = mutableListOf<Track>()

    fun reset() {
        frame = 0
        tracks.clear()
        shown.clear()
    }

    fun add(tags: List<ShelfTag>): List<ShelfTag> {
        frame++
        val motion = motion(match(tags, moved = false))
        if (motion != null) tracks.forEach { it.box = motion.apply(it.box) }
        val matched = match(tags, moved = motion != null)
        for (tag in tags) {
            val track = matched.firstOrNull { it.tag === tag }?.track ?: Track(tag.box).also { tracks += it }
            track.box = tag.box
            track.lastSeen = frame
            track.readings += Reading(frame, tag)
            track.votes.merge(tag.priceCents, 1, Int::plus)
        }
        for (track in tracks) {
            track.readings.removeAll { it.frame <= frame - window }
            if (track.lastSeen == frame) track.shown = settled(track)
        }
        shown += inShelfOrder(tracks.filter { it.shown != null && it !in shown }) { it.box }
        tracks.removeAll { frame - it.lastSeen >= if (it.shown != null) window * 2 else window }
        shown.removeAll { it !in tracks }
        return shown.mapNotNull { it.shown }
    }

    // --- which tag is which ------------------------------------------------------------------------------------

    private fun match(tags: List<ShelfTag>, moved: Boolean): List<Match> {
        val pairs = tracks.flatMap { track -> tags.mapNotNull { tag -> score(track, tag, moved)?.let { Match(track, tag, it) } } }
        val out = mutableListOf<Match>()
        for (pair in pairs.sortedByDescending { it.score }) {
            if (out.none { it.track === pair.track || it.tag === pair.tag }) out += pair
        }
        return out
    }

    /** Null when [tag] cannot be the tag that [track] follows. */
    private fun score(track: Track, tag: ShelfTag, moved: Boolean): Double? {
        // Tags differ in how much of them was read, so their middles are only roughly comparable.
        val reach = max(max(track.box.width, tag.box.width), 2 * max(track.box.height, tag.box.height)).toDouble()
        val apart = hypot((track.box.centerX - tag.box.centerX).toDouble(), (track.box.centerY - tag.box.centerY).toDouble()) / reach
        val distance = if (moved) apart else null
        if (distance != null && distance > 0.8) return null
        // Without a tag to tell how the picture moved, only what was in the same spot a moment ago can be the same tag.
        val isHere = if (moved) apart < 0.35 else apart < 0.2 && frame - track.lastSeen <= 2
        val known = track.readings.map { it.tag } + listOfNotNull(track.shown)
        val names = known.map { it.name }.filter { it.isNotEmpty() }.distinct()
        val alike = if (tag.name.isEmpty() || names.isEmpty()) null else names.maxOf { similarity(it, tag.name) }
        val samePrice = known.any { it.priceCents == tag.priceCents || it.memberPriceCents == tag.priceCents || it.priceCents == tag.memberPriceCents }
        val sizes = known.mapNotNull { it.size }
        val sizeFits = if (tag.size == null || sizes.isEmpty()) null else sizes.any { sameSize(it, tag.size) }
        val sameProduct = alike != null && alike >= 0.75 && sizeFits != false
        if (!samePrice && !(isHere && (alike == null || alike >= 0.4)) && !(sameProduct && !(moved && !isHere))) return null
        if (samePrice && alike != null && alike < 0.4 && !isHere) return null
        return (if (samePrice) 2.0 else 0.0) + (alike ?: 0.4) * 2 + when (sizeFits) {
            true -> 0.5
            false -> -0.5
            null -> 0.0
        } - (distance ?: 0.0) * 2
    }

    /** Fitted to pairs that cannot be confused with any other. */
    private fun motion(pairs: List<Match>): Motion? {
        val sure = pairs.filter { p ->
            pairs.none { it !== p && it.tag.priceCents == p.tag.priceCents && similarity(it.tag.name, p.tag.name) > 0.4 } &&
                p.track.readings.lastOrNull()?.tag?.priceCents == p.tag.priceCents
        }
        if (sure.isEmpty()) return null
        fun from(p: Match) = p.track.box
        val scales = sure.flatMapIndexed { i, a ->
            sure.drop(i + 1).mapNotNull { b ->
                val before = hypot((from(a).centerX - from(b).centerX).toDouble(), (from(a).centerY - from(b).centerY).toDouble())
                val after = hypot((a.tag.box.centerX - b.tag.box.centerX).toDouble(), (a.tag.box.centerY - b.tag.box.centerY).toDouble())
                if (before > 0 && after > 0) after / before else null
            }
        }
        val scale = if (scales.isNotEmpty()) scales.median() else {
            sure.map { it.tag.box.height.toDouble() / max(1, from(it).height) }.median().takeIf { it in 0.8..1.25 }?.let { 1.0 } ?: return null
        }
        return Motion(
            scale,
            sure.map { it.tag.box.centerX - from(it).centerX * scale }.median(),
            sure.map { it.tag.box.centerY - from(it).centerY * scale }.median(),
        )
    }

    // --- what a tag says ---------------------------------------------------------------------------------------

    private fun settled(track: Track): ShelfTag? {
        val all = track.readings.map { it.tag }
        val cardPrices = (all + listOfNotNull(track.shown)).filter { it.priceCents > (it.memberPriceCents ?: Long.MAX_VALUE) }.map { it.memberPriceCents }
        // Known from other frames to need a card, so it says nothing about what anyone pays.
        val readings = all.filter { it.priceCents !in cardPrices }.ifEmpty { return track.shown?.copy(box = track.box) }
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
        val own = readings.filter { it.priceCents == price }.ifEmpty { return track.shown?.copy(box = track.box, quality = ReadQuality.DOUBTFUL) }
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
        val good = !disputed && member != price && if (comparable) fits else own.count { it.quality == ReadQuality.GOOD } * 2 >= own.size
        return ShelfTag(
            name = own.map { it.name }.filter { it.isNotEmpty() }.let(::typicalName) ?: track.shown?.name.orEmpty(),
            priceCents = price,
            size = fitted ?: track.shown?.size?.takeIf { own.none { it.size != null } },
            printedUnitPrice = printed ?: track.shown?.printedUnitPrice?.takeIf { own.none { it.printedUnitPrice != null } },
            multiBuy = offer,
            box = track.box,
            quality = if (good) ReadQuality.GOOD else ReadQuality.DOUBTFUL,
            memberPriceCents = member,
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

    /** 1 for equal names, 0 for unrelated ones; a letter misread here and there costs little. */
    private fun similarity(a: String, b: String): Double = if (a == b) 1.0 else compared.getOrPut(a to b) { compare(a, b) }

    private companion object {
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
