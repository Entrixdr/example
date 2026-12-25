package app.aisle.core.walk

import java.util.PriorityQueue
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

internal enum class FloorShape { LARGE_AISLES, SMALL_AISLES, L_SHAPE, ROUND_CORNERS, OPEN_FLOOR }

internal class Spot(val x: Double, val y: Double) {
    fun to(other: Spot): Double = hypot(other.x - x, other.y - y)
}

/** Where someone stands to look at a section; [facing] is the direction of its shelf in radians from x. */
internal class Stand(val id: String, val at: Spot, val facing: Double)

/**
 * A shop as a grid of walkable cells, so that one walker works for any shape of shop: routes are shortest ways round
 * whatever is solid, not hand-drawn aisles. The door is at the bottom, y = 0.
 */
internal class HarshFloor(val shape: FloorShape, seed: Long) {
    private val random = Random(seed)
    val width: Double
    val height: Double
    private val solids = mutableListOf<(Double, Double) -> Boolean>()
    private val columns: Int
    private val rows: Int
    private val walkable: BooleanArray
    val door: Spot
    val stands: List<Stand>
    private val distances: List<DoubleArray>

    /** Indices of [stands] in the order this shop is usually walked. */
    val usualRound: List<Int>

    val hasAisles: Boolean get() = shape != FloorShape.OPEN_FLOOR

    init {
        when (shape) {
            FloorShape.SMALL_AISLES -> { width = 12.0; height = 10.0 }
            FloorShape.L_SHAPE -> { width = 24.0; height = 20.0 }
            FloorShape.OPEN_FLOOR -> { width = 18.0; height = 14.0 }
            else -> { width = 25.0; height = 15.0 }
        }
        furnish()
        columns = (width / CELL).toInt()
        rows = (height / CELL).toInt()
        val open = BooleanArray(columns * rows) { !solidNear(centre(it)) }
        val wanted = Spot(if (random.nextBoolean()) width * 0.15 else width * 0.6, 0.8)
        val doorCell = open.indices.filter { open[it] }.minBy { centre(it).to(wanted) }
        val reachable = spread(doorCell, open)
        walkable = BooleanArray(open.size) { reachable[it] < Double.MAX_VALUE }
        door = centre(doorCell)
        stands = pickStands()
        distances = stands.map { spread(cellAt(it.at), walkable) }
        usualRound = roundFromDoor(reachable)
    }

    private fun furnish() {
        fun box(x0: Double, y0: Double, x1: Double, y1: Double) {
            solids += { x, y -> x in x0..x1 && y in y0..y1 }
        }

        fun uprightShelves(x0: Double, x1: Double, y0: Double, y1: Double, gap: Double, split: Boolean) {
            var x = x0 + gap
            while (x + 1.0 + gap <= x1 + 0.3) {
                val end = x + 1.0
                if (split) {
                    val middle = (y0 + y1) / 2
                    box(x, y0 + gap, end, middle - 0.9)
                    box(x, middle + 0.9, end, y1 - gap)
                } else {
                    box(x, y0 + gap, end, y1 - gap)
                }
                x = end + gap
            }
        }

        fun levelShelves(x0: Double, x1: Double, y0: Double, y1: Double, gap: Double) {
            var y = y0 + gap
            while (y + 1.0 + gap <= y1 + 0.3) {
                box(x0 + gap, y, x1 - gap, y + 1.0)
                y += 1.0 + gap
            }
        }

        val gap = 1.7 + random.nextDouble() * 0.7
        when (shape) {
            FloorShape.LARGE_AISLES ->
                if (random.nextInt(3) == 0) levelShelves(0.0, width, 0.0, height, gap)
                else uprightShelves(0.0, width, 0.0, height, gap, random.nextBoolean())
            FloorShape.SMALL_AISLES -> uprightShelves(0.0, width, 0.0, height, 1.6, false)
            FloorShape.L_SHAPE -> {
                box(11.0, 9.0, width, height)
                uprightShelves(0.0, width, 0.0, 9.0, gap, false)
                levelShelves(0.0, 11.0, 9.0, height, gap)
            }
            FloorShape.ROUND_CORNERS -> {
                solids += { x, y ->
                    abs(x / width * 2 - 1).pow(3.0) + abs(y / height * 2 - 1).pow(3.0) > 1.0
                }
                uprightShelves(1.5, width - 1.5, 1.5, height - 1.5, gap, random.nextBoolean())
            }
            FloorShape.OPEN_FLOOR -> repeat(7) {
                val cx = 2.0 + random.nextDouble() * (width - 4)
                val cy = 2.5 + random.nextDouble() * (height - 5)
                if (random.nextBoolean()) {
                    val r = 0.7 + random.nextDouble() * 0.7
                    solids += { x, y -> hypot(x - cx, y - cy) < r }
                } else {
                    val turn = random.nextDouble() * PI
                    val half = 0.8 + random.nextDouble() * 0.9
                    solids += { x, y ->
                        val along = (x - cx) * cos(turn) + (y - cy) * sin(turn)
                        val across = -(x - cx) * sin(turn) + (y - cy) * cos(turn)
                        abs(along) < half && abs(across) < 0.5
                    }
                }
            }
        }
    }

