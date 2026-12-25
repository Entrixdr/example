package app.aisle.core.diet

internal enum class TermKind {
    /** Names the food. */
    NAMES,

    /** Names the food too, but its own ingredients may follow in brackets and say otherwise. */
    NAMED_RECIPE,

    /** May or may not be made with it. */
    AMBIGUOUS,

    /** Like [AMBIGUOUS], but settled when its own ingredients follow in brackets. */
    RECIPE,

    /** Like [AMBIGUOUS], but settled when a source such as "sunflower" is named next to it. */
    SOURCE_UNSTATED,

    /** Contains the word but is something else: "coconut milk", "peanut butter". */
    LOOK_ALIKE,
}

/**
 * Matches one word of a phrase. Syntax: `milk` (also plural), `{a|b}` any of, and `*milk*`, `milk*`, `*milk` for parts of words. There are no
 * spaces inside braces. A phrase ending in ` $` matches only at the end of an item.
 */
internal class WordPattern private constructor(
    /** The words, or parts of words, this pattern names. Also used to recognize misread ones. */
    val stems: Set<String>, private val open: Open, private val exact: Boolean,
) {
    private enum class Open { NONE, START, END, BOTH }

    /** True when only the words in [stems] can match, so terms can be looked up by them. */
    val isWholeWord: Boolean get() = open == Open.NONE

    fun matches(t: Token): Boolean = when {
        open == Open.NONE -> t.norm in stems || (!exact && t.singulars.any { it in stems })
        FREE_ENDINGS.any { t.norm.endsWith(it) } || t.norm.startsWith("bez") -> false
        else -> stems.any {
            when (open) {
                Open.START -> t.norm.endsWith(it)
                Open.END -> t.norm.startsWith(it)
                else -> it in t.norm
            }
        }
    }

    /** How much of the word [t] this pattern spells out. */
    fun precision(t: Token): Int = if (isWholeWord) t.norm.length else stems.filter { it in t.norm }.maxOfOrNull { it.length } ?: 0

    fun matchesMisread(t: Token): Boolean = t.misreadOf.any { it in stems }

    companion object {
        /** "glutenfree", "laktosefrei", "glutenvrij", "glutenfri". Polish and Czech put it first: "bezglutenowy". */
        private val FREE_ENDINGS = listOf("free", "frei", "freie", "freies", "less", "vrij", "vrije", "fri", "fria", "fritt")

        fun parse(body: String, exact: Boolean): WordPattern {
            if (body.startsWith("{")) return WordPattern(body.trim('{', '}').split('|').toSet(), Open.NONE, exact)
            val open = when {
                body.startsWith("*") && body.endsWith("*") -> Open.BOTH
                body.startsWith("*") -> Open.START
                body.endsWith("*") -> Open.END
                else -> Open.NONE
            }
            return WordPattern(setOf(body.trim('*')), open, exact)
        }
    }
}

internal class Term(val words: List<WordPattern>, val kind: TermKind, val endsItem: Boolean)

