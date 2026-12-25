package app.aisle.ui.shelf

import android.app.Application
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.SavedStateHandle
import app.aisle.aisles.AisleNow
import app.aisle.core.MultiBuy
import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.core.SizeUnit
import app.aisle.core.map.SightingSource
import app.aisle.data.SeenProduct
import app.aisle.data.StoreMapRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class ShelfViewModelTest {
    @get:Rule val rig = ViewModelRig()

    /** The picture fills a view of its own size, moved by 10 to tell the two apart. */
    private val onScreen = object : OnScreen {
        override fun map(box: OcrBox) = Rect(box.left + 10f, box.top + 10f, box.right + 10f, box.bottom + 10f)
        override fun shows(box: OcrBox) = box.centerX in 0..1200
    }
    private val nothing = Page().text("Aisle 4", 10, 10, 30).frame()

    private fun viewModel(saved: SavedStateHandle = SavedStateHandle()) = rig.start(ShelfViewModel(rig.shopping, rig.aisles, rig.here, { null }, saved, clock = { rig.now }))

    private suspend fun ShelfViewModel.see(frame: OcrFrame, times: Int = 1) = repeat(times) {
        rig.now += 250
        onFrame(frame, onScreen)
    }

    private val ShelfViewModel.rows get() = state.value.results.rows

    private fun mark(vm: ShelfViewModel, name: String) = vm.rows.first { name in it.name }.mark

    @Test fun `no price shows before it was read three times`() = rig.run {
        val vm = viewModel()
        vm.see(jamShelf(), 2)
        assertTrue(vm.state.value.results.isEmpty)
        assertEquals(ShelfHelp.MOVE_CLOSER, vm.state.value.help)
        vm.see(jamShelf())
        assertEquals(listOf(160L, 189L, 220L), vm.rows.map { it.priceCents })
        assertEquals(listOf(RowNote.BEST, RowNote.NONE, RowNote.NONE), vm.rows.map { it.note })
        assertNull(vm.state.value.help)
    }

    @Test fun `each result is outlined on the screen under the same mark`() = rig.run {
        val vm = viewModel()
        vm.see(jamShelf(), 3)
        val outlines = vm.state.value.outlines
        assertEquals(vm.rows.map { it.mark }, outlines.map { it.mark })
        assertEquals(listOf(true, false, false), outlines.map { it.isBest })
        assertTrue("the best is the middle one", outlines[0].box.left in 440f..460f)
    }

    @Test fun `tags beyond the edge of the view are left out`() = rig.run {
        val vm = viewModel()
        vm.see(jamShelf(dx = 300), 4)
        assertEquals(listOf(160L, 189L), vm.rows.map { it.priceCents })
    }

    @Test fun `after six seconds without a price a photo is suggested`() = rig.run {
        val vm = viewModel()
        vm.see(nothing, 23)
        assertEquals(ShelfHelp.MOVE_CLOSER, vm.state.value.help)
        vm.see(nothing, 2)
        assertEquals(ShelfHelp.TRY_PHOTO, vm.state.value.help)
        vm.see(jamShelf(), 3)
        assertNull(vm.state.value.help)
    }

    @Test fun `the list stays when the phone is lowered, until another shelf is read`() = rig.run {
        val vm = viewModel()
        vm.see(jamShelf(), 3)
        vm.see(nothing, 20)
        assertEquals(3, vm.rows.size)
        assertTrue(vm.state.value.resultsAreOld)
        assertTrue(vm.state.value.outlines.isEmpty())
        assertEquals(ShelfHelp.MOVE_CLOSER, vm.state.value.help)
        vm.see(Page().tag("Bleach 750ml", "£1.10", "14.7p per 100ml", left = 40).frame(), 3)
        assertEquals(listOf(110L), vm.rows.map { it.priceCents })
        assertFalse(vm.state.value.resultsAreOld)
    }

    @Test fun `a held list does not change until scanning goes on`() = rig.run {
        val vm = viewModel()
        vm.see(jamShelf(), 3)
        vm.hold()
        assertEquals(ShelfMode.HELD, vm.state.value.mode)
        assertTrue("the picture moves on without the list", vm.state.value.outlines.isEmpty())
        val before = vm.rows
        vm.see(Page().tag("Bleach 750ml", "£1.10", left = 40).frame(), 10)
        assertEquals(before, vm.rows)
        vm.scanAgain()
        assertEquals(ShelfMode.LIVE, vm.state.value.mode)
        vm.see(Page().tag("Bleach 750ml", "£1.10", left = 40).frame(), 3)
        assertEquals(listOf(110L), vm.rows.map { it.priceCents })
    }

    @Test fun `there is nothing to hold while the list is empty`() = rig.run {
        val vm = viewModel()
        vm.hold()
        assertEquals(ShelfMode.LIVE, vm.state.value.mode)
    }

    @Test fun `coming back after a while starts afresh`() = rig.run {
        val vm = viewModel()
        vm.see(jamShelf(), 3)
        rig.now += 60_000
        vm.onShown()
        assertTrue(vm.state.value.results.isEmpty)
        vm.see(jamShelf(), 2)
        assertTrue("readings from before do not count", vm.state.value.results.isEmpty)
    }

    @Test fun `turning the phone keeps the list`() = rig.run {
        val vm = viewModel()
        vm.see(jamShelf(), 3)
        rig.now += 800
        vm.onShown()
        assertEquals(3, vm.rows.size)
    }

    @Test fun `card prices count once the shopper has the card`() = rig.run {
        val shop = rig.shopping.addStore("Shop")
        val vm = viewModel()
        val shelf = Page().tag("Raspberry Jam 454g", "£1.60", left = 40).tag("Apricot Jam 370g", "£2.20", left = 440)
            .text("Clubcard Price", 440, 300, 30).text("£1.00", 440, 335, 60).frame()
        vm.see(shelf, 4)
        assertFalse(vm.rows.firstNotNullOf { it.card }.hasCard)
        rig.shopping.setStoreCard(shop, true)
        rig.until("ranking again") { vm.rows.first { it.card != null }.priceCents == 100L }
        assertEquals("the outlines keep up", vm.rows.map { it.mark }, vm.state.value.outlines.map { it.mark })
    }

    @Test fun `adding ticks the item on the list with the price of the tag`() = rig.run {
        rig.shopping.addStore("Shop")
        rig.shopping.addItem("Raspberry jam", 2)
        val vm = viewModel()
        vm.see(jamShelf(), 3)
        rig.until { rig.items().size == 1 }
        vm.choose(mark(vm, "Raspberry"))
        rig.until("the match") { vm.state.value.choice?.target != null }
        assertEquals("Raspberry jam", vm.state.value.choice!!.target!!.name)
        assertEquals("1.60", vm.state.value.choice!!.price)
        vm.addToTrolley(vm.state.value.choice!!.target?.id)
        rig.until("the confirmation") { vm.state.value.added != null }
        val item = rig.items().single()
        assertNotNull(item.pickedAtMillis)
        assertEquals(160L, item.priceCents)
        assertEquals(Added(1, "Raspberry jam", AddedWhere.TROLLEY, trolleyCents = 320, withoutPrice = 0), vm.state.value.added)
        assertNull(vm.state.value.choice)
        assertEquals("scanning goes on", ShelfMode.LIVE, vm.state.value.mode)
    }

    @Test fun `undo leaves the list as it was, remembered price included`() = rig.run {
        rig.shopping.addStore("Shop")
        val id = rig.shopping.addItem("Raspberry jam", 2, priceCents = 145)
        rig.shopping.tick(id, null)
        rig.shopping.finishTrip(false)
        rig.shopping.addItem("Raspberry jam", 2)
        rig.shopping.addItem("Milk", 1, priceCents = 110, multiBuy = MultiBuy(2, 200))
        val before = rig.items()
        assertTrue(before[0].priceIsRemembered)
        val vm = viewModel()
        vm.see(jamShelf(), 3)
        for (row in listOf("Raspberry", "Strawberry")) {
            vm.choose(mark(vm, row))
            rig.until("the list") { vm.state.value.choice!!.matches != ListMatches() }
            if (row == "Raspberry") vm.addToTrolley(vm.state.value.choice!!.target?.id) else vm.addToTrolley(before[1].id)
            rig.until { vm.state.value.added != null }
            assertEquals(1, rig.items().count { it.pickedAtMillis != null })
            vm.undoAdding()
            rig.until { vm.state.value.added?.where == AddedWhere.TAKEN_BACK }
            assertEquals(0L, vm.state.value.added!!.trolleyCents)
            assertEquals(before, rig.items().sortedBy { it.id })
            vm.forgetAdded(vm.state.value.added!!.id)
            vm.see(jamShelf(), 3)
        }
        vm.undoAdding()
        assertEquals("a second undo does nothing", before, rig.items().sortedBy { it.id })
    }

    @Test fun `something not on the list goes in as new, and undo removes it with its price`() = rig.run {
        rig.shopping.addStore("Shop")
        val vm = viewModel()
        vm.see(jamShelf(), 3)
        vm.choose(mark(vm, "Raspberry"))
        rig.until { vm.state.value.choice != null }
        vm.setName("Raspberry jam")
        vm.setPrice("1.50")
        vm.addToTrolley(vm.state.value.choice!!.target?.id)
        rig.until { vm.state.value.added != null }
        assertEquals(listOf("Raspberry jam" to 150L), rig.items().map { it.name to it.priceCents })
        vm.undoAdding()
        rig.until { rig.items().isEmpty() }
        rig.shopping.addItem("Raspberry jam")
        assertNull("the price was forgotten", rig.items().single().priceCents)
    }

    @Test fun `the user can pick from the list or say it is something else`() = rig.run {
        rig.shopping.addStore("Shop")
        val jam = rig.shopping.addItem("Raspberry jam")
        val spread = rig.shopping.addItem("Something for toast")
        val vm = viewModel()
        vm.see(jamShelf(), 3)
        vm.choose(mark(vm, "Raspberry"))
        rig.until { vm.state.value.choice?.target?.id == jam }
        vm.pickAnother()
        assertNull(vm.state.value.choice!!.target)
        vm.showWholeList()
        assertEquals(listOf(spread), vm.state.value.choice!!.matches.others.map { it.id })
        vm.addToTrolley(spread)
        rig.until { vm.state.value.added != null }
        assertEquals(listOf(spread), rig.items().filter { it.pickedAtMillis != null }.map { it.id })
    }

    @Test fun `a tag without a name ticks off what was picked from the list, and only something new needs a name`() = rig.run {
        rig.shopping.addStore("Shop")
        val beans = rig.shopping.addItem("Baked beans")
        val vm = viewModel()
        vm.see(Page().tag("", "£1.20", left = 40).frame(), 3)
        vm.choose(vm.rows.single().mark)
        rig.until("the list") { vm.state.value.choice?.matches?.others?.map { it.id } == listOf(beans) }
        for (add in listOf({ vm.addToTrolley(null) }, vm::addToList)) {
            vm.setName("")
            add()
            assertTrue(vm.state.value.choice!!.nameIsMissing)
        }
        vm.addToTrolley(beans)
        rig.until("the item in the trolley") { vm.state.value.added != null }
        assertEquals("Baked beans", vm.state.value.added!!.name)
        val item = rig.items().single()
        assertEquals("Baked beans" to 120L, item.name to item.priceCents)
        assertNotNull(item.pickedAtMillis)
    }

    @Test fun `add to list leaves it unticked and notes the price of what is there already`() = rig.run {
        rig.shopping.addStore("Shop")
        rig.shopping.addItem("Raspberry jam", 3)
        val vm = viewModel()
        vm.see(jamShelf(), 3)
        vm.choose(mark(vm, "Raspberry"))
        rig.until { vm.state.value.choice?.target != null }
        vm.addToList()
        rig.until { vm.state.value.added?.where == AddedWhere.PRICE_ON_LIST }
        assertEquals(listOf(Triple(3, 160L, null)), rig.items().map { Triple(it.quantity, it.priceCents, it.pickedAtMillis) })
        vm.see(jamShelf(), 3)
        vm.choose(mark(vm, "Apricot"))
        vm.addToList()
        rig.until { vm.state.value.added?.where == AddedWhere.LIST }
        assertEquals(listOf(160L, 220L), rig.items().map { it.priceCents })
        assertTrue(rig.items().all { it.pickedAtMillis == null })
    }

    // Prices that are not for one

    /** Goes back to the shelf and taps the tag called [name]. */
    private suspend fun ShelfViewModel.pick(shelf: OcrFrame, name: String) {
        see(shelf, 3)
        choose(mark(this, name))
        rig.until("the shop") { rig.shopping.activeTrip.first() != null && state.value.choice!!.hasShop }
    }

    private suspend fun ShelfViewModel.toTrolley() {
        val before = state.value.added?.id
        addToTrolley(state.value.choice!!.target?.id)
        rig.until("the confirmation") { state.value.added.let { it != null && it.id != before } }
    }

    private suspend fun ShelfViewModel.toList() {
        val before = state.value.added?.id
        addToList()
        rig.until("the confirmation") { state.value.added.let { it != null && it.id != before } }
    }

    private val twoForThree = Page().tag("Ginger Nuts 300g", "2 for £3.00", left = 40).frame()

    /** Bought at £1.75 last time, and on the list again. */
    private suspend fun rememberGingerNuts() {
        rig.shopping.addStore("Shop")
        rig.shopping.tick(rig.shopping.addItem("Ginger nuts"), 175)
        rig.shopping.finishTrip(false)
        rig.shopping.addItem("Ginger nuts")
        assertEquals(listOf(175L to true), rig.items().map { it.priceCents to it.priceIsRemembered })
    }

    @Test fun `a tag with only an offer leaves the price for one empty`() = rig.run {
        rig.shopping.addStore("Shop")
        val vm = viewModel()
        vm.pick(twoForThree, "Ginger")
        assertEquals("" to MultiBuy(2, 300), vm.state.value.choice!!.run { price to offer })
        assertTrue(vm.state.value.choice!!.isEditingPrice)
        vm.toTrolley()
        assertEquals(listOf(null to MultiBuy(2, 300)), rig.items().map { it.priceCents to it.multiBuy })
    }

    @Test fun `an offer without a price for one keeps the price that was known`() = rig.run {
        rememberGingerNuts()
        val before = rig.items()
        val vm = viewModel()
        for (add in listOf<suspend () -> Unit>({ vm.toList() }, { vm.toTrolley() })) {
            vm.pick(twoForThree, "Ginger")
            rig.until("the match") { vm.state.value.choice!!.target != null }
            add()
            assertEquals(listOf(Triple(175L, true, MultiBuy(2, 300))), rig.items().map { Triple(it.priceCents, it.priceIsRemembered, it.multiBuy) })
            vm.undoAdding()
            rig.until("the undo") { vm.state.value.added?.where == AddedWhere.TAKEN_BACK }
            assertEquals(before, rig.items())
        }
    }

    @Test fun `saving only an offer does not say that a price was saved`() = rig.run {
        rememberGingerNuts()
        val vm = viewModel()
        vm.pick(twoForThree, "Ginger")
        rig.until("the match") { vm.state.value.choice!!.target != null }
        vm.toList()
        assertEquals(AddedWhere.OFFER_ON_LIST, vm.state.value.added!!.where)
    }

    @Test fun `saving the price without one asks for it`() = rig.run {
        rig.shopping.addStore("Shop")
        rig.shopping.addItem("Raspberry jam")
        val vm = viewModel()
        vm.pick(jamShelf(), "Raspberry")
        rig.until("the match") { vm.state.value.choice!!.target != null }
        vm.setPrice("")
        vm.addToList()
        assertTrue(vm.state.value.choice!!.run { priceIsUnreadable && isEditingPrice && !isSaving })
        assertNull(rig.items().single().priceCents)
    }

    @Test fun `three for two follows the price of one`() = rig.run {
        rig.shopping.addStore("Shop")
        val shelf = Page().tag("Colgate Toothpaste 75ml", "£2.00", "3 for 2", left = 40).frame()
        val vm = viewModel()
        vm.pick(shelf, "Colgate")
        assertEquals("2.00" to MultiBuy(3, 400), vm.state.value.choice!!.run { price to offer })
        vm.setPrice("2.50")
        assertEquals(MultiBuy(3, 500), vm.state.value.choice!!.offer)
        vm.setPrice("")
        assertNull("no price, no offer", vm.state.value.choice!!.offer)
        vm.setPrice("2.50")
        vm.toTrolley()
        assertEquals(listOf(250L to MultiBuy(3, 500)), rig.items().map { it.priceCents to it.multiBuy })
    }

    @Test fun `a price per kilo is not the price of a bag`() = rig.run {
        val shop = rig.shopping.addStore("Shop")
        val shelf = Page().tag("Rooster Potatoes Loose", "£1.10", "£1.10 per kg", left = 40).frame()
        val vm = viewModel()
        vm.pick(shelf, "Rooster")
        val choice = vm.state.value.choice!!
        assertEquals("", choice.price)
        assertEquals(110L to SizeUnit.KG, choice.soldPerCents to choice.soldPer)
        vm.toTrolley()
        assertNull("nothing typed, nothing stored", rig.items().single().priceCents)

        vm.pick(shelf, "Rooster")
        vm.setPrice("2.75")
        vm.toTrolley()
        assertEquals("two bags weigh what they weigh", listOf(null, 275L), rig.items().map { it.priceCents })
        vm.onHidden()
        rig.until("the shelf on the map") { rig.map.traces(shop).first().flatMap { it.sightings }.isNotEmpty() }
        val seen = rig.map.traces(shop).first().flatMap { it.sightings }.filter { it.source == SightingSource.SHELF }
        assertEquals(listOf(null), seen.map { it.priceCents }.distinct())
    }

    // The second pack

    private val gingerNuts = Page().tag("Ginger Nuts 300g", "£1.75", "2 for £3.00", left = 40).frame()

    @Test fun `a second pack joins the first, so that the offer counts`() = rig.run {
        rig.shopping.addStore("Shop")
        val vm = viewModel()
        repeat(2) {
            vm.pick(gingerNuts, "Ginger")
            vm.toTrolley()
        }
        val item = rig.items().single()
        assertEquals(2, item.quantity)
        assertNotNull(item.pickedAtMillis)
        assertEquals(300L, vm.state.value.added!!.trolleyCents)
        vm.undoAdding()
        rig.until("the undo") { vm.state.value.added?.where == AddedWhere.TAKEN_BACK }
        assertEquals("the first pack stays in the trolley", listOf(item.copy(quantity = 1)), rig.items())
        assertEquals(175L, vm.state.value.added!!.trolleyCents)
    }

    @Test fun `a second pack is known under the name on the list, and by its offer alone`() = rig.run {
        rig.shopping.addStore("Shop")
        rig.shopping.addItem("Ginger nuts", 2)
        val vm = viewModel()
        repeat(2) {
            vm.pick(twoForThree, "Ginger")
            if (it == 0) rig.until("the match") { vm.state.value.choice!!.target != null }
            vm.toTrolley()
        }
        assertEquals(listOf("Ginger nuts" to 3), rig.items().map { it.name to it.quantity })
    }

    @Test fun `another price, another product or a line still to get stays apart`() = rig.run {
        rig.shopping.addStore("Shop")
        val vm = viewModel()
        vm.pick(gingerNuts, "Ginger")
        vm.toTrolley()
        vm.pick(gingerNuts, "Ginger")
        vm.setPrice("1.50")
        vm.toTrolley()
        vm.pick(Page().tag("Fig Rolls 300g", "£1.75", "2 for £3.00", left = 40).frame(), "Fig")
        vm.toTrolley()
        assertEquals(listOf(1, 1, 1), rig.items().map { it.quantity })
        rig.shopping.addItem("Ginger nuts")
        vm.pick(gingerNuts, "Ginger")
        rig.until("the match") { vm.state.value.choice!!.target != null }
        vm.toTrolley()
        assertEquals("the one on the list was ticked off", 4, rig.items().count { it.pickedAtMillis != null && it.quantity == 1 })
    }

    @Test fun `a pack whose price is not known does not take the price of the one before`() = rig.run {
        rig.shopping.addStore("Shop")
        val vm = viewModel()
        val granola = Page().tag("Oat Granola 500g", "£2.50", left = 40).frame()
        vm.pick(granola, "Oat")
        vm.toTrolley()
        vm.pick(granola, "Oat")
        vm.setPrice("")
        vm.toTrolley()
        assertEquals("what it cost last time is only a guess", listOf(1 to false, 1 to true), rig.items().map { it.quantity to it.priceIsRemembered }.sortedBy { it.second })
    }

    @Test fun `packs share a line when a price or an offer was only read on some of them`() = rig.run {
        rig.shopping.addStore("Shop")
        fun shelf(price: String, offer: String = "") = Page().tag("Ginger Nuts 300g", price, offer, left = 40).frame()
        val offer = shelf("3 for £4.00")
        val price = shelf("£1.50")
        val both = shelf("£1.50", "3 for £4.00")
        for (packs in listOf(listOf(offer, both, both), listOf(price, both, both), listOf(both, price, offer), listOf(offer, price, both))) {
            val vm = viewModel()
            for (pack in packs) {
                vm.pick(pack, "Ginger")
                vm.toTrolley()
            }
            assertEquals(listOf(Triple(3, 150L, MultiBuy(3, 400))), rig.items().map { Triple(it.quantity, it.priceCents, it.multiBuy) })
            assertEquals(400L, vm.state.value.added!!.trolleyCents)
            rig.shopping.finishTrip(false)
        }
    }

    @Test fun `another offer stays apart, and of two lines a pack joins the one like it`() = rig.run {
        rig.shopping.addStore("Shop")
        val vm = viewModel()
        val other = Page().tag("Ginger Nuts 300g", "£1.75", "3 for £4.00", left = 40).frame()
        for (shelf in listOf(gingerNuts, other, other, gingerNuts)) {
            vm.pick(shelf, "Ginger")
            vm.toTrolley()
        }
        assertEquals(listOf(2 to MultiBuy(2, 300), 2 to MultiBuy(3, 400)), rig.items().sortedBy { it.id }.map { it.quantity to it.multiBuy })
    }

    @Test fun `a second pack makes last time's price today's, and undo gives that back too`() = rig.run {
        rememberGingerNuts()
        rig.shopping.tick(rig.items().single().id, null)
        val before = rig.items()
        val vm = viewModel()
        vm.pick(gingerNuts, "Ginger")
        vm.toTrolley()
        assertEquals(listOf(Triple(2, 175L, false)), rig.items().map { Triple(it.quantity, it.priceCents, it.priceIsRemembered) })
        vm.undoAdding()
        rig.until("the undo") { vm.state.value.added?.where == AddedWhere.TAKEN_BACK }
        assertEquals(before, rig.items())
    }

    @Test fun `a pack at today's price joins one at last time's, and undo gives that back too`() = rig.run {
        rememberGingerNuts()
        rig.shopping.tick(rig.items().single().id, null)
        fun shelf(price: String, offer: String = "") = Page().tag("Ginger Nuts 300g", price, offer, left = 40).frame()
        val vm = viewModel()
        for ((tag, line) in listOf(shelf("2 for £3.00") to Triple(2, 175L, 300L), shelf("£1.90") to Triple(3, 190L, 490L))) {
            val before = rig.items()
            vm.pick(tag, "Ginger")
            assertTrue(vm.state.value.choice!!.isOneMore)
            vm.toTrolley()
            vm.undoAdding()
            rig.until("the undo") { vm.state.value.added?.where == AddedWhere.TAKEN_BACK }
            assertEquals(before, rig.items())
            vm.pick(tag, "Ginger")
            vm.toTrolley()
            assertEquals(line, rig.items().single().let { Triple(it.quantity, it.priceCents, vm.state.value.added!!.trolleyCents) })
        }
        assertEquals(MultiBuy(2, 300) to false, rig.items().single().let { it.multiBuy to it.priceIsRemembered })
    }

    @Test fun `a weighed bag does not take the price of another, also when that is last time's`() = rig.run {
        rig.shopping.addStore("Shop")
        rig.shopping.tick(rig.shopping.addItem("Rooster potatoes loose"), 275)
        rig.shopping.finishTrip(false)
        rig.shopping.tick(rig.shopping.addItem("Rooster potatoes loose"), null)
        val vm = viewModel()
        vm.pick(Page().tag("Rooster Potatoes Loose", "£1.10", "£1.10 per kg", left = 40).frame(), "Rooster")
        vm.setPrice("2.10")
        vm.toTrolley()
        assertEquals(listOf(275L to 1, 210L to 1), rig.items().map { it.priceCents to it.quantity })
    }

    @Test fun `an offer counts for packs that were ticked off on a line of their own`() = rig.run {
        rig.shopping.addStore("Shop")
        val vm = viewModel()
        vm.pick(gingerNuts, "Ginger")
        vm.toTrolley()
        rig.shopping.addItem("Ginger nuts")
        vm.pick(gingerNuts, "Ginger")
        rig.until("the match") { vm.state.value.choice!!.target != null }
        vm.toTrolley()
        assertEquals(300L, vm.state.value.added!!.trolleyCents)
    }

    @Test fun `undo takes one pack out of the line as it is by then`() = rig.run {
        rig.shopping.addStore("Shop")
        val vm = viewModel()
        repeat(2) {
            vm.pick(gingerNuts, "Ginger")
            vm.toTrolley()
        }
        rig.shopping.updateItem(rig.items().single().id, "Ginger biscuits", 6)
        vm.undoAdding()
        rig.until("the undo") { vm.state.value.added?.where == AddedWhere.TAKEN_BACK }
        assertEquals(listOf("Ginger biscuits" to 5), rig.items().map { it.name to it.quantity })
    }

    @Test fun `undo of a first pack leaves the ones that joined it on another screen`() = rig.run {
        rig.shopping.addStore("Shop")
        val vm = viewModel()
        vm.pick(gingerNuts, "Ginger")
        vm.toTrolley()
        val first = rig.items().single()
        rig.shopping.updateItem(first.id, first.name, 3)
        vm.undoAdding()
        rig.until("the undo") { vm.state.value.added?.where == AddedWhere.TAKEN_BACK }
        assertEquals(listOf(first.copy(quantity = 2)), rig.items())
        assertEquals(300L, vm.state.value.added!!.trolleyCents)
    }

    @Test fun `undo puts back on the list only what was ticked off, not what joined it on another screen`() = rig.run {
        rememberGingerNuts()
        rig.shopping.addItem("Ginger nuts", barcode = "5000168001005")
        val before = rig.items().single()
        val vm = viewModel()
        vm.pick(gingerNuts, "Ginger")
        rig.until("the match") { vm.state.value.choice!!.target != null }
        vm.toTrolley()
        rig.shopping.updateItem(before.id, before.name, 3)
        vm.undoAdding()
        rig.until("the undo") { vm.state.value.added?.where == AddedWhere.TAKEN_BACK }
        val (picked, waiting) = rig.items().partition { it.pickedAtMillis != null }
        assertEquals(listOf(Triple(1, 175L, false)), picked.map { Triple(it.quantity, it.priceCents, it.priceIsRemembered) })
        assertEquals(listOf(Triple(2, 175L, before.barcode)), waiting.map { Triple(it.quantity, it.priceCents, it.barcode) })
    }

    @Test fun `undo keeps a price corrected on the list, and does not bring back what was deleted there`() = rig.run {
        rememberGingerNuts()
        val vm = viewModel()
        vm.pick(gingerNuts, "Ginger")
        rig.until("the match") { vm.state.value.choice!!.target != null }
        vm.toTrolley()
        val id = rig.items().single().id
        rig.shopping.setPrice(id, 185)
        vm.undoAdding()
        rig.until("the undo") { vm.state.value.added?.where == AddedWhere.TAKEN_BACK }
        assertEquals(listOf(185L to null), rig.items().map { it.priceCents to it.pickedAtMillis })
        vm.pick(gingerNuts, "Ginger")
        rig.until("the match") { vm.state.value.choice!!.target != null }
        vm.toTrolley()
        rig.shopping.removeItem(id)
        vm.undoAdding()
        rig.until("the second undo") { vm.state.value.added?.where == AddedWhere.TAKEN_BACK }
        assertTrue(rig.items().isEmpty())
    }

    @Test fun `what was added is not said any more on the next trip`() = rig.run {
        rig.shopping.addStore("Shop")
        val vm = viewModel()
        vm.pick(gingerNuts, "Ginger")
        vm.toTrolley()
        rig.shopping.finishTrip(false)
        rig.until("the note to go") { vm.state.value.added == null }
        vm.undoAdding()
        assertNull(vm.state.value.added)
    }

    @Test fun `something else by the name of a thing on the list needs a name of its own`() = rig.run {
        rig.shopping.addStore("Shop")
        rig.shopping.addItem("Ginger nuts")
        val vm = viewModel()
        vm.pick(gingerNuts, "Ginger")
        rig.until("the match") { vm.state.value.choice!!.target != null }
        vm.pickAnother()
        for (add in listOf({ vm.addToTrolley(null) }, vm::addToList)) {
            add()
            assertTrue(vm.state.value.choice!!.run { nameIsTaken && isEditingName && !isSaving })
            vm.setName("Ginger nuts")
            assertFalse(vm.state.value.choice!!.nameIsTaken)
        }
        vm.setName("Dark ginger nuts")
        vm.toTrolley()
        assertEquals(mapOf("Ginger nuts" to false, "Dark ginger nuts" to true), rig.items().associate { it.name to (it.pickedAtMillis != null) })
    }

    @Test fun `it is known beforehand when a pack will join a line`() = rig.run {
        rig.shopping.addStore("Shop")
        val vm = viewModel()
        vm.pick(gingerNuts, "Ginger")
        assertFalse(vm.state.value.choice!!.isOneMore)
        vm.toTrolley()
        vm.pick(gingerNuts, "Ginger")
        assertTrue(vm.state.value.choice!!.isOneMore)
        vm.setPrice("1.50")
        assertFalse(vm.state.value.choice!!.isOneMore)
    }

    @Test fun `two quick taps add one pack`() = rig.run {
        rig.shopping.addStore("Shop")
        val vm = viewModel()
        vm.pick(gingerNuts, "Ginger")
        vm.addToTrolley(null)
        vm.addToTrolley(null)
        rig.until("the adding") { vm.state.value.added != null }
        assertEquals(listOf(1), rig.items().map { it.quantity })
    }

    @Test fun `a full phone is said instead of closing the app, and adding and undo can be tried again`() = rig.run {
        rig.shopping.addStore("Shop")
        val vm = viewModel()
        vm.pick(gingerNuts, "Ginger")
        rig.isFull = true
        vm.addToTrolley(null)
        rig.until("the refusal") { vm.state.value.isNotSaved }
        assertEquals("Ginger Nuts" to false, vm.state.value.choice!!.run { name to isSaving })
        assertNull(vm.state.value.added)
        vm.notSavedSeen()
        assertFalse(vm.state.value.isNotSaved)
        vm.onHidden()
        rig.isFull = false
        vm.toTrolley()
        rig.isFull = true
        vm.undoAdding()
        rig.until("the refusal of the undo") { vm.state.value.isNotSaved }
        assertEquals(AddedWhere.TROLLEY, vm.state.value.added!!.where)
        vm.notSavedSeen()
        rig.isFull = false
        vm.undoAdding()
        rig.until("the undo") { vm.state.value.added!!.where == AddedWhere.TAKEN_BACK }
        assertTrue(rig.items().isEmpty())
    }

    @Test fun `a phone that gets full halfway stores all of a change or nothing`() = rig.run {
        rememberGingerNuts()
        val figRolls = Page().tag("Fig Rolls 300g", "£1.20", "2 for £2.00", left = 40).frame()
        val justThePrice = Page().tag("Fig Rolls 300g", "£1.20", left = 40).frame()
        val vm = viewModel()
        suspend fun store(change: () -> Unit) {
            val before = rig.items()
            for (room in 0..9) {
                val said = vm.state.value.added?.id
                rig.room = room
                change()
                rig.until("an answer with room for $room") { vm.state.value.isNotSaved || vm.state.value.added?.id != said }
                rig.room = Int.MAX_VALUE
                if (!vm.state.value.isNotSaved) return
                assertEquals("with room for $room", before, rig.items())
                vm.notSavedSeen()
            }
            throw AssertionError("never stored")
        }
        for ((shelf, name) in listOf(gingerNuts to "Ginger", justThePrice to "Fig", figRolls to "Fig")) {
            val before = rig.items()
            repeat(2) { round ->
                vm.pick(shelf, name)
                if (name == "Ginger") rig.until("the match") { vm.state.value.choice!!.target != null }
                store { vm.addToTrolley(vm.state.value.choice!!.target?.id) }
                if (round == 0) {
                    store(vm::undoAdding)
                    assertEquals(before, rig.items())
                }
            }
        }
        assertEquals(listOf(1, 2), rig.items().map { it.quantity })
    }

    @Test fun `a photo is still read on a full phone`() = rig.run {
        rig.shopping.addStore("Shop")
        val vm = viewModel()
        vm.photoTaken(ImageBitmap(120, 100))
        rig.isFull = true
        vm.readPhoto { scale -> jamShelf().scaled(scale) }
        assertEquals(3, vm.rows.size)
    }

    @Test fun `a price that makes no sense or a missing name stops the adding`() = rig.run {
        rig.shopping.addStore("Shop")
        val vm = viewModel()
        rig.until { vm.state.value.choice == null }
        vm.see(jamShelf(), 3)
        vm.choose("1")
        rig.until { vm.state.value.choice != null }
        vm.setPrice("1.x")
        vm.addToTrolley(vm.state.value.choice!!.target?.id)
        assertTrue(vm.state.value.choice!!.priceIsUnreadable)
        vm.setPrice("1.60")
        assertFalse(vm.state.value.choice!!.priceIsUnreadable)
        vm.setName(" ")
        vm.addToTrolley(vm.state.value.choice!!.target?.id)
        assertTrue(vm.state.value.choice!!.nameIsMissing)
        assertTrue(rig.items().isEmpty())
    }

    @Test fun `without a shop prices are compared but nothing can be added`() = rig.run {
        val vm = viewModel()
        vm.see(jamShelf(), 3)
        assertEquals(3, vm.rows.size)
        vm.choose("1")
        rig.until("knowing there is no shop") { vm.choose("1"); !vm.state.value.choice!!.hasShop }
        vm.addToTrolley(vm.state.value.choice!!.target?.id)
        assertFalse(vm.state.value.choice!!.isSaving)
        rig.shopping.addStore("Shop")
        rig.until("the shop") { vm.state.value.choice!!.hasShop }
        vm.addToTrolley(vm.state.value.choice!!.target?.id)
        rig.until { vm.state.value.added != null }
    }

    @Test fun `a half-made choice survives the app being killed`() = rig.run {
        rig.shopping.addStore("Shop")
        val saved = SavedStateHandle()
        val vm = viewModel(saved)
        vm.see(jamShelf(), 3)
        vm.choose("1")
        vm.setPrice("1.4")
        val again = viewModel(SavedStateHandle(mapOf("choice" to saved.get<String>("choice"))))
        assertEquals("1.4", again.state.value.choice?.price)
        again.dismissChoice()
        assertNull(again.state.value.choice)

        val threeForTwo = Page().tag("Ginger Nuts 300g", "£1.75", "3 for 2", left = 40).frame()
        val potatoes = Page().tag("Rooster Potatoes", "£1.10", "£1.10 per kg", left = 40).frame()
        for ((shelf, name) in listOf(threeForTwo to "Ginger", potatoes to "Rooster")) {
            val kept = SavedStateHandle()
            val first = viewModel(kept)
            first.pick(shelf, name)
            val before = first.state.value.choice!!
            assertTrue(name, before.paidFor == 2 || before.soldPer == SizeUnit.KG)
            val restored = viewModel(SavedStateHandle(mapOf("choice" to kept.get<String>("choice")))).state.value.choice!!
            assertEquals(listOf(before.price, before.offer, before.paidFor, before.soldPer, before.soldPerCents), restored.run { listOf(price, offer, paidFor, soldPer, soldPerCents) })
        }
    }

    @Test fun `a photo is read at two sizes and what only one could read is doubtful`() = rig.run {
        rig.shopping.addStore("Shop")
        val vm = viewModel()
        vm.see(jamShelf(), 3)
        val image = ImageBitmap(120, 100)
        vm.takingPhoto()
        vm.photoTaken(image)
        assertEquals(ShelfMode.PHOTO, vm.state.value.mode)
        assertTrue(vm.state.value.results.isEmpty)
        val small = Page().tag("Raspberry Jam 454g", "£1.60", "35.2p per 100g", left = 440).frame()
        vm.readPhoto { scale -> (if (scale == 1.0) jamShelf() else small).scaled(scale) }
        assertEquals(PhotoStatus.READ, vm.state.value.photo!!.status)
        assertEquals(listOf(false, true, true), vm.rows.map { it.note.isDoubtful })
        assertEquals(3, vm.state.value.outlines.size)
        assertTrue("outlines are in pixels of the photo", vm.state.value.outlines[0].box.left in 430f..450f)
        vm.see(nothing, 30)
        assertEquals(3, vm.rows.size)
        vm.backToLive()
        assertEquals(ShelfState(), vm.state.value)
    }

    @Test fun `a photo without prices or that cannot be read says so`() = rig.run {
        val vm = viewModel()
        vm.photoTaken(ImageBitmap(12, 10))
        vm.readPhoto { nothing }
        assertEquals(PhotoStatus.FAILED, vm.state.value.photo!!.status)
        vm.photoTaken(ImageBitmap(12, 10))
        vm.readPhoto { error("no") }
        assertEquals(PhotoStatus.FAILED, vm.state.value.photo!!.status)
        vm.backToLive()
        vm.takingPhoto()
        vm.photoNotTaken()
        assertEquals(ShelfHelp.PHOTO_FAILED, vm.state.value.help)
        assertFalse(vm.state.value.isTakingPhoto)
    }

    @Test fun `that a photo did not work can be read before the next frames take over`() = rig.run {
        val vm = viewModel()
        for (shelf in listOf(nothing, jamShelf())) {
            vm.see(shelf, 3)
            vm.takingPhoto()
            rig.now += 15_000
            vm.photoNotTaken()
            vm.see(shelf, 12)
            assertEquals(ShelfHelp.PHOTO_FAILED, vm.state.value.help)
            vm.see(shelf, 13)
            assertNotEquals(ShelfHelp.PHOTO_FAILED, vm.state.value.help)
        }
        assertEquals(3, vm.rows.size)
        vm.takingPhoto()
        vm.photoNotTaken()
        vm.takingPhoto()
        vm.photoTaken(ImageBitmap(12, 10))
        vm.backToLive()
        assertEquals(ShelfHelp.MOVE_CLOSER, vm.state.value.help)
    }

    @Test fun `adding from a photo keeps the photo`() = rig.run {
        rig.shopping.addStore("Shop")
        val vm = viewModel()
        vm.photoTaken(ImageBitmap(120, 100))
        vm.readPhoto { scale -> jamShelf().scaled(scale) }
        vm.choose("1")
        vm.addToTrolley(vm.state.value.choice!!.target?.id)
        rig.until { vm.state.value.added != null }
        assertEquals(ShelfMode.PHOTO, vm.state.value.mode)
        assertEquals(3, vm.rows.size)
    }

    @Test fun `what was on the shelf goes to the store map, one view per shelf`() = rig.run {
        val shop = rig.shopping.addStore("Shop")
        val vm = viewModel()
        rig.until { rig.shopping.activeTrip.first() != null }
        vm.see(jamShelf(), 12)
        vm.see(nothing, 20)
        vm.see(Page().tag("Thick Bleach 750ml", "£1.10", "14.7p per 100ml", left = 40).frame(), 8)
        vm.onHidden()
        rig.until("both shelves on the map") { rig.map.traces(shop).first().flatMap { it.sightings }.size == 4 }
        val seen = rig.map.traces(shop).first().single().sightings
        assertEquals(2, seen.map { it.viewId }.distinct().size)
        assertEquals(setOf(160L, 189L, 220L), seen.filter { "Jam" in it.name }.map { it.priceCents }.toSet())
    }

    /** The screen starts reading a photo for as long as it is unread, so it stops waiting at that very moment. */
    @Test fun `what a photo shows reaches the store map though the reading is cut off once it is on show`() = rig.run {
        val shop = rig.shopping.addStore("Shop")
        val slow = object : StoreMapRepository by rig.map {
            override suspend fun sawOnShelf(products: List<SeenProduct>, viewId: Long?, aisleId: Long?): Long? {
                delay(20)
                return rig.map.sawOnShelf(products, viewId, aisleId)
            }
        }
        val here = AisleNow(rig.shopping, rig.aisles, slow, rig.stay, { rig.now })
        val vm = rig.start(ShelfViewModel(rig.shopping, rig.aisles, here, { null }, SavedStateHandle(), clock = { rig.now }))
        vm.photoTaken(ImageBitmap(120, 100))
        val screen = launch { vm.readPhoto { scale -> jamShelf().scaled(scale) } }
        vm.state.first { it.photo?.status == PhotoStatus.READ }
        screen.cancel()
        rig.until("the shelf on the map") { rig.map.traces(shop).first().flatMap { it.sightings }.size == 3 }
    }

    @Test fun `what was on the shelf is noted down in the aisle the user is in`() = rig.run {
        val shop = rig.shopping.addStore("Shop")
        val vm = viewModel()
        rig.until("the shop") { vm.aisle.state.value.hasShop }
        vm.see(jamShelf(), 16)
        suspend fun places() = rig.map.shelved(shop, 0).first().map { it.aisle?.name }.toSet()
        rig.until("the shelf") { rig.map.shelved(shop, 0).first().size == 3 }
        assertEquals("nobody said where", setOf(null), places())
        vm.aisle.goTo("Aisle 4")
        rig.until("the aisle") { vm.aisle.state.value.aisle?.name == "Aisle 4" }
        vm.see(jamShelf(), 16)
        rig.until("the aisle on the map") { "Aisle 4" in places() }
        assertEquals("what is in view goes there too", 3, rig.map.shelved(shop, 0).first().count { it.aisle?.name == "Aisle 4" })
    }

    @Test fun `a photo of the last shelf stays in its aisle when the user goes on before it is read`() = rig.run {
        val shop = rig.shopping.addStore("Corner Shop")
        rig.here.choose(rig.aisles.addAisle(shop, "Aisle 4"))
        val vm = viewModel()
        rig.until("the aisle") { vm.aisle.state.value.aisle != null }
        vm.photoTaken(ImageBitmap(1200, 800))
        vm.aisle.goTo("Aisle 5")
        rig.until("the next aisle") { vm.aisle.state.value.aisle?.name == "Aisle 5" }
        vm.readPhoto { scale -> jamShelf().scaled(scale) }
        assertEquals(mapOf("Aisle 4" to 3), rig.map.shelved(shop, 0).first().groupingBy { it.aisle?.name }.eachCount())
    }

    @Test fun `a photo of the last shelf reaches its aisle though the reading is cut off once it is on show`() = rig.run {
        val shop = rig.shopping.addStore("Corner Shop")
        val slow = object : StoreMapRepository by rig.map {
            override suspend fun addAtShelf(product: SeenProduct, aisleId: Long?, atMillis: Long?) {
                delay(20)
                rig.map.addAtShelf(product, aisleId, atMillis)
            }
        }
        val here = AisleNow(rig.shopping, rig.aisles, slow, rig.stay, { rig.now })
        here.choose(rig.aisles.addAisle(shop, "Aisle 4"))
        val vm = rig.start(ShelfViewModel(rig.shopping, rig.aisles, here, { null }, SavedStateHandle(), clock = { rig.now }))
        rig.until("the aisle") { vm.aisle.state.value.aisle != null }
        vm.photoTaken(ImageBitmap(1200, 800))
        vm.aisle.goTo("Aisle 5")
        rig.until("the next aisle") { vm.aisle.state.value.aisle?.name == "Aisle 5" }
        val screen = launch { vm.readPhoto { scale -> jamShelf().scaled(scale) } }
        vm.state.first { it.photo?.status == PhotoStatus.READ }
        screen.cancel()
        rig.until("the shelf on the map") { rig.map.shelved(shop, 0).first().count { it.aisle?.name == "Aisle 4" } == 3 }
    }

    @Test fun `a photo that is only read after a visit to another screen says nothing about the shop the user is in now`() = rig.run {
        rig.shopping.addStore("Corner Shop")
        val vm = viewModel()
        rig.until("the shop") { vm.aisle.state.value.hasShop }
        vm.photoTaken(ImageBitmap(1200, 800))
        vm.onHidden()
        rig.now += 30_000
        val other = rig.shopping.addStore("Market")
        rig.shopping.switchStore(other)
        vm.onShown()
        vm.readPhoto { scale -> jamShelf().scaled(scale) }
        assertEquals("the prices are still of use", 3, vm.rows.size)
        assertEquals(0, rig.map.shelved(other, 0).first().size)
    }

    @Test fun `what is still in view does not go to the next aisle`() = rig.run {
        val shop = rig.shopping.addStore("Shop")
        rig.here.choose(rig.aisles.addAisle(shop, "Aisle 4"))
        val vm = viewModel()
        rig.until("the aisle") { vm.aisle.state.value.aisle != null }
        vm.see(jamShelf(), 16)
        rig.until("the shelf") { rig.map.shelved(shop, 0).first().size == 3 }
        vm.aisle.goTo("Aisle 5")
        rig.until("the next aisle") { vm.aisle.state.value.aisle?.name == "Aisle 5" }
        vm.see(jamShelf(), 16)
        vm.see(nothing, 20)
        vm.see(Page().tag("Thick Bleach 750ml", "£1.10", "14.7p per 100ml", left = 40).frame(), 16)
        rig.until("the bleach") { rig.map.shelved(shop, 0).first().size == 4 }
        assertEquals(mapOf("Aisle 4" to 3, "Aisle 5" to 1), rig.map.shelved(shop, 0).first().groupingBy { it.aisle?.name }.eachCount())
    }

    @Test fun `a real shelf gives steady results`() = rig.run {
        val vm = viewModel()
        val shelf = realFrame("tags/tag_65793_0")
        val whole = object : OnScreen {
            override fun map(box: OcrBox) = Rect(box.left.toFloat(), box.top.toFloat(), box.right.toFloat(), box.bottom.toFloat())
            override fun shows(box: OcrBox) = true
        }
        repeat(4) { rig.now += 250; vm.onFrame(shelf, whole) }
        assertEquals(7, vm.rows.size)
    }
}
