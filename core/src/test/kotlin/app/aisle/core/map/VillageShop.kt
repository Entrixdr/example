package app.aisle.core.map

import app.aisle.core.itemKey
import kotlin.random.Random

/** One stretch of shelving, its goods in the order they stand, and what a shopper calls them on a list. */
internal class Bay(val name: String, goods: String, listNames: String) {
    val goods = goods.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    val listNames = listNames.split(',').map { it.trim() }.filter { it.isNotEmpty() }
}

/**
 * A small independent supermarket, walked in this order: fruit and veg, bakery, butcher and deli counters, two aisles, a freezer,
 * a wall of glass-door fridges, and drink by the till.
 */
internal object VillageShop {
    val FRUIT = Bay(
        "fruit",
        "Pink Lady Apples 4 Pack, Granny Smith Apples 6 Pack, Bananas 5 Pack, Easy Peelers 600g, Conference Pears 610g, " +
            "Strawberries 400g, Blueberries 150g, Raspberries 150g, Seedless Grapes 500g, Lemons 4 Pack, Large Mango, Plums 400g",
        "bananas, apples, grapes, strawberries, lemons",
    )
    val VEG = Bay(
        "veg",
        "Maris Piper Potatoes 2.5kg, Comber Potatoes 2kg, Carrots 1kg, Broccoli 350g, Cauliflower Each, Brown Onions 1kg, " +
            "Mixed Peppers 3 Pack, Cherry Tomatoes 250g, Iceberg Lettuce, Cucumber Each, Baby Spinach 200g, Closed Cup Mushrooms 300g, " +
            "Scallions Bunch, Savoy Cabbage",
        "potatoes, onions, carrots, broccoli, mushrooms, scallions, tomatoes",
    )
    val BAKERY = Bay(
        "bakery",
        "Soda Farls 4 Pack, Potato Bread 6 Pack, Wheaten Bread 400g, Pancakes 6 Pack, Fruit Scones 4 Pack, Barmbrack, " +
            "Veda Malt Loaf, Belfast Baps 2 Pack, Gravy Rings 4 Pack, Fresh Cream Eclairs 2 Pack, Apple Tart, Caramel Squares",
        "soda farls, potato bread, scones, wheaten bread",
    )
    val BUTCHER = Bay(
        "butcher",
        "Turkey Fillet, Chicken Fillets 4 Pack, Stuffed Chicken Breast, Steak Mince 500g, Diced Beef, Sirloin Steak, Rib Roast, " +
            "Beef Burgers 4 Pack, Vegetable Roll 454g, Pork Sausages 454g, Dry Cured Back Bacon, Pork Chops, Lamb Chops",
        "mince, chicken fillets, sausages, bacon, steak",
    )
    val DELI = Bay(
        "deli",
        "Honey Roast Ham, Cooked Turkey Slices, Corned Beef Slices, Coleslaw 250g, Potato Salad 250g, Pasta Salad 250g, " +
            "Egg Mayonnaise 200g, Houmous 200g, Chicken Liver Pate, Cocktail Sausages 20s, Scotch Egg 2 Pack, Stuffing Balls",
        "ham, coleslaw, houmous",
    )
    val BREAD = Bay(
        "bread",
        "Hovis Soft White 800g, Hovis Granary 400g, Irwins Nutty Krust 800g, Brennans Wholemeal 800g, Kingsmill 50/50 Medium 800g, " +
            "Warburtons Toastie 800g, Warburtons Crumpets 6 Pack, New York Bakery Bagels 5 Pack, Mission Deli Wraps 8 Pack, " +
            "Burger Buns 6 Pack, Brioche Rolls 8 Pack",
        "bread, wraps, bagels",
    )
    val CEREAL = Bay(
        "cereal",
        "Kelloggs Corn Flakes 450g, Kelloggs Krave 410g, Coco Pops 480g, Rice Krispies 430g, Crunchy Nut 460g, Weetabix 24 Pack, " +
            "Shreddies 460g, Flahavans Porridge Oats 1kg, Jordans Country Crisp 500g, Dorset Simply Nutty Muesli 560g, Alpen Original 550g",
        "weetabix, porridge oats, cornflakes",
    )
    val SPREADS = Bay(
        "spreads",
        "Bonne Maman Strawberry Conserve 370g, Hartleys Raspberry Jam 340g, Nutella 350g, Sun Pat Crunchy Peanut Butter 400g, " +
            "Marmite 250g, Robertsons Golden Shred Marmalade 454g, Fruitfield Old Time Marmalade 454g, Rowse Clear Honey 340g, " +
            "Lotus Biscoff Spread 400g, Lemon Curd 320g",
        "jam, peanut butter, honey",
    )
    val TEA = Bay(
        "tea and coffee",
        "Punjana Tea Bags 80s, Nambarrie Tea Bags 80s, Thompsons Everyday Tea 80s, PG Tips 160s, Twinings Earl Grey 50s, " +
            "Nescafe Gold Blend 95g, Kenco Smooth 100g, Nescafe Azera 90g, Douwe Egberts Pure Gold 95g, Cadbury Drinking Chocolate 250g, " +
            "Options White Hot Chocolate",
        "tea bags, coffee, hot chocolate",
    )
    val BISCUITS = Bay(
        "biscuits",
        "McVities Digestives 400g, McVities Chocolate Hobnobs 262g, McVities Rich Tea 300g, Jacobs Cream Crackers 300g, " +
            "Tunnocks Caramel Wafers 4 Pack, Jammie Dodgers 140g, Oreo Original 154g, Foxs Crunch Creams 230g, Maryland Cookies 200g, " +
            "Penguin 7 Pack, Nairns Rough Oatcakes 291g",
        "digestives, cream crackers, biscuits",
    )
    val TINS = Bay(
        "tins",
        "Heinz Baked Beans 415g, Branston Baked Beans 410g, Batchelors Mushy Peas 300g, Red Kidney Beans in Water 400g, " +
            "Green Giant Sweetcorn 198g, Napolina Chopped Tomatoes 400g, John West Tuna Chunks in Brine 4 Pack, Heinz Cream of Tomato Soup 400g, " +
            "Baxters Lentil Soup 400g, Erin Chicken Noodle Soup, Princes Corned Beef 340g, Del Monte Peach Slices in Juice 415g",
        "baked beans, tuna, chopped tomatoes, tomato soup",
    )
    val PASTA = Bay(
        "pasta and rice",
        "Napolina Spaghetti 500g, Napolina Penne 500g, Roma Fusilli 500g, Bens Original Long Grain Rice 500g, Tilda Basmati Rice 1kg, " +
            "Tilda Microwave Pilau Rice 250g, Sharwoods Egg Noodles 226g, Batchelors Super Noodles BBQ Beef, Pot Noodle Chicken & Mushroom, " +
            "Ainsley Harriott Couscous 100g",
        "pasta, rice, noodles",
    )
    val SAUCES = Bay(
        "sauces",
        "Dolmio Bolognese Original 500g, Loyd Grossman Tomato & Basil 350g, Homepride Curry Sauce 500g, Pataks Tikka Masala 450g, " +
            "Heinz Tomato Ketchup 460g, HP Sauce 450g, YR Sauce 250g, Hellmanns Mayonnaise 400ml, Colmans English Mustard 100g, " +
            "Blue Dragon Soy Sauce 150ml, Ballymaloe Relish 310g, Bisto Gravy Granules 170g",
        "ketchup, mayonnaise, gravy granules, curry sauce",
    )
    val BAKING = Bay(
        "baking",
        "Neills Plain Flour 1.5kg, Neills Self Raising Flour 1.5kg, Tate & Lyle Granulated Sugar 1kg, Tate & Lyle Icing Sugar 500g, " +
            "Dr Oetker Baking Powder 170g, Bournville Cocoa 250g, Betty Crocker Vanilla Cake Mix 425g, Crisp N Dry Vegetable Oil 1L, " +
            "Filippo Berio Olive Oil 500ml, Saxa Table Salt 750g, Schwartz Paprika 40g",
        "sugar, flour, olive oil",
    )
    val CRISPS = Bay(
        "crisps",
        "Tayto Cheese & Onion 6 Pack, Tayto Salt & Vinegar 6 Pack, Walkers Ready Salted 6 Pack, Hunky Dorys Buffalo 135g, " +
            "Quavers 6 Pack, Hula Hoops 6 Pack, Monster Munch Pickled Onion 6 Pack, McCoys Flame Grilled Steak 6 Pack, " +
            "Doritos Chilli Heatwave 180g, Pringles Sour Cream & Onion 165g, Kettle Chips Sea Salt 130g, KP Salted Peanuts 250g",
        "crisps, tayto, pringles, peanuts",
    )
    val CHOCOLATE = Bay(
        "chocolate",
        "Cadbury Dairy Milk 180g, Cadbury Wispa 4 Pack, Galaxy Milk Chocolate 100g, Mars Bar 4 Pack, Maltesers 102g, " +
            "Lindt Lindor Milk 200g, Aero Peppermint 90g, Haribo Starmix 140g, Rowntrees Fruit Pastilles 143g, Maynards Wine Gums 130g, Polo Mints 4 Pack",
        "milk chocolate, maltesers, sweets",
    )
    val FIZZY = Bay(
        "fizzy drinks",
        "Coca Cola 2L, Coca Cola Zero Sugar 2L, Diet Coke 8 Pack, Pepsi Max 2L, Fanta Orange 2L, 7up Free 2L, Club Lemon 2L, " +
            "Maine Brown Lemonade 1L, Lucozade Energy Orange 900ml, Red Bull 250ml",
        "coke, lemonade, pepsi max",
    )
    val SQUASH = Bay(
        "squash and water",
        "MiWadi Orange 1L, Robinsons Summer Fruits 1L, Robinsons Barley Water Lemon 850ml, Ribena Blackcurrant 850ml, Vimto 725ml, " +
            "Capri Sun Orange 8 Pack, Volvic Touch of Fruit 1.5L, Ballygowan Still Water 6 Pack, Deep RiverRock Water 2L",
        "squash, water",
    )
    val CLEANING = Bay(
        "cleaning",
        "Andrex Toilet Roll 9 Pack, Cushelle Toilet Roll 9 Pack, Plenty Kitchen Roll 2 Pack, Bacofoil Tin Foil 10m, Fairy Washing Up Liquid 433ml, " +
            "Finish Dishwasher Tablets 30s, Persil Bio Capsules 24s, Ariel All in 1 Pods 19s, Comfort Fabric Softener 1.2L, " +
            "Domestos Bleach 750ml, Dettol Surface Spray 750ml, Black Bin Bags 20s",
        "toilet roll, kitchen roll, washing up liquid, bin bags",
    )
    val TOILETRIES = Bay(
        "toiletries",
        "Colgate Total Toothpaste 75ml, Listerine Mouthwash 500ml, Head & Shoulders Shampoo 250ml, Pantene Conditioner 200ml, " +
            "Dove Deodorant 150ml, Radox Shower Gel 225ml, Imperial Leather Soap 4 Pack, Gillette Blue Razors 5 Pack, " +
            "Pampers Baby Dry Nappies 44s, Johnsons Baby Wipes 56s",
        "toothpaste, shampoo, shower gel",
    )
    val PETS = Bay(
        "pets",
        "Pedigree Dog Food 6 Pack, Bakers Dog Food 1.1kg, Winalot Shapes 800g, Whiskas Cat Food 12 Pack, Felix As Good As It Looks 12 Pack, " +
            "Dreamies Chicken 60g, Catsan Cat Litter 10L",
        "dog food, cat food",
    )
    val FREEZER = Bay(
        "freezer",
        "Birds Eye Fish Fingers 10 Pack, Donegal Catch Haddock 4 Pack, Birds Eye Potato Waffles 10 Pack, McCain Home Chips 1.5kg, " +
            "Aunt Bessies Yorkshire Puddings 12 Pack, Goodfellas Pepperoni Pizza 332g, Chicago Town Cheese Pizza 2 Pack, Green Isle Garden Peas 450g, " +
            "Frozen Mixed Vegetables 1kg, Magnum Classic 4 Pack, Carte Dor Vanilla Ice Cream 1L, Viennetta 650ml",
        "fish fingers, frozen peas, pizza, ice cream",
    )
    val MILK = Bay(
        "milk",
        "Dale Farm Whole Milk 2L, Dale Farm Semi Skimmed Milk 2L, Dale Farm Semi Skimmed Milk 1L, Avonmore Super Milk 1L, Cravendale Skimmed Milk 1L, " +
            "Buttermilk 500ml, Alpro Oat Unsweetened 1L, Alpro Almond Unsweetened 1L, Tropicana Smooth Orange Juice 900ml, " +
            "Innocent Apple Juice 900ml, Innocent Strawberry Smoothie 750ml",
        "milk, orange juice",
    )
    val CHEESE = Bay(
        "butter and cheese",
        "Lurpak Spreadable 400g, Kerrygold Butter 227g, Dromona Butter 227g, Flora Original 450g, Free Range Eggs 6 Pack, Coleraine Mature Cheddar 350g, " +
            "Cathedral City Mature Cheddar 350g, Dromona Mild Cheddar 200g, Philadelphia Original 165g, Galbani Mozzarella 125g, " +
            "Cheestrings 8 Pack, Mini Babybel 6 Pack",
        "butter, cheese, eggs, mozzarella",
    )
    val YOGURT = Bay(
        "yogurts",
        "Muller Corner Strawberry 130g, Muller Corner Vanilla 124g, Muller Light Toffee 160g, Activia Strawberry 4 Pack, Alpro Vanilla 500g, " +
            "Alpro Plain 500g, Clandeboye Greek Yoghurt 450g, Clandeboye Honey Yoghurt 450g, Yeo Valley Natural Yogurt 450g, Onken Natural Yogurt 450g, " +
            "Petits Filous 6 Pack, Frubes Strawberry 9 Pack, Fage Total 450g",
        "yogurts, natural yogurt, frubes",
    )
    val CREAM = Bay(
        "creams",
        "Avonmore Fresh Cream 250ml, Avonmore Whipping Cream 250ml, Avonmore Pouring Cream 250ml, Dale Farm Double Cream 250ml, " +
            "Elmlea Double 270ml, Dale Farm Sour Cream 150ml, Creme Fraiche 200ml, Avonmore Custard 500g, Ambrosia Fresh Custard 500g",
        "cream, custard",
    )
    val DESSERT = Bay(
        "desserts",
        "Cadbury Pots of Joy 4 Pack, Gu Chocolate Ganache 2 Pack, Muller Rice Original 170g, Creme Caramel 4 Pack, Tiramisu 2 Pack, " +
            "New York Cheesecake 2 Pack, Chocolate Profiteroles, Panna Cotta 2 Pack, Strawberry Trifle 3 Pack, Raspberry Trifle 600g, Sherry Trifle 600g, " +
            "Black Forest Trifle 600g",
        "trifle, cheesecake",
    )
    val WINE = Bay(
        "wine and beer",
        "Harp Lager 4 Pack, Guinness Draught 4 Pack, Rockshore Lager 6 Pack, Magners Irish Cider 4 Pack, Blossom Hill White Wine 75cl, " +
            "Casillero del Diablo Merlot 75cl, Yellow Tail Shiraz 75cl, Prosecco 75cl, Gordons Gin 70cl, Smirnoff Vodka 70cl",
        "wine, prosecco, lager",
    )

