package app.aisle.core.quality

/**
 * One additive. [key] is its E-number without the E ("322", "160b"), or a word for the few that have none.
 * [words] are the names labels print, in the spelling [LabelText] turns every label into: "color", "sulfite". What is shown is British.
 * [colorWords] are foods that are only an additive when the label says they are there for color.
 */
internal class AdditiveRow(
    val key: String,
    val plainName: String,
    purpose: String,
    isArtificial: Boolean,
    val words: List<String>,
    val colorWords: List<String> = emptyList(),
    /** What home and restaurant recipes never use, whatever processing group the data gives. */
    val factoryOnly: Boolean = false,
) {
    val additive = Additive(eNumber()?.let { "$plainName ($it)" } ?: plainName, purpose, isArtificial)

    /** NOVA's own definition of a highly processed food: additives that are there for taste, color or texture. Weaker than [factoryOnly]. */
    val marksHighlyProcessed: Boolean get() = factoryOnly || key in COSMETIC

    /** 450 for "450i", 0 for a row without a number. */
    val number: Int get() = key.takeWhile { it.isDigit() }.toIntOrNull() ?: 0

    /** As a pack prints it: "E450" for "450i". */
    private fun eNumber(): String? = E_NUMBER.find(key)?.takeIf { key !in FOODS_WITH_A_NUMBER && !OWN_NUMBER.containsMatchIn(plainName) }?.let { "E${it.value}" }

    private companion object {
        val E_NUMBER = Regex("""^\d{3,4}[a-h]?""")
        val OWN_NUMBER = Regex("""^E\d""")

        /** In the additive data, but sold and labelled as plain foods. */
        val FOODS_WITH_A_NUMBER = setOf("181", "375", "428", "1400", "1510")

        /** Left out: pectin, gelatine, agar, cream of tartar and baking soda, which people cook with, and anything that only preserves. */
        val COSMETIC = setOf(
            NATURAL_FLAVOR, PLAIN_FLAVOR, "322", "401", "402", "403", "404", "405", "407", "409", "410", "412", "413", "414", "415", "416", "417", "418", "422",
            "461", "462", "463", "464", "620", "621", "622", "623", "624", "625", "900", "903", "904", "957", "960", "967", "968", "monk-fruit", "allulose",
        )
    }
}

internal const val ARTIFICIAL_FLAVOR = "artificial-flavor"
internal const val NATURAL_FLAVOR = "natural-flavor"
internal const val PLAIN_FLAVOR = "flavor"
internal const val ARTIFICIAL_COLOR = "artificial-color"
internal const val ARTIFICIAL_SWEETENER = "artificial-sweetener"
internal const val MODIFIED_STARCH = "14xx"
internal const val SULFITES = "sulfites"
internal const val VANILLIN = "vanillin"
internal const val FATTY_ACIDS = "570"
internal const val CARAMEL_COLOR = "150"
internal const val PLAIN_CARAMEL = "150a"

private fun artificial(key: String, name: String, purpose: String, vararg words: String, factoryOnly: Boolean = false) =
    AdditiveRow(key, name, purpose, true, words.toList(), factoryOnly = factoryOnly)

private fun other(key: String, name: String, purpose: String, vararg words: String, factoryOnly: Boolean = false) =
    AdditiveRow(key, name, purpose, false, words.toList(), factoryOnly = factoryOnly)

private fun syntheticColor(key: String, name: String, vararg words: String) =
    artificial(key, name, "artificial colour", *words, factoryOnly = true)

private fun caramelColor(key: String, words: List<String> = emptyList(), whenColor: List<String> = emptyList()) =
    AdditiveRow(key, "caramel colour", "brown colour", false, words, whenColor, factoryOnly = true)

private fun naturalColor(key: String, name: String, purpose: String, words: List<String> = emptyList(), whenColor: List<String> = emptyList()) =
    AdditiveRow(key, name, purpose, false, words, whenColor)

