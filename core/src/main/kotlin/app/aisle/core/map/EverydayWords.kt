package app.aisle.core.map

import app.aisle.core.trip.Category

/** What customers ask for in words that are not on the label. */
internal object EverydayWords {
    /**
     * Names before the = are the same thing, whichever is on the label and whichever is asked for. Those after it are that thing
     * as well, but whoever asks for one of them wants no other.
     */
    private const val SAME = """
        loo roll, toilet roll, toilet paper, toilet tissue, bathroom tissue = andrex, cushelle, nouvelle, charmin
        kitchen roll, kitchen towel, kitchen paper, paper towel = regina, plenty
        tissue, hankie = kleenex
        washing powder, washing liquid, washing capsule, laundry detergent, detergent = persil, ariel, daz, surf
        fabric softener, fabric conditioner, softener = comfort, lenor
        washing up liquid, fairy liquid, dish soap, dish liquid
        dishwasher tablet, dishwasher pod = finish
        bleach = domestos
        tin foil, foil, kitchen foil, aluminium foil
        cling film, cling wrap, food wrap
        bin bag, bin liner, refuse sack, black bag, black sack, rubbish bag, bin sack
        nappy, diaper = pampers, huggies
        baby wipe, wet wipe
        baby milk, formula, infant milk = aptamil, cow gate
        soap, hand soap, hand wash, handwash
        shower gel, body wash
        toothpaste = colgate, sensodyne, aquafresh
        painkiller, headache tablet = paracetamol, ibuprofen, nurofen, panadol
        plaster, band aid
        potato, spud
        spring onion, scallion
        courgette, zucchini
        aubergine, eggplant
        coriander, cilantro
        swede, turnip
        bread, loaf, sliced pan
        roll, bap, bun, burger bun
        wrap, tortilla, tortilla wrap
        soda farl, soda bread, farl
        bacon, rasher, bacon rasher
        mince, minced beef, ground beef
        houmous, chickpea dip
        butter = lurpak, kerrygold
        margarine, marg, spread = flora, stork, dairygold
        chip, french fry, oven chip = mccain
        ice lolly, lolly, ice pop
        baked bean, beanz
        chopped tomato, tinned tomato, plum tomato
        ketchup, red sauce, tomato ketchup
        brown sauce, hp sauce
        mayonnaise, mayo
        pasta sauce, spaghetti sauce, bolognese sauce = dolmio
        gravy, gravy granule = bisto
        stock cube, stock = oxo
        cornflour, corn flour, corn starch, cornstarch
        bicarbonate soda, bicarb, baking soda, bread soda
        icing sugar, powdered sugar
        caster sugar, castor sugar
        porridge, porridge oat, oat, oatmeal = ready brek
        chocolate spread = nutella
        tea, tea bag, teabag = punjana, nambarrie, barrys, tetley, pg tip, typhoo, yorkshire tea, twinings
        coffee = nescafe, kenco, douwe egberts, cappuccino, latte
        hot chocolate, drinking chocolate
        popcorn = butterkist
        coke, coca cola
        cola = coke, coca cola, pepsi
        squash, diluting juice, dilutable juice, cordial = robinsons, miwadi, ribena
        energy drink = red bull, monster, lucozade
        sparkling water, fizzy water
        beer = lager, ale, stout, ipa, guinness, harp, heineken, carlsberg, tennents, budweiser, corona
        cider = magners, bulmers
        firelighter, fire lighter
    """

    /** A kind of thing is asked for by its label, "crisps" or "dog food". These are other words for one. */
    private val OF_KIND = mapOf(
        "herb" to "Herbs and spices", "spice" to "Herbs and spices", "veg" to "Vegetables", "cooked meat" to "Cooked meats",
        "cold meat" to "Cooked meats", "sandwich meat" to "Cooked meats", "cake" to "Cakes and pastries", "bun" to "Rolls and wraps",
        "breakfast cereal" to "Cereals", "candy" to "Sweets", "pop" to "Fizzy drinks", "mineral" to "Fizzy drinks", "washing" to "Laundry",
        "medicine" to "Medicines", "juice" to "Juice and squash", "sauce" to "Table sauces",
    )

    /** What a shop does to food, which the label leaves out. */
    private val DONE_TO = mapOf("tinned" to Category.CANNED, "canned" to Category.CANNED, "frozen" to Category.FROZEN)

    /** "A tin of beans" is asked for in beans. */
    private val CONTAINER = Regex(
        "^\\s*(?:(?:an?|some|the)\\s+)?(?:(?:tin|can|pack|packet|bag|box|jar|bottle|carton|tub|tube|loaf|bunch|punnet|bar|roll|bit|kilo|pint|litre)s?\\s+of\\s+)?",
        RegexOption.IGNORE_CASE,
    )

    class Meaning(
        /** Other names for the thing, each as its shapes. */
        val names: List<List<String>>,
        /** Labels that count only when they are of the kind that was asked for, because some brands make several. */
        val brands: List<List<String>>,
        /** The kind that these have to be of. */
        val kind: String?,
        /** Kinds that are meant as a whole. */
        val kinds: Set<String>,
        val category: Category?,
    )

    private val meanings: Map<List<String>, Meaning> = HashMap<List<String>, Meaning>().apply {
        val reader = ProductNames()
        fun shapes(name: String) = name.trim().split(Regex("\\s+")).filter { it != "and" }.map(Reading::shape)
        for (line in SAME.trimIndent().lines().filter(String::isNotBlank)) {
            val (names, brands) = (line.split('=') + "").map { side -> side.split(',').filter(String::isNotBlank).map(::shapes) }
            val kind = line.substringBefore('=').split(',').firstNotNullOfOrNull { reader.read(it).kind }
            for (name in names) put(name, Meaning(names, brands, kind, emptySet(), null))
        }
        fun addKinds(name: List<String>, kinds: Set<String>) {
            val known = get(name)
            put(name, Meaning(known?.names.orEmpty(), known?.brands.orEmpty(), known?.kind, known?.kinds.orEmpty() + kinds, null))
        }
        for ((label, kinds) in Kinds.labels()) addKinds(shapes(label), kinds)
        for ((name, kind) in OF_KIND) addKinds(shapes(name), setOf(kind))
        for ((name, category) in DONE_TO) put(shapes(name), Meaning(emptyList(), emptyList(), null, emptySet(), category))
    }

    private val things: Set<List<String>> = meanings.filterValues { it.names.isNotEmpty() }.keys

    /** True for a label with a word that people would ask for: popcorn stands with the crisps, but nobody calls it crisps. */
    fun isNamedIn(label: Reading): Boolean =
        (1..LONGEST).any { length -> label.shapes.windowed(length).any { it in things } }

    /** The longest name anything here has, in words. */
    val LONGEST = meanings.keys.maxOf { it.size }

    fun of(shapes: List<String>): Meaning? = meanings[shapes]

    /** For someone who is still typing "loo r". */
    fun startingWith(shapes: List<String>): List<Meaning> = meanings.filterKeys { name ->
        name.size >= shapes.size && name.subList(0, shapes.size - 1) == shapes.dropLast(1) && name[shapes.size - 1].startsWith(shapes.last())
    }.values.toList()

    fun withoutContainer(query: String): String = query.replaceFirst(CONTAINER, "")
}
