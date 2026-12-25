package app.aisle.ui.map

import app.aisle.core.map.Aisle
import app.aisle.core.map.Sighting
import app.aisle.core.map.SightingSource
import app.aisle.core.map.StoreMapper
import app.aisle.core.map.TripTrace
import app.aisle.core.walk.FloorPlan
import app.aisle.core.walk.FloorPlanner
import app.aisle.core.walk.WalkPoint
import app.aisle.data.ActiveTrip
import app.aisle.data.ListItem
import app.aisle.data.Store
import app.aisle.data.Walk
import app.aisle.data.keyOf
import app.aisle.walk.SectionFinder
import app.aisle.walk.SectionVisits
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/** A stretch of shelf in a made-up shop, with where it stands in metres from the corner by the door. */
internal class Shelf(val x: Double, val y: Double, val products: List<String>, val aisle: Aisle? = null)

/** Trips through a made-up shop, as the app would have stored them, drawn by the real mapper and planner. */
internal class MadeUpShop(val shelves: List<Shelf>, private val nowMillis: Long = NOW) {
    val traces = mutableListOf<TripTrace>()
    val walks = mutableListOf<Walk>()

    /**
     * One trip past [stops], numbers of shelves in the order they were visited. Reads some of the products on each, and
     * walks the aisles between them at right angles. The last trip ends now.
     */
    fun trip(weeksAgo: Int, stops: List<Int>, seed: Int = weeksAgo, isTracked: Boolean = true) = apply {
        val random = Random(seed)
        val startedAt = nowMillis - weeksAgo * WEEK - if (weeksAgo == 0) 4 * 60_000L else 0
        val turn = random.nextDouble(0.0, 2 * Math.PI)
        var now = startedAt
        var x = 0.0
        var y = 0.0
        val path = mutableListOf(WalkPoint(now, 0.0, 0.0, 0.0))
        val sightings = mutableListOf<Sighting>()

        fun look(shelf: Shelf) {
            val view = nowMillis / 1000 * (weeksAgo + 1) + sightings.size
            val read = shelf.products.shuffled(random).take(random.nextInt(3, 6)).sortedBy { shelf.products.indexOf(it) }
            for (name in read) sightings += Sighting(keyOf(name), name, 80L + abs(name.hashCode()) % 60 * 5, now, SightingSource.SHELF, view, shelf.aisle)
            now += 10_000
        }

        fun go(dx: Double, dy: Double) {
            val metres = hypot(dx, dy)
            val steps = (metres / 0.65).toInt() + 1
            if (metres > 0.05) repeat(steps) {
                now += 540
                val heading = kotlin.math.atan2(dy, dx) + turn + random.nextDouble(-0.2, 0.2)
                x += metres / steps * cos(heading)
                y += metres / steps * sin(heading)
                path += WalkPoint(now, x, y, path.size * 0.05)
            }
        }

        look(shelves[stops.first()])
        for ((from, to) in stops.map(shelves::get).zipWithNext()) {
            val crossing = if (from.x == to.x) from.y else if (from.y + to.y > DEPTH) DEPTH else 0.0
            go(0.0, crossing - from.y)
            go(to.x - from.x, 0.0)
            go(0.0, to.y - crossing)
            look(to)
        }
        traces += TripTrace(startedAt, sightings)
        if (isTracked) walks += Walk(walks.size + 1L, startedAt, path)
    }

    fun state(list: List<ListItem> = emptyList()): MapState.Ready {
        val finder = SectionFinder(StoreMapper.build(traces, nowMillis))
        return readyMap(ActiveTrip(1, Store(1, "Corner Shop"), list), finder, nowMillis)
    }

    /** With the trip that is going on now left out of the plan, as in the app. */
    fun withShape(state: MapState.Ready, tracking: Tracking = Tracking.RUNNING): MapState.Ready {
        val finder = SectionFinder(state.map)
        val finished = walks.filter { it.startedAtMillis < nowMillis - WEEK / 2 }
        val plan = FloorPlanner.plan(finished.map { SectionVisits.of(it, traces, finder) })
        val live = walks.find { it !in finished }
        val here = if (plan is FloorPlan.Ready && live != null) FloorPlanner.locate(plan, SectionVisits.of(live, traces, finder)) else null
        return state.copy(view = MapView.SHAPE, shape = Shape(plan, here, tracking))
    }

