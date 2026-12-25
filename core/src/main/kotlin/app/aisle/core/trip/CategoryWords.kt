package app.aisle.core.trip

import app.aisle.core.trip.Category.*

/** The words behind [Categories]. Entries may be written in singular or plural; both are found. */
internal object CategoryWords {
    const val LONGEST_PHRASE = 4

    /** Crude on purpose: it only has to treat an entry and an item the same way, not produce real words. */
    fun singular(word: String): String = when {
        word.length <= 3 || word.endsWith("ss") -> word
        word.endsWith("ies") && word.length > 4 -> word.dropLast(3) + "y"
        word.endsWith("ie") -> word.dropLast(2) + "y"
        word.endsWith("oes") || word.endsWith("ches") || word.endsWith("shes") || word.endsWith("xes") ||
            word.endsWith("sses") -> word.dropLast(2)
        word.endsWith("s") -> word.dropLast(1)
        else -> word
    }

    /** Words whose plural means something else than their singular: pepper is a spice, peppers are vegetables, wheats are a cereal. */
    val pluralOnly: Map<String, Category> = mapOf("peppers" to PRODUCE, "greens" to PRODUCE, "wheats" to BREAKFAST)

    private val HERBS = "basil, parsley, cilantro, coriander, dill, thyme, rosemary, sage, mint, chives, tarragon"

    val herbs: Set<String> = entries(HERBS).toSet()

