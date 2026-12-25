package app.aisle.core.map

/** A shop in a small town, with the names its labels have, and what customers there ask for in their own words. */
internal object TownShop {
    private const val SHELVES = """
        # Front
        Bananas Loose, Pink Lady Apples 6 Pack, Bramley Cooking Apples 1kg, Conference Pears 4 Pack, Easy Peelers 600g, Lemons 4 Pack
        Rooster Potatoes 2kg, Carrots 1kg, Brown Onions 1kg, Garlic 3 Pack, Root Ginger Loose, White Closed Cup Mushrooms 250g, Mixed Peppers 3 Pack
        Iceberg Lettuce Each, Cucumber Whole, Cherry Tomatoes 330g, Spring Onions Bunch, Fresh Basil Pot, Brussels Sprouts 500g, Savoy Cabbage Each
        # Bakery wall
        Brennans Family Pan 800g, Irwins Nutty Krust 800g, Veda Malt Loaf 400g, Ormo Pancakes 6 Pack, Potato Bread 4 Pack, Soda Farls 2 Pack
        Warburtons Crumpets 6 Pack, New York Bakery Plain Bagels 5 Pack, Old El Paso Regular Tortillas 8 Pack, Kingsmill White Rolls 6 Pack
        Mr Kipling Cherry Bakewells 6 Pack, Genesis Fruit Scones 4 Pack, Schar Gluten Free White Loaf 400g
        # Fridge 1
        Dale Farm Semi Skimmed Milk 2L, Dale Farm Whole Milk 2L, Lactofree Semi Skimmed Milk 1L, Alpro Oat No Sugars 1L, Fresh Orange Juice Smooth 1L
        Dromona Butter 227g, Lurpak Spreadable 500g, Flora Original 450g, Stork Baking Block 250g, Free Range Eggs Large 12 Pack
        Coleraine Mature Cheddar 350g, Cheestrings Original 8 Pack, Philadelphia Original 165g, Galbani Mozzarella 125g, Dairylea Triangles 8 Pack
        # Fridge 2
        Muller Corner Strawberry 6 Pack, Activia Prunes 4 Pack, Petits Filous Strawberry 6 Pack, Avonmore Double Cream 250ml, Sour Cream 150ml
        Ambrosia Custard Pots 4 Pack, Avonmore Fresh Custard 500g, Onken Natural Set Yogurt 450g, Creme Fraiche 200ml
        Sabra Classic Houmous 200g, Coleslaw 300g, Denny Honey Roast Ham 100g, Mattessons Smoked Pork Sausage 160g, Ginsters Cornish Pasty 180g
        # Meat counter
        Steak Mince 500g, Diced Beef 400g, Chicken Fillets 4 Pack, Whole Chicken 1.6kg, Cookstown Pork Sausages 8 Pack, Denny Back Bacon 200g
        Vegetable Roll 300g, Pork Chops 2 Pack, Lamb Mince 400g, Beef Burgers 4 Pack, Salmon Fillets 2 Pack, Smoked Haddock 250g
        # Aisle 1
        Heinz Beanz 415g, Batchelors Mushy Peas 300g, Napolina Chopped Tomatoes 400g, Napolina Red Kidney Beans 400g, Princes Tuna Chunks In Brine 145g
        Del Monte Pineapple Slices 435g, Princes Corned Beef 340g, Heinz Cream Of Tomato Soup 400g, Green Giant Sweetcorn 198g, Epicure Lentils 400g
        John West Sardines In Tomato Sauce 120g, Ye Olde Oak Hot Dogs 400g, Napolina Coconut Milk 400ml, Napolina Tomato Puree 200g
        Roma Spaghetti 500g, Barilla Penne Rigate 500g, Uncle Bens Long Grain Rice 1kg, Tilda Basmati 500g, Ainsley Harriott Couscous 100g
        Sharwoods Medium Egg Noodles 250g, Pot Noodle Chicken And Mushroom 90g, Dolmio Bolognese Original 500g, Pataks Tikka Masala 450g
        # Aisle 2
        Neills Plain Flour 1.5kg, Neills Self Raising Flour 1.5kg, Dr Oetker Baking Powder 170g, Brown & Polson Cornflour 250g, Dr Oetker Bicarbonate Of Soda 200g
        Silver Spoon Caster Sugar 500g, Tate & Lyle Granulated 1kg, Tate & Lyle Icing Sugar 500g, Lyles Golden Syrup 454g, Lyles Black Treacle 454g
        Dr Oetker Vanilla Extract 35ml, Whitworths Sultanas 325g, Whitworths Ground Almonds 150g, Atora Light Shredded Suet 200g, Birds Custard Powder 300g
        Allinson Easy Bake Yeast 100g, Dr Oetker Hundreds And Thousands 65g, Hartleys Raspberry Jelly 135g, Bournville Cocoa Powder 250g
        Schwartz Ground Cinnamon 39g, Schwartz Paprika 40g, Saxa Table Salt 750g, Schwartz Ground Black Pepper 33g, Bay Leaves 5g
        Paxo Sage And Onion Stuffing 170g, Bisto Gravy Granules 190g, Oxo Beef Cubes 12 Pack, Knorr Chicken Stock Pots 4 Pack
        # Aisle 3
        Heinz Tomato Ketchup 460g, HP Sauce 450g, Hellmanns Real Mayonnaise 400g, Colmans English Mustard 170g, Sarsons Malt Vinegar 250ml, Heinz Salad Cream 425g
        Branston Pickle 360g, Mrs Elswood Gherkins 540g, Baxters Beetroot 340g, Crespo Pitted Olives 160g, Kikkoman Soy Sauce 150ml, Lea & Perrins Worcestershire 150ml
        Napolina Olive Oil 500ml, Mazola Sunflower Oil 1L, Bonne Maman Strawberry Conserve 370g, Robertsons Marmalade Thick Cut 454g, Rowse Runny Honey 340g
        Sun Pat Smooth Peanut Butter 400g, Marmite 250g, Nutella 400g
        # Aisle 4
        Kelloggs Corn Flakes 500g, Weetabix 24 Pack, Flahavans Progress Oatlets 1kg, Alpen Original Muesli 550g, Nakd Cocoa Orange Bars 4 Pack
        Punjana Tea 80 Pack, Twinings Peppermint 20 Pack, Nescafe Gold Blend 95g, Lavazza Rossa Ground 250g, Cadbury Drinking Chocolate 500g
        McVities Digestives 400g, McVities Jaffa Cakes 10 Pack, Jacobs Cream Crackers 200g, Tunnocks Caramel Wafers 8 Pack, Paterson Rough Oatcakes 250g
        Ryvita Dark Rye 250g, Jacobs Fig Rolls 200g
        # Aisle 5
        Tayto Cheese & Onion 6 Pack, Pringles Original 165g, Doritos Tangy Cheese 180g, KP Salted Peanuts 250g, Butterkist Toffee Popcorn 170g
        Cadbury Dairy Milk 180g, Galaxy Smooth 100g, Maltesers Pouch 102g, Haribo Starmix 140g, Fox's Glacier Mints 130g, Extra Peppermint Gum 10 Pack
        Coca Cola 2L, Diet Coke 2L, Maine Brown Lemonade 1L, Schweppes Tonic Water 1L, Robinsons Orange Squash 1L, Ballygowan Still 1.5L, Lucozade Energy 900ml
        Tropicana Apple 900ml, Ribena Blackcurrant 850ml
        # Aisle 6
        Andrex Classic Clean 9 Pack, Regina Blitz 2 Pack, Kleenex Balsam 64 Pack, Fairy Original Washing Up 433ml, Finish Quantum 30 Pack, Persil Non Bio 25 Wash
        Comfort Pure 750ml, Domestos Thick Original 750ml, Flash All Purpose Lemon 1L, Dettol Surface Cleanser 500ml, Spontex Scourers 4 Pack, Bacofoil 10m
        Cling Film 30m, Bin Bags 20 Pack, Bryant & May Matches 3 Pack, Duracell AA 4 Pack, Tea Light Candles 25 Pack, Zip Firelighters 28 Pack
        Pedigree Chum Chunks In Jelly 6 Pack, Bakers Beef And Veg 1kg, Whiskas In Gravy 12 Pack, Catsan Litter 5L, Wild Bird Seed 2kg
        # Aisle 7
        Head & Shoulders Classic Clean 250ml, Pantene Smooth And Sleek 360ml, Colgate Total 75ml, Listerine Coolmint 500ml, Dove Beauty Bar 2 Pack
        Radox Feel Refreshed 250ml, Sure Cotton Dry 150ml, Gillette Mach 3 Blades 4 Pack, Always Ultra Normal 14 Pack, Tampax Regular 20 Pack
        Panadol 16 Pack, Nurofen 200mg 16 Pack, Elastoplast Fabric 20 Pack, Johnsons Cotton Buds 200 Pack, Cotton Wool Pads 100 Pack, Strepsils Honey And Lemon 24 Pack
        Pampers Baby Dry Size 4 44 Pack, Huggies Pure Wipes 56 Pack, Aptamil First 800g, Ellas Kitchen Carrots Apples 120g
        # Freezers
        Birds Eye Garden Peas 800g, McCain Home Chips 1.5kg, Birds Eye Cod Fish Fingers 10 Pack, Goodfellas Pepperoni 340g, Aunt Bessies Yorkshires 12 Pack
        Carte Dor Vanilla 900ml, Magnum Classic 4 Pack, Mini Milks 10 Pack, Ice Cubes 2kg, Quorn Mince 300g, Birds Eye Potato Waffles 10 Pack
        # Wines and beer
        Guinness Draught 4 Pack, Harp Lager 10 Pack, Magners Original 4 Pack, Casillero Del Diablo Merlot 75cl, Blossom Hill White 75cl, Freixenet Prosecco 75cl
        Smirnoff Red 70cl, Gordons 70cl, Bushmills Original 70cl
    """