private val COLORS = listOf(
    syntheticColor("102", "tartrazine", "tartrazine"),
    syntheticColor("104", "Quinoline Yellow", "quinoline yellow"),
    syntheticColor("107", "Yellow 2G"),
    syntheticColor("110", "Sunset Yellow", "sunset yellow", "sunset yellow fcf"),
    syntheticColor("111", "Orange GGN"),
    syntheticColor("121", "Citrus Red 2", "citrus red 2", "citrus red no 2"),
    syntheticColor("122", "carmoisine", "carmoisine", "azorubine"),
    syntheticColor("123", "amaranth"),
    syntheticColor("124", "Ponceau 4R", "ponceau 4r"),
    syntheticColor("125", "Ponceau SX", "ponceau sx"),
    syntheticColor("127", "erythrosine", "erythrosine"),
    syntheticColor("128", "Red 2G", "red 2g"),
    syntheticColor("129", "Allura Red", "allura red", "allura red ac"),
    syntheticColor("131", "Patent Blue V", "patent blue v", "patent blue"),
    syntheticColor("132", "Indigo Carmine", "indigotine", "indigo carmine", "indigotin"),
    syntheticColor("133", "Brilliant Blue", "brilliant blue", "brilliant blue fcf"),
    syntheticColor("142", "Green S"),
    syntheticColor("143", "Fast Green", "fast green", "fast green fcf"),
    syntheticColor("151", "Brilliant Black", "brilliant black"),
    syntheticColor("154", "Brown FK", "brown fk"),
    syntheticColor("155", "Brown HT", "brown ht"),
    syntheticColor("180", "Litholrubine", "lithol rubine"),
    artificial("171", "titanium dioxide", "artificial white colour", "titanium dioxide", factoryOnly = true),
    artificial("172", "iron oxide", "artificial colour", "iron oxide", factoryOnly = true),
    syntheticColor(ARTIFICIAL_COLOR, "artificial colour"),
    naturalColor("100", "curcumin", "yellow colour from turmeric", listOf("curcumin", "turmeric color", "turmeric extract", "turmeric oleoresin", "oleoresin turmeric", "turmeric coloring"), listOf("turmeric")),
    naturalColor("101", "vitamin B2", "vitamin, also a yellow colour", emptyList(), listOf("riboflavin", "vitamin b2")),
    naturalColor("120", "carmine", "red colour made from insects", listOf("carmine", "cochineal", "cochineal extract", "carminic acid", "carmine color", "cochineal color")),
    naturalColor("140", "chlorophyll", "green colour from plants", listOf("chlorophyll")),
    naturalColor("141", "chlorophyllin", "green colour made from plants", listOf("chlorophyllin", "copper chlorophyllin", "sodium copper chlorophyllin", "copper chlorophyll")),
    caramelColor(CARAMEL_COLOR, listOf("caramel color", "caramel coloring", "caramelized sugar color"), listOf("caramel")),
    caramelColor(PLAIN_CARAMEL, listOf("plain caramel", "caustic caramel")),
    caramelColor("150b", listOf("caustic sulfite caramel")),
    caramelColor("150c", listOf("ammonia caramel")),
    caramelColor("150d", listOf("sulfite ammonia caramel", "ammonia sulfite caramel")),
    naturalColor("153", "vegetable carbon", "black colour", listOf("vegetable carbon", "carbon black")),
    naturalColor("160", "carotenoids", "yellow to red colour", listOf("carotenoid", "mixed carotenoids")),
    naturalColor("160a", "beta-carotene", "orange colour, turns into vitamin A", listOf("beta carotene", "carotene", "carotenal color")),
    naturalColor("160b", "annatto", "orange colour from seeds", listOf("annatto", "annatto extract", "annatto color", "annatto seed", "anatto", "bixin", "norbixin")),
    naturalColor("160c", "paprika extract", "red colour from peppers", listOf("paprika extract", "paprika oleoresin", "oleoresin paprika", "oleoresin of paprika", "extractives of paprika", "extractive of paprika", "paprika color", "paprika coloring", "capsanthin"), listOf("paprika")),
    naturalColor("160d", "lycopene", "red colour from tomatoes", listOf("lycopene", "tomato lycopene extract")),
    naturalColor("160e", "apocarotenal", "orange colour", listOf("apocarotenal", "beta apo 8 carotenal", "apo carotenal", "beta apo carotenal")),
    naturalColor("160f", "carotenoic ester", "orange colour"),
    naturalColor("161b", "lutein", "yellow colour from flowers", listOf("lutein")),
    naturalColor("161g", "canthaxanthin", "pink colour", listOf("canthaxanthin")),
    naturalColor("161h", "zeaxanthin", "yellow colour from plants", listOf("zeaxanthin")),
    naturalColor("161j", "astaxanthin", "pink colour from algae", listOf("astaxanthin")),
    naturalColor("162", "beetroot red", "red colour from beetroot", listOf("beet color", "beet red", "beetroot red", "betanin", "beet juice color", "beet powder color"), listOf("beet", "beet juice", "beet juice concentrate", "beet powder", "beet extract", "beetroot", "beetroot juice", "beetroot extract", "red beet", "red beet juice", "concentrated beet juice", "dehydrated beet")),
    naturalColor("163", "anthocyanins", "red to blue colour from fruit", listOf("anthocyanin", "grape skin extract", "grape color extract", "enocianina")),
    naturalColor("164", "saffron", "yellow colour from flowers", emptyList(), listOf("saffron")),
    naturalColor("173", "aluminium", "silver colour"),
    naturalColor("174", "silver", "silver colour", emptyList(), listOf("silver")),
    naturalColor("175", "gold", "gold colour", emptyList(), listOf("gold")),
    naturalColor("181", "tannins", "adds colour and bite", listOf("tannin", "tannic acid")),
    naturalColor("juice-color", "fruit and vegetable juice", "added colour", listOf("fruit juice color", "vegetable juice color", "vegetable color", "fruit and vegetable juice color"), listOf("vegetable juice", "fruit juice", "fruit and vegetable juice", "vegetable and fruit juice", "vegetable juices", "fruit juices", "fruit and vegetable juices", "purple carrot juice", "black carrot juice", "red cabbage juice", "purple sweet potato", "red radish")),
    naturalColor("spirulina-color", "spirulina", "blue colour from algae", listOf("spirulina extract"), listOf("spirulina")),
)

private const val STOPS_SPOILING = "keeps it from spoiling"
private const val STOPS_MOLD = "stops mould"
private const val KEEPS_FAT_FRESH = "keeps fat from going stale"
private const val CURES_MEAT = "cures meat and keeps it pink"
private const val KEEPS_COLOR = "keeps colour and stops spoiling"

