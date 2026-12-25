package app.aisle.data

import app.aisle.core.diet.ProductFacts
import kotlinx.coroutines.flow.Flow

/** [asOfMillis] is when the facts were true: when they were downloaded, or when the label was photographed. */
data class CheckedProduct(val id: Long, val facts: ProductFacts, val asOfMillis: Long, val checkedAtMillis: Long)

/**
 * The products checked on the active trip. There is one list, which moves with the trip to another store, can be started
 * before the first store exists, and is emptied when the trip is finished. Of a photographed label only the text is kept.
 */
interface CompareRepository {
    /** Last checked first. */
    val checked: Flow<List<CheckedProduct>>

    /** Returns the id. A product that is already there, by barcode, keeps its id and gets the new facts. */
    suspend fun add(facts: ProductFacts, asOfMillis: Long): Long

    /** Blank names and ids that are gone are ignored. */
    suspend fun rename(id: Long, name: String)

    suspend fun remove(id: Long)

    suspend fun clear()

    /** Undo for [remove] and [clear], with the same ids and order. What was checked again meanwhile stays as it is. */
    suspend fun restore(products: List<CheckedProduct>)
}
