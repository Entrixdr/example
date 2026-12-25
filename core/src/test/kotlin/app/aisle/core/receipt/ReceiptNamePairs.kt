package app.aisle.core.receipt

/**
 * Printed receipt names with the product they were, as Open Prices contributors recorded it
 * (https://prices.openfoodfacts.org, ODbL), and with what someone would plausibly type on a list.
 * Null where the recorded name shares nothing with the printed one.
 */
class NamePair(val printed: String, val cents: Long, val product: String?, val typed: String?)

val TRADER_JOES_56083 = listOf(
    NamePair("HOL ALMOST A KILO OF BEL", 1499, null, null),
    NamePair("BLACKBERRIES ORGANIC 6 0", 499, "Organic Blackberries", "blackberries"),
    NamePair("MILK ORGANIC HALF GALLON", 399, "Organic 2% Milkfat Reduced Fat Milk", "organic milk"),
    NamePair("ENTREE MEATBALL CALZONE", 699, "Meatball Calzone", "calzone"),
    NamePair("SQUASH BUTTERNUT EACH", 199, "Squash butternut", "butternut squash"),
    NamePair("A-PIE PUMPKIN EACH", 229, "Pie pumpkin", "pumpkin"),
    NamePair("CABBAGE HEAD GREEN EACH", 199, "Green Cabbage", "cabbage"),
    NamePair("MILK LACTOSE FREE HG WHO", 399, "Lactose Free Milk", "lactose free milk"),
    NamePair("YOGURT UNSWEETENED PLAIN", 499, "Organic Creamy Cashew Cultured Yogurt Alternative Plain Unsweetened", "yogurt"),
    NamePair("CAULIFLOWER EACH", 299, "Cauliflower", "cauliflower"),
    NamePair("ONIONS RED ORG 2 LB", 399, "Organic Red Onions", "red onions"),
    NamePair("CARROTS WHOLE ORG 1 LB", 99, "Organic Whole Carrots", "carrots"),
    NamePair("R-SALAD ARUGULA WILD 7 0", 229, "Trader Joes Baby Arugula", "arugula"),
    NamePair("R- LETTUCE GEM LITTLE", 349, "Little Gem Lettuce", "lettuce"),
    NamePair("GINT BKD BEANS IN TOMATO", 199, "Giant Baked Beans in Tomato Sauce", "giant beans"),
    NamePair("LIGHTLY SMOKED MUSSELS I", 249, "Lightly Smoked Mussels", "smoked mussels"),
    NamePair("SAUSAGE PORK NAT CRATE F", 649, "hot Italian sausage made with pork", "pork sausage"),
    NamePair("50% LESS SALT DRY RS PIS", 699, "50% Less Salt Dry Roasted & Salted Pistachios", "pistachios"),
    NamePair("COFFEE BLAST ICE CREAM", 499, "Coffe bean blast", "coffee ice cream"),
    NamePair("MUSHROOM RISOTTO", 399, "Mushroom Risotto", "risotto"),
    NamePair("FRIES SEASONED WAFFLE CU", 379, "Seasoned Waffle Cut Fries", "waffle fries"),
    NamePair("BANANA ORG EACH", 232, "Banana", "bananas"),
    NamePair("PERSIMMONS EACH FUYU", 445, "Fuyu persimmons", "persimmons"),
    NamePair("R-BLUEBERRIES REALLY BIG", 499, "Blueberries", "blueberries"),
    NamePair("PLANTAIN CHIPS", 199, "Plantain Chips", "plantain chips"),
    NamePair("POTATO BAG TEENY TINY 1", 229, "Yellow Fingerling Idaho Potatoes", "potatoes"),
    NamePair("DARK CHOCOLATE THINS NO", 299, "Dark Chocolate Thins with Roasted Cocoa Nibs & Sea Salt", "dark chocolate"),
    NamePair("BURRITOBREAKFAST CHICKE", 898, "CHICKEN SAUSAGE BREAKFAST BURRITO", "breakfast burritos"),
)

