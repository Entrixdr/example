package app.aisle.core.shelf

import app.aisle.core.MultiBuy
import app.aisle.core.SizeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Labels as British shops print them, in many prices. What a tag shows as certain has to be what the label says. */
class MadeUpLabelsTest {
    private class Label(val sheet: Sheet, val price: Long, val offer: MultiBuy? = null, val card: Long? = null, val soldPer: SizeUnit? = null)

    private fun money(cents: Long) = if (cents < 100) "${cents}p" else "£%d.%02d".format(cents / 100, cents % 100)

    private fun sheet(name: String, price: Long, vararg below: String) = Sheet().text(name, 100, 100, 20).text(money(price), 100, 130, 50)
        .apply { below.forEachIndexed { i, line -> text(line, 100, 188 + 30 * i, 20) } }

    private val kinds: Map<String, (Long) -> Label> = mapOf(
        "single" to { p -> Label(sheet("Digestive Biscuits 400g", p), p) },
        "was" to { p -> Label(sheet("Digestive Biscuits 400g", p, "Was ${money(p + 60)}"), p) },
        "card below" to { p -> Label(sheet("Digestive Biscuits 400g", p, "${money(p * 3 / 4)} Clubcard Price"), p, card = p * 3 / 4) },
        "card only" to { p -> Label(sheet("Digestive Biscuits 400g", p, "Clubcard Price"), p, card = p) },
        "3 for 2" to { p -> Label(sheet("Digestive Biscuits 400g", p, "3 for 2"), p, MultiBuy(3, 2 * p)) },
        "any 3 for 2" to { p -> Label(sheet("Digestive Biscuits 400g", p, "Any 3 for 2"), p, MultiBuy(3, 2 * p)) },
        "2 for pounds" to { p -> (p * 2 / 100 * 100).let { Label(sheet("Digestive Biscuits 400g", p, "2 for £${it / 100}"), p, MultiBuy(2, it)) } },
        "3 for pounds" to { p -> (p * 5 / 200 * 100).let { Label(sheet("Digestive Biscuits 400g", p, "Any 3 for £${it / 100}"), p, MultiBuy(3, it)) } },
        "one free" to { p -> Label(sheet("Digestive Biscuits 400g", p, "Buy one get one free"), p, MultiBuy(2, p)) },
        "per item" to { p -> Label(sheet("Cucumber", p, "${money(p)} per ITEM"), p) },
        "each" to { p -> Label(sheet("Pineapple", p, "${money(p)}/each"), p) },
        "per kilo" to { p -> Label(sheet("Rooster Potatoes", p, "${money(p)} per kg"), p, soldPer = SizeUnit.KG) },
        "in one" to { p -> Label(sheet("Persil 3 in 1 Capsules 15 Washes", p), p) },
        "multipack" to { p -> Label(sheet("Ready Salted Crisps 6 x 25g", p), p) },
        "per metre" to { p -> Label(sheet("Kitchen Foil 10m", p, "${money(p / 10)} per metre"), p) },
    )

    @Test fun `a label never gives a wrong price or offer as certain`() {
        val random = Random(7)
        for ((kind, make) in kinds) {
            var certain = 0
            repeat(40) {
                val price = random.nextLong(100, 900)
                val label = make(price)
                val tags = label.sheet.read()
                val told = "$kind at $price: $tags"
                assertEquals(told, 1, tags.size)
                val tag = tags.single()
                assertEquals(told, label.price, tag.priceCents)
                assertEquals(told, label.card, tag.memberPriceCents)
                assertEquals(told, label.soldPer, tag.soldPer)
                assertTrue(told, tag.multiBuy == label.offer || tag.multiBuy == null && label.offer != null)
                assertTrue(told, tag.size == null || tag.size!!.baseAmount in setOf(400.0, 15.0, 150.0))
                if (tag.quality == ReadQuality.GOOD) certain++
            }
            if (kind == "card only") assertEquals("nobody without the card pays it", 0, certain) else assertTrue("$kind: only $certain of 40 are certain", certain >= 36)
        }
    }
}
