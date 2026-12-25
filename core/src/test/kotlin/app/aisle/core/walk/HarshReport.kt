package app.aisle.core.walk

import kotlin.math.abs
import kotlin.math.hypot

/** What a user of one simulated shop would have been shown after each trip. */
internal class Shown(
    val shape: FloorShape,
    /** How careless the people are, 0 to 2. */
    val crowd: Int,
    val trips: Int,
    val verdict: Verdict,
    val offGrid: Boolean,
    val firstSectionHigh: Boolean,
    private val size: Double,
) {
    val farOff: Boolean get() = verdict.medianError > 5.0
    val farOffForItsSize: Boolean get() = verdict.medianError > 0.2 * size
    val wrong: Boolean get() = farOff || farOffForItsSize || verdict.mirrored || verdict.swapped || offGrid || firstSectionHigh
}

internal class HarshReport {
    var shops = 0
        private set
    private val asked = sortedMapOf<Int, Int>()
    private val shown = mutableListOf<Shown>()
    private val shopsPerShape = sortedMapOf<FloorShape, Int>()
    private var everReady = 0
    private var everWrong = 0
    var withdrawn = 0
        private set
    var turnedOver = 0
        private set
    private var kept = 0
    private val shopsPerCrowd = sortedMapOf<Int, Int>()

    fun visit(floor: HarshFloor, trips: List<WalkedTrip>, after: Iterable<Int>, crowd: Int = 0) {
        shops++
        shopsPerCrowd.merge(crowd, 1, Int::plus)
        shopsPerShape.merge(floor.shape, 1, Int::plus)
        var before: FloorPlan.Ready? = null
        val seen = mutableListOf<Shown>()
        for (count in after) {
            asked.merge(count, 1, Int::plus)
            val plan = FloorPlanner.plan(trips.take(count))
            if (plan is FloorPlan.Ready) {
                seen += shown(floor, trips.take(count), plan, crowd)
                before?.let { compare(it, plan) }
            } else if (before != null) {
                withdrawn++
            }
            before = plan as? FloorPlan.Ready
        }
        shown += seen
        if (seen.isNotEmpty()) everReady++
        if (seen.any { it.wrong }) everWrong++
    }

    private fun compare(old: FloorPlan.Ready, new: FloorPlan.Ready) {
        kept++
        val a = old.spots.associateBy { it.sectionId }
        val both = new.spots.filter { it.sectionId in a }
        val ax = both.sumOf { a.getValue(it.sectionId).xMetres } / both.size
        val ay = both.sumOf { a.getValue(it.sectionId).yMetres } / both.size
        val bx = both.sumOf { it.xMetres } / both.size
        val by = both.sumOf { it.yMetres } / both.size
        var dot = 0.0
        var cross = 0.0
        for (spot in both) {
            val from = a.getValue(spot.sectionId)
            dot += (from.xMetres - ax) * (spot.xMetres - bx) + (from.yMetres - ay) * (spot.yMetres - by)
            cross += (from.xMetres - ax) * (spot.yMetres - by) - (from.yMetres - ay) * (spot.xMetres - bx)
        }
        if (abs(Math.toDegrees(Math.atan2(cross, dot))) > 45) turnedOver++
    }

    private fun shown(floor: HarshFloor, trips: List<WalkedTrip>, plan: FloorPlan.Ready, crowd: Int): Shown {
        val verdict = floor.judge(plan.spots)
        val starts = trips.groupingBy { it.visits.first().sectionId }.eachCount()
        val usual = starts.maxBy { it.value }
        val isUsual = usual.value * 2 > trips.size
        val first = plan.spots.find { it.sectionId == usual.key }
        val height = plan.spots.maxOf { it.yMetres }
        val truth = floor.stands.associate { it.id to it.at }
        // Only when the first section really is near an outer wall can "at the bottom" be asked of a right plan.
        val nearWall = truth.getValue(usual.key).let { minOf(it.x, it.y, floor.width - it.x, floor.height - it.y) } < 2.5
        return Shown(
            shape = floor.shape,
            crowd = crowd,
            trips = trips.size,
            verdict = verdict,
            offGrid = floor.hasAisles && verdict.offGridDegrees > 15,
            firstSectionHigh = isUsual && nearWall && first != null && first.yMetres > 0.6 * height,
            size = hypot(floor.width, floor.height),
        )
    }