    val SEASONAL = listOf(
        Bay(
            "christmas stand",
            "Luxury Mince Pies 6 Pack, Christmas Pudding 454g, Cadbury Roses 550g, Quality Street 600g, Terrys Chocolate Orange 157g, Cranberry Sauce 250g, Selection Box",
            "",
        ),
        Bay(
            "easter stand",
            "Cadbury Creme Egg 5 Pack, Lindt Gold Bunny 100g, Hot Cross Buns 4 Pack, Mini Eggs 80g, Galaxy Easter Egg, Kinder Surprise 3 Pack",
            "",
        ),
        Bay(
            "barbecue stand",
            "Disposable BBQ, Restaurant Grade Charcoal 5kg, Firelighters 24s, Paper Plates 20s, Nivea Sun Cream 200ml, Marshmallows 150g",
            "",
        ),
    )

    val OPENING_LAYOUT = listOf(
        FRUIT, VEG, BAKERY, BUTCHER, DELI, BREAD, CEREAL, SPREADS, TEA, BISCUITS, TINS, PASTA, SAUCES, BAKING, CRISPS, CHOCOLATE, FIZZY,
        SQUASH, CLEANING, TOILETRIES, PETS, FREEZER, MILK, CHEESE, YOGURT, CREAM, DESSERT, WINE,
    )

