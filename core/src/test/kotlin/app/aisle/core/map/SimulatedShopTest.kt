package app.aisle.core.map

import app.aisle.core.itemKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.management.ManagementFactory
import java.util.Locale
import kotlin.random.Random

class SimulatedShopTest {
    private class Score(
        val sectionsFound: Double, val purity: Double, val together: Double, val order: Double,
        val seenRight: Double, val likelyRight: Double, val seenWrong: Double, val likelyWrong: Double, val sections: Double, val sameIds: Double, val stale: Double,
    )

    private fun score(layout: List<Shelf>, shopper: Shopper, trips: List<TripTrace>, before: StoreMap?, now: Long, random: Random): Pair<Score, StoreMap> {
        val map = StoreMapper.build(trips, now)
        val shelves = map.sections.map { section -> section.products.map { shopper.shelfOf.getValue(it.itemKey) } }
        val main = shelves.map { all -> all.groupingBy { it }.eachCount().entries.sortedWith(compareBy({ -it.value }, { it.key })).first().key }
        val placed = shelves.flatten().size

        val sectionOf = shelves.flatMapIndexed { s, all -> all.map { it to s } }
        val sameShelf = sectionOf.groupBy({ it.first }, { it.second }).values
        val pairs = sameShelf.sumOf { it.size * (it.size - 1) / 2 }
        val joined = sameShelf.sumOf { all -> all.groupingBy { it }.eachCount().values.sumOf { it * (it - 1) / 2 } }

        var right = 0
        var compared = 0
        for (i in main.indices) for (j in i + 1 until main.size) if (main[i] != main[j]) {
            compared++
            if (main[i] < main[j]) right++
        }
        val list = List(200) { random.nextInt(layout.size).let { it to (layout[it].products + layout[it].plain).random(random) } }
        val found = list.map { (shelf, name) ->
            StoreMapper.locate(itemKey(name), map) to shelf
        }
        // A section may span two real shelves that stand side by side, so its smaller part counts too.
        fun isRight(where: Whereabouts, shelf: Int) =
            shelves[map.sections.indexOfFirst { it.id == where.sectionId }].let { all -> all.count { it == shelf } * 4 >= all.size }
        val kept = before?.sections?.count { old ->
            val keys = old.products.map { it.itemKey }.toSet()
            val now = map.sections.maxBy { s -> s.products.count { it.itemKey in keys } }
            val same = now.products.count { it.itemKey in keys }
            same * 2 <= keys.size || same * 2 <= now.products.size || now.id == old.id
        }
        return Score(
            main.distinct().size.toDouble() / layout.size,
            shelves.indices.sumOf { s -> shelves[s].count { it == main[s] } }.toDouble() / placed,
            joined.toDouble() / maxOf(1, pairs),
            right.toDouble() / maxOf(1, compared),
            found.count { (at, shelf) -> at is Whereabouts.Seen && isRight(at, shelf) } / 200.0,
            found.count { (at, shelf) -> at is Whereabouts.Likely && isRight(at, shelf) } / 200.0,
            found.count { (at, shelf) -> at is Whereabouts.Seen && !isRight(at, shelf) } / 200.0,
            found.count { (at, shelf) -> at is Whereabouts.Likely && !isRight(at, shelf) } / 200.0,
            map.sections.size.toDouble(),
            if (before == null) 1.0 else kept!!.toDouble() / before.sections.size,
            map.sections.filter { it.isStale }.sumOf { it.products.size }.toDouble() / placed,
        ) to map
    }

