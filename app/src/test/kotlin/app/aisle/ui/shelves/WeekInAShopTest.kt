package app.aisle.ui.shelves

import android.app.Application
import androidx.compose.ui.geometry.Rect
import androidx.lifecycle.SavedStateHandle
import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.core.diet.ProductFacts
import app.aisle.core.map.Found
import app.aisle.core.map.StoreMapper
import app.aisle.data.ProductRepository
import app.aisle.data.ProductResult
import app.aisle.data.keyOf
import app.aisle.ui.map.FindViewModel
import app.aisle.ui.map.Shelves
import app.aisle.ui.shelf.OnScreen
import app.aisle.ui.shelf.Page
import app.aisle.ui.shelf.ViewModelRig
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime
import java.time.ZoneId

/** Everything that happens in a week to someone who maps the shop they work in, and what the customers are told each day. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class WeekInAShopTest {
    @get:Rule val rig = ViewModelRig()

    /** The shelves as they really are. What the map says is held against this. */
    private val cornerShop = linkedMapOf(
        "Aisle 1" to mutableListOf(
            "Heinz Baked Beans", "Napolina Chopped Tomatoes", "Green Giant Sweetcorn", "John West Tuna Chunks", "Heinz Tomato Soup",
            "Barilla Spaghetti", "Barilla Fusilli", "Uncle Bens Basmati Rice", "Dolmio Bolognese Sauce",
        ),
        "Aisle 2" to mutableListOf(
            "Odlums Plain Flour", "Odlums Self Raising Flour", "Brown Cornflour", "Royal Baking Powder", "Siucra Caster Sugar",
            "Siucra Icing Sugar", "Dr Oetker Vanilla Extract", "Ground Cinnamon", "Saxa Table Salt",
        ),
        "Aisle 3" to mutableListOf(
            "Kelloggs Corn Flakes", "Weetabix", "Flahavans Porridge Oats", "Alpen Muesli", "Bonne Maman Strawberry Jam",
            "Nutella Hazelnut Spread", "Sunpat Peanut Butter", "Rowse Clear Honey", "Chivers Orange Marmalade",
        ),
        "Aisle 4" to mutableListOf(
            "Barrys Gold Blend Tea", "Nescafe Instant Coffee", "Cadbury Hot Chocolate", "McVities Digestives", "Jacobs Cream Crackers",
            "Oreo Cookies", "Haribo Starmix", "Wrigleys Chewing Gum", "Tayto Cheese Onion Crisps",
        ),
        "Aisle 5" to mutableListOf(
            "Heinz Tomato Ketchup", "Hellmanns Mayonnaise", "Colmans English Mustard", "Sarsons Malt Vinegar", "Crisp Sunflower Oil",
            "Filippo Berio Olive Oil", "Kikkoman Soy Sauce", "Bisto Gravy Granules", "Oxo Beef Stock Cubes",
        ),
        "Aisle 6" to mutableListOf(
            "Andrex Toilet Tissue", "Plenty Kitchen Roll", "Fairy Washing Up Liquid", "Persil Bio Capsules", "Comfort Fabric Softener",
            "Domestos Thick Bleach", "Duracell Batteries", "Bacofoil Kitchen Foil", "Brabantia Bin Liners",
        ),
        "Aisle 7" to mutableListOf(
            "Colgate Total Toothpaste", "Pantene Shampoo", "Dove Deodorant", "Pampers Nappies", "Johnsons Baby Wipes", "Whiskas Cat Food",
            "Pedigree Dog Food", "Nurofen Tablets", "Always Ultra Pads",
        ),
        "Freezers" to mutableListOf(
            "Birds Eye Garden Peas", "McCain Oven Chips", "Goodfellas Pepperoni Pizza", "HB Vanilla Ice Cream", "Birds Eye Fish Fingers",
            "Aunt Bessies Yorkshire Puddings",
        ),
        "Fridges" to mutableListOf(
            "Avonmore Fresh Milk", "Kerrygold Butter", "Cathedral City Cheddar", "Muller Strawberry Yogurt", "Avonmore Double Cream",
            "Large Free Range Eggs",
        ),
    )
    private val market = linkedMapOf(
        "Aisle 1" to mutableListOf("Avonmore Fresh Milk", "Brown Cornflour", "Weetabix"),
        "Aisle 2" to mutableListOf("Andrex Toilet Tissue", "Heinz Tomato Ketchup", "Nurofen Tablets"),
    )

    /** The words of twenty customers, and what they are after. */
    private val questions = listOf(
        "cornflour" to "Brown Cornflour", "loo roll" to "Andrex Toilet Tissue", "ketchup" to "Heinz Tomato Ketchup", "porridge" to "Flahavans Porridge Oats",
        "washing up liquid" to "Fairy Washing Up Liquid", "batteries" to "Duracell Batteries", "nappies" to "Pampers Nappies",
        "cat food" to "Whiskas Cat Food", "painkillers" to "Nurofen Tablets", "oven chips" to "McCain Oven Chips", "frozen peas" to "Birds Eye Garden Peas",
        "tin foil" to "Bacofoil Kitchen Foil", "bin bags" to "Brabantia Bin Liners", "gravy" to "Bisto Gravy Granules", "vanilla essence" to "Dr Oetker Vanilla Extract",
        "Weetabix" to "Weetabix", "tea bags" to "Barrys Gold Blend Tea", "ice cream" to "HB Vanilla Ice Cream", "eggs" to "Large Free Range Eggs", "soy sauce" to "Kikkoman Soy Sauce",
    )

    // --- mapping ----------------------------------------------------------------------------------------------------

    private val whole = object : OnScreen {
        override fun map(box: OcrBox) = Rect(box.left.toFloat(), box.top.toFloat(), box.right.toFloat(), box.bottom.toFloat())
        override fun shows(box: OcrBox) = true
    }
    private val noNetwork = object : ProductRepository {
        override suspend fun lookup(barcode: String): ProductResult = throw AssertionError("nobody tapped for it")
        override suspend fun swapCandidates(facts: ProductFacts, suits: (ProductFacts) -> Boolean) = emptyList<ProductFacts>()
    }

    private fun addShelves(saved: SavedStateHandle = SavedStateHandle()) = rig.start(
        ShelvesViewModel(rig.shopping, rig.aisles, rig.here, rig.map, noNetwork, { null }, saved, clock = { rig.now }, timeOfDay = { rig.now }),
    )

    private var views = 0

    /** No two views hold the phone in the same place. */
    private fun frame(labels: List<String>): OcrFrame = Page(width = 1700).also { page ->
        labels.forEachIndexed { i, name ->
            val left = 40 + views * 37 % 120 + i * 550
            val top = 100 + views * 91 % 500
            page.text(name, left, top, 26).text("£${1 + keyOf(name).length % 7}.${10 + name.sumOf { it.code } % 90}", left, top + 40, 80)
        }
    }.frame()

    private suspend fun ShelvesViewModel.see(labels: List<String>, millis: Long = 2_500) {
        rig.until("reading") { state.value.isReading }
        views++
        repeat((millis / 250).toInt()) {
            rig.now += 250
            onFrame(frame(labels), whole)
            delay(5)
        }
    }

    /** A tap does nothing while the one before is still at work, which takes longer on a busy computer. */
    private suspend fun ShelvesViewModel.goTo(aisle: String) {
        rig.until(aisle) {
            aisleActions.goTo(aisle)
            state.value.aisle.aisle?.name == aisle
        }
        delay(600)
    }

    private suspend fun ShelvesViewModel.walkAlong(labels: List<String>) {
        for (three in labels.chunked(3)) see(three)
        rig.now += 1_000
        onHidden()
        delay(100)
        if (state.value.aisle.question != null) staysHere()
        val aisle = state.value.aisle.aisle?.name
        val wanted = labels.map { misread.entries.find { (_, read) -> read == it }?.key ?: it }.toSet()
        fun missing() = wanted - state.value.finds.filterIsInstance<Find.Product>().filter { it.place == aisle }.map { it.name }.toSet()
        try {
            rig.until { missing().isEmpty() }
        } catch (_: AssertionError) {
            throw AssertionError("${missing()} not added in $aisle, but ${state.value.finds.map { it.place to (it as? Find.Product)?.name }}")
        }
    }

    /** Some of what stands here now was known from the aisle next door. */
    private suspend fun ShelvesViewModel.staysHere() {
        rig.until("the answer") {
            aisleActions.stillHere()
            state.value.aisle.question == null
        }
        delay(600)
    }

    /** What the camera makes of some labels every time. */
    private val misread = mapOf("Brown Cornflour" to "Brown Cornflcur")

    // --- asking -----------------------------------------------------------------------------------------------------

    private suspend fun <T> asking(ask: suspend FindViewModel.() -> T): T {
        val map = rig.shopping.activeTrip.map { it!!.store.id }.flatMapLatest { rig.map.traces(it) }.map { StoreMapper.build(it, rig.now) }
        val model = rig.start(FindViewModel(rig.shopping, rig.map, rig.aisles, map, SavedStateHandle()) { rig.now })
        return kotlinx.coroutines.coroutineScope {
            val watching = launch { model.state.collect() }
            rig.until("the search") { model.state.value.shelves == Shelves.THERE && model.state.value.aisles.isNotEmpty() }
            model.ask().also { watching.cancel() }
        }
    }

    private suspend fun FindViewModel.answers(words: String) = run {
        openAnew()
        type(words)
        rig.until("an answer to $words") { state.value.answered?.query == words }
        state.value.answered!!.answers!!
    }

    private val Found.places get() = listOf(place) + otherPlaces
    private fun Found.said() = "$name: ${places.map { "${if (it.mayHaveMoved) "was in " else ""}${it.aisle?.name}" }}${if (isOnlyClose) ", close" else ""}"

    private fun Map<String, List<String>>.aislesOf(name: String) = filterValues { name in it }.keys

    /** The customers of the day get the right aisle, said as something that is sure. */
    private suspend fun FindViewModel.serve(shop: Map<String, List<String>>, asked: List<Pair<String, String>> = questions) {
        for ((words, wanted) in asked) {
            val first = answers(words).found.firstOrNull() ?: throw AssertionError("nothing for $words")
            assertEquals("$words: ${first.said()}", wanted, first.name)
            assertTrue("$words: ${first.said()}", !first.isOnlyClose && !first.place.mayHaveMoved && first.place.aisle?.name in shop.aislesOf(wanted))
        }
    }

    /** Whatever is on any shelf is found by its name, and no place it is not in sounds sure. */
    private suspend fun FindViewModel.proveAll(shop: Map<String, List<String>>) {
        for (name in shop.values.flatten().distinct()) {
            val found = answers(name).found.find { it.name == name } ?: throw AssertionError("$name is lost")
            val where = shop.aislesOf(name)
            assertTrue("$name is in $where, not ${found.said()}", found.place.aisle?.name in where)
            for (place in found.places) if (place.aisle != null && place.aisle!!.name !in where) assertTrue("$name is in $where, not ${found.said()}", place.mayHaveMoved)
        }
    }

    private fun setClock(day: Int, hour: Int) {
        rig.now = LocalDateTime.of(2026, 12, day, hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    @Test fun `a week in a shop`() = rig.run {
        // Monday evening: the first map, over nine aisles.
        setClock(day = 7, hour = 19)
        val saved = SavedStateHandle()
        var vm = addShelves(saved)
        rig.until("the shop") { vm.state.value.page == ShelvesPage.WHICH_SHOP }
        vm.nameShop("Corner Shop")
        rig.until("the aisle") { vm.state.value.page == ShelvesPage.WHICH_AISLE }
        val shop = rig.shopping.activeTrip.first()!!.store.id
        var before = emptyList<String>()
        for ((aisle, names) in cornerShop) {
            vm.goTo(aisle)
            // The phone is still held up to the last shelf when "Next" is tapped.
            if (before.isNotEmpty()) vm.see(before, millis = 1_500)
            val labels = names.map { misread[it] ?: it }
            when (aisle) {
                "Aisle 2" -> {
                    for (three in labels.chunked(3)) vm.see(three)
                    rig.until("the cornflour") { vm.state.value.finds.any { it is Find.Product && it.name == "Brown Cornflcur" } }
                    val wrong = vm.state.value.finds.filterIsInstance<Find.Product>().single { it.name == "Brown Cornflcur" }
                    vm.changeName(ShelvesSheet.ChangeName(wrong.itemKey, wrong.aisleId, wrong.name), "Brown Cornflour")
                    rig.until("the right name") { vm.state.value.finds.any { it is Find.Product && it.name == "Brown Cornflour" } }
                    vm.see(labels.takeLast(3))
                }
                "Aisle 5" -> {
                    vm.see(labels.take(3))
                    vm.see(labels.drop(3).take(3), millis = 750)
                    vm.onHidden()
                    delay(100)
                    // Android closes the app in the middle of the shelf.
                    rig.now += 3 * 60_000
                    rig.restart()
                    vm = addShelves(saved)
                    rig.until("the same aisle") { vm.state.value.page == ShelvesPage.SHELVES && vm.state.value.aisle.aisle?.name == "Aisle 5" }
                    vm.walkAlong(labels.drop(3))
                }
                else -> vm.walkAlong(labels)
            }
            before = labels.takeLast(3)
        }
        vm.see(listOf("Fire Exit Notice"), millis = 4_000)
        rig.until("the notice") { vm.state.value.finds.any { it is Find.Product && it.name == "Fire Exit Notice" } }
        vm.takeBack(vm.state.value.finds.first { it is Find.Product && it.name == "Fire Exit Notice" })
        vm.onHidden()
        rig.until("everything") { rig.map.shelved(shop, 0).first().size == cornerShop.values.sumOf { it.size } }
        for (one in rig.map.shelved(shop, 0).first()) assertEquals(one.name, setOf(one.aisle?.name), cornerShop.aislesOf(one.name))

        // Tuesday: twenty customers.
        setClock(day = 8, hour = 11)
        asking {
            serve(cornerShop)
            proveAll(cornerShop)
            assertTrue(answers("swimming goggles").found.isEmpty())
            assertTrue("a guess is no sighting", answers("limes").found.all { it.isOnlyClose })
            assertTrue(answers("fire exit").found.isEmpty())
        }

        // Wednesday: an offer at the end of an aisle.
        setClock(day = 9, hour = 10)
        vm = addShelves()
        rig.until("the question, on another day") { vm.state.value.page == ShelvesPage.WHICH_AISLE }
        cornerShop["Offers"] = mutableListOf("Heinz Baked Beans", "Tayto Cheese Onion Crisps", "Andrex Toilet Tissue")
        vm.goTo("Offers")
        for (name in cornerShop.getValue("Offers")) vm.type(name)
        rig.until("the offers") { rig.map.shelved(shop, 0).first().count { it.aisle?.name == "Offers" } == 3 }
        asking {
            assertEquals(listOf("Offers", "Aisle 1"), answers("beans").found.first().places.map { it.aisle?.name })
            serve(cornerShop)
            proveAll(cornerShop)
        }

        // Thursday: a third of two aisles changes places, and someone walks along both again.
        setClock(day = 10, hour = 8)
        val three = cornerShop.getValue("Aisle 3")
        val four = cornerShop.getValue("Aisle 4")
        for (i in 0..2) three[i] = four[i].also { four[i] = three[i] }
        vm = addShelves()
        vm.goTo("Aisle 3")
        vm.see(three.take(3))
        rig.until("the question") { vm.state.value.aisle.question?.name == "Aisle 4" }
        vm.staysHere()
        vm.walkAlong(three)
        vm.goTo("Aisle 4")
        vm.walkAlong(four)
        asking {
            serve(cornerShop)
            proveAll(cornerShop)
        }

        // Friday: two trips with a list, the second without a tick, and another shop in between.
        setClock(day = 11, hour = 17)
        for (name in listOf("Milk", "Brown Cornflour", "Bread")) rig.shopping.addItem(name)
        for (item in rig.items().take(2)) {
            rig.now += 60_000
            rig.shopping.tick(item.id, 199)
        }
        rig.shopping.finishTrip(keepUnticked = true)
        rig.now += 3_600_000
        rig.shopping.finishTrip(keepUnticked = false)
        asking { proveAll(cornerShop) }
        val other = rig.shopping.addStore("Market")
        rig.shopping.switchStore(other)
        vm = addShelves()
        rig.until("the question, in another shop") { vm.state.value.page == ShelvesPage.WHICH_AISLE }
        for ((aisle, names) in market) {
            vm.goTo(aisle)
            vm.walkAlong(names)
        }
        asking {
            serve(market, questions.filter { (_, wanted) -> market.aislesOf(wanted).isNotEmpty() })
            proveAll(market)
            assertTrue("what the other shop has is not here", answers("batteries").found.isEmpty())
        }
        rig.shopping.switchStore(shop)
        rig.shopping.renameStore(shop, "Shop on the Corner")
        asking {
            serve(cornerShop)
            proveAll(cornerShop)
        }

        // Saturday: the offer is over.
        setClock(day = 12, hour = 9)
        asking {
            for (name in listOf("Heinz Baked Beans", "Andrex Toilet Tissue")) {
                val found = answers(name).found.first { it.name == name }
                choose(found.itemKeys)
                rig.until("the product") { state.value.chosen?.found?.name == name }
                takeOut(found, found.places.single { it.aisle?.name == "Offers" }.aisle)
                rig.until("it is taken out") { state.value.chosen?.taken?.size == 1 && state.value.chosen?.places?.none { it.aisle?.name == "Offers" } == true }
                if (name == "Andrex Toilet Tissue") {
                    putBack(state.value.chosen!!.taken.single())
                    rig.until("it is back") { state.value.chosen?.found?.places?.any { it.aisle?.name == "Offers" } == true }
                }
                closeChosen()
            }
        }
        cornerShop.getValue("Offers") -= "Heinz Baked Beans"
        asking { proveAll(cornerShop) }
        val offers = rig.aisles.aisles(shop).first().single { it.name == "Offers" }
        rig.aisles.removeAisle(offers.id)
        cornerShop -= "Offers"
        asking {
            assertNull(state.value.aisles.find { it.aisle.name == "Offers" })
            serve(cornerShop)
            proveAll(cornerShop)
        }
    }
}
