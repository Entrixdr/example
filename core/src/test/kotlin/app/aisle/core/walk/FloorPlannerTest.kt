package app.aisle.core.walk

import java.lang.management.ManagementFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

class FloorPlannerTest {
    private val day = 86_400_000L

    /** Three aisles 5 m apart with the door at the bottom of the first. */
    private val shop = mapOf(
        "fruit" to Place(1.0, 1.0), "bread" to Place(1.0, 6.0), "milk" to Place(1.0, 13.0),
        "cheese" to Place(6.0, 13.0), "meat" to Place(6.0, 7.0), "tins" to Place(6.0, 1.0),
        "crisps" to Place(11.0, 1.0), "soap" to Place(11.0, 8.0), "wine" to Place(16.0, 13.0),
    )
    private val round = shop.keys.toList()

    /**
     * A walk along [stops] on straight lines, first along y and then along x. [turn] is where this trip's axes point and
     * [drift] how many degrees they turn in a minute. Browses ten seconds at each stop.
     */
    private fun walk(
        stops: List<String>,
        turn: Double = 0.0,
        drift: Double = 0.0,
        startedAt: Long = day,
        places: Map<String, Place> = shop,
        diagonal: Boolean = false,
        noise: Random? = null,
        driftPerStep: Double = 0.05,
    ): WalkedTrip {
        var now = startedAt
        var x = 0.0
        var y = 0.0
        val path = mutableListOf(WalkPoint(now, 0.0, 0.0, 0.0))
        val visits = mutableListOf(SectionVisit(stops.first(), now))
        for ((from, to) in stops.map(places::getValue).zipWithNext()) {
            val legs = if (diagonal) listOf(Place(to.x - from.x, to.y - from.y))
            else listOf(Place(0.0, to.y - from.y), Place(to.x - from.x, 0.0))
            now += 10_000
            for (leg in legs) {
                val length = hypot(leg.x, leg.y)
                val steps = (length / 0.65).toInt() + 1
                if (length > 0) repeat(steps) {
                    now += 540
                    val minutes = (now - startedAt) / 60_000.0
                    val heading = atan2(leg.y, leg.x) + Math.toRadians(turn + drift * minutes + (noise?.nextDouble(-15.0, 15.0) ?: 0.0))
                    val step = length / steps
                    x += step * cos(heading)
                    y += step * sin(heading)
                    path += WalkPoint(now, x, y, path.size * driftPerStep)
                }
            }
            visits += SectionVisit(stops[visits.size], now)
        }
        return WalkedTrip(startedAt, path, visits)
    }

    private fun ready(vararg trips: WalkedTrip) = ready(trips.toList())
    private fun ready(trips: List<WalkedTrip>) = FloorPlanner.plan(trips).let {
        assertTrue("$it", it is FloorPlan.Ready)
        it as FloorPlan.Ready
    }

    private fun FloorPlan.Ready.at(id: String) = spots.single { it.sectionId == id }.let { Place(it.xMetres, it.yMetres) }

    private fun assertLikeTheShop(plan: FloorPlan.Ready, within: Double, places: Map<String, Place> = shop) {
        val match = Match(plan.spots.associate { it.sectionId to Place(it.xMetres, it.yMetres) }, places)
        assertTrue("${match.errors}", match.errors.last() <= within)
    }

    @Test fun `two clean trips draw the shop the right way up and not mirrored`() {
        val plan = ready(walk(round, turn = 40.0), walk(round, turn = -110.0, startedAt = 2 * day))
        assertEquals(round.toSet(), plan.spots.map { it.sectionId }.toSet())
        assertEquals(2, plan.tripsUsed)
        assertLikeTheShop(plan, 0.5)
        assertTrue("$plan", plan.at("fruit").y < 0.5)
        assertTrue(plan.spots.all { it.trips == 2 && it.spreadMetres < 0.5 })
    }

    @Test fun `trips that each saw a part of the shop are joined`() {
        val plan = ready(
            walk(round.take(6), turn = 10.0),
            walk(round.drop(2), turn = 200.0, startedAt = 2 * day),
            walk(listOf("fruit", "bread", "milk", "wine", "soap", "crisps"), turn = 95.0, startedAt = 3 * day),
        )
        assertLikeTheShop(plan, 1.0)
    }

    @Test fun `slow heading drift is taken out by the right angles of the aisles`() {
        for (drift in listOf(-5.0, 2.0, 5.0)) {
            val trips = List(3) { walk(round + round.reversed(), turn = 77.0 * it, drift = drift * (1 - it * 0.8), startedAt = it * day) }
            assertLikeTheShop(ready(trips), 1.2)
        }
    }