    /** Crisps, chocolate and fizzy drinks come forward; bread moves to the far end of the aisles; tea swaps with tins. */
    val NEW_LAYOUT = listOf(
        FRUIT, VEG, BAKERY, BUTCHER, DELI, CRISPS, CHOCOLATE, FIZZY, CEREAL, SPREADS, TINS, BISCUITS, TEA, PASTA, SAUCES, BAKING,
        SQUASH, CLEANING, TOILETRIES, PETS, BREAD, FREEZER, MILK, CHEESE, YOGURT, CREAM, DESSERT, WINE,
    )
    val MOVED = setOf(CRISPS, CHOCOLATE, FIZZY, TINS, TEA, BREAD)

    val STAPLES = listOf(
        "milk", "bread", "bananas", "potatoes", "mince", "chicken fillets", "ham", "butter", "cheese", "eggs", "yogurts", "tea bags", "weetabix",
        "crisps", "digestives", "baked beans", "pasta", "toilet roll", "soda farls", "custard", "onions", "coke", "ketchup", "fish fingers", "grapes",
    )
}

/** What a shopper does with the phone. */
internal class Habits(
    val views: IntRange = 3..7,
    val listed: IntRange = 8..18,
    val secondAngle: Double = 0.4,
    val stray: Double = 0.15,
    val garbled: Double = 0.15,
    val reversed: Double = 0.15,
    val produceTwice: Double = 0.3,
    val forgetful: Double = 0.15,
    val registerBurst: Double = 0.2,
)

