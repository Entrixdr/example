package app.aisle.core.map

import app.aisle.core.itemKey
import kotlin.random.Random

/** One sort of thing on the shelves, and [asked], the everyday words a customer has for it. */
internal class Sort(val aisle: String, val asked: List<String>, val names: List<String>)

/** Something for sale. Two of them can be the same but for the size. */
internal class Good(val name: String, val sort: Sort)

/** A shop with thousands of products in twelve places, of the kinds and brands a supermarket here has. */
internal object AisledShelves {
    /** What customers call it; brands; varieties; what the label calls it, which can be nothing; sizes. */
    private const val TABLE = """
        # Fruit and veg
        apples | Fyffes, Keelings, Armagh Orchard, Village | Gala, Braeburn, Granny Smith, Bramley, Red | Apples | 4 Pack, 6 Pack, 1kg
        potatoes, spuds | Wilsons, Comber, Village, Glens | Maris Piper, Baby, Roasting, King Edward, Queens | Potatoes | 1kg, 2kg, 2.5kg
        carrots | Gilfresh, Keelings, Village | Chantenay, Organic, Sliced, Washed, Baby | Carrots | 500g, 750g, 1kg
        lettuce | Gilfresh, Florette, Village | Little Gem, Iceberg, Romaine, Round, Crispy | Lettuce | 150g, 200g
        tomatoes | Keelings, Flavourfresh, Village | Cherry, Vine, Plum, Salad, Baby | Tomatoes | 250g, 400g, 6 Pack
        grapes | Fyffes, Keelings, Village | Seedless Red, Seedless Green, Black, Sable, Candy | Grapes | 400g, 500g
        # Aisle 1
        bread, loaf | Hovis, Kingsmill, Warburtons, Brennans, Irwins | Wholemeal, White, Seeded, Toastie, Granary | Bread | 400g, 800g
        burger buns, rolls | Hovis, Kingsmill, Warburtons, Village | Sesame, Brioche, Plain, Giant, Soft | Burger Buns | 4 Pack, 6 Pack
        wraps, tortillas | Mission, Old El Paso, Santa Maria, Village | Plain, Wholemeal, Mini, Garlic, Large | Tortilla Wraps | 6 Pack, 8 Pack
        scones | Genesis, Irwins, Ormo, Village | Fruit, Cherry, Plain, Treacle, Buttermilk | Scones | 2 Pack, 4 Pack
        cake, cakes | Mr Kipling, McVities, Genesis, Village | Lemon, Victoria, Carrot, Madeira, Ginger | Cake | 250g, 400g
        soda farls, soda bread | Ormo, Irwins, Genesis, Village | Plain, Wheaten, Treacle, Buttermilk | Soda Farls | 2 Pack, 4 Pack
        # Butcher
        mince | Doherty, Finnebrogue, Village, Glenarm | Lean Steak, Beef, Turkey, Lamb, Pork | Mince | 250g, 500g, 750g
        sausages | Cookstown, Doherty, Richmond, Finnebrogue, Village | Pork, Thick, Thin, Cumberland, Cocktail | Sausages | 227g, 454g, 8 Pack
        bacon, rashers | Denny, Cookstown, Karro, Village | Smoked, Unsmoked, Streaky, Back, Maple | Bacon Rashers | 200g, 300g
        chicken breasts | Moy Park, Glenarm, Village | Mini, Skinless, Marinated, Diced, Free Range | Chicken Breast Fillets | 300g, 500g, 1kg
        ham | Denny, Brennans, Mattessons, Village | Honey Roast, Crumbed, Wafer Thin, Baked, Smoked | Cooked Ham | 100g, 200g, 400g
        # Dairy
        milk | Dale Farm, Draynes, Clandeboye, Cravendale | Semi Skimmed, Whole, Skimmed, Lactose Free | Milk | 500ml, 1L, 2L
        yogurt, yoghurt | Muller, Clandeboye, Glenisk, Yeo Valley, Activia, Onken | Natural, Greek Style, Strawberry, Peach, Vanilla | Yogurt | 125g, 450g, 4 Pack
        cheddar, cheese | Dromona, Coleraine, Cathedral City, Village | Mature, Mild, Extra Mature, Grated, Light | Cheddar | 200g, 350g, 400g
        butter | Dromona, Lurpak, Kerrygold, Village | Salted, Unsalted, Spreadable, Slightly Salted, Lighter | Butter | 227g, 454g
        eggs | Ready Egg, Cavanagh, Skea, Village | Free Range Large, Free Range Medium, Barn, Organic, Mixed Weight | Eggs | 6 Pack, 12 Pack
        cream | Dale Farm, Avonmore, Elmlea, Village | Double, Single, Whipping, Soured | Cream | 150ml, 250ml, 300ml
        # Aisle 2
        soup | Heinz, Baxters, Batchelors, Village, Campbells | Cream of Tomato, Lentil, Chicken, Vegetable, Oxtail | Soup | 300g, 400g, 4 Pack
        baked beans, beans | Heinz, Branston, Batchelors, Village | Original, Reduced Sugar, Organic, Barbecue, Mini | Baked Beans | 200g, 415g, 4 Pack
        tuna | John West, Princes, Village | Brine, Sunflower Oil, Spring Water, Olive Oil, Lemon | Tuna Chunks | 145g, 4 Pack
        tinned tomatoes | Napolina, Cirio, Village | Italian, Basil, Garlic, Organic, Peeled | Chopped Tomatoes | 227g, 400g, 4 Pack
        sweetcorn | Green Giant, Princes, Village | Naturally Sweet, Salad Crisp, Extra Crisp, Original | Sweetcorn | 150g, 198g, 340g
        tinned peaches, tinned fruit | Del Monte, Princes, Village | Juice, Syrup, Light Syrup, Diced | Peach Slices | 227g, 411g
        # Aisle 3
        flour | Neills, Odlums, McDougalls, Village | Plain, Self Raising, Strong White, Wholemeal, Soda Bread | Flour | 500g, 1.5kg, 2kg
        sugar | Tate Lyle, Siucra, Silver Spoon, Village | Caster, Granulated, Icing, Demerara, Light Brown | Sugar | 500g, 1kg
        rice | Tilda, Uncle Bens, Village, Laila | Basmati, Long Grain, Wholegrain, Pilau, Jasmine | Rice | 250g, 500g, 1kg
        pasta | Barilla, Napolina, Roma, Village | Penne, Fusilli, Spaghetti, Macaroni, Farfalle | Pasta | 500g, 1kg
        spices, herbs | Schwartz, Dunns River, Village, East End | Paprika, Cumin, Oregano, Turmeric, Cinnamon | | 25g, 40g, 100g
        baking powder | Dr Oetker, Royal, Borwicks, Village | Gluten Free, Double Action, Original | Baking Powder | 100g, 170g
        # Aisle 4
        ketchup, red sauce | Heinz, Hellmanns, Daddies, Chef, Village | Tomato, No Added Sugar, Hot Chilli, Organic, Squeezy | Ketchup | 342g, 460g, 910g
        mayonnaise, mayo | Hellmanns, Heinz, Village | Real, Light, Garlic, Chilli, Vegan | Mayonnaise | 250ml, 400ml, 600ml
        jam | Bonne Maman, Fruitfield, Mackays, Hartleys, Village | Strawberry, Raspberry, Blackcurrant, Apricot, Damson | Jam | 340g, 370g, 454g
        gravy | Bisto, Oxo, Village | Beef, Chicken, Onion, Reduced Salt, Vegetable | Gravy Granules | 170g, 280g, 350g
        pasta sauce | Dolmio, Loyd Grossman, Homepride, Village | Bolognese, Smoky Bacon, Carbonara, Garlic, Mushroom | Pasta Sauce | 350g, 500g, 750g
        olive oil, cooking oil | Napolina, Filippo Berio, Village, Flora | Extra Virgin, Mild, Light, Garlic | Olive Oil | 250ml, 500ml, 1L
        # Aisle 5
        cereal | Kelloggs, Nestle, Weetabix, Village | Corn Flakes, Coco Pops, Crunchy Nut, Rice Krispies, Shreddies, Frosties | | 375g, 500g, 720g
        porridge | Flahavans, Whites, Quaker, Village | Jumbo, Organic, Original, Golden Syrup, Quick | Porridge Oats | 500g, 1kg, 1.5kg
        tea, tea bags | Punjana, Nambarrie, Barrys, Tetley, Twinings | Original, Gold Blend, Decaf, Everyday, Extra Strong | Tea Bags | 80 Pack, 160 Pack, 240 Pack
        coffee | Nescafe, Kenco, Douwe Egberts, Village | Gold Blend, Smooth, Original, Rich Roast, Decaf | Instant Coffee | 95g, 100g, 200g
        biscuits | McVities, Jacobs, Foxs, Crawfords, Village | Digestives, Hobnobs, Rich Tea, Custard Creams, Ginger Nuts | | 200g, 300g, 400g
        hot chocolate | Cadbury, Options, Galaxy, Village | Original, Instant, Light, Orange, Mint | Hot Chocolate | 220g, 300g, 500g
        # Aisle 6
        crisps | Tayto, Walkers, Hunky Dorys, McCoys | Cheese & Onion, Salt & Vinegar, Smoky Bacon, Prawn Cocktail, Ready Salted | | 6 Pack, 12 Pack, 150g
        chocolate | Cadbury, Galaxy, Lindt, Nestle, Village | Milk, Dark, Caramel, Hazelnut, Orange | Chocolate Bar | 100g, 180g, 4 Pack
        sweets | Haribo, Maynards, Rowntrees, Village | Starmix, Wine Gums, Fruit Pastilles, Jelly Babies, Tangfastics | | 140g, 175g, 350g
        nuts | KP, Forest Feast, Village | Salted, Dry Roasted, Honey Roast, Unsalted, Chilli | Peanuts | 150g, 250g, 400g
        popcorn | Butterkist, Propercorn, Village | Toffee, Sweet, Salted, Sweet & Salty, Butter | Popcorn | 80g, 100g, 6 Pack
        # Aisle 7
        coke, cola | Coca Cola, Pepsi, Village | Original, Zero, Diet, Cherry, Max | Cola | 500ml, 1.5L, 2L, 8 Pack
        lemonade | Maine, C&C, Schweppes, Village | Brown, White, Diet, Traditional, Pink | Lemonade | 330ml, 1L, 2L
        water | Ballygowan, Volvic, Deep Riverrock, Evian, Village | Still, Sparkling, Lemon, Strawberry | Water | 500ml, 1.5L, 6 Pack
        squash, diluting juice | Robinsons, Miwadi, Ribena, Village | Orange, Blackcurrant, Summer Fruits, Lemon, Apple | Squash | 750ml, 1L, 1.5L
        orange juice, juice | Tropicana, Innocent, Copella, Village | Smooth Orange, Orange With Bits, Apple, Pineapple, Cranberry | Juice | 900ml, 1L, 1.4L
        energy drink | Lucozade, Red Bull, Monster, Boost | Original, Sugar Free, Tropical, Orange, Berry | Energy Drink | 250ml, 500ml, 4 Pack
        # Aisle 8
        loo roll, toilet paper, toilet roll | Andrex, Cushelle, Nouvelle, Village | Classic Clean, Quilted, Supreme, Soft, Family | Toilet Tissue | 4 Pack, 9 Pack, 16 Pack
        kitchen roll | Plenty, Regina, Fiesta, Village | Original, Blitz, White, Extra Large | Kitchen Roll | 2 Pack, 4 Pack
        washing powder | Persil, Ariel, Daz, Bold, Village | Bio, Non Bio, Colour, Tropical Lily | Washing Powder | 1.2kg, 2.6kg, 4kg
        fabric softener | Comfort, Lenor, Village | Spring Awakening, Pure, Blue Skies, Sunshine | Fabric Conditioner | 750ml, 1.2L, 2L
        bleach | Domestos, Harpic, Village | Original, Citrus Fresh, Pine, Ocean | Thick Bleach | 750ml, 1.25L
        washing up liquid | Fairy, Persil, Ecover, Village | Original, Lemon, Pomegranate, Antibacterial | Washing Up Liquid | 433ml, 780ml, 1L
        bin bags, bin liners | Brabantia, Bacofoil, Addis, Village | Drawstring, Scented, Heavy Duty, Pedal | Refuse Sacks | 10 Pack, 20 Pack
        tin foil, foil | Bacofoil, Wrapmaster, Village | Extra Wide, Turkey, Easycut, Strong | Kitchen Foil | 10m, 30m
        # Aisle 9
        shampoo | Head & Shoulders, Pantene, Tresemme, Herbal Essences, Village | Classic Clean, Volume, Smooth, Repair, Coconut | Shampoo | 250ml, 400ml, 500ml
        toothpaste | Colgate, Aquafresh, Sensodyne, Oral B | Total, Fresh Mint, Whitening, Kids, Triple Action | Toothpaste | 75ml, 100ml, 125ml
        nappies | Pampers, Huggies, Village | Newborn, Baby Dry, Active Fit, Premium, Pull Up | Nappies Size 4 | 22 Pack, 44 Pack, 70 Pack
        shower gel | Radox, Dove, Lynx, Original Source, Village | Mint, Sport, Relaxing, Coconut, Citrus | Shower Gel | 225ml, 250ml, 500ml
        dog food | Pedigree, Cesar, Bakers, Winalot, Village | Beef, Chicken, Lamb, Tripe, Puppy | Dog Food | 400g, 1.5kg, 6 Pack
        cat food | Whiskas, Felix, Sheba, Village | Tuna, Chicken, Salmon, Duck, Kitten | Cat Food | 100g, 400g, 12 Pack
    """

