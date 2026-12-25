package app.aisle.core.map

import app.aisle.core.trip.Categories
import app.aisle.core.trip.Category
import app.aisle.core.trip.Category.*

/** What the sign over a shelf would say. Finer than a category: crisps and biscuits are both snacks. */
internal class Kind(val label: String, val category: Category, val names: String)

internal object Kinds {
    private const val LONGEST_PHRASE = 3

    /** These are as often a flavour: "strawberries" are fruit, "Corner Strawberry" is a yogurt. */
    private const val FRUIT = "apple, banana, orange, lemon, lime, strawberry, raspberry, blueberry, blackberry, cherry, peach, " +
        "mango, pineapple, coconut, melon"

    private val kinds = listOf(
        Kind("Fruit", PRODUCE, """
            grape, pear, plum, satsuma, clementine, mandarin, easy peeler, nectarine, watermelon, kiwi, kiwi fruit,
            avocado, grapefruit, pomegranate, berries, fruit
        """),
        Kind("Vegetables", PRODUCE, """
            potato, sweet potato, carrot, broccoli, cauliflower, cabbage, courgette, parsnip, turnip, swede, leek,
            mushroom, aubergine, sprout, celery, asparagus, butternut squash, green bean, kale, mixed pepper,
            red onion, vegetable, veg, stir fry
        """),
        Kind("Salad", PRODUCE, """
            lettuce, iceberg, rocket, cucumber, tomato, cherry tomato, vine tomato, spinach, salad, radish, spring
            onion, scallion
        """),
        Kind("Bread", BAKERY, """
            bread, loaf, sourdough, baguette, veda, wheaten, soda farl, farl, potato bread, soda bread, batch, toastie,
            nutty krust, wholemeal, bloomer, tiger bloomer
        """),
        Kind("Rolls and wraps", BAKERY, """
            roll, bap, bun, burger bun, bagel, wrap, pitta, naan, tortilla, tortilla wrap, brioche
        """),
        Kind("Cakes and pastries", BAKERY, """
            cake, cupcake, muffin, croissant, doughnut, donut, brownie, traybake, scone, tart, eclair, flapjack, pastry,
            pancake, crumpet, swiss roll, pain au chocolat, angel slice, french fancy
        """),
        Kind("Cooked meats", DELI, """
            ham, cooked ham, salami, chorizo, pastrami, corned beef, cooked chicken, roast beef, sliced turkey, pepperoni,
            prosciutto, cooked turkey, wafer thin ham
        """),
        Kind("Dips and salads", DELI, "houmous, hummus, coleslaw, potato salad, tzatziki, guacamole, dip, pasta salad"),
        Kind("Bacon and sausages", MEAT, """
            bacon, rasher, back bacon, sausage, pork sausage, black pudding, white pudding, vegetable roll, gammon
        """),
        Kind("Butcher", MEAT, """
            beef, steak, sirloin, rump, ribeye, mince, brisket, burger, beef burger, meatball, roast, stewing beef, pork, chop,
            pork chop, pork belly, lamb, lamb chop, rib, chicken, chicken breast, chicken thigh, drumstick, chicken wing,
            chicken fillet, turkey, turkey fillet, turkey breast, turkey mince, duck, liver, kebab
        """),
        Kind("Fish", SEAFOOD, """
            fish, salmon, cod, haddock, prawn, mackerel, trout, tuna steak, seafood, kipper, sea bass, scampi
        """),
        Kind("Yogurts", DAIRY, """
            yogurt, yoghurt, skyr, kefir, activia, muller, muller corner, muller light, petit filou, onken, frube, actimel,
            fromage frais, greek style, danone, oikos, yeo valley, alpro
        """),
        Kind("Desserts", DAIRY, """
            trifle, mousse, cheesecake, rice pudding, dessert, pudding, jelly pot, profiterole, tiramisu
        """),
        Kind("Milk", DAIRY, """
            milk, semi skimmed milk, skimmed milk, whole milk, oat milk, soya milk, almond milk, buttermilk, oat drink
        """),
        Kind("Cheese", DAIRY, """
            cheese, cheddar, mozzarella, brie, parmesan, feta, halloumi, camembert, red leicester, cheestring, babybel,
            philadelphia, dairylea, edam, gouda, stilton, cheese slice, grated cheese, cream cheese, mature
        """),
        Kind("Butter and spreads", DAIRY, """
            butter, margarine, lurpak, flora, dairygold, kerrygold, stork, buttery spread, dairy spread, slightly salted
            butter
        """),
        Kind("Cream and custard", DAIRY, """
            cream, double cream, single cream, whipping cream, soured cream, creme fraiche, custard
        """),
        Kind("Eggs", EGGS, "egg, free range egg"),
        Kind("Ice cream", FROZEN, "ice cream, ice lolly, lolly, magnum, cornetto, ben jerry, choc ice, viennetta, sorbet"),
        Kind("Frozen pizza", FROZEN, "pizza, pepperoni pizza, margherita"),
        Kind("Frozen chips", FROZEN, """
            chip, oven chip, mccain, french fry, fry, potato waffle, waffle, hash brown, wedge, roast potato, croquette
        """),
        Kind("Frozen vegetables", FROZEN, "frozen pea, garden pea, petit pois, pea, frozen vegetable, mixed vegetable"),
        Kind("Frozen fish", FROZEN, "fish finger, fish cake, battered cod, breaded cod, battered haddock, breaded haddock"),
        Kind("Soup", CANNED, "soup, tomato soup, chicken soup, cup a soup, broth"),
        Kind("Tinned vegetables", CANNED, """
            baked bean, bean, beanz, kidney bean, butter bean, chickpea, sweetcorn, processed pea, marrowfat pea, mushy
            pea
        """),
        Kind("Tinned tomatoes", CANNED, "chopped tomato, plum tomato, passata, tomato puree"),
        Kind("Tinned fish", CANNED, "tuna, tuna chunk, tuna steak in brine, sardine, tinned salmon, pilchard"),
        Kind("Pasta", PASTA_RICE, """
            pasta, spaghetti, penne, fusilli, macaroni, lasagne, lasagne sheet, tagliatelle, conchiglie, farfalle,
            linguine
        """),
        Kind("Rice", PASTA_RICE, "rice, basmati, basmati rice, long grain rice, microwave rice, risotto"),
        Kind("Noodles", PASTA_RICE, "noodle, pot noodle, egg noodle, super noodle"),
        Kind("Cooking oils", OILS_SAUCES, "oil, olive oil, sunflower oil, vegetable oil, rapeseed oil, coconut oil"),
        Kind("Table sauces", OILS_SAUCES, """
            ketchup, mayonnaise, mayo, brown sauce, hp sauce, mustard, salad cream, relish, bbq sauce, vinegar, cider
            vinegar, pickle
        """),
        Kind("Cooking sauces", OILS_SAUCES, """
            pasta sauce, curry sauce, pesto, soy sauce, dolmio, homepride, cooking sauce, bolognese sauce, korma sauce,
            tikka masala sauce, sweet sour sauce, stir fry sauce, lasagne sauce
        """),
        Kind("Cereals", BREAKFAST, """
            cereal, corn flake, cornflake, weetabix, krave, rice krispie, coco pop, muesli, granola, porridge, porridge oat, oat,
            cheerio, shreddies, crunchy nut, special k, bran flake, shredded wheat, frosties, alpen, ready brek, sugar puff
        """),
        Kind("Jams and spreads", BREAKFAST, """
            jam, marmalade, honey, peanut butter, nutella, marmite, lemon curd, chocolate spread, strawberry jam
        """),
        Kind("Crisps", SNACKS, """
            crisp, tayto, walkers, doritos, pringles, hula hoop, quavers, wotsits, monster munch, popcorn, tortilla chip,
            cheese onion, salt vinegar, kettle chip, sensations, skips, mccoys, hunky dorys, ready salted, prawn cocktail
        """),
        Kind("Biscuits", SNACKS, """
            biscuit, digestive, chocolate digestive, hobnob, bourbon, custard cream, shortbread, cookie, jaffa cake, rich tea,
            cracker, cream cracker, oatcake, oreo, ginger nut, penguin, club biscuit, malted milk, digestive biscuit
        """),
        Kind("Chocolate", SNACKS, """
            chocolate, dairy milk, galaxy, mars, mars bar, snickers, twix, maltesers, kitkat, kit kat, quality street,
            wispa, crunchie, milk chocolate, dark chocolate, white chocolate, bounty, lindt, twirl, flake, aero, creme egg
        """),
        Kind("Sweets", SNACKS, """
            haribo, jelly baby, wine gum, extra strong mint, chewing gum, gum, starburst, skittles, fruit pastille,
            starmix, tangfastics, liquorice, lollipop, fruit gum
        """),
        Kind("Nuts", SNACKS, "nut, mixed nut, cashew, peanut, salted peanut, almond, pistachio, walnut, raisin, sultana"),
        Kind("Tea and coffee", DRINKS, """
            tea, tea bag, teabag, green tea, coffee, instant coffee, nescafe, punjana, nambarrie, barrys, tetley, pg tip, kenco,
            hot chocolate, drinking chocolate, decaf, cappuccino, latte, ground coffee
        """),
        Kind("Fizzy drinks", DRINKS, """
            coke, diet coke, coke zero, coca cola, coca cola zero, pepsi, pepsi max, diet pepsi, fanta, sprite, 7up, lemonade,
            irn bru, dr pepper, lucozade, red bull, monster, cola, tonic water, tonic, ginger ale, ginger beer, club orange,
            club lemon, orangeade, fizzy drink, energy drink
        """),
        Kind("Juice and squash", DRINKS, """
            juice, orange juice, apple juice, cranberry juice, squash, orange squash, cordial, ribena, robinsons, vimto, smoothie,
            innocent, capri sun, tropicana, miwadi
        """),
        Kind("Water", DRINKS, """
            water, sparkling water, still water, mineral water, spring water, ballygowan, volvic, evian, deep riverrock
        """),
        Kind("Beer and cider", ALCOHOL, """
            beer, lager, cider, ale, stout, guinness, harp, heineken, magners, corona, carlsberg, tennents, budweiser,
            ipa
        """),
        Kind("Wine", ALCOHOL, """
            wine, red wine, white wine, rose wine, prosecco, merlot, sauvignon blanc, pinot grigio, shiraz, malbec, chardonnay,
            champagne, rioja, cabernet sauvignon
        """),
        Kind("Spirits", ALCOHOL, """
            vodka, gin, whiskey, whisky, rum, smirnoff, bushmills, jameson, baileys, gordons, brandy, liqueur
        """),
        Kind("Laundry", HOUSEHOLD, """
            washing powder, washing capsule, laundry, laundry capsule, persil, ariel, daz, fabric softener, fabric conditioner,
            comfort, lenor, stain remover, vanish, washing liquid, non bio, detergent
        """),
        Kind("Kitchen and loo roll", HOUSEHOLD, """
            toilet roll, toilet tissue, loo roll, kitchen roll, kitchen towel, andrex, cushelle, tissue, kleenex, toilet paper,
            paper towel, regina
        """),
        Kind("Cleaning", HOUSEHOLD, """
            bleach, domestos, cleaner, flash, cif, dettol, washing up liquid, fairy liquid, sponge, scourer, dishwasher tablet,
            finish, zoflora, air freshener, febreze, polish, mr muscle, toilet duck, disinfectant, antibacterial spray
        """),
        Kind("Foil and bags", HOUSEHOLD, """
            tin foil, foil, kitchen foil, cling film, bin bag, bin liner, freezer bag, sandwich bag, baking paper,
            greaseproof paper, food bag
        """),
        Kind("Hair care", PERSONAL_CARE, "shampoo, conditioner, hairspray, hair spray, dry shampoo, hair gel"),
        Kind("Teeth", PERSONAL_CARE, "toothpaste, toothbrush, mouthwash, colgate, dental floss, floss, listerine"),
        Kind("Soap and shower", PERSONAL_CARE, """
            soap, hand soap, shower gel, body wash, hand wash, handwash, bubble bath, radox, deodorant, body spray
        """),
        Kind("Medicines", PERSONAL_CARE, """
            paracetamol, ibuprofen, lemsip, strepsils, calpol, plaster, nurofen, rennie, gaviscon, vitamin
        """),
        Kind("Nappies and wipes", BABY, "nappy, pampers, huggies, baby wipe, nappy pant"),
        Kind("Baby food", BABY, """
            baby food, baby milk, first infant milk, formula, baby rice, ellas kitchen, aptamil, cow gate
        """),
        Kind("Dog food", PET, "dog food, dog treat, pedigree, bakers, cesar, dentastix, bonio"),
        Kind("Cat food", PET, "cat food, whiskas, felix, sheba, cat litter, dreamies, cat treat, gourmet perle"),
    )