/** Walks [VillageShop] once a week and remembers what each reading really was, and where everything really stood. */
internal class VillageShopper(
    seed: Int,
    private val habits: Habits = Habits(),
    private val relaidAfter: Int = Int.MAX_VALUE,
    private val seasonal: Boolean = true,
) {
    private val random = Random(seed)
    private val tags = TagReader(random, habits.garbled)
    private val meant = HashMap<String, MutableSet<String>>()
    private var views = 0L

    /** The real shelf of every product and list name, as of the newest trip. */
    var truth: List<Bay> = layout(0)
        private set
    val trips = ArrayList<TripTrace>()
    val seenShelves = HashSet<Bay>()
    val reversedTrips = ArrayList<Int>()

    val now get() = trips.last().let { trip -> (trip.sightings.lastOrNull()?.atMillis ?: trip.startedAtMillis) + 20 * MINUTE }

    fun meaningOf(readingKey: String): Set<String> = meant[readingKey].orEmpty()

    fun shelfOf(product: String): Bay? = truth.firstOrNull { product in it.goods || product in it.listNames }

    /** The seasonal stand changes and moves every third trip: by the door, at an aisle's end, by the till. */
    private fun layout(trip: Int): List<Bay> {
        val standing = if (trip < relaidAfter) VillageShop.OPENING_LAYOUT else VillageShop.NEW_LAYOUT
        if (!seasonal) return standing
        val stand = VillageShop.SEASONAL[trip / 3 % VillageShop.SEASONAL.size]
        val at = listOf(0, 14, standing.size)[trip / 3 % 3]
        return standing.toMutableList().apply { add(at, stand) }
    }

    fun shop(times: Int = 1): VillageShopper {
        repeat(times) { trips += walk(trips.size) }
        return this
    }

    private fun walk(number: Int): TripTrace {
        truth = layout(number)
        val start = 19_000 * DAY + number * 7 * DAY + random.nextLong(6 * HOUR)
        val sightings = ArrayList<Sighting>()
        var at = start

        fun see(product: String, reading: String, source: SightingSource, view: Long?) {
            val key = itemKey(reading)
            meant.getOrPut(key) { LinkedHashSet() } += product
            truth.firstOrNull { product in it.goods || product in it.listNames }?.let(seenShelves::add)
            sightings += Sighting(key, reading, if (source == SightingSource.SHELF) 50L + random.nextLong(600) else null, at, source, view)
        }

        val wanted = wantedProducts()
        val stops = route(wanted)
        val viewed = stops.indices.shuffled(random).take(random.nextInt(habits.views.first, habits.views.last + 1)).toSet()
        val late = ArrayList<String>()
        for ((index, stop) in stops.withIndex()) {
            val (shelf, items) = stop
            at += 25 * SECOND + random.nextLong(100 * SECOND)
            if (index in viewed) {
                val position = shelf.goods.indexOf(items.first()).takeIf { it >= 0 } ?: random.nextInt(shelf.goods.size)
                var from = lookAt(shelf, position, ::see)
                if (random.nextDouble() < habits.secondAngle) {
                    at += 4 * SECOND + random.nextLong(10 * SECOND)
                    from += if (random.nextBoolean()) 3 else -3
                    lookAt(shelf, (from + 2).coerceIn(0, shelf.goods.size - 1), ::see)
                }
            }
            for (item in items) {
                at += 5 * SECOND + random.nextLong(20 * SECOND)
                when {
                    random.nextDouble() < habits.forgetful -> late += item
                    item in shelf.goods && random.nextInt(4) == 0 -> see(item, item, SightingSource.PRODUCT_SCAN, null)
                    else -> see(item, item, SightingSource.PICKED_UP, null)
                }
            }
            if (late.isNotEmpty() && random.nextInt(3) == 0) {
                at += 20 * SECOND
                see(late.first(), late.removeAt(0), SightingSource.PICKED_UP, null)
            }
        }
        at += 2 * MINUTE
        val burst = late + if (random.nextDouble() < habits.registerBurst) VillageShop.STAPLES.shuffled(random).take(5) else emptyList()
        for (item in burst) {
            at += if (burst.size >= 4) 800L else 9 * SECOND
            see(item, item, SightingSource.PICKED_UP, null)
        }
        return TripTrace(start, sightings)
    }

    private fun wantedProducts(): List<String> {
        val count = random.nextInt(habits.listed.first, habits.listed.last + 1)
        val staples = VillageShop.STAPLES.shuffled(random).take(count * 7 / 10)
        val others = truth.flatMap { it.goods + it.listNames }.shuffled(random).take(count - staples.size)
        return (staples + others).distinct()
    }

    private fun route(wanted: List<String>): List<Pair<Bay, List<String>>> {
        val stops = truth.mapNotNull { shelf ->
            wanted.filter { it in shelf.goods || it in shelf.listNames }.takeIf { it.isNotEmpty() }?.let { shelf to it }
        }.toMutableList()
        if (random.nextDouble() < habits.reversed) {
            stops.reverse()
            reversedTrips += trips.size
        }
        if (random.nextDouble() < habits.produceTwice) stops += VillageShop.VEG to listOf(VillageShop.VEG.listNames.random(random))
        repeat(stops.size / 6) {
            val from = random.nextInt(stops.size)
            stops.add((from + random.nextInt(-2, 3)).coerceIn(0, stops.size - 1), stops.removeAt(from))
        }
        return stops
    }

    /** Reads 4 to 8 neighbouring tags around [position]; now and then the next shelf's first tag is in the picture. */
    private fun lookAt(shelf: Bay, position: Int, see: (String, String, SightingSource, Long?) -> Unit): Int {
        val width = random.nextInt(4, 9).coerceAtMost(shelf.goods.size)
        val from = (position - random.nextInt(width)).coerceIn(0, shelf.goods.size - width)
        val inView = shelf.goods.subList(from, from + width).toMutableList()
        if (random.nextDouble() < habits.stray) {
            val neighbour = truth.getOrNull(truth.indexOf(shelf) + if (random.nextBoolean()) 1 else -1)
            if (neighbour != null) inView += if (random.nextBoolean()) neighbour.goods.first() else neighbour.goods.last()
        }
        views++
        for (product in inView) see(product, tags.read(product), SightingSource.SHELF, views)
        return from
    }
}