/** Terms for one allergen or one kind of food. Phrases are separated by commas or new lines. */
internal class Lexicon(
    names: String,
    namedRecipes: String = "",
    ambiguous: String = "",
    recipes: String = "",
    sourceUnstated: String = "",
    /** Words that settle what a [TermKind.SOURCE_UNSTATED] or [TermKind.NAMED_RECIPE] food was made from. */
    val statedSources: Set<String> = emptySet(),
    lookAlikes: String = "",
    /** Names only in texts that are not English, because English uses the word for something else. */
    foreignNames: String = "",
    /** Comes from an animal, so "vegan" or "plant-based" in front of it means something else. */
    val isAnimal: Boolean = false,
) {
    private val common = parse(names, TermKind.NAMES) + parse(namedRecipes, TermKind.NAMED_RECIPE) + parse(ambiguous, TermKind.AMBIGUOUS) + parse(recipes, TermKind.RECIPE) +
        parse(sourceUnstated, TermKind.SOURCE_UNSTATED) + parse(lookAlikes, TermKind.LOOK_ALIKE)
    private val withForeign = common + parse(foreignNames, TermKind.NAMES)

    /** Single words that name the food. A part of a word such as "sesam" does not help to spot a misread one, so the whole word is listed next to it. */
    val nameWords: Set<String> = common.filter { it.kind in NAMING && it.words.size == 1 }
        .flatMap { it.words.single().stems }.filter { word -> word.all { it.isLetter() } }.toSet()

    /** The words of names such as "sulphur dioxide". */
    val phraseWords: Set<String> = common.filter { it.kind in NAMING && it.words.size > 1 }.flatMap { t -> t.words.flatMap { it.stems } }.filter { word -> word.all { it.isLetter() } }.toSet()

    /** Every whole word mentioned, for telling a real word from a misread one. */
    val vocabulary: Set<String> = withForeign.flatMap { t -> t.words.flatMap { it.stems } }.toSet()

    private val commonIndex = Index(common)
    private val foreignIndex = Index(withForeign)

    /** Terms whose first word may match [t]. */
    fun startingWith(t: Token, english: Boolean): List<Term> = (if (english) commonIndex else foreignIndex).startingWith(t)

    private class Index(terms: List<Term>) {
        private val byWord = HashMap<String, MutableList<Term>>()
        private val others = ArrayList<Term>()

        init {
            for (term in terms) {
                if (term.words.first().isWholeWord) term.words.first().stems.forEach { byWord.getOrPut(it) { ArrayList() } += term }
                else others += term
            }
        }

        fun startingWith(t: Token): List<Term> {
            val named = (t.singulars + t.misreadOf).flatMap { byWord[it].orEmpty() }
            return if (named.isEmpty()) others else others + named.distinct()
        }
    }

    private fun parse(phrases: String, kind: TermKind): List<Term> =
        phrases.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }.map { phrase ->
            val parts = phrase.removeSuffix("$").split(' ').filter { it.isNotEmpty() }
            Term(
                parts.mapIndexed { i, p -> WordPattern.parse(p, exact = kind == TermKind.LOOK_ALIKE && i < parts.lastIndex) },
                kind,
                endsItem = phrase.endsWith("$"),
            )
        }

    private companion object {
        val NAMING = setOf(TermKind.NAMES, TermKind.NAMED_RECIPE)
    }
}

internal object Lexicons {
    private const val PLANT_MILK =
        "{coconut|almond|oat|soy|soya|rice|cashew|hemp|hazelnut|macadamia|pea|flax|nut|plant|vegan|tigernut|pistachio|walnut|quinoa|potato|peanut|sesame|lupin|spelt|barley}"
    private const val PLANT_BUTTER =
        "{peanut|cocoa|cacao|shea|almond|nut|cashew|hazelnut|pistachio|walnut|pecan|macadamia|sunflower|seed|parkii|parki|soy|soya|soynut|mango|apple|pumpkin|coconut|sesame|illipe|kokum|cupuacu|murumuru|cookie|vegan|plant|groundnut}"

    private const val MILK_LOOK_ALIKES = """
        $PLANT_MILK milk, plant based milk, coconutmilk, almondmilk, soymilk, soyamilk, oatmilk, ricemilk, nutmilk, milk thistle, milkweed, milkfish
        $PLANT_BUTTER butter, plant based butter, butter {bean|lettuce}, butter nut squash, butternut*, butterkist, butterfly, butterhead, butterfish, butterbean, buttercup
        sunbutter, peanutbutter, cocoabutter, sheabutter, almondbutter
        cream of {tartar|tarter|coconut|wheat|rice}, cream {style|corn|cracker|soda|sherry}, {coconut|cashew|oat|soy|soya|almond|hemp|rice|vegan|shaving|plant} cream, salad cream
        {coconut|cashew|oat|soy|soya|almond} {yogurt|yoghurt|yoghourt|kefir}, {coconut|cashew|oat|soy|soya|almond} ice cream, water kefir, leite de {coco|amendoa|amendoas|soja|aveia}, {soy|soya|tofu} paneer, vegetable ghee
        {coco|ocoa} butter, dairy {alternative|substitute}
        {vegan|cashew|almond|plant|head} cheese, plant based {cheese|cream}, headcheese, {vegan|cashew|almond|plant} cream cheese, vegan sour cream, vegan {yogurt|yoghurt|gelato}
        dairy free {cheese|cream|butter|yogurt|yoghurt|milk}, non dairy {cheese|cream|butter|yogurt|yoghurt|milk}, {bean|soy|soya|soybean|tofu} curd, *galactose*, romano {bean|pepper}
        lait {de|d} {coco|amande|amandes|avoine|soja|riz|noisette|noisettes|cajou|epeautre|chanvre}, beurre {de|d} {cacao|cacahuete|cacahuetes|arachide|arachides|karite|coco|amande|amandes}
        leche de {coco|almendra|almendras|avena|soja|soya|arroz}, mantequilla de {cacao|cacahuete|cacahuetes|cacahuate|mani|almendra|almendras|karite}, nata de coco
        {creme|crema} {de|di} {cacahuete|cacahuetes|cacahuate|coco|cocco|arachidi|nocciole|nocciola|cacao|mani|almendras|tartaro|tartre|mandorle|marrons}
        latte di {cocco|mandorla|mandorle|soia|riso|avena|nocciola|nocciole}, burro di {cacao|arachidi|karite|cocco|mandorle}
        kokosmilch*, mandelmilch*, sojamilch*, hafermilch*, reismilch*, milchsaure*, kakaobutter*, kokosbutter*, erdnussbutter*, mandelbutter*, nussbutter*, cashewbutter*
    """