    /** Brands, and words that mean something else here than in American English. They count wherever they stand in the name. */
    private val certain: Set<String> = """
        cider squash mccain activia muller petit filou onken frube actimel danone oikos alpro babybel philadelphia dairylea cheestring
        lurpak flora dairygold kerrygold stork magnum cornetto viennetta beanz dolmio homepride weetabix krave
        cheerio shreddies frosties alpen nutella marmite tayto doritos pringles quavers wotsits sensations
        skips mccoys hobnob bourbon oreo penguin galaxy snickers twix maltesers kitkat wispa crunchie lindt twirl
        aero haribo starburst skittles starmix tangfastics nescafe punjana nambarrie barrys tetley kenco coke pepsi
        fanta sprite 7up lucozade ribena robinsons vimto tropicana miwadi ballygowan volvic evian guinness heineken
        magners carlsberg tennents budweiser smirnoff bushmills jameson baileys gordons persil ariel daz lenor
        vanish andrex cushelle kleenex regina domestos cif dettol zoflora febreze colgate listerine radox lemsip
        strepsils calpol nurofen rennie gaviscon pampers huggies aptamil pedigree bakers cesar dentastix bonio
        whiskas felix sheba dreamies
    """.trim().split(Regex("\\s+")).map(Reading::singular).toSet()

