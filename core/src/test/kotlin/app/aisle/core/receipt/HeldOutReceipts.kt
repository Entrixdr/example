package app.aisle.core.receipt

/**
 * What thirteen photographed receipts really say, copied from the photos by eye, with the trolley a shopper could have
 * typed for each. Written before looking at the matcher, so the numbers in [HeldOutMatchTest] are not tuned ones.
 *
 * Receipts: Open Prices contributors, https://prices.openfoodfacts.org, ODbL / CC BY-SA 4.0.
 */
class HeldOut(
    val proof: String,
    val uk: Boolean,
    printed: String,
    val subtotal: Long?,
    val tax: Long?,
    val total: Long?,
    trolley: String,
    /** Offers printed among the items that no single item earned. A parser may report them as lines of their own. */
    offers: String = "",
) {
    val offers: List<ReceiptLine> = rows(offers).map { (name, quantity, cents) -> ReceiptLine(name, quantity.toInt(), cents.toLong()) }

    /** `name | quantity | cents` for each line, after discounts that belong to one item. */
    val lines: List<ReceiptLine> = rows(printed).map { (name, quantity, cents) -> ReceiptLine(name, quantity.toInt(), cents.toLong()) }

    val receipt = Receipt(lines, subtotal, tax, total)

    /** `typed name | quantity | expected single price or - | printed name, or nothing when it was not bought`. */
    val trolley: List<Expected> = rows(trolley).mapIndexed { i, r ->
        val entry = CartEntry(i + 1L, r[0], r[1].toInt(), r[2].takeIf { it != "-" }?.toLong())
        val printedName = r.getOrNull(3).orEmpty()
        val cents = r.getOrNull(4)?.toLong()
        Expected(entry, lines.filter { it.name == printedName && (cents == null || it.totalCents == cents) }).also {
            check(printedName.isEmpty() == it.lines.isEmpty()) { "$proof: no printed line $printedName" }
        }
    }

    private fun rows(text: String) = text.trimIndent().lines().filter { it.isNotBlank() }.map { row -> row.split("|").map { it.trim() } }
}

/** One thing in the trolley and the lines it may really have been charged on: identical ones cannot be told apart. */
class Expected(val entry: CartEntry, val lines: List<ReceiptLine>) {
    /** What the whole entry was charged, over as many of [lines] as were bought. */
    val chargedCents: Long = lines.runningFold(0 to 0L) { (n, cents), l -> n + l.quantity to cents + l.totalCents }
        .let { sums -> (sums.firstOrNull { it.first >= entry.quantity } ?: sums.last()).second }

    /** Real overcharge in cents, negative when it was cheaper, null when unknown. */
    val difference: Long? get() = entry.priceCents?.takeIf { lines.isNotEmpty() }?.let { chargedCents - it * entry.quantity }
}