val LIDL_121083 = listOf(
    NamePair("Ground Beef", 649, "Organic Ground Beef 90% Lean / 10% Fat", "ground beef"),
    NamePair("Mild Ch1li Be ans", 188, "CHILI BEANS RED BEANS MILD CHILI SAUCE", "chili beans"),
    NamePair("Di ced Tomatoes", 87, "Canned Diced Tomatoes", "diced tomatoes"),
    NamePair("Tomato Sauce", 48, "Tomato sauce", "tomato sauce"),
    NamePair("Asian Sauces", 349, "Korma Sauce", "korma sauce"),
    NamePair("Sundried Tomato", 249, "Sundried Tomato", "sun dried tomatoes"),
    NamePair("Dill Spears", 275, "Dill Spears", "dill pickles"),
    NamePair("Flour Torti l l as", 175, "Flour tortillas", "tortillas"),
    NamePair("Beetroot Slices", 219, null, "beetroot"),
    NamePair("Mi xed Vegetables", 255, "Mixed Veggies", "frozen vegetables"),
    NamePair("Classic Franks", 99, "Classic Franks", "hot dogs"),
    NamePair("Kritharaki Pasta", 109, "Kritharaki", "orzo"),
    NamePair("Gyoza", 519, "CHICKEN GYOZA POTSTICKERS", "gyoza"),
    NamePair("Bread Dumplings", 149, null, "dumplings"),
    NamePair("Honey Turkey", 375, null, "turkey"),
    NamePair("Sharp Cheddar", 149, "Sharp ceddar cheese", "cheddar"),
    NamePair("Hot Dog Buns", 135, "Hot Dog Buns", "hot dog buns"),
    NamePair("WW Country Bread", 269, "100% Whole Wheat Bread", "bread"),
    NamePair("Romaine Hearts", 399, "Romaine Hearts", "romaine"),
    NamePair("Plain Bagels", 189, null, "bagels"),
    NamePair("Peppers Sweet Bell", 359, null, "bell peppers"),
    NamePair("Tomatoes on Vineoeio 0.64 lb", 95, "Tomatoes on Vine", "tomatoes"),
    NamePair("Red Oni ons", 199, "Red Onions", "onions"),
)

val TRADER_JOES_63621 = listOf(
    NamePair("ORGANIC SOY BEVERAGE ORI", 229, "Organic Non-Dairy Soy Beverage Unsweetened", "soy milk"),
    NamePair("HAND SOAP BERGAMOT AND V", 399, null, "hand soap"),
    NamePair("A-MANDARIN DEKOPON 2LB B", 549, "Sumo", "mandarins"),
    NamePair("MACADAMIAS DRY ROASTED &", 799, "Macadamia nuts", "macadamia nuts"),
    NamePair("EGGPLANT EACH", 159, "Eggplant", "eggplant"),
    NamePair("GRAPES GREEN SEEDLESS OR", 599, "grapes", "green grapes"),
    NamePair("MILK ORGANIC HALF GALLON", 399, null, "milk"),
    NamePair("CHICKEN GYOZA", 399, "Chicken Gyoza Potstickers Dark Chicken Meat & Vegetable Dumplings", "chicken gyoza"),
    NamePair("PANCAKE THAI COCONUT - K", 379, "Thai coconut pancakes", "coconut pancakes"),
    NamePair("MUSHROOM RISOTTO", 399, "Mushroom Risotto", "mushroom risotto"),
    NamePair("RISOTTO SEMPLICE", 399, "Risotto Simple", "plain risotto"),
    NamePair("GINT BKD BEANS IN TOMATO", 398, "Giant Baked Beans in Tomato Sauce", "baked beans"),
    NamePair("BURRITO BREAKFAST CHICKE", 898, "CHICKEN SAUSAGE BREAKFAST BURRITO", "burritos"),
    NamePair("TARTAR SAUCE SQUEEZE", 349, "Tartar Sauce", "tartar sauce"),
    NamePair("NEW ENGLAND CLAM CHOWDER", 499, null, "clam chowder"),
    NamePair("SMOKED OYSTERS IN OLIVE", 399, "Smoked Oysters", "oysters"),
    NamePair("TURKEY CLUB WRAP", 549, "Turkey Club Wrap", "turkey wrap"),
    NamePair("CHICKEN & CHEESE TAMALES", 399, null, "tamales"),
    NamePair("AVOCADO BAG HASS TEENY T", 399, "Teeny Tiny Avocados", "avocados"),
    NamePair("SAUSAGE CHICKEN JALAPENO", 429, "Spicy Jalapeño Chicken Sausage", "chicken sausage"),
    NamePair("ORG NO SALT WHITE TORTIL", 399, "Organic White Corn Tortilla Chips", "tortilla chips"),
    NamePair("POTATO CHIPS BUTTER GARL", 299, "Irish Potato Chips", "potato chips"),
    NamePair("SPANISH TAPAS SAMPLER", 549, "Spanish Cheese Tapas Sampler", "cheese sampler"),
)