/** Reads the shop's tags: it prints a tag one way and keeps to it, and the reader mostly gets it right. */
internal class TagReader(private val random: Random, private val garbled: Double) {
    private val tagSpelling = HashMap<String, String>()

    fun read(product: String): String {
        val tag = tagSpelling.getOrPut(product) { spelling(product) }
        val seen = if (random.nextDouble() < 0.7) tag else spelling(product)
        return if (random.nextDouble() < garbled) garble(seen) else seen
    }

    private fun spelling(product: String): String {
        val withoutSize = if (random.nextDouble() < 0.4) product.replace(SIZE, "") else product
        val cut = if (random.nextDouble() < 0.12) withoutSize.take(random.nextInt(16, 24)).trim() else withoutSize
        return if (random.nextDouble() < 0.35) cut.uppercase() else cut
    }

    private fun garble(name: String): String {
        val letters = StringBuilder(name)
        repeat(if (name.length > 14 && random.nextInt(3) == 0) 2 else 1) {
            val i = random.nextInt(1, letters.length)
            when (random.nextInt(5)) {
                0, 1 -> letters.deleteCharAt(i)
                2 -> letters.setCharAt(i, LOOKALIKES[letters[i].lowercaseChar()] ?: letters[i - 1])
                3 -> letters.insert(i, letters[i - 1])
                else -> letters.insert(i, if (letters[i] == ' ') '.' else ' ')
            }
        }
        return letters.toString()
    }

