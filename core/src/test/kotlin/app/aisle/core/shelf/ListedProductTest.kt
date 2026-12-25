package app.aisle.core.shelf

import app.aisle.core.MultiBuy
import app.aisle.core.OcrBox
import app.aisle.core.PackSize
import app.aisle.core.SizeUnit
import app.aisle.core.SizeUnit.COUNT
import app.aisle.core.SizeUnit.G
import app.aisle.core.SizeUnit.ML
import app.aisle.core.UnitPrice
import app.aisle.core.diet.ProductFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ListedProductTest {
    private val jam = ListedProduct("Hartley's Raspberry Jam", PackSize(340.0, G))

    private fun tag(
        name: String = "", cents: Long = 170, size: PackSize? = null, printed: UnitPrice? = null, quality: ReadQuality = ReadQuality.GOOD,
        member: Long? = null, offer: MultiBuy? = null, isBare: Boolean = false,
    ) = ShelfTag(name, cents, size, printed, offer, OcrBox(0, 0, 200, 80), quality, member, isBare)

    private fun facts(name: String, brand: String? = null, quantity: String? = null) = ProductFacts("5000168198491", name, brand, quantity)

    // The product list

    @Test fun `the brand is put in front unless the name has it`() {
        fun name(name: String, brand: String?) = listedProduct(facts(name, brand))?.name
        assertEquals("McVitie's Digestive Biscuits", name("Digestive Biscuits", "McVitie's"))
        assertEquals("Hartleys Strawberry Jelly Pot", name("Hartleys Strawberry Jelly Pot", "Hartley's"))
        assertEquals("Nutella", name("Nutella", "Ferrero, Nutella"))
        assertEquals("Coca-Cola", name("Cola", "Coca-Cola"))
        assertEquals("Mars Marshmallows", name("Marshmallows", "Mars"))
        assertEquals("Fig rolls", name(" Fig rolls ", null))
        assertEquals("Bolands", name("", "Bolands"))
        assertNull(name(" ", " "))
    }

    @Test fun `the size comes from the quantity, or else from the name`() {
        fun size(quantity: String?, name: String = "Thing") = listedProduct(facts(name, null, quantity))?.size
        assertEquals(PackSize(400.0, G), size("400 g e"))
        assertEquals(PackSize(330.0, ML, 6), size("6 x 330 ml"))
        assertEquals(PackSize(230.0, G), size("Serves 3; 230g"))
        assertEquals(PackSize(28.0, G), size(null, "Tayto Chipsticks 28G"))
        assertNull(size("4009"))
        assertNull(size(null))
        assertEquals("Tayto Chipsticks", listedProduct(facts("Tayto Chipsticks 28G"))?.name)
    }

    @Test fun `sizes as people type them`() {
        fun size(quantity: String?, name: String = "Thing") = listedProduct(facts(name, null, quantity))?.size
        assertEquals("the weight in the tin, not of what is left without the water", PackSize(310.0, G), size("310g drained weight 165g"))
        assertEquals(PackSize(400.0, G), size("Net weight 400g Drained weight 270g"))
        assertEquals(PackSize(75.0, G, 4), size("4*75g"))
        assertEquals(PackSize(330.0, ML, 6), size("330 ml x 6"))
        assertEquals("the total comes first", PackSize(260.0, G), size("260 g (4 * 75 g)"))
        for (absurd in listOf("0 g", "0.02ml", "400 kg", "33000 ml", "g", "?")) assertNull(absurd, size(absurd))
    }

    @Test fun `what somebody typed to be rid of the question is no name`() {
        for (junk in listOf("f", "ft", "hhj", "yyyy", "55")) assertNull(junk, listedProduct(facts(junk, null, "400 g")))
        assertEquals(listOf("Ham", "M&M's", "Oxo"), listOf(facts("Ham"), facts("M&M's"), facts("Oxo", "Oxo")).map { listedProduct(it)?.name })
    }

    // Another product

    @Test fun `no product takes the name of another that was read in full`() {
        val renamed = mutableListOf<String>()
        for (read in Catalogue.products) for (listed in Catalogue.products) if (read != listed) {
            val named = tag(read.name.uppercase()).with(listed)
            if (named.name == listed.name || named.size != null) renamed += "${read.name} -> ${listed.name}"
        }
        assertEquals(emptyList<String>(), renamed)
    }

    @Test fun `abbreviated, cut off and in another language`() {
        fun name(read: String, listed: String) = tag(read).with(ListedProduct(listed, null)).name
        assertEquals("Kellogg's Corn Flakes", name("KELLOGGS CORN FL", "Kellogg's Corn Flakes"))
        assertEquals("Lurpak Slightly Salted Butter", name("LURPAK SL SALTED", "Lurpak Slightly Salted Butter"))
        assertEquals("a listed name in another language does not replace a clear one", "CHICKPEAS IN WATER", name("CHICKPEAS IN WATER", "Pois chiches"))
        assertEquals("SAINSBURYS TOMATO KETCHUP", name("SAINSBURYS TOMATO KETCHUP", "Heinz Tomato Ketchup"))
        assertEquals("TESCO BAKED BEANS", name("TESCO BAKED BEANS", "Branston Baked Beans"))
    }

    // What the tag had not

    @Test fun `a label is not of a product that it contradicts`() {
        val custard = ListedProduct("Avonmore Fresh Custard", null)
        for (name in listOf("", "Custard", "Avonmore Fresh Custard Pot", "Cstrd")) assertTrue(name, tag(name).isOf(custard))
        for (name in listOf("Strawberry Yogurt", "Tesco Baked Beans")) assertFalse(name, tag(name).isOf(custard))
    }

    @Test fun `a missing name and size are filled in`() {
        val named = tag().with(jam)
        assertEquals(jam.name to jam.size, named.name to named.size)
        assertEquals(170L to ReadQuality.GOOD, named.priceCents to named.quality)
        val row = ShelfComparer.rank(listOf(named), false).ranked.single()
        assertEquals(50.0, row.unitPrice!!.cents, 1e-9)
    }

    @Test fun `a garbled name or a fragment gives way to the listed one`() {
        val fragments = listOf("HARTLEYS", "RASPBERRY JAM", "HARTLEYS RASP JAM")
        val garbled = listOf("Hart1eys Raspberrv Jam", "HRTLYS RSPBRRY", "HARTLEYS RASFBENNY JAM", "XK ZZR 4T")
        for (read in fragments + garbled + "Hartley's Raspberry Jam") {
            assertEquals(read, jam.name to jam.size, tag(read).with(jam).let { it.name to it.size })
        }
    }

    @Test fun `a clear name that says more stays, and the size is still filled in`() {
        for (read in listOf("HARTLEYS SEEDLESS RASPBERRY JAM", "Hartley's Best Raspberry Jam", "HARTLEYS ORGANIC RASPBERRY JAM")) {
            assertEquals(read, read to jam.size, tag(read).with(jam).let { it.name to it.size })
        }
        val crisps = ListedProduct("Cheese & onion crisps", PackSize(150.0, G))
        val biscuits = ListedProduct("McVitie's Digestive Biscuits", PackSize(400.0, G))
        assertEquals("MCVITIES DIGESTIVES ORIGINAL" to biscuits.size, tag("MCVITIES DIGESTIVES ORIGINAL").with(biscuits).let { it.name to it.size })
        assertEquals("TAYTO CHEESE ONION" to crisps.size, tag("TAYTO CHEESE ONION").with(crisps).let { it.name to it.size })
    }

    @Test fun `a clear name of another product leaves the tag as it was`() {
        fun assertLeft(read: String, listed: String) {
            val tag = tag(read, quality = ReadQuality.DOUBTFUL, isBare = true)
            assertEquals("$read and $listed", tag, tag.with(ListedProduct(listed, PackSize(500.0, G))))
        }
        assertLeft("MADEIRA CAKE", "Hartley's Raspberry Jam")
        assertLeft("HARTLEYS STRAWBERRY JAM", "Hartley's Raspberry Jam")
        assertLeft("DALE FARM WHOLE MILK", "Dale Farm Semi Skimmed Milk")
        assertLeft("TAYTO SALT VINEGAR", "Tayto Cheese & Onion Crisps")
        assertLeft("ROBINSONS ORANGE SQUASH", "Robinsons Apple & Blackcurrant Squash")
        assertLeft("HEINZ TOMATO SOUP", "Heinz Tomato Ketchup")
        assertLeft("MULLER LIGHT VANILLA", "Muller Light Strawberry")
        assertLeft("ALPRO OAT UNSWEETENED", "Alpro Soya Unsweetened")
        assertLeft("BARLOW BEER MACHINE", "Kichererbsen")
        assertLeft("LURPAK BUTTER UNSALTED", "Lurpak Butter Salted")
        assertLeft("BLANCHED ALMOND", "Smoked Salmon")
    }

    // What never changes

    @Test fun `prices, card prices and offers never change`() {
        val rich = tag("HARTLEYS", 170, member = 150, offer = MultiBuy(2, 300), printed = UnitPrice(50.0, G, 100.0))
        val named = rich.with(jam)
        assertEquals(rich.copy(name = jam.name, size = jam.size, readAs = "HARTLEYS"), named)
    }

    @Test fun `the size on the tag wins, and one that disagrees is doubtful`() {
        val same = tag(size = PackSize(0.34, SizeUnit.KG)).with(jam)
        assertEquals(PackSize(0.34, SizeUnit.KG) to ReadQuality.GOOD, same.size to same.quality)
        val other = tag(size = PackSize(454.0, G)).with(jam)
        assertEquals(PackSize(454.0, G) to ReadQuality.DOUBTFUL, other.size to other.quality)
        assertEquals("a pound jar is 454 g on one and 450 g on the other", ReadQuality.GOOD, tag(size = PackSize(454.0, G)).with(jam.copy(size = PackSize(450.0, G))).quality)
    }

    @Test fun `a number of packs is compared with a number of packs`() {
        val crisps = ListedProduct("Tayto Cheese & Onion", PackSize(25.0, G, packs = 6))
        assertEquals(ReadQuality.GOOD, tag(size = PackSize(6.0, COUNT)).with(crisps).quality)
        assertEquals(ReadQuality.DOUBTFUL, tag(size = PackSize(12.0, COUNT)).with(crisps).quality)
        assertEquals("150 g does not say how many", ReadQuality.GOOD, tag(size = PackSize(6.0, COUNT)).with(crisps.copy(size = PackSize(150.0, G))).quality)
    }

    @Test fun `a printed unit price that contradicts the listed size makes the tag doubtful`() {
        val fits = tag(printed = UnitPrice(50.0, G, 100.0)).with(jam)
        assertEquals(jam.size to ReadQuality.GOOD, fits.size to fits.quality)
        val contradicts = tag(printed = UnitPrice(37.0, G, 100.0)).with(jam)
        assertEquals(jam.size to ReadQuality.DOUBTFUL, contradicts.size to contradicts.quality)
        assertEquals("the unit price is for the card price", ReadQuality.GOOD, tag(member = 126, printed = UnitPrice(37.0, G, 100.0)).with(jam).quality)
    }

    @Test fun `a listed size that cannot be compared with the printed unit price is left out`() {
        val eggs = ListedProduct("Free range eggs", PackSize(6.0, COUNT))
        assertNull(tag(printed = UnitPrice(50.0, G, 100.0)).with(eggs).size)
    }

    // Doubt

    @Test fun `a tag that is doubtful because of its price stays doubtful`() {
        assertEquals(ReadQuality.DOUBTFUL, tag(quality = ReadQuality.DOUBTFUL).with(jam).quality)
    }

    @Test fun `a clear price that only lacked a name is certain once it has one`() {
        val named = tag(quality = ReadQuality.DOUBTFUL, isBare = true).with(jam)
        assertEquals(ReadQuality.GOOD to false, named.quality to named.isBare)
        assertEquals(ReadQuality.DOUBTFUL, tag(quality = ReadQuality.DOUBTFUL, isBare = true, size = PackSize(454.0, G)).with(jam).quality)
    }

    @Test fun `the parser tells a bare price from an unclear one`() {
        fun read(price: String) = Sheet().text(price, 300, 300, 60).read().single()
        assertTrue(read("£2.50").isBare)
        assertEquals(ReadQuality.DOUBTFUL, read("£2.50").quality)
        val withName = Sheet().text("Fresh Custard", 300, 270, 20).text("£2.50", 300, 300, 60).read().single()
        assertEquals(ReadQuality.GOOD to false, withName.quality to withName.isBare)
        for (unclear in listOf("£250", "£2")) {
            val seen = Sheet().text("Fresh Custard", 300, 270, 20).text(unclear, 300, 300, 60).read()
            assertTrue("$unclear $seen", seen.none { it.isBare })
        }
        assertTrue("cut off at the edge", Sheet().text("£2.50", 10, 300, 60).read().none { it.isBare })
    }

    // Weighed at the till

    @Test fun `a listed kilo makes it a pack, unless the label calls it loose`() {
        fun perKilo(name: String) = tag(name, cents = 69, printed = UnitPrice(69.0, SizeUnit.KG)).copy(soldPer = SizeUnit.KG)
        val carrots = ListedProduct("Carrots", PackSize(1.0, SizeUnit.KG))
        assertNull(perKilo("CARROTS").with(carrots).soldPer)
        assertEquals(PackSize(1.0, SizeUnit.KG), perKilo("CARROTS").with(carrots).size)
        assertEquals(SizeUnit.KG, perKilo("CARROTS LOOSE").with(carrots).soldPer)
        assertEquals(SizeUnit.KG, perKilo("CARROTS").with(ListedProduct("Carrots", null)).soldPer)
    }

    @Test fun `a price per kilo is not divided by the weight of a listed bag`() {
        val loose = tag("ROOSTER POTATOES", cents = 110, printed = UnitPrice(110.0, SizeUnit.KG)).copy(soldPer = SizeUnit.KG)
        val named = loose.with(ListedProduct("Rooster Potatoes", PackSize(2.5, SizeUnit.KG)))
        assertEquals(SizeUnit.KG, named.soldPer)
        assertEquals(11.0, ShelfComparer.rank(listOf(named), false).ranked.single().unitPrice!!.cents, 1e-9)
        val largePrint = loose.copy(size = PackSize(1.0, SizeUnit.KG)).with(ListedProduct("Rooster Potatoes", PackSize(2.5, SizeUnit.KG)))
        assertEquals(SizeUnit.KG, largePrint.soldPer)
    }

    @Test fun `three for two stays with a tag named by its barcode`() {
        val named = tag("", cents = 200, offer = MultiBuy(3, 400)).copy(paidFor = 2).with(jam)
        assertEquals(MultiBuy(3, 400) to 2, named.multiBuy to named.paidFor)
    }
}