val COSTCO_116886 = listOf(
    NamePair("BLACK GRAPE", 799, "Black grapes", "black grapes"),
    NamePair("ORG BELLAS", 699, "Organic Mini Bella", "mushrooms"),
    NamePair("CHERRIES", 899, "Cherries", "cherries"),
    NamePair("ALVARADO ST", 899, "Rye & Chia Bread", "bread"),
    NamePair("PE GRANOLA", 799, "Organic Original Salty-sweet Granola", "granola"),
    NamePair("KS ORG WALNU", 1159, "Organic Walnuts", "walnuts"),
    NamePair("PUMPKIN SEED", 799, "Organic Sprouted Pumpkin Seeds Sea Salt", "pumpkin seeds"),
    NamePair("ORG ROMAINE", 699, "Romaine Hearts", "romaine lettuce"),
    NamePair("COCKTAIL TOM", 599, "Campari Tomatoes On The Vine", "cocktail tomatoes"),
    NamePair("HAMI MELON", 499, "Hami melon", "melon"),
    NamePair("LAOBAN CHIX", 1199, "Ginger Chicken Dumplings", "chicken dumplings"),
    NamePair("POM JUICE", 669, "100% Pomegranate Juice", "pomegranate juice"),
    NamePair("CA REDEMP VA", 10, null, null),
    NamePair("BLACK COD", 1097, null, "cod"),
    NamePair("SHRIMP", 1216, null, "shrimp"),
    NamePair("CKNSSGBURITO", 1599, "Egg chicken sausage cheese burrito", "breakfast burritos"),
    NamePair("BABY DILL", 549, "Organic kosher baby dills", "pickles"),
    NamePair("ORG GRN GRPS", 849, "Organic Seedless Grapes", "green grapes"),
    NamePair("AVOCADOS", 899, "Avocado", "avocados"),
    NamePair("ORG 2% MILK", 1289, "Reduced Fat Milk", "2% milk"),
    NamePair("LYCHEE", 699, "Lychee", "lychees"),
    NamePair("ORG BANANAS", 249, "Organic bananas", "bananas"),
    NamePair("ORG ATAULFO", 799, "Organic Mangos", "mangoes"),
)

val COSTCO_84025 = listOf(
    NamePair("ORG BELLAS", 699, "Baby Bella Mushrooms Whole", "baby bella mushrooms"),
    NamePair("A2YOGURT", 899, "A2 Organic Whole Milk Yogurt", "yogurt"),
    NamePair("ORG RASPBERY", 849, "Organic Raspberries", "raspberries"),
    NamePair("AVOCADOS", 599, "Avocado", "avocado"),
    NamePair("ORG STRWBRRY", 1199, "organic strawberries", "strawberries"),
    NamePair("ORG SQUASH", 799, "Organic mixed squash", "squash"),
    NamePair("ALLEGRA 110", 3849, "Allegra 110", "allergy pills"),
    NamePair("ARM&HAMMER", 899, "Pure Baking Soda", "baking soda"),
    NamePair("RN PROBIOTIC", 1999, "Women's Care Probiotic 25 Billion", "probiotic"),
    NamePair("SUJA GINGER", 899, "Ginger Love", "ginger shots"),
    NamePair("CA REDEMP VA", 30, null, null),
    NamePair("FIGS", 699, "Fruit Black Mission Figs", "figs"),
    NamePair("TORT TILAPIA", 1099, "Tortilla Crusted Tilapia", "tilapia"),
    NamePair("KS ALMND BTR", 799, "Creamy Almond Butter", "almond butter"),
    NamePair("PRAWN HACAO", 1549, "Prawn Hacao with Soy Ginger Sauce", "shrimp dumplings"),
    NamePair("KS3PLYTISSUE", 1599, null, "tissues"),
    NamePair("SHINE MUSCAT", 1299, null, "grapes"),
    NamePair("4LB OG HONEY", 1049, null, "honey"),
)

