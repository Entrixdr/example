package app.aisle.core.walk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

/** Trips simulated from the phone's sensors up, through the tracker and the planner, in shops with a known plan. */
class ShopSimulationTest {
    internal class Outcome(val shop: Shop, val trips: Int, val plan: FloorPlan, val match: Match?)

    /** The plans of one person in one shop after each of [counts] trips. */
    private fun shopping(seed: Int, small: Boolean, counts: List<Int>, stops: Boolean = false): List<Outcome> {
        val random = Random(seed)
        val shop = Shop(random, small)
        val habits = Habits.of(random, orientationStopsInPocket = stops)
        val trips = List(counts.max()) { shop.trip(habits, random, 1_000_000_000L + it * 86_400_000L) }
        return counts.map { count ->
            val plan = FloorPlanner.plan(trips.take(count))
            // Plans that are not shown are only reported on.
            val places = (plan as? FloorPlan.Ready)?.places()
                ?: FloorPlanner.draft(trips.take(count))?.run { shown.associate { ids[it] to Place(solver.x[it], solver.y[it]) } }.orEmpty()
            Outcome(shop, count, plan, if (places.size < 2) null else Match(places, shop.places))
        }
    }

    private fun FloorPlan.Ready.places() = spots.associate { it.sectionId to Place(it.xMetres, it.yMetres) }

    private fun report(outcomes: List<Outcome>, name: String) {
        println("$name: median section error in metres after best alignment")
        for ((count, all) in outcomes.groupBy { it.trips }.toSortedMap()) {
            fun line(some: List<Outcome>): String {
                val errors = some.mapNotNull { it.match?.median }
                return "%.2f (nine in ten under %.2f)".format(errors.middle(), errors.quantile(0.9))
            }
            val ready = all.filter { it.plan is FloorPlan.Ready }
            println("  %2d trips: all %s, ready %s; ready %d of %d, wrong %d".format(count, line(all), line(ready), ready.size, all.size, ready.count { it.match!!.isWrong }))
        }
    }

    @Test fun `plans that are shown are right`() {
        val outcomes = listOf(false, true).associateWith { small -> (5_000 until 5_060).flatMap { shopping(it, small, listOf(2, 3, 5, 10)) } }
        report(outcomes.getValue(false), "25 x 15 m")
        report(outcomes.getValue(true), "12 x 10 m")
        val all = outcomes.values.flatten()
        val ready = all.filter { it.plan is FloorPlan.Ready }
        val wrong = ready.count { it.match!!.isWrong }
        assertTrue("$wrong of ${ready.size} are wrong", wrong <= ready.size / 100)
        assertTrue(ready.none { it.match!!.median > 5 || it.match.isMirrored })
        assertTrue("${ready.map { it.match!!.median }.middle()}", ready.map { it.match!!.median }.middle() < 1.5)
        assertTrue("ready after ten trips", all.count { it.trips == 10 && it.plan is FloorPlan.Ready } > 120 * 0.5)
        for (outcome in ready) {
            val plan = outcome.plan as FloorPlan.Ready
            assertEquals(0.0, plan.spots.minOf { it.xMetres }, 1e-9)
            assertEquals(0.0, plan.spots.minOf { it.yMetres }, 1e-9)
        }
        val turns = ready.groupBy { it.shop }.values.flatMap { plans ->
            plans.zipWithNext { before, after -> abs(Math.toDegrees(foldAngle(Math.toRadians(after.match!!.turn - before.match!!.turn)))) }
        }
        println("later trips turned the plan by up to %.0f degrees, nine in ten under %.0f".format(turns.max(), turns.quantile(0.9)))
        assertTrue("a quarter turn", turns.none { it > 70 })
        // With the phone always in a pocket no trip shows the aisles, and the plan can be askew until one does.
        assertTrue("askew", turns.count { it > 30 } <= turns.size / 50)
    }

    @Test fun `phones that stop telling their orientation in a pocket do not make wrong plans`() {
        val outcomes = (6_000 until 6_030).flatMap { shopping(it, small = false, listOf(3, 6), stops = true) }
        report(outcomes, "25 x 15 m, no orientation in the pocket")
        val ready = outcomes.filter { it.plan is FloorPlan.Ready }
        assertTrue(ready.count { it.match!!.isWrong } <= 1)
        assertTrue(ready.none { it.match!!.median > 5 || it.match.isMirrored })
        assertTrue("${ready.size} of ${outcomes.size}", ready.size > outcomes.size / 10)
    }

    @Test fun `shoppers are found on the plan within what it says`() {
        val offs = mutableListOf<Double>()
        val claims = mutableListOf<Double>()
        for (seed in 7_000 until 7_040) {
            val random = Random(seed)
            val shop = Shop(random, small = seed % 2 == 0)
            val habits = Habits.of(random)
            val trips = List(6) { shop.trip(habits, random, 1_000_000_000L + it * 86_400_000L) }
            val plan = FloorPlanner.plan(trips.take(5)) as? FloorPlan.Ready ?: continue
            val places = plan.places()
            val trip = trips.last()
            // Just before each shelf, from what was known until then.
            for (visit in trip.visits.distinctBy { it.sectionId }.drop(2)) {
                val goal = places[visit.sectionId] ?: continue
                val known = trip.copy(
                    path = trip.path.filter { it.atMillis <= visit.atMillis },
                    visits = trip.visits.filter { it.atMillis < visit.atMillis && it.sectionId != visit.sectionId },
                )
                val here = FloorPlanner.locate(plan, known) ?: continue
                offs += Place(here.xMetres, here.yMetres).to(goal)
                claims += here.uncertaintyMetres
            }
        }
        val within = offs.zip(claims).count { (off, claim) -> off <= 2 * claim }.toDouble() / offs.size
        println("located ${offs.size} times: off by %.2f m, nine in ten under %.2f, said %.2f; within twice that %.0f%%"
            .format(offs.middle(), offs.quantile(0.9), claims.middle(), within * 100))
        assertTrue(offs.size > 100)
        assertTrue("${offs.middle()}", offs.middle() < 2.5)
        assertTrue("$within", within > 0.9)
    }
}
