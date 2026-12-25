package app.aisle.core.walk

import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The simulated shops of [HarshReport], as many as a test run has time for. */
class HarshShopTest {
    private val seeds = 1L..60L

    private fun floor(seed: Long) = HarshFloor(FloorShape.entries[(seed % 5).toInt()], seed)

    @Test
    fun `careless shoppers in odd shops are hardly ever shown a wrong plan`() {
        val report = HarshReport()
        for (seed in seeds) floor(seed).let { report.visit(it, HarshWorld(it, seed).trips(10), listOf(5, 8, 9, 10)) }
        println(report.text("harsh shoppers"))
        assertTrue("${report.everything.size} ready", report.everything.size >= 30)
        assertTrue("${report.wrongShare} are wrong", report.wrongShare <= 0.02)
        assertEquals("turned over by one more trip", 0, report.turnedOver)
    }

    @Test
    fun `walks whose sections are mixed up are never drawn`() {
        val report = HarshReport()
        for (seed in seeds) {
            val floor = floor(seed)
            val trips = HarshWorld(floor, seed, HarshTrouble(putsPhoneAway = 0.0, fidgets = 0.0)).let { world ->
                (0 until 10).map { world.raw(it).exactly().withShuffledSections(seed * 100 + it) }
            }
            report.visit(floor, trips, listOf(2, 3, 5, 10))
        }
        assertEquals(0, report.everything.size)
    }

    @Test
    fun `someone who only ever scans three sections gets no plan`() {
        val report = HarshReport()
        for (seed in seeds) floor(seed).let { report.visit(it, HarshWorld(it, seed, onlySections = 3).trips(10), listOf(2, 5, 10)) }
        assertEquals(0, report.everything.size)
    }

    @Test
    fun `a plan lies along the aisles even when people cut every corner`() {
        val report = HarshReport()
        for (seed in seeds) {
            val floor = floor(seed)
            if (!floor.hasAisles) continue
            val world = HarshWorld(floor, seed, HarshTrouble(0.0, 0.0, 0.0, 0.0, bursts = false, putsPhoneAway = 0.0, fidgets = 0.0))
            report.visit(floor, (0 until 8).map { world.raw(it).exactly() }, listOf(5, 8))
        }
        val askew = report.everything.count { it.offGrid }
        assertTrue("${report.everything.size} ready", report.everything.size > 60)
        assertTrue("$askew of ${report.everything.size} askew", askew <= 1)
    }

    @Test
    fun `the direction of the aisles is where the walks crowd together`() {
        val random = Random(3)
        fun pieces(count: Int, along: Double?) = List(count) {
            val crossing = along == null || random.nextInt(3) == 0
            val angle = if (crossing) random.nextDouble() * 360 else along!! + 90 * random.nextInt(4) + random.nextGaussian() * 5
            GridPull.Piece(Math.toRadians(angle), 2.5)
        }
        val clear = GridPull.aislesOf(pieces(60, along = 30.0))!!
        assertTrue(clear.areKnown(trips = 3))
        assertEquals(0.0, Math.toDegrees(foldAngle(4 * (clear.angle - Math.toRadians(30.0))) / 4), 4.0)
        assertTrue("too few to say that there are none", !GridPull.aislesOf(pieces(60, along = null))!!.areKnown(trips = 10))
        assertTrue("a shop without aisles", GridPull.aislesOf(pieces(400, along = null))!!.areKnown(trips = 10))
        assertEquals(null, GridPull.aislesOf(emptyList()))
    }
}