val ALDI_63749 = listOf(
    NamePair("Org Whole Omega-3", 878, "Organic Whole Omega-3 Milk", "whole milk"),
    NamePair("Chicken Sausage", 289, "mild ITALIAN STYLE CHICKEN SAUSAGE", "sausage"),
    NamePair("Strawberries", 289, "Strawberries", "strawberries"),
    NamePair("Raspberries", 269, "Raspberries", "raspberries"),
    NamePair("Sprouted Breads", 359, "Sprouted Breads", "sprouted bread"),
    NamePair("Mild Salsa", 199, "CHUNKY SALSA", "salsa"),
    NamePair("Valentines Kitchen", 399, "Valentines Kitchen", null),
    NamePair("Seaweed Snacks", 199, "Roasted Sea Salt Seaweed Snacks", "seaweed"),
    NamePair("Orgnc GF Chkn tndr", 899, "Organic Gluten Free Chicken Tenders", "chicken tenders"),
    NamePair("Broccoli Florets", 109, "Broccoli Florets", "broccoli"),
    NamePair("Avocado Oil Chips", 299, "Avocado Oil Sea Salt & Vinegar Kettle Cooked Potato Chips", "avocado oil chips"),
    NamePair("Flat Leaf Spinach", 179, "Flat Leaf Spinach", "spinach"),
    NamePair("Liquid Wtr Enhancr", 585, "Orange Tangerine Liquid Water Enhancer", "water enhancer"),
)

class NameScore(val right: Int, val wrong: List<String>, val missed: List<String>, val certain: Int, val certainAndWrong: List<String>) {
    override fun toString() = "right $right (certain $certain), wrong ${wrong.size} $wrong, missed ${missed.size} $missed, " +
        "certain and wrong ${certainAndWrong.size}"
}

/** Matches [names] against the whole receipt without telling the matcher any price. */
fun scoreNames(receipt: List<NamePair>, names: (NamePair) -> String?): NameScore {
    val wanted = receipt.mapNotNull { pair -> names(pair)?.let { pair to it } }
    val cart = wanted.mapIndexed { i, (_, name) -> CartEntry(i.toLong(), name, 1, null) }
    val report = ReceiptMatcher.match(cart, Receipt(receipt.map { ReceiptLine(it.printed, 1, it.cents) }, null, null, null))
    val (right, wrong) = report.matches.partition { it.line.name == wanted[it.entry.id.toInt()].first.printed }
    fun show(m: ReceiptMatch) = "${m.entry.name} -> ${m.line.name}"
    return NameScore(
        right = right.size,
        wrong = wrong.map(::show),
        missed = report.notOnReceipt.map { "${it.name} (${wanted[it.id.toInt()].first.printed})" },
        certain = right.count { it.certain },
        certainAndWrong = wrong.filter { it.certain }.map(::show),
    )
}

/** What is matched when nothing in the cart is on the receipt. */
fun falseMatches(cart: List<NamePair>, receipt: List<NamePair>, names: (NamePair) -> String?): List<ReceiptMatch> = ReceiptMatcher.match(
    cart.mapNotNull(names).mapIndexed { i, name -> CartEntry(i.toLong(), name, 1, null) },
    Receipt(receipt.map { ReceiptLine(it.printed, 1, it.cents) }, null, null, null),
).matches
