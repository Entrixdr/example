package app.aisle.core.walk

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

internal data class Place(val x: Double, val y: Double) {
    fun to(o: Place) = hypot(o.x - x, o.y - y)
}

private fun Random.normal() = sqrt(-2 * ln(1 - nextDouble())) * cos(2 * PI * nextDouble())
private fun Random.within(from: Double, to: Double) = from + nextDouble() * (to - from)
private fun Random.chance(share: Double) = nextDouble() < share

/** Aisles with corridors across them. Some big shops have an open corner that people cross diagonally. */
internal class Shop(random: Random, small: Boolean) {
    class Shelf(val id: String, val at: Place, val facing: Double)

    private val width = if (small) 12.0 else 25.0
    private val depth = if (small) 10.0 else 15.0
    private val lanes: List<Double>
    private val corridors: List<Double>
    private val open: Pair<Double, Double>?
    private val nodes: List<Place>
    val shelves: List<Shelf>

    init {
        val spacing = random.within(2.6, 3.8)
        lanes = generateSequence(1.3) { it + spacing }.takeWhile { it < width - 1 }.toList()
        val middle = if (!small && random.nextBoolean()) listOf(depth / 2) else emptyList()
        corridors = listOf(1.3) + middle + listOf(depth - 1.3)
        open = if (!small && random.nextBoolean()) 7.0 to 6.0 else null
        nodes = lanes.flatMap { x -> corridors.map { Place(x, it) } }

        val sites = mutableListOf<Shelf>()
        val wanted = if (small) random.nextInt(9, 15) else random.nextInt(16, 26)
        val apart = if (small) 1.5 else 2.0
        var tries = 0
        while (sites.size < wanted && tries++ < 3_000) {
            val site = when {
                open != null && random.chance(0.3) ->
                    Place(random.within(0.8, open.first), random.within(0.8, open.second)) to random.within(-180.0, 180.0)
                random.chance(0.2) -> Place(random.within(1.0, width - 1), corridors.last()) to 90.0
                else -> Place(lanes.random(random), random.within(2.5, depth - 2.5)) to if (random.nextBoolean()) 0.0 else 180.0
            }
            if (sites.all { it.at.to(site.first) > apart }) sites += Shelf("s${sites.size}", site.first, site.second)
        }
        // The usual way round: up one aisle and down the next, from the door in a corner.
        shelves = sites.sortedBy { s ->
            val lane = lanes.indices.minBy { abs(lanes[it] - s.at.x) }
            lane * 100 + if (lane % 2 == 0) s.at.y else depth - s.at.y
        }.mapIndexed { i, s -> Shelf("section $i", s.at, s.facing) }
    }

    val places: Map<String, Place> get() = shelves.associate { it.id to it.at }

    private fun isOpen(p: Place) = open != null && p.x <= open.first + 0.1 && p.y <= open.second + 0.1

    private fun straight(a: Place, b: Place): Boolean =
        abs(a.x - b.x) < 1e-6 && (lanes.any { abs(it - a.x) < 1e-6 }) ||
            abs(a.y - b.y) < 1e-6 && (corridors.any { abs(it - a.y) < 1e-6 }) ||
            isOpen(a) && isOpen(b)

    fun route(from: Place, to: Place): List<Place> {
        val all = listOf(from, to) + nodes
        val cost = DoubleArray(all.size) { if (it == 0) 0.0 else Double.MAX_VALUE }
        val via = IntArray(all.size)
        val done = BooleanArray(all.size)
        while (true) {
            val i = all.indices.filter { !done[it] }.minBy { cost[it] }
            if (i == 1 || cost[i] == Double.MAX_VALUE) break
            done[i] = true
            for (j in all.indices) if (!done[j] && straight(all[i], all[j])) {
                val length = cost[i] + all[i].to(all[j])
                if (length < cost[j] - 1e-9) {
                    cost[j] = length
                    via[j] = i
                }
            }
        }
        return generateSequence(1) { via[it] }.takeWhile { it != 0 }.map { all[it] }.toList().reversed()
    }
}

/** How one person and their phone behave, the same on all their trips. */
internal class Habits(
    val stepLength: Double,
    val stepsPerSecond: Double,
    val handPitch: Double,
    /** Share of the ways between two shelves with the phone in a pocket. */
    val pocket: Double,
    val trolley: Double,
    val lateSteps: Boolean,
    val orientationStopsInPocket: Boolean = false,
    /** How far from the usual order a shelf may move, in places. */
    val disorder: Double = 1.5,
    val wrongVisits: Double = 0.03,
) {
    companion object {
        fun of(random: Random, orientationStopsInPocket: Boolean = false) = Habits(
            stepLength = 0.65 * (1 + (0.1 * random.normal()).coerceIn(-0.25, 0.25)),
            stepsPerSecond = random.within(1.6, 2.1),
            handPitch = random.within(20.0, 50.0),
            pocket = listOf(0.0, 0.4, 0.9).random(random),
            trolley = listOf(0.0, 0.5, 1.0).random(random),
            lateSteps = random.nextBoolean(),
            orientationStopsInPocket = orientationStopsInPocket,
            disorder = random.within(0.5, 4.0),
        )
    }
}