val HELD_OUT: List<HeldOut> = listOf(
    HeldOut(
        "121083", false,
        """
        Ground Beef | 1 | 649
        Mild Chili Beans | 2 | 188
        Diced Tomatoes | 1 | 87
        Tomato Sauce | 1 | 48
        Asian Sauces | 1 | 349
        Sundried Tomato | 1 | 249
        Dill Spears | 1 | 275
        Flour Tortillas | 1 | 175
        Beetroot Slices | 1 | 219
        Mixed Vegetables | 1 | 255
        Classic Franks | 1 | 99
        Kritharaki Pasta | 1 | 109
        Gyoza | 1 | 519
        Bread Dumplings | 1 | 149
        Honey Turkey | 1 | 375
        Sharp Cheddar | 1 | 149
        Hot Dog Buns | 1 | 135
        WW Country Bread | 1 | 269
        Romaine Hearts | 1 | 399
        Plain Bagels | 1 | 189
        Peppers Sweet Bell | 1 | 359
        Tomatoes on Vine | 1 | 95
        Red Onions | 1 | 199
        """,
        5539, 0, 5539,
        """
        ground beef | 1 | 799 | Ground Beef
        chili beans | 2 | 94 | Mild Chili Beans
        diced tomatoes | 1 | 79 | Diced Tomatoes
        tomato sauce | 1 | 48 | Tomato Sauce
        korma sauce | 1 | 349 | Asian Sauces
        sun-dried tomatoes | 1 | 229 | Sundried Tomato
        pickles | 1 | 275 | Dill Spears
        tortillas | 1 | 175 | Flour Tortillas
        beets | 1 | 219 | Beetroot Slices
        frozen mixed vegetables | 1 | 255 | Mixed Vegetables
        hot dogs | 1 | 99 | Classic Franks
        hot dog buns | 1 | 135 | Hot Dog Buns
        pasta | 1 | 109 | Kritharaki Pasta
        chicken gyoza | 1 | 499 | Gyoza
        turkey | 1 | 375 | Honey Turkey
        cheddar cheese | 1 | 149 | Sharp Cheddar
        whole wheat bread | 1 | 249 | WW Country Bread
        romaine lettuce | 1 | 399 | Romaine Hearts
        bagels | 1 | 189 | Plain Bagels
        bell peppers | 1 | 329 | Peppers Sweet Bell
        tomatoes | 1 | - | Tomatoes on Vine
        red onions | 1 | 199 | Red Onions
        eggs | 1 | 299 |
        butter | 1 | 399 |
        milk | 1 | 279 |
        """,
    ),
    HeldOut(
        "56083", false,
        """
        HOL ALMOST A KILO OF BEL | 1 | 1499
        BLACKBERRIES ORGANIC 6 O | 1 | 499
        MILK ORGANIC HALF GALLON | 1 | 399
        ENTREE MEATBALL CALZONE | 1 | 699
        A-SQUASH BUTTERNUT EACH | 1 | 199
        A-PIE PUMPKIN EACH | 1 | 229
        CABBAGE HEAD GREEN EACH | 1 | 199
        MILK LACTOSE FREE HG WHO | 1 | 399
        YOGURT UNSWEETENED PLAIN | 1 | 499
        CAULIFLOWER EACH | 1 | 299
        ONIONS RED ORG 2 LB | 1 | 399
        CARROTS WHOLE ORG 1 LB | 1 | 99
        R-SALAD ARUGULA WILD 7 O | 1 | 229
        R- LETTUCE GEM LITTLE | 1 | 349
        GINT BKD BEANS IN TOMATO | 1 | 199
        GINT BKD BEANS IN TOMATO | 1 | 199
        LIGHTLY SMOKED MUSSELS I | 1 | 249
        SAUSAGE PORK NAT CRATE F | 1 | 649
        50% LESS SALT DRY RS PIS | 1 | 699
        COFFEE BLAST ICE CREAM | 1 | 499
        MUSHROOM RISOTTO | 1 | 399
        FRIES SEASONED WAFFLE CU | 1 | 379
        BANANA ORG EACH | 8 | 232
        PERSIMMONS EACH FUYU | 5 | 445
        R-BLUEBERRIES REALLY BIG | 1 | 499
        R-BLUEBERRIES REALLY BIG | 1 | 499
        PLANTAIN CHIPS | 1 | 199
        POTATO BAG TEENY TINY 1 | 1 | 229
        DARK CHOCOLATE THINS NO | 1 | 299
        BURRITO BREAKFAST CHICKE | 2 | 898
        """,
        null, null, 12568,
        """
        belgian chocolate | 1 | 1499 | HOL ALMOST A KILO OF BEL
        blackberries | 1 | 449 | BLACKBERRIES ORGANIC 6 O
        2% milk | 1 | 399 | MILK ORGANIC HALF GALLON
        lactose free milk | 1 | 399 | MILK LACTOSE FREE HG WHO
        meatball calzone | 1 | 649 | ENTREE MEATBALL CALZONE
        butternut squash | 1 | 199 | A-SQUASH BUTTERNUT EACH
        pumpkin | 1 | 229 | A-PIE PUMPKIN EACH
        green cabbage | 1 | 179 | CABBAGE HEAD GREEN EACH
        cashew yogurt | 1 | 499 | YOGURT UNSWEETENED PLAIN
        cauliflower | 1 | 299 | CAULIFLOWER EACH
        red onions | 1 | 349 | ONIONS RED ORG 2 LB
        carrots | 1 | 99 | CARROTS WHOLE ORG 1 LB
        arugula | 1 | 229 | R-SALAD ARUGULA WILD 7 O
        little gem lettuce | 1 | 349 | R- LETTUCE GEM LITTLE
        giant beans | 2 | 199 | GINT BKD BEANS IN TOMATO
        smoked mussels | 1 | 249 | LIGHTLY SMOKED MUSSELS I
        italian sausage | 1 | 649 | SAUSAGE PORK NAT CRATE F
        pistachios | 1 | 699 | 50% LESS SALT DRY RS PIS
        coffee ice cream | 1 | 449 | COFFEE BLAST ICE CREAM
        mushroom risotto | 1 | 399 | MUSHROOM RISOTTO
        waffle fries | 1 | 379 | FRIES SEASONED WAFFLE CU
        bananas | 8 | 25 | BANANA ORG EACH
        persimmons | 5 | 89 | PERSIMMONS EACH FUYU
        blueberries | 2 | 499 | R-BLUEBERRIES REALLY BIG
        plantain chips | 1 | 199 | PLANTAIN CHIPS
        baby potatoes | 1 | 229 | POTATO BAG TEENY TINY 1
        dark chocolate | 1 | 299 | DARK CHOCOLATE THINS NO
        breakfast burrito | 2 | 429 | BURRITO BREAKFAST CHICKE
        strawberries | 1 | 499 |
        salmon | 1 | 1099 |
        sour cream | 1 | 199 |
        """,
    ),
    HeldOut(
        "63621", false,
        """
        ORGANIC SOY BEVERAGE ORI | 1 | 229
        T HAND SOAP BERGAMOT AND V | 1 | 399
        A-MANDARIN DEKOPON 2LB B | 1 | 549
        MACADAMIAS DRY ROASTED & | 1 | 799
        EGGPLANT EACH | 1 | 159
        GRAPES GREEN SEEDLESS OR | 1 | 599
        MILK ORGANIC HALF GALLON | 1 | 399
        CHICKEN GYOZA | 1 | 399
        PANCAKE THAI COCONUT - K | 1 | 379
        MUSHROOM RISOTTO | 1 | 399
        RISOTTO SEMPLICE | 1 | 399
        GINT BKD BEANS IN TOMATO | 2 | 398
        BURRITO BREAKFAST CHICKE | 2 | 898
        TARTAR SAUCE SQUEEZE | 1 | 349
        NEW ENGLAND CLAM CHOWDER | 1 | 499
        SMOKED OYSTERS IN OLIVE | 1 | 399
        TURKEY CLUB WRAP | 1 | 549
        CHICKEN & CHEESE TAMALES | 1 | 399
        AVOCADO BAG HASS TEENY T | 1 | 399
        SAUSAGE CHICKEN JALAPENO | 1 | 429
        ORG NO SALT WHITE TORTIL | 1 | 399
        POTATO CHIPS BUTTER GARL | 1 | 299
        SPANISH TAPAS SAMPLER | 1 | 549
        """,
        null, 36, 10311,
        """
        soy milk | 1 | 229 | ORGANIC SOY BEVERAGE ORI
        hand soap | 1 | 399 | T HAND SOAP BERGAMOT AND V
        mandarins | 1 | 499 | A-MANDARIN DEKOPON 2LB B
        macadamia nuts | 1 | 799 | MACADAMIAS DRY ROASTED &
        eggplant | 1 | 159 | EGGPLANT EACH
        green grapes | 1 | 549 | GRAPES GREEN SEEDLESS OR
        organic milk | 1 | 399 | MILK ORGANIC HALF GALLON
        chicken gyoza | 1 | 399 | CHICKEN GYOZA
        coconut pancakes | 1 | 379 | PANCAKE THAI COCONUT - K
        mushroom risotto | 1 | 399 | MUSHROOM RISOTTO
        risotto | 1 | - | RISOTTO SEMPLICE
        giant beans | 2 | 199 | GINT BKD BEANS IN TOMATO
        breakfast burritos | 2 | 449 | BURRITO BREAKFAST CHICKE
        tartar sauce | 1 | 349 | TARTAR SAUCE SQUEEZE
        clam chowder | 1 | 449 | NEW ENGLAND CLAM CHOWDER
        smoked oysters | 1 | 399 | SMOKED OYSTERS IN OLIVE
        turkey wrap | 1 | 549 | TURKEY CLUB WRAP
        chicken tamales | 1 | 349 | CHICKEN & CHEESE TAMALES
        avocados | 1 | 399 | AVOCADO BAG HASS TEENY T
        jalapeno chicken sausage | 1 | 429 | SAUSAGE CHICKEN JALAPENO
        tortilla chips | 1 | 399 | ORG NO SALT WHITE TORTIL
        potato chips | 1 | 279 | POTATO CHIPS BUTTER GARL
        tapas sampler | 1 | 549 | SPANISH TAPAS SAMPLER
        butter | 1 | 399 |
        coconut milk | 1 | 199 |
        olive oil | 1 | 899 |
        salt | 1 | 99 |
        """,
    ),
    HeldOut(
        "63749", false,
        """
        Org Whole Omega-3 | 2 | 878
        Chicken Sausage | 1 | 289
        Strawberries | 1 | 289
        Raspberries | 1 | 269
        Sprouted Breads | 1 | 359
        Mild Salsa | 1 | 199
        Valentines Kitchen | 1 | 399
        Seaweed Snacks | 1 | 199
        Orgnc GF Chkn tndr | 1 | 899
        Broccoli Florets | 1 | 109
        Avocado Oil Chips | 1 | 299
        Flat Leaf Spinach | 1 | 179
        Avocado Oil Chips | 2 | 598
        Liquid Wtr Enhancr | 3 | 585
        """,
        5550, 86, 5636,
        """
        whole milk | 2 | 439 | Org Whole Omega-3
        chicken sausage | 1 | 289 | Chicken Sausage
        strawberries | 1 | 249 | Strawberries
        raspberries | 1 | 269 | Raspberries
        sprouted bread | 1 | 359 | Sprouted Breads
        salsa | 1 | 199 | Mild Salsa
        tea towels | 1 | 399 | Valentines Kitchen
        seaweed snacks | 1 | 179 | Seaweed Snacks
        gluten free chicken tenders | 1 | 899 | Orgnc GF Chkn tndr
        broccoli | 1 | 109 | Broccoli Florets
        salt and vinegar chips | 1 | 299 | Avocado Oil Chips | 299
        avocado oil chips | 2 | 279 | Avocado Oil Chips | 598
        spinach | 1 | 179 | Flat Leaf Spinach
        water enhancer | 3 | 195 | Liquid Wtr Enhancr
        avocados | 2 | 99 |
        olive oil | 1 | 599 |
        blueberries | 1 | 289 |
        """,
    ),
    HeldOut(
        "84025", false,
        """
        ORG BELLAS | 1 | 699
        A2YOGURT | 1 | 899
        ORG RASPBERY | 1 | 849
        AVOCADOS | 1 | 599
        ORG STRWBRRY | 1 | 1199
        ORG SQUASH | 1 | 799
        ALLEGRA 110 | 1 | 3849
        ARM&HAMMER | 1 | 899
        RN PROBIOTIC | 1 | 1999
        SUJA GINGER | 1 | 899
        CA REDEMP VA | 1 | 30
        FIGS | 1 | 699
        TORT TILAPIA | 1 | 1099
        KS ALMND BTR | 1 | 799
        PRAWN HACAO | 1 | 1549
        KS3PLYTISSUE | 1 | 1599
        SHINE MUSCAT | 1 | 1299
        4LB OG HONEY | 1 | 1049
        """,
        20813, 680, 21493,
        """
        baby bella mushrooms | 1 | 699 | ORG BELLAS
        a2 yogurt | 1 | 899 | A2YOGURT
        raspberries | 1 | 799 | ORG RASPBERY
        avocados | 1 | 599 | AVOCADOS
        strawberries | 1 | 1099 | ORG STRWBRRY
        squash | 1 | 799 | ORG SQUASH
        allergy medicine | 1 | 3849 | ALLEGRA 110
        baking soda | 1 | 899 | ARM&HAMMER
        probiotics | 1 | 1999 | RN PROBIOTIC
        ginger shots | 1 | 1299 | SUJA GINGER
        figs | 1 | 699 | FIGS
        tilapia | 1 | 1499 | TORT TILAPIA
        almond butter | 1 | 749 | KS ALMND BTR
        shrimp dumplings | 1 | 1549 | PRAWN HACAO
        toilet paper | 1 | 1599 | KS3PLYTISSUE
        muscat grapes | 1 | 1299 | SHINE MUSCAT
        honey | 1 | 999 | 4LB OG HONEY
        blueberries | 1 | 849 |
        peanut butter | 1 | 799 |
        butter | 1 | 1099 |
        """,
    ),
    HeldOut(
        "116886", false,
        """
        BLACK GRAPE | 1 | 799
        ORG BELLAS | 1 | 699
        CHERRIES | 1 | 899
        ALVARADO ST | 1 | 899
        PE GRANOLA | 1 | 799
        PE GRANOLA | 1 | 799
        KS ORG WALNU | 1 | 1159
        PUMPKIN SEED | 1 | 799
        ORG ROMAINE | 1 | 699
        COCKTAIL TOM | 1 | 599
        HAMI MELON | 1 | 499
        LAOBAN CHIX | 1 | 1199
        POM JUICE | 1 | 669
        CA REDEMP VA | 1 | 10
        BLACK COD | 1 | 1097
        SHRIMP | 1 | 1216
        CKNSSGBURITO | 1 | 1599
        BABY DILL | 1 | 549
        ORG GRN GRPS | 1 | 849
        AVOCADOS | 1 | 899
        ORG 2% MILK | 1 | 1289
        LYCHEE | 1 | 699
        ORG BANANAS | 1 | 249
        ORG ATAULFO | 1 | 799
        """,
        19772, 0, 19772,
        """
        black grapes | 1 | 799 | BLACK GRAPE
        baby bella mushrooms | 1 | 699 | ORG BELLAS
        cherries | 1 | 799 | CHERRIES
        sprouted bread | 1 | 899 | ALVARADO ST
        peanut butter granola | 2 | 799 | PE GRANOLA
        walnuts | 1 | 1159 | KS ORG WALNU
        pumpkin seeds | 1 | 799 | PUMPKIN SEED
        romaine | 1 | 649 | ORG ROMAINE
        cherry tomatoes | 1 | 599 | COCKTAIL TOM
        hami melon | 1 | 499 | HAMI MELON
        chicken dumplings | 1 | 1199 | LAOBAN CHIX
        pomegranate juice | 1 | 669 | POM JUICE
        black cod | 1 | 1097 | BLACK COD
        shrimp | 1 | 1099 | SHRIMP
        breakfast burritos | 1 | 1599 | CKNSSGBURITO
        dill pickles | 1 | 549 | BABY DILL
        green grapes | 1 | 799 | ORG GRN GRPS
        avocados | 1 | 899 | AVOCADOS
        2% milk | 1 | 1289 | ORG 2% MILK
        lychees | 1 | 699 | LYCHEE
        bananas | 1 | 249 | ORG BANANAS
        mangoes | 1 | 799 | ORG ATAULFO
        chicken breast | 1 | 1499 |
        orange juice | 1 | 799 |
        almonds | 1 | 1299 |
        """,
    ),
    HeldOut(
        "uk8106", true,
        """
        ANDREX TOILET TISSUE | 1 | 695
        M WHOLE CHICKEN | 1 | 500
        M BRIT PORK SHOULDER | 1 | 605
        M THIGH FILLETS | 1 | 450
        M RIPE & READY KIWIS | 1 | 139
        M STRAWBERRIES | 1 | 220
        M RASPBERRIES | 1 | 200
        M RED GRAPES | 1 | 200
        FAGE YOGHURT | 1 | 350
        M SOURED CREAM | 1 | 75
        MULLER CORNER | 1 | 400
        M MILD CHEDDAR | 1 | 280
        M BRITISH PASTRAMI | 1 | 225
        BRITISH HON RST HAM | 1 | 225
        M KITCHEN DESSERT | 1 | 200
        MORRISONS HALLOUMI | 1 | 270
        M CHOCOLATE SUNDAE | 2 | 260
        M CUCUMBER PORTION | 1 | 55
        GREENGROCER PEPPERS | 1 | 179
        READY TO EAT AVOCADO | 2 | 178
        M PURPLE AUBERGINE | 1 | 70
        M SWEET & CRUNCHY | 1 | 89
        M CRISPY SALAD | 1 | 89
        M FRESH THYME | 1 | 85
        M FRESH CORIANDER | 1 | 85
        M LEMONS | 1 | 30
        MISSION WRAPS | 1 | 159
        BREAKFAST MUFFINS | 1 | 115
        M ORGANIC CHICK PEAS | 1 | 110
        M CHIPOTLE PASTE | 1 | 239
        M ROSE HARISSA PASTE | 1 | 225
        M VINE CHERRY TOMS | 1 | 135
        LINDT LINDOR MILK | 1 | 200
        LINDT EXCELLENCE BAR | 1 | 275
        HARIBO TANGFASTICS | 1 | 125
        WRIGLEYS GUM | 1 | 250
        WRIGLEYS GUM | 1 | 250
        ARIEL WASH/CAPSULES | 1 | 1000
        M CHOC MUFFINS | 1 | 150
        PEPSI MAX 8 PACK | 2 | 800
        """,
        10187, null, 9909,
        """
        toilet roll | 1 | 650 | ANDREX TOILET TISSUE
        whole chicken | 1 | 500 | M WHOLE CHICKEN
        pork shoulder | 1 | 605 | M BRIT PORK SHOULDER
        chicken thighs | 1 | 450 | M THIGH FILLETS
        kiwis | 1 | 125 | M RIPE & READY KIWIS
        strawberries | 1 | 200 | M STRAWBERRIES
        raspberries | 1 | 200 | M RASPBERRIES
        red grapes | 1 | 200 | M RED GRAPES
        greek yogurt | 1 | 350 | FAGE YOGHURT
        soured cream | 1 | 75 | M SOURED CREAM
        muller corners | 1 | 350 | MULLER CORNER
        cheddar | 1 | 280 | M MILD CHEDDAR
        pastrami | 1 | 225 | M BRITISH PASTRAMI
        honey roast ham | 1 | 200 | BRITISH HON RST HAM
        tiramisu | 1 | 200 | M KITCHEN DESSERT
        halloumi | 1 | 270 | MORRISONS HALLOUMI
        chocolate sundaes | 2 | 130 | M CHOCOLATE SUNDAE
        cucumber | 1 | 55 | M CUCUMBER PORTION
        peppers | 1 | 179 | GREENGROCER PEPPERS
        avocados | 2 | 85 | READY TO EAT AVOCADO
        aubergine | 1 | 70 | M PURPLE AUBERGINE
        salad | 1 | 89 | M CRISPY SALAD
        thyme | 1 | 85 | M FRESH THYME
        coriander | 1 | 75 | M FRESH CORIANDER
        lemons | 1 | 30 | M LEMONS
        wraps | 1 | 159 | MISSION WRAPS
        breakfast muffins | 1 | 115 | BREAKFAST MUFFINS
        chocolate muffins | 1 | 150 | M CHOC MUFFINS
        chickpeas | 1 | 99 | M ORGANIC CHICK PEAS
        chipotle paste | 1 | 239 | M CHIPOTLE PASTE
        harissa | 1 | 225 | M ROSE HARISSA PASTE
        cherry tomatoes | 1 | 135 | M VINE CHERRY TOMS
        lindor | 1 | 200 | LINDT LINDOR MILK
        lindt sea salt caramel | 1 | 275 | LINDT EXCELLENCE BAR
        tangfastics | 1 | 100 | HARIBO TANGFASTICS
        chewing gum | 2 | 250 | WRIGLEYS GUM
        washing capsules | 1 | 1000 | ARIEL WASH/CAPSULES
        pepsi max | 2 | 400 | PEPSI MAX 8 PACK
        milk | 1 | 145 |
        bread | 1 | 120 |
        bacon | 1 | 250 |
        tomato puree | 1 | 60 |
        """,
    ),
    HeldOut(
        "uk108099", true,
        """
        B EYE Wings | 1 | 307
        Turnover | 1 | 200
        Chik Skewers | 1 | 378
        Chik Skewers | 1 | 378
        SATAY CHIK | 1 | 378
        AAILA KEEMA | 1 | 480
        GYOZA | 1 | 325
        ITSU BaoBuns | 1 | 250
        ASDA Burger | 1 | 298
        ASDA Burger | 1 | 298
        SALAD CREAM | 1 | 151
        SAUCE | 1 | 175
        NANDOS SAUCE | 1 | 248
        MUSHROOM | 1 | 167
        ASDA CHEESE | 1 | 254
        PR PIE | 1 | 225
        ASDA RED LEI | 1 | 250
        SOFT CHEESE | 1 | 165
        CHEESE | 1 | 228
        CHEESE | 1 | 228
        BAGS | 1 | 124
        Asda Cheese | 1 | 200
        ASDA CHEESE | 1 | 200
        SPREAD | 1 | 100
        SCHWARTZ FRY | 1 | 228
        ONIONS | 1 | 60
        WIPES | 1 | 100
        WIPES | 1 | 100
        WIPES | 1 | 100
        """,
        null, null, null,
        """
        chicken wings | 1 | 307 | B EYE Wings
        bacon turnovers | 1 | 180 | Turnover
        chicken skewers | 2 | 378 | Chik Skewers
        satay chicken | 1 | 378 | SATAY CHIK
        keema | 1 | 480 | AAILA KEEMA
        pork gyoza | 1 | 300 | GYOZA
        bao buns | 1 | 250 | ITSU BaoBuns
        burgers | 2 | 298 | ASDA Burger
        salad cream | 1 | 151 | SALAD CREAM
        perinaise | 1 | 175 | SAUCE
        nandos sauce | 1 | 248 | NANDOS SAUCE
        shiitake mushrooms | 1 | 150 | MUSHROOM
        grated cheese | 1 | 254 | ASDA CHEESE | 254
        mutton pie | 1 | 225 | PR PIE
        red leicester | 1 | 225 | ASDA RED LEI
        soft cheese | 1 | 165 | SOFT CHEESE
        mature cheddar | 2 | 228 | CHEESE
        spread | 1 | 100 | SPREAD
        fry seasoning | 1 | 228 | SCHWARTZ FRY
        red onions | 1 | 60 | ONIONS
        baby wipes | 3 | 100 | WIPES
        milk | 1 | 120 |
        eggs | 1 | 215 |
        bread | 1 | 75 |
        frozen peas | 1 | 134 |
        """,
        offers = "FROZEN 3 FOR £10 | 1 | -134",
    ),
    HeldOut(
        "uk115161", true,
        """
        CP CRM TOMATO SO | 1 | 75
        CP MINESTRONE SO | 1 | 75
        CP F/T TORRONTES | 1 | 650
        CP SDTOMS IN SFL | 1 | 365
        CP MACKEREL FILL | 1 | 165
        CP MACKEREL FILL | 1 | 165
        CP TSTD SESAME O | 1 | 320
        CP 2 PINT WHOLE | 1 | 135
        Anchor Salted Bu | 1 | 290
        Indmie Mi Goreng | 1 | 100
        Indmie Mi Goreng | 1 | 100
        CP PARMIGIANO | 1 | 175
        Cp Conchiglie Pa | 1 | 85
        CP Spinach Salad | 1 | 115
        CP FRSH DBL CRM | 1 | 190
        CP CHICK MINI FI | 1 | 450
        CP BRIT CHICKEN | 1 | 500
        CP ONIONS | 1 | 110
        CP ONIONS | 1 | 110
        CP CARROTS | 1 | 60
        CP S/HEART CBBGE | 1 | 85
        CP SFT BTH TIS W | 1 | 225
        """,
        4545, null, 4395,
        """
        tomato soup | 1 | 75 | CP CRM TOMATO SO
        minestrone soup | 1 | 75 | CP MINESTRONE SO
        white wine | 1 | 650 | CP F/T TORRONTES
        sun-dried tomatoes | 1 | 350 | CP SDTOMS IN SFL
        mackerel | 2 | 150 | CP MACKEREL FILL
        sesame oil | 1 | 320 | CP TSTD SESAME O
        whole milk | 1 | 135 | CP 2 PINT WHOLE
        butter | 1 | 275 | Anchor Salted Bu
        mi goreng noodles | 2 | 100 | Indmie Mi Goreng
        parmesan | 1 | 175 | CP PARMIGIANO
        pasta shells | 1 | 85 | Cp Conchiglie Pa
        baby spinach | 1 | 99 | CP Spinach Salad
        double cream | 1 | 190 | CP FRSH DBL CRM
        chicken mini fillets | 1 | 450 | CP CHICK MINI FI
        chicken breast | 1 | 500 | CP BRIT CHICKEN
        onions | 2 | 110 | CP ONIONS
        carrots | 1 | 60 | CP CARROTS
        cabbage | 1 | 75 | CP S/HEART CBBGE
        toilet roll | 1 | 225 | CP SFT BTH TIS W
        eggs | 1 | 215 |
        cream cheese | 1 | 140 |
        tomatoes | 1 | 99 |
        salt | 1 | 65 |
        """,
        offers = "Multi-save | 1 | -150",
    ),
    HeldOut(
        "uk119908", true,
        """
        Southern Fried Tenders 305g | 1 | 220
        Double Choc Whip Bars | 1 | 76
        Toffee Whip Bars | 1 | 76
        Mint Whip Bars | 1 | 76
        Sparkling Water | 2 | 78
        Salt Pepper Crackers | 1 | 95
        Rosemary Crackers | 1 | 95
        Sea Salt Crackers | 1 | 95
        Milk Chocolate | 1 | 195
        British Whole Milk 4 pints | 1 | 165
        Salt & Pepper Basa | 1 | 299
        Lemon Pepper Yellowfin | 1 | 299
        Garlic Herb Yellowfin | 1 | 299
        Deluxe Vanilla Ice Cream 500 | 1 | 269
        Fusilli | 1 | 119
        Pro Caram Flapjacks | 2 | 478
        Rennie Spearmint | 1 | 369
        Cajun Chicken Tenders 305g | 1 | 259
        Gorgonzola Piquant | 1 | 299
        Brie Original | 1 | 165
        Aloe Antibac Handwash | 1 | 55
        Red Apples | 1 | 124
        """,
        null, null, null,
        """
        southern fried chicken | 1 | 259 | Southern Fried Tenders 305g
        double chocolate whip bars | 1 | 76 | Double Choc Whip Bars
        toffee whip bars | 1 | 76 | Toffee Whip Bars
        mint whip bars | 1 | 70 | Mint Whip Bars
        sparkling water | 2 | 35 | Sparkling Water
        salt and pepper crackers | 1 | 95 | Salt Pepper Crackers
        rosemary crackers | 1 | 95 | Rosemary Crackers
        sea salt crackers | 1 | 89 | Sea Salt Crackers
        chocolate | 1 | 195 | Milk Chocolate
        milk | 1 | 145 | British Whole Milk 4 pints
        basa | 1 | 299 | Salt & Pepper Basa
        lemon sole | 1 | 299 | Lemon Pepper Yellowfin
        garlic sole | 1 | 275 | Garlic Herb Yellowfin
        vanilla ice cream | 1 | 269 | Deluxe Vanilla Ice Cream 500
        pasta | 1 | 119 | Fusilli
        flapjacks | 2 | 239 | Pro Caram Flapjacks
        rennies | 1 | 350 | Rennie Spearmint
        cajun chicken | 1 | 259 | Cajun Chicken Tenders 305g
        gorgonzola | 1 | 299 | Gorgonzola Piquant
        brie | 1 | 150 | Brie Original
        hand soap | 1 | 55 | Aloe Antibac Handwash
        apples | 1 | - | Red Apples
        cheddar | 1 | 289 |
        tomatoes | 1 | 95 |
        cream | 1 | 120 |
        pepper | 1 | 100 |
        """,
    ),
    HeldOut(
        "uk58135", true,
        """
        NUTS MIXED | 1 | 175
        MANGO & BANANA | 1 | 139
        CRANBE / YOG CRANB | 1 | 125
        RADISH | 1 | 56
        MOSER ROTH 125G | 1 | 249
        SUNFLOWER/SEED MIX | 1 | 115
        BAKING NUTS | 2 | 198
        LARGE CUCUMBER | 1 | 99
        CUT PARSLEY | 1 | 52
        CUT CORIANDER | 1 | 52
        CARROT 1KG | 1 | 69
        BRAEBURN APPLES | 2 | 198
        CASHEWS | 1 | 179
        PINE/PUMPKIN SEEDS | 1 | 169
        PASSATA 500G | 1 | 49
        BASIL CUT | 1 | 52
        """,
        null, null, 1976,
        """
        mixed nuts | 1 | 175 | NUTS MIXED
        dried banana | 1 | 139 | MANGO & BANANA
        dried cranberries | 1 | 99 | CRANBE / YOG CRANB
        radishes | 1 | 56 | RADISH
        dark chocolate | 1 | 249 | MOSER ROTH 125G
        mixed seeds | 1 | 115 | SUNFLOWER/SEED MIX
        baking nuts | 2 | 99 | BAKING NUTS
        cucumber | 1 | 89 | LARGE CUCUMBER
        parsley | 1 | 52 | CUT PARSLEY
        coriander | 1 | 52 | CUT CORIANDER
        carrots | 1 | 59 | CARROT 1KG
        apples | 2 | 99 | BRAEBURN APPLES
        cashews | 1 | 179 | CASHEWS
        pine nuts | 1 | 169 | PINE/PUMPKIN SEEDS
        passata | 1 | 45 | PASSATA 500G
        basil | 1 | 52 | BASIL CUT
        peanuts | 1 | 99 |
        pumpkin | 1 | 150 |
        yoghurt | 1 | 125 |
        """,
    ),
    HeldOut(
        "uk108097", true,
        """
        APPLE& ELDFLOWE | 1 | 230
        COFFEE BBQ SCE | 1 | 105
        HIGH PR LENT ND | 1 | 185
        TSTEM BROC S/FR | 1 | 310
        DUCK STIR FRY | 1 | 500
        WHLGRIN RYE BRD | 1 | 190
        SPR SDD OTY BRD | 1 | 190
        PISTACHO CRM DG | 1 | 210
        BLACK BEAN & GA | 1 | 130
        """,
        2050, null, 1725,
        """
        apple and elderflower juice | 1 | 229 | APPLE& ELDFLOWE
        bbq sauce | 1 | 105 | COFFEE BBQ SCE
        lentil noodles | 1 | 185 | HIGH PR LENT ND
        tenderstem broccoli stir fry | 1 | 290 | TSTEM BROC S/FR
        duck strips | 1 | 500 | DUCK STIR FRY
        rye bread | 1 | 190 | WHLGRIN RYE BRD
        seeded bread | 1 | 175 | SPR SDD OTY BRD
        pistachio doughnut | 1 | 210 | PISTACHO CRM DG
        black bean sauce | 1 | 130 | BLACK BEAN & GA
        white bread | 1 | 120 |
        cream | 1 | 110 |
        apples | 1 | 200 |
        coffee | 1 | 350 |
        """,
    ),
    HeldOut(
        "uk12346", true,
        """
        HOVIS SOFT WHT MED | 1 | 139
        ALPRO JUNIOR YOGS X4 | 1 | 200
        JS S/SKIM MLK 0.568L | 1 | 85
        JS BRTISH BUTTR 250G | 1 | 189
        JS GRN TEA WITH LEMO | 1 | 80
        DAELMN CRML STROOP8P | 1 | 200
        MILK CHOC DIGS | 1 | 85
        """,
        null, null, 978,
        """
        white bread | 1 | 130 | HOVIS SOFT WHT MED
        alpro yogurts | 1 | 200 | ALPRO JUNIOR YOGS X4
        semi skimmed milk | 1 | 85 | JS S/SKIM MLK 0.568L
        butter | 1 | 175 | JS BRTISH BUTTR 250G
        green tea | 1 | 80 | JS GRN TEA WITH LEMO
        stroopwafels | 1 | 200 | DAELMN CRML STROOP8P
        chocolate digestives | 1 | 79 | MILK CHOC DIGS
        lemons | 1 | 35 |
        caramel sauce | 1 | 150 |
        jam | 1 | 125 |
        """,
    ),
)
