package app.aisle.core.diet

internal enum class TermKind {
    /** Names the food. */
    NAMES,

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
 * Matches one word of a phrase. Syntax: `milk` (also plural), `{a|b}` any of, `!{a|b}` any word except, and `*milk*`, `milk*`, `*milk`
 * for parts of words. There are no spaces inside braces.
 */
internal class WordPattern private constructor(
    private val options: Set<String>, val negated: Boolean, private val open: Open, private val exact: Boolean,
) {
    private enum class Open { NONE, START, END, BOTH }

    /** Whole words this pattern names, used to recognize misread ones. */
    val stems: Set<String> get() = if (negated) emptySet() else options

    /** True when only the words in [stems] can match, so terms can be looked up by them. */
    val isWholeWord: Boolean get() = !negated && open == Open.NONE

    fun matches(t: Token): Boolean = when {
        negated -> t.isWord && !t.isUnreadable && t.singulars.none { it in options }
        open == Open.NONE -> t.norm in options || (!exact && t.singulars.any { it in options })
        FREE_ENDINGS.any { t.norm.endsWith(it) } -> false
        else -> options.any {
            when (open) {
                Open.START -> t.norm.endsWith(it)
                Open.END -> t.norm.startsWith(it)
                else -> it in t.norm
            }
        }
    }

    fun matchesMisread(t: Token): Boolean = !negated && t.misreadOf.any { it in options }

    companion object {
        /** "glutenfree", "laktosefrei". */
        private val FREE_ENDINGS = listOf("free", "frei", "freie", "freies", "less")

        fun parse(text: String, exact: Boolean): WordPattern {
            val negated = text.startsWith("!")
            val body = text.removePrefix("!")
            if (body.startsWith("{")) return WordPattern(body.trim('{', '}').split('|').toSet(), negated, Open.NONE, exact)
            val open = when {
                body.startsWith("*") && body.endsWith("*") -> Open.BOTH
                body.startsWith("*") -> Open.START
                body.endsWith("*") -> Open.END
                else -> Open.NONE
            }
            return WordPattern(setOf(body.trim('*')), negated, open, exact)
        }
    }
}

internal class Term(val words: List<WordPattern>, val kind: TermKind) {
    /** Leading context words ("rice" in "rice flour") that a look-alike needs but does not explain away. */
    val contextWords: Int = words.takeWhile { it.negated }.size
}

/** Terms for one allergen or one kind of food. Phrases are separated by commas or new lines. */
internal class Lexicon(
    names: String,
    ambiguous: String = "",
    recipes: String = "",
    sourceUnstated: String = "",
    /** Words that settle where a [TermKind.SOURCE_UNSTATED] food came from. */
    val statedSources: Set<String> = emptySet(),
    lookAlikes: String = "",
    /** Names only in texts that are not English, because English uses the word for something else. */
    foreignNames: String = "",
) {
    private val common = parse(names, TermKind.NAMES) + parse(ambiguous, TermKind.AMBIGUOUS) + parse(recipes, TermKind.RECIPE) +
        parse(sourceUnstated, TermKind.SOURCE_UNSTATED) + parse(lookAlikes, TermKind.LOOK_ALIKE)
    private val withForeign = common + parse(foreignNames, TermKind.NAMES)

    /** Single words that name the food. A part of a word such as "sesam" does not help to spot a misread one, so the whole word is listed next to it. */
    val nameWords: Set<String> = common.filter { it.kind == TermKind.NAMES && it.words.size == 1 }
        .flatMap { it.words.single().stems }.filter { word -> word.all { it.isLetter() } }.toSet()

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
            val parts = phrase.split(' ').filter { it.isNotEmpty() }
            Term(
                parts.mapIndexed { i, p -> WordPattern.parse(p, exact = kind == TermKind.LOOK_ALIKE && i < parts.lastIndex) },
                kind,
            )
        }
}

internal object Lexicons {
    private const val PLANT_MILK =
        "{coconut|almond|oat|soy|soya|rice|cashew|hemp|hazelnut|macadamia|pea|flax|nut|plant|vegan|tigernut|pistachio|walnut|quinoa|potato|peanut|sesame|lupin|spelt|barley}"
    private const val PLANT_BUTTER =
        "{peanut|cocoa|cacao|shea|almond|nut|cashew|hazelnut|pistachio|walnut|pecan|macadamia|sunflower|seed|parkii|parki|soy|soya|soynut|mango|apple|pumpkin|coconut|sesame|illipe|kokum|cupuacu|murumuru|cookie|vegan|plant|groundnut}"

