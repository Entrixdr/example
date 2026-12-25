package app.aisle.core.receipt

/**
 * The same receipts with a trolley filled from barcodes: names as Open Prices contributors recorded the products, not
 * as anyone would type them. Every fourth price is lowered on purpose and a few products from other receipts are
 * added. Nothing in the matcher was changed for one of these names in particular.
 */
val HELD_OUT_PRODUCT_NAMES: List<HeldOut> = listOf(
    "121083" to """
        Organic Ground Beef 90% Lean / 10% Fat | 1 | 649 | Ground Beef
        Canned Diced Tomatoes | 1 | 87 | Diced Tomatoes
        CHILI BEANS RED BEANS MILD CHILI SAUCE | 2 | 94 | Mild Chili Beans
        Tomato sauce | 1 | 42 | Tomato Sauce
        Korma Sauce | 1 | 349 | Asian Sauces
        Dill Spears | 1 | 275 | Dill Spears
        Flour tortillas | 1 | 175 | Flour Tortillas
        Classic Franks | 1 | 85 | Classic Franks
        Mixed Veggies | 1 | 255 | Mixed Vegetables
        Kritharaki | 1 | 109 | Kritharaki Pasta
        Sundried Tomato | 1 | 249 | Sundried Tomato
        CHICKEN GYOZA POTSTICKERS | 1 | 459 | Gyoza
        Premium deli | 1 | 375 | Honey Turkey
        Red Onions | 1 | 199 | Red Onions
        Sharp ceddar cheese | 1 | 149 | Sharp Cheddar
        100% Whole Wheat Bread | 1 | 239 | WW Country Bread
        Hot Dog Buns | 1 | 135 | Hot Dog Buns
        Romaine Hearts | 1 | 399 | Romaine Hearts
        Tomatoes on Vine | 1 | - | Tomatoes on Vine
        Organic Apple Butter | 1 | 839 |
        Chicken sausage cheese burrito | 1 | 449 |
    """,
    "56083" to """
        Meatball Calzone | 1 | 699 | ENTREE MEATBALL CALZONE
        Organic Blackberries | 1 | 499 | BLACKBERRIES ORGANIC 6 O
        Milk Chocolate & Roasted Corn Bar | 1 | 1499 | HOL ALMOST A KILO OF BEL
        Organic 2% Milkfat Reduced Fat Milk | 1 | 349 | MILK ORGANIC HALF GALLON
        Green Cabbage | 1 | 199 | CABBAGE HEAD GREEN EACH
        Organic Creamy Cashew Cultured Yogurt Alternative Plain Unsweetened | 1 | 499 | YOGURT UNSWEETENED PLAIN
        Trader Joes Baby Arugula | 1 | 229 | R-SALAD ARUGULA WILD 7 O
        Organic Whole Carrots | 1 | 89 | CARROTS WHOLE ORG 1 LB
        hot Italian sausage made with pork | 1 | 649 | SAUSAGE PORK NAT CRATE F
        Organic Red Onions | 1 | 399 | ONIONS RED ORG 2 LB
        Lightly Smoked Mussels | 1 | 249 | LIGHTLY SMOKED MUSSELS I
        Little Gem Lettuce | 1 | 299 | R- LETTUCE GEM LITTLE
        Coffe bean blast | 1 | 499 | COFFEE BLAST ICE CREAM
        Mushroom Risotto | 1 | 399 | MUSHROOM RISOTTO
        50% Less Salt Dry Roasted & Salted Pistachios | 1 | 699 | 50% LESS SALT DRY RS PIS
        CHICKEN SAUSAGE BREAKFAST BURRITO | 2 | 399 | BURRITO BREAKFAST CHICKE
        Seasoned Waffle Cut Fries | 1 | 379 | FRIES SEASONED WAFFLE CU
        Giant Baked Beans in Tomato Sauce | 2 | 199 | GINT BKD BEANS IN TOMATO
        Blueberries | 2 | 499 | R-BLUEBERRIES REALLY BIG
        Plantain Chips | 1 | 179 | PLANTAIN CHIPS
        Dark Chocolate Thins with Roasted Cocoa Nibs & Sea Salt | 1 | 299 | DARK CHOCOLATE THINS NO
        Yellow Fingerling Idaho Potatoes | 1 | 229 | POTATO BAG TEENY TINY 1
        Lactose Free Milk | 1 | 399 | MILK LACTOSE FREE HG WHO
        Tartar Sauce | 1 | 349 |
        Smoked Oysters | 1 | 399 |
        Irish Potato Chips | 1 | 299 |
    """,
    "63621" to """
        Macadamia nuts | 1 | 799 | MACADAMIAS DRY ROASTED &
        Organic Non-Dairy Soy Beverage Unsweetened | 1 | 229 | ORGANIC SOY BEVERAGE ORI
        Sumo | 1 | 549 | A-MANDARIN DEKOPON 2LB B
        Chicken Gyoza Potstickers Dark Chicken Meat & Vegetable Dumplings | 1 | 349 | CHICKEN GYOZA
        grapes | 1 | 599 | GRAPES GREEN SEEDLESS OR
        Thai coconut pancakes | 1 | 379 | PANCAKE THAI COCONUT - K
        Mushroom Risotto | 1 | 399 | MUSHROOM RISOTTO
        Giant Baked Beans in Tomato Sauce | 2 | 179 | GINT BKD BEANS IN TOMATO
        Risotto Simple | 1 | 399 | RISOTTO SEMPLICE
        CHICKEN SAUSAGE BREAKFAST BURRITO | 2 | 449 | BURRITO BREAKFAST CHICKE
        Tartar Sauce | 1 | 349 | TARTAR SAUCE SQUEEZE
        NEW ENGLAND CLAM CHOWDER | 1 | 449 | NEW ENGLAND CLAM CHOWDER
        Smoked Oysters | 1 | 399 | SMOKED OYSTERS IN OLIVE
        Turkey Club Wrap | 1 | 549 | TURKEY CLUB WRAP
        CHICKEN & CHEESE TAMALES | 1 | 399 | CHICKEN & CHEESE TAMALES
        Teeny Tiny Avocados | 1 | 349 | AVOCADO BAG HASS TEENY T
        Organic White Corn Tortilla Chips | 1 | 399 | ORG NO SALT WHITE TORTIL
        Spanish Cheese Tapas Sampler | 1 | 549 | SPANISH TAPAS SAMPLER
        Irish Potato Chips | 1 | 299 | POTATO CHIPS BUTTER GARL
        Spicy Jalapeño Chicken Sausage | 1 | 379 | SAUSAGE CHICKEN JALAPENO
        Lactose Free Milk | 1 | 399 |
        Plantain Chips | 1 | 199 |
        Coconut milk | 1 | 199 |
    """,
    "63749" to """
        Flat Leaf Spinach | 1 | 179 | Flat Leaf Spinach
        Valentines Kitchen | 1 | 399 | Valentines Kitchen
        Strawberries | 1 | 289 | Strawberries
        Broccoli Florets | 1 | 95 | Broccoli Florets
        Raspberries | 1 | 269 | Raspberries
        Roasted Sea Salt Seaweed Snacks | 1 | 199 | Seaweed Snacks
        Orange Tangerine Liquid Water Enhancer | 3 | 195 | Liquid Wtr Enhancr
        CHUNKY SALSA | 1 | 179 | Mild Salsa
        Sprouted Breads | 1 | 359 | Sprouted Breads
        Organic Whole Omega-3 Milk | 2 | 439 | Org Whole Omega-3
        Organic Gluten Free Chicken Tenders | 1 | 899 | Orgnc GF Chkn tndr
        Avocado Oil Sea Salt & Vinegar Kettle Cooked Potato Chips | 1 | 299 | Avocado Oil Chips | 299
        Avocado Oil Sea Salt Kettle Cooked Potato Chips | 2 | 299 | Avocado Oil Chips | 598
        mild ITALIAN STYLE CHICKEN SAUSAGE | 1 | 249 | Chicken Sausage
        Creamy Almond Butter | 1 | 799 |
        Organic Mangos | 1 | 799 |
    """,
    "84025" to """
        Organic Raspberries | 1 | 849 | ORG RASPBERY
        Baby Bella Mushrooms Whole | 1 | 699 | ORG BELLAS
        Avocado | 1 | 599 | AVOCADOS
        A2 Organic Whole Milk Yogurt | 1 | 799 | A2YOGURT
        organic strawberries | 1 | 1199 | ORG STRWBRRY
        Women's Care Probiotic 25 Billion | 1 | 1999 | RN PROBIOTIC
        Organic mixed squash | 1 | 799 | ORG SQUASH
        Pure Baking Soda | 1 | 799 | ARM&HAMMER
        Ginger Love | 1 | 899 | SUJA GINGER
        Creamy Almond Butter | 1 | 799 | KS ALMND BTR
        Fruit Black Mission Figs | 1 | 699 | FIGS
        Tortilla Crusted Tilapia | 1 | 999 | TORT TILAPIA
        Prawn Hacao with Soy Ginger Sauce | 1 | 1549 | PRAWN HACAO
        SHINE MUSCAT | 1 | 1299 | SHINE MUSCAT
        KS3PLYTISSUE | 1 | 1599 | KS3PLYTISSUE
        4LB OG HONEY | 1 | 949 | 4LB OG HONEY
        Organic Walnuts | 1 | 1159 |
        Organic Seedless Grapes | 1 | 849 |
        Organic Original Salty-sweet Granola | 1 | 799 |
    """,
    "116886" to """
        Organic Mangos | 1 | 799 | ORG ATAULFO
        Organic Sprouted Pumpkin Seeds Sea Salt | 1 | 799 | PUMPKIN SEED
        Romaine Hearts | 1 | 699 | ORG ROMAINE
        CHERRIES | 1 | 849 | CHERRIES
        Organic Walnuts | 1 | 1159 | KS ORG WALNU
        Organic Original Salty-sweet Granola | 2 | 799 | PE GRANOLA
        Rye & Chia Bread | 1 | 899 | ALVARADO ST
        HAMI MELON | 1 | 449 | HAMI MELON
        Organic Mini Bella | 1 | 699 | ORG BELLAS
        BLACK GRAPE | 1 | 799 | BLACK GRAPE
        Avocado | 1 | 899 | AVOCADOS
        Organic Seedless Grapes | 1 | 749 | ORG GRN GRPS
        Organic kosher baby dills | 1 | 549 | BABY DILL
        Egg chicken sausage cheese burrito | 1 | 1599 | CKNSSGBURITO
        Campari Tomatoes On The Vine | 1 | 599 | COCKTAIL TOM
        ORG BANANAS | 1 | - | ORG BANANAS
        Reduced Fat Milk | 1 | 1289 | ORG 2% MILK
        Lychee | 1 | 649 | LYCHEE
        100% Pomegranate Juice | 1 | 669 | POM JUICE
        Ginger Chicken Dumplings | 1 | 1199 | LAOBAN CHIX
        Pure Baking Soda | 1 | 899 |
        Organic Raspberries | 1 | 849 |
        Prawn Hacao with Soy Ginger Sauce | 1 | 1549 |
    """,
    "uk8106" to """
        Pepsi max no caffeine | 2 | 400 | PEPSI MAX 8 PACK
        Kiwi fruit | 1 | 139 | M RIPE & READY KIWIS
        Vine Ripened Cherry Tomatoes | 1 | 135 | M VINE CHERRY TOMS
        Excellence Milk Sea Salt Caramel | 1 | 250 | LINDT EXCELLENCE BAR
        Lindor Milk Chocolate | 1 | 200 | LINDT LINDOR MILK
        Rose Harissa | 1 | 225 | M ROSE HARISSA PASTE
        4 Triple Chocolate Muffins | 1 | 150 | M CHOC MUFFINS
        Chipotle Paste | 1 | 219 | M CHIPOTLE PASTE
        Chickpeas (canned) | 1 | 110 | M ORGANIC CHICK PEAS
        Fresh Thyme | 1 | 85 | M FRESH THYME
        Fresh coriander | 1 | 85 | M FRESH CORIANDER
        Breakfast Muffins | 1 | 100 | BREAKFAST MUFFINS
        Wraps WHEAT & WHITE | 1 | 159 | MISSION WRAPS
        Tangfastics | 1 | 125 | HARIBO TANGFASTICS
        Wrigley's Extra Peppermint | 2 | 250 | WRIGLEYS GUM
        British Soured Cream | 1 | 65 | M SOURED CREAM
        Raspberries | 1 | 200 | M RASPBERRIES
        Seedless Red Grapes | 1 | 200 | M RED GRAPES
        Strawberries | 1 | 220 | M STRAWBERRIES
        Cucumber portion | 1 | 49 | M CUCUMBER PORTION
        2 Tiramisu Desserts | 1 | 200 | M KITCHEN DESSERT
        Ready to eat Crispy Salad | 1 | 89 | M CRISPY SALAD
        Total 5% Fat Greek Yogurt | 1 | 350 | FAGE YOGHURT
        Baby Spinach | 1 | 114 |
        Anchor Butter | 1 | 290 |
        French Brie | 1 | 165 |
    """,
    "uk108099" to """
        Shiitake Mushrooms | 1 | 167 | MUSHROOM
        Lactose free Mature cheddar | 1 | 228 | CHEESE
        Sweet & Crunchy Sliced Red Onion | 1 | 60 | ONIONS
        Protein Half Fat Mature Grated Cheese | 1 | 230 | ASDA CHEESE | 254
        Red Leicester with Geeta’s Premium Mango Chutney & Chilli | 1 | 250 | ASDA RED LEI
        SOFT CHEESE | 1 | 165 | SOFT CHEESE
        Utterly Butterly Lightly | 1 | 100 | SPREAD
        sizzling pork gyoza | 1 | 295 | GYOZA
        hoisin duck bao'buns | 1 | 250 | ITSU BaoBuns
        Chicken Tikka Keema | 1 | 480 | AAILA KEEMA
        Honey Sriracha Chicken Wings | 1 | 307 | B EYE Wings
        Creamy Bacon & Cheese Turnovers | 1 | 175 | Turnover
        HOT & SPICY CHICKEN THIGH BURGERS | 1 | 298 | ASDA Burger
        Mutton Pie | 1 | 225 | PR PIE
        Buttermilk Chicken Thigh Burger | 1 | 298 | ASDA Burger
        Satay Chicken Skewers | 1 | 340 | SATAY CHIK
        Teriyaki Chicken Skewers | 1 | 378 | Chik Skewers
        Lemon & Black Pepper Peri-naise | 1 | 175 | SAUCE
        70% Less Fat Salad Cream | 1 | 151 | SALAD CREAM
        Fresh whole milk | 1 | 135 |
        Pine nuts | 1 | 169 |
        Strawberries | 1 | 220 |
    """,
    "uk115161" to """
        Cream of tomato soup | 1 | 75 | CP CRM TOMATO SO
        Minestrone soup | 1 | 75 | CP MINESTRONE SO
        Sundried Tomatoes in Oil | 1 | 365 | CP SDTOMS IN SFL
        Mackerel fillets in tomato sauce | 2 | 145 | CP MACKEREL FILL
        Toasted Sesame Oil | 1 | 320 | CP TSTD SESAME O
        Fresh whole milk | 1 | 135 | CP 2 PINT WHOLE
        Anchor Butter | 1 | 290 | Anchor Salted Bu
        Mi Goreng Fry Noodles | 2 | 90 | Indmie Mi Goreng
        Grated parmesan | 1 | 175 | CP PARMIGIANO
        Baby Spinach | 1 | 115 | CP Spinach Salad
        Co Op Double Cream | 1 | 190 | CP FRSH DBL CRM
        Chicken Breast Mini Fillets | 1 | 400 | CP CHICK MINI FI
        Chicken fillet | 1 | 500 | CP BRIT CHICKEN
        Onions | 2 | 110 | CP ONIONS
        Carrots | 1 | 60 | CP CARROTS
        Sweetheart Cabbage | 1 | 75 | CP S/HEART CBBGE
        Soft white bathroom tissue | 1 | 225 | CP SFT BTH TIS W
        Vine Ripened Cherry Tomatoes | 1 | 135 |
        Salted English Butter | 1 | 189 |
        Milk Chocolate | 1 | 195 |
    """,
    "uk119908" to """
        Milk Chocolate | 1 | 195 | Milk Chocolate
        Madagascan Vanilla Ice Cream | 1 | 269 | Deluxe Vanilla Ice Cream 500
        Sea Salt & Black Pepper Basa Fillets | 1 | 299 | Salt & Pepper Basa
        Lemon & Pepper Yellowfin Sole Fillets | 1 | 265 | Lemon Pepper Yellowfin
        Garlic & Herb Yellowfin Sole Fillets | 1 | 299 | Garlic Herb Yellowfin
        Cajun Chicken Tenders | 1 | 259 | Cajun Chicken Tenders 305g
        Southern Fried Chicken Tenders | 1 | 220 | Southern Fried Tenders 305g
        High Protein Flapjacks Salted Caramel | 2 | 219 | Pro Caram Flapjacks
        Whipped Mint | 1 | 76 | Mint Whip Bars
        Whipped Toffee | 1 | 76 | Toffee Whip Bars
        Whipped Double Chocolate | 1 | 76 | Double Choc Whip Bars
        Rosemary Crackers | 1 | 85 | Rosemary Crackers
        Black Pepper & Sea Salt Crackers | 1 | 95 | Salt Pepper Crackers
        Sea Salt Crackers | 1 | 95 | Sea Salt Crackers
        Gorgonzola dop piccante | 1 | 299 | Gorgonzola Piquant
        French Brie | 1 | 145 | Brie Original
        Semi skimmed British milk | 1 | 145 |
        Chipotle Paste | 1 | 239 |
        Carrots | 1 | 60 |
    """,
    "uk58135" to """
        Radish | 1 | 56 | RADISH
        Dried cranberries | 1 | 125 | CRANBE / YOG CRANB
        dried bananas | 1 | 139 | MANGO & BANANA
        Mixed Nuts | 1 | 155 | NUTS MIXED
        85% Cocoa - Dark Chocolate | 1 | 249 | MOSER ROTH 125G
        4 SEED MIX | 1 | 115 | SUNFLOWER/SEED MIX
        Cucumber | 1 | 99 | LARGE CUCUMBER
        coriander | 1 | 45 | CUT CORIANDER
        Carrots | 1 | 69 | CARROT 1KG
        Parsley | 1 | 52 | CUT PARSLEY
        British Braeburn Apples | 2 | 99 | BRAEBURN APPLES
        Cashew Nuts | 1 | 159 | CASHEWS
        Nature’s Pick Basil | 1 | 52 | BASIL CUT
        Tomato Passata | 1 | 49 | PASSATA 500G
        Pine nuts | 1 | 169 | PINE/PUMPKIN SEEDS
        Kiwi fruit | 1 | 139 |
        British Soured Cream | 1 | 75 |
        Toasted Sesame Oil | 1 | 320 |
    """,
    "uk108097" to """
        Apple & Elderflower High Juice | 1 | 229 | APPLE& ELDFLOWE
        Stir Fry Tenderstem Broccoli & Garlic | 1 | 310 | TSTEM BROC S/FR
        STIR FRY LENTIL NOODLES | 1 | 185 | HIGH PR LENT ND
        Coffee BBQ Sauce | 1 | 95 | COFFEE BBQ SCE
        Nutrient Dense Supper Seeded Oaty Sliced Bread | 1 | 190 | SPR SDD OTY BRD
        Wholegrain Sliced Rye Bread | 1 | 190 | WHLGRIN RYE BRD
        Black Bean And Garlic Stir Fry Sauce | 1 | 130 | BLACK BEAN & GA
        BRITISH DUCK BREAST STRIPS | 1 | 450 | DUCK STIR FRY
        Mackerel fillets in tomato sauce | 1 | 165 |
        Green Tea With Lemon | 1 | 80 |
    """,
    "uk12346" to """
        Soft White | 1 | 139 | HOVIS SOFT WHT MED
        Sainsburys milk chocolate digestives | 1 | 85 | MILK CHOC DIGS
        Stroopwafels | 1 | 200 | DAELMN CRML STROOP8P
        Green Tea With Lemon | 1 | 70 | JS GRN TEA WITH LEMO
        Semi skimmed British milk | 1 | 85 | JS S/SKIM MLK 0.568L
        Salted English Butter | 1 | 189 | JS BRTISH BUTTR 250G
        Milk Chocolate | 1 | 195 |
        Fresh coriander | 1 | 85 |
    """,
).map { (proof, trolley) ->
    val same = HELD_OUT.first { it.proof == proof }
    HeldOut(proof, same.uk, same.lines.joinToString("\n") { "${it.name} | ${it.quantity} | ${it.totalCents}" }, same.subtotal, same.tax, same.total, trolley)
}