    private companion object {
        val SIZE = Regex(" (\\d[\\d.]*(kg|g|ml|cl|L|m|s)|\\d+ Pack)$")
        val LOOKALIKES = mapOf(
            'o' to '0', 'l' to '1', 'i' to 'l', 'e' to 'c', 'a' to 'o', 'n' to 'r', 'm' to 'n', 's' to '5', 'b' to '8', 't' to 'f', 'g' to 'q', 'u' to 'v',
        )
    }
}

/** How well a map shows the shop as it really is now. */
internal class MapMarks(shopper: VillageShopper, val map: StoreMap) {
    private val shelfNumbers = shopper.truth.withIndex().associate { it.value to it.index }

    private fun shelvesOf(product: MapProduct, shopper: VillageShopper): Set<Bay> =
        shopper.meaningOf(product.itemKey).mapNotNull(shopper::shelfOf).toSet()

    /** The real shelves of each section's products; a truncated name may stand for products of more than one. */
    val shelves: List<List<Set<Bay>>> = map.sections.map { section -> section.products.map { shelvesOf(it, shopper) }.filter { it.isNotEmpty() } }

    val mainShelf: List<Bay?> = shelves.map { products -> products.flatten().groupingBy { it }.eachCount().maxByOrNull { it.value }?.key }

