package app.aisle.core.map

import app.aisle.core.itemKey
import kotlin.random.Random

/** A shelf of the made-up shop: what stands there, and how someone would write it on a list. */
internal class Shelf(val name: String, val products: List<String>, val plain: List<String>)

private fun shelf(name: String, plain: String, products: String) =
    Shelf(name, products.split(',').map { it.trim().replace(Regex("\\s+"), " ") }, plain.split(',').map(String::trim))

/** In the order of a walk from the door. Milk and cheese, and the three kinds of snack, stand well apart. */
internal val SHELVES: List<Shelf> = listOf(
    shelf("Fruit", "apples, bananas, strawberries", """Pink Lady Apples, Fyffes Bananas, Conference Pears, Easy Peel Satsumas, Seedless Green
        Grapes, British Strawberries 400g, Blueberries 200g, Unwaxed Lemons, Ripe Mangoes, Galia Melon, Kiwi Fruit 6 Pack, Red Plums"""),
    shelf("Vegetables", "potatoes, carrots, onions, mushrooms", """Maris Piper Potatoes 2kg, Comber Earlies Potatoes, Carrots 1kg, Broccoli,
        Savoy Cabbage, Brown Onions 1kg, Closed Cup Mushrooms, Courgettes, Parsnips 500g, Leeks, Red Peppers, Cauliflower"""),
    shelf("Bread", "bread, potato bread", """Irwins Nutty Krust Bread, Hovis Wholemeal Bread 800g, Kingsmill Medium White Bread, Brennans Family Pan,
        Ormo Potato Bread, Ormo Soda Farls, Irwins Veda, Warburtons Toastie Bread, Genesis Wheaten Bread, Ormo Pancakes, New York Bagels, Seeded Batch Loaf"""),
    shelf("Cakes", "scones, muffins", """Genesis Fruit Scones, Mr Kipling Angel Slices, Blueberry Muffins 4 Pack, Jam Doughnuts 5 Pack, Butter Croissants,
        Mr Kipling French Fancies, Victoria Sponge Cake, Chocolate Brownies, Mr Kipling Bakewell Tarts, Lemon Drizzle Cake, Custard Slices, Chocolate Eclairs"""),
    shelf("Butcher", "mince, chicken breasts, steak", """Steak Mince 500g, Turkey Fillet, Sirloin Steak, Chicken Breast Fillets, Pork Chops, Diced Stewing Beef,
        Lamb Chops, Chicken Thighs 1kg, Beef Burgers 4 Pack, Gammon Joint, Fillet Steak, Chicken Drumsticks"""),
    shelf("Bacon", "bacon, sausages", """Denny Smoked Bacon, Denny Unsmoked Bacon, Cookstown Pork Sausages, Cookstown Bacon Medallions, Doherty Sausages,
        Clonakilty Black Pudding, Clonakilty White Pudding, Richmond Thick Sausages, Finnebrogue Naked Bacon, Vegetable Roll, Karro Streaky Bacon, Hellbent Sausages"""),
    shelf("Cooked meats", "ham, houmous", """Denny Cooked Ham, Wafer Thin Ham 400g, Brennans Honey Roast Ham, Cooked Chicken Slices, Corned Beef 6 Slices, Milano Salami,
        Mattessons Smoked Sausage, Red Pepper Houmous, Houmous 200g, Coleslaw 300g, Potato Salad, Sliced Turkey Breast"""),
    shelf("Milk", "milk, semi skimmed milk", """Dale Farm Semi Skimmed Milk 2L, Dale Farm Semi Skimmed Milk 1L, Dale Farm Whole Milk 2L, Dale Farm Skimmed Milk 1L,
        Draynes Buttermilk, Oatly Oat Milk Barista, Alpro Soya Milk, Alpro Almond Milk, Cravendale Whole Milk, Dale Farm Double Cream, Avonmore Custard, Avonmore Fresh Cream"""),
    shelf("Yogurts", "yogurts, greek yogurt", """Muller Corner Strawberry, Muller Corner Vanilla, Muller Light Cherry, Activia Fig Yogurt, Glenisk Natural Yogurt, Alpro Vanilla,
        Alpro Plain, Petits Filous 6 Pack, Yeo Valley Greek Yogurt, Onken Mango, Fage Greek Yogurt 450g, Clandeboye Greek Style Yogurt"""),
    shelf("Tins", "baked beans, soup, tuna", """Heinz Baked Beans 415g, Heinz Cream of Tomato Soup, John West Tuna Chunks, Napolina Chopped Tomatoes, Batchelors Mushy Peas,
        Green Giant Sweetcorn, Heinz Vegetable Soup, Princes Corned Beef Tin, Branston Baked Beans, Baxters Lentil Soup, Napolina Kidney Beans, Princes Sardines"""),
    shelf("Pasta", "pasta, rice, spaghetti", """Barilla Penne 500g, Barilla Spaghetti 500g, Tilda Basmati Rice, Uncle Bens Long Grain Rice, Roma Fusilli, Napolina Lasagne Sheets,
        Batchelors Super Noodles, Pot Noodle Chicken, Sharwoods Egg Noodles, Roma Macaroni, Tilda Microwave Rice, Ainsley Couscous"""),
    shelf("Sauces", "ketchup, pasta sauce", """Heinz Tomato Ketchup 460g, Hellmanns Mayonnaise, HP Brown Sauce, Dolmio Bolognese Sauce, Homepride Curry Sauce, Colmans Mustard,
        Sacla Basil Pesto, Loyd Grossman Korma Sauce, Napolina Olive Oil, Flora Sunflower Oil, Heinz Salad Cream, Blue Dragon Soy Sauce"""),
    shelf("Cereals", "porridge, cornflakes", """Kelloggs Krave 410g, Kelloggs Corn Flakes 500g, Weetabix 24 Pack, Kelloggs Rice Krispies, Kelloggs Coco Pops, Flahavans Porridge Oats 1kg,
        Whites Oats, Alpen Original Muesli, Kelloggs Special K, Nestle Shreddies, Nestle Cheerios, Kelloggs Crunchy Nut"""),
    shelf("Spreads", "jam, peanut butter, honey", """Bonne Maman Strawberry Jam, Nutella 400g, Whole Earth Peanut Butter, Rowse Clear Honey, Marmite 250g, Robertsons Marmalade,
        Lyles Golden Syrup, Gem Lemon Curd, Biscoff Spread, Fruitfield Marmalade, Sun Pat Peanut Butter, Mackays Raspberry Jam"""),
    shelf("Biscuits", "biscuits, digestives", """McVities Digestives, McVities Chocolate Digestives, McVities Hobnobs, McVities Jaffa Cakes, Jacobs Cream Crackers, Custard Creams,
        Bourbon Creams, Oreo Original, Maryland Cookies, Walkers Shortbread, Rich Tea Biscuits, Nairns Oatcakes"""),
    shelf("Tea and coffee", "tea bags, coffee", """Punjana Tea Bags 80, Nambarrie Tea Bags, Barrys Gold Blend Tea, Nescafe Original, Nescafe Gold Blend, Kenco Smooth Coffee,
        Tetley Tea Bags, Cadbury Hot Chocolate, Lavazza Ground Coffee, Twinings Green Tea, Azera Americano, Options Hot Chocolate"""),
    shelf("Cheese", "cheese, cheddar, butter", """Cathedral City Mature Cheddar, Dromona Mild Cheddar, Coleraine Cheddar, Galbani Mozzarella, Philadelphia Original, Babybel 6 Pack,
        Cheestrings 8 Pack, Dromona Butter, Lurpak Slightly Salted, Lurpak Lightly Salted, President Brie, Dairylea Triangles"""),
    shelf("Crisps", "crisps, popcorn", """Tayto Cheese & Onion 6 Pack, Tayto Salt & Vinegar, Tayto Smoky Bacon, Walkers Ready Salted, Walkers Prawn Cocktail, Pringles Original,
        Doritos Chilli Heatwave, Hula Hoops, Kettle Chips Sea Salt, McCoys Flame Grilled Steak, Quavers 6 Pack, Butterkist Popcorn"""),
    shelf("Fizzy drinks", "coke, lemonade, orange juice", """Coca Cola 2L, Coca Cola 1.5L, Diet Coke 8 Pack, Pepsi Max 2L, Fanta Orange, Fanta Lemon, Club Orange, 7up Free,
        Maine Brown Lemonade, Lucozade Original, Ribena Blackcurrant, Robinsons Orange Squash"""),
    shelf("Chocolate", "chocolate, sweets", """Cadbury Dairy Milk 180g, Galaxy Smooth Milk, Kit Kat 8 Pack, Mars Bars 4 Pack, Maltesers Pouch, Snickers 4 Pack, Haribo Starmix, Haribo Tangfastics,
        Cadbury Buttons, Lindt Excellence Dark, Maynards Wine Gums, Terrys Chocolate Orange"""),
    shelf("Frozen", "peas, chips, ice cream, pizza", """Birds Eye Garden Peas, Birds Eye Fish Fingers, McCain Oven Chips 1.5kg, Goodfellas Pepperoni Pizza, Chicago Town Pizza, Ben & Jerrys Ice Cream,
        Dale Farm Ice Cream, Magnum Classic, Aunt Bessies Roast Potatoes, Birds Eye Potato Waffles, Frozen Mixed Vegetables, Quorn Mince Frozen"""),
    shelf("Laundry", "washing powder, fabric softener", """Persil Bio Capsules, Persil Non Bio Capsules, Ariel Washing Powder, Daz Washing Powder, Comfort Fabric Softener, Lenor Spring Awakening,
        Vanish Stain Remover, Surf Tropical Lily, Bold 3in1 Pods, Fairy Non Bio Pods, Dr Beckmann Colour Catcher, Ariel All in 1 Pods"""),
    shelf("Cleaning", "bleach, washing up liquid", """Fairy Washing Up Liquid, Domestos Original Bleach, Flash All Purpose Cleaner, Dettol Surface Spray, Cif Cream Lemon, Zoflora Linen Fresh,
        Finish Dishwasher Tablets, Febreze Air Freshener, Spontex Sponges, Mr Muscle Oven Cleaner, Harpic Toilet Cleaner, Marigold Rubber Gloves"""),
    shelf("Paper", "loo roll, kitchen roll, tin foil", """Andrex Toilet Roll 9 Pack, Andrex Toilet Roll 4 Pack, Cushelle Toilet Roll, Plenty Kitchen Roll, Kleenex Tissues, Regina Blitz,
        Bacofoil Tin Foil, Cling Film 30m, Bin Bags 20 Pack, Freezer Bags, Baking Paper, Paper Plates"""),
    shelf("Beer and wine", "beer, wine, gin", """Harp Lager 10 Pack, Guinness Draught 8 Pack, Heineken 12 Pack, Magners Irish Cider, Corona Extra, Casillero Merlot, Oyster Bay Sauvignon Blanc,
        Yellow Tail Shiraz, Gordons Gin 70cl, Smirnoff Vodka 70cl, Bushmills Whiskey, Freixenet Prosecco"""),
)