    /** What is asked, and what would do. A thing this shop has not got ends in nothing. */
    private const val QUESTIONS = """
        cornflour = Cornflour; corn flour = Cornflour; bread soda = Bicarbonate; baking soda = Bicarbonate; bicarb = Bicarbonate; treacle = Black Treacle
        golden syrup = Golden Syrup; suet = Suet; vanilla essence = Vanilla Extract; vanilla = Vanilla Extract, Carte Dor; raisins = Sultanas; sultanas = Sultanas
        ground almonds = Ground Almonds; almonds = Ground Almonds; sprinkles = Hundreds; hundreds and thousands = Hundreds; jelly = Raspberry Jelly
        yeast = Yeast; cocoa = Cocoa Powder; icing sugar = Icing; caster sugar = Caster; sugar = Caster, Granulated, Icing; white sugar = Granulated, Caster
        self raising = Self Raising; plain flour = Plain Flour; flour = Plain Flour, Self Raising, Cornflour; custard powder = Custard Powder; custard = Custard
        cinnamon = Cinnamon; black pepper = Black Pepper; salt = Table Salt; bay leaves = Bay; stuffing = Stuffing; gravy = Gravy; stock cubes = Oxo, Stock Pots
        oxo = Oxo; spices = Cinnamon, Paprika, Pepper, Salt, Bay; ketchup = Ketchup; red sauce = Ketchup; brown sauce = HP Sauce; mayo = Mayonnaise; mustard = Mustard
        vinegar = Vinegar; gherkins = Gherkins; pickles = Pickle, Gherkins; beetroot = Beetroot; olives = Olives; soy sauce = Soy Sauce; soya sauce = Soy Sauce
        worcester sauce = Worcestershire; olive oil = Olive Oil; cooking oil = Olive Oil, Sunflower Oil; sunflower oil = Sunflower; jam = Conserve; strawberry jam = Conserve
        marmalade = Marmalade; honey = Runny Honey; peanut butter = Peanut Butter; nutella = Nutella; chocolate spread = Nutella; beans = Beanz, Kidney Beans
        baked beans = Beanz; tin of beans = Beanz, Kidney Beans; kidney beans = Kidney; mushy peas = Mushy; tinned tomatoes = Chopped Tomatoes; chopped tomatoes = Chopped Tomatoes
        tomato puree = Puree; tuna = Tuna; sardines = Sardines; corned beef = Corned Beef; tomato soup = Tomato Soup; soup = Soup; sweetcorn = Sweetcorn; lentils = Lentils
        hot dogs = Hot Dogs; coconut milk = Coconut Milk; pineapple = Pineapple; spaghetti = Spaghetti; pasta = Spaghetti, Penne; rice = Rice, Basmati; couscous = Couscous
        cous cous = Couscous; noodles = Noodle; pasta sauce = Dolmio; curry sauce = Tikka; cornflakes = Corn Flakes; corn flakes = Corn Flakes; porridge = Oatlets; oats = Oatlets
        cereal = Corn Flakes, Weetabix, Oatlets, Muesli; muesli = Muesli; tea bags = Punjana, Peppermint 20; tea = Punjana, Peppermint 20; peppermint tea = Peppermint 20
        coffee = Nescafe, Lavazza; ground coffee = Lavazza; hot chocolate = Drinking Chocolate; biscuits = Digestives, Jaffa, Wafers, Fig Rolls; crackers = Cream Crackers
        cream crackers = Cream Crackers; jaffa cakes = Jaffa; oatcakes = Oatcakes; crisps = Tayto, Pringles, Doritos; nuts = Peanuts, Almonds; popcorn = Popcorn
        chocolate = Dairy Milk, Galaxy, Maltesers; sweets = Haribo, Mints; mints = Mints; chewing gum = Gum; coke = Coca Cola, Diet Coke; lemonade = Lemonade
        tonic water = Tonic; squash = Robinsons; water = Ballygowan; diluting juice = Robinsons, Ribena; apple juice = Tropicana; orange juice = Orange Juice
        loo roll = Andrex; toilet paper = Andrex; toilet roll = Andrex; kitchen roll = Regina; tissues = Kleenex; washing up liquid = Fairy; dishwasher tablets = Finish
        washing powder = Persil; fabric softener = Comfort; bleach = Domestos; scouring pads = Scourers; tin foil = Bacofoil; foil = Bacofoil; cling film = Cling Film
        bin bags = Bin Bags; black bags = Bin Bags; matches = Matches; batteries = Duracell; candles = Tea Light; firelighters = Firelighters; dog food = Pedigree, Bakers
        cat food = Whiskas; cat litter = Litter; bird seed = Bird Seed; shampoo = Head & Shoulders, Pantene; toothpaste = Colgate; mouthwash = Listerine; soap = Dove
        shower gel = Radox; deodorant = Sure; razors = Gillette; sanitary towels = Always; tampons = Tampax; paracetamol = Panadol; headache tablets = Panadol, Nurofen
        plasters = Elastoplast; cotton buds = Cotton Buds; cotton wool = Cotton Wool; nappies = Pampers; baby wipes = Wipes; baby milk = Aptamil; baby food = Ellas
        peas = Peas; frozen peas = Garden Peas; chips = Home Chips; fish fingers = Fish Fingers; pizza = Goodfellas; yorkshire puddings = Yorkshires; ice cream = Carte Dor, Magnum
        ice lollies = Mini Milks, Magnum; ice = Ice Cubes; waffles = Waffles; veggie mince = Quorn; mince = Steak Mince, Lamb Mince, Quorn; beef mince = Steak Mince
        chicken = Chicken Fillets, Whole Chicken; chicken breasts = Chicken Fillets; sausages = Pork Sausages, Pork Sausage; bacon = Bacon; burgers = Burgers; fish = Salmon, Haddock, Cod
        salmon = Salmon; pork chops = Pork Chops; stewing steak = Diced Beef; ham = Ham; milk = Milk 2L, Milk 1L, Oat No; oat milk = Oat No; lactose free milk = Lactofree
        butter = Dromona, Lurpak; margarine = Flora, Stork; eggs = Eggs; cheese = Cheddar, Mozzarella, Philadelphia, Cheestrings, Dairylea; cheddar = Cheddar; mozzarella = Mozzarella
        cream cheese = Philadelphia; yogurt = Muller, Activia, Petits, Yogurt; yoghurt = Muller, Activia, Petits, Yogurt; natural yoghurt = Natural Set; double cream = Double Cream
        cream = Double Cream, Sour Cream; sour cream = Sour Cream; soured cream = Sour Cream; creme fraiche = Creme; hummus = Houmous; coleslaw = Coleslaw
        bread = Pan 800g, Krust, Loaf; gluten free bread = Gluten Free; wheaten bread = ; soda bread = Soda Farls; potato bread = Potato Bread; pancakes = Pancakes; bagels = Bagels
        wraps = Tortillas; rolls = White Rolls; scones = Scones; crumpets = Crumpets; veda = Veda; cakes = Bakewells, Scones; apples = Apples; cooking apples = Bramley
        bananas = Bananas; lemons = Lemons; oranges = Easy Peelers; satsumas = Easy Peelers; potatoes = Potatoes; spuds = Potatoes; onions = Onions; scallions = Spring Onions
        garlic = Garlic; ginger = Ginger; mushrooms = Mushrooms; peppers = Peppers; lettuce = Lettuce; cucumber = Cucumber; tomatoes = Cherry Tomatoes, Chopped Tomatoes; basil = Basil
        sprouts = Sprouts; carrots = Carrots 1kg; cabbage = Cabbage; beer = Guinness, Harp; lager = Harp; cider = Magners; red wine = Merlot; white wine = White 75cl
        prosecco = Prosecco; vodka = Smirnoff; gin = Gordons; whiskey = Bushmills; guinness = Guinness
        sellotape = ; light bulbs = ; birthday cards = ; tofu = ; hoover bags = ; envelopes = ; quinoa = ; turmeric = ; mint sauce = ; tartare sauce = ; rhubarb = ; aubergine =
        icing = Icing Sugar; tahini = ; maple syrup = ; peanut oil = ; dried apricots = ; sun cream = ; shoe polish = ; string = ; milk powder = ; baking paper = ; mince pies =
        garlic bread = ; fish sauce = ; cream soda = ; ginger beer = ; coconut oil = ; rice pudding = ; orange marmalade = Marmalade; chicken soup = ; apple sauce = ; lemon curd =
        sponge fingers = ; tea towels = ; bread flour = ; almond milk = ; ice cream cones = ; cheese biscuits = Cream Crackers; dog biscuits = ; bath salts = ; pepper spray =
    """

    private fun rows(text: String) = text.trimIndent().lines().filter(String::isNotBlank)

    /** The products by the name of their aisle, a list for each stretch of shelf. */
    val shelves: Map<String, List<List<String>>> = buildMap<String, MutableList<List<String>>> {
        var aisle = ""
        for (row in rows(SHELVES)) {
            if (row.startsWith("#")) aisle = row.drop(1).trim() else getOrPut(aisle, ::ArrayList) += row.split(',').map(String::trim)
        }
    }

    class Question(val asked: String, val wanted: List<String>) {
        fun isMetBy(name: String) = wanted.any { it in name }
    }

    val questions: List<Question> = rows(QUESTIONS).flatMap { it.split(';') }.filter(String::isNotBlank).map { one ->
        val (asked, wanted) = one.split('=')
        Question(asked.trim(), wanted.split(',').map(String::trim).filter(String::isNotEmpty))
    }
}