    @Test fun `diagonal walks through an open shop are not bent onto a grid`() {
        val stalls = mapOf(
            "a" to Place(1.0, 1.0), "b" to Place(7.0, 3.0), "c" to Place(3.0, 8.0), "d" to Place(12.0, 6.0),
            "e" to Place(15.0, 1.0), "f" to Place(9.0, 11.0), "g" to Place(17.0, 10.0),
        )
        val routes = listOf("abcdefg", "acbedgf", "abdcfge").map { r -> r.map { it.toString() } }
        val trips = List(24) { i -> walk(routes[i % 3], turn = 50.0 * i, startedAt = i * day, places = stalls, diagonal = true) }
        assertLikeTheShop(ready(trips), 0.6, stalls)
        // After three trips there may still be aisles that nobody happened to walk along.
        assertTrue(FloorPlanner.plan(trips.take(3)) is FloorPlan.NotYet)
    }

    @Test fun `the section they usually start at is at the bottom and nothing is below zero`() {
        for (first in listOf("fruit", "wine", "milk", "crisps")) {
            val order = listOf(first) + round.filter { it != first }
            val plan = ready(walk(order, turn = 33.0), walk(order, turn = 80.0, startedAt = 2 * day), walk(round, turn = 5.0, startedAt = 3 * day))
            assertTrue("$first: ${plan.at(first)}", plan.at(first).y < 1.0)
            assertEquals(0.0, plan.spots.minOf { it.xMetres }, 1e-9)
            assertEquals(0.0, plan.spots.minOf { it.yMetres }, 1e-9)
            assertEquals("aisles must run along x or y", 0.0, abs(sin(2 * angle(plan.at("fruit"), plan.at("milk")))), 0.1)
        }
    }

    private fun angle(a: Place, b: Place) = atan2(b.y - a.y, b.x - a.x)

    @Test fun `one more trip does not turn the plan`() {
        repeat(20) { seed ->
            val random = Random(seed)
            val trips = List(9) {
                val stops = round.filter { random.nextDouble() < 0.8 }.toMutableList()
                if (random.nextBoolean()) stops.add(0, stops.removeAt(random.nextInt(stops.size)))
                walk(stops, turn = random.nextDouble(0.0, 360.0), startedAt = it * day, noise = random)
            }
            val plans = (2..9).map { FloorPlanner.plan(trips.take(it)) }.filterIsInstance<FloorPlan.Ready>()
            assertTrue(plans.size >= 6)
            for ((before, after) in plans.zipWithNext()) {
                val both = before.spots.map { it.sectionId }.filter { id -> after.spots.any { it.sectionId == id } }
                // A new section at the edge moves the origin, which only shifts the plan.
                val dx = both.map { after.at(it).x - before.at(it).x }.average()
                val dy = both.map { after.at(it).y - before.at(it).y }.average()
                val moved = both.map { Place(before.at(it).x + dx, before.at(it).y + dy).to(after.at(it)) }.average()
                assertTrue("seed $seed moved $moved m", moved < 1)
            }
        }
    }

    @Test fun `trips with nothing in common with the others are left out`() {
        val other = mapOf("x" to Place(0.0, 0.0), "y" to Place(9.0, 0.0), "z" to Place(9.0, 9.0))
        val plan = ready(walk(round), walk(round, 70.0, startedAt = 2 * day), walk(listOf("x", "y", "z"), places = other, startedAt = 3 * day))
        assertEquals(2, plan.tripsUsed)
        assertTrue(plan.spots.none { it.sectionId in other })
    }

    @Test fun `a few wrong visits do not move the sections`() {
        val trips = List(5) { trip ->
            val good = walk(round, turn = 60.0 * trip, startedAt = trip * day)
            if (trip % 2 == 1) good
            else good.copy(visits = good.visits.mapIndexed { i, v -> if (i == 2 + trip) v.copy(sectionId = round[(i + 5) % 9]) else v })
        }
        assertLikeTheShop(ready(trips), 1.0)
    }

    @Test fun `a section waits for a second trip before it is drawn`() {
        val trips = listOf(walk(round), walk(round - "soap", 70.0, startedAt = 2 * day))
        assertTrue(ready(trips).spots.none { it.sectionId == "soap" })
        assertTrue(ready(trips + walk(round, 10.0, startedAt = 3 * day)).spots.any { it.sectionId == "soap" })
    }

    @Test fun `a section that the trips put in two places is left out`() {
        val elsewhere = shop + ("soap" to Place(1.0, 9.0))
        val plan = ready(walk(round), walk(round, 70.0, startedAt = 2 * day, places = elsewhere))
        assertEquals(round.toSet() - "soap", plan.spots.map { it.sectionId }.toSet())
        assertLikeTheShop(plan, 1.5)
    }

