package app.aisle.core.map

import app.aisle.core.itemKey
import app.aisle.core.trip.FinishedTrip
import app.aisle.core.trip.Tick
import kotlin.random.Random

/** A stretch of a town supermarket: what someone writes on a list for it, and what its tags say. */
internal class Stretch(names: String, tags: String) {
    val names = names.split(',').map { itemKey(it.trim()) }
    val tags = tags.split(',').map { it.trim() }
}

/** In walking order. Eggs stand with the baking things and juice with the milk, as in many shops. */
internal val WEEKLY_SHOP = listOf(
    Stretch("gala apples, bananas", "Gala Apples 6 Pack, Fairtrade Bananas 5 Pack, Braeburn Apples, Red Grapes 500g, Navel Oranges 4 Pack, Kiwi 6 Pack, Avocado Twin Pack"),
    Stretch("baby potatoes, red onions, garlic, broccoli", "Baby Potatoes 1kg, King Edward Potatoes 2kg, Red Onions 3 Pack, Garlic 4 Pack, Tenderstem Broccoli 200g, Broccoli 360g, Courgettes 3 Pack, Salad Tomatoes 6 Pack"),
    Stretch("wholemeal bread, crumpets", "Allinson Wholemeal Bread 800g, Hovis Seeded Bread, Warburtons Crumpets 6 Pack, Plain Bagels 5 Pack, White Pitta 6 Pack, Tortilla Wraps 8 Pack"),
    Stretch("beef mince, chicken thighs", "Beef Mince 500g 5% Fat, Chicken Thighs 1kg, Chicken Breast Fillets 640g, Pork Loin Steaks, Rump Steak 227g, Lamb Mince 500g"),
    Stretch("back bacon, sausages", "Unsmoked Back Bacon 300g, Smoked Streaky Bacon 240g, Cumberland Sausages 8 Pack, Chipolatas 12 Pack, Black Pudding 230g"),
    Stretch("salmon fillets", "Salmon Fillets 2 Pack, Smoked Haddock 250g, Cod Fillets 2 Pack, King Prawns 150g, Smoked Salmon 100g"),
    Stretch("mature cheddar, salted butter", "Pilgrims Choice Mature Cheddar 350g, Red Leicester 350g, Anchor Salted Butter 250g, Lurpak Spreadable 500g, Feta 200g, Halloumi 225g, Parmesan 200g"),
    Stretch("greek yoghurt", "Total Greek Yoghurt 500g, Yeo Valley Natural Yoghurt 500g, Muller Corner 6 Pack, Activia Peach 4 Pack, Petits Filous 6 Pack"),
    Stretch("semi skimmed milk, orange juice", "British Semi Skimmed Milk 4 Pints, British Whole Milk 2 Pints, Oatly Barista 1L, Tropicana Smooth Orange Juice 1.4L, Copella Apple Juice 900ml, Elmlea Single 270ml"),
    Stretch("free range eggs, self raising flour, caster sugar", "Free Range Eggs 12 Pack, Medium Free Range Eggs 6 Pack, Homepride Self Raising Flour 1kg, Silver Spoon Caster Sugar 500g, Baking Powder 170g, Vanilla Extract 38ml"),
    Stretch("weetabix, porridge oats", "Weetabix 24 Pack, Quaker Porridge Oats 1kg, Shreddies 675g, Cheerios 390g, Special K 440g, Granola 500g"),
    Stretch("strawberry jam, marmite", "Hartleys Strawberry Jam 300g, Marmite 250g, Peanut Butter Crunchy 340g, Lemon Curd 320g, Clear Honey 340g"),
    Stretch("teabags, instant coffee", "Yorkshire Tea Bags 160, Tetley Decaf Tea Bags 80, Nescafe Gold Instant Coffee 200g, Kenco Millicano 100g, Cadbury Hot Chocolate 300g"),
    Stretch("digestives", "McVities Digestives 360g, Fig Rolls 200g, Custard Creams 400g, Jaffa Cakes 10 Pack, Jacobs Cream Crackers 300g, Shortbread Fingers 160g"),
    Stretch("baked beans, chopped tomatoes, tuna", "Heinz Baked Beans 4 Pack, Napolina Chopped Tomatoes 4 Pack, John West Tuna Chunks 4 Pack, Chickpeas 400g, Kidney Beans 400g, Sweetcorn 326g, Cream of Tomato Soup 400g"),
    Stretch("fusilli, basmati rice", "Napolina Fusilli 500g, Spaghetti 500g, Tilda Basmati Rice 1kg, Egg Noodles 250g, Couscous 500g, Lasagne Sheets 500g"),
    Stretch("olive oil, stock cubes, tomato ketchup", "Filippo Berio Olive Oil 500ml, Sunflower Oil 1L, Oxo Beef Stock Cubes 12 Pack, Heinz Tomato Ketchup 700g, Hellmanns Mayonnaise 600g, Sarsons Malt Vinegar 250ml, Bisto Gravy Granules 190g"),
    Stretch("salt and vinegar crisps", "Walkers Salt and Vinegar Crisps 6 Pack, Kettle Chips Sea Salt 150g, Pringles Original 185g, Dry Roasted Peanuts 200g, Mini Cheddars 6 Pack"),
    Stretch("dairy milk", "Cadbury Dairy Milk 180g, Galaxy Smooth Milk 100g, Kit Kat 4 Pack, Maltesers 93g, Haribo Starmix 175g, Fruit Pastilles 150g"),
    Stretch("diet coke, orange squash", "Diet Coke 8 Pack, Pepsi Max 2L, Schweppes Tonic Water 1L, Robinsons Orange Squash 1L, Buxton Still Water 6 Pack, Fever Tree Ginger Ale"),
    Stretch("red wine, lager", "Merlot Red Wine 75cl, Rioja Red Wine 75cl, Pinot Grigio White Wine 75cl, Stella Artois Lager 12 Pack, Thatchers Gold Cider 4 Pack"),
    Stretch("cat food", "Whiskas Cat Food 12 Pack, Felix Cat Food Jelly 12 Pack, Dreamies Cheese 60g, Pedigree Dog Food 12 Pack, Bonio Dog Biscuits 650g"),
    Stretch("toilet roll, washing up liquid, laundry capsules", "Andrex Toilet Roll 9 Pack, Plenty Kitchen Roll 2 Pack, Fairy Washing Up Liquid 654ml, Ariel Laundry Capsules 27 Pack, Domestos Bleach 750ml, Bin Liners 20 Pack"),
    Stretch("toothpaste, shampoo", "Colgate Toothpaste 75ml, Oral B Toothbrush 2 Pack, Tresemme Shampoo 500ml, Sure Deodorant 150ml, Nivea Shower Gel 250ml"),
    Stretch("fish fingers, garden peas, vanilla ice cream", "Birds Eye Fish Fingers 10 Pack, Garden Peas 900g, McCain Oven Chips 1kg, Carte Dor Vanilla Ice Cream 900ml, Quorn Mince 300g, Frozen Berries 400g"),
)

