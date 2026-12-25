package app.aisle.core.map

import app.aisle.core.itemKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.management.ManagementFactory
import kotlin.random.Random

/** How often a customer is sent the right way in [AisledShop]. */
class AisledShopTest {
    private class Asked(val query: String, val good: Good?, val word: String?)

    /** Shares of all queries. */
    private class Score(val first: Double, val inThree: Double, val nothing: Double, val sureButWrong: Double, val hedged: Double, val otherThing: Double) {
        override fun toString() = "first %.1f, in three %.1f, nothing %.1f, sure but wrong %.2f, may have moved %.1f, not what was asked %.1f %%"
            .format(100 * first, 100 * inThree, 100 * nothing, 100 * sureButWrong, 100 * hedged, 100 * otherThing)
    }

    private val Good.words get() = ProductNames().read(name).words
    private fun <T> List<T>.anyOf(random: Random) = this[random.nextInt(size)]

    /** One word that says what it is and one that says which. */
    private fun twoWords(good: Good, random: Random): String {
        val words = good.words.filter { it.length > 1 }.distinct()
        return listOf(words.last(), words.dropLast(1).anyOf(random)).shuffled(random).joinToString(" ")
    }

    private fun misspelt(query: String, random: Random): String {
        val words = query.split(' ').toMutableList()
        val at = words.indices.filter { words[it].length >= 5 }.randomOrNull(random) ?: words.indices.maxBy { words[it].length }
        val word = words[at]
        val i = random.nextInt(1, word.length - 1)
        words[at] = when (random.nextInt(4)) {
            0 -> word.removeRange(i, i + 1)
            1 -> word.substring(0, i) + word[i] + word.substring(i)
            2 -> word.substring(0, i) + word[i + 1] + word[i] + word.substring(i + 2)
            else -> word.replaceRange(i, i + 1, ('a' + random.nextInt(26)).toString())
        }
        return words.joinToString(" ")
    }

    private fun queries(shop: AisledShop, each: Int): Map<String, List<Asked>> {
        val random = Random(each)
        val seen = shop.goods.filter { it in shop.seen }
        fun some(of: (Good) -> String) = List(each) { seen.anyOf(random).let { Asked(of(it), it, null) } }
        return linkedMapOf(
            "exact name" to some { it.name },
            "two words" to some { twoWords(it, random) },
            "everyday word" to List(each) { seen.anyOf(random).sort.asked.anyOf(random).let { Asked(it, null, it) } },
            "misspelt" to some { misspelt(twoWords(it, random), random) },
        )
    }

    private fun AisledShop.standsThere(found: Found, place: SeenPlace) = found.itemKeys.flatMap(::meaningOf).any { place.aisle in aislesOf(it) }

    /** Whether going to [found] gets the customer what they asked for, or at least to where it stands. */
    private fun AisledShop.isRight(asked: Asked, found: Found): Boolean =
        if (asked.good != null) found.place.aisle in aislesOf(asked.good)
        else goods.any { asked.word in it.sort.asked && it in found.itemKeys.flatMap(::meaningOf) && found.place.aisle in aislesOf(it) }

    private fun score(shop: AisledShop, search: ProductSearch, map: StoreMap, asked: List<Asked>): Score {
        val answers = asked.map { it to search.find(it.query, map, shop.now).found }
        fun share(of: (Asked, List<Found>) -> Boolean) = answers.count { (asked, found) -> of(asked, found) } / asked.size.toDouble()
        for ((one, found) in answers.filter { (one, found) -> found.isEmpty() || !shop.isRight(one, found[0]) }.take(Integer.getInteger("aisledShow", 0))) {
            println("SHOW ${one.query} | ${one.good?.name} ${one.good?.let(shop::aislesOf)?.map { it.name }} | " + found.take(3).map { "${it.name} ${it.place.aisle?.name}" })
        }
        return Score(
            share { one, found -> found.firstOrNull()?.let { shop.isRight(one, it) } ?: false },
            share { one, found -> found.take(3).any { shop.isRight(one, it) } },
            share { _, found -> found.isEmpty() },
            share { _, found -> found.firstOrNull()?.let { !it.place.mayHaveMoved && !shop.standsThere(it, it.place) } ?: false },
            share { _, found -> found.firstOrNull()?.place?.mayHaveMoved ?: false },
            share { one, found -> found.firstOrNull()?.let { shop.standsThere(it, it.place) && !shop.isRight(one, it) } ?: false },
        )
    }

    private fun neverSeen(shop: AisledShop, count: Int): List<Good> {
        val known = shop.goods.map { ProductNames().read(it.name).words.toSet() }.toSet()
        return AisledShelves.SORTS.flatMap { sort -> sort.names.map { Good(it, sort) } }.filter { it.words.toSet() !in known }.shuffled(Random(count)).take(count)
    }

    private class Guessed(val right: Double, val wrong: Double, val none: Double, val foundInstead: Double)

    private fun guesses(shop: AisledShop, search: ProductSearch, map: StoreMap, count: Int): Guessed {
        val asked = neverSeen(shop, count).map { it to search.find(it.name, map, shop.now) }
        fun share(of: (Good, Answers) -> Boolean) = asked.count { (good, answers) -> of(good, answers) } / asked.size.toDouble()
        for ((good, all) in asked.filter { (_, all) -> all.found.isNotEmpty() }.take(Integer.getInteger("aisledShow", 0))) println("SHOW never ${good.name} | ${all.found.take(3).map { it.name }}")
        fun Answers.isRight(good: Good) = guesses.firstOrNull()?.aisle?.name == good.sort.aisle
        return Guessed(
            share { good, all -> all.found.isEmpty() && all.isRight(good) },
            share { good, all -> all.found.isEmpty() && all.guesses.isNotEmpty() && !all.isRight(good) },
            share { _, all -> all.found.isEmpty() && all.guesses.isEmpty() }, share { _, all -> all.found.isNotEmpty() },
        )
    }

