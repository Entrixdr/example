package app.aisle.core.trip

import java.lang.management.ManagementFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

private const val MINUTE = 60_000L
private const val DAY = 24 * 60 * MINUTE
private const val NOW = 1_000 * DAY

class WalkingOrderTest {
    /** A trip [daysAgo] with a minute between ticks. */
    private fun trip(daysAgo: Int, vararg items: String) = trip(daysAgo, items.toList())

    private fun trip(daysAgo: Int, items: List<String>): FinishedTrip {
        val start = NOW - daysAgo * DAY
        return FinishedTrip(start + items.size * MINUTE, items.mapIndexed { i, key -> Tick(key, start + i * MINUTE) })
    }

    private fun order(items: List<String>, vararg history: FinishedTrip) = WalkingOrder.order(items, history.toList(), NOW)

    private val aisles = ('a'..'z').map { "item $it" }

    @Test fun `an empty list stays empty`() {
        assertEquals(emptyList<String>(), order(emptyList()))
        assertEquals(emptyList<String>(), order(emptyList(), trip(1, "milk", "bread")))
    }

    @Test fun `with no history items stay in the order they were added`() {
        val added = listOf("milk", "apples", "gadget", "bread", "milk", "ice cream")
        assertEquals(added, order(added))
    }

    @Test fun `trips that say nothing about order count as no history`() {
        val added = listOf("milk", "apples", "yogurt", "bread")
        assertEquals(added, order(added, trip(9), trip(5, "bread"), trip(2, "milk")))
    }

    @Test fun `after one trip the list follows that walk exactly`() {
        val walk = listOf("bread", "milk", "gadget", "apples", "yogurt", "beer", "bananas", "cheese")
        assertEquals(walk, order(walk.sorted(), trip(3, walk)))
    }

    @Test fun `a trip with two items does not move them to the ends of the store`() {
        val full = trip(10, aisles)
        val short = trip(3, "item m", "item z")
        assertEquals(aisles, order(aisles.shuffled(Random(1)), full, short))
        val shorter = trip(2, "item c", "item m")
        assertEquals(aisles, order(aisles.shuffled(Random(2)), full, short, shorter, trip(1, "item m", "item n")))
    }

    @Test fun `when all trips agree, no two items are listed against the order they were ticked in`() {
        repeat(200) { seed ->
            val random = Random(seed)
            val store = aisles.shuffled(random)
            val history = (1..6).map { day ->
                val bought = store.shuffled(random).take(random.nextInt(3, 12)).toSet()
                trip(day, store.filter { it in bought })
            }
            val result = WalkingOrder.order(aisles, history, NOW)
            for (walk in history) {
                val keys = walk.ticks.map { it.itemKey }
                assertEquals("seed $seed", keys, result.filter { it in keys })
            }
        }
    }

    @Test fun `items never bought together are ordered through the items between them`() {
        val result = order(
            listOf("item d", "item a"),
            trip(9, "item a", "item b"), trip(6, "item b", "item c"), trip(3, "item c", "item d"),
        )
        assertEquals(listOf("item a", "item d"), result)
    }

    @Test fun `history may arrive in any order`() {
        val history = (1..8).map { trip(it, if (it <= 3) aisles.reversed() else aisles) }
        val added = aisles.shuffled(Random(3))
        val expected = WalkingOrder.order(added, history, NOW)
        repeat(5) { assertEquals(expected, WalkingOrder.order(added, history.shuffled(Random(it)), NOW)) }
    }

    @Test fun `one odd trip does not undo what many trips agree on`() {
        val history = (2..13).map { trip(it * 7, aisles) } + trip(1, aisles.reversed())
        assertEquals(aisles, WalkingOrder.order(aisles.shuffled(Random(4)), history, NOW))
    }