/** One trip at the level of the phone's sensors. */
internal class TripSimulator(private val shop: Shop, private val habits: Habits, private val random: Random, startedAt: Long) {
    private enum class Carry { HAND, RAISED, POCKET }

    private val dt = 20L
    private var now = startedAt
    private val started = startedAt
    private var at = Place(0.0, 0.0)
    private var heading = 0.0
    private var body = 0.0
    private var phase = 0.0
    private var walking = false

    private val north = random.within(-180.0, 180.0)
    private val driftPerMinute = random.within(0.5, 5.0) * if (random.nextBoolean()) 1 else -1
    private var driftWobble = 0.0
    private var drift = 0.0

    private val hasTrolley = random.chance(habits.trolley)
    private val missed = if (hasTrolley) random.within(0.1, 0.3) else 0.02
    private val sway = random.within(3.0, 8.0) * if (hasTrolley) 0.5 else 1.0
    private val swing = random.within(8.0, 20.0)
    private val stepLength = habits.stepLength * if (hasTrolley) 0.95 else 1.0
    private val hertz = habits.stepsPerSecond * if (hasTrolley) 0.9 else 1.0

    private var carry = Carry.HAND
    private var pose = held(0.0)
    private var movedAt = Long.MIN_VALUE / 2
    private var moveMillis = 1L
    private var poseBefore = pose
    private var lie = held(0.0)
    private var handYaw = 0.0
    private var cadence = 0.0
    private var handPitch = 0.0
    private var raisedYaw = 0.0

    /** Share of [raisedYaw] that stays when the phone is lowered at a shelf. */
    private var leftTurned = 0.0
    private var raisedPitch = 85.0

    private val tracker = StepTracker()
    private val late = mutableListOf<Pair<Long, Long>>()
    private val visits = mutableListOf<SectionVisit>()

    /** Where they really were at each visit. */
    val truth = mutableListOf<Place>()

    /** How far the phone's idea of north was off at each visit, in degrees. */
    val norths = mutableListOf<Double>()

    private fun carryAs(next: Carry) {
        if (next == carry) return
        poseBefore = pose
        carry = next
        movedAt = now
        moveMillis = random.nextLong(600, 1_300)
        when (next) {
            Carry.POCKET -> {
                val tilt = (if (random.nextBoolean()) 90.0 else -90.0) + 15 * random.normal()
                lie = aboutZ(random.within(-180.0, 180.0)) * aboutX(tilt) * aboutY(12 * random.normal())
            }
            Carry.RAISED -> raisedPitch = random.within(70.0, 92.0)
            Carry.HAND -> Unit
        }
    }

    /** [millis] is longer than the sensor's own rate only while they stand and look at a shelf. */
    private fun tick(millis: Long = dt) {
        now += millis
        val seconds = millis / 1000.0
        driftWobble += -driftWobble * seconds / 60 + 0.12 * driftPerMinute * sqrt(seconds) * random.normal()
        drift += (driftPerMinute + driftWobble) * seconds / 60
        handYaw += -handYaw * seconds / 8 + 7 * sqrt(2 * seconds / 8) * random.normal()
        handPitch += -handPitch * seconds / 8 + 5 * sqrt(2 * seconds / 8) * random.normal()

        if (walking) {
            val before = phase
            cadence += -cadence * seconds / 5 + 0.05 * sqrt(2 * seconds / 5) * random.normal()
            phase += hertz * (1 + cadence) * seconds
            if (phase.toInt() != before.toInt()) stepped()
        }
        val swayNow = if (walking) sin(PI * phase) else 0.0
        val yaw = body + sway * swayNow
        val target = when (carry) {
            Carry.HAND -> held(yaw + handYaw + if (walking) 0.0 else raisedYaw * leftTurned, habits.handPitch + handPitch + 2 * swayNow, 3 * swayNow)
            Carry.RAISED -> held(yaw + raisedYaw + handYaw, raisedPitch + handPitch / 2)
            Carry.POCKET -> aboutZ(yaw) * aboutY(swing * swayNow) * lie
        }
        val done = ((now - movedAt).toDouble() / moveMillis).coerceIn(0.0, 1.0)
        pose = if (done >= 1) target else between(poseBefore, target, done * done * (3 - 2 * done))

        if (!(habits.orientationStopsInPocket && carry == Carry.POCKET && done >= 1)) {
            tracker.add(MotionEvent.Turned(now, aboutZ(north + drift + 0.5 * random.normal()) * pose))
        }
        if (late.isNotEmpty()) {
            late.filter { it.first <= now }.forEach { tracker.add(MotionEvent.Stepped(it.second)) }
            late.removeAll { it.first <= now }
        }
    }