    /** Words that can stand before "flour" without saying which grain it is made of. */
    private const val PLAIN_FLOUR_WORDS =
        "{flour|the|and|or|of|with|from|a|enriched|white|brown|organic|fortified|baking|strong|fine|plain|treated|sifted|refined|unbleached|bleached|contains|including|natural|stoneground|milled}"

    val milk = Lexicon(
        names = """
            *milk*, dairy, *whey*, *casein*, caseinate, *kasein*, lactose*, *laktose*, lattosio, *lactalbumin*, *lactoglobulin*, lactoferrin, ghee, *butter*, *cheese*, cream, curd,
            half and half, *yogurt*, *yoghurt*, yoghourt, yogourt, kefir, quark, skyr, labneh, paneer, ricotta, mozzarella, parmesan, parmigiano, cheddar, mascarpone, feta, gouda,
            provolone, gorgonzola, gruyere, brie, camembert, emmental, emmentaler, halloumi, manchego, pecorino, asiago, havarti, cotija, romano, colby, {monterey|pepper} jack, edam,
            stilton, burrata, gelato, dulce de leche, cajeta, creme {fraiche|anglaise|liquide|entiere|legere|epaisse|patissiere}, recaldent, simplesse
            lait, laitier*, laitiere*, lactoserum, beurre, babeurre, fromage*, yaourt, leche, lacteo*, lactea*, mantequilla, *queso*, nata, crema, lactosa
            *milch*, *molke*, *sahne*, *rahm, *kase*, *joghurt*, schmand, topfen, latte, burro, formaggi*, panna, siero, latticini
        """,
        ambiguous = """
            $PLANT_MILK milk chocolate, creme, creamer, whitener, {cheese|milk|butter|cream} {substitute|analogue|alternative|replacer}, {yogurt|yoghurt} {culture|ferment}, joghurtkultur*, lactulose
        """,
        recipes = "custard, white chocolate, butterscotch, toffee, ganache, bechamel, alfredo, pesto, ranch, tzatziki, margarine, brioche, caesar dressing",
        lookAlikes = """
            $PLANT_MILK milk, plant based milk, coconutmilk, almondmilk, soymilk, soyamilk, oatmilk, ricemilk, nutmilk, milk thistle, milkweed, milkfish
            $PLANT_BUTTER butter, plant based butter, butter {bean|lettuce}, butter nut squash, butternut*, butterfly, butterhead, butterfish, butterbean, buttercup
            sunbutter, peanutbutter, cocoabutter, sheabutter, almondbutter
            cream of {tartar|tarter|coconut|wheat|rice}, cream {style|corn|cracker|soda|sherry}, {coconut|cashew|oat|soy|soya|almond|vegan|shaving|plant} cream
            {vegan|cashew|almond|plant|head} cheese, plant based {cheese|cream}, headcheese, {vegan|cashew|almond|plant} cream cheese, vegan sour cream, vegan {yogurt|yoghurt|gelato}
            dairy free {cheese|cream|butter|yogurt|yoghurt|milk}, non dairy {cheese|cream|butter|yogurt|yoghurt|milk}, {bean|soy|soya|soybean|tofu} curd, *galactose*, romano {bean|pepper}
            lait {de|d} {coco|amande|amandes|avoine|soja|riz|noisette|noisettes|cajou|epeautre|chanvre}, beurre {de|d} {cacao|cacahuete|cacahuetes|arachide|arachides|karite|coco|amande|amandes}
            leche de {coco|almendra|almendras|avena|soja|soya|arroz}, mantequilla de {cacao|cacahuete|cacahuetes|cacahuate|mani|almendra|almendras|karite}, nata de coco
            {creme|crema} {de|di} {cacahuete|cacahuetes|cacahuate|coco|cocco|arachidi|nocciole|nocciola|cacao|mani|almendras|tartaro|tartre|mandorle|marrons}
            latte di {cocco|mandorla|mandorle|soia|riso|avena|nocciola|nocciole}, burro di {cacao|arachidi|karite|cocco|mandorle}
            kokosmilch*, mandelmilch*, sojamilch*, hafermilch*, reismilch*, milchsaure*, kakaobutter*, kokosbutter*, erdnussbutter*, mandelbutter*, nussbutter*, cashewbutter*
        """,
        foreignNames = "creme",
    )