private val PRESERVATIVES = listOf(
    artificial("200", "sorbic acid", STOPS_MOLD, "sorbic acid"),
    artificial("201", "sodium sorbate", STOPS_MOLD, "sodium sorbate"),
    artificial("202", "potassium sorbate", STOPS_MOLD, "potassium sorbate"),
    artificial("203", "calcium sorbate", STOPS_MOLD, "calcium sorbate"),
    artificial("210", "benzoic acid", STOPS_SPOILING, "benzoic acid"),
    artificial("211", "sodium benzoate", STOPS_SPOILING, "sodium benzoate", "benzoate of soda"),
    artificial("212", "potassium benzoate", STOPS_SPOILING, "potassium benzoate"),
    artificial("213", "calcium benzoate", STOPS_SPOILING, "calcium benzoate"),
    artificial("214", "ethylparaben", STOPS_SPOILING, "ethylparaben", "ethyl paraben"),
    artificial("216", "propylparaben", STOPS_SPOILING, "propylparaben", "propyl paraben"),
    artificial("218", "methylparaben", STOPS_SPOILING, "methylparaben", "methyl paraben", "methyl and propyl parabens"),
    artificial("220", "sulphur dioxide", KEEPS_COLOR, "sulfur dioxide"),
    artificial("221", "sodium sulphite", KEEPS_COLOR, "sodium sulfite"),
    artificial("222", "sodium bisulphite", KEEPS_COLOR, "sodium bisulfite", "sodium bisulphite", "sodium acid sulfite"),
    artificial("223", "sodium metabisulphite", KEEPS_COLOR, "sodium metabisulfite", "sodium meta bisulfite"),
    artificial("224", "potassium metabisulphite", KEEPS_COLOR, "potassium metabisulfite"),
    artificial("225", "potassium sulphite", KEEPS_COLOR, "potassium sulfite"),
    artificial("226", "calcium sulphite", KEEPS_COLOR, "calcium sulfite"),
    artificial("227", "calcium bisulphite", KEEPS_COLOR, "calcium bisulfite"),
    artificial("228", "potassium bisulphite", KEEPS_COLOR, "potassium bisulfite"),
    artificial(SULFITES, "sulphites", KEEPS_COLOR, "sulfites", "sulfite", "sulfiting agents"),
    artificial("230", "biphenyl", "stops mould on peel"),
    artificial("231", "orthophenyl phenol", "stops mould on peel", "orthophenyl phenol", "o phenylphenol"),
    artificial("233", "thiabendazole", "stops mould on peel", "thiabendazole"),
    other("234", "nisin", "natural preservative, stops bacteria", "nisin", "nisin preparation"),
    other("235", "natamycin", "stops mould on cheese", "natamycin", "natamycin a natural mold inhibitor", "pimaricin"),
    other("246", "glycolipids", "natural preservative from mushrooms", "glycolipids", "mushroom glycolipids"),
    other("organic-acids", "organic acids", STOPS_SPOILING),
    artificial("239", "hexamine", STOPS_SPOILING, "hexamine", "hexamethylene tetramine"),
    artificial("242", "dimethyl dicarbonate", "stops yeast in drinks", "dimethyl dicarbonate", "velcorin"),
    artificial("243", "lauric arginate", "stops bacteria", "lauric arginate", "ethyl lauroyl arginate"),
    artificial("249", "potassium nitrite", CURES_MEAT, "potassium nitrite"),
    artificial("250", "sodium nitrite", CURES_MEAT, "sodium nitrite"),
    artificial("251", "sodium nitrate", CURES_MEAT, "sodium nitrate"),
    artificial("252", "potassium nitrate", CURES_MEAT, "potassium nitrate", "saltpeter"),
    artificial("265", "dehydroacetic acid", STOPS_MOLD, "dehydroacetic acid"),
    artificial("266", "sodium dehydroacetate", STOPS_MOLD, "sodium dehydroacetate"),
    artificial("280", "propionic acid", STOPS_MOLD, "propionic acid"),
    artificial("281", "sodium propionate", STOPS_MOLD, "sodium propionate"),
    artificial("282", "calcium propionate", STOPS_MOLD, "calcium propionate"),
    artificial("283", "potassium propionate", STOPS_MOLD, "potassium propionate"),
    artificial("284", "boric acid", STOPS_SPOILING, "boric acid"),
    artificial("285", "borax", STOPS_SPOILING, "borax", "sodium tetraborate"),
    artificial("310", "propyl gallate", KEEPS_FAT_FRESH, "propyl gallate"),
    artificial("311", "octyl gallate", KEEPS_FAT_FRESH, "octyl gallate"),
    artificial("312", "dodecyl gallate", KEEPS_FAT_FRESH, "dodecyl gallate", "lauryl gallate"),
    artificial("319", "TBHQ", KEEPS_FAT_FRESH, "tbhq", "tertiary butylhydroquinone", "tert butylhydroquinone", "tertiary butyl hydroquinone", "t butylhydroquinone"),
    artificial("320", "BHA", KEEPS_FAT_FRESH, "bha", "butylated hydroxyanisole", "butylated hydroxy anisole"),
    artificial("321", "BHT", KEEPS_FAT_FRESH, "bht", "butylated hydroxytoluene", "butylated hydroxy toluene"),
    artificial("324", "ethoxyquin", KEEPS_FAT_FRESH, "ethoxyquin"),
    artificial("385", "EDTA", "keeps colour and flavour from fading", "edta", "calcium disodium edta", "calcium disodium ethylenediaminetetraacetate", "calcium edta"),
    artificial("386", "disodium EDTA", "keeps colour and flavour from fading", "disodium edta"),
    artificial("388", "thiodipropionic acid", KEEPS_FAT_FRESH, "thiodipropionic acid"),
    artificial("389", "dilauryl thiodipropionate", KEEPS_FAT_FRESH, "dilauryl thiodipropionate"),
    artificial("artificial-preservative", "artificial preservative", STOPS_SPOILING, "artificial preservatives", "artificial preservative"),
)

private const val ARTIFICIAL_SWEET = "artificial sweetener"
private const val SUGAR_ALCOHOL = "low-calorie sweetener"

private val SWEETENERS = listOf(
    artificial("950", "acesulphame K", ARTIFICIAL_SWEET, "acesulfame k", "acesulfame potassium", "acesulfame", "ace k", "acesulphame potassium", factoryOnly = true),
    artificial("951", "aspartame", ARTIFICIAL_SWEET, "aspartame", factoryOnly = true),
    artificial("952", "cyclamate", ARTIFICIAL_SWEET, "cyclamate", "sodium cyclamate", "cyclamic acid", factoryOnly = true),
    artificial("954", "saccharin", ARTIFICIAL_SWEET, "saccharin", "sodium saccharin", "calcium saccharin", factoryOnly = true),
    artificial("955", "sucralose", ARTIFICIAL_SWEET, "sucralose", factoryOnly = true),
    artificial("959", "neohesperidin", ARTIFICIAL_SWEET, "neohesperidin", "neohesperidin dihydrochalcone", "neohesperidin dc", factoryOnly = true),
    artificial("961", "neotame", ARTIFICIAL_SWEET, "neotame", factoryOnly = true),
    artificial("962", "aspartame-acesulphame salt", ARTIFICIAL_SWEET, "aspartame acesulfame salt", "salt of aspartame acesulfame", factoryOnly = true),
    artificial("969", "advantame", ARTIFICIAL_SWEET, "advantame", factoryOnly = true),
    artificial(ARTIFICIAL_SWEETENER, "artificial sweetener", "sweetens without sugar", "artificial sweetener", factoryOnly = true),
    other("420", "sorbitol", SUGAR_ALCOHOL, "sorbitol", "sorbitol syrup", "sorbitol solution", factoryOnly = true),
    other("421", "mannitol", SUGAR_ALCOHOL, "mannitol", factoryOnly = true),
    other("953", "isomalt", SUGAR_ALCOHOL, "isomalt", factoryOnly = true),
    other("957", "thaumatin", "sweetener from a fruit", "thaumatin"),
    other("958", "liquorice extract", "sweetener from a root", "glycyrrhizin", "ammoniated glycyrrhizin", "monoammonium glycyrrhizinate"),
    other("960", "stevia", "sweetener from a plant", "stevia", "stevia extract", "stevia leaf extract", "stevia leaf", "stevia rebaudiana", "steviol glycosides", "rebiana", "rebaudioside a", "rebaudioside m", "reb a", "reb m", "enzyme modified stevia"),
    other("963", "tagatose", SUGAR_ALCOHOL, "tagatose"),
    other("964", "polyglycitol", SUGAR_ALCOHOL, "polyglycitol", "polyglycitol syrup", "hydrogenated starch hydrolysate", "hydrogenated glucose syrup", factoryOnly = true),
    other("965", "maltitol", SUGAR_ALCOHOL, "maltitol", "maltitol syrup", factoryOnly = true),
    other("966", "lactitol", SUGAR_ALCOHOL, "lactitol", factoryOnly = true),
    other("967", "xylitol", SUGAR_ALCOHOL, "xylitol"),
    other("968", "erythritol", SUGAR_ALCOHOL, "erythritol"),
    other("monk-fruit", "monk fruit", "sweetener from a fruit", "monk fruit", "monk fruit extract", "monkfruit", "luo han guo", "luo han fruit", "lo han guo"),
    other("allulose", "allulose", SUGAR_ALCOHOL, "allulose", "psicose"),
)

