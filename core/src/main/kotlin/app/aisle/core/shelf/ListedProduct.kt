package app.aisle.core.shelf

import app.aisle.core.Dimension
import app.aisle.core.PackSize
import app.aisle.core.diet.ProductFacts
import app.aisle.core.itemKey
import app.aisle.core.receipt.NameMatcher
import app.aisle.core.receipt.SHOPS
import app.aisle.core.trip.Categories
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** What the product list says about a barcode. [name] starts with the brand. */
data class ListedProduct(val name: String, val size: PackSize?)

/** Null when the list has no name for it. */
fun listedProduct(facts: ProductFacts): ListedProduct? {
    val name = TagNames.withoutSize(facts.name.trim())
    val brands = facts.brand.orEmpty().split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
    val full = when {
        name.isEmpty() -> brands.firstOrNull() ?: return null
        brands.isEmpty() || brands.any { name.hasWordsOf(it) } -> name
        else -> brands.firstOrNull { it.hasWordsOf(name) } ?: "${brands.first()} $name"
    }
    // Some names are only what somebody typed to be rid of the question.
    if (brands.isEmpty() && full.lowercase().filterNot { it.isWhitespace() }.toSet().size < 3) return null
    val size = facts.quantityText?.let { SizeParser.parse(it.replace(times, " x ")) } ?: SizeParser.parse(facts.name)
    return ListedProduct(full, size?.takeIf { it.dimension == Dimension.COUNT || it.baseAmount >= LEAST_GRAMS_OR_ML })
}

/** "4*75g" */
private val times = Regex("(?<=\\d)\\s*\\*\\s*(?=\\d)")
private const val LEAST_GRAMS_OR_ML = 1.0

/** "Hartleys Jam" has the words of "Hartley's". */
private fun String.hasWordsOf(other: String): Boolean = " ${plain(this)} ".contains(" ${plain(other)} ")

private fun plain(name: String) = itemKey(name.replace(apostrophes, "")).split(' ').joinToString(" ") { it.removeSuffix("s") }

private val apostrophes = Regex("['\u2019\u2018`]")

/** What to do with the name on a tag whose barcode is listed. */
internal enum class NameFit {
    /** Missing, garbled, or no more than a part of the listed name, which takes its place. */
    LISTED,

    /** The same product in other words, clearly read. */
    OWN,

    /** Another product: the barcode belongs elsewhere, or the label is odd. */
    OTHER,
}

/** Remembers the names it has compared, so keep one for a whole shelf. */
internal class TagNameCheck {
    private var names = NameMatcher()
    private val known = HashMap<Pair<String, String>, NameFit>()

    fun fit(read: String, listed: String): NameFit {
        if (read.isBlank()) return NameFit.LISTED
        if (known.size > 1_000) {
            known.clear()
            names = NameMatcher()
        }
        return known.getOrPut(read to listed) { judge(read, listed) }
    }

    /** Whether [read] says enough to be sure of the same product on another label. A brand alone may be on several. */
    fun isWhole(read: String, listed: String): Boolean =
        fit(read, listed) != NameFit.OTHER && read.isNotBlank() && names.difference(listed, read).onlyWanted.isEmpty()

    private fun judge(read: String, listed: String): NameFit {
        val difference = names.difference(listed, read)
        val more = difference.onlyRead.filter { isWord(it) }
        return when {
            difference.contradict -> NameFit.OTHER
            // "Tesco baked beans" are not Heinz.
            difference.alsoRead.any { it in SHOPS } && difference.onlyWanted.isNotEmpty() -> NameFit.OTHER
            more.isEmpty() -> if (difference.onlyWanted.isEmpty() && difference.alsoRead.any(::isWord)) NameFit.OWN else NameFit.LISTED
            difference.readShare == 0.0 -> NameFit.OTHER
            difference.onlyWanted.isEmpty() -> NameFit.OWN
            // "Tomato soup" and "tomato ketchup": each has something the other should have had.
            more.any(::isGrocery) -> NameFit.OTHER
            // "Tayto cheese and onion" and "cheese and onion crisps", but not "Avonmore custard" and "Avonmore milk".
            difference.onlyWanted.singleOrNull()?.let(names::isForm) == true && difference.shared.any { isGrocery(it) || names.isForm(it) } &&
                min(difference.readShare, difference.wantedShare) >= 0.5 -> NameFit.OWN
            else -> NameFit.OTHER
        }
    }

