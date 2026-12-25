package app.aisle.core.receipt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** One test per cause of a missed or wrong match on receipts the matcher had not been built from. */
class ReceiptMatchHardeningTest {

    /** "cart name -> receipt name", with "?" when uncertain. Every price is as expected unless [cart] says otherwise. */
    private fun pairs(cart: List<Pair<String, Long?>>, vararg lines: Pair<String, Long>): Map<String, String> {
        val entries = cart.mapIndexed { i, (name, cents) -> CartEntry(i + 1L, name, 1, cents) }
        val report = ReceiptMatcher.match(entries, receipt(*lines))
        return report.matches.associate { it.entry.name to it.line.name + if (it.certain) "" else "?" }
    }

    private fun receipt(vararg lines: Pair<String, Long>, total: Boolean = true) =
        Receipt(lines.map { line(it.first, it.second) }, null, null, if (total) lines.sumOf { it.second } else null)

    @Test
    fun `a shop's own-brand mark on many lines says nothing about any of them`() {
        assertEquals(
            mapOf("carrots" to "CP CARROTS", "onions" to "CP ONIONS", "sesame oil" to "CP TSTD SESAME OIL"),
            pairs(
                listOf("carrots" to 60, "onions" to 110, "sesame oil" to 320),
                "CP CARROTS" to 60, "CP ONIONS" to 110, "CP TSTD SESAME OIL" to 320, "CP MACKEREL FILL" to 165,
            ),
        )
        assertEquals(
            mapOf("butter" to "SAINSBURYS BUTTER 250G", "courgettes" to "TESCO COURGETTES 3PK"),
            pairs(listOf("butter" to 199, "courgettes" to 155), "SAINSBURYS BUTTER 250G" to 199, "TESCO COURGETTES 3PK" to 155),
        )
    }

    @Test
    fun `a food at the start of many lines is not a brand`() {
        assertEquals(
            mapOf("ham" to "HAM SLICES?"),
            pairs(listOf("ham" to 200), "HAM SLICES" to 200, "HAM HOCK" to 450, "HAM QUICHE" to 310),
        )
    }

    @Test
    fun `sizes are not part of the name but two different ones make it uncertain`() {
        assertEquals(mapOf("passata" to "PASSATA 500G"), pairs(listOf("passata" to 49), "PASSATA 500G" to 49))
        assertEquals(mapOf("carrots 1kg" to "CARROT 1KG"), pairs(listOf("carrots 1kg" to 60), "CARROT 1KG" to 60))
        assertEquals(mapOf("passata 1kg" to "PASSATA 500G?"), pairs(listOf("passata 1kg" to 89), "PASSATA 500G" to 49))
        assertEquals(mapOf("milk 2 pints" to "MILK 1.136L"), pairs(listOf("milk 2 pints" to 130), "MILK 1.136L" to 130))
    }

    @Test
    fun `British and American words for one thing are the same word`() {
        assertEquals(
            mapOf(
                "toilet roll" to "ANDREX TOILET TISSUE?", "aubergine" to "EGGPLANT EACH", "washing-up liquid" to "FAIRY W/UP LIQ LEMON?",
                "coriander" to "CILANTRO", "coke" to "COCA COLA 2L", "kitchen roll" to "PAPER TOWELS",
            ),
            pairs(
                listOf("toilet roll" to 500, "aubergine" to 90, "washing-up liquid" to 150, "coriander" to 60, "coke" to 200, "kitchen roll" to 300),
                "ANDREX TOILET TISSUE" to 500, "EGGPLANT EACH" to 90, "FAIRY W/UP LIQ LEMON" to 150, "CILANTRO" to 60, "COCA COLA 2L" to 200,
                "PAPER TOWELS" to 300,
            ),
        )
    }

    @Test
    fun `a cheddar is a cheese without saying so`() {
        assertEquals(
            mapOf("cheddar cheese" to "MATURE CHEDDAR?", "macadamia nuts" to "MACADAMIAS", "kiwi fruit" to "KIWIS"),
            pairs(
                listOf("cheddar cheese" to 349, "macadamia nuts" to 799, "kiwi fruit" to 139),
                "MATURE CHEDDAR" to 349, "MACADAMIAS" to 799, "KIWIS" to 139,
            ),
        )
    }

    @Test
    fun `one kind of milk is not another`() {
        assertEquals(emptyMap<String, String>(), pairs(listOf("semi skimmed milk" to 145), "British Whole Milk 4 pints" to 155))
        assertEquals(
            mapOf("semi skimmed milk" to "S/SKIM MLK 0.568L", "whole milk" to "WHOLE MILK 2L"),
            pairs(listOf("semi skimmed milk" to 85, "whole milk" to 155), "WHOLE MILK 2L" to 155, "S/SKIM MLK 0.568L" to 85),
        )
        assertEquals(emptyMap<String, String>(), pairs(listOf("red onions" to 100), "BROWN ONIONS" to 95))
        assertEquals(emptyMap<String, String>(), pairs(listOf("chicken skewers" to 300), "BEEF SKEWERS" to 350))
    }

    @Test
    fun `chocolate biscuits are not chocolate, and one brand is not another`() {
        assertEquals(mapOf("milk chocolate" to "MILK CHOC DIGS?"), pairs(listOf("milk chocolate" to 85), "MILK CHOC DIGS" to 85))
        assertEquals(mapOf("Lindor milk chocolate" to "Milk Chocolate?"), pairs(listOf("Lindor milk chocolate" to 150), "Milk Chocolate" to 150))
    }

    @Test
    fun `half a name counts when the price is exactly the one expected`() {
        assertEquals(mapOf("greek yoghurt" to "FAGE YOGHURT?"), pairs(listOf("greek yoghurt" to 325), "FAGE YOGHURT" to 325))
        assertEquals(mapOf("harissa" to "ROSE HARISSA PASTE?"), pairs(listOf("harissa" to 225), "ROSE HARISSA PASTE" to 225))
        assertEquals(emptyMap<String, String>(), pairs(listOf("harissa" to 225), "HARIBO MIX" to 225))
        assertEquals(emptyMap<String, String>(), pairs(listOf("cream" to 110), "PISTACHO CRM DG" to 185))
    }

    @Test
    fun `chick peas are not chicken`() {
        assertEquals(emptyMap<String, String>(), pairs(listOf("chicken" to 110), "ORGANIC CHICK PEAS" to 110))
    }

    @Test
    fun `two lines at two prices are never summed into an accusation`() {
        val report = ReceiptMatcher.match(
            listOf(CartEntry(1, "avocado oil chips", 2, 279)), receipt("Avocado Oil Chips" to 299, "Avocado Oil Chips" to 598),
        )
        assertTrue("$report", report.differences.none { it.certain })
    }

    @Test
    fun `nobody is accused from a receipt that cannot be checked against its own total`() {
        val cart = listOf(CartEntry(1, "butter", 1, 199), CartEntry(2, "carrots", 1, 60))
        val lines = arrayOf("BUTTER" to 249L, "CARROTS" to 60L)
        assertTrue(ReceiptMatcher.match(cart, receipt(*lines)).differences.single().certain)
        val unchecked = ReceiptMatcher.match(cart, receipt(*lines, total = false))
        assertEquals(50L, unchecked.differences.single().differenceCents)
        assertFalse(unchecked.differences.single().certain)
        assertTrue(unchecked.matches.all { it.certain })
    }
}