    companion object {
        /** A Saturday in December, late in the morning. */
        const val NOW = 1_797_678_000_000L
        const val WEEK = 7 * 86_400_000L
        const val DEPTH = 16.0

        fun item(id: Long, name: String, isPicked: Boolean = false, quantity: Int = 1) =
            ListItem(id, name, keyOf(name), quantity, null, null, false, if (isPicked) NOW - 60_000 else null, id, null)

        val list = listOf(
            item(1, "Bananas", isPicked = true),
            item(2, "Custard"),
            item(3, "Sherry trifle", quantity = 2),
            item(4, "Semi-skimmed milk", isPicked = true),
            item(5, "Baked beans"),
            item(6, "Oven chips"),
            item(7, "Washing-up liquid"),
            item(8, "Kitchen roll"),
            item(9, "Bleach"),
            item(10, "Veda"),
            item(11, "Nappies"),
        )

        /** Six aisles with the door in the bottom left corner, walked up and down. */
        val shelves = listOf(
            Shelf(2.0, 3.0, listOf("Bananas", "Gala apples", "Red grapes", "Strawberries", "Satsumas", "Lemons")),
            Shelf(2.0, 8.0, listOf("Carrots", "Broccoli", "Baby potatoes", "Red onions", "Mushrooms", "Courgettes")),
            Shelf(2.0, 13.5, listOf("Soda farls", "Potato bread", "Wheaten bread", "Pancakes", "Sourdough loaf")),
            Shelf(6.5, 14.0, listOf("Turkey fillet", "Steak mince", "Pork chops", "Chicken thighs", "Pork sausages")),
            Shelf(6.5, 8.5, listOf("Cooked ham", "Salami", "Corned beef", "Sliced turkey")),
            Shelf(6.5, 3.0, listOf("Semi-skimmed milk", "Whole milk", "Oat milk", "Buttermilk")),
            Shelf(11.0, 2.5, listOf("Avonmore custard", "Sherry trifle", "Strawberry yogurt", "Greek style yogurt", "Chocolate mousse")),
            Shelf(11.0, 7.5, listOf("Mature cheddar", "Mozzarella", "Cheese slices", "Grated cheese", "Slightly salted butter")),
            Shelf(11.0, 13.0, listOf("Garden peas frozen", "Oven chips", "Fish fingers", "Margherita pizza", "Vanilla ice cream")),
            Shelf(15.5, 13.5, listOf("Baked beans", "Chopped tomatoes", "Tomato soup", "Sweetcorn", "Tuna chunks")),
            Shelf(15.5, 8.0, listOf("Spaghetti", "Penne pasta", "Basmati rice", "Egg noodles")),
            Shelf(15.5, 2.5, listOf("Cheese and onion crisps", "Tortilla chips", "Salted popcorn", "Prawn cocktail crisps")),
            Shelf(20.0, 3.0, listOf("Chocolate digestives", "Rich tea biscuits", "Custard creams", "Milk chocolate")),
            Shelf(20.0, 8.5, listOf("Diet cola", "Lemonade", "Orange juice", "Sparkling water")),
            Shelf(20.0, 14.0, listOf("Washing-up liquid", "Kitchen roll", "Toilet roll", "Bleach", "Bin bags")),
        )

        fun afterOneTrip() = MadeUpShop(shelves).trip(0, listOf(0, 1, 3, 5, 6, 9))

        /** Not every trip passes everything, and the pasta has not been seen since the first weeks. */
        fun afterEightTrips() = MadeUpShop(shelves)
            .trip(7, listOf(0, 1, 2, 3, 5, 6, 8, 10, 11, 14))
            .trip(6, listOf(0, 2, 3, 4, 5, 6, 7, 9, 10, 12, 13))
            .trip(5, listOf(0, 1, 2, 4, 5, 7, 8, 9, 11, 13, 14))
            .trip(4, listOf(0, 1, 3, 5, 6, 8, 9, 11, 12, 14))
            .trip(3, listOf(0, 2, 3, 4, 5, 6, 7, 8, 9, 11, 12, 13, 14))
            .trip(2, listOf(0, 1, 2, 3, 5, 6, 8, 9, 11, 13, 14))
            .trip(1, listOf(0, 1, 2, 4, 5, 6, 7, 9, 11, 12, 14))
            .trip(0, listOf(0, 1, 5))

        val aisles = listOf("Aisle 1", "Aisle 2", "Aisle 3", "Aisle 4", "Aisle 5", "Freezers").mapIndexed { i, name -> Aisle(i + 1L, name) }

        private val inAisles = shelves.map { shelf ->
            val aisle = if ("Oven chips" in shelf.products) aisles.last() else aisles[((shelf.x - 2) / 4.5).toInt()]
            Shelf(shelf.x, shelf.y, shelf.products, aisle)
        }

        /** Someone went round with the camera twice and said each time which aisle it was. The pasta has not been seen since the first time. */
        fun withAisles() = MadeUpShop(inAisles).trip(6, inAisles.indices.toList()).trip(1, inAisles.indices - 10).trip(0, listOf(0, 1, 5))

        /** Forty sections and sixty trips. */
        fun big() = MadeUpShop(
            manyShelves.mapIndexed { i, products ->
                val aisle = i / 5
                val along = i % 5
                Shelf(2.0 + 4 * aisle, 1.5 + 3.2 * if (aisle % 2 == 0) along else 4 - along, products.split(", "))
            },
        ).also { shop ->
            val random = Random(3)
            for (weeks in 59 downTo 1) shop.trip(weeks, manyShelves.indices.filter { random.nextDouble() < 0.6 })
            shop.trip(0, listOf(0, 2, 3, 7, 11, 12))
        }

        /** More sections than the mapper makes of [big]: the same shop a few times over, as one very long route. */
        fun forty(): MapState.Ready {
            val finder = SectionFinder(big().state().map)
            val sections = List(40) { i -> finder.map.sections[i % finder.map.sections.size].let { it.copy(id = "${it.id} $i") } }
            val map = finder.map.copy(sections = sections, lastHere = sections[1].id)
            return readyMap(ActiveTrip(1, Store(1, "Corner Shop"), emptyList()), SectionFinder(map), NOW)
        }

        private val manyShelves = """
            Bananas, Gala apples, Red grapes, Strawberries
            Carrots, Broccoli, Baby potatoes, Parsnips
            Iceberg lettuce, Cucumber, Vine tomatoes, Spring onions
            Soda farls, Potato bread, Wheaten bread, Sourdough loaf
            Burger buns, Bagels, Tortilla wraps, Pitta bread
            Croissants, Doughnuts, Blueberry muffins, Flapjacks
            Steak mince, Pork chops, Chicken thighs, Turkey fillet
            Back bacon, Pork sausages, Black pudding, Gammon steaks
            Cooked ham, Salami, Corned beef, Pastrami
            Salmon fillets, Smoked haddock, King prawns, Kippers
            Semi-skimmed milk, Whole milk, Oat milk, Buttermilk
            Mature cheddar, Mozzarella, Cheese slices, Halloumi
            Strawberry yogurt, Greek style yogurt, Fromage frais, Skyr
            Sherry trifle, Chocolate mousse, Cheesecake, Rice pudding
            Double cream, Avonmore custard, Creme fraiche, Single cream
            Slightly salted butter, Dairygold spread, Margarine, Lurpak
            Free range eggs, Large eggs, Medium eggs, Mixed eggs
            Vanilla ice cream, Choc ices, Ice lollies, Cornetto
            Margherita pizza, Pepperoni pizza, Frozen pizza, Mini pizza
            Oven chips, Hash browns, Potato waffles, Potato croquettes
            Frozen peas, Petit pois, Frozen vegetables, Mixed vegetables frozen
            Fish fingers, Breaded cod, Battered haddock, Fish cakes
            Tomato soup, Chicken soup, Vegetable soup, Mushroom soup
            Baked beans, Kidney beans, Chickpeas, Sweetcorn
            Chopped tomatoes, Plum tomatoes, Passata, Tomato puree
            Spaghetti, Penne pasta, Fusilli, Lasagne sheets
            Basmati rice, Long grain rice, Microwave rice, Risotto rice
            Egg noodles, Pot noodle, Super noodles, Rice noodles
            Olive oil, Sunflower oil, Rapeseed oil, Vegetable oil
            Ketchup, Mayonnaise, Brown sauce, Salad cream
            Weetabix, Corn flakes, Porridge oats, Granola
            Strawberry jam, Marmalade, Peanut butter, Honey
            Cheese and onion crisps, Tortilla chips, Salted popcorn, Prawn cocktail crisps
            Chocolate digestives, Rich tea biscuits, Custard creams, Shortbread
            Milk chocolate, Dark chocolate, Maltesers, Twix
            Tea bags, Instant coffee, Ground coffee, Hot chocolate
            Diet cola, Lemonade, Pepsi, Irn bru
            Orange juice, Apple juice, Orange squash, Blackcurrant cordial
            Washing powder, Fabric softener, Stain remover, Washing capsules
            Toilet roll, Kitchen roll, Tissues, Paper towels
        """.trim().lines().map { it.trim() }
    }
}