    /** Anything else in front of "flour", a misread grain included, leaves open whether it is wheat. */
    private const val GLUTEN_FREE_GRAIN =
        "{rice|maize|corn|soya|soy|soybean|soyabean|mustard|gram|chickpea|chickpeas|pea|peas|lentil|lentils|bean|beans|faba|fava|tapioca|potato|buckwheat|peanut|quinoa|millet|carob|sorghum|teff|" +
            "germ|polenta|pulse|pulses|dall|konjac|cassava|amaranth|coconut|linseed|flaxseed|hemp|almond|hazelnut|chestnut|walnut|cashew|nut|seed|seeds|sesame|sunflower|pumpkin|grapeseed|lupin|lupine|masa|tigernut|chufa|banana|plantain|" +
            "arrowroot|beetroot|cauliflower|broccoli|guar|algal|urid|urad|dal|dahl|blackgram|jowar|bajra|ragi|mung|moong|besan|cricket|fonio|yam|cornstarch|glutenfree}"

    val milk = Lexicon(
        names = """
            *milk*, dairy, *whey*, *casein*, caseinate, *kasein*, lactose*, *laktose*, lattosio, *lactalbumin*, *lactoglobulin*, lactoferrin, ghee, *butter*, *cheese*, cream, curd,
            half and half, *yogurt*, *yoghurt*, yoghourt, yogourt, kefir, quark, skyr, labneh, paneer, ricotta, mozzarella, parmesan, parmigiano, cheddar, mascarpone, feta, gouda,
            provolone, gorgonzola, gruyere, brie, camembert, emmental, emmentaler, halloumi, manchego, pecorino, asiago, havarti, cotija, romano, colby, {monterey|pepper} jack, edam,
            stilton, burrata, red leicester, double gloucester, wensleydale, caerphilly, regato, {grana|gran} padano, roquefort, comte, taleggio, dolcelatte, reblochon, jarlsberg, fontina,
            raclette, maasdam, raita, lassi, khoya, horlicks, ovaltine, gelato, dulce de leche, cajeta, creme {fraiche|anglaise|liquide|entiere|legere|epaisse|patissiere}, recaldent, simplesse
            leite, lait, laitier*, laitiere*, lactoserum, beurre, babeurre, fromage*, yaourt, leche, lacteo*, lactea*, mantequilla, *queso*, nata, crema, lactosa
            *milch*, *molke*, *sahne*, *rahm, *kase*, *joghurt*, schmand, topfen, latte, burro, formaggi*, panna, siero, latticini
        """,
        ambiguous = """
            $PLANT_MILK milk chocolate, creme, creamer, whitener, {yogurt|yoghurt} {culture|ferment}, joghurtkultur*, lactulose
        """,
        recipes = """
            custard, white chocolate, butterscotch, toffee, ganache, bechamel, alfredo, pesto, ranch, tzatziki, margarine, brioche, caesar dressing, fudge, yorkshire pudding, rice pudding,
            champ, colcannon, scone, quiche, {cheese|milk|butter|cream} {substitute|analogue|alternative|replacer}
        """,
        lookAlikes = MILK_LOOK_ALIKES,
        foreignNames = "creme",
        isAnimal = true,
    )

