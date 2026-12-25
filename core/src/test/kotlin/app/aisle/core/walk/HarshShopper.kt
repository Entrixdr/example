package app.aisle.core.walk

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Unit quaternions as Android defines them: from phone axes to the world, right-handed, x east, y north, z up. */
internal object Quat {
    fun about(x: Double, y: Double, z: Double, degrees: Double): Orientation {
        val half = Math.toRadians(degrees) / 2
        return Orientation(cos(half), x * sin(half), y * sin(half), z * sin(half))
    }

    fun x(degrees: Double) = about(1.0, 0.0, 0.0, degrees)
    fun y(degrees: Double) = about(0.0, 1.0, 0.0, degrees)
    fun z(degrees: Double) = about(0.0, 0.0, 1.0, degrees)

    fun product(a: Orientation, b: Orientation) = Orientation(
        a.w * b.w - a.x * b.x - a.y * b.y - a.z * b.z,
        a.w * b.x + a.x * b.w + a.y * b.z - a.z * b.y,
        a.w * b.y - a.x * b.z + a.y * b.w + a.z * b.x,
        a.w * b.z + a.x * b.y - a.y * b.x + a.z * b.w,
    )

    fun product(vararg turns: Orientation): Orientation = turns.reduce { a, b -> product(a, b) }

    /** Where a direction in phone axes points in the world. */
    fun turn(q: Orientation, x: Double, y: Double, z: Double): Triple<Double, Double, Double> {
        val pure = Orientation(0.0, x, y, z)
        val r = product(product(q, pure), Orientation(q.w, -q.x, -q.y, -q.z))
        return Triple(r.x, r.y, r.z)
    }

    fun between(a: Orientation, b: Orientation, t: Double): Orientation {
        val sign = if (a.w * b.w + a.x * b.x + a.y * b.y + a.z * b.z < 0) -1 else 1
        fun mix(p: Double, q: Double) = p * (1 - t) + sign * q * t
        val m = Orientation(mix(a.w, b.w), mix(a.x, b.x), mix(a.y, b.y), mix(a.z, b.z))
        val n = sqrt(m.w * m.w + m.x * m.x + m.y * m.y + m.z * m.z)
        return if (n < 1e-6) b else Orientation(m.w / n, m.x / n, m.y / n, m.z / n)
    }
}

/** [attitude] turns phone axes into body axes: x to the right hand, y the way the body faces, z up. */
private class Carry(val name: String, val attitude: Orientation, val swing: Double = 2.0, val away: Boolean = false, val rolling: Boolean = false)

/** What stays the same about one person and their phone from trip to trip. */
internal class HarshPerson(random: Random, val strideMetres: Double, putsPhoneAway: Double = 1.0) {
    val leftHanded = random.nextDouble() < 0.25
    val usesPocket = putsPhoneAway * random.nextDouble() * 0.7
    val usesTrolley = putsPhoneAway * random.nextDouble() * 0.8

    /** How the phone lies on the trolley: along it, across it, or any way. */
    val trolleyLie = when (random.nextInt(5)) {
        0, 1 -> random.nextGaussian() * 8
        2 -> 90.0
        3 -> -90.0
        else -> random.nextDouble() * 360
    }
}

internal class HarshPhone(random: Random) {
    val driftSign = if (random.nextBoolean()) 1 else -1
    val sleepsWhenPutAway = random.nextDouble() < 0.1
}

internal class HarshTrouble(
    val wrongVisits: Double = 0.05,
    val lateTicks: Double = 0.10,
    val gyroJumps: Double = 0.10,
    val longSilence: Double = 0.20,
    val bursts: Boolean = true,
    /** How much of the walking is done with the phone in a pocket, a bag or on the trolley. At 0 it stays in the hand. */
    val putsPhoneAway: Double = 1.0,
    /** Changing the way the phone is carried in mid-walk, looking round, stepping back. */
    val fidgets: Double = 1.0,
) {
    companion object {
        /** A third keep the phone in the hand, a third put it away now and then, a third do so most of the time. */
        fun ofShop(seed: Long) = when ((seed / 5 % 3).toInt()) {
            0 -> HarshTrouble(putsPhoneAway = 0.0, fidgets = 0.3)
            1 -> HarshTrouble(putsPhoneAway = 0.4, fidgets = 0.6)
            else -> HarshTrouble()
        }
    }
}