    private fun between(a: Orientation, b: Orientation, share: Double): Orientation {
        val sign = if (a.w * b.w + a.x * b.x + a.y * b.y + a.z * b.z < 0) -1 else 1
        val w = a.w + (sign * b.w - a.w) * share
        val x = a.x + (sign * b.x - a.x) * share
        val y = a.y + (sign * b.y - a.y) * share
        val z = a.z + (sign * b.z - a.z) * share
        val size = sqrt(w * w + x * x + y * y + z * z)
        return Orientation(w / size, x / size, y / size, z / size)
    }

    private fun report(at: Long) {
        if (random.chance(missed)) return
        val stamp = at + (25 * random.normal()).toLong()
        val delay = if (habits.lateSteps) random.nextLong(0, 1_900) else 0
        late += (now + delay) to stamp
        if (random.chance(0.01)) late += (now + delay + 50) to stamp
    }

    private fun stepped() {
        val length = stepLength * (1 + 0.05 * random.normal())
        val direction = Math.toRadians(heading)
        at = Place(at.x + length * cos(direction), at.y + length * sin(direction))
        report(now)
    }

    private fun turnTo(goal: Double, degreesPerSecond: Double) {
        val gap = Math.toDegrees(foldAngle(Math.toRadians(goal - body)))
        val most = degreesPerSecond * dt / 1000
        body += gap.coerceIn(-most, most)
    }

    private fun stand(millis: Long) {
        walking = false
        repeat((millis / dt).toInt()) {
            tick()
            if (random.chance(0.02 * dt / 1000)) report(now)
        }
    }

    private fun browse(millis: Long) {
        walking = false
        repeat((millis / 200).toInt()) { tick(200) }
    }

    private fun face(goal: Double) {
        walking = false
        while (abs(foldAngle(Math.toRadians(goal - body))) > 0.03) {
            turnTo(goal, 130.0)
            tick()
        }
    }

    private fun walkTo(goal: Place, last: Boolean, onTick: (Double) -> Unit) {
        walking = true
        val close = if (last) 0.35 else 0.55
        var nearest = Double.MAX_VALUE
        while (true) {
            val left = at.to(goal)
            if (left < close || left > nearest + 0.7 && nearest < 1.5) break
            nearest = minOf(nearest, left)
            turnTo(Math.toDegrees(atan2(goal.y - at.y, goal.x - at.x)), 170.0)
            heading = body
            tick()
            onTick(left)
        }
    }

    private fun stopAt(shelf: Shop.Shelf) {
        // Some turn their whole body to the shelf, some mostly the phone.
        val arrived = body
        val across = Math.toDegrees(foldAngle(Math.toRadians(shelf.facing - body)))
        val turned = body + across * random.within(0.2, 1.0)
        leftTurned = if (random.nextBoolean()) random.nextDouble() else 0.0
        raisedYaw = Math.toDegrees(foldAngle(Math.toRadians(shelf.facing - turned)))
        if (carry == Carry.POCKET && random.nextBoolean()) {
            carryAs(Carry.HAND)
            stand(random.nextLong(600, 1_500))
        }
        face(turned)
        carryAs(if (random.chance(0.7)) Carry.RAISED else Carry.HAND)
        stand(random.nextLong(1_500, 3_000))
        browse(random.nextLong(0, 40_000))
        val seen = if (random.chance(habits.wrongVisits)) shop.shelves.random(random) else shelf
        repeat(random.nextInt(1, 4)) {
            visits += SectionVisit(seen.id, now)
            truth += at
            norths += north + drift
            stand(random.nextLong(500, 2_000))
        }
        carryAs(Carry.HAND)
        stand(random.nextLong(300, 2_500))
        if (random.chance(0.2)) face(arrived)
    }