    private val byCategory: Map<Category, String> = mapOf(
        PRODUCE to """
            $HERBS, herbs, fruit, vegetables, veg, veggies, produce, salad, salad kit, salad mix, coleslaw mix,
            apple, gala, fuji, honeycrisp, granny smith, pink lady, banana, plantain, orange, mandarin, clementine,
            tangerine, satsuma, cuties, grapefruit, lemon, lime, pear, peach, nectarine, plum, apricot, cherry,
            grape, berry, strawberry, blueberry, raspberry, blackberry, cranberry, melon, watermelon, cantaloupe,
            honeydew, pineapple, mango, papaya, kiwi, pomegranate, fig, date, coconut, avocado, passion fruit,
            dragon fruit, lychee, rhubarb, tomato, potato, russet, yukon gold, sweet potato, yam, onion, scallion,
            spring onion, green onion, shallot, leek, garlic, ginger, carrot, celery, celeriac, cucumber, lettuce,
            romaine, iceberg, butter lettuce, arugula, rocket, spinach, kale, chard, cabbage, bok choy, pak choi,
            brussels sprouts, sprouts, bean sprouts, broccoli, broccolini, cauliflower, asparagus, artichoke,
            green bean, string bean, runner bean, snap pea, snow pea, sugar snap pea, mangetout, corn,
            corn on the cob, sweetcorn, eggplant, aubergine, zucchini, courgette, squash, butternut squash,
            spaghetti squash, acorn squash, pumpkin, mushroom, portobello, radish, turnip, parsnip, beet, beetroot,
            swede, rutabaga, okra, fennel, jicama, lemongrass, bell pepper, red pepper, green pepper, yellow pepper,
            orange pepper, sweet pepper, chili pepper, jalapeno, jalapeno pepper, habanero, serrano, poblano,
            chilli, chile, collard greens, mustard greens, mixed greens, salad greens, spring greens, spring mix,
            tofu,
            ginger root, garlic clove, garlic bulb, broccoli crown, broccoli floret, cauliflower floret, meyer lemon,
            navel orange, blood orange, key lime, veggie tray, fruit tray, microgreens, persimmon, guava, tomatillo,
            endive, radicchio, watercress, kiwifruit, tempeh
        """,
        BAKERY to """
            bread, sourdough, baguette, ciabatta, focaccia, brioche, rye, loaf, roll, bread roll, bun, hot dog bun,
            burger bun, hamburger bun, bagel, muffin, english muffin, croissant, danish, pastry, scone, crumpet,
            doughnut, donut, tortilla, wrap, pita, naan, flatbread, cake, cupcake, cheesecake, pie, tart,
            cinnamon roll, brownie, challah, pizza dough,
            breadstick, hoagie roll, eclair
        """,
        DELI to """
            deli, ham, salami, prosciutto, pastrami, bologna, mortadella, pepperoni, lunch meat, lunchmeat,
            cold cuts, sandwich meat, sliced turkey, sliced ham, sliced chicken, roast beef, corned beef, hummus,
            houmous, tzatziki, guacamole, potato salad, pasta salad, macaroni salad, chicken salad, tuna salad,
            egg salad, coleslaw, rotisserie chicken, sushi, sushi roll, sandwich, pate, antipasto, charcuterie,
            lunchables
        """,
        MEAT to """
            meat, beef, steak, ribeye, sirloin, brisket, mince, chuck roast, pot roast, roast, veal, lamb, mutton,
            venison, pork, pork chop, chop, tenderloin, rib, bacon, sausage, bratwurst, brat, chorizo, kielbasa,
            hot dog, frankfurter, wiener, chicken, chicken breast, chicken thigh, chicken wing, chicken leg,
            drumstick, breast, thigh, wing, turkey, duck, burger, hamburger, burger patty, patty, meatball,
            ground turkey, ground chicken, liver, oxtail,
            filet mignon, pork loin, pork shoulder, pork butt, pulled pork, carnitas, tri tip, london broil, frank,
            lamb shank
        """,
        SEAFOOD to """
            fish, seafood, salmon, cod, tilapia, halibut, haddock, trout, catfish, sea bass, snapper, mahi mahi,
            swordfish, mackerel, fresh tuna, tuna steak, ahi tuna, shrimp, prawn, crab, crab leg, crab cake,
            lobster, scallop, clam, mussel, oyster, squid, calamari, octopus, crawfish, fish fillet, salmon fillet,
            cod fillet, tilapia fillet,
            crab meat, crab stick, flounder, sole, perch, grouper, lox
        """,
        DAIRY to """
            milk, almond milk, oat milk, soy milk, rice milk, cashew milk, chocolate milk, buttermilk, kefir, skyr,
            dairy, almondmilk, oatmilk, soymilk, oat drink, almond drink, soy drink, soya drink, soya milk, cream,
            heavy cream, whipping cream, whipped cream, double cream, sour cream, creme fraiche, half and half,
            half half, creamer, coffee creamer, butter, margarine, ghee, yogurt, yoghurt, yogurt drink, cheese,
            cream cheese, cottage cheese, string cheese, cheese stick, cheese slice, cheddar, mozzarella, parmesan,
            parmigiano, feta, brie, camembert, gouda, swiss, provolone, ricotta, monterey jack, pepper jack,
            colby jack, colby, goat cheese, mascarpone, halloumi, paneer, cheese curd, babybel, baby bel,
            biscuit dough, cookie dough,
            half n half, eggnog, chobani, oikos, fage, yoplait, activia, lactaid, go gurt, coffee mate, quark
        """,
        EGGS to "egg, egg white, liquid egg",
        FROZEN to """
            ice cream, ice cream bar, ice cream sandwich, ice, ice cube, sorbet, sherbet, gelato, popsicle, ice pop,
            ice lolly, pizza, waffle, french fries, fries, oven chips, sweet potato fries, tater tots, hash browns,
            onion ring, fish stick, fish finger, chicken nugget, nugget, chicken tender, chicken strip, corn dog,
            egg roll, spring roll, pot pie, tv dinner, burrito, veggie burger, mozzarella stick, potsticker,
            dumpling, edamame, cool whip, cauliflower rice, garlic bread, pea,
            hot pocket, bagel bite, pizza roll, hashbrown, eggo, taquito, pierogi, texas toast, salmon burger,
            lean cuisine
        """,
        CANNED to """
            soup, broth, stock, bouillon, stock cube, chili, stew, bean, black bean, kidney bean, pinto bean,
            baked bean, refried bean, butter bean, cannellini bean, garbanzo, garbanzo bean, chickpea,
            pork and beans, tuna, sardine, anchovy, spam, coconut milk, coconut cream, baby corn, creamed corn,
            tomato sauce, tomato paste, tomato puree, passata, diced tomato, crushed tomato, stewed tomato,
            chopped tomato, sun dried tomato, applesauce, apple sauce, cranberry sauce, fruit cocktail, olive,
            pickle, gherkin, caper, sauerkraut, kimchi, roasted red pepper, hearts of palm, artichoke heart,
            water chestnut, bamboo shoot,
            chowder, pineapple chunk, pineapple slice, crushed pineapple, rotel, manwich, vienna sausage, chunk chicken, diced green chile, pepperoncini, hominy,
            spaghettios
        """,
        PASTA_RICE to """
            pasta, spaghetti, penne, macaroni, fettuccine, linguine, lasagna, lasagne, rigatoni, fusilli, farfalle,
            orzo, ziti, ravioli, tortellini, gnocchi, noodle, egg noodle, rice noodle, ramen, udon, soba,
            vermicelli, mac and cheese, mac cheese, mac n cheese, macaroni and cheese, macaroni cheese, rice,
            brown rice, risotto, arborio, couscous, quinoa, bulgur, barley, farro, lentil, split pea, polenta,
            rice paper, dry bean,
            rotini, angel hair, bow tie, bowtie, capellini, manicotti, tagliatelle, pappardelle, pasta shell,
            jumbo shell, rice a roni, hamburger helper
        """,
        BAKING to """
            flour, sugar, brown sugar, powdered sugar, icing sugar, sweetener, stevia, splenda, baking soda,
            baking powder, bicarbonate of soda, bicarb, yeast, cornstarch, corn starch, cornflour, cornmeal,
            corn syrup, molasses, cocoa, cocoa powder, chocolate chip, baking chocolate, vanilla, vanilla extract,
            vanilla bean, almond extract, extract, food coloring, sprinkles, frosting, icing, cake mix, brownie mix,
            muffin mix, cookie mix, bread mix, cornbread mix, pie crust, pie filling, pumpkin puree,
            graham cracker crust, condensed milk, evaporated milk, powdered milk, milk powder, marshmallow, gelatin,
            jello, pudding mix, breadcrumb, bread crumb, panko, shredded coconut, coconut flakes, almond flour,
            coconut flour, cream of tartar, shortening, crisco, pine nut, pectin, rose water,
            corn meal, agave, agave nectar, chocolate morsel, bisquick, almond meal, xanthan gum, monk fruit, pie shell,
            cupcake liner
        """,
        SPICES to """
            spice, seasoning, salt, pepper, black pepper, lemon pepper, peppercorn, red pepper flake, pepper flake,
            chili flake, chili powder, garlic powder, onion powder, garlic salt, curry powder, mustard powder,
            ground ginger, cinnamon, cinnamon stick, cumin, paprika, turmeric, oregano, bay leaf, bay leaves,
            nutmeg, clove, cardamom, allspice, cayenne, cayenne pepper, saffron, garam masala, italian seasoning,
            taco seasoning, everything bagel seasoning, pumpkin pie spice, coriander seed, mustard seed,
            sesame seed, poppy seed, fennel seed, celery salt, msg, dry rub, rub, taco mix, ranch mix, gravy mix,
            salt and pepper,
            crushed red pepper, old bay, adobo
        """,
        OILS_SAUCES to """
            oil, olive oil, vegetable oil, canola oil, sesame oil, coconut oil, cooking spray, vinegar, sauce,
            pasta sauce, spaghetti sauce, pizza sauce, marinara, alfredo, pesto, salsa, ketchup, catsup, mustard,
            mayo, mayonnaise, aioli, relish, dressing, salad dressing, ranch, bbq sauce, barbecue sauce, soy sauce,
            tamari, hot sauce, sriracha, tabasco, fish sauce, worcestershire, worcestershire sauce, teriyaki,
            hoisin, tahini, gravy, curry paste, miso, marinade, horseradish, chutney, cooking wine, queso,
            enchilada sauce, buffalo sauce, steak sauce, tartar sauce,
            oil spray, a1, red hot, cholula, aminos, gochujang, harissa, wasabi
        """,
        BREAKFAST to """
            cereal, cheerios, corn flakes, cornflakes, rice krispies, granola, muesli, oat, oatmeal, porridge,
            grits, cream of wheat, cream of rice, weetabix, pancake, pancake mix, waffle mix, syrup, maple syrup,
            honey, jam, jelly, marmalade, preserves, conserve, fruit spread, chocolate spread, peanut butter spread,
            shredded wheat, raisin bran, bran flakes, bran, peanut butter, almond butter, cashew butter, nut butter,
            apple butter, cookie butter, sunflower butter, peanut butter and jelly, nutella, marmite, vegemite,
            pop tart, breakfast bar,
            frosted flakes, lucky charms, mini wheat, frosted mini wheat, special k, chex, cinnamon toast crunch,
            froot loops, fruit loops, grape nuts, cap n crunch, cocoa puffs, fruity pebbles, cocoa pebbles, all bran,
            sunflower seed butter, peanut butter powder
        """,
        SNACKS to """
            snack, wafer, oatcake, goldfish, kettle corn, pop corn, fruit bar, nut bar, dark chocolate, chip,
            potato chip, tortilla chip, corn chip, pita chip, crisps, salt and vinegar chip, doritos, cheetos,
            fritos, pringles, tostitos, cracker, ritz, triscuit, wheat thins, graham cracker, saltine, rice cake,
            rice cracker, pretzel, popcorn, cheez it, cheese puff, cookie, oreo, digestive, digestive biscuit,
            chocolate, chocolate bar, milk chocolate, candy, candy bar, sweets, gum, chewing gum, mints,
            breath mint, gummy, gummy bear, jelly bean, licorice, lollipop, peanut butter cup, chocolate egg, nut,
            peanut, almond, cashew, walnut, pecan, pistachio, hazelnut, macadamia, mixed nuts, sunflower seed,
            pumpkin seed, trail mix, raisin, prune, craisin, dried fruit, fruit snack, fruit roll up, fruit cup,
            pudding cup, granola bar, protein bar, energy bar, cereal bar, kind bar, jerky, beef jerky, beef stick,
            rice crispy treat, rice krispy treat, bean dip, seaweed snack,
            taco shell, tostada, veggie straw, popping corn, takis, chips ahoy, snickers, twix, kit kat, skittles,
            starburst, m ms, reeses, reese s, reese s cup, hershey, hershey s, candy cane, swedish fish, sour patch kids,
            tootsie roll, jolly rancher, clif bar, nature valley bar, fig bar, fig newton, larabar, rxbar, chex mix,
            shortbread, biscotti, pork rind, slim jim, sunchips, sun chips, funyuns, lays, ruffles, pudding
        """,
        DRINKS to """
            drink, water, sparkling water, seltzer water, seltzer, club soda, tonic, tonic water, coconut water,
            la croix, soda, pop, soft drink, coke, coca cola, diet coke, pepsi, sprite, 7up, dr pepper,
            mountain dew, fanta, root beer, ginger ale, ginger beer, juice, orange juice, apple juice, lemonade,
            cider, apple cider, squash drink, smoothie, shake, protein shake, cappuccino, latte, v8, iced tea, tea,
            tea bag, chai, matcha, kombucha, coffee, coffee bean, espresso, cold brew, coffee pod, k cup,
            light roast, medium roast, dark roast, decaf, hot chocolate, hot cocoa, gatorade, powerade,
            sports drink, energy drink, red bull, electrolyte,
            redbull, monster energy, celsius, perrier, pellegrino, topo chico, bubly, poppi, olipop, schweppes, fresca,
            canada dry, mtn dew, kool aid, crystal light, capri sun, oj, pedialyte, folgers, nespresso, nescafe
        """,
        ALCOHOL to """
            beer, lager, ale, ipa, stout, wine, red wine, white wine, rose wine, champagne, prosecco, sake,
            hard cider, hard seltzer, white claw, vodka, gin, rum, whiskey, whisky, bourbon, scotch, tequila,
            brandy, liqueur, vermouth, liquor, spirits,
            bud light, budweiser, coors, coors light, miller lite, corona, modelo, heineken, guinness, pinot noir,
            pinot grigio, cabernet, cabernet sauvignon, sauvignon blanc, merlot, chardonnay, riesling, malbec, moscato
        """,
        HOUSEHOLD to """
            paper towel, paper roll, kitchen roll, kitchen towel, kitchen paper, toilet paper, toilet roll,
            loo roll, bath tissue, tissue, kleenex, napkin, paper plate, paper cup, plastic cup, solo cup,
            plastic fork, plastic cutlery, straw, toothpick, trash bag, garbage bag, bin bag, bin liner,
            freezer bag, sandwich bag, ziploc, ziploc bag, storage bag, lunch bag, foil, aluminum foil,
            aluminium foil, tin foil, plastic wrap, saran wrap, cling film, parchment paper, wax paper,
            baking paper, coffee filter, water filter, dish soap, dishwashing liquid, washing up liquid,
            dishwasher tablet, dishwasher pod, dishwasher detergent, rinse aid, detergent, laundry detergent,
            laundry pod, washing powder, fabric softener, dryer sheet, stain remover, bleach, cleaner,
            glass cleaner, toilet cleaner, bathroom cleaner, all purpose cleaner, windex, lysol, clorox,
            disinfectant, disinfecting wipe, clorox wipe, lysol wipe, cleaning wipe, sponge, scrub brush,
            dish brush, scouring pad, steel wool, mop, broom, rubber glove, battery, light bulb, lightbulb, candle,
            match, lighter, air freshener, febreze, drain cleaner, bug spray, ant trap, duct tape, charcoal,
            tide, tide pod, downy, cascade, swiffer, swiffer pad, charmin, bounty, magic eraser, pine sol, oxiclean,
            air filter, furnace filter, rock salt, paper bowl, plastic spoon
        """,
        PERSONAL_CARE to """
            toothpaste, toothbrush, floss, dental floss, mouthwash, shampoo, conditioner, deodorant, soap, bar soap,
            body wash, shower gel, hand sanitizer, lotion, moisturizer, sunscreen, sunblock, sun cream, chapstick,
            lip balm, razor, razor blade, shaving cream, shaving foam, aftershave, cotton ball, cotton swab,
            cotton pad, q tip, tampon, maxi pad, sanitary pad, panty liner, wet wipe, face wipe, makeup, mascara,
            lipstick, nail polish, nail polish remover, hair dye, hair spray, hairspray, hair gel, hair tie,
            micellar water, contact solution, eye drops, vitamin, multivitamin, supplement, fish oil, melatonin,
            advil, tylenol, ibuprofen, acetaminophen, paracetamol, aspirin, pain reliever, cough drop, cough syrup,
            cough medicine, cold medicine, allergy medicine, medicine, antacid, tums, pepto bismol,
            milk of magnesia, epsom salt, band aid, bandaid, bandage, plasters, first aid kit, neosporin, vaseline,
            petroleum jelly, essential oil, condom, cocoa butter, shea butter,
            soap bar, rubbing alcohol, hydrogen peroxide, vitamin b, vitamin c, vitamin d, vitamin e, claritin,
            zyrtec, benadryl, nyquil, dayquil, mucinex, bubble bath, flosser
        """,
        BABY to """
            diaper, nappy, pull ups, huggies, pampers, baby wipe, baby food, baby formula, infant formula, formula,
            baby bottle, baby cereal, baby powder, baby oil, baby lotion, diaper cream, rash cream, pacifier,
            sippy cup,
            enfamil, similac
        """,
        PET to "kibble, bird seed, bird food, birdseed, fish food, goldfish food, catnip, " +
            "flea treatment, milk bone, fancy feast, friskies, meow mix",
    )

    /** "hand cream", "face wash": what the body part turns into personal care. */
    private val bodyPhrases: List<String> =
        listOf("hand", "face", "facial", "body", "foot", "hair", "eye", "skin", "lip", "nail").flatMap { part ->
            listOf("cream", "wash", "soap", "lotion", "oil", "butter", "mask", "scrub", "gel", "spray", "wipe")
                .map { "$part $it" }
        }

    val phrases: Map<String, Category> = buildMap {
        for ((category, words) in byCategory) for (entry in entries(words)) put(entry, category)
        for (phrase in bodyPhrases) put(phrase, PERSONAL_CARE)
    }

    fun entries(words: String): List<String> =
        words.split(',').map { entry -> entry.trim().split(Regex("\\s+")).joinToString(" ", transform = ::singular) }
}