    private val rounds = (System.getProperty("aisledRounds") ?: "1,3").split(',').map(String::toInt)
    private val seeds = 1..Integer.getInteger("aisledShops", 1)
    private val each = Integer.getInteger("aisledQueries", 150)

    @Test fun `a customer who asks for something is sent to the right aisle`() {
        for (times in rounds) for (seed in seeds) {
            val shop = AisledShop(seed).map(times)
            val search = ProductSearch(everSeen(shop.rounds))
            val map = StoreMapper.build(shop.rounds.flatMap { it.rounds() }, shop.now)
            for ((kind, asked) in queries(shop, each)) {
                val score = score(shop, search, map, asked)
                println("SEARCH shop $seed after $times rounds, $kind: $score")
                if (System.getProperty("aisledShow") != null) continue
                assertTrue("$times rounds, $kind: $score", score.first >= 0.85)
                assertTrue("$times rounds, $kind: $score", score.inThree >= 0.88)
                assertTrue("$times rounds, $kind: $score", score.sureButWrong <= 0.01)
            }
            val guessed = guesses(shop, search, map, each)
            println("SEARCH shop $seed after $times rounds, never seen: right %.1f, wrong %.1f, none %.1f, found instead %.1f %%".format(100 * guessed.right, 100 * guessed.wrong, 100 * guessed.none, 100 * guessed.foundInstead))
            assertTrue("${guessed.right}", guessed.right >= 0.9)
        }
    }

    @Test fun `the made-up shop is a whole shop`() {
        assertEquals(12, AisledShelves.AISLES.size)
        val names = AisledShelves.SORTS.flatMap { it.names }
        assertTrue("${names.size}", names.toSet().size >= 5_000)
        assertEquals("no two products share a key", names.toSet().size, names.map(::itemKey).toSet().size)
        val shop = AisledShop(1).map(1)
        assertEquals(1_500, shop.goods.size)
        assertTrue("${shop.seen.size}", shop.seen.size in 1_050..1_450)
    }

    @Test fun `nothing that can be typed or pasted upsets it, holds it up or gets a sure answer it should not`() {
        val shop = AisledShop(1, size = 5_000).map(1)
        val search = ProductSearch(everSeen(shop.rounds))
        val map = StoreMapper.build(shop.rounds, shop.now)
        val clock = ManagementFactory.getThreadMXBean()
        val means = listOf("", " ", "\n", " ".repeat(200), "£2", "£", "2", "250g", "2 l", "\uD83C\uDF55", "\uD83C\uDF55\uD83C\uDF55", "\uD83C", "'", "...", "x".repeat(200), "\u202Exyzzy", "%_*", "(")
        for (query in means + means.map { it + it } + "a" + "’s") {
            val answers = search.find(query, map, shop.now)
            assertEquals("“$query” ${answers.found.map { it.name }}", emptyList<Found>(), answers.found.filterNot { it.isOnlyClose })
        }
        val long = listOf("milk".repeat(50), "milk ".repeat(40), "a b c d e f g h i j k l m n o p", ('a'..'z').joinToString("").repeat(8), "tomato ketchup and also ".repeat(9))
        repeat(3) { long.forEach { search.find(it, map, shop.now) } }
        val slowest = long.maxOf { query ->
            val from = clock.currentThreadCpuTime
            search.find(query, map, shop.now)
            (clock.currentThreadCpuTime - from) / 1e6
        }
        println("SEARCH 200 letters with ${shop.goods.size} products: slowest %.1f ms".format(slowest))
        assertTrue("$slowest ms", slowest < 60)
        val plain = search.find("tomato ketchup", map, shop.now).found.map { it.name }
        for (query in listOf("  Tomato   KETCHUP ", "tomato ketchup \uD83C\uDF45", "tomato ketchup?")) assertEquals(query, plain.toSet(), search.find(query, map, shop.now).found.map { it.name }.toSet())
    }

    @Test fun `an answer comes with the letter that was typed`() {
        val shop = AisledShop(1, size = 5_000).map(1)
        val search = ProductSearch(everSeen(shop.rounds))
        val map = StoreMapper.build(shop.rounds, shop.now)
        val clock = ManagementFactory.getThreadMXBean()
        val typed = listOf("tomato ketchup", "loo roll", "village milk", "chocolate", "washing up liquid", "xylophone", "chedar cheese", "icing suger")
            .flatMap { query -> (2..query.length).map(query::take) }
        repeat(3) { typed.forEach { search.find(it, map, shop.now) } }
        val millis = typed.map { query ->
            val from = clock.currentThreadCpuTime
            search.find(query, map, shop.now)
            (clock.currentThreadCpuTime - from) / 1e6
        }.sorted()
        println("SEARCH one letter with ${shop.goods.size} products: median %.1f ms, slowest %.1f ms".format(millis[millis.size / 2], millis.last()))
        assertTrue("${millis.last()} ms", millis.last() < 50)
    }
}