    private fun solid(x: Double, y: Double): Boolean =
        x < 0 || y < 0 || x > width || y > height || solids.any { it(x, y) }

    private fun solidNear(spot: Spot): Boolean =
        solid(spot.x, spot.y) || (0 until 8).any {
            solid(spot.x + BODY * cos(it * PI / 4), spot.y + BODY * sin(it * PI / 4))
        }

    private fun centre(cell: Int) = Spot((cell % columns + 0.5) * CELL, (cell / columns + 0.5) * CELL)

    private fun cellAt(spot: Spot): Int {
        val column = (spot.x / CELL).toInt().coerceIn(0, columns - 1)
        val row = (spot.y / CELL).toInt().coerceIn(0, rows - 1)
        val cell = row * columns + column
        if (walkable[cell]) return cell
        return walkable.indices.filter { walkable[it] }.minBy { centre(it).to(spot) }
    }

    fun canStandAt(spot: Spot): Boolean = !solidNear(spot)

    private fun spread(from: Int, open: BooleanArray): DoubleArray {
        val best = DoubleArray(open.size) { Double.MAX_VALUE }
        val queue = PriorityQueue<Pair<Double, Int>>(compareBy { it.first })
        best[from] = 0.0
        queue += 0.0 to from
        while (queue.isNotEmpty()) {
            val (distance, cell) = queue.poll()
            if (distance > best[cell]) continue
            forNeighbours(cell) { next, length ->
                if (open[next] && distance + length < best[next]) {
                    best[next] = distance + length
                    queue += best[next] to next
                }
            }
        }
        return best
    }

    private inline fun forNeighbours(cell: Int, visit: (Int, Double) -> Unit) {
        val column = cell % columns
        val row = cell / columns
        for (dy in -1..1) for (dx in -1..1) {
            if (dx == 0 && dy == 0) continue
            val c = column + dx
            val r = row + dy
            if (c in 0 until columns && r in 0 until rows) visit(r * columns + c, CELL * hypot(dx.toDouble(), dy.toDouble()))
        }
    }

    private fun pickStands(): List<Stand> {
        val spacing = when (shape) {
            FloorShape.SMALL_AISLES -> 2.2
            FloorShape.OPEN_FLOOR -> 2.6
            else -> 3.0 + random.nextDouble()
        }
        val besideShelf = walkable.indices.filter { walkable[it] }.mapNotNull { cell ->
            val at = centre(cell)
            val shelf = (0 until 16).map { it * PI / 8 }.firstOrNull { solid(at.x + 0.6 * cos(it), at.y + 0.6 * sin(it)) }
            shelf?.let { at to it }
        }.shuffled(random)
        val picked = mutableListOf<Pair<Spot, Double>>()
        for (candidate in besideShelf) if (picked.all { it.first.to(candidate.first) >= spacing }) picked += candidate
        return picked.take(28).mapIndexed { index, (at, facing) -> Stand("s$index", at, facing) }
    }

    private fun roundFromDoor(fromDoor: DoubleArray): List<Int> {
        val left = stands.indices.toMutableSet()
        val round = mutableListOf<Int>()
        var here = left.minBy { fromDoor[cellAt(stands[it].at)] }
        while (true) {
            round += here
            left -= here
            if (left.isEmpty()) return round
            here = left.minBy { distances[it][cellAt(stands[here].at)] }
        }
    }

    /** The way someone would walk: shortest, straight where nothing is in between, corners cut round. */
    fun route(from: Spot, toStand: Int): List<Spot> {
        val field = distances[toStand]
        var cell = cellAt(from)
        val cells = mutableListOf(from)
        while (field[cell] > 0.0) {
            var next = cell
            forNeighbours(cell) { candidate, _ -> if (walkable[candidate] && field[candidate] < field[next]) next = candidate }
            cell = next
            cells += centre(cell)
        }
        val corners = mutableListOf(from)
        var at = 0
        while (at < cells.lastIndex) {
            var reach = at + 1
            for (candidate in cells.lastIndex downTo at + 2) if (clear(cells[at], cells[candidate])) { reach = candidate; break }
            corners += cells[reach]
            at = reach
        }
        return rounded(corners)
    }

