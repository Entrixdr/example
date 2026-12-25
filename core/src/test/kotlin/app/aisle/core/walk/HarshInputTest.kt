package app.aisle.core.walk

import java.lang.management.ManagementFactory
import java.util.Random
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Input no phone should produce, and some that phones do. */
class HarshInputTest {
    private val oddNumbers = listOf(
        0.0, -0.0, 1.0, -1.0, 1e-300, 1e9, -1e18, 1e308, Double.MIN_VALUE, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY,
    )
    private val oddTimes = listOf(0L, 1L, -1L, 1_700_000_000_000L, Long.MAX_VALUE, Long.MIN_VALUE, Long.MAX_VALUE - 1)

    private fun Random.odd(share: Double, usual: () -> Double) = if (nextDouble() < share) oddNumbers[nextInt(oddNumbers.size)] else usual()
    private fun Random.oddTime(share: Double, usual: () -> Long) = if (nextDouble() < share) oddTimes[nextInt(oddTimes.size)] else usual()

    private fun assertSound(plan: FloorPlan) {
        when (plan) {
            is FloorPlan.NotYet -> assertTrue("$plan", plan.moreTrips >= 1 && plan.trackedTrips >= 0)
            is FloorPlan.Ready -> plan.spots.forEach {
                assertTrue("$it", it.xMetres.isFinite() && it.yMetres.isFinite() && it.spreadMetres.isFinite())
                assertTrue("$it", it.xMetres >= 0 && it.yMetres >= 0 && it.spreadMetres >= 0 && it.trips >= 1)
            }
        }
    }

    private fun assertSound(here: Here?) {
        if (here != null) assertTrue("$here", here.xMetres.isFinite() && here.yMetres.isFinite() && here.uncertaintyMetres.isFinite() && here.uncertaintyMetres >= 0)
    }

    @Test
    fun `no walk makes the planner fail or give NaN`() {
        val random = Random(11)
        val good = HarshFloor(FloorShape.SMALL_AISLES, 2).let { floor ->
            val world = HarshWorld(floor, 2, HarshTrouble(0.0, 0.0, 0.0, 0.0, bursts = false, putsPhoneAway = 0.0, fidgets = 0.0))
            (0 until 4).map { world.raw(it).exactly() }
        }
        val ready = FloorPlanner.plan(good) as FloorPlan.Ready
        repeat(600) { round ->
            val share = listOf(0.0, 0.02, 0.3)[round % 3]
            val sections = 1 + random.nextInt(8)
            val trips = List(random.nextInt(6)) {
                val start = random.oddTime(share) { 1_700_000_000_000L + random.nextInt(1_000_000) }
                val spread = listOf(0.0, 0.5, 20.0)[random.nextInt(3)]
                WalkedTrip(
                    start,
                    List(random.nextInt(60)) {
                        WalkPoint(
                            random.oddTime(share) { start + random.nextInt(100_000) },
                            random.odd(share) { random.nextGaussian() * spread },
                            random.odd(share) { random.nextGaussian() * spread },
                            random.odd(share) { random.nextDouble() * 5 },
                        )
                    },
                    List(random.nextInt(12)) { SectionVisit("s${random.nextInt(sections)}", random.oddTime(share) { start + random.nextInt(100_000) }) },
                )
            }
            assertSound(FloorPlanner.plan(trips))
            assertSound(FloorPlanner.plan(good + trips))
            trips.forEach { assertSound(FloorPlanner.locate(ready, it)) }
        }
    }

    @Test
    fun `no events make the tracker fail or give NaN`() {
        val random = Random(12)
        repeat(600) { round ->
            val share = listOf(0.0, 0.01, 0.2)[round % 3]
            val tracker = StepTracker()
            var now = 1_700_000_000_000L
            repeat(400) {
                now += listOf(20, 20, 20, 500, -300, 70_000)[random.nextInt(6)]
                val at = random.oddTime(share) { now }
                tracker.add(
                    if (random.nextInt(4) == 0) MotionEvent.Stepped(at - random.nextInt(2_000))
                    else MotionEvent.Turned(at, Orientation(
                        random.odd(share) { random.nextGaussian() }, random.odd(share) { random.nextGaussian() },
                        random.odd(share) { random.nextGaussian() }, random.odd(share) { random.nextGaussian() },
                    )),
                )
            }
            val path = tracker.path
            assertTrue(path.all { it.x.isFinite() && it.y.isFinite() && it.driftMetres.isFinite() })
            assertTrue(path.zipWithNext().all { (a, b) -> a.atMillis < b.atMillis && a.driftMetres <= b.driftMetres + 1e-9 })
            assertTrue(path.zipWithNext().all { (a, b) -> hypot(b.x - a.x, b.y - a.y) < 0.65 + 1e-6 })
        }
    }