    private fun run(title: String, runs: Int, layoutOf: (Random) -> List<Shelf>): Map<Int, Score> {
        val all = List(runs) { seed ->
            val random = Random(seed)
            val layout = layoutOf(random)
            val shopper = Shopper(layout, random)
            val trips = List(16) { shopper.trip(NOW - (16 - it) * 7 * DAY) }
            listOf(1, 2, 4, 8, 16).associateWith { count ->
                val now = trips[count - 1].startedAtMillis + 5 * HOUR
                val before = if (count == 1) null else StoreMapper.build(trips.take(count - 1), now)
                score(layout, shopper, trips.take(count), before, now, random).first
            }
        }
        println(title)
        println("trips  shelves on map  purity  kept together  order  seen right  likely right  seen wrong  likely wrong  sections  same ids  in stale sections")
        return all[0].keys.associateWith { count ->
            val at = all.map { it.getValue(count) }
            fun mean(of: (Score) -> Double) = at.map(of).average()
            Score(
                mean { it.sectionsFound }, mean { it.purity }, mean { it.together }, mean { it.order }, mean { it.seenRight },
                mean { it.likelyRight }, mean { it.seenWrong }, mean { it.likelyWrong }, mean { it.sections }, mean { it.sameIds }, mean { it.stale },
            ).also {
                println(String.format(
                    Locale.ROOT, "%5d  %14.3f  %6.3f  %13.3f  %5.3f  %10.3f  %12.3f  %10.3f  %12.3f  %8.1f  %8.3f  %17.3f", count,
                    it.sectionsFound, it.purity, it.together, it.order, it.seenRight, it.likelyRight, it.seenWrong, it.likelyWrong, it.sections, it.sameIds, it.stale,
                ))
            }
        }
    }

    @Test fun `the simulated shop is what it says it is`() {
        assertEquals(25, SHELVES.size)
        assertEquals(emptyList<String>(), SHELVES.filter { it.products.size != 12 }.map { "${it.name} ${it.products.size}" })
        val all = SHELVES.flatMap { it.products + it.plain }.map(::itemKey)
        assertEquals(all.size, all.toSet().size)
    }

    @Test fun `the map fills in from trip to trip`() {
        val usual = run("Shelves in a usual order", 15) { SHELVES }
        val shuffled = run("Shelves in any order", 15) { SHELVES.shuffled(it) }
        for (score in listOf(usual, shuffled)) {
            for ((trips, at) in score) {
                assertTrue("order after $trips trips: ${at.order}", at.order >= 0.92)
                assertTrue("purity after $trips trips: ${at.purity}", at.purity >= 0.8)
                assertTrue("kept together after $trips trips: ${at.together}", at.together >= 0.9)
                assertTrue("in the wrong place after $trips trips: ${at.seenWrong}", at.seenWrong <= 0.04)
                assertTrue("ids kept after $trips trips: ${at.sameIds}", at.sameIds >= 0.95)
                assertTrue("wrongly stale after $trips trips: ${at.stale}", at.stale <= 0.05)
            }
            assertTrue("${score.getValue(4).sectionsFound}", score.getValue(4).sectionsFound >= 0.6)
            assertTrue("${score.getValue(16).sectionsFound}", score.getValue(16).sectionsFound >= 0.95)
            assertTrue("${score.getValue(16).purity}", score.getValue(16).purity >= 0.94)
            assertTrue("${score.getValue(16).seenRight}", score.getValue(16).seenRight >= 0.85)
        }
    }

    @Test fun `sixty long trips are drawn quickly`() {
        val shopper = Shopper(SHELVES, Random(1))
        val trips = List(60) { t ->
            val start = NOW - (60 - t) * 7 * DAY
            val long = generateSequence(0) { it + 1 }.map { shopper.trip(start + it * HOUR).sightings }.runningReduce { a, b -> a + b }.first { it.size >= 150 }
            TripTrace(start, long.take(150))
        }
        // Processor time of this thread, because the wall clock mostly measures what else the machine is doing.
        val clock = ManagementFactory.getThreadMXBean()
        val millis = List(30) {
            val from = clock.currentThreadCpuTime
            StoreMapper.build(trips, NOW)
            (clock.currentThreadCpuTime - from) / 1e6
        }.drop(20).sorted()
        println(String.format(Locale.ROOT, "60 trips of 150 sightings: median %.0f ms, slowest %.0f ms", millis[5], millis.last()))
        assertTrue("$millis", millis[5] < 200)
    }
}