    private fun clear(a: Spot, b: Spot): Boolean {
        val steps = (a.to(b) / 0.15).toInt() + 1
        return (0..steps).all {
            val t = it.toDouble() / steps
            val x = a.x + (b.x - a.x) * t
            val y = a.y + (b.y - a.y) * t
            walkable[min(rows - 1, (y / CELL).toInt()) * columns + min(columns - 1, (x / CELL).toInt())]
        }
    }

    private fun rounded(corners: List<Spot>): List<Spot> {
        if (corners.size < 3) return corners
        val line = mutableListOf(corners.first())
        for (i in 1 until corners.lastIndex) {
            val (a, b, c) = Triple(corners[i - 1], corners[i], corners[i + 1])
            val before = min(0.8, a.to(b) / 2) / a.to(b).coerceAtLeast(1e-9)
            val after = min(0.8, b.to(c) / 2) / b.to(c).coerceAtLeast(1e-9)
            val p = Spot(b.x + (a.x - b.x) * before, b.y + (a.y - b.y) * before)
            val q = Spot(b.x + (c.x - b.x) * after, b.y + (c.y - b.y) * after)
            for (k in 0..5) {
                val t = k / 5.0
                line += Spot(
                    (1 - t) * (1 - t) * p.x + 2 * t * (1 - t) * b.x + t * t * q.x,
                    (1 - t) * (1 - t) * p.y + 2 * t * (1 - t) * b.y + t * t * q.y,
                )
            }
        }
        return line + corners.last()
    }

    private companion object {
        const val CELL = 0.3
        const val BODY = 0.3
    }
}

/** How a plan compares with the real floor after moving and turning it, never stretching it, to fit best. */
internal class Verdict(
    val medianError: Double,
    val worstError: Double,
    val mirrored: Boolean,
    val swapped: Boolean,
    /** How far the plan must be turned to match the real floor, -180 to 180. */
    val turnedDegrees: Double,
    val errors: List<Double>,
) {
    val offGridDegrees: Double get() = abs(turnedDegrees - 90 * Math.round(turnedDegrees / 90.0))
}

internal fun HarshFloor.judge(spots: List<SectionSpot>): Verdict {
    val truth = stands.associateBy { it.id }
    val known = spots.filter { it.sectionId in truth }
    val real = known.map { truth.getValue(it.sectionId).at }
    val drawn = known.map { Spot(it.xMetres, it.yMetres) }
    val straight = fit(drawn, real)
    val reflected = fit(drawn.map { Spot(-it.x, it.y) }, real)
    fun rms(distances: List<Double>) = sqrt(distances.sumOf { it * it } / distances.size)
    val placed = straight.second
    val swapped = real.indices.any { i ->
        (0 until i).any { j ->
            val apart = real[i].to(real[j])
            apart > 5.0 && placed[i].to(real[j]) < apart / 3 && placed[j].to(real[i]) < apart / 3
        }
    }
    val errors = placed.indices.map { placed[it].to(real[it]) }
    return Verdict(
        medianError = errors.sorted()[errors.size / 2],
        worstError = errors.max(),
        mirrored = rms(reflected.second.indices.map { reflected.second[it].to(real[it]) }) < 0.7 * rms(errors),
        swapped = swapped,
        turnedDegrees = Math.toDegrees(straight.first),
        errors = errors,
    )
}

private fun fit(from: List<Spot>, to: List<Spot>): Pair<Double, List<Spot>> {
    val fx = from.sumOf { it.x } / from.size
    val fy = from.sumOf { it.y } / from.size
    val tx = to.sumOf { it.x } / to.size
    val ty = to.sumOf { it.y } / to.size
    var dot = 0.0
    var cross = 0.0
    for (i in from.indices) {
        dot += (from[i].x - fx) * (to[i].x - tx) + (from[i].y - fy) * (to[i].y - ty)
        cross += (from[i].x - fx) * (to[i].y - ty) - (from[i].y - fy) * (to[i].x - tx)
    }
    val turn = atan2(cross, dot)
    return turn to from.map {
        Spot(
            tx + (it.x - fx) * cos(turn) - (it.y - fy) * sin(turn),
            ty + (it.x - fx) * sin(turn) + (it.y - fy) * cos(turn),
        )
    }
}
