package app.aisle.data

import app.aisle.core.diet.ProductFacts

enum class FailReason { OFFLINE, BUSY, SERVER }

sealed interface ProductResult {
    data class Found(val facts: ProductFacts, val fetchedAtMillis: Long, val fromCache: Boolean) : ProductResult
    data object NotFound : ProductResult
    data class Failed(val reason: FailReason) : ProductResult
}

sealed interface SwapResult {
    data class Candidates(val products: List<ProductFacts>) : SwapResult
    data class Failed(val reason: FailReason) : SwapResult
}

interface ProductRepository {
    /**
     * Anything that is not a valid 8, 12, 13 or 14 digit retail barcode is [ProductResult.NotFound]. The barcode of
     * the facts is the one the product is listed under, which for a compressed one can be longer than what was scanned.
     */
    suspend fun lookup(barcode: String): ProductResult

    /**
     * Known products that share a category, most alike first and NOT yet checked against any diet: the caller must
     * check every one before offering it. Works without signal and never fails; empty when nothing is alike.
     */
    suspend fun swapCandidates(facts: ProductFacts): SwapResult
}