    /** What dairy products are called. Biscuits, sweets, coffees and curries are called "cream", "crema" and "butter chicken" too. */
    val dairyProducts = Lexicon(
        names = """
            milk, buttermilk, {milky|milkybar}, dairy, whey, ghee, *yogurt*, *yoghurt*, yoghourt, skyr, kefir, quark, butter, buttered, *cheese*, cheddar, mozzarella, parmesan, mascarpone, ricotta, feta, gouda, edam, brie, camembert, halloumi,
            stilton, paneer, gruyere, emmental, manchego, burrata, red leicester, double gloucester, wensleydale, panna cotta, {ice|fresh|single|double|whipping|whipped|clotted|sour|soured} cream
        """,
        lookAlikes = "$MILK_LOOK_ALIKES, milk {bottle|teeth|shake}, golden milk, ice cream soda, butter chicken, bread and butter, {black|maple|nutter} butter, for cheese, cheese {board|lover}",
        isAnimal = true,
    )

    val eggs = Lexicon(
        names = """
            egg, eggwhite*, eggyolk*, yolk, eggnog, eggshell*, wholeegg, albumen*, ovalbumin*, ovomucoid*, ovomucin, ovotransferrin, livetin, vitellin, meringue*, aioli, hollandaise, bearnaise, lysozyme, lysozym, e1105
            oeuf*, huevo*, ovoproducto*, yema, mayonesa, ei, eier*, *eigelb*, *eiklar*, *huhnerei*, *vollei*, *eipulver*, ovo, ovos, uovo, uova, ovoprodott*, albume, tuorlo, tuorli, maionese
        """,
        namedRecipes = "mayo, mayonnaise, mayonaise",
        ambiguous = "albumin, eiweiss, eiweisspulver",
        recipes = """
            custard, brioche, {tartar|tartare} sauce, ranch, caesar dressing, surimi, challah, salad cream, coleslaw, remoulade, lemon curd, quiche, yorkshire pudding, royal icing
            {chocolate|choc|mini|easter|creme|candy} egg $, {chocolate|choc|easter} egg shell
        """,
        lookAlikes = "egg {plant|replacer}, eierfrucht, {vegan|eggless} {egg|mayo|mayonnaise|meringue|aioli}, plant based {egg|mayo|mayonnaise}, egg free {mayo|mayonnaise}",
        isAnimal = true,
    )

    val peanuts = Lexicon(
        names = """
            *peanut*, pea nut, *groundnut*, ground nut, monkey nut, arachis, goober, beer nut, mandelona
            amendoim*, arachide*, arachidi, cacahuete*, cacahuate*, cacahouete*, mani, *erdnuss*
        """,
        recipes = "mixed nut, satay",
    )

    val treeNuts = Lexicon(
        names = """
            nut, nutmeat, *almond*, *hazelnut*, *walnut*, *cashew*, *pistach*, pistachio, *pistacchi*, *pecan*, *macadamia*, chestnut, beechnut, pinenut, pine kernel, pinekernel, treenut, cobnut, candlenut, pignoli, pinon, filbert, hazel, hazels, *marzipan*,
            praline*, gianduja, gianduia, frangipane, nutella
            amendoa*, avela*, nozes, noix, noisette*, amande*, cajou, chataigne*, pignon, fruits a coque, almendra*, avellana*, nuez, nueces, anacardo*, pinones, frutos de cascara, frutos secos, mazapan
            nuss*, *nusse*, *haselnuss*, *walnuss*, paranuss*, pekannuss*, *mandel*, *pistazi*, schalenfruchte*, *esskastani*, mandorl*, nocciol*, noce, noci, anacardi, pinoli
            frutta a guscio, marzapane
        """,
        ambiguous = "amaretto, ginger nut",
        recipes = "nougat*, pesto, torrone, turron, dukkah, amaretti, bakewell, battenberg, christmas pudding",
        lookAlikes = """
            {pea|ground|soy|soya|corn|cola|kola|tiger|coco|betel|areca|monkey|grape|dough|shea|palm|beer} nut, butter nut squash, water chestnut, {chestnut|chestnuts|almond} mushroom, witch hazel, mandelona, *mandelic*
            noix {de|d} {coco|muscade|palme}, noix {coco|muscade}, noix de {saint|st} jacques, noix de petoncle, nuez moscada, {nuez|nueces} de {coco|palma}, noce moscata, {noce|noci} di cocco
            *erdnuss*, *erdnusse*, *kokosnuss*, *kokosnusse*, *muskatnuss*, *muskatnusse*
        """,
    )