    @Test fun `a new store layout is learned within three trips, however long the old one was used`() {
        val moved = aisles.drop(13) + aisles.take(13)
        for (newLayout in listOf(moved, aisles.reversed(), aisles.shuffled(Random(5)))) {
            val history = (4..60).map { trip(it * 7, aisles) } + (1..3).map { trip(it * 7, newLayout) }
            assertEquals(newLayout, WalkingOrder.order(aisles, history, NOW))
        }
    }

    @Test fun `one item moved to another shelf is learned within three trips`() {
        val moved = listOf("item t") + (aisles - "item t")
        val history = (4..60).map { trip(it * 7, aisles) } + (1..3).map { trip(it * 7, moved) }
        assertEquals(moved, WalkingOrder.order(aisles, history, NOW))
    }

    @Test fun `a never bought item goes next to its category`() {
        val walk = trip(3, "apples", "bread", "milk", "beer", "shampoo")
        assertEquals(
            listOf("apples", "bananas", "bread", "milk", "yogurt", "beer"),
            order(listOf("yogurt", "beer", "milk", "bananas", "bread", "apples"), walk),
        )
    }

    @Test fun `a never bought item uses its category's place even when the list has nothing else from it`() {
        val walk = trip(3, "apples", "bread", "milk", "cheese", "beer")
        assertEquals(listOf("bread", "yogurt", "beer"), order(listOf("yogurt", "beer", "bread"), walk))
    }

    @Test fun `the order of categories is learned from this store and not assumed`() {
        val beerFirst = trip(3, "beer", "milk", "apples")
        assertEquals(listOf("wine", "yogurt", "bananas"), order(listOf("bananas", "yogurt", "wine"), beerFirst))
        val applesFirst = trip(3, "apples", "milk", "beer")
        assertEquals(listOf("bananas", "yogurt", "wine"), order(listOf("wine", "yogurt", "bananas"), applesFirst))
    }

    @Test fun `an item with little history leans on where the rest of its category is`() {
        val result = order(
            listOf("milk", "bread", "onions", "bananas", "apples"),
            trip(9, "apples", "bread", "milk"), trip(6, "apples", "bread", "milk"), trip(3, "bananas", "onions"),
        )
        assertEquals(setOf("apples", "bananas", "onions"), result.take(3).toSet())
    }

    @Test fun `items that cannot be placed go last in the order they were added`() {
        val walk = trip(3, "apples", "bread", "milk")
        assertEquals(
            listOf("apples", "milk", "gizmo", "dog food", "gadget"),
            order(listOf("gizmo", "milk", "dog food", "gadget", "apples"), walk),
        )
    }

    @Test fun `adding an item does not reorder the items already placed`() {
        val random = Random(6)
        val history = (1..6).map { trip(it, aisles.shuffled(random).take(12)) }
        val seen = aisles.filter { item -> history.any { t -> t.ticks.any { it.itemKey == item } } }
        val before = WalkingOrder.order(seen.drop(1), history, NOW)
        assertEquals(before, WalkingOrder.order(listOf("gadget", "milk") + seen, history, NOW) - listOf("gadget", "milk", seen[0]).toSet())
    }

    @Test fun `duplicates are kept and stay together`() {
        assertEquals(
            listOf("apples", "milk", "milk", "beer", "gadget", "gadget"),
            order(listOf("gadget", "milk", "beer", "gadget", "apples", "milk"), trip(3, "apples", "milk", "beer")),
        )
    }

    private fun timed(vararg ticks: Pair<String, Long>) =
        FinishedTrip(NOW - DAY + ticks.last().second, ticks.map { (key, at) -> Tick(key, NOW - DAY + at) })

    @Test fun `four or more quick ticks in a row are ignored and the rest of the trip still counts`() {
        val atRegister = timed(
            "apples" to 0L, "bread" to 5 * MINUTE,
            "milk" to 20 * MINUTE, "beer" to 20 * MINUTE + 1_000, "cheese" to 20 * MINUTE + 4_000, "candy" to 20 * MINUTE + 7_000,
        )
        assertEquals(
            listOf("apples", "bread", "candy", "beer"),
            order(listOf("candy", "bread", "beer", "apples"), atRegister),
        )
    }