    fun shownAfter(trips: Int) = shown.filter { it.trips == trips }
    val everything: List<Shown> get() = shown
    val wrongShare: Double get() = if (shown.isEmpty()) 0.0 else shown.count { it.wrong }.toDouble() / shown.size

    fun text(title: String): String = buildString {
        appendLine("== $title: $shops shops")
        appendLine("  a shop ever had a plan: $everReady; ever had a wrong one: $everWrong")
        appendLine("  plan after trip | asked | ready | section error median / 90% / worst median | wrong: far-off, far-off for size, mirrored, swapped, off-grid, first-high | any")
        for ((count, of) in asked) row(count.toString().padStart(3), of, shownAfter(count))
        for ((shape, count) in shopsPerShape) row(shape.name.padEnd(14), count * asked.size, shown.filter { it.shape == shape })
        for ((crowd, count) in shopsPerCrowd) row("people $crowd", count * asked.size, shown.filter { it.crowd == crowd })
        row("all", asked.values.sum(), shown)
        appendLine("  next trip kept the plan $kept times, took it away $withdrawn times, turned it over $turnedOver times")
    }

    private fun StringBuilder.row(name: String, of: Int, these: List<Shown>) {
        val medians = these.map { it.verdict.medianError }.sorted()
        val errors = these.flatMap { it.verdict.errors }.sorted()
        fun List<Double>.at(share: Double) = if (isEmpty()) Double.NaN else this[((size - 1) * share).toInt()]
        appendLine(
            "  %s | %d | %d (%.0f%%) | %.2f / %.2f / %.2f | %d %d %d %d %d %d | %d (%.1f%%)".format(
                name, of, these.size, 100.0 * these.size / of, errors.at(0.5), errors.at(0.9), medians.at(1.0),
                these.count { it.farOff }, these.count { it.farOffForItsSize }, these.count { it.verdict.mirrored },
                these.count { it.verdict.swapped }, these.count { it.offGrid }, these.count { it.firstSectionHigh },
                these.count { it.wrong }, if (these.isEmpty()) 0.0 else 100.0 * these.count { it.wrong } / these.size,
            ),
        )
    }
}

/** Longer runs than the test suite has time for: `java -cp ... app.aisle.core.walk.HarshReportKt <shops> <first seed>`. */
fun main(args: Array<String>) {
    val shops = args.getOrNull(0)?.toInt() ?: 200
    val first = args.getOrNull(1)?.toLong() ?: 1L
    val report = HarshReport()
    val garbage = HarshReport()
    val few = HarshReport()
    val counts = listOf(2, 3, 4, 5, 6, 7, 8, 9, 10)
    val started = System.nanoTime()
    for (seed in first until first + shops) {
        val floor = HarshFloor(FloorShape.entries[(seed % 5).toInt()], seed)
        val trips = HarshWorld(floor, seed).trips(10)
        report.visit(floor, trips, counts, (seed / 5 % 3).toInt())
        garbage.visit(floor, trips.map { it.withShuffledSections(seed + it.startedAtMillis) }, counts)
        few.visit(floor, HarshWorld(floor, seed, onlySections = 3).trips(10), listOf(2, 3, 5, 10))
    }
    println(report.text("harsh shoppers"))
    println(garbage.text("same walks, section names shuffled per trip"))
    println(few.text("only ever three sections"))
    println("took ${(System.nanoTime() - started) / 1_000_000} ms")
}

/** The walks are real, the names on them are not: no two trips agree on anything, so there is nothing to draw. */
internal fun WalkedTrip.withShuffledSections(seed: Long): WalkedTrip {
    val names = visits.map { it.sectionId }.distinct()
    val shuffled = names.zip(names.shuffled(java.util.Random(seed))).toMap()
    return copy(visits = visits.map { it.copy(sectionId = shuffled.getValue(it.sectionId)) })
}