internal class HarshTrip(
    val events: List<MotionEvent>,
    val visits: List<SectionVisit>,
    val truth: List<WalkPoint>,
    /** When the phone was moved, and to where. */
    val carried: List<Pair<Long, String>>,
) {
    fun track(stepLength: Double = 0.65): WalkedTrip {
        val tracker = StepTracker(stepLength)
        events.forEach(tracker::add)
        return WalkedTrip(visits.first().atMillis, tracker.path, visits)
    }

    /** The trip as a perfect tracker would have it, to test the planner by itself. */
    fun exactly(): WalkedTrip {
        val steps = truth.distinctBy { it.atMillis }
        var metres = 0.0
        val path = steps.mapIndexed { i, at ->
            if (i > 0) metres += hypot(at.x - steps[i - 1].x, at.y - steps[i - 1].y)
            at.copy(driftMetres = 0.4 * sqrt(metres))
        }
        return WalkedTrip(visits.first().atMillis, path, visits)
    }
}

/**
 * One shopping trip simulated 50 times a second. The phone's readings come from where the body faces, how the phone is
 * carried and what the gyroscope gets wrong; nothing here knows how the tracker works.
 */
internal class HarshShopper(
    private val floor: HarshFloor,
    private val person: HarshPerson,
    private val phone: HarshPhone,
    private val trouble: HarshTrouble,
    private val startMillis: Long,
    seed: Long,
) {
    private class Late(val deliverAt: Double, val order: Int, val event: MotionEvent)

    private val random = Random(seed)
    private val events = mutableListOf<Late>()
    private val visits = mutableListOf<SectionVisit>()
    private val truth = mutableListOf<WalkPoint>()
    private val carried = mutableListOf<Pair<Long, String>>()

    private var time = 0.0
    private var at = floor.door
    private var facing = 90.0
    private var stepPhase = 0.0
    private var stepLength = 0.65
    private var cadence = 1.8

    private val withTrolley = random.nextDouble() < person.usesTrolley
    private val stride = person.strideMetres * (if (withTrolley) 0.86 + random.nextDouble() * 0.14 else 1.0)
    private val missed = if (withTrolley) 0.10 + random.nextDouble() * 0.20 else 0.03
    private var missBurstUntil = -1.0
    private var doubleBurstUntil = -1.0

    private var north = random.nextDouble() * 360
    private val driftPerSecond = (if (random.nextDouble() < 0.7) phone.driftSign else -phone.driftSign) *
        (0.5 + random.nextDouble() * 4.5) / 60
    private var wander = 0.0
    private var sway = 0.0
    private var bob = 0.0
    private val swaySize = 4 + random.nextDouble() * 6
    private val jumpAt = if (random.nextDouble() < trouble.gyroJumps) 30 + random.nextDouble() * 200 else Double.MAX_VALUE
    private var jumped = false
    private val silentFrom = if (random.nextDouble() < trouble.longSilence) 20 + random.nextDouble() * 150 else Double.MAX_VALUE
    private val newNorthAfterSilence = random.nextDouble() < 0.3
    private var wasSilent = false

    private val handTurn = if (person.leftHanded) -(20 + random.nextDouble() * 15) else random.nextGaussian() * 8
    private val handRoll = if (person.leftHanded) 15 + random.nextDouble() * 10 else random.nextGaussian() * 5
    private val handPitch = 25 + random.nextDouble() * 35
    private var carry = inHand()
    private var carryBefore = carry
    private var carriedSince = -10.0

    private fun inHand() = Carry(
        "hand",
        Quat.product(Quat.z(handTurn + random.nextGaussian() * 4), Quat.x(handPitch + random.nextGaussian() * 5), Quat.y(handRoll)),
    )

    private fun raised(): Carry {
        val upright = Quat.product(Quat.z(random.nextGaussian() * 12), Quat.x(80 + random.nextGaussian() * 6))
        return Carry("scan", if (random.nextInt(4) == 0) Quat.product(upright, Quat.z(if (random.nextBoolean()) 90.0 else -90.0)) else upright)
    }

    private fun inPocket() = Carry(
        "pocket",
        Quat.product(
            Quat.z(random.nextDouble() * 360),
            Quat.x((if (random.nextInt(3) == 0) 90 else -90) + random.nextGaussian() * 15),
            Quat.y(random.nextGaussian() * 20 + if (random.nextBoolean()) 180 else 0),
        ),
        swing = 18.0,
        away = true,
    )

    private fun inBag() = Carry(
        "bag",
        Quat.product(Quat.z(random.nextDouble() * 360), Quat.x(random.nextDouble() * 360), Quat.y(random.nextDouble() * 360)),
        swing = 8.0,
        away = true,
    )

    private fun onTrolley() = Carry(
        "trolley",
        Quat.product(Quat.z(person.trolleyLie + random.nextGaussian() * 6), Quat.x(random.nextDouble() * 20)),
        rolling = true,
    )

    private fun take(next: Carry) {
        carryBefore = carry
        carry = next
        carriedSince = time
        carried += millis(time) to next.name
    }

    private fun millis(seconds: Double) = startMillis + (seconds * 1000).toLong()

    private fun tick(moving: Boolean) {
        time += TICK * (0.8 + random.nextDouble() * 0.4)
        wander += random.nextGaussian() * 0.15 * sqrt(TICK)
        sway += (random.nextGaussian() * 2.5 - sway) * 0.05
        if (!jumped && time > jumpAt) {
            jumped = true
            north += (if (random.nextBoolean()) 1 else -1) * (20 + random.nextDouble() * 100)
        }
        val silent = time in silentFrom..(silentFrom + 60) || (phone.sleepsWhenPutAway && carry.away)
        if (wasSilent && !silent && newNorthAfterSilence) north += random.nextDouble() * 360
        wasSilent = silent
        if (silent) return

        val blend = min(1.0, (time - carriedSince) / 0.7)
        val attitude = if (blend < 1) Quat.between(carryBefore.attitude, carry.attitude, blend) else carry.attitude
        val rhythm = if (moving) sin(PI * stepPhase) else 0.0
        val bodySway = if (carry.rolling) 1.0 * rhythm else swaySize * rhythm
        bob += (random.nextGaussian() * 6 - bob) * 0.1
        val q = Quat.product(
            Quat.z(facing - 90 + bodySway + sway + north + wander + driftPerSecond * time),
            Quat.x(carry.swing * rhythm + bob),
            attitude,
        )
        events += Late(time, events.size, MotionEvent.Turned(millis(time), q))
    }

    private fun footfall() {
        if (time < missBurstUntil && random.nextDouble() < 0.7) return
        if (random.nextDouble() < missed) return
        report(time)
        if (time < doubleBurstUntil) report(time + 0.28)
    }

    private fun report(happened: Double) {
        events += Late(
            happened + 0.1 + random.nextDouble() * 1.9,
            events.size,
            MotionEvent.Stepped(millis(happened + random.nextGaussian() * 0.04)),
        )
    }

    private fun mark() {
        truth += WalkPoint(millis(time), at.x, at.y, 0.0)
    }

    private fun advanceStride(): Double {
        val before = floor(stepPhase)
        stepPhase += cadence * TICK
        if (floor(stepPhase) > before) {
            footfall()
            mark()
            stepLength = stride * (1 + random.nextGaussian() * 0.07)
        }
        return stepLength * cadence * TICK
    }

    private fun turnTowards(degrees: Double, perSecond: Double) {
        val off = wrap(degrees - facing)
        facing += off.coerceIn(-perSecond * TICK, perSecond * TICK)
    }

    private fun wrap(degrees: Double): Double = degrees - 360 * floor((degrees + 180) / 360)

    private fun walk(line: List<Spot>, changeOnTheWay: Boolean) {
        val length = line.zipWithNext { a, b -> a.to(b) }.sum()
        val changeAt = if (changeOnTheWay && random.nextDouble() < 0.2 * trouble.fidgets * trouble.putsPhoneAway) random.nextDouble() * length else Double.MAX_VALUE
        val pauseAt = if (random.nextDouble() < 0.15 * trouble.fidgets) random.nextDouble() * length else Double.MAX_VALUE
        var changed = false
        var paused = false
        var walked = 0.0
        var target = 1
        cadence = 1.8 + random.nextGaussian() * 0.12 - if (withTrolley) 0.15 else 0.0
        while (target < line.size) {
            var move = advanceStride()
            walked += move
            while (target < line.size) {
                val left = at.to(line[target])
                if (left > move) {
                    val share = move / left
                    facingAlong(at, line[target])?.let { turnTowards(it, 200.0) }
                    at = Spot(at.x + (line[target].x - at.x) * share, at.y + (line[target].y - at.y) * share)
                    break
                }
                move -= left
                at = line[target++]
            }
            tick(moving = true)
            if (!changed && walked > changeAt) {
                changed = true
                take(if (carry.away) inHand() else if (carry.rolling) carry else inPocket())
            }
            if (!paused && walked > pauseAt) {
                paused = true
                lookAround()
            }
        }
        mark()
    }

    private fun facingAlong(a: Spot, b: Spot): Double? =
        if (a.to(b) < 1e-6) null else Math.toDegrees(atan2(b.y - a.y, b.x - a.x))

    private fun lookAround() {
        val turn = (if (random.nextBoolean()) 1 else -1) * (60 + random.nextDouble() * 300)
        val back = facing
        var turned = 0.0
        while (abs(turned) < abs(turn)) {
            val by = 90 * TICK * if (turn > 0) 1 else -1
            facing += by
            turned += by
            tick(moving = false)
        }
        if (random.nextBoolean()) repeat(2 + random.nextInt(3)) { report(time - it * 0.45) }
        stand(1.0 + random.nextDouble() * 2, back)
    }

    private fun stand(seconds: Double, towards: Double) {
        val until = time + seconds
        while (time < until) {
            turnTowards(towards, 150.0)
            tick(moving = false)
        }
        mark()
    }

    private fun stepBack() {
        repeat((2 / (cadence * TICK)).toInt()) {
            val move = advanceStride()
            val back = Math.toRadians(facing + 180)
            val next = Spot(at.x + move * cos(back), at.y + move * sin(back))
            if (floor.canStandAt(next)) at = next
            tick(moving = true)
        }
    }

    private fun look(stand: Stand) {
        val scanning = random.nextDouble() < 0.7
        val shelf = Math.toDegrees(stand.facing) + random.nextGaussian() * 15
        take(if (scanning) raised() else inHand())
        stand(1.2, shelf)
        val id = if (random.nextDouble() < trouble.wrongVisits) floor.stands[random.nextInt(floor.stands.size)].id else stand.id
        val late = if (visits.isNotEmpty() && random.nextDouble() < trouble.lateTicks) 5 + random.nextDouble() * 15 else 0.0
        visits += SectionVisit(id, millis(time + late))
        stand(1.5 + random.nextDouble() * 5, shelf)
        if (random.nextDouble() < 0.3) visits += SectionVisit(id, millis(time))
        if (trouble.bursts && random.nextDouble() < 0.15) repeat(2 + random.nextInt(5)) { report(time - it * 0.5) }
        if (random.nextDouble() < 0.25 * trouble.fidgets) stepBack()
        stand(0.5 + random.nextDouble(), shelf)
    }

    private fun go(toStand: Int) {
        val line = floor.route(at, toStand)
        if (trouble.bursts && random.nextDouble() < 0.06) missBurstUntil = time + 5 + random.nextDouble() * 10
        if (trouble.bursts && random.nextDouble() < 0.04) doubleBurstUntil = time + 4 + random.nextDouble() * 4
        val length = line.zipWithNext { a, b -> a.to(b) }.sum()
        if (withTrolley && length > 6 && random.nextDouble() < 0.25) {
            leaveTrolley(line, length - 4, toStand)
            return
        }
        take(
            when {
                withTrolley && random.nextDouble() < 0.7 -> onTrolley()
                random.nextDouble() < person.usesPocket -> if (random.nextInt(4) == 0) inBag() else inPocket()
                else -> inHand()
            },
        )
        walk(line, changeOnTheWay = true)
        look(floor.stands[toStand])
    }

    /** The phone lies on the trolley, comes along to the shelf for the last metres, and goes back with its owner. */
    private fun leaveTrolley(line: List<Spot>, leaveAfter: Double, toStand: Int) {
        val rolling = mutableListOf(line.first())
        var walked = 0.0
        var rest = line
        for (i in 1..line.lastIndex) {
            val piece = line[i - 1].to(line[i])
            if (walked + piece >= leaveAfter) {
                val share = max(0.0, leaveAfter - walked) / piece.coerceAtLeast(1e-9)
                val split = Spot(line[i - 1].x + (line[i].x - line[i - 1].x) * share, line[i - 1].y + (line[i].y - line[i - 1].y) * share)
                rolling += split
                rest = listOf(split) + line.drop(i)
                break
            }
            walked += piece
            rolling += line[i]
        }
        take(onTrolley())
        walk(rolling, changeOnTheWay = false)
        take(inHand())
        stand(1.0, facing)
        walk(rest, changeOnTheWay = false)
        look(floor.stands[toStand])
        take(inHand())
        walk(listOf(at) + rest.reversed().drop(1), changeOnTheWay = false)
        take(onTrolley())
        stand(1.5, facing)
    }

    /** Tracking starts with the first scan, so the first section is where the path begins. */
    fun shop(round: List<Int>): HarshTrip {
        at = floor.stands[round.first()].at
        facing = Math.toDegrees(floor.stands[round.first()].facing)
        carry = raised()
        carryBefore = carry
        visits += SectionVisit(floor.stands[round.first()].id, millis(0.0))
        mark()
        stand(2 + random.nextDouble() * 4, facing)
        round.drop(1).forEach(::go)
        return HarshTrip(
            events.sortedWith(compareBy({ it.deliverAt }, { it.order })).map { it.event },
            visits.sortedBy { it.atMillis },
            truth,
            carried,
        )
    }

    private companion object {
        const val TICK = 0.02
    }
}

