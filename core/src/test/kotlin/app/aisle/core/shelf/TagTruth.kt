package app.aisle.core.shelf

import app.aisle.core.MultiBuy
import app.aisle.core.OcrBox
import app.aisle.core.PackSize
import app.aisle.core.UnitPrice
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** One tag as a person reads it in the photo. [priceCents] is null when the photo does not show it. */
internal class TruthTag(
    val box: OcrBox,
    val priceCents: Long?,
    val memberCents: Long?,
    val multiBuy: MultiBuy?,
    val name: String,
    val size: PackSize?,
    val unitPrices: List<UnitPrice>,
    /** False for tags the photo cuts off or that Open Prices does not list; reading them is no gain and no loss. */
    val counted: Boolean,
)

/** How the parser did on one photo. */
internal data class PhotoScore(
    val photo: String,
    val counted: Int,
    val found: Int,
    val foundGood: Int,
    val tags: Int,
    val good: Int,
    val wrong: Int,
    val wrongGood: Int,
    val sizes: Int,
    val sizesRight: Int,
    val unitPrices: Int,
    val unitPricesRight: Int,
    val names: Int,
    val namesRight: Int,
)

internal object TagTruth {
    val photos: List<String> = FixtureJson.resource("/ocr/tags/truth.json").asMap().keys
        .filter { TagTruth::class.java.getResource("/ocr/tags/$it.json") != null }

    fun of(photo: String): List<TruthTag> = FixtureJson.resource("/ocr/tags/truth.json").asMap()[photo].asList().map { t ->
        val m = t.asMap()
        TruthTag(
            box = m["box"].asBox(),
            priceCents = (m["price"] as Double?)?.toLong(),
            memberCents = (m["member"] as Double?)?.toLong(),
            multiBuy = (m["multi"] as List<*>?)?.let { (quantity, total) -> MultiBuy(quantity.asInt(), total.asInt().toLong()) },
            name = m["name"] as String,
            size = (m["size"] as String?)?.let { checkNotNull(SizeParser.parse(it)) { it } },
            unitPrices = (m["unit"] as List<*>?).orEmpty().map { checkNotNull(SizeParser.parseUnitPrice(it as String)) { it } },
            counted = m["counted"] as Boolean,
        )
    }

    fun match(tag: ShelfTag, truth: List<TruthTag>): TruthTag? =
        truth.maxByOrNull { shared(tag.box, it.box) }?.takeIf { shared(tag.box, it.box) > 0 }

    private fun shared(a: OcrBox, b: OcrBox): Long =
        max(0, min(a.right, b.right) - max(a.left, b.left)).toLong() * max(0, min(a.bottom, b.bottom) - max(a.top, b.top))

    /** A lone member price or a lone offer counts as right when it is reported as exactly that. */
    fun rightPrice(tag: ShelfTag, truth: TruthTag?): Boolean {
        if (truth == null) return false
        if (tag.multiBuy != null && tag.multiBuy != truth.multiBuy) return false
        if (tag.memberPriceCents != null && tag.memberPriceCents != truth.memberCents) return false
        val share = tag.multiBuy?.let { (it.totalCents + it.quantity - 1) / it.quantity }
        return tag.priceCents == truth.priceCents || (tag.priceCents == truth.memberCents && tag.memberPriceCents != null) || tag.priceCents == share
    }

    fun rightSize(tag: ShelfTag, truth: TruthTag?): Boolean =
        tag.size != null && truth?.size != null && tag.size.dimension == truth.size.dimension && near(tag.size.baseAmount, truth.size.baseAmount)

    fun rightUnitPrice(tag: ShelfTag, truth: TruthTag?): Boolean = tag.printedUnitPrice != null && truth != null &&
        truth.unitPrices.any { it.dimension == tag.printedUnitPrice.dimension && near(tag.printedUnitPrice.centsPerBase, it.centsPerBase) }

    /** Share of the true name's words that were read, forgiving one wrong letter in four. */
    fun nameScore(read: String, truth: String): Double {
        val want = itemWords(truth)
        val got = itemWords(read)
        if (want.isEmpty() || got.isEmpty()) return if (want.isEmpty() && got.isEmpty()) 1.0 else 0.0
        val hit = want.count { w -> got.any { distance(w, it) <= w.length / 4 } }
        val stray = got.count { g -> want.none { w -> distance(w, g) <= max(1, g.length / 3) } }
        return hit.toDouble() / want.size - stray.toDouble() / got.size
    }

    private fun itemWords(name: String) = name.uppercase().split(Regex("[^A-Z0-9]+")).filter { it.length > 2 }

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

    private fun near(a: Double, b: Double) = abs(a - b) <= 0.01 * b

    fun score(photo: String, log: File? = null): PhotoScore {
        val truth = of(photo)
        val tags = ShelfTagParser.parse(FixtureJson.frame("/ocr/tags/$photo.json"))
        val matched = tags.map { it to match(it, truth) }
        val right = matched.filter { (tag, t) -> rightPrice(tag, t) }
        val wrong = matched.filter { (tag, t) -> !rightPrice(tag, t) }
        val withSize = matched.filter { (tag, t) -> tag.size != null && t != null }
        val withUnit = matched.filter { (tag, t) -> tag.printedUnitPrice != null && t != null && t.unitPrices.isNotEmpty() }
        val withName = matched.filter { (tag, _) -> tag.name.isNotEmpty() }
        val counted = truth.filter { it.counted }
        log?.appendText("== $photo\n")
        for ((tag, t) in matched) log?.appendText(
            "  ${if (rightPrice(tag, t)) "ok   " else "WRONG"} ${tag.quality.toString().take(4)} ${tag.priceCents}/${tag.memberPriceCents}${tag.multiBuy?.let { " ${it.quantity} for ${it.totalCents}" } ?: ""} [${t?.priceCents}/${t?.memberCents}] " +
                "size=${tag.size?.let { "${it.packs}x${it.amount}${it.unit}" }}${if (tag.size != null && !rightSize(tag, t)) " BAD(${t?.size})" else ""} " +
                "unit=${tag.printedUnitPrice?.let { "%.2f/%.0f%s".format(it.cents, it.per, it.unit) }}${if (tag.printedUnitPrice != null && !rightUnitPrice(tag, t)) " BAD(${t?.unitPrices})" else ""} " +
                "name='${tag.name}' (${"%.2f".format(nameScore(tag.name, t?.name ?: ""))}) ${tag.box}${if (t?.counted == false) " uncounted" else ""}\n",
        )
        for (t in counted.filter { c -> right.none { it.second === c } }) log?.appendText("  missed ${t.priceCents} ${t.name} ${t.box}\n")
        return PhotoScore(
            photo = photo,
            counted = counted.size,
            found = counted.count { c -> right.any { it.second === c } },
            foundGood = counted.count { c -> right.any { it.second === c && it.first.quality == ReadQuality.GOOD } },
            tags = tags.size,
            good = tags.count { it.quality == ReadQuality.GOOD },
            wrong = wrong.size,
            wrongGood = wrong.count { it.first.quality == ReadQuality.GOOD },
            sizes = withSize.size,
            sizesRight = withSize.count { (tag, t) -> rightSize(tag, t) },
            unitPrices = withUnit.size,
            unitPricesRight = withUnit.count { (tag, t) -> rightUnitPrice(tag, t) },
            names = withName.size,
            namesRight = withName.count { (tag, t) -> nameScore(tag.name, t?.name ?: "") >= 0.5 },
        )
    }
}
