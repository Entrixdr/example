package app.aisle.core.map

import app.aisle.core.itemKey
import app.aisle.core.trip.FinishedTrip
import app.aisle.core.trip.Tick
import app.aisle.core.trip.WalkingOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.management.ManagementFactory
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random

/** Lists with things that were never bought, in two made-up shops: how much better the map makes their order. */
class MappedOrderSimulationTest {
    /** None of these were used to choose the weights. */
    private val seeds = 5001..5010
    private val tripCounts = listOf(1, 2, 4, 8, 16)
    private val newCounts = listOf(3, 8, 15)

    private class Case(
        val trips: Int, val newCount: Int, val items: List<String>, val history: List<FinishedTrip>, val map: StoreMap, val now: Long,
        val shelfOf: Map<String, Int>,
    )

    private fun finished(trip: TripTrace) = FinishedTrip(
        trip.sightings.lastOrNull()?.atMillis ?: trip.startedAtMillis,
        trip.sightings.filter { it.source == SightingSource.PICKED_UP }.map { Tick(it.itemKey, it.atMillis) },
    )

    /** Half of what is new is written the way people write it on a list, half with its full name. */
    private fun cases(trips: List<TripTrace>, now: Long, shelfOf: Map<String, Int>, plain: List<String>, goods: List<String>, random: Random): List<Case> {
        val history = trips.map(::finished)
        val map = StoreMapper.build(trips, now)
        val ticked = history.flatMap { trip -> trip.ticks.map { it.itemKey } }.toSet()
        return newCounts.map { count ->
            val bought = ticked.filter { it in shelfOf }.sorted().shuffled(random).take(25 - count)
            val plainNew = plain.map(::itemKey).distinct().filter { it !in ticked }.shuffled(random)
            val goodsNew = goods.map(::itemKey).distinct().filter { it !in ticked && it !in plainNew }.shuffled(random)
            val new = plainNew.take(count / 2).let { it + goodsNew.take(count - it.size) }
            Case(trips.size, count, (bought + new).shuffled(random), history, map, now, shelfOf)
        }
    }

    private fun village(relaidAfter: Int = Int.MAX_VALUE) = seeds.flatMap { seed ->
        val shopper = VillageShopper(seed, relaidAfter = relaidAfter)
        tripCounts.flatMap { count ->
            shopper.shop(count - shopper.trips.size)
            val shelfOf = shopper.truth.flatMapIndexed { i, bay -> (bay.goods + bay.listNames).map { itemKey(it) to i } }.toMap()
            cases(shopper.trips.toList(), shopper.now, shelfOf, shopper.truth.flatMap { it.listNames }, shopper.truth.flatMap { it.goods }, Random(seed + count))
        }
    }

    private fun simulated(isShuffled: Boolean) = seeds.flatMap { seed ->
        val random = Random(seed)
        val layout = if (isShuffled) SHELVES.shuffled(random) else SHELVES
        val shopper = Shopper(layout, random)
        val trips = List(16) { shopper.trip(NOW - (16 - it) * 7 * DAY) }
        val shelfOf = layout.flatMapIndexed { i, shelf -> (shelf.products + shelf.plain).map { itemKey(it) to i } }.toMap() + shopper.shelfOf
        tripCounts.flatMap { count ->
            cases(trips.take(count), trips[count - 1].startedAtMillis + 5 * HOUR, shelfOf, layout.flatMap { it.plain }, layout.flatMap { it.products }, Random(seed + count))
        }
    }

    /** Share of pairs from different shelves that are listed the way they are walked past. */
    private fun rightPairs(case: Case, order: List<String>): Double {
        val shelves = order.map(case.shelfOf::getValue)
        val pairs = shelves.indices.flatMap { a -> (a + 1 until shelves.size).map { shelves[a] to shelves[it] } }.filter { it.first != it.second }
        return pairs.count { it.first < it.second }.toDouble() / pairs.size
    }

    /** Shelves walked past to get everything in this order, from the door. */
    private fun distance(case: Case, order: List<String>): Double =
        (listOf(0) + order.map(case.shelfOf::getValue)).zipWithNext { a, b -> abs(a - b) }.sum().toDouble()

    private fun List<Double>.error(): Double = average().let { mean -> sqrt(sumOf { (it - mean) * (it - mean) } / (size - 1) / size) }

    private fun report(title: String, cases: List<Case>, leastGain: Double) {
        println(title)
        println("trips  new  items  right pairs before  after  gain        shelves walked before  after")
        val gains = cases.groupBy { it.trips to it.newCount }.map { (key, same) ->
            val before = same.map { WalkingOrder.order(it.items, it.history, it.now) }
            val after = same.map { MappedOrder.order(it.items, it.history, it.map, it.now) }
            for (i in same.indices) assertEquals(before[i].sorted(), after[i].sorted())
            val gain = same.indices.map { rightPairs(same[it], after[it]) - rightPairs(same[it], before[it]) }
            println(String.format(
                Locale.ROOT, "%5d  %3d  %5.1f  %18.3f  %5.3f  %+.3f±%.3f  %20.1f  %5.1f", key.first, key.second, same.map { it.items.size }.average(),
                same.indices.map { rightPairs(same[it], before[it]) }.average(), same.indices.map { rightPairs(same[it], after[it]) }.average(),
                gain.average(), gain.error(), same.indices.map { distance(same[it], before[it]) }.average(), same.indices.map { distance(same[it], after[it]) }.average(),
            ))
            assertTrue("$title, $key: ${gain.average()}", gain.average() >= -maxOf(0.01, 2 * gain.error()))
            gain.average()
        }
        println(String.format(Locale.ROOT, "mean gain %.3f", gains.average()))
        assertTrue("$title: ${gains.average()}", gains.average() >= leastGain)
    }

    @Test fun `the map puts things that were never bought in a better place`() {
        report("Village shop", village(), 0.03)
        report("Shelves in a usual order", simulated(isShuffled = false), 0.04)
        report("Shelves in any order", simulated(isShuffled = true), 0.05)
        report("Village shop, laid out again after 6 trips", village(relaidAfter = 6), 0.02)
    }

    @Test fun `a long list is sorted quickly after sixty trips`() {
        val shopper = Shopper(SHELVES, Random(1))
        val trips = List(60) { t ->
            val start = NOW - (60 - t) * 7 * DAY
            val long = generateSequence(0) { it + 1 }.map { shopper.trip(start + it * HOUR).sightings }.runningReduce { a, b -> a + b }.first { it.size >= 150 }
            TripTrace(start, long.take(150))
        }
        val history = trips.map(::finished)
        val items = SHELVES.flatMap { it.products + it.plain }.map(::itemKey).shuffled(Random(2)).take(150)
        // Processor time of this thread, because the wall clock mostly measures what else the machine is doing.
        val clock = ManagementFactory.getThreadMXBean()
        val millis = List(30) {
            val from = clock.currentThreadCpuTime
            MappedOrder.order(items, history, StoreMapper.build(trips, NOW), NOW)
            (clock.currentThreadCpuTime - from) / 1e6
        }
        val late = millis.drop(20).sorted()
        println(String.format(Locale.ROOT, "60 trips, 150 items, map included: first %.0f ms, then median %.0f ms, slowest %.0f ms", millis[0], late[5], late.last()))
        assertTrue("$millis", late[5] < 150)
    }
}
