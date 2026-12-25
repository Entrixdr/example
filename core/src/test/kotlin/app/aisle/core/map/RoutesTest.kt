package app.aisle.core.map

import app.aisle.core.trip.Category
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class RoutesTest {
    private val keys = List(26) { "stop ${'a' + it}" }

    /** A capital letter is a single tick there, a small one a look at the shelf. */
    private fun routes(vararg trips: String, category: (Int) -> Category? = { null }) = Routes(
        26,
        trips.map { trip -> trip.mapIndexed { i, c -> Visit(c.lowercaseChar() - 'a', if (c in 'A'..'Z') 1 else 5, i * MINUTE, i * MINUTE) } },
        category,
    )

    private fun Routes.walked() = routes.map { route -> route.joinToString("") { ('a' + it.stop).toString() } }

    private fun Routes.orderOf(stops: String) = order { keys[it] }.map { 'a' + it }.filter { it in stops }.joinToString("")

    @Test fun `short trips that can be read either way do not outvote the ones that settle the direction`() {
        for (seed in 1..60) {
            val random = Random(seed)
            val forwards = List(16) { ('a'..'t').shuffled(random).take(random.nextInt(4, 9)).sorted().joinToString("") }
            val backwards = (0 until 16).shuffled(random).take(5).toSet()
            val trips = forwards.mapIndexed { i, trip -> if (i in backwards) trip.reversed() else trip }
            val walked = routes(*trips.toTypedArray()).walked()
            val turned = walked.indices.count { walked[it] != forwards[it] }
            assertTrue("seed $seed: $turned of 16 the wrong way round", turned <= 1)
        }
    }

    @Test fun `with as many trips one way as the other, fruit and veg is at the door`() {
        val category = { stop: Int -> mapOf(0 to Category.PRODUCE, 7 to Category.ALCOHOL)[stop] }
        assertEquals(listOf("abdfh", "acdfh"), routes("hfdba", "acdfh", category = category).walked())
        assertEquals(listOf("abdfh", "acdfh"), routes("abdfh", "hfdca", category = category).walked())
        assertEquals("a single trip is taken as it was walked", listOf("hfdba"), routes("hfdba", category = category).walked())
        assertEquals("the door is where most trips start", listOf("hfdba", "hfdca", "hgdca"), routes("hfdba", "hfdca", "acdgh", category = category).walked())
    }

    @Test fun `going round the shop in another order is not walking it backwards`() {
        assertEquals("fghijabcde", routes("abcdefghij", "abcdefghij", "fghijabcde").walked()[2])
    }

    @Test fun `a stop is moved by the second trip that finds it elsewhere, not by the first`() {
        val old = Array(10) { "abcdefghij" }
        assertEquals("abcdefghij", routes(*old, "ahbcdefgij").orderOf("abcdefghij"))
        assertEquals("ahbcdefgij", routes(*old, "ahbcdefgij", "ahbcdefgij").orderOf("abcdefghij"))
        assertEquals("trips in between that did not pass it change nothing", "ahbcdefgij", routes(*old, "ahbcdefgij", "abcdefgij", "ahbcdefgij").orderOf("abcdefghij"))
    }

    @Test fun `a tick may come late, so ticks alone take three trips to move a stop`() {
        val old = Array(10) { "abcdefghij" }
        assertEquals("nothing is forgotten yet", 12, routes(*old, "acdefgBhij", "acdefgBhij").tripsPast(1))
        assertEquals("acdefgbhij", routes(*old, "acdefgBhij", "acdefgBhij", "acdefgBhij").orderOf("abcdefghij"))
        assertEquals("acdefgbhij", routes(*old, "acdefgBhij", "acdefgbhij").orderOf("abcdefghij"))
    }

    @Test fun `the newest trip has a say in whether something moved`() {
        assertEquals("abcdefgh", routes(*Array(8) { "abcdefgh" }, "acdefghb", "acdefghb", "abcdefgh").orderOf("abcdefgh"))
    }

    @Test fun `several stops that move together all move`() {
        val old = Array(8) { "abcdefghijklmn" }
        assertEquals("abjklcdefghimn", routes(*old, "abjklcdefghimn", "abjklcdefghimn").orderOf("abcdefghijklmn"))
    }

    @Test fun `what others moved past has not moved itself`() {
        val after = routes(*Array(8) { "abcdefghij" }, "aibcdefghj", "aibcdefghj")
        assertEquals("only the trips that found it there count for the one that moved", 2, after.tripsPast('i' - 'a'))
        assertEquals(10, after.tripsPast('d' - 'a'))
    }

    @Test fun `of two visits on one trip, the one where other trips have it counts`() {
        val usual = Array(3) { "abcdefgh" }
        assertEquals("a tick on the way in, a look at the shelf on the way out", "abcdefgh", routes(*usual, "aBcdefghb").walked()[3])
        assertEquals("passed early without need", "abcdefgh", routes(*usual, "agbcdefgh").walked()[3])
        assertEquals("nothing to go by: the first", "abcdefgh", routes("abcdefghb").walked()[0])
    }

    @Test fun `a trip that ran backwards but doubled back a few times is still a trip backwards`() {
        val walked = routes("abcdefghijkl", "abcdefghijkl", "acegikl", "lkigfecbadhj").walked()[3]
        assertEquals("jhdabcefgikl", walked)
    }

    @Test fun `going back twice for something forgotten does not wear out its place`() {
        val trips = Array(12) { if (it % 3 == 2) "bcdefgha" else "abcdefgh" }
        assertEquals("abcdefgh", routes(*trips).orderOf("abcdefgh"))
    }
}