/**
 * Lines in the style of tills none of the photographs came from (two supermarkets and an independent),
 * written from memory of how they abbreviate. Not real receipts.
 */
val HELD_OUT_OTHER_TILLS: List<HeldOut> = listOf(
    HeldOut(
        "tesco style", true,
        """
        TESCO S/SKIMMED MLK 2.272L | 1 | 165
        KINGSMILL 50/50 MED 800G | 1 | 135
        TESCO FREE RANGE EGGS X12 | 1 | 295
        TESCO BEEF MINCE 5% 500G | 1 | 429
        T. UNSMKD BACK BACON | 1 | 225
        TESCO CLOSED CUP MUSHRM | 1 | 99
        TESCO COURGETTES 3PK | 1 | 115
        TESCO WILD ROCKET 60G | 1 | 90
        HEINZ BEANZ 4PK | 1 | 385
        WALKERS RDY SALTED 6PK | 2 | 380
        MCVITIES DIG BISCUITS | 1 | 160
        BARRYS GOLD TEABAGS 80S | 1 | 450
        FAIRY W/UP LIQ LEMON | 1 | 150
        PAMPERS NAPPIES S4 | 1 | 1100
        ANDREX T/TISSUE 9PK | 1 | 675
        TESCO KITCHEN FOIL 10M | 1 | 125
        TESCO SPRING ONIONS | 1 | 55
        """,
        null, null, 5228,
        """
        milk | 1 | 155 | TESCO S/SKIMMED MLK 2.272L
        bread | 1 | 135 | KINGSMILL 50/50 MED 800G
        eggs | 1 | 275 | TESCO FREE RANGE EGGS X12
        beef mince | 1 | 399 | TESCO BEEF MINCE 5% 500G
        bacon | 1 | 225 | T. UNSMKD BACK BACON
        mushrooms | 1 | 95 | TESCO CLOSED CUP MUSHRM
        courgettes | 1 | 115 | TESCO COURGETTES 3PK
        rocket | 1 | 90 | TESCO WILD ROCKET 60G
        baked beans | 1 | 350 | HEINZ BEANZ 4PK
        crisps | 2 | 190 | WALKERS RDY SALTED 6PK
        digestive biscuits | 1 | 145 | MCVITIES DIG BISCUITS
        tea bags | 1 | 425 | BARRYS GOLD TEABAGS 80S
        washing-up liquid | 1 | 150 | FAIRY W/UP LIQ LEMON
        nappies | 1 | 999 | PAMPERS NAPPIES S4
        toilet roll | 1 | 675 | ANDREX T/TISSUE 9PK
        tin foil | 1 | 110 | TESCO KITCHEN FOIL 10M
        spring onions | 1 | 55 | TESCO SPRING ONIONS
        lemons | 1 | 60 |
        kitchen roll | 1 | 250 |
        beef stock cubes | 1 | 120 |
        coffee | 1 | 450 |
        red onions | 1 | 95 |
        """,
    ),
    HeldOut(
        "local shop style", true,
        """
        WHEATEN BREAD | 1 | 185
        POTATO BREAD | 1 | 120
        SODA FARLS 4S | 1 | 130
        VEG ROLL SLICED | 1 | 325
        VEDA MALT LOAF | 1 | 175
        TURKEY FILLET | 1 | 799
        GAMMON STEAKS | 1 | 450
        STEAK MINCE | 1 | 549
        CHAMP 400G | 1 | 225
        COLESLAW | 1 | 150
        DALE FARM MILK 2L | 1 | 199
        KERRYGOLD BUTTER | 1 | 379
        COMBER POTATOES 2KG | 1 | 299
        CARROTS LOOSE | 1 | 48
        PINK LADY APPLES | 4 | 200
        COCA COLA 2L | 2 | 450
        TAYTO CHEESE & ONION | 1 | 210
        """,
        null, null, 5093,
        """
        wheaten bread | 1 | 175 | WHEATEN BREAD
        potato bread | 1 | 120 | POTATO BREAD
        soda farls | 1 | 110 | SODA FARLS 4S
        vegetable roll | 1 | 325 | VEG ROLL SLICED
        veda | 1 | 165 | VEDA MALT LOAF
        turkey fillet | 1 | 799 | TURKEY FILLET
        gammon | 1 | 425 | GAMMON STEAKS
        mince | 1 | 499 | STEAK MINCE
        champ | 1 | 225 | CHAMP 400G
        coleslaw | 1 | 150 | COLESLAW
        milk | 1 | 189 | DALE FARM MILK 2L
        butter | 1 | 349 | KERRYGOLD BUTTER
        potatoes | 1 | 299 | COMBER POTATOES 2KG
        carrots | 1 | - | CARROTS LOOSE
        apples | 4 | 45 | PINK LADY APPLES
        coke | 2 | 225 | COCA COLA 2L
        crisps | 1 | 195 | TAYTO CHEESE & ONION
        cheese | 1 | 350 |
        onions | 1 | 110 |
        bread | 1 | 140 |
        sausage rolls | 1 | 250 |
        steak | 1 | 799 |
        """,
    ),
)