private const val SAVORY = "boosts savoury taste"

private val FLAVORS = listOf(
    artificial(ARTIFICIAL_FLAVOR, "artificial flavour", "added flavour", factoryOnly = true),
    artificial(VANILLIN, "vanillin", "artificial vanilla flavour", "vanillin", factoryOnly = true),
    artificial("ethyl-vanillin", "ethyl vanillin", "artificial vanilla flavour", "ethyl vanillin", factoryOnly = true),
    other(NATURAL_FLAVOR, "natural flavour", "added flavour"),
    other(PLAIN_FLAVOR, "flavouring", "added flavour"),
    other("620", "glutamic acid", SAVORY, "glutamic acid"),
    other("621", "monosodium glutamate", SAVORY, "monosodium glutamate", "msg", "monosodium l glutamate", "mono sodium glutamate", "sodium glutamate"),
    other("622", "monopotassium glutamate", SAVORY, "monopotassium glutamate"),
    other("623", "calcium glutamate", SAVORY, "calcium glutamate", "calcium diglutamate"),
    other("624", "monoammonium glutamate", SAVORY, "monoammonium glutamate"),
    other("625", "magnesium glutamate", SAVORY, "magnesium glutamate"),
    other("626", "guanylic acid", SAVORY, "guanylic acid"),
    other("627", "disodium guanylate", SAVORY, "disodium guanylate", "guanylate", "sodium guanylate", factoryOnly = true),
    other("628", "dipotassium guanylate", SAVORY, "dipotassium guanylate"),
    other("630", "inosinic acid", SAVORY, "inosinic acid"),
    other("631", "disodium inosinate", SAVORY, "disodium inosinate", "inosinate", "sodium inosinate", factoryOnly = true),
    other("632", "dipotassium inosinate", SAVORY, "dipotassium inosinate"),
    other("635", "disodium ribonucleotides", SAVORY, "disodium ribonucleotides", "disodium 5 ribonucleotides", "ribonucleotides", factoryOnly = true),
    other("636", "maltol", "adds a sweet, toasty taste", "maltol"),
    other("637", "ethyl maltol", "adds a sweet, toasty taste", "ethyl maltol"),
    other("640", "glycine", "adds a slightly sweet taste", "glycine", "aminoacetic acid"),
    other("641", "leucine", "adds flavour", "l leucine"),
)

private const val SHARPENS = "sharpens taste"
private const val CONTROLS_ACID = "controls acidity"
private const val KEEPS_FRESH = "keeps it fresh"
private const val KEEPS_TEXTURE = "keeps texture smooth or controls acidity"
private const val KEEPS_MOIST = "keeps it moist"
private const val RISES = "helps it rise or controls acidity"