    /** Share of the shelves ever seen that have a section of their own. */
    val coverage = shopper.seenShelves.filter { it in shelfNumbers }.let { seen -> seen.count { it in mainShelf }.toDouble() / seen.size.coerceAtLeast(1) }

    /** Share of the whole shop. */
    val coverageOfShop = shelfNumbers.keys.count { it in mainShelf }.toDouble() / shelfNumbers.size

    /** Share of products that stand on the shelf most of their section stands on. */
    val purity = shelves.indices.sumOf { i -> shelves[i].count { mainShelf[i] in it } }.toDouble() / shelves.sumOf { it.size }.coerceAtLeast(1)

    /** Sections for each shelf that has any: 1 is perfect, 2 means every shelf is drawn twice. */
    val sectionsPerShelf = mainShelf.filterNotNull().let { it.size.toDouble() / it.toSet().size.coerceAtLeast(1) }

    val orderAgreement: Double = run {
        val placed = shelves.flatMapIndexed { at, products -> products.map { at to shelfNumbers.getValue(it.first()) } }
        var right = 0
        var all = 0
        for (i in placed.indices) for (j in i + 1 until placed.size) {
            val (a, shelfA) = placed[i]
            val (b, shelfB) = placed[j]
            if (shelfA == shelfB) continue
            all++
            if ((a < b) == (shelfA < shelfB) && a != b) right++
        }
        right.toDouble() / all.coerceAtLeast(1)
    }