/** One shop, the people who use one phone in it, and their trips in order. */
internal class HarshWorld(
    val floor: HarshFloor,
    seed: Long,
    private val trouble: HarshTrouble = HarshTrouble.ofShop(seed),
    private val onlySections: Int = Int.MAX_VALUE,
    people: Int? = null,
) {
    private val random = Random(seed * 31 + 7)
    private val phone = HarshPhone(random)
    private val people: List<HarshPerson> = when (people ?: if (random.nextDouble() < 0.3) 2 else 1) {
        1 -> listOf(HarshPerson(random, (0.65 + random.nextGaussian() * 0.065).coerceIn(0.5, 0.82), trouble.putsPhoneAway))
        else -> listOf(HarshPerson(random, 0.55, trouble.putsPhoneAway), HarshPerson(random, 0.78, trouble.putsPhoneAway))
    }
    private val liked = floor.stands.indices.associateWith { if (random.nextDouble() < 0.5) 0.8 else 0.25 }
    private val few = floor.stands.indices.shuffled(random).take(onlySections).toSet()

    fun raw(trip: Int): HarshTrip {
        val dice = Random(random.nextLong())
        val rank = floor.usualRound.withIndex().associate { (place, stand) -> stand to place + dice.nextGaussian() * 1.5 }
        val round = floor.usualRound
            .filter { if (onlySections < Int.MAX_VALUE) it in few else dice.nextDouble() < liked.getValue(it) }
            .ifEmpty { floor.usualRound.take(3) }
            .sortedBy { rank.getValue(it) }
            .toMutableList()
        if (round.size > 4 && dice.nextDouble() < 0.4) round += round[dice.nextInt(round.size - 2)]
        val person = people[dice.nextInt(people.size)]
        return HarshShopper(floor, person, phone, trouble, 1_700_000_000_000 + trip * 86_400_000L * 3, dice.nextLong()).shop(round)
    }

    fun trips(count: Int): List<WalkedTrip> = (0 until count).map { raw(it).track() }
}