private val ACIDS_AND_SALTS = listOf(
    other("170", "calcium carbonate", "mineral, adds calcium", "calcium carbonate", "chalk"),
    other("260", "acetic acid", SHARPENS, "acetic acid", "glacial acetic acid"),
    other("261", "potassium acetate", CONTROLS_ACID, "potassium acetate", "potassium diacetate"),
    other("262", "sodium acetates", "adds tang and keeps it fresh", "sodium acetate"),
    other("262ii", "sodium diacetate", "adds tang and keeps it fresh", "sodium diacetate"),
    other("267", "buffered vinegar", "keeps it fresh", "buffered vinegar", "buffered spirit vinegar"),
    other("263", "calcium acetate", CONTROLS_ACID, "calcium acetate"),
    other("270", "lactic acid", SHARPENS, "lactic acid"),
    other("290", "carbon dioxide", "adds fizz or keeps it fresh", "carbon dioxide"),
    other("296", "malic acid", SHARPENS, "malic acid", "dl malic acid"),
    other("297", "fumaric acid", SHARPENS, "fumaric acid"),
    other("300", "vitamin C", "vitamin, slows browning", "ascorbic acid", "vitamin c", "vitamin c ascorbic acid", "ascorbic acid vitamin c", "l ascorbic acid"),
    other("301", "vitamin C", "vitamin, slows browning", "sodium ascorbate", "vitamin c sodium ascorbate", "sodium ascorbate vitamin c"),
    other("302", "vitamin C", "vitamin, slows browning", "calcium ascorbate", "vitamin c calcium ascorbate", "calcium ascorbate vitamin c"),
    other("304", "ascorbyl palmitate", "form of vitamin C, keeps fat fresh", "ascorbyl palmitate"),
    other("306", "vitamin E", "vitamin, keeps fat fresh", "tocopherols", "mixed tocopherols", "tocopherol", "vitamin e", "natural mixed tocopherols", "mixed tocopherols vitamin e", "vitamin e mixed tocopherols", "tocopherols vitamin e", "tocopherol rich extract", "tocopherol rich extracts"),
    other("307", "vitamin E", "vitamin, keeps fat fresh", "alpha tocopherol", "alpha tocopherol acetate", "alpha tocopheryl acetate", "tocopheryl acetate", "dl alpha tocopherol", "dl alpha tocopheryl acetate", "d alpha tocopherol", "vitamin e acetate", "vitamin e alpha tocopherol acetate", "vitamin e dl alpha tocopheryl acetate"),
    other("308", "vitamin E", "vitamin, keeps fat fresh", "gamma tocopherol"),
    other("309", "vitamin E", "vitamin, keeps fat fresh", "delta tocopherol"),
    other("315", "erythorbic acid", "keeps colour fresh", "erythorbic acid", "isoascorbic acid"),
    other("316", "sodium erythorbate", "keeps meat colour fresh", "sodium erythorbate", "sodium isoascorbate"),
    other("325", "sodium lactate", KEEPS_MOIST, "sodium lactate", "sodium and potassium lactate"),
    other("326", "potassium lactate", KEEPS_FRESH, "potassium lactate"),
    other("327", "calcium lactate", "keeps it firm", "calcium lactate"),
    other("328", "ammonium lactate", CONTROLS_ACID, "ammonium lactate"),
    other("329", "magnesium lactate", CONTROLS_ACID, "magnesium lactate"),
    other("330", "citric acid", SHARPENS, "citric acid"),
    other("331", "sodium citrate", CONTROLS_ACID, "sodium citrate", "trisodium citrate", "disodium citrate", "monosodium citrate"),
    other("332", "potassium citrate", CONTROLS_ACID, "potassium citrate", "tripotassium citrate"),
    other("333", "calcium citrate", "mineral, controls acidity", "calcium citrate", "tricalcium citrate"),
    other("334", "tartaric acid", SHARPENS, "tartaric acid", "l tartaric acid"),
    other("335", "sodium tartrate", CONTROLS_ACID, "sodium tartrate"),
    other("336", "cream of tartar", "controls acidity and helps it rise", "cream of tartar", "potassium bitartrate", "potassium acid tartrate", "potassium tartrate"),
    other("337", "sodium potassium tartrate", CONTROLS_ACID, "sodium potassium tartrate", "rochelle salt"),
    other("338", "phosphoric acid", SHARPENS, "phosphoric acid"),
    other("339", "sodium phosphates", KEEPS_TEXTURE, "sodium phosphate", "disodium phosphate", "monosodium phosphate", "trisodium phosphate", "sodium phosphates", "sodium phosphate dibasic", "sodium phosphate monobasic"),
    other("340", "potassium phosphates", KEEPS_TEXTURE, "potassium phosphate", "dipotassium phosphate", "monopotassium phosphate", "tripotassium phosphate"),
    other("341", "calcium phosphates", "helps it rise or keeps powder loose", "calcium phosphate", "monocalcium phosphate", "dicalcium phosphate", "tricalcium phosphate", "calcium acid phosphate", "mono calcium phosphate", "tri calcium phosphate", "calcium phosphate tribasic"),
    other("342", "ammonium phosphate", "feeds yeast", "ammonium phosphate", "monoammonium phosphate", "diammonium phosphate"),
    other("343", "magnesium phosphate", "mineral, keeps powder loose", "magnesium phosphate", "dimagnesium phosphate", "trimagnesium phosphate"),
    other("350", "sodium malate", CONTROLS_ACID, "sodium malate", "disodium malate"),
    other("351", "potassium malate", CONTROLS_ACID, "potassium malate"),
    other("352", "calcium malate", CONTROLS_ACID, "calcium malate"),
    other("353", "metatartaric acid", CONTROLS_ACID, "metatartaric acid"),
    other("354", "calcium tartrate", CONTROLS_ACID, "calcium tartrate"),
    other("355", "adipic acid", SHARPENS, "adipic acid"),
    other("363", "succinic acid", SHARPENS, "succinic acid"),
    other("364", "sodium succinate", SAVORY, "disodium succinate", "sodium succinate"),
    other("365", "sodium fumarate", CONTROLS_ACID, "sodium fumarate"),
    other("367", "calcium fumarate", CONTROLS_ACID, "calcium fumarate"),
    other("375", "niacin", "vitamin B3"),
    other("380", "ammonium citrate", CONTROLS_ACID, "ammonium citrate", "triammonium citrate"),
    other("381", "ferric ammonium citrate", "mineral, adds iron", "ferric ammonium citrate"),
    other("391", "phytic acid", KEEPS_FRESH, "phytic acid"),
    other("392", "rosemary extract", "plant extract, keeps fat fresh", "rosemary extract", "extract of rosemary", "extracts of rosemary", "extractives of rosemary", "rosemary extractives"),
    other("450", "diphosphates", "helps it rise or keeps it moist", "diphosphate", "sodium pyrophosphate", "tetrasodium pyrophosphate", "tetra sodium pyrophosphate", "pyrophosphate", "tetrapotassium pyrophosphate", "calcium pyrophosphate", "calcium acid pyrophosphate", "sodium diphosphate", "tetrasodium diphosphate", "potassium diphosphate", "tetrapotassium diphosphate", "calcium dihydrogen diphosphate"),
    other("450i", "disodium diphosphate", "helps it rise and keeps colour", "sodium acid pyrophosphate", "disodium pyrophosphate", "disodium dihydrogen pyrophosphate", "disodium diphosphate", "sapp"),
    other("451", "triphosphates", KEEPS_MOIST, "triphosphate", "sodium triphosphate", "pentasodium triphosphate", "potassium triphosphate", "pentapotassium triphosphate", "sodium tripolyphosphate", "tripolyphosphate"),
    other("452", "polyphosphates", KEEPS_MOIST, "polyphosphate", "sodium polyphosphate", "sodium hexametaphosphate", "sodium potassium hexametaphosphate"),
    other("500", "sodium carbonates", RISES, "sodium carbonates"),
    other("500i", "sodium carbonate", CONTROLS_ACID, "sodium carbonate", "soda ash"),
    other("500ii", "bicarbonate of soda", RISES, "baking soda", "sodium bicarbonate", "bicarbonate of soda", "sodium hydrogen carbonate", "bicarbonate soda", "bicarb soda", "sodium acid carbonate"),
    other("501", "potassium carbonate", CONTROLS_ACID, "potassium carbonate", "potassium bicarbonate", "potassium hydrogen carbonate"),
    other("502", "carbonates", CONTROLS_ACID),
    other("503", "ammonium bicarbonate", RISES, "ammonium bicarbonate", "ammonium carbonate", "ammonium hydrogen carbonate"),
    other("504", "magnesium carbonate", "keeps powder loose or controls acidity", "magnesium carbonate"),
    other("507", "hydrochloric acid", CONTROLS_ACID, "hydrochloric acid"),
    other("508", "potassium chloride", "salt substitute", "potassium chloride"),
    other("509", "calcium chloride", "mineral, keeps it firm", "calcium chloride"),
    other("510", "ammonium chloride", "feeds yeast", "ammonium chloride"),
    other("511", "magnesium chloride", "mineral, sets tofu", "magnesium chloride", "nigari"),
    other("513", "sulphuric acid", CONTROLS_ACID, "sulfuric acid"),
    other("514", "sodium sulphate", CONTROLS_ACID, "sodium sulfate", "sodium bisulfate", "sodium acid sulfate"),
    other("515", "potassium sulphate", CONTROLS_ACID, "potassium sulfate"),
    other("516", "calcium sulphate", "mineral, firms dough and tofu", "calcium sulfate", "gypsum"),
    other("517", "ammonium sulphate", "feeds yeast", "ammonium sulfate"),
    other("518", "magnesium sulphate", "mineral, adds taste", "magnesium sulfate", "epsom salt"),
    other("520", "aluminium sulphate", "keeps it firm", "aluminum sulfate"),
    other("521", "sodium alum", RISES, "sodium aluminum sulfate", "sodium alum"),
    other("522", "potassium alum", "keeps it crisp", "potassium alum", "potassium aluminum sulfate", "alum"),
    other("523", "ammonium alum", "keeps it crisp", "ammonium alum", "ammonium aluminum sulfate"),
    other("524", "sodium hydroxide", CONTROLS_ACID, "sodium hydroxide", "lye"),
    other("525", "potassium hydroxide", CONTROLS_ACID, "potassium hydroxide"),
    other("526", "slaked lime", "mineral, keeps it firm", "calcium hydroxide", "slaked lime", "hydrated lime", "trace of lime", "traces of lime"),
    other("527", "ammonium hydroxide", CONTROLS_ACID, "ammonium hydroxide"),
    other("528", "magnesium hydroxide", CONTROLS_ACID, "magnesium hydroxide"),
    other("529", "calcium oxide", CONTROLS_ACID, "calcium oxide", "quicklime"),
    other("530", "magnesium oxide", "mineral, adds magnesium", "magnesium oxide"),
    other("541", "sodium aluminium phosphate", RISES, "sodium aluminum phosphate"),
    other("574", "gluconic acid", CONTROLS_ACID, "gluconic acid"),
    other("575", "glucono delta-lactone", "sets and sharpens taste", "glucono delta lactone", "gluconolactone", "gdl"),
    other("576", "sodium gluconate", CONTROLS_ACID, "sodium gluconate"),
    other("577", "potassium gluconate", "mineral, adds potassium", "potassium gluconate"),
    other("578", "calcium gluconate", "mineral, adds calcium", "calcium gluconate"),
    other("579", "ferrous gluconate", "keeps olives black", "ferrous gluconate", "iron gluconate"),
    other("585", "ferrous lactate", "keeps olives black", "ferrous lactate"),
    other("potassium-iodide", "potassium iodide", "mineral, adds iodine", "potassium iodide"),
    other("amino-acids", "amino acids", "added protein building blocks"),
)

