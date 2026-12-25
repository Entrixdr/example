package app.aisle.core.map

import app.aisle.core.itemKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocateTest {
    private val chocolate = arrayOf("Galaxy Milk Chocolate", "Lindt Dark Chocolate", "Cadbury Dairy Milk Chocolate Bar", "Milk chocolate")
    private val map = build(
        trip(1) {
            shelf(*FRUIT)
            shelf(*BREAD)
            shelf(*MILK, "Avonmore Custard", "Dromona Butter")
            shelf(*CRISPS)
            shelf(*chocolate, "Kelloggs Krave 410g")
            shelf("Custard Creams", "McVities Digestives", "Peanut Butter Cookies")
            tick("bleach")
        },
    )

    private fun find(name: String) = StoreMapper.locate(itemKey(name), map)
    private fun at(name: String) = map.sectionOf(name).id
    private fun seen(name: String) = Whereabouts.Seen(at(name))

    @Test fun `an item on the map is found, also under a misread name or another case`() {
        assertEquals(seen(MILK[0]), find(MILK[0]))
        assertEquals(seen("Avonmore Custard"), find("Avonmre Custard"))
        assertEquals(seen("Kelloggs Krave 410g"), find("KELLOGGS KRAVE"))
        assertEquals(seen("bleach"), find("Bleach"))
    }

    @Test fun `a plain name on the list finds the product it stands for`() {
        assertEquals(seen("Avonmore Custard"), find("custard"))
        assertEquals(seen(MILK[0]), find("milk"))
        assertEquals(seen(MILK[0]), find("semi skimmed milk"))
        assertEquals(seen(MILK[0]), find("milk 1L"))
        assertEquals(seen(MILK[0]), find("2 pints of milk"))
        assertEquals(seen(FRUIT[1]), find("bananas x6"))
        assertEquals(seen(FRUIT[1]), find("6x bananas"))
        assertEquals(seen(BREAD[0]), find("bread"))
        assertEquals(seen(BREAD[0]), find("wholemeal bread"))
        assertEquals(seen(CRISPS[0]), find("crisps"))
        assertEquals(seen(chocolate[0]), find("chocolate"))
        assertEquals(seen(FRUIT[0]), find("apples"))
        assertEquals(seen(FRUIT[0]), find("apple"))
        assertEquals(seen("Dromona Butter"), find("butter"))
        assertEquals(seen("Kelloggs Krave 410g"), find("krave"))
    }

    @Test fun `a word in the name of something else is not a match`() {
        val onlyChocolate = build(trip(1) { shelf(*chocolate); shelf(*FRUIT); shelf("Custard Creams", "Peanut Butter Cookies", "Hand Cream") })
        for (name in listOf("milk", "butter", "custard", "cream")) assertNull(name, StoreMapper.locate(name, onlyChocolate))
    }

    @Test fun `a brand called after food is not that food`() {
        val sweetShelf = build(trip(1) { shelf("Cadbury Dairy Milk", "Cadbury Wispa", "Cadbury Twirl"); shelf(*FRUIT); shelf("Tayto Cheese & Onion", "Walkers Ready Salted") })
        for (name in listOf("milk", "cheese", "butter")) assertNull(name, StoreMapper.locate(name, sweetShelf))
        assertEquals(listOf("Chocolate", "Fruit", "Crisps"), sweetShelf.labels())
        assertEquals(Whereabouts.Likely(sweetShelf.sections[2].id), StoreMapper.locate("crisps", sweetShelf))
    }

    @Test fun `with nothing but the category to go by it is only likely`() {
        assertEquals(Whereabouts.Likely(at(MILK[0])), find("cheddar"))
        assertEquals(Whereabouts.Likely(at(FRUIT[0])), find("broccoli"))
        assertEquals(Whereabouts.Likely(at("bleach")), find("bin bags"))
    }

    @Test fun `of two sections with the category, the likely one is the one with things of that kind`() {
        val dairy = build(trip(1) { shelf(*MILK); shelf(*CRISPS); shelf(*BREAD); shelf(*CHEESE); shelf(*DRINKS) })
        assertEquals(Whereabouts.Likely(dairy.sectionOf(CHEESE[0]).id), StoreMapper.locate("goat cheese", dairy))
        assertEquals(Whereabouts.Likely(dairy.sectionOf(MILK[0]).id), StoreMapper.locate("soya milk", dairy))
    }

    @Test fun `nothing to go by is not found`() {
        for (name in listOf("nappies", "mystery thing", "", "2", "shampoo")) assertNull(name, find(name))
        assertNull(StoreMapper.locate("milk", build()))
    }
}
