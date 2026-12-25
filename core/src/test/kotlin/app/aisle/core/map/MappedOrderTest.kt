package app.aisle.core.map

import app.aisle.core.itemKey
import app.aisle.core.trip.Category
import app.aisle.core.trip.FinishedTrip
import app.aisle.core.trip.Tick
import app.aisle.core.trip.WalkingOrder
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

class MappedOrderTest {
    private fun section(vararg names: String, category: Category? = null, certainty: Certainty = Certainty.SETTLED, isStale: Boolean = false) =
        MapSection(names[0], names[0], category, names.map { MapProduct(itemKey(it), it, null, null, NOW, 3) }, certainty, isStale, NOW)

    private fun map(vararg sections: MapSection) = StoreMap(sections.toList(), null, 3)

    /** One section for each letter, in that order. */
    private fun mapOf(letters: String) = map(*letters.map { section("item $it") }.toTypedArray())

    private fun walk(vararg keys: String) = listOf(FinishedTrip(NOW - DAY, keys.mapIndexed { i, key -> Tick(key, NOW - 2 * DAY + i * MINUTE) }))

    private fun letters(letters: String) = letters.map { "item $it" }

    private fun order(items: List<String>, history: List<FinishedTrip>, map: StoreMap?) = MappedOrder.order(items, history, map, NOW)

    /** The letters of [list] in order, after a trip that ticked [walked]. */
    private fun order(list: String, walked: String, map: StoreMap?): String =
        order(letters(list), walk(*letters(walked).toTypedArray()), map).joinToString("") { it.last().toString() }

    @Test fun `without a map, or with one that knows nothing on the list, the order is the learned one`() {
        val history = walk("bananas", "bread", "milk", "ice cream")
        val list = listOf("gadget", "ice cream", "cheddar", "milk", "widget", "bananas", "apples", "milk")
        val learned = WalkingOrder.order(list, history, NOW)
        for (map in listOf(null, StoreMap(emptyList(), null, 0), mapOf("pqr"))) {
            assertEquals(learned, order(list, history, map))
            assertEquals(list, order(list, emptyList(), map))
        }
    }

    @Test fun `something never bought goes next to what stands in the same section`() {
        val map = map(section("item a"), section("item b", "item x"), section("item c"))
        assertEquals("abxc", order("xcba", "abc", map))
    }

    @Test fun `it stays next to its section when one other thing was learned on the wrong side of that`() {
        assertEquals("bxac", order("xcab", "bac", map(section("item a"), section("item b", "item x"), section("item c"))))
    }

    @Test fun `something never bought goes between what comes before and after it on the map`() {
        assertEquals("abxcd", order("xdcba", "abcd", mapOf("abxcd")))
        assertEquals("xab", order("abx", "ab", mapOf("xab")))
        assertEquals("abx", order("xab", "ab", mapOf("abx")))
    }

    @Test fun `several new things follow the map among themselves`() {
        val map = map(section("item a"), section("item x"), section("item y", "item v"), section("item b"), section("item z"))
        assertEquals("axyvbz", order("zyvxba", "ab", map))
    }

    @Test fun `what is not on the list still says where something goes`() {
        assertEquals("xz", order("zx", "abcz", mapOf("axbcz")))
        val milkFirst = walk("milk", "item b", "item c")
        val map = map(section("milk"), section("item b"), section("item x"), section("item c"))
        assertEquals("new cheddar goes by its category", listOf("cheddar", "item x"), order(listOf("item x", "cheddar"), milkFirst, map))
    }

    @Test fun `the map never changes the order of what was learned`() {
        assertEquals("abcd", order("dcba", "abcd", mapOf("dcba")))
        assertEquals("dabcx", order("xabcd", "dabc", mapOf("abcxd")))
        repeat(60) { seed ->
            val random = Random(seed)
            val all = ('a'..'t').shuffled(random).joinToString("")
            val walked = all.toList().shuffled(random).take(10).joinToString("")
            val list = all.toList().shuffled(random).take(14).joinToString("")
            val result = order(list, walked, mapOf(all))
            assertEquals("seed $seed", list.toList().sorted(), result.toList().sorted())
            assertEquals("seed $seed", walked.filter { it in list }, result.filter { it in walked })
        }
    }