private const val THICKENS = "thickens"
private const val GELS = "makes it gel"
private const val MIXES = "keeps it from separating"

private val TEXTURE = listOf(
    other("322", "lecithin", MIXES, "lecithin", "soy lecithin", "soya lecithin", "sunflower lecithin", "soybean lecithin"),
    other("400", "alginic acid", THICKENS, "alginic acid"),
    other("401", "sodium alginate", THICKENS, "sodium alginate", "alginate"),
    other("402", "potassium alginate", THICKENS, "potassium alginate"),
    other("403", "ammonium alginate", THICKENS, "ammonium alginate"),
    other("404", "calcium alginate", THICKENS, "calcium alginate"),
    other("405", "propylene glycol alginate", THICKENS, "propylene glycol alginate"),
    other("406", "agar", "seaweed, makes it gel", "agar", "agar agar"),
    other("407", "carrageenan", "seaweed extract, thickens", "carrageenan", "carageenan", "carrageenan gum", "irish moss", "irish moss extract"),
    other("409", "arabinogalactan", THICKENS, "arabinogalactan", "larch gum"),
    other("410", "locust bean gum", THICKENS, "locust bean gum", "carob bean gum", "carob gum", "locust bean", "locust gum"),
    other("412", "guar gum", THICKENS, "guar gum", "guar"),
    other("413", "tragacanth gum", THICKENS, "tragacanth", "tragacanth gum", "gum tragacanth"),
    other("414", "gum arabic", THICKENS, "gum arabic", "acacia gum", "gum acacia", "arabic gum", "acacia"),
    other("415", "xanthan gum", THICKENS, "xanthan gum", "xanthan", "xantham gum", "xanthum gum", "zanthan gum"),
    other("416", "karaya gum", THICKENS, "karaya gum", "gum karaya", "karaya"),
    other("417", "tara gum", THICKENS, "tara gum"),
    other("418", "gellan gum", "thickens or gels", "gellan gum", "gellan"),
    other("422", "glycerine", KEEPS_MOIST, "glycerin", "glycerine", "glycerol", "vegetable glycerin"),
    other("425", "konjac", THICKENS, "konjac", "konjac gum", "konjac flour", "glucomannan", "konnyaku"),
    other("427", "cassia gum", THICKENS, "cassia gum"),
    other("428", "gelatine", GELS, "gelatin", "gelatine", "kosher gelatin", "beef gelatin", "pork gelatin"),
    other("440", "pectin", "from fruit, makes it gel", "pectin", "fruit pectin", "citrus pectin", "apple pectin"),
    other("460", "cellulose", "plant fibre, keeps it from clumping", "cellulose", "powdered cellulose", "microcrystalline cellulose", "cellulose powder", "cellulose gel"),
    other("461", "methylcellulose", THICKENS, "methylcellulose", "methyl cellulose"),
    other("462", "ethylcellulose", THICKENS, "ethylcellulose", "ethyl cellulose"),
    other("463", "hydroxypropyl cellulose", THICKENS, "hydroxypropyl cellulose"),
    other("464", "hydroxypropyl methylcellulose", THICKENS, "hydroxypropyl methylcellulose", "hydroxypropylmethylcellulose", "hpmc", "hypromellose"),
    other("466", "cellulose gum", THICKENS, "cellulose gum", "carboxymethylcellulose", "carboxymethyl cellulose", "sodium carboxymethylcellulose", "sodium carboxymethyl cellulose", "carboxy methyl cellulose", "cmc", factoryOnly = true),
    other("468", "croscarmellose sodium", "helps tablets dissolve", "croscarmellose sodium", "croscarmellose"),
    other(MODIFIED_STARCH, "modified starch", THICKENS, factoryOnly = true),
    other("1400", "dextrin", THICKENS, "dextrin", "tapioca dextrin", "corn dextrin", "wheat dextrin"),
    other("1200", "polydextrose", "adds bulk with few calories", "polydextrose", factoryOnly = true),
    other("432", "polysorbate 20", MIXES, "polysorbate 20", factoryOnly = true),
    other("433", "polysorbate 80", MIXES, "polysorbate 80", "polysorbate", factoryOnly = true),
    other("434", "polysorbate 40", MIXES, "polysorbate 40", factoryOnly = true),
    other("435", "polysorbate 60", MIXES, "polysorbate 60", factoryOnly = true),
    other("436", "polysorbate 65", MIXES, "polysorbate 65", factoryOnly = true),
    other("442", "ammonium phosphatides", MIXES, "ammonium phosphatide", factoryOnly = true),
    other("443", "brominated vegetable oil", "keeps flavour mixed into drinks", "brominated vegetable oil", "brominated soybean oil", "bvo", factoryOnly = true),
    other("444", "sucrose acetate isobutyrate", "keeps flavour mixed into drinks", "sucrose acetate isobutyrate", factoryOnly = true),
    other("445", "ester gum", "keeps flavour mixed into drinks", "ester gum", "glycerol ester of wood rosin", "glyceryl abietate", "glycerol ester of rosin", "glyceryl ester of wood rosin", "glycerol esters of wood rosin", "glycerol esters of wood resin", "glycerol ester of wood resin", factoryOnly = true),
    other("470", "fatty acid salts", "keeps powder from clumping", "calcium stearate", "sodium stearate"),
    other("471", "mono- and diglycerides", MIXES, "mono and diglycerides", "diglycerides", "monoglycerides", "mono diglycerides", "mono and di glycerides", "distilled monoglycerides", "monoglycerides and diglycerides", "monoglycerides and or diglycerides", "mono and diglycerides of fatty acids", "glyceryl monostearate", "glycerol monostearate", "ethoxylated mono and diglycerides", "ethoxylated monoglycerides", factoryOnly = true),
    other("472", "fatty acid esters", MIXES, factoryOnly = true),
    other("472a", "acetylated monoglycerides", MIXES, "acetylated monoglycerides", "acetic acid esters of mono and diglycerides", factoryOnly = true),
    other("472b", "lactylated monoglycerides", MIXES, "lactic acid esters of mono and diglycerides", "lactylated monoglycerides", "glycerol lacto esters of fatty acids", "glyceryl lacto esters of fatty acids", factoryOnly = true),
    other("472c", "citric acid esters of fats", MIXES, "citric acid esters of mono and diglycerides", factoryOnly = true),
    other("472e", "DATEM", "makes dough stronger", "datem", "diacetyl tartaric acid esters of mono and diglycerides", "diacetyl tartaric acid ester of mono and diglycerides", "diacetyl tartaric acid esters of monoglycerides", factoryOnly = true),
    other("473", "sucrose esters", MIXES, "sucrose esters of fatty acids", "sucrose fatty acid esters", "sucrose esters", factoryOnly = true),
    other("475", "polyglycerol esters", MIXES, "polyglycerol esters of fatty acids", "polyglycerol esters", factoryOnly = true),
    other("476", "PGPR", "makes chocolate flow", "pgpr", "polyglycerol polyricinoleate", factoryOnly = true),
    other("477", "propylene glycol esters", MIXES, "propylene glycol monoesters", "propylene glycol mono and diesters of fatty acids", "propylene glycol monostearate", "propylene glycol esters of fatty acids", "propylene glycol monoesters of fatty acids", "propylene glycol mono and diesters", factoryOnly = true),
    other("479", "oxidized soybean oil", MIXES, factoryOnly = true),
    other("481", "sodium stearoyl lactylate", "makes dough softer", "sodium stearoyl lactylate", "sodium stearoyl 2 lactylate", "sodium steroyl lactylate", "stearoyl lactylate", factoryOnly = true),
    other("482", "calcium stearoyl lactylate", "makes dough softer", "calcium stearoyl lactylate", "calcium stearoyl 2 lactylate", factoryOnly = true),
    other("487", "sodium lauryl sulphate", "helps it whip", "sodium lauryl sulfate", factoryOnly = true),
    other("491", "sorbitan monostearate", MIXES, "sorbitan monostearate", factoryOnly = true),
    other("492", "sorbitan tristearate", MIXES, "sorbitan tristearate", factoryOnly = true),
    other("494", "sorbitan monooleate", MIXES, "sorbitan monooleate", factoryOnly = true),
    other(FATTY_ACIDS, "fatty acids", "keeps it smooth", "stearic acid"),
    other("999", "quillaia extract", "makes foam", "quillaia extract", "quillaia", "quillaja extract", "quillaja", "yucca extract"),
    other("1505", "triethyl citrate", "helps egg whites whip", "triethyl citrate"),
    other("1518", "triacetin", KEEPS_MOIST, "triacetin", "glyceryl triacetate"),
    other("1520", "propylene glycol", "carries flavour and keeps it moist", "propylene glycol", "propane 1 2 diol", "1 2 propanediol"),
    other("1521", "polyethylene glycol", "coats tablets", "polyethylene glycol"),
)