    @Test fun `the longer the trips do not agree the more are asked for`() {
        val random = Random(3)
        val trips = List(6) { trip ->
            val places = shop.values.zip(round.shuffled(random)).associate { it.second to it.first }
            walk(round.shuffled(random), startedAt = trip * day, places = places)
        }
        val more = (0..6).map { (FloorPlanner.plan(trips.take(it)) as FloorPlan.NotYet).moreTrips }
        assertTrue("$more", more[1] >= 3 && more[6] > more[1])
    }

    @Test fun `the first trips are not enough`() {
        assertEquals(0, (FloorPlanner.plan(emptyList()) as FloorPlan.NotYet).trackedTrips)
        val one = FloorPlanner.plan(listOf(walk(round))) as FloorPlan.NotYet
        assertEquals(1, one.trackedTrips)
        assertTrue(one.moreTrips >= 1)
        val fewShared = listOf(walk(round.take(5)), walk(round.drop(2), startedAt = 2 * day))
        assertTrue("three sections in common", FloorPlanner.plan(fewShared) is FloorPlan.NotYet)
    }

    @Test fun `trips that disagree are never drawn`() {
        val random = Random(5)
        repeat(60) { seed ->
            val trips = List(2 + seed % 6) { trip ->
                // Every trip is to a different shop that happens to have the same section names.
                val names = shop.keys.shuffled(random)
                val places = shop.values.zip(names).associate { it.second to it.first }
                walk(names.shuffled(random), turn = random.nextDouble(360.0), startedAt = trip * day, places = places)
            }
            assertTrue("seed $seed", FloorPlanner.plan(trips) is FloorPlan.NotYet)
        }
    }

    @Test fun `the same trip twice is not a second opinion`() {
        val trip = walk(round)
        assertTrue(FloorPlanner.plan(listOf(trip, trip)) is FloorPlan.NotYet)
    }

    @Test fun `the order of the input does not matter`() {
        val random = Random(1)
        val trips = List(6) { walk(round.filter { random.nextDouble() < 0.8 }, turn = 50.0 * it, startedAt = it * day, noise = random) }
        val plan = FloorPlanner.plan(trips)
        repeat(5) {
            val shuffled = trips.map { it.copy(path = it.path.shuffled(random), visits = it.visits.shuffled(random)) }.shuffled(random)
            assertEquals(plan, FloorPlanner.plan(shuffled))
        }
    }

    @Test fun `spread shows which sections the trips do not agree on`() {
        val moved = shop + ("soap" to Place(11.0, 3.0))
        val plan = ready(List(6) { walk(round, 30.0 * it, startedAt = it * day, places = if (it % 2 == 0) shop else moved) })
        val spreads = plan.spots.associate { it.sectionId to it.spreadMetres }
        assertEquals("soap", spreads.maxBy { it.value }.key)
        assertTrue("$spreads", spreads.getValue("soap") > 1.5)
    }

    @Test fun `right after a visit they are at that section`() {
        val plan = ready(walk(round), walk(round, 90.0, startedAt = 2 * day))
        val here = FloorPlanner.locate(plan, walk(round.take(4), 45.0))!!
        assertEquals(0.0, Place(here.xMetres, here.yMetres).to(plan.at("cheese")), 0.01)
        assertTrue(here.uncertaintyMetres < 2)
    }

    @Test fun `between visits they are followed by their steps`() {
        val plan = ready(walk(round), walk(round, 90.0, startedAt = 2 * day))
        val whole = walk(round.take(6), 45.0)
        val visits = whole.visits.take(5)
        var before = 0.0
        for (steps in listOf(2, 5, 9)) {
            val at = whole.path.indexOfLast { it.atMillis <= visits.last().atMillis }
            val here = FloorPlanner.locate(plan, whole.copy(path = whole.path.take(at + 1 + steps), visits = visits))!!
            val meat = plan.at("meat")
            assertEquals("$steps steps on", 0.0, Place(here.xMetres, here.yMetres).to(Place(meat.x, meat.y - steps * 0.6)), 1.0)
            assertTrue(here.uncertaintyMetres > before)
            before = here.uncertaintyMetres
        }
        assertTrue("$before", before < 4)
    }

    @Test fun `without a second visit nobody knows which way they went`() {
        val plan = ready(walk(round), walk(round, 90.0, startedAt = 2 * day))
        val trip = walk(listOf("fruit", "milk"), 45.0).let { it.copy(visits = it.visits.take(1)) }
        val here = FloorPlanner.locate(plan, trip)!!
        assertTrue("$here", here.uncertaintyMetres > 8)
        assertEquals(0.0, Place(here.xMetres, here.yMetres).to(plan.at("fruit")), 1.0)
    }