    private val phrases: Map<String, Kind> = HashMap<String, Kind>().apply {
        for (kind in kinds) for (name in kind.names.split(',')) {
            putIfAbsent(name.trim().split(Regex("\\s+")).joinToString(" ", transform = Reading::singular), kind)
        }
    }
    private val inPlural: Map<String, Kind> = (FRUIT.split(", ").associateWith { "Fruit" } +
        mapOf("pepper" to "Vegetables", "onion" to "Vegetables", "sweet" to "Sweets", "mint" to "Sweets"))
        .mapValues { (_, label) -> kinds.first { it.label == label } }

    /** Sections that hold both are named for the shop's counter or department. */
    private val departments = listOf(
        "Fruit and veg" to setOf("Fruit", "Vegetables", "Salad"),
        "Butcher" to setOf("Butcher", "Bacon and sausages"),
        "Yogurts and desserts" to setOf("Yogurts", "Desserts"),
        "Sauces" to setOf("Table sauces", "Cooking sauces"),
        "Tins" to setOf("Soup", "Tinned vegetables", "Tinned tomatoes", "Tinned fish"),
        "Biscuits and chocolate" to setOf("Biscuits", "Chocolate", "Sweets"),
        "Soft drinks" to setOf("Fizzy drinks", "Juice and squash", "Water"),
        "Pet food" to setOf("Dog food", "Cat food"),
    )

