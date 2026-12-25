package app.aisle.core.quality

import app.aisle.core.diet.DietReport
import app.aisle.core.diet.ProductFacts
import app.aisle.core.diet.Verdict
import org.junit.Assert.assertEquals
import org.junit.Test

class ProductRankerTest {
    private var nextBarcode = 100

    private fun product(
        name: String,
        grade: HealthGrade? = null,
        level: ProcessingLevel? = null,
        artificial: Int = 0,
        other: Int = 0,
        diet: Verdict? = null,
        barcode: String? = (nextBarcode++).toString(),
    ) = RatedProduct(
        facts = ProductFacts(barcode = barcode, name = name),
        rating = ProductRating(
            HealthRating(grade, emptyList(), null),
            ArtificialRating(level, false, List(artificial) { Additive("a$it", "", true) } + List(other) { Additive("o$it", "", false) }, null),
        ),
        diet = diet?.let { DietReport(it, emptyList()) },
    )

    private fun healthiest(vararg products: RatedProduct) = ProductRanker.rank(products.toList(), RankBy.HEALTHIEST).map { it.facts.name }
    private fun leastArtificial(vararg products: RatedProduct) = ProductRanker.rank(products.toList(), RankBy.LEAST_ARTIFICIAL).map { it.facts.name }

    @Test fun `healthiest goes by grade, unrated last`() =
        assertEquals(
            listOf("a", "c", "e", "unrated"),
            healthiest(product("unrated"), product("e", HealthGrade.E), product("a", HealthGrade.A), product("c", HealthGrade.C)),
        )

    @Test fun `least artificial goes by level, unrated last`() =
        assertEquals(
            listOf("1", "3", "4", "unrated"),
            leastArtificial(
                product("4", level = ProcessingLevel.HIGHLY_PROCESSED), product("unrated", HealthGrade.A),
                product("1", level = ProcessingLevel.NOT_PROCESSED), product("3", level = ProcessingLevel.PROCESSED),
            ),
        )

    @Test fun `equal grades go by level, then artificial ingredients, then other additives, then name`() {
        val b = HealthGrade.B
        val four = ProcessingLevel.HIGHLY_PROCESSED
        assertEquals(
            listOf("level 3", "none", "two others", "Apple", "banana", "no level"),
            healthiest(
                product("no level", b), product("banana", b, four, 1, 2), product("two others", b, four, 0, 2), product("Apple", b, four, 1, 2),
                product("none", b, four), product("level 3", b, ProcessingLevel.PROCESSED, 3),
            ),
        )
    }

    @Test fun `equal levels go by artificial ingredients, then other additives, then grade, then name`() {
        val four = ProcessingLevel.HIGHLY_PROCESSED
        assertEquals(
            listOf("one other", "A", "D apple", "D pear", "no grade", "two artificial"),
            leastArtificial(
                product("two artificial", HealthGrade.A, four, 2), product("no grade", null, four, 1), product("D pear", HealthGrade.D, four, 1),
                product("D apple", HealthGrade.D, four, 1), product("A", HealthGrade.A, four, 1), product("one other", HealthGrade.E, four, 0, 1),
            ),
        )
    }

    @Test fun `a diet conflict ranks below everything, however good its rating`() {
        val products = arrayOf(
            product("conflict", HealthGrade.A, ProcessingLevel.NOT_PROCESSED, diet = Verdict.CONFLICT),
            product("may contain", HealthGrade.A, ProcessingLevel.NOT_PROCESSED, diet = Verdict.MAY_CONTAIN),
            product("unknown", HealthGrade.D, ProcessingLevel.PROCESSED, diet = Verdict.UNKNOWN),
            product("nothing found", HealthGrade.E, ProcessingLevel.HIGHLY_PROCESSED, diet = Verdict.NOTHING_FOUND),
            product("unrated", diet = Verdict.NOTHING_FOUND),
        )
        val expected = listOf("unknown", "nothing found", "unrated", "may contain", "conflict")
        assertEquals(expected, healthiest(*products))
        assertEquals(expected, leastArtificial(*products))
    }

    @Test fun `no diet set up ranks like nothing found`() =
        assertEquals(listOf("a", "b"), healthiest(product("b", HealthGrade.B, diet = Verdict.NOTHING_FOUND), product("a", HealthGrade.A)))

    @Test fun `ties keep the order they came in`() {
        val first = product("same", HealthGrade.B)
        val second = product("Same", HealthGrade.B)
        assertEquals(listOf(first, second), ProductRanker.rank(listOf(first, second), RankBy.HEALTHIEST))
        assertEquals(listOf(second, first), ProductRanker.rank(listOf(second, first), RankBy.HEALTHIEST))
    }

    @Test fun `a product scanned twice is listed once, as last seen`() {
        val old = product("old", HealthGrade.A, barcode = "0028400090896")
        val new = product("new", HealthGrade.D, barcode = "028400090896")
        val between = product("between", HealthGrade.C)
        assertEquals(listOf("between", "new"), healthiest(old, between, new))
    }

    @Test fun `products without a barcode are never merged`() =
        assertEquals(listOf("x", "y", "z"), healthiest(product("z", barcode = null), product("y", barcode = null), product("x", barcode = " ")))

    @Test fun `an empty list stays empty`() = assertEquals(emptyList<String>(), healthiest())
}