    @Test
    fun `the order of trips and of what is in them makes no difference`() {
        val random = Random(13)
        for (seed in listOf(5L, 16L, 32L)) {
            val floor = HarshFloor(FloorShape.entries[(seed % 5).toInt()], seed)
            val trips = HarshWorld(floor, seed, HarshTrouble(putsPhoneAway = 0.0)).trips(6)
            val plan = FloorPlanner.plan(trips)
            repeat(3) {
                val mixed = trips.shuffled(random).map { it.copy(path = it.path.shuffled(random), visits = it.visits.shuffled(random)) }
                assertEquals(plan, FloorPlanner.plan(mixed))
            }
        }
    }

    @Test
    fun `forty long careless trips are planned within the time of a screen opening`() {
        val floor = HarshFloor(FloorShape.LARGE_AISLES, 20)
        val world = HarshWorld(floor, 20, HarshTrouble())
        val trips = (0 until 40).map { n ->
            val trip = world.raw(n).track()
            // As long as 2,000 steps: the same walk again and again, each time starting where it ended.
            val end = trip.path.last()
            val rounds = 2_000 / trip.path.size + 1
            val length = end.atMillis - trip.path.first().atMillis + 1_000
            WalkedTrip(
                trip.startedAtMillis,
                (0 until rounds).flatMap { i -> trip.path.map { WalkPoint(it.atMillis + i * length, it.x + i * end.x, it.y + i * end.y, it.driftMetres + i * end.driftMetres) } }.take(2_000),
                (0 until rounds).flatMap { i -> trip.visits.map { it.copy(atMillis = it.atMillis + i * length) } }.take(25),
            )
        }
        repeat(4) { FloorPlanner.plan(trips) }
        val millis = (0 until 5).map { cpuNanos().let { from -> FloorPlanner.plan(trips); (cpuNanos() - from) / 1_000_000 } }
        println("40 trips of ${trips.map { it.path.size }.average()} steps and ${trips.map { it.visits.size }.average()} visits: $millis ms")
        // The shared build machine can be several times slower than usual.
        assertTrue("$millis", millis.min() < 300)
    }

    @Test
    fun `the dot is as unsure as it is wrong`() {
        val offs = mutableListOf<Pair<Double, Double>>()
        for (seed in 1L..45L) {
            val floor = HarshFloor(FloorShape.entries[(seed % 5).toInt()], seed)
            // Where a mislabelled visit was is not on the plan, so nothing could be compared with it.
            val careless = HarshTrouble.ofShop(seed)
            val world = HarshWorld(floor, seed, HarshTrouble(0.0, 0.0, putsPhoneAway = careless.putsPhoneAway, fidgets = careless.fidgets))
            val steady = HarshTrouble(0.0, 0.0, 0.0, 0.0, bursts = false, putsPhoneAway = 0.0, fidgets = 0.0)
            val plan = FloorPlanner.plan(HarshWorld(floor, seed, steady).let { exact -> (0 until 5).map { exact.raw(it).exactly() } }) as? FloorPlan.Ready ?: continue
            val spots = plan.spots.associateBy { it.sectionId }
            val current = world.raw(0).track()
            for (visit in current.visits.drop(3)) {
                val there = spots[visit.sectionId] ?: continue
                val known = current.copy(
                    path = current.path.filter { it.atMillis <= visit.atMillis },
                    visits = current.visits.filter { it.atMillis < visit.atMillis - 1_000 && it.sectionId != visit.sectionId },
                )
                val here = FloorPlanner.locate(plan, known) ?: continue
                offs += hypot(here.xMetres - there.xMetres, here.yMetres - there.yMetres) to here.uncertaintyMetres
            }
        }
        val within = offs.count { (off, said) -> off <= 2 * said }.toDouble() / offs.size
        println("${offs.size} times off by %.1f m, said %.1f, within twice that %.0f%%".format(
            offs.map { it.first }.sorted()[offs.size / 2], offs.map { it.second }.sorted()[offs.size / 2], 100 * within,
        ))
        assertTrue(offs.size > 100)
        assertTrue("$within", within > 0.85)
    }
}

/** Processor time of this thread, so that a busy machine does not fail a test of speed. */
private fun cpuNanos() = ManagementFactory.getThreadMXBean().currentThreadCpuTime