    @Test fun `a trip ticked entirely at the register teaches nothing`() {
        val added = listOf("milk", "apples", "beer", "bread")
        assertEquals(added, order(added, timed("apples" to 0L, "bread" to 900L, "beer" to 2_000L, "milk" to 5_000L)))
    }

    @Test fun `three quick ticks at one shelf are not a burst`() {
        val walk = timed("cheese" to 0L, "yogurt" to 1_000L, "milk" to 2_000L, "apples" to 5 * MINUTE)
        assertEquals(listOf("cheese", "yogurt", "milk", "apples"), order(listOf("apples", "milk", "yogurt", "cheese"), walk))
    }

    @Test fun `ticks more than three seconds apart are not a burst`() {
        val walk = timed("cheese" to 0L, "yogurt" to 3_001L, "milk" to 6_002L, "beer" to 9_003L, "apples" to 12_004L)
        assertEquals(
            listOf("cheese", "yogurt", "milk", "beer", "apples"),
            order(listOf("apples", "beer", "milk", "yogurt", "cheese"), walk),
        )
    }

    @Test fun `tapping one item on and off quickly is not a burst`() {
        val walk = timed(
            "milk" to 0L, "milk" to 500L, "milk" to 1_000L, "milk" to 1_500L, "milk" to 2_000L, "apples" to 5 * MINUTE,
        )
        assertEquals(listOf("milk", "apples"), order(listOf("apples", "milk"), walk))
    }

    @Test fun `an item ticked again counts at its last tick`() {
        val walk = trip(3, "milk", "apples", "bread", "milk", "beer")
        assertEquals(listOf("apples", "bread", "milk", "beer"), order(listOf("milk", "beer", "bread", "apples"), walk))
    }

    @Test fun `an item ticked again at the register loses its place`() {
        val walk = timed(
            "milk" to 0L, "apples" to 5 * MINUTE, "bread" to 9 * MINUTE,
            "beer" to 20 * MINUTE, "milk" to 20 * MINUTE + 1_000, "gum" to 20 * MINUTE + 2_000, "ham" to 20 * MINUTE + 3_000,
        )
        assertEquals(listOf("apples", "bread", "milk"), order(listOf("milk", "bread", "apples"), walk))
    }

    @Test fun `a clock that jumps back during a trip does not change the walk`() {
        val walk = timed(
            "apples" to 0L, "bread" to 5 * MINUTE, "milk" to -60 * MINUTE, "beer" to -58 * MINUTE, "gum" to -50 * MINUTE,
        )
        assertEquals(
            listOf("apples", "bread", "milk", "beer", "gum"),
            order(listOf("gum", "beer", "milk", "bread", "apples"), walk),
        )
    }

    @Test fun `a trip dated in the future by a wrong clock does not outrank recent trips`() {
        val wrongClock = (1..3).map { trip(-5_000 - it, aisles.reversed()) }
        val recent = (1..3).map { trip(it * 7, aisles) }
        assertEquals(aisles, WalkingOrder.order(aisles.shuffled(Random(7)), wrongClock + recent, NOW))
    }

    @Test fun `trips that contradict each other in a circle still give an answer`() {
        val circle = arrayOf(trip(3, "item a", "item b"), trip(3, "item b", "item c"), trip(3, "item c", "item a"))
        val added = listOf("item c", "item a", "item b")
        val result = order(added, *circle)
        assertEquals(added.sorted(), result.sorted())
        assertEquals(result, order(added, *circle))
    }

