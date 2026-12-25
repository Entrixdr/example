package app.aisle.core.map

import app.aisle.core.itemKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** What customers of [TownShop] are told, on the day after it was mapped and later on, when things have moved. */
class TownShopTest {
    private val aisles = TownShop.shelves.keys.mapIndexed { i, name -> Aisle(i + 1L, name) }
    private val names = TownShop.shelves.values.flatten().flatten()

    /** The shop as it really is, and what someone noted down who walks through it now and then. */
    private inner class Life(seed: Int) {
        private val random = Random(seed)
        private val tags = TagReader(random, garbled = 0.15)
        val stands = TownShop.shelves.map { (aisle, stretches) -> aisles.first { it.name == aisle } to stretches.map { it.toMutableList() } }.toMap()
        private var onOffer = emptyList<String>()
        private val meant = HashMap<String, MutableSet<String>>()
        private val readAt = HashMap<Aisle, Int>()
        private val movedAt = HashMap<String, Int>()
        val rounds = ArrayList<TripTrace>()

        val now get() = START + (rounds.size - 1) * 10 * DAY + DAY

        fun aislesOf(name: String) = stands.filterValues { all -> all.any { name in it } }.keys + if (name in onOffer) setOf(aisles[0]) else emptySet()

        fun meaningOf(found: Found) = found.itemKeys.flatMap { meant[it].orEmpty() }.toSet()

        /** Nobody has been in the aisle since it changed, so nobody can know. */
        fun isNews(name: String, aisle: Aisle) = (movedAt[name] ?: -1) > (readAt[aisle] ?: -1)

        private fun rearrange(round: Int) {
            val shelves = stands.values.flatten()
            repeat(names.size * 3 / 100) {
                val from = shelves.filter { it.isNotEmpty() }.random(random)
                val name = from.removeAt(random.nextInt(from.size))
                shelves.random(random).add(name)
                movedAt[name] = round
            }
            // Two aisles are laid out anew, half of each.
            if (round == 2) for (i in 0..1) {
                val a = stands.getValue(aisles.first { it.name == "Aisle 3" })[i]
                val b = stands.getValue(aisles.first { it.name == "Aisle 4" })[i]
                val was = a.toList()
                a.clear(); a += b
                b.clear(); b += was
                for (name in a + b) movedAt[name] = round
            }
            for (name in onOffer) movedAt[name] = round
            onOffer = names.shuffled(random).take(6)
        }

        fun walk() {
            val round = rounds.size
            if (round > 0) rearrange(round)
            rounds += TripWriter(START + round * 10 * DAY).apply {
                for (aisle in aisles.shuffled(random)) if (round == 0 || random.nextInt(3) > 0) inAisle(aisle) {
                    readAt[aisle] = round
                    val stretches = stands.getValue(aisle) + if (aisle == aisles[0]) listOf(onOffer) else emptyList()
                    for (view in stretches.flatMap { it.chunked(5) }) {
                        val read = view.filter { random.nextInt(12) > 0 }.map { name -> tags.read(name).also { meant.getOrPut(itemKey(it), ::HashSet) += name } }
                        if (read.isNotEmpty()) shelf(*read.toTypedArray())
                    }
                }
            }.trace()
        }
    }

    private class Asked(val words: String, val wanted: (String) -> Boolean)

    private val everyday = TownShop.questions.map { Asked(it.asked, it::isMetBy) }
    private val byName = names.map { name -> Asked(name) { it == name } }

    /** How many of the answers are what, by the first answer to each question. */
    private class Tally(var asked: Int = 0, var right: Int = 0, var sureOfAnotherThing: Int = 0, var sureOfWrongAisle: Int = 0, var unknowable: Int = 0, var needless: Int = 0) {
        override fun toString() = "of $asked, right $right, sure of another thing $sureOfAnotherThing, sure of a wrong aisle $sureOfWrongAisle, moved since $unknowable, needless doubt $needless"
    }

    private fun Tally.ask(all: List<Asked>, life: Life) {
        val search = ProductSearch(everSeen(life.rounds))
        val map = StoreMapper.build(life.rounds.flatMap { it.rounds() }, life.now)
        for (one in all) {
            asked++
            val first = search.find(one.words, map, life.now).found.firstOrNull() ?: continue
            val aisle = first.place.aisle!!
            val meant = life.meaningOf(first)
            val isThere = meant.any { aisle in life.aislesOf(it) }
            if (isThere && meant.any(one.wanted)) right++
            if (isThere && first.place.mayHaveMoved) needless++
            if (first.isOnlyClose || first.place.mayHaveMoved) continue
            when {
                isThere -> if (meant.none(one.wanted)) sureOfAnotherThing++
                meant.any { life.isNews(it, aisle) } -> unknowable++
                else -> sureOfWrongAisle++
            }
        }
    }

    @Test fun `the questions are about this shop`() {
        for (question in TownShop.questions) for (wanted in question.wanted) assertTrue("${question.asked} = $wanted", names.any { wanted in it })
        assertEquals("no two products share a key", names.size, names.map(::itemKey).toSet().size)
    }

    @Test fun `an answer that sounds sure is not wrong, on the first day and after things have moved`() {
        for (walks in 1..4) {
            val words = Tally()
            val labels = Tally()
            for (seed in 1..6) {
                val life = Life(seed).apply { repeat(walks) { walk() } }
                words.ask(everyday, life)
                labels.ask(byName, life)
            }
            println("TOWN after $walks walks, in customers' words: $words")
            println("TOWN after $walks walks, by the name on the label: $labels")
            for (tally in listOf(words, labels)) {
                assertTrue("$walks walks: $tally", tally.sureOfWrongAisle * 500 <= tally.asked)
                assertTrue("$walks walks: $tally", tally.sureOfAnotherThing * 40 <= tally.asked)
                assertTrue("$walks walks: $tally", tally.needless * 7 <= tally.asked)
            }
            assertTrue("$walks walks: $words", words.right >= words.asked * 0.68)
            assertTrue("$walks walks: $labels", labels.right >= labels.asked * 0.85)
        }
    }

    private companion object {
        const val START = NOW - 60 * DAY
    }
}