    val soy = Lexicon(
        names = "soy*, soya, *soybean*, *soja*, soia, tofu, edamame, tempeh, miso, natto, shoyu, tamari, okara, yuba, kinako, doenjang, bean curd",
        ambiguous = "gochujang",
        recipes = """
            teriyaki, hoisin, {textured|texturised|texturized} {vegetable|plant} protein, tvp, {hydrolyzed|hydrolysed} {vegetable|plant} protein
        """,
        sourceUnstated = "lecithin, lecithine, lecithinen, lecitina, lecitine, e322, e322i",
        statedSources = setOf(
            "sunflower", "rapeseed", "canola", "corn", "maize", "rice", "egg", "eggs", "soy", "soya", "soybean", "soybeans",
            "tournesol", "colza", "girasol", "girasole", "raps", "sonnenblume", "sonnenblumen", "soja", "soia",
        ),
    )

    val gluten = Lexicon(
        names = """
            *wheat*, *gluten*, barley*, rye, malt, malted, maltextract, spelt*, semolina, couscous, triticale, farro, kamut, khorasan, einkorn, emmer, bulgur, bulghur, bulgar, seitan, durum,
            graham, farina, matzo, matzah, matza, freekeh, orzo, udon, beer, atta, maida, sooji, suji, horlicks, ovaltine, marmite, weetabix, glutine
            {enriched|bread|unbleached|bleached|white|plain|pastry|cake|wholemeal} flour, all purpose flour, self {raising|rising} flour, flour tortilla
            not suitable for coeliac, unsuitable for coeliac, not suitable for {people|those|anyone} with coeliac, unsuitable for {people|those|anyone} with coeliac
            ble, froment, seigle, orge, epeautre, chapelure, semoule, trigo, cebada, centeno, espelta, malta, semola, pan rallado
            *weizen*, *roggen*, *gerste*, *dinkel*, *malz*, grunkern*, paniermehl, frumento, grano {duro|tenero}, segale, malto
        """,
        namedRecipes = "rusk, breadcrumb*, bread crumb, panko, crouton",
        statedSources = setOf("rice", "maize", "corn", "cornflour", "cornstarch", "gram", "chickpea", "potato", "tapioca", "buckwheat", "sorghum", "millet"),
        ambiguous = "oat*, avena, avoine, *hafer*, wheatgrass, wheat grass, barleygrass, barley grass, {brewers|brewer} yeast, soba, *griess*",
        recipes = """
            flour, {soy|soya} sauce, teriyaki, hoisin, gochujang, pasta, noodle, macaroni, spaghetti, bread, cracker, biscuit, cookie, wafer, pretzel, pita, bagel, pie crust, batter,
            gnocchi, dumpling, wonton, ravioli, lasagna, lasagne, muesli, granola, brioche, sourdough, dough, breaded, breading, crust, croissant, pancake, waffle, cake, muffin, brownie, doughnut, donut, stuffing, roux, {hydrolyzed|hydrolysed} {vegetable|plant} protein, imitation crab, farine, harina, mehl
            farl, veda, vegetable roll, pastie, pasty, sausage roll, yorkshire pudding, {black|white} pudding, haggis, faggot, saveloy, crumpet, scone, naan, pitta, chapati, chapatti, roti, paratha, samosa
            flatbread, crispbread, shortbread, gingerbread, cornbread, ciabatta, focaccia, baguette, tortilla, pastry, filo, sponge, bun, toast, quiche, ale, stout, lager
            fusilli, penne, linguine, tagliatelle, vermicelli, farfalle, rigatoni, conchiglie, cannelloni, tortellini, fettuccine, ramen
        """,
        lookAlikes = """
            buckwheat*, buck wheat, glutenous, {corn|maize|rice} gluten, {rice|corn|maize} malt, malted {rice|corn|millet}, malt {dextrin|dextrine}, malto {dextrin|destrine|dextrine}, {root|ginger|birch} beer, ginger ale, beer nut
            $GLUTEN_FREE_GRAIN flour, {grain|gluten|wheat} free flour, flour {treatment|improver|agent}, gluten free {flour|pasta|noodle|bread|cracker|biscuit|cookie|breadcrumb|sourdough|dough|crust|cake|breading}, gluten free bread crumb
            gluten free {white|plain|bread|pastry|cake} flour, gluten free all purpose flour, gluten free self {raising|rising} flour, {tamari|free} soy sauce
            {rice|corn|chickpea|lentil|glass|bean|konjac|shirataki|quinoa|potato|kelp} {pasta|noodle|spaghetti|macaroni|cracker}, {corn|rice|maize} semolina, pasta sauce, breadfruit
            {rice|corn|maize|gram|lentil|chickpea} {cake|tortilla|vermicelli|batter|flatbread|crispbread|crumb|breadcrumb|rusk|sourdough}, {rice|gram|lentil|chickpea} bread, tortilla chip
            {chocolate|bean|pea} vermicelli, {farine|harina|farina|pasta} {de|d|di}, *schmalz*, ble noir, trigo sarraceno, grano saraceno, semola di mais, *buchweizen*
        """,
        foreignNames = "grano",
    )