    /** Every shop has its own label on nearly everything. */
    private val OWN_LABELS = listOf("Homestead", "Good Pantry")

    private fun list(cell: String) = cell.split(',').map(String::trim).filter(String::isNotEmpty)

    val SORTS: List<Sort> = run {
        var aisle = ""
        TABLE.trimIndent().lines().filter(String::isNotBlank).mapNotNull { line ->
            if (line.startsWith("#")) return@mapNotNull null.also { aisle = line.drop(1).trim() }
            val (asked, brands, varieties, noun, sizes) = line.split('|')
            val names = (list(brands) + OWN_LABELS).flatMap { brand ->
                list(varieties).flatMap { variety -> list(sizes).map { listOf(brand, variety, noun.trim(), it).filter(String::isNotEmpty).joinToString(" ") } }
            }
            Sort(aisle, list(asked), names)
        }
    }

    val AISLES: List<String> = SORTS.map { it.aisle }.distinct()
}

/** How many of its products a shop puts somewhere else as well, and how many move, from one round to the next. */
internal class Restlessness(val inTwoPlaces: Double = 0.05, val moving: Double = 0.02)

/**
 * [AisledShelves], with [size] products, mapped round by round by someone who says which aisle they are in. Knows where
 * everything really stands and what every reading really was.
 */
