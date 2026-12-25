package app.aisle.ui.list

import app.aisle.core.map.Sighting
import app.aisle.core.map.SightingSource
import app.aisle.core.map.StoreMap
import app.aisle.core.map.StoreMapper
import app.aisle.core.map.TripTrace
import app.aisle.core.trip.FinishedTrip
import app.aisle.core.trip.Tick
import app.aisle.data.ActiveTrip
import app.aisle.data.ListItem
import app.aisle.data.Store
import app.aisle.data.keyOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ListOrderTest {
    private val shop = Store(1, "Corner Shop")
    private val history = listOf(walk("bananas", "bread", "milk", "ice cream"))

    private fun walk(vararg keys: String) =
        FinishedTrip(1_000_000, keys.mapIndexed { i, key -> Tick(key, 100_000L * i) })

    private fun item(id: Long, name: String, ticked: Boolean = false) =
        ListItem(id, name, keyOf(name), 1, null, null, false, if (ticked) id else null, id, null)

    private fun trip(vararg items: ListItem, id: Long = 1, store: Store = shop) = ActiveTrip(id, store, items.toList())

    private fun ListOrder.names(trip: ActiveTrip) = sorted(trip.items).map { it.name }

    @Test
    fun `items are put in walking order`() {
        val trip = trip(item(1, "Ice cream"), item(2, "Milk"), item(3, "Bananas"))
        assertEquals(listOf("Bananas", "Milk", "Ice cream"), ListOrder().next(trip, history, null, 2_000_000).names(trip))
    }

    @Test
    fun `without history items stay in the order they were added`() {
        val trip = trip(item(1, "Ice cream"), item(2, "Milk"))
        assertEquals(listOf("Ice cream", "Milk"), ListOrder().next(trip, emptyList(), null, 2_000_000).names(trip))
    }

    @Test
    fun `ticking, putting back and removing leave everything where it was`() {
        val before = trip(item(1, "Ice cream"), item(2, "Milk"), item(3, "Bananas"))
        val order = ListOrder().next(before, history, null, 2_000_000)
        val ticked = trip(item(1, "Ice cream"), item(2, "Milk", ticked = true), item(3, "Bananas"))
        assertSame(order, order.next(ticked, history, null, 2_000_000))
        val removed = trip(item(1, "Ice cream"), item(3, "Bananas"))
        assertSame(order, order.next(removed, history, null, 2_000_000))
        assertSame(order, order.next(before, history, null, 2_000_000))
    }

    @Test
    fun `adding, renaming, new history, another trip and another shop sort again`() {
        val trip = trip(item(1, "Ice cream"), item(2, "Milk"))
        val order = ListOrder().next(trip, history, null, 2_000_000)
        val added = trip(item(1, "Ice cream"), item(2, "Milk"), item(3, "Bananas"))
        assertEquals(listOf("Bananas", "Milk", "Ice cream"), order.next(added, history, null, 2_000_000).names(added))
        val renamed = trip(item(1, "Bread"), item(2, "Milk"))
        assertEquals(listOf("Bread", "Milk"), order.next(renamed, history, null, 2_000_000).names(renamed))
        val otherWay = listOf(walk("ice cream", "milk"))
        assertEquals(listOf("Ice cream", "Milk"), order.next(trip, otherWay, null, 2_000_000).names(trip))
        assertEquals(
            listOf("Ice cream", "Milk"),
            order.next(trip.copy(store = Store(2, "Big Barn")), emptyList(), null, 2_000_000).names(trip),
        )
    }

    @Test
    fun `the same thing on the list twice keeps both rows`() {
        val trip = trip(item(1, "Milk", ticked = true), item(2, "Bananas"), item(3, "Milk"))
        assertEquals(listOf(2L, 1L, 3L), ListOrder().next(trip, history, null, 2_000_000).sorted(trip.items).map { it.id })
    }

    /** A map from one trip that scanned these shelves, a minute apart. */
    private fun mapOf(vararg shelves: List<String>): StoreMap = StoreMapper.build(
        listOf(TripTrace(0, shelves.flatMapIndexed { i, names ->
            names.map { Sighting(keyOf(it), it, null, 60_000L * i, SightingSource.SHELF, i.toLong()) }
        })),
        2_000_000,
    )

    private val breadThenKrave = mapOf(listOf("Bananas", "Apples"), listOf("Bread", "Kelloggs Krave"), listOf("Milk", "Cream"), listOf("Ice cream"))

    @Test
    fun `something never bought goes where the map has seen it`() {
        val trip = trip(item(1, "Ice cream"), item(2, "Krave"), item(3, "Milk"), item(4, "Bananas"))
        assertEquals(listOf("Bananas", "Milk", "Ice cream", "Krave"), ListOrder().next(trip, history, null, 2_000_000).names(trip))
        assertEquals(listOf("Bananas", "Krave", "Milk", "Ice cream"), ListOrder().next(trip, history, breadThenKrave, 2_000_000).names(trip))
    }

    @Test
    fun `a new map moves nothing until there is another reason to sort`() {
        val trip = trip(item(1, "Ice cream"), item(2, "Krave"), item(3, "Bananas"))
        val order = ListOrder().next(trip, history, null, 2_000_000)
        assertSame(order, order.next(trip, history, breadThenKrave, 2_000_000))
        val added = trip(item(1, "Ice cream"), item(2, "Krave"), item(3, "Bananas"), item(4, "Milk"))
        val sorted = order.next(added, history, breadThenKrave, 2_000_000)
        assertEquals(listOf("Bananas", "Krave", "Milk", "Ice cream"), sorted.names(added))
        assertSame(sorted, sorted.next(added, history, null, 2_000_000))
    }
}