    val fish = Lexicon(
        names = """
            *fish*, anchovy, anchovie, salmon, tuna, cod, haddock, pollock, pollack, sardine, mackerel, herring, tilapia, trout, halibut, bass, hake, plaice, eel, caviar, roe, surimi, bonito,
            katsuobushi, snapper, flounder, grouper, mahi, barramundi, basa, pangasius, carp, perch, sprat, smelt, sturgeon, kipper, lox, bottarga, nam pla, nuoc mam, isinglass, {dover|lemon} sole
            pilchard, whiting, coley, saithe, whitebait, turbot, brill, mullet, hoki, skate, sild, brisling, bream, croaker, gurnard, john dory, taramasalata, tarama
            peixe*, poisson*, saumon, thon, cabillaud, morue, anchois, maquereau, hareng, merlu, pescado*, atun, bacalao, anchoa*, boqueron*, merluza, sardina*, caballa
            *fisch*, *lachs*, sardelle*, hering*, kabeljau*, forelle*, pesce, salmone, tonno, merluzzo, acciug*, alici, sgombro, baccala
        """,
        ambiguous = "seafood, dashi, {imitation|mock} crab",
        recipes = "worcestershire, worcester sauce, caesar dressing, kimchi",
        lookAlikes = """
            shellfish*, shelfish*, crayfish*, crawfish*, cuttlefish*, jellyfish*, starfish*, goldfish, fisherman*, kingfisher*, fish less, *tintenfisch*, *flachs*, {vegan|vegetarian} {fish|tuna|salmon|worcestershire}
            plant based {fish|tuna|salmon}
        """,
        isAnimal = true,
    )

    val crustaceans = Lexicon(
        names = """
            crustacean*, shrimp*, prawn*, crab, crabmeat, crabstick, lobster, crayfish, crawfish, langoustine, krill, scampi, shellfish*, shelfish*, barnacle, crustace*, crevette*, crabe, homard, ecrevisse*
            gamba, camaron*, cangrejo*, langostino*, langosta, marisco*, bogavante, *krebs*, *garnele*, krabbe*, krustentier*, gamber*, granchi*, aragosta, crostace*
        """,
        ambiguous = "seafood, surimi, glucosamine, chitosan, {imitation|mock} crab",
        recipes = "kimchi",
        lookAlikes = "crab apple, crabapple, {vegan|vegetarian} {shrimp|prawn|crab}, plant based {shrimp|prawn|crab}",
        isAnimal = true,
    )