internal class AisledShop(
    seed: Int,
    size: Int = 1500,
    private val restlessness: Restlessness = Restlessness(),
    private val saysAisle: Boolean = true,
) {
    private val random = Random(seed)
    private val tags = TagReader(random, garbled = 0.15)
    val goods: List<Good> = AisledShelves.SORTS.flatMap { sort -> sort.names.map { Good(it, sort) } }.shuffled(random).take(size)

    /** The shop's own names for its places. Their numbers say nothing, as in the app. */
    val aisles: List<Aisle> = AisledShelves.AISLES.mapIndexed { i, name -> Aisle(100L + 7 * i, name) }

    /** What stands in each aisle, in the order it stands there. */
    private val shelves: List<MutableList<Good>> = AisledShelves.AISLES.map { name ->
        goods.filter { it.sort.aisle == name }.sortedWith(compareBy({ AisledShelves.SORTS.indexOf(it.sort) }, { it.name })).toMutableList()
    }
    private var promoted: Map<Int, List<Good>> = emptyMap()
    private val meant = HashMap<String, MutableSet<Good>>()
    val rounds = ArrayList<TripTrace>()
    private var views = 0L

    val now get() = rounds.last().sightings.last().atMillis + 20 * MINUTE

    fun aislesOf(good: Good): Set<Aisle> =
        aisles.indices.filter { good in shelves[it] || good in promoted[it].orEmpty() }.map(aisles::get).toSet()

    /** What was meant by a name that was read. A label without its size can be several products. */
    fun meaningOf(itemKey: String): Set<Good> = meant[itemKey].orEmpty()

    val seen: Set<Good> get() = meant.values.flatten().toSet()

    fun map(times: Int): AisledShop {
        repeat(times) { rounds += round(rounds.size) }
        return this
    }

    private fun round(number: Int): TripTrace {
        if (number > 0) repeat((goods.size * restlessness.moving).toInt()) { move() }
        promoted = goods.shuffled(random).take((goods.size * restlessness.inTwoPlaces).toInt()).groupBy { random.nextInt(aisles.size) }
        val start = 19_000 * DAY + number * 12 * DAY + random.nextLong(6 * HOUR)
        val sightings = ArrayList<Sighting>()
        var at = start
        // Whoever fills the map goes where there is room to stand, and comes back for the rest of an aisle later.
        val stretches = aisles.indices.flatMap { aisle ->
            val along = (shelves[aisle] + promoted[aisle].orEmpty()).chunked(60)
            along.map { aisle to if (random.nextBoolean()) it else it.reversed() }
        }.shuffled(random)
        for ((aisle, stretch) in stretches) {
            at += MINUTE + random.nextLong(3 * MINUTE)
            var from = 0
            while (from < stretch.size) {
                val width = random.nextInt(4, 9)
                val inView = stretch.subList(from, minOf(from + width, stretch.size)).filter { random.nextInt(10) > 0 }
                from += width - random.nextInt(0, 3)
                if (random.nextInt(12) == 0) continue
                at += 5 * SECOND + random.nextLong(10 * SECOND)
                views++
                for (good in inView) sightings += see(good, aisles[aisle].takeIf { saysAisle }, at)
            }
        }
        return TripTrace(start, sightings, number + 1L)
    }

    private fun move() {
        val from = shelves.indices.filter { shelves[it].isNotEmpty() }.random(random)
        val to = (shelves.indices - from).random(random)
        val good = shelves[from].removeAt(random.nextInt(shelves[from].size))
        shelves[to].add(random.nextInt(shelves[to].size + 1), good)
    }

    private fun see(good: Good, aisle: Aisle?, at: Long): Sighting {
        val read = tags.read(good.name)
        val key = itemKey(read)
        meant.getOrPut(key) { LinkedHashSet() } += good
        return Sighting(key, read, null, at, SightingSource.SHELF, views, aisle)
    }
}
