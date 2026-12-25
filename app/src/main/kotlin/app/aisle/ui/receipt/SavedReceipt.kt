package app.aisle.ui.receipt

import app.aisle.core.MultiBuy
import app.aisle.core.receipt.Receipt
import app.aisle.core.receipt.ReceiptLine
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What was read so far as text, so that nobody has to photograph a long receipt twice. The photos are not kept. */
@Serializable
class SavedReceipt(
    private val parts: List<Part>,
    private val whole: Part?,
    private val list: List<Item>?,
    val savedPrices: Int?,
    val isCorrected: Boolean,
    val isMerged: Boolean,
    val listIsFixed: Boolean,
) {
    constructor(
        parts: List<Receipt>, whole: Receipt?, list: List<Expected>?, savedPrices: Int?, isCorrected: Boolean, isMerged: Boolean, listIsFixed: Boolean,
    ) : this(parts.map(::Part), whole?.let(::Part), list?.map(::Item), savedPrices, isCorrected, isMerged, listIsFixed)

    fun parts() = parts.map { it.toReceipt() }
    fun whole() = whole?.toReceipt()
    fun list() = list?.map { it.toExpected() }

    fun toText() = Json.encodeToString(this)

    @Serializable
    class Line(val name: String, val quantity: Int, val cents: Long)

    @Serializable
    class Part(val lines: List<Line>, val subtotal: Long?, val tax: Long?, val total: Long?) {
        constructor(r: Receipt) : this(r.lines.map { Line(it.name, it.quantity, it.totalCents) }, r.subtotalCents, r.taxCents, r.totalCents)

        fun toReceipt() = Receipt(lines.map { ReceiptLine(it.name, it.quantity, it.cents) }, subtotal, tax, total)
    }

    @Serializable
    class Item(
        val id: Long, val name: String, val quantity: Int, val cents: Long?, val offerQuantity: Int?, val offerCents: Long?,
        val isFromLastTime: Boolean, val inTrolley: Boolean,
    ) {
        constructor(e: Expected) : this(e.id, e.name, e.quantity, e.priceCents, e.offer?.quantity, e.offer?.totalCents, e.isFromLastTime, e.inTrolley)

        fun toExpected() = Expected(id, name, quantity, cents, offerQuantity?.let { MultiBuy(it, offerCents ?: 0) }, isFromLastTime, inTrolley)
    }

    companion object {
        fun from(text: String): SavedReceipt? = runCatching { Json.decodeFromString<SavedReceipt>(text) }.getOrNull()
    }
}