/** Walks through [layout] and remembers for every name that was written down on which shelf the product really stands. */
internal class Shopper(private val layout: List<Shelf>, private val random: Random, private val noise: Double = 0.1) {
    val shelfOf = HashMap<String, Int>()

    /** 4 to 8 shelves scanned and 8 to 20 items ticked, with the usual muddle. */
    fun trip(start: Long): TripTrace {
        val scanned = layout.indices.shuffled(random).take(random.nextInt(4, 9)).toSet()
        val wanted = List(random.nextInt(8, 21)) { random.nextInt(layout.size) }.groupingBy { it }.eachCount()
        val route = (scanned + wanted.keys).sorted().toMutableList()
        for (i in 0 until route.size - 1) if (random.nextDouble() < 0.08) route.add(i, route.removeAt(i + 1))

        val sightings = ArrayList<Sighting>()
        var at = start
        var lastShelf = 0
        val forgotten = ArrayList<Pair<Int, String>>()
        val late = ArrayList<Pair<Int, String>>()
        fun note(shelf: Int, name: String, source: SightingSource, view: Long? = null) {
            val read = if (random.nextDouble() < noise) misread(name) else name
            shelfOf[itemKey(read)] = shelf
            sightings += Sighting(itemKey(read), read, random.nextLong(50, 900), at, source, view)
        }
        fun tick(shelf: Int, name: String) {
            at += random.nextLong(5, 25) * SECOND
            note(shelf, name, if (random.nextInt(6) == 0) SightingSource.PRODUCT_SCAN else SightingSource.PICKED_UP)
        }
        for (shelf in route) {
            at += (15 + 12L * kotlin.math.abs(shelf - lastShelf) + random.nextInt(20)) * SECOND
            lastShelf = shelf
            late.forEach { (from, name) -> tick(from, name) }
            late.clear()
            // One planned scan in ten does not happen.
            if (shelf in scanned && random.nextInt(10) > 0) {
                val inView = layout[shelf].products.shuffled(random).take(random.nextInt(4, 10))
                for (name in inView) note(shelf, name, SightingSource.SHELF, at)
                if (random.nextInt(25) == 0) {
                    val stray = random.nextInt(layout.size)
                    note(stray, layout[stray].products.random(random), SightingSource.SHELF, at)
                }
            }
            for (item in layout[shelf].let { s -> (s.products + s.plain + s.plain).shuffled(random).take(wanted[shelf] ?: 0) }) when {
                random.nextInt(20) == 0 -> forgotten += shelf to item
                random.nextInt(15) == 0 -> late += shelf to item
                else -> tick(shelf, item)
            }
            // Going back for something that was forgotten.
            if (forgotten.isNotEmpty() && random.nextInt(4) == 0) {
                val (from, name) = forgotten.removeAt(0)
                at += 12L * (shelf - from) * SECOND
                tick(from, name)
                at += 12L * (shelf - from) * SECOND
            }
        }
        return TripTrace(start, sightings)
    }

    private fun misread(name: String): String {
        val at = random.nextInt(name.length)
        return when (random.nextInt(6)) {
            0 -> name.uppercase()
            1 -> name.removeRange(at, at + 1)
            2 -> if (at > 0) name.replaceRange(at - 1, at + 1, "${name[at]}${name[at - 1]}") else name
            3 -> name.replaceRange(at, at + 1, "aceionrstu".random(random).toString())
            4 -> name.replace('o', '0').replace('l', '1')
            else -> name.replaceFirst(" ", "")
        }
    }
}