/** Buys part of the same list every week, looks at a few shelves on the way, and never buys some of it here. */
internal class WeeklyShopper(seed: Int, private val hasStand: Boolean = false, private val movedAfter: Int = Int.MAX_VALUE) {
    private val random = Random(seed)
    private val moved = WEEKLY_SHOP.toMutableList().apply { repeat(5) { add(random.nextInt(size), removeAt(random.nextInt(size))) } }
    private val names = WEEKLY_SHOP.flatMap { it.names }
    private val neverBought = names.shuffled(random).take(names.size * 2 / 5).toSet()
    val trips = ArrayList<TripTrace>()

    /** Tags of a stand by the door with offers from all over the shop, stocked anew every third trip. */
    var onStand = emptyList<String>()
        private set

    val layout get() = if (trips.size > movedAfter) moved else WEEKLY_SHOP
    val now get() = NOW + trips.size * 7 * DAY
    val map get() = StoreMapper.build(trips, now)
    val history get() = trips.map { trip ->
        FinishedTrip(trip.sightings.last().atMillis, trip.sightings.filter { it.source == SightingSource.PICKED_UP }.map { Tick(it.itemKey, it.atMillis) })
    }

    /** 20 to 40 things, a third of them never bought here before if there are that many. */
    fun list(): List<String> {
        val bought = history.flatMap { trip -> trip.ticks.map { it.itemKey } }.toSet()
        val size = random.nextInt(20, 41)
        val new = names.filter { it !in bought }.shuffled(random).take(size / 3)
        return (new + bought.shuffled(random).take(size - new.size)).shuffled(random)
    }

    fun shop(times: Int): WeeklyShopper = apply { repeat(times) { trips += walk(if (trips.size >= movedAfter) moved else WEEKLY_SHOP) } }

    private fun walk(layout: List<Stretch>): TripTrace {
        var at = now
        val start = at
        val sightings = ArrayList<Sighting>()
        fun see(tag: String, source: SightingSource, view: Long? = null) {
            val read = if (source == SightingSource.SHELF && random.nextInt(8) == 0) misread(tag) else tag
            sightings += Sighting(itemKey(read), read, null, at, source, view)
        }
        val wanted = names.filter { it !in neverBought }.shuffled(random).take(random.nextInt(10, 19))
        val stops = layout.filter { stretch -> stretch.names.any { it in wanted } || random.nextInt(6) == 0 }.toMutableList()
        for (i in 1 until stops.size) if (random.nextInt(10) == 0) stops.add(i - 1, stops.removeAt(i))
        // Going round from the tills once in a while.
        if (random.nextInt(10) == 0) stops.reverse()
        if (trips.size % 3 == 0) onStand = layout.shuffled(random).take(6).map { it.tags.random(random) }
        if (hasStand && random.nextInt(3) == 0) {
            at += MINUTE
            for (tag in onStand.shuffled(random).take(random.nextInt(3, 7))) see(tag, SightingSource.SHELF, at)
        }
        for (stop in stops) {
            at += random.nextLong(30, 120) * SECOND
            if (random.nextInt(3) == 0) {
                val from = random.nextInt(stop.tags.size - 3)
                for (tag in stop.tags.drop(from).take(random.nextInt(4, 7))) see(tag, SightingSource.SHELF, at)
            }
            for (name in stop.names.filter { it in wanted }) {
                at += random.nextLong(6, 25) * SECOND
                see(name, SightingSource.PICKED_UP)
            }
        }
        return TripTrace(start, sightings)
    }

    private fun misread(tag: String): String = random.nextInt(1, tag.length).let { if (random.nextBoolean()) tag.removeRange(it, it + 1) else tag.take(maxOf(it, 8)) }
}