    @Test fun `any input gives a permutation, and the same one every time`() {
        val names = listOf("milk", "apples", "", "gadget", "bread", "yogurt", "dog food", "beer", "牛乳", "item a", "item b")
        repeat(500) { seed ->
            val random = Random(seed)
            val history = List(random.nextInt(8)) {
                var clock = random.nextLong(NOW * 2)
                FinishedTrip(
                    if (random.nextInt(10) == 0) random.nextLong() else clock,
                    List(random.nextInt(15)) {
                        clock += random.nextLong(-5_000, 10_000)
                        Tick(names.random(random), if (random.nextInt(20) == 0) random.nextLong() else clock)
                    },
                )
            }
            val items = List(random.nextInt(15)) { names.random(random) }
            val result = WalkingOrder.order(items, history, NOW)
            assertEquals("seed $seed", items.sorted(), result.sorted())
            assertEquals("seed $seed", result, WalkingOrder.order(items, history, NOW))
        }
    }

    @Test fun `absurd times and an ordered list ordered again change nothing`() {
        val names = listOf("milk", "apples", "", "gadget", "bread", "yogurt", "frozen", "of", "beer", "chicken", "soap", "x".repeat(3_000))
        val extremes = listOf(0L, -1L, 3_000L, -3_000L, Long.MIN_VALUE, Long.MAX_VALUE, NOW)
        repeat(2_000) { seed ->
            val random = Random(seed)
            fun time() = if (random.nextBoolean()) extremes.random(random) else NOW + random.nextLong(-100_000, 100_000)
            val history = List(random.nextInt(10)) {
                FinishedTrip(time(), List(random.nextInt(12)) { Tick(names.random(random), time()) })
            }
            val items = List(random.nextInt(15)) { names.random(random) }
            val now = extremes.random(random)
            val result = WalkingOrder.order(items, history, now)
            assertEquals("seed $seed", items.sorted(), result.sorted())
            assertEquals("seed $seed", result, WalkingOrder.order(items, history, now))
            assertEquals("seed $seed", result, WalkingOrder.order(result, history, now))
        }
    }

    @Test fun `when this phone's clock is behind every trip, the newest trip still counts most`() {
        val history = (4..60).map { trip(it * 7, aisles) } + (1..3).map { trip(it * 7, aisles.reversed()) }
        assertEquals(aisles.reversed(), WalkingOrder.order(aisles, history, NOW - 900 * DAY))
        assertEquals(aisles.reversed(), WalkingOrder.order(aisles, history, 0))
    }

    @Test fun `two hundred items and a hundred trips are ordered in under 100 ms`() {
        val store = List(200) { "item $it" }
        val random = Random(8)
        fun walk() = store.toMutableList().apply { repeat(40) { val i = random.nextInt(size - 1); add(i, removeAt(i + 1)) } }
        val history = (1..100).map { trip(it * 3, walk()) }
        val added = store.shuffled(random)
        repeat(20) { WalkingOrder.order(added, history, NOW) }
        val times = List(9) {
            val start = cpuNanos()
            WalkingOrder.order(added, history, NOW)
            (cpuNanos() - start) / 1e6
        }.sorted()
        println("200 items x 100 trips: median ${times[4]} ms, worst ${times.last()} ms")
        // Other work on the machine can only add time, so the fastest run says most about the code.
        assertTrue("fastest was ${times.first()} ms", times.first() < 100)
    }

    @Test fun `years of history with thousands of different items stay affordable`() {
        val random = Random(9)
        val history = (1..1_000).map { day -> trip(day, List(60) { "item ${random.nextInt(20_000)}" }.distinct()) }
        val added = history.first().ticks.map { it.itemKey }.shuffled(random)
        val start = cpuNanos()
        val result = WalkingOrder.order(added, history, NOW)
        val millis = (cpuNanos() - start) / 1_000_000
        assertEquals(added.sorted(), result.sorted())
        assertTrue("took $millis ms", millis < 1_000)
    }
}

/** Processor time of this thread, so that a busy machine does not fail a test of speed. */
private fun cpuNanos() = ManagementFactory.getThreadMXBean().currentThreadCpuTime