    val molluscs = Lexicon(
        names = """
            mollus*, mollusc, mollusk, oyster, mussel, clam, scallop, squid, calamar*, octopus, cuttlefish, snail, escargot, abalone, whelk, cockle, periwinkle, conch
            moules, huitre*, poulpe, seiche, coquille saint jacques, noix de {saint|st} jacques, petoncle*, bulot*, mejillon*, almeja*, ostra, pulpo, sepia, berberecho*, vieira*, molusco*
            *muschel*, auster*, *tintenfisch*, weichtier*, cozze, vongol*, ostrica, ostriche, polpo, seppia, lumach*
        """,
        ambiguous = "seafood, shellfish, shelfish",
        lookAlikes = "{oyster|abalone} mushroom, king oyster, oyster {cracker|plant}, austernpilz*, austernseitling*, {vegetarian|vegan} oyster, papryka ostra, ostra papryka",
        isAnimal = true,
    )

    val sesame = Lexicon(
        names = "*sesam*, sesame, tahini, tahina, tahin, tahine, halva, halvah, halwa, benne, gingelly, gomasio, simsim, ajonjoli",
        recipes = "dukkah, hummus, houmous, hommus, baba {ganoush|ghanoush}, zaatar, everything bagel",
    )

    val mustard = Lexicon(
        names = "*mustard*, moutarde, mostaza, senf*, *senf, *senfsaat*, *senfkorner*, *senfmehl*, senape, mostarda",
        recipes = "piccalilli, salad cream",
    )

    val celery = Lexicon(names = "*celery*, celeriac, celeri, apio, *sellerie*, sedano")

    val lupin = Lexicon(names = "lupin*, lupine, altramu*")

    val sulphites = Lexicon(
        names = """
            *sulfit*, sulfite, metabisulfite, *sulphit*, sulphite, metabisulphite, metabisulphate, metabisulfate, *solfit*, {sulphur|sulfur} dioxide, so2, {e220|e221|e222|e223|e224|e225|e226|e227|e228}
            anhydride sulfureux, dioxyde de soufre, dioxido de azufre, anhidrido sulfuroso, schwefeldioxid, anidride solforosa
        """,
        ambiguous = "sulphur, sulfur, {sulphite|sulfite} {ammonia|caramel}, {caustic|ammonia} {sulphite|sulfite}",
    )

    /** Meat and everything else taken from a dead animal, apart from fish and seafood. */
    val meat = Lexicon(
        names = """
            meat, beef, pork, ham, bacon, chicken, turkey, duck, goose, lamb, mutton, veal, venison, bison, rabbit, poultry, bovine, porcine, sausage, pepperoni, salami, prosciutto, chorizo,
            gammon, dripping, steak, mince, rasher, lardon, {black|white} pudding, haggis, faggot, saveloy, chipolata, meatball, oxtail, brisket, sirloin, pheasant, ostrich, offal
            pastrami, nduja, bresaola, guanciale, kabanos, merguez, *wurst*, bovril, pancetta, mortadella, frankfurter, hot dog, jerky, liver, tripe, lard*, tallow, suet, gelatin, gelatine, e441, collagen, bone {broth|stock|marrow|phosphate},
            animal {fat|shortening|gelatin|protein|enzyme}, {animal|calf|veal|kid|lamb} rennet, blood plasma, carmine, carminic acid, cochineal, crimson lake, natural red 4, e120, isinglass
            viande*, porc, poulet, boeuf, jambon, dinde, veau, agneau, canard, saindoux, carne, pollo, cerdo, jamon, ternera, pavo, gelatina, tocino
            *fleisch*, *schwein*, *rinder*, hahnchen*, huhn, pute, speck, speckwurfel*, bauchspeck, *schinken*, *gelatine*, schmalz*, maiale, suino, manzo, bovino, tacchino, strutto, carmin, karmin
        """,
        ambiguous = "vegetable roll, e920, l cysteine, parmesan, parmigiano reggiano, grana padano, pecorino romano, sausage {filled|coated|encased} {in|into|with}, {imitation|mock} {meat|chicken|beef|bacon|ham}",
        recipes = "mincemeat, marshmallow",
        sourceUnstated = "rennet, pepsin, casing, sausage casing",
        statedSources = setOf("microbial", "vegetable", "vegetarian", "plant", "fungal", "vegan", "alginate", "cellulose"),
        lookAlikes = """
            beef tomato, duck sauce, {lamb|lambs} lettuce, collagen {formation|synthesis|production}, mince pie, {soy|soya|mushroom|lentil|quorn|quorntm} mince, {pea|soya|soy|plant|vegetable} protein {mince|sausage|meatball|chicken|bacon}, {tofu|jackfruit} nduja
            marshmallow {root|leaf|plant}, {chicken|duck|goose|turkey} egg, steak {cut|sauce|fries}
            {cauliflower|tofu|mushroom|celeriac|cabbage|soya} steak, jackfruit {pepperoni|bacon|steak|mince}, speckled, specks, {beyond|impossible} {meat|beef}, hot dog {bun|roll}, {coconut|nut|walnut|pecan|almond|vegan|vegetarian|veggie|meatless} meat, plant based meat, meat {substitute|alternative|free|analogue|replacer}
            {vegan|vegetarian|veggie|meatless} {beef|chicken|sausage|bacon|ham|turkey|duck|pepperoni|chorizo|jerky|salami|gelatin|gelatine|lard|collagen}
            plant based {beef|chicken|sausage|bacon|ham|turkey}, {vegetable|plant|agar} {gelatin|gelatine|suet|tallow|lard}, non animal rennet
            product of turkey, {grown|produced|harvested|packed} in turkey, {imported|sourced} from turkey, *fruchtfleisch*, *kokosfleisch*
        """,
        isAnimal = true,
    )

