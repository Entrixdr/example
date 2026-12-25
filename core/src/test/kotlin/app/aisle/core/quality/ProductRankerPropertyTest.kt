package app.aisle.core.quality

import app.aisle.core.diet.Concern
import app.aisle.core.diet.DietReport
import app.aisle.core.diet.EvidenceSource
import app.aisle.core.diet.Finding
import app.aisle.core.diet.ProductFacts
import app.aisle.core.diet.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ProductRankerPropertyTest {
    private fun <T> Random.pick(options: List<T>): T = options[nextInt(options.size)]

    private fun Random.product(id: Int): RatedProduct {
        val verdict = pick(Verdict.entries + null)
        val findings = List(nextInt(3)) { Finding(Concern.ForWord("w$it"), pick(Verdict.entries.filter { v -> verdict != null && v <= verdict }.ifEmpty { listOf(Verdict.NOTHING_FOUND) }), "", EvidenceSource.INGREDIENTS) }
        return RatedProduct(
            ProductFacts(barcode = pick(listOf(null, "", "$id", "00$id", "${1 + id % 12}")), name = pick(listOf("Oats", "oats ", "Éclair", "Zebra", "apple", "", "$id"))),
            ProductRating(
                HealthRating(pick(HealthGrade.entries + null), emptyList(), null),
                ArtificialRating(pick(ProcessingLevel.entries + null), nextBoolean(), List(nextInt(4)) { Additive("a$it", "", nextBoolean()) }, null),
            ),
            verdict?.let { DietReport(it, findings) },
        )
    }

    private fun rounds(check: (List<RatedProduct>, RankBy, Random) -> Unit) = repeat(2_000) { seed ->
        val random = Random(seed)
        val products = List(random.nextInt(0, 40)) { random.product(it + 1) }
        for (by in RankBy.entries) check(products, by, random)
    }

    /** Everything the order may depend on, spelled out independently of the ranker. */
    private fun key(product: RatedProduct, by: RankBy): List<Int> {
        val diet = when (product.diet?.overall) { Verdict.CONFLICT -> 3; Verdict.MAY_CONTAIN -> 2; Verdict.UNKNOWN -> 1; else -> 0 }
        val grade = product.rating.health.grade?.let { it.letter - 'A' } ?: 99
        val artificial = product.rating.artificial
        val made = listOf(artificial.level?.number ?: 99, artificial.additives.count { it.isArtificial }, artificial.additives.count { !it.isArtificial })
        return listOf(diet) + if (by == RankBy.HEALTHIEST) listOf(grade) + made else made + grade
    }

    private fun compare(a: List<Int>, b: List<Int>): Int = a.zip(b).map { (x, y) -> x.compareTo(y) }.firstOrNull { it != 0 } ?: 0

    @Test fun `every pair is in the order the rules give`() = rounds { products, by, _ ->
        val ranked = ProductRanker.rank(products, by)
        for (i in ranked.indices) for (j in i + 1 until ranked.size) assertTrue(compare(key(ranked[i], by), key(ranked[j], by)) <= 0)
    }

    @Test fun `a conflict is never above a product without one`() = rounds { products, by, _ ->
        val conflicts = ProductRanker.rank(products, by).map { it.diet?.overall == Verdict.CONFLICT }
        assertEquals(conflicts.sorted(), conflicts)
    }

    @Test fun `within each diet result the unrated are last`() = rounds { products, by, _ ->
        for (tier in ProductRanker.rank(products, by).groupBy { key(it, by).first() }.values) {
            val unrated = tier.map { if (by == RankBy.HEALTHIEST) it.rating.health.grade == null else it.rating.artificial.level == null }
            assertEquals(unrated.sorted(), unrated)
        }
    }

    @Test fun `ranking again changes nothing`() = rounds { products, by, _ ->
        val once = ProductRanker.rank(products, by)
        assertEquals(once, ProductRanker.rank(once, by))
    }

    @Test fun `the order products were scanned in only decides ties`() = rounds { products, by, random ->
        val unique = products.distinctBy { it.facts.barcode?.trimStart('0') }.filter { !it.facts.barcode.isNullOrBlank() }
        fun order(list: List<RatedProduct>) = ProductRanker.rank(list, by).map { key(it, by) to it.facts.name.trim().lowercase() }
        assertEquals(order(unique), order(unique.shuffled(random)))
    }

    @Test fun `nothing is lost or invented, and each barcode stays once as last seen`() = rounds { products, by, _ ->
        val ranked = ProductRanker.rank(products, by)
        fun code(product: RatedProduct) = product.facts.barcode?.trimStart('0')?.ifEmpty { null }
        val expected = products.filterIndexed { i, p -> code(p) == null || products.drop(i + 1).none { code(it) == code(p) } }
        assertEquals(expected.map(System::identityHashCode).sorted(), ranked.map(System::identityHashCode).sorted())
    }

    @Test fun `a long list sorts without breaking the comparator`() {
        val random = Random(1)
        val products = List(5_000) { random.product(it + 1) }
        for (by in RankBy.entries) assertTrue(ProductRanker.rank(products, by).size > 1_000)
    }
}
