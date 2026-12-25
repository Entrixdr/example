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
    /** Anything that is not a valid 8, 12, 13 or 14 digit retail barcode is [ProductResult.NotFound]. */
    suspend fun lookup(barcode: String): ProductResult

    /**
     * Other products of the same kind, most popular first and NOT yet checked against any diet: the caller must check
     * every one before offering it. Empty when the product has no usable category.
     */
    suspend fun swapCandidates(facts: ProductFacts): SwapResult
}