    val eggs = Lexicon(
        names = """
            egg, eggwhite*, eggyolk*, eggnog, eggshell*, wholeegg, albumen*, ovalbumin*, ovomucoid*, ovomucin, ovotransferrin, livetin, vitellin, mayo, mayonnaise, mayonaise,
            meringue*, aioli, hollandaise, bearnaise, lysozyme, lysozym, e1105
            oeuf*, huevo*, ovoproducto*, yema, mayonesa, ei, eier*, *eigelb*, *eiklar*, *huhnerei*, *vollei*, *eipulver*, uovo, uova, ovoprodott*, albume, tuorlo, tuorli, maionese
        """,
        ambiguous = "albumin, eiweiss, eiweisspulver",
        recipes = "custard, brioche, {tartar|tartare} sauce, ranch, caesar dressing, surimi, challah",
        lookAlikes = "egg {plant|replacer}, eierfrucht, {vegan|eggless} {egg|mayo|mayonnaise|meringue|aioli}, plant based {egg|mayo|mayonnaise}, egg free {mayo|mayonnaise}",
    )

    val peanuts = Lexicon(
        names = """
            *peanut*, pea nut, *groundnut*, ground nut, monkey nut, arachis, goober, beer nut, mandelona
            arachide*, arachidi, cacahuete*, cacahuate*, cacahouete*, mani, *erdnuss*
        """,
        recipes = "mixed nut, satay",
    )

    val treeNuts = Lexicon(
        names = """
            nut, nutmeat, *almond*, *hazelnut*, *walnut*, *cashew*, *pistach*, pistachio, *pistacchi*, *pecan*, *macadamia*, chestnut, beechnut, pinenut, pignoli, pinon, filbert, *marzipan*,
            praline*, gianduja, gianduia, frangipane, nutella
            noix, noisette*, amande*, cajou, chataigne*, pignon, fruits a coque, almendra*, avellana*, nuez, nueces, anacardo*, pinones, frutos de cascara, frutos secos, mazapan
            nuss*, *nusse*, *haselnuss*, *walnuss*, paranuss*, pekannuss*, *mandel*, *pistazi*, schalenfruchte*, *esskastani*, mandorl*, nocciol*, noce, noci, anacardi, pinoli
            frutta a guscio, marzapane
        """,
        ambiguous = "amaretto",
        recipes = "nougat*, pesto, torrone, turron",
        lookAlikes = """
            {pea|ground|soy|soya|corn|cola|kola|tiger|coco|betel|areca|monkey|grape|dough|shea|palm|beer} nut, butter nut squash, water chestnut, {chestnut|chestnuts} mushroom, mandelona, *mandelic*
            noix {de|d} {coco|muscade|palme}, noix {coco|muscade}, noix de {saint|st} jacques, noix de petoncle, nuez moscada, {nuez|nueces} de {coco|palma}, noce moscata, {noce|noci} di cocco
            *erdnuss*, *erdnusse*, *kokosnuss*, *kokosnusse*, *muskatnuss*, *muskatnusse*
        """,
    )