    /** Map entries for each product seen: above 1 means spellings of one product were kept apart. */
    val entriesPerProduct: Double = map.sections.flatMap { it.products }.map { shopper.meaningOf(it.itemKey) }.filter { it.isNotEmpty() }
        .let { all -> all.size.toDouble() / all.flatten().toSet().size.coerceAtLeast(1) }

    /** Products read at least twice that have no entry of their own: folded into another product. */
    val swallowed: List<String> = run {
        val shown = map.sections.flatMap { it.products }.flatMap { shopper.meaningOf(it.itemKey) }.toSet()
        shopper.trips.flatMap { it.sightings }.flatMap { shopper.meaningOf(it.itemKey) }.groupingBy { it }.eachCount()
            .filter { (product, times) -> times >= 2 && product !in shown }.keys.toList()
    }

    /** Products on the wrong shelf inside a section drawn as certain. */
    val wrongButSettled: List<String> = map.sections.indices.filter { map.sections[it].certainty == Certainty.SETTLED }.flatMap { i ->
        map.sections[i].products.filter { product ->
            val real = shelvesOf(product, shopper)
            real.isNotEmpty() && mainShelf[i] !in real
        }.map { "${it.name} in ${map.sections[i].label}" }
    }

    /** Products that really stand two shelves or more from where they are drawn. */
    val farWrong: List<String> = map.sections.indices.flatMap { i ->
        map.sections[i].products.filter { product ->
            val main = mainShelf[i]?.let(shelfNumbers::get)
            val real = shelvesOf(product, shopper).map(shelfNumbers::getValue)
            main != null && real.isNotEmpty() && real.none { it in main - 1..main + 1 }
        }.map { "${it.name} x${it.timesSeen} in ${map.sections[i].label} (${mainShelf[i]?.name})" }
    }

    val asked = shopper.truth.flatMap { it.listNames }
    private val answers = asked.associateWith { StoreMapper.locate(itemKey(it), map) }

    private fun isRight(item: String, place: Whereabouts, shopper: VillageShopper): Boolean {
        val at = map.sections.indexOfFirst { it.id == place.sectionId }
        val real = shopper.shelfOf(item)
        return at >= 0 && shelves[at].count { real in it } * 3 >= shelves[at].size
    }

    val seenRight = asked.filter { item -> answers[item].let { it is Whereabouts.Seen && isRight(item, it, shopper) } }
    val seenWrong = asked.filter { item -> answers[item].let { it is Whereabouts.Seen && !isRight(item, it, shopper) } }
    val likelyRight = asked.filter { item -> answers[item].let { it is Whereabouts.Likely && isRight(item, it, shopper) } }
    val likelyWrong = asked.filter { item -> answers[item].let { it is Whereabouts.Likely && !isRight(item, it, shopper) } }
}

internal fun VillageShopper.map(): StoreMap = StoreMapper.build(trips, now)

internal fun VillageShopper.marks(): MapMarks = MapMarks(this, map())