    private class Match(val kind: Kind, val isCertain: Boolean, val isLastWord: Boolean)

    /** On its own this is the frozen kind; "Kettle Chips" and "choc chip" are not. */
    private const val CHIPS = "chip"

    /**
     * The kind named last in the product's name, since that is what it is: "milk chocolate" is chocolate. A brand or a
     * phrase counts for more than a single word after it, which may be a flavour: "Tayto Smoky Bacon" is crisps.
     */
    private fun match(words: List<String>): Match? {
        val singular = words.map(Reading::singular)
        if (singular == listOf(CHIPS)) return Match(phrases.getValue(CHIPS), true, true)
        var possible: Match? = null
        for (end in words.size downTo 1) {
            for (length in minOf(LONGEST_PHRASE, end) downTo 1) {
                val phrase = singular.subList(end - length, end).joinToString(" ")
                val kind = phrases[phrase] ?: continue
                val match = Match(kind, length > 1 || phrase in certain, end == words.size)
                if (match.isCertain) return match
                possible = possible ?: match
            }
            val word = singular[end - 1]
            if (word != words[end - 1] || words.size == 1) possible = possible ?: inPlural[word]?.let { Match(it, false, end == words.size) }
        }
        return possible
    }

    /** Null when the name says nothing, or says something its category contradicts: "hand cream" is not cream. */
    fun of(reading: Reading): String? {
        val match = match(reading.words) ?: return null
        return match.kind.label.takeIf { match.kind.category == categoryOf(reading, match) }
    }

    /**
     * The category guess for the walking order, corrected where British names mislead it: "Cadbury Dairy Milk" is not dairy
     * and "Tayto Cheese & Onion" is not a vegetable. It is left alone where it goes by "frozen", "tinned", "dog" or "baby".
     */
    fun categoryOf(reading: Reading): Category? = categoryOf(reading, match(reading.words))

    private fun categoryOf(reading: Reading, match: Match?): Category? {
        val guess = Categories.of(reading.key)
        return when {
            match == null || guess in BY_MARKER -> guess
            match.isCertain -> match.kind.category
            else -> guess ?: match.kind.category.takeIf { match.isLastWord }
        }
    }

    private val BY_MARKER = setOf(FROZEN, CANNED, PET, BABY)

    /** The department that [enough] of the products belong to, given how many there are of each kind. */
    fun department(counts: List<Map.Entry<String, Int>>, enough: Int): String? =
        departments.firstOrNull { (_, kinds) -> counts.sumOf { if (it.key in kinds) it.value else 0 } >= enough }?.first
}