    @Test fun `where the map and the learned order disagree, the place that contradicts the fewest pairs wins`() {
        assertEquals("one thing out of place does not drag it along", "dabcx", order("abcdx", "dabc", mapOf("abcxd")))
        assertEquals("cabxd", order("abcdx", "cabd", mapOf("abcxd")))
    }

    @Test fun `sections nearby count more than far ones`() {
        assertEquals("nbx", order("xbn", "nb", mapOf("abxcdefghn")))
        assertEquals("xcn", order("ncx", "cn", mapOf("nabdefghxc")))
    }

    @Test fun `sections that are only a sketch or stale count less than settled ones`() {
        for (weak in listOf(section("item w", certainty = Certainty.SKETCH), section("item w", isStale = true))) {
            assertEquals("wsx", order("xsw", "ws", map(section("item s"), section("item x"), weak)))
            assertEquals("xsw", order("xsw", "sw", map(weak, section("item x"), section("item s"))))
        }
    }

    @Test fun `a likely section only helps when the category rule has nothing`() {
        val map = map(section("Carrots 1kg", category = Category.PRODUCE), section("item b"), section("item c"))
        assertEquals(listOf("broccoli", "item b", "item c"), order(listOf("item c", "broccoli", "item b"), walk("item b", "item c"), map))
        val withOnions = walk("item b", "item c", "onions")
        assertEquals(listOf("item b", "onions", "broccoli"), order(listOf("broccoli", "onions", "item b"), withOnions, map))
    }

    @Test fun `when nothing was learned, what the map has seen comes in its order and the rest as it was added`() {
        val map = map(section("item a"), section("item b"), section("Carrots 1kg", category = Category.PRODUCE))
        val list = listOf("widget", "broccoli", "item b", "gadget", "item a")
        assertEquals(listOf("item a", "item b", "widget", "broccoli", "gadget"), order(list, emptyList(), map))
    }

    @Test fun `when nothing that was learned is on the map, new things follow it in the order of the map`() {
        assertEquals("abxyg", order("ygxba", "ab", mapOf("xy")))
    }

    @Test fun `the same thing on the list twice stays twice`() {
        assertEquals("aaxxb", order("xbaxa", "ab", mapOf("axb")))
    }

    @Test fun `a shelf that was scanned once is enough to place something`() {
        val map = build(trip(1) {
            shelf(*FRUIT); tick("bananas"); shelf(*BREAD, "Kelloggs Krave 410g"); tick("bread"); shelf(*MILK); tick("milk"); shelf(*CRISPS); tick("crisps")
        })
        val list = listOf("crisps", "krave", "milk", "bread", "bananas")
        val history = walk("bananas", "bread", "milk", "crisps")
        assertEquals("krave", WalkingOrder.order(list, history, NOW).last())
        assertEquals(listOf("bananas", "bread", "krave", "milk", "crisps"), order(list, history, map))
    }

    @Test fun `what stands on an offer stand and on its shelf goes where it was seen more often`() {
        fun trips(onStand: Int, onShelf: Int) = List(maxOf(onStand, onShelf)) { t ->
            trip(9 - t) {
                if (t < onStand) shelf("Kelloggs Krave 410g", "Diet Pepsi", "Walkers Prawn Crisps", "Turkey Fillet Steak")
                shelf(*FRUIT); tick("bananas"); shelf(*BREAD); tick("bread")
                shelf(*listOfNotNull("Kelloggs Krave 410g".takeIf { t < onShelf }, "Weetabix 24 Pack", "Shreddies 460g", "Porridge Oats 1kg").toTypedArray())
                shelf(*MILK); tick("milk")
            }
        }
        val history = walk("bananas", "bread", "milk")
        val list = listOf("krave", "milk", "bread", "bananas")
        assertEquals(listOf("krave", "bananas", "bread", "milk"), order(list, history, build(*trips(onStand = 1, onShelf = 0).toTypedArray())))
        assertEquals(listOf("bananas", "bread", "krave", "milk"), order(list, history, build(*trips(onStand = 1, onShelf = 2).toTypedArray())))
    }
}