    @Test fun `there is no place without a visit to a section on the plan`() {
        val plan = ready(walk(round), walk(round, 90.0, startedAt = 2 * day))
        assertNull(FloorPlanner.locate(plan, WalkedTrip(0, emptyList(), emptyList())))
        assertNull(FloorPlanner.locate(plan, walk(round).copy(visits = listOf(SectionVisit("elsewhere", day)))))
        assertNotNull(FloorPlanner.locate(plan, WalkedTrip(day, emptyList(), listOf(SectionVisit("milk", day)))))
    }

    @Test fun `a visit off the plan does not hide the one before it`() {
        val plan = ready(walk(round), walk(round, 90.0, startedAt = 2 * day))
        val places = shop + ("new" to Place(6.0, 4.0))
        val here = FloorPlanner.locate(plan, walk(listOf("fruit", "bread", "milk", "cheese", "meat", "new"), 20.0, places = places))!!
        assertEquals(0.0, Place(here.xMetres, here.yMetres).to(plan.at("meat").run { copy(y = y - 3) }), 1.0)
    }

    @Test fun `odd input never crashes or gives NaN`() {
        val random = Random(9)
        fun number() = when (random.nextInt(10)) {
            0 -> Double.NaN
            1 -> Double.POSITIVE_INFINITY
            2 -> 1e300
            3 -> 0.0
            else -> random.nextDouble(-20.0, 20.0)
        }
        fun time() = if (random.nextInt(20) == 0) listOf(Long.MIN_VALUE, Long.MAX_VALUE, 0L).random(random) else random.nextLong(0, 900_000)
        val good = ready(walk(round), walk(round, 90.0, startedAt = 2 * day))
        repeat(400) {
            val clean = random.nextBoolean()
            val trips = List(random.nextInt(6)) {
                val still = random.nextInt(4) == 0
                WalkedTrip(
                    time(),
                    List(random.nextInt(60)) {
                        if (still) WalkPoint(time(), 1.0, 1.0, 0.0)
                        else if (clean) WalkPoint(time(), random.nextDouble(20.0), random.nextDouble(20.0), random.nextDouble(5.0))
                        else WalkPoint(time(), number(), number(), number())
                    },
                    List(random.nextInt(12)) { SectionVisit(round.random(random), time()) },
                )
            }
            when (val plan = FloorPlanner.plan(trips)) {
                is FloorPlan.Ready -> assertTrue(plan.spots.all { it.xMetres.isFinite() && it.yMetres.isFinite() && it.spreadMetres.isFinite() })
                is FloorPlan.NotYet -> assertTrue(plan.moreTrips >= 1)
            }
            trips.firstOrNull()?.let { FloorPlanner.locate(good, it) }?.let {
                assertTrue("$it", it.xMetres.isFinite() && it.yMetres.isFinite() && it.uncertaintyMetres.isFinite())
            }
        }
    }

    @Test fun `forty long trips are planned at once`() {
        val random = Random(2)
        val places = List(30) { "s$it" to Place(1.0 + 4 * (it / 5), 1.0 + 3 * (it % 5)) }.toMap()
        val trips = List(40) { trip ->
            var stops: List<String>
            var walked: WalkedTrip
            do {
                stops = List(25) { places.keys.random(random) }
                walked = walk(stops, turn = random.nextDouble(360.0), startedAt = trip * day, places = places, noise = random)
            } while (stops.zipWithNext().any { it.first == it.second })
            // As many steps as a long trip has: the same way in smaller ones.
            val path = walked.path.zipWithNext().flatMap { (a, b) ->
                List(6) { i -> WalkPoint(a.atMillis + (b.atMillis - a.atMillis) * i / 6, a.x + (b.x - a.x) * i / 6, a.y + (b.y - a.y) * i / 6, a.driftMetres) }
            }
            walked.copy(path = path.take(2_000) + walked.path.last())
        }
        repeat(8) { FloorPlanner.plan(trips) }
        val times = List(5) {
            val began = cpuNanos()
            FloorPlanner.plan(trips)
            (cpuNanos() - began) / 1_000_000
        }
        println("40 trips of ${trips.map { it.path.size }.average().toInt()} steps and 25 visits: $times ms")
        assertTrue("$times ms", times.min() < 300)
    }

    @Test fun `a turned phone and a turned plan agree on the angle`() {
        // Turning a whole trip must not change anything but the axes it is told in.
        val a = ready(walk(round, 0.0), walk(round, 90.0, startedAt = 2 * day))
        val b = ready(walk(round, 13.0), walk(round, 200.0, startedAt = 2 * day))
        for (id in round) assertEquals(0.0, a.at(id).to(b.at(id)), 0.3)
    }
}

/** Processor time of this thread, so that a busy machine does not fail a test of speed. */
private fun cpuNanos() = ManagementFactory.getThreadMXBean().currentThreadCpuTime