private const val LOOSE = "keeps powder from clumping"
private const val SHINE = "makes it shiny"
private const val SPRAYS = "pushes out the spray"
private const val DOUGH = "makes dough stronger"

private val HANDLING = listOf(
    other("535", "sodium ferrocyanide", "keeps salt from clumping", "sodium ferrocyanide", "yellow prussiate of soda"),
    other("536", "potassium ferrocyanide", "keeps salt from clumping", "potassium ferrocyanide"),
    other("538", "calcium ferrocyanide", "keeps salt from clumping", "calcium ferrocyanide"),
    other("539", "sodium thiosulphate", "keeps iodine in salt", "sodium thiosulfate"),
    other("550", "sodium silicate", LOOSE, "sodium silicate"),
    other("551", "silicon dioxide", LOOSE, "silicon dioxide", "silicone dioxide", "silica", "silicon dioxide anticaking agent"),
    other("552", "calcium silicate", LOOSE, "calcium silicate"),
    other("553", "magnesium silicate", LOOSE, "magnesium silicate", "magnesium trisilicate"),
    other("553b", "talc", LOOSE, "talc", "talcum"),
    other("554", "sodium aluminium silicate", LOOSE, "sodium aluminosilicate", "sodium silicoaluminate", "sodium aluminum silicate", "sodium silico aluminate"),
    other("555", "mica", "pearly shine", "mica", "potassium aluminum silicate", "mica based pearlescent pigment"),
    other("559", "kaolin", LOOSE, "kaolin", "bentonite"),
    other("572", "magnesium stearate", LOOSE, "magnesium stearate"),
    other("900", "dimethylpolysiloxane", "stops foaming", "dimethylpolysiloxane", "polydimethylsiloxane", "dimethyl polysiloxane", "dimethicone", "simethicone", "silicone"),
    other("901", "beeswax", SHINE, "beeswax", "bees wax"),
    other("902", "candelilla wax", SHINE, "candelilla wax"),
    other("903", "carnauba wax", SHINE, "carnauba wax", "carnauba", "brazil wax"),
    other("904", "shellac", SHINE, "shellac", "confectioners glaze", "confectioner s glaze", "resinous glaze", "pharmaceutical glaze", "food glaze"),
    other("905", "mineral oil", SHINE, "mineral oil", "white mineral oil", "paraffin", "paraffin wax", "petrolatum", "microcrystalline wax"),
    other("907", "refined wax", SHINE),
    other("908", "rice bran wax", SHINE, "rice bran wax"),
    other("913", "lanolin", "wax from wool", "lanolin"),
    other("916", "calcium iodate", DOUGH, "calcium iodate"),
    other("917", "potassium iodate", DOUGH, "potassium iodate"),
    other("920", "L-cysteine", "makes dough softer", "l cysteine", "l cysteine hydrochloride", "cysteine", "l cysteine monohydrochloride"),
    other("921", "L-cystine", "makes dough softer", "l cystine"),
    other("924", "potassium bromate", DOUGH, "potassium bromate"),
    other("925", "chlorine", "whitens flour", "chlorine"),
    other("926", "chlorine dioxide", "whitens flour", "chlorine dioxide"),
    other("927", "azodicarbonamide", DOUGH, "azodicarbonamide", "ada azodicarbonamide", "azodicarbonamide ada"),
    other("927b", "urea", "feeds yeast", "urea"),
    other("928", "benzoyl peroxide", "whitens flour", "benzoyl peroxide", "bleached with benzoyl peroxide"),
    other("930", "calcium peroxide", DOUGH, "calcium peroxide"),
    other("938", "argon", KEEPS_FRESH, "argon"),
    other("939", "helium", SPRAYS, "helium"),
    other("941", "nitrogen", KEEPS_FRESH, "nitrogen"),
    other("942", "nitrous oxide", SPRAYS, "nitrous oxide"),
    other("943", "butane", SPRAYS, "butane", "isobutane"),
    other("944", "propane", SPRAYS, "propane"),
    other("948", "oxygen", "gas used in packing", "oxygen"),
    other("949", "hydrogen", "gas used in packing"),
    other("1100", "amylase", "enzyme, keeps bread soft", "amylase", "alpha amylase", "fungal amylase", "fungal alpha amylase"),
    other("1101", "protease", "enzyme, makes dough softer", "protease", "bromelain", "papain", "ficin", "fungal protease"),
    other("1102", "glucose oxidase", "enzyme, makes dough stronger", "glucose oxidase"),
    other("1103", "invertase", "enzyme, keeps fillings soft", "invertase"),
    other("1104", "lipase", "enzyme, adds flavour", "lipase"),
    other("1105", "lysozyme", "egg protein, stops bacteria", "lysozyme", "egg white lysozyme", "egg lysozyme"),
    other("1201", "povidone", "holds tablets together", "povidone", "polyvinylpyrrolidone", "pvp"),
    other("1202", "crospovidone", "holds tablets together", "crospovidone", "polyvinylpolypyrrolidone", "pvpp"),
    other("1203", "polyvinyl alcohol", "coats tablets", "polyvinyl alcohol"),
    other("1204", "pullulan", "forms a thin film", "pullulan"),
    other("1210", "carbomer", THICKENS, "carbomer"),
    other("1503", "castor oil", SHINE, "castor oil"),
    other("1504", "ethyl acetate", "carries flavour", "ethyl acetate"),
    other("1510", "alcohol", "carries flavour or keeps it fresh", "ethyl alcohol", "ethanol", "grain alcohol"),
    other("1519", "benzyl alcohol", "carries flavour", "benzyl alcohol"),
)

