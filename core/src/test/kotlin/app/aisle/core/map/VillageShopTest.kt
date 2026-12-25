package app.aisle.core.map

import org.junit.Assert.assertTrue
import org.junit.Test

/** Averages over several shoppers; the limits are a little under what was measured, to notice when something gets worse. */
class VillageShopTest {
    private val seeds = 1001..1012

    private fun marks(shoppers: List<VillageShopper>, trips: Int): List<MapMarks> =
        shoppers.map { it.shop(trips - it.trips.size).marks() }

    private fun List<MapMarks>.average(of: (MapMarks) -> Number): Double = sumOf { of(it).toDouble() } / size

    private fun atLeast(limit: Double, what: String, value: Double) = assertTrue("$what: $value, expected at least $limit", value >= limit)
    private fun atMost(limit: Double, what: String, value: Double) = assertTrue("$what: $value, expected at most $limit", value <= limit)

    @Test fun `a map drawn from shelf scans looks more like the shop with every few trips`() {
        val shoppers = seeds.map { VillageShopper(it) }
        val early = marks(shoppers, 2)
        atLeast(0.40, "shelves on the map", early.average { it.coverageOfShop })
        atLeast(0.82, "order", early.average { it.orderAgreement })
        atMost(0.0, "settled sections", early.average { marks -> marks.map.sections.count { it.certainty == Certainty.SETTLED } })
        val late = marks(shoppers, 12)
        atLeast(0.80, "shelves on the map", late.average { it.coverageOfShop })
        atLeast(0.90, "order", late.average { it.orderAgreement })
        atLeast(0.92, "products on their own shelf", late.average { it.purity })
        atMost(1.18, "sections for each shelf", late.average { it.sectionsPerShelf })
        atMost(1.08, "entries for each product", late.average { it.entriesPerProduct })
        atMost(5.0, "found on the wrong shelf", late.average { it.seenWrong.size })
    }

    @Test fun `a few looks at shelves on each trip are enough for the order`() {
        val late = marks(seeds.map { VillageShopper(it, Habits(views = 1..3)) }, 12)
        atLeast(0.82, "order", late.average { it.orderAgreement })
        atLeast(0.83, "products on their own shelf", late.average { it.purity })
    }

    @Test fun `the map follows when the shop is laid out again`() {
        val shoppers = seeds.map { VillageShopper(it, relaidAfter = 8, seasonal = false) }
        marks(shoppers, 8)
        val first = marks(shoppers, 9).average { it.orderAgreement }
        val later = marks(shoppers, 16).average { it.orderAgreement }
        atLeast(first + 0.02, "order eight trips after", later)
        atLeast(0.88, "order eight trips after", later)
    }
}
