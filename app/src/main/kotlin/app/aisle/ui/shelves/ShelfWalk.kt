package app.aisle.ui.shelves

import app.aisle.core.itemKey
import app.aisle.core.map.Spellings
import app.aisle.data.Barcode
import app.aisle.data.Shelved
import app.aisle.ui.aisles.AisleChoice
import kotlinx.serialization.Serializable

/**
 * One walk along the shelves, from opening the screen to leaving it: what the map does not know about it. Has to outlive the app,
 * which Android may close while the phone is in a pocket.
 */
@Serializable
internal data class ShelfWalk(
    val sinceMillis: Long,
    /** When the user said where they are. */
    val aisleSinceMillis: Long = sinceMillis,
    val isLeftOut: Boolean = false,
    val isTypingOnly: Boolean = false,
    val unnamed: List<Unnamed> = emptyList(),
    val takenBack: List<TakenBack> = emptyList(),
    /** What the user calls a product, or its label does, by the key of what else was read for it. */
    val names: Map<String, String> = emptyMap(),
    /** Those that were typed or looked up. */
    val barcodes: Map<String, String> = emptyMap(),
    /** Barcodes the user did not want in the list. */
    val dropped: Set<String> = emptySet(),
    val sheet: ShelvesSheet? = null,
    val question: Together? = null,
) {
    @Serializable data class Unnamed(val digits: String, val aisleId: Long?, val atMillis: Long) {
        val code: String? get() = codeOf(digits)
    }

    @Serializable data class TakenBack(val itemKey: String, val name: String, val aisleId: Long?, val atMillis: Long)

    /** The user picked another aisle after [count] products were added. Perhaps the first one was a mistake. */
    @Serializable data class Together(val from: Long, val to: Long, val count: Int, val sinceMillis: Long)

    /** What was seen in one aisle since then, null for wherever it was, was in the other, null for that nobody can tell. */
    fun moved(from: Long?, to: Long?, sinceMillis: Long): ShelfWalk {
        fun placeOf(aisleId: Long?, atMillis: Long) = if ((from == null || aisleId == from) && atMillis >= sinceMillis) to else aisleId
        return copy(
            // What was seen in both of them is there once.
            unnamed = unnamed.map { it.copy(aisleId = placeOf(it.aisleId, it.atMillis)) }.distinctBy { ShelfWalk.codeOf(it.digits) to it.aisleId },
            takenBack = takenBack.map { it.copy(aisleId = placeOf(it.aisleId, it.atMillis)) }.distinctBy { it.itemKey to it.aisleId },
        )
    }

    companion object {
        /** The same for every form of a barcode, null for a number that means nothing outside the shop that printed it. */
        fun codeOf(digits: String): String? = Barcode.readings(digits).firstOrNull()?.takeUnless { it.isPrintedInShop }?.cacheKey
    }
}

/** What is known on the walk, and how it looks in the list. [unsureSince] is as in [app.aisle.aisles.AisleNow.unsureSinceMillis]. */
internal class ShelvesNow(val walk: ShelfWalk, val shelved: List<Shelved>, val aisle: AisleChoice, private val unsureSince: Long?) {
    val here: Long? get() = aisle.aisle?.id

    /** As it would be if the user were there. */
    fun whereAisleIs(id: Long?) = ShelvesNow(walk, shelved, aisle.copy(aisle = aisle.aisles.find { it.id == id }, question = null), unsureSince = null)
    private val isUnsure get() = aisle.question != null

    /** Under which names products are known where the user is. While that is not certain, both aisles count. */
    private val namesHere: List<String> by lazy {
        val question = aisle.question
        shelved.filter { here == null || it.aisle?.id == here || question != null && (it.aisle == null || it.aisle.id == question.id) }.map { it.name }
    }

    /** What to note a product down as that was read as [name]. Null when the user took it back. */
    fun nameFor(name: String, spellings: Spellings): String? {
        val wanted = walk.names[itemKey(name)] ?: name
        if (walk.takenBack.any { it.itemKey == itemKey(wanted) && it.aisleId == here }) return null
        return spellings.find(wanted, namesHere) ?: wanted
    }

    /** What was noted down under this name on the walk where the user is, null if it was not or was known there before. */
    fun newHere(name: String): Shelved? {
        val key = itemKey(name)
        return shelved.find { it.itemKey == key && it.notedAtMillis != null && !it.wasThere && isHere(it) }
    }

    private fun isHere(product: Shelved) = if (isWaiting(product)) isUnsure else product.aisle?.id == here

    private fun isWaiting(product: Shelved) =
        isUnsure && product.aisle == null && product.notedAtMillis.let { it != null && unsureSince != null && it >= unsureSince }

    fun finds(lookUps: Map<String, LookUp>): List<Find> {
        val knownSomewhere by lazy { shelved.filter { it.wasThere }.map { it.itemKey }.toSet() }
        val products = shelved.mapNotNull { one ->
            val at = one.notedAtMillis ?: return@mapNotNull null
            val isKnown = one.wasThere || one.aisle == null && one.itemKey in knownSomewhere
            Find.Product(
                one.name, one.aisle?.name, if (isKnown) FindStatus.KNOWN else FindStatus.NEW, isWaiting(one), one.itemKey, one.aisle?.id, at,
            )
        }
        val takenBack = walk.takenBack.map {
            Find.Product(it.name, nameOf(it.aisleId), FindStatus.TAKEN_BACK, isWaiting = false, it.itemKey, it.aisleId, it.atMillis)
        }.filter { back -> products.none { it.id == back.id } }
        val unnamed = walk.unnamed.map {
            val isWaiting = isUnsure && it.aisleId == here && unsureSince != null && it.atMillis >= unsureSince
            Find.Unnamed(it.digits, nameOf(it.aisleId), lookUps[it.code] ?: LookUp(), isWaiting, it.aisleId, it.atMillis)
        }
        return (products + takenBack + unnamed).sortedByDescending {
            when (it) {
                is Find.Product -> it.atMillis
                is Find.Unnamed -> it.atMillis
            }
        }
    }

    fun together(): Together? = walk.question?.let { Together(it.count, nameOf(it.from) ?: return null, nameOf(it.to) ?: return null) }

    private fun nameOf(aisleId: Long?) = aisle.aisles.find { it.id == aisleId }?.name
}