    val soy = Lexicon(
        names = "soy*, *soybean*, *soja*, soia, tofu, edamame, tempeh, miso, natto, shoyu, tamari, okara, yuba, kinako, doenjang, bean curd",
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
            graham, farina, panko, breadcrumb*, bread crumb, matzo, matzah, matza, freekeh, orzo, udon, beer, crouton
            {enriched|bread|unbleached|bleached|white|plain|pastry|cake} flour, all purpose flour, self {raising|rising} flour, flour tortilla
            ble, froment, seigle, orge, epeautre, chapelure, semoule, trigo, cebada, centeno, espelta, malta, semola, pan rallado
            *weizen*, *roggen*, *gerste*, *dinkel*, *malz*, grunkern*, paniermehl, frumento, grano {duro|tenero}, segale, malto
        """,
        ambiguous = "oat*, avena, avoine, *hafer*, wheatgrass, wheat grass, {brewers|brewer} yeast, soba, *griess*",
        recipes = """
            flour, {soy|soya} sauce, teriyaki, hoisin, gochujang, pasta, noodle, macaroni, spaghetti, bread, cracker, biscuit, cookie, wafer, pretzel, pita, bagel, pie crust, batter,
            gnocchi, dumpling, wonton, ravioli, lasagna, lasagne, muesli, granola, brioche, sourdough, dough, breaded, breading, crust, croissant, pancake, waffle, cake, muffin, brownie, doughnut, donut, stuffing, roux, {hydrolyzed|hydrolysed} {vegetable|plant} protein, imitation crab, farine, harina, mehl
        """,
        lookAlikes = """
            buckwheat*, {corn|maize|rice} gluten, {rice|corn|maize} malt, malted {rice|corn|millet}, malt {dextrin|dextrine}, malto {dextrin|destrine|dextrine}, {root|ginger|birch} beer, beer nut
            !$PLAIN_FLOUR_WORDS flour, flour {treatment|improver|agent}, gluten free {flour|pasta|noodle|bread|cracker|biscuit|cookie|breadcrumb|sourdough|dough|crust|cake|breading}, gluten free bread crumb
            gluten free {white|plain|bread|pastry|cake} flour, gluten free all purpose flour, gluten free self {raising|rising} flour, {tamari|free} soy sauce
            {rice|corn|chickpea|lentil|glass|bean|konjac|shirataki|quinoa|potato|kelp} {pasta|noodle|spaghetti|macaroni|cracker}, {corn|rice|maize} semolina, pasta sauce, breadfruit
            {farine|harina|farina|pasta} {de|d|di}, ble noir, trigo sarraceno, grano saraceno, semola di mais, *buchweizen*
        """,
        foreignNames = "grano",
    )

    val fish = Lexicon(
        names = """
            *fish*, anchovy, anchovie, salmon, tuna, cod, haddock, pollock, pollack, sardine, mackerel, herring, tilapia, trout, halibut, bass, hake, plaice, eel, caviar, roe, surimi, bonito,
            katsuobushi, snapper, flounder, grouper, mahi, barramundi, basa, pangasius, carp, perch, sprat, smelt, sturgeon, kipper, lox, bottarga, nam pla, nuoc mam, isinglass, {dover|lemon} sole
            poisson*, saumon, thon, cabillaud, morue, anchois, maquereau, hareng, merlu, pescado*, atun, bacalao, anchoa*, boqueron*, merluza, sardina*, caballa
            *fisch*, *lachs*, sardelle*, hering*, kabeljau*, forelle*, pesce, salmone, tonno, merluzzo, acciug*, alici, sgombro, baccala
        """,
        ambiguous = "seafood, dashi, {imitation|mock} crab",
        recipes = "worcestershire, worcester sauce, caesar dressing",
        lookAlikes = """
            shellfish*, shelfish*, crayfish*, crawfish*, cuttlefish*, jellyfish*, starfish*, goldfish, *tintenfisch*, {vegan|vegetarian} {fish|tuna|salmon|worcestershire}, plant based {fish|tuna|salmon}
        """,
    )

    val crustaceans = Lexicon(
        names = """
            crustacean*, shrimp*, prawn*, crab, crabmeat, crabstick, lobster, crayfish, crawfish, langoustine, krill, scampi, shellfish*, shelfish*, barnacle, crustace*, crevette*, crabe, homard, ecrevisse*
            gamba, camaron*, cangrejo*, langostino*, langosta, marisco*, bogavante, *krebs*, *garnele*, krabbe*, krustentier*, gamber*, granchi*, aragosta, crostace*
        """,
        ambiguous = "seafood, surimi, glucosamine, chitosan, {imitation|mock} crab",
        lookAlikes = "crab apple, crabapple, {vegan|vegetarian} {shrimp|prawn|crab}, plant based {shrimp|prawn|crab}",
    )

    val molluscs = Lexicon(
        names = """
            mollus*, mollusc, mollusk, oyster, mussel, clam, scallop, squid, calamar*, octopus, cuttlefish, snail, escargot, abalone, whelk, cockle, periwinkle, conch
            moules, huitre*, poulpe, seiche, coquille saint jacques, noix de {saint|st} jacques, petoncle*, bulot*, mejillon*, almeja*, ostra, pulpo, sepia, berberecho*, vieira*, molusco*
            *muschel*, auster*, *tintenfisch*, weichtier*, cozze, vongol*, ostric*, polpo, seppia, lumach*
        """,
        ambiguous = "seafood, shellfish, shelfish",
        lookAlikes = "oyster {mushroom|cracker|plant}, austernpilz*, austernseitling*, {vegetarian|vegan} oyster",
    )

    val sesame = Lexicon(
        names = "*sesam*, sesame, tahini, tahina, tahin, tahine, halva, halvah, halwa, benne, gingelly, gomasio, simsim, ajonjoli",
        recipes = "hummus, houmous, hommus, baba {ganoush|ghanoush}, zaatar, everything bagel",
    )

    val mustard = Lexicon(names = "*mustard*, moutarde, mostaza, *senf*, senape, mostarda")

    val celery = Lexicon(names = "*celery*, celeriac, celeri, apio, *sellerie*, sedano")

    val lupin = Lexicon(names = "lupin*, lupine, altramu*")

    val sulphites = Lexicon(
        names = """
            *sulfit*, sulfite, metabisulfite, *sulphit*, sulphite, metabisulphite, *solfit*, {sulphur|sulfur} dioxide, so2, {e220|e221|e222|e223|e224|e225|e226|e227|e228}
            anhydride sulfureux, dioxyde de soufre, dioxido de azufre, anhidrido sulfuroso, schwefeldioxid, anidride solforosa
        """,
    )

    /** Meat and everything else taken from a dead animal, apart from fish and seafood. */
    val meat = Lexicon(
        names = """
            meat, beef, pork, ham, bacon, chicken, turkey, duck, goose, lamb, mutton, veal, venison, bison, rabbit, poultry, bovine, porcine, sausage, pepperoni, salami, prosciutto, chorizo,
            pancetta, mortadella, frankfurter, hot dog, jerky, liver, tripe, lard*, tallow, suet, gelatin, gelatine, e441, collagen, bone {broth|stock|marrow|phosphate},
            animal {fat|shortening|gelatin|protein|enzyme}, {animal|calf|veal|kid|lamb} rennet, blood plasma, carmine, carminic acid, cochineal, crimson lake, natural red 4, e120, isinglass
            viande*, porc, poulet, boeuf, jambon, dinde, veau, agneau, canard, saindoux, carne, pollo, cerdo, jamon, ternera, pavo, gelatina, tocino
            *fleisch*, *schwein*, *rinder*, hahnchen*, huhn, pute, *speck*, *schinken*, *gelatine*, schmalz*, maiale, suino, manzo, bovino, tacchino, strutto, carmin, karmin
        """,
        ambiguous = "e920, l cysteine, parmigiano reggiano, grana padano, pecorino romano, {imitation|mock} {meat|chicken|beef|bacon|ham}",
        sourceUnstated = "rennet, pepsin",
        statedSources = setOf("microbial", "vegetable", "vegetarian", "plant", "fungal", "vegan"),
        lookAlikes = """
            beef tomato, duck sauce, hot dog {bun|roll}, {coconut|nut|walnut|pecan|almond|vegan|vegetarian|veggie|meatless} meat, plant based meat, meat {substitute|alternative|free|analogue|replacer}
            {vegan|vegetarian|veggie|meatless} {beef|chicken|sausage|bacon|ham|turkey|duck|pepperoni|chorizo|jerky|salami|gelatin|gelatine|lard|collagen}
            plant based {beef|chicken|sausage|bacon|ham|turkey}, {vegetable|plant|agar} {gelatin|gelatine|suet|tallow|lard}, non animal rennet
            product of turkey, {grown|produced|harvested|packed} in turkey, {imported|sourced} from turkey, *fruchtfleisch*, *kokosfleisch*
        """,
    )

    /** Animal products a vegetarian eats and a vegan does not, apart from milk and eggs. */
    val animalProducts = Lexicon(
        names = """
            honey, beeswax, bees wax, royal jelly, bee pollen, propolis, shellac, e904, e901, e913, lanolin, {confectioner|confectioners} glaze, resinous glaze, miel, *honig*, miele,
            bienenwachs*, schellack*
        """,
        ambiguous = "vitamin d3, cholecalciferol",
        lookAlikes = "vegan {honey|shellac}, vegan vitamin d3, vitamin d3 from lichen, honey {dew|mushroom}",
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
        Diet.VEGETARIAN -> listOf(meat, fish, crustaceans, molluscs, notVegetarian)
        Diet.VEGAN -> listOf(meat, milk, eggs, fish, crustaceans, molluscs, animalProducts, notVegetarian, notVegan)
    }

    val allergens: List<Lexicon> = Allergen.entries.map(::of)
    val all: List<Lexicon> = allergens + listOf(meat, animalProducts)
}