    private fun isGrocery(word: String) = Categories.of(word) != null

    /** Rather than what glare leaves of one. */
    private fun isWord(text: String) = isGrocery(text) || text.length >= 4 && text.all { it.isLetter() } && text.any { it in "aeiouy" }
}

/** Whether the name on the tag can be that of the [product] its barcode stands for. A missing one can. */
fun ShelfTag.isOf(product: ListedProduct): Boolean = TagNameCheck().fit(name, product.name) != NameFit.OTHER

/** The tag with what the list knows about its barcode. Prices and offers are always those that were read. */
fun ShelfTag.with(product: ListedProduct): ShelfTag = with(product, TagNameCheck().fit(name, product.name))

internal fun ShelfTag.with(product: ListedProduct, fit: NameFit): ShelfTag {
    if (fit == NameFit.OTHER) return this
    val listed = product.size?.let { if (printedUnitPrice == null) it else matchDimension(it, printedUnitPrice) }
    val fitsUnitPrice = listed != null && printedUnitPrice != null &&
        listOfNotNull(priceCents, memberPriceCents).any { agrees(it, listed, printedUnitPrice) }
    val unitPriceDiffers = size == null && listed != null && printedUnitPrice != null && !fitsUnitPrice
    val isPack = fitsUnitPrice && !name.contains(loose)
    val sizeDiffers = size != null && product.size != null && !isSameAmount(size, product.size)
    return copy(
        name = if (fit == NameFit.LISTED) product.name else name,
        readAs = if (fit == NameFit.LISTED) name else null,
        size = size ?: listed.takeIf { soldPer == null || isPack },
        soldPer = soldPer.takeUnless { isPack },
        quality = if (unitPriceDiffers || sizeDiffers) ReadQuality.DOUBTFUL else if (isBare) ReadQuality.GOOD else quality,
        isBare = false,
    )
}

/** The list gives a kilo as the size of some things that are weighed at the till. */
private val loose = Regex("\\bLOOSE\\b", RegexOption.IGNORE_CASE)

/** Contributors mix up grams and millilitres, so only the amount counts. A number of packs says nothing about their weight. */
private fun isSameAmount(a: PackSize, b: PackSize): Boolean {
    fun differ(x: Double, y: Double) = abs(x - y) > 0.02 * max(x, y)
    fun pieces(size: PackSize) = if (size.dimension == Dimension.COUNT) size.baseAmount else size.packs.toDouble()
    if ((a.dimension == Dimension.COUNT) == (b.dimension == Dimension.COUNT)) return !differ(a.baseAmount, b.baseAmount)
    return pieces(a) == 1.0 || pieces(b) == 1.0 || !differ(pieces(a), pieces(b))
}

/**
 * [tags] with what the list knows about their barcodes. [products] holds null for a barcode that is not listed. Labels that read the
 * same are for the same product, so one whose barcode was not read shares that of another, if they read as the whole name.
 */
fun withProducts(tags: List<ShelfTag>, products: Map<ShelfTag, ListedProduct?>): List<ShelfTag> {
    val names = TagNameCheck()
    return tags.map { tag ->
        val product = if (tag in products) products[tag]
        else products.entries.firstOrNull { (key, it) -> it != null && ShelfComparer.isRepeat(key, tag) && names.isWhole(tag.name, it.name) }?.value
        product?.let { tag.with(it, names.fit(tag.name, it.name)) } ?: tag
    }
}