    private fun go(shelf: Shop.Shelf) {
        val along = random.within(-0.8, 0.8)
        val goal = if (shelf.facing == 90.0) shelf.at.copy(x = shelf.at.x + along) else shelf.at.copy(y = shelf.at.y + along)
        val legs = shop.route(at.snapped(), goal)
        val pocketed = random.chance(habits.pocket)
        val putAwayWhen = random.nextInt(3)
        if (pocketed && putAwayWhen == 0) {
            carryAs(Carry.POCKET)
            stand(random.nextLong(800, 1_800))
        }
        val first = legs.first()
        face(Math.toDegrees(atan2(first.y - at.y, first.x - at.x)))
        if (pocketed && putAwayWhen == 1) carryAs(Carry.POCKET)
        val length = (listOf(at) + legs).zipWithNext().sumOf { (a, b) -> a.to(b) }
        var walked = at
        var far = 0.0
        val takeOutBefore = if (random.nextBoolean()) random.within(1.0, 4.0) else -1.0
        for ((i, leg) in legs.withIndex()) walkTo(leg, i == legs.lastIndex) { left ->
            far += walked.to(at)
            walked = at
            if (pocketed && putAwayWhen == 2 && far > 1.5 && length > 5 && far < length / 2) carryAs(Carry.POCKET)
            if (i == legs.lastIndex && left < takeOutBefore) carryAs(Carry.HAND)
        }
    }

    /** Back onto the aisle they stand in, so that the next route starts from it. */
    private var lane = Place(0.0, 0.0)
    private fun Place.snapped() = lane

    fun run(stops: List<Shop.Shelf>): WalkedTrip {
        at = stops.first().at
        lane = at
        body = stops.first().facing + 60 * random.normal()
        pose = held(body)
        stand(1_000)
        for ((i, stop) in stops.withIndex()) {
            if (i > 0) {
                go(stop)
                lane = stop.at
            }
            stopAt(stop)
        }
        stand(2_100)
        return WalkedTrip(started, tracker.path, visits.toList())
    }
}

/** What one person bought on one trip: some shelves, roughly in the usual order. */
internal fun Shop.trip(habits: Habits, random: Random, startedAt: Long): WalkedTrip {
    val share = random.within(0.45, 0.85)
    val order = shelves.withIndex()
        .filter { random.chance(share) }
        .sortedBy { it.index + habits.disorder * random.normal() }
        .map { it.value }
    return TripSimulator(this, habits, random, startedAt).run(order.ifEmpty { shelves.take(3) })
}

/** How far a plan is from the truth after laying one over the other without stretching it. */
internal class Match(plan: Map<String, Place>, truth: Map<String, Place>) {
    private val ids = plan.keys.filter { it in truth }.sorted()
    private var turned = 0.0
    private val straight = errors(plan, truth, 1)
    private val mirrored = errors(plan, truth, -1)
    val errors: List<Double> get() = straight.values.sorted()
    fun of(id: String) = straight.getValue(id)
    val median = straight.values.sorted().middle()

    /** Only a plan that fits much better in a mirror is mirrored; a few sections in one aisle fit both ways. */
    val isMirrored = mirrored.values.average() < 0.5 * straight.values.average() && straight.values.average() > 2
    val swapped: Int

    init {
        var pairs = 0
        for (a in ids) for (b in ids) if (a < b && straight.getValue(a) > 5 && straight.getValue(b) > 5) {
            val (pa, pb) = moved.getValue(a) to moved.getValue(b)
            if (pa.to(truth.getValue(b)) + pb.to(truth.getValue(a)) < straight.getValue(a) + straight.getValue(b)) pairs++
        }
        swapped = pairs
    }

    /** Degrees by which the plan has to be turned to lie like the truth. */
    val turn get() = Math.toDegrees(turned)

    val isWrong get() = median > 5 || isMirrored || swapped > 0

    private lateinit var moved: Map<String, Place>

    private fun errors(plan: Map<String, Place>, truth: Map<String, Place>, mirror: Int): Map<String, Double> {
        val from = ids.map { plan.getValue(it).run { Place(x * mirror, y) } }
        val to = ids.map { truth.getValue(it) }
        val a = Place(from.map { it.x }.average(), from.map { it.y }.average())
        val b = Place(to.map { it.x }.average(), to.map { it.y }.average())
        var c = 0.0
        var s = 0.0
        for (i in ids.indices) {
            val (px, py) = Place(from[i].x - a.x, from[i].y - a.y)
            val (qx, qy) = Place(to[i].x - b.x, to[i].y - b.y)
            c += px * qx + py * qy
            s += px * qy - py * qx
        }
        val angle = atan2(s, c)
        val placed = ids.indices.associate { i ->
            val px = from[i].x - a.x
            val py = from[i].y - a.y
            ids[i] to Place(b.x + px * cos(angle) - py * sin(angle), b.y + px * sin(angle) + py * cos(angle))
        }
        if (mirror == 1) {
            moved = placed
            turned = angle
        }
        return placed.mapValues { (id, p) -> p.to(truth.getValue(id)) }
    }
}

internal fun List<Double>.middle(): Double = if (isEmpty()) Double.NaN else sorted()[size / 2]
internal fun List<Double>.quantile(q: Double): Double = if (isEmpty()) Double.NaN else sorted()[(ceil(size * q).toInt() - 1).coerceAtLeast(0)]