internal val ADDITIVE_ROWS: List<AdditiveRow> =
    COLORS + PRESERVATIVES + SWEETENERS + FLAVORS + ACIDS_AND_SALTS + TEXTURE + HANDLING

/** Ingredients that only industrial recipes use but that are not additives. */
internal val FACTORY_WORDS = listOf(
    "taurine", "high fructose corn syrup", "hfcs", "corn syrup solids", "glucose fructose syrup", "fructose glucose syrup", "isoglucose", "invert sugar syrup",
    "hydrogenated", "interesterified", "maltodextrin",
    "protein isolate", "soy isolate", "whey isolate", "milk isolate", "pea isolate",
    "isolated soy protein", "isolated soya protein", "isolated soybean protein", "isolated pea protein", "isolated vegetable protein", "isolated milk protein",
    "hydrolyzed", "hydrolysate", "sodium caseinate", "calcium caseinate", "caseinate",
)

/**
 * Weaker signs, used only when the data has no processing group. Each is on NOVA's list of what kitchens rarely use, or is the
 * heading UK law puts before an additive that is there for taste, color or texture. Not "stabiliser": tinned milk and black olives have one.
 */
internal val COSMETIC_WORDS = listOf(
    "dextrose", "glucose syrup", "dried glucose syrup", "invert sugar", "inverted sugar", "whey powder", "dried whey", "whey protein", "whey solids", "milk protein",
    "fructose", "caffeine", "textured soya protein", "textured soy protein", "textured vegetable protein", "textured wheat protein",
    "mechanically separated chicken", "mechanically separated turkey", "mechanically recovered chicken",
    "emulsifier", "emulsifying salt", "thickener", "sweetener", "humectant", "glazing agent", "flavor enhancer",
)

/** Words that contain an additive's name but are something else. */
internal val LOOKALIKES = listOf(
    "lactic acid starter culture", "lactic acid culture", "lactic acid bacteria", "lactic acid starter", "lactic acid bacteria culture",
    "citric acid cycle", "acacia honey", "acacia fiber",
    "acacia honeycomb", "miel d acacia", "miel acacia", "saccharated iron oxide",
    "caffeine free", "caffeine content", "cultured dextrose",
)