    /** Animal products a vegetarian eats and a vegan does not, apart from milk and eggs. */
    val animalProducts = Lexicon(
        names = """
            honey, beeswax, bees wax, royal jelly, bee pollen, propolis, shellac, e904, e901, e913, lanolin, {confectioner|confectioners} glaze, resinous glaze, miel, *honig*, miele,
            bienenwachs*, schellack*
        """,
        ambiguous = "vitamin d3, cholecalciferol",
        lookAlikes = "vegan {honey|shellac}, vegan vitamin d3, vitamin d3 from lichen, honey {dew|mushroom}",
        isAnimal = true,
    )

    /** Emulsifiers made from the fat of plants or of animals. */
    val glycerides = Lexicon(
        names = "",
        sourceUnstated = "monoglyceride, diglyceride, monodiglyceride, {mono|di} glyceride, {e471|e472|e472a|e472b|e472c|e472d|e472e|e472f}",
        statedSources = setOf("vegetable", "plant", "vegan", "vegetarian", "palm", "rapeseed", "sunflower", "soya", "soy", "coconut", "olive"),
        isAnimal = true,
    )

    val notVegetarian = Lexicon(names = "not suitable for vegetarian, unsuitable for vegetarian")
    val notVegan = Lexicon(names = "not suitable for vegan, unsuitable for vegan, not suitable for {vegetarian|vegetarians} {or|and} vegan")

    fun of(allergen: Allergen): Lexicon = when (allergen) {
        Allergen.MILK -> milk
        Allergen.EGGS -> eggs
        Allergen.PEANUTS -> peanuts
        Allergen.TREE_NUTS -> treeNuts
        Allergen.SOY -> soy
        Allergen.GLUTEN -> gluten
        Allergen.FISH -> fish
        Allergen.CRUSTACEANS -> crustaceans
        Allergen.MOLLUSCS -> molluscs
        Allergen.SESAME -> sesame
        Allergen.MUSTARD -> mustard
        Allergen.CELERY -> celery
        Allergen.LUPIN -> lupin
        Allergen.SULPHITES -> sulphites
    }

    fun of(diet: Diet): List<Lexicon> = when (diet) {
        Diet.VEGETARIAN -> listOf(meat, fish, crustaceans, molluscs, glycerides, notVegetarian)
        Diet.VEGAN -> listOf(meat, milk, eggs, fish, crustaceans, molluscs, animalProducts, glycerides, notVegetarian, notVegan)
    }

    val allergens: List<Lexicon> = Allergen.entries.map(::of)
    val all: List<Lexicon> = allergens + listOf(meat, animalProducts, glycerides)
}
