package app.aisle.core.diet

private fun words(text: String): Set<String> = text.split(Regex("\\s+")).filter { it.isNotEmpty() }.toSet()

/** Word lists used to decide whether a text is English and whether a word was read correctly. */
internal object Vocabulary {
    /** Words of English ingredient lists that are not spelled the same in the other languages seen on packages. */
    val english = words(
        """
        spirulina mace desiccated balsamic treacle bamboo marinated icing lemongrass psyllium basmati muscovado cardamom fenugreek anise star aniseed caraway masala garam hops hop lovage galangal
        courgette courgettes haricot passata swede bramley brandy barbecue bbq cannellini liquorice gherkin gherkins aubergine rocket redcurrant fava faba pinto borlotti adzuki mung habanero
        chipotle jalapeno tikka pilau kombucha kaffir mirin koji truffle elderflower rosehip juniper hickory beechwood oak nibbed nibs blanched kibbled popped puffed rolled candied glace caster
        demerara jackfruit mycoprotein beansprouts silverskin peppercorn rasher rashers belly loin mince steak minced gravy ketchup chutney marinade dip mash snack bar pudding rusk pastry
        mature mild vintage medium single double clotted soured rehydrated reformed formed cured curing unpasteurised homogenised decaffeinated demineralised inverted hydrated anhydrous
        glycerol glycerine esters ester diphosphate diphosphates triphosphate triphosphates polyphosphate polyphosphates ascorbate nitrate anthocyanins anthocyanin carnauba arabic acacia
        silicon acetate norbixin bixin hydroxypropyl phenylalanine pantothenic nicotinamide ammonia spicy smoky sundried chargrilled roasting infused british irish scottish welsh english cornish
        italian french greek belgian spanish thai indian chinese mexican himalayan madagascan alaska sicilian young baby wholewheat wheatflour wheatflakes oatmeal cornflour soyabean soyabeans
        potatoes florets strips curls balls granules oleoresin glutinous glutenfree urid urad jowar bajra ragi plantain blackgram seeds cress fromage frais salad fudge sponge scone scones
        methylcellulose microcrystalline methyl cholecalciferol stearic dicalcium manganese titanium saccharin oleic nutrient dextrin seafood crustacean crustaceans mollusc molluscs flavoured
        split splits button buttons bake bakes better steam steamed thin thins halves barn barns come case cases cafe same name smell melt melted melts river lever spray break late cape marina mulled
        nail nails drum crate crates silver mine cave gamble species tonne yacon cinder grinder roman mile amber batons baton ferro poison liter speak burst peace salmo porcini jerk loose moose
        anchor rather lychee lychees dipper dippers dream album stall shall guard quest founder nurse cage pinot ancho hass lollo rosso apollo harvest dipping malate malates mallow mallows alto quality
        smooth sparkling fruity premium classic original finest selected grown lightly large
        lactone glucono delta spent pods pod yellowfin albacore skipjack atlantic pacific caught farmed teff konjac tigernut fonio urad besan mung moong pulse pulses
        a about acetic acid acidifier acidity acids active added additives adds advice after agave aged agent agents aging alcohol alfalfa alkali
        alkalized all allergen allergens allergy allspice almond almondmilk almonds amaranth anchovies anchovy ancient and annatto
        anti anticaking antioxidant any apple apples apricot apricots are arrowroot artichoke artificial as ascorbic ash asparagus at autolyzed bacon
        baked baker bakery baking barley based basil batter bay be bean beans bee beef beer beeswax beet beetroot beets bell berries berry best
        biscuit biscuits bits bitter black blackberries blackberry blackcurrant bleached blend blended blue blueberries blueberry boiled bold bone
        boneless bouillon bourbon bran brazil bread breadcrumbs breading breast brewed brewers brine broad broccoli broken broth brown buckwheat bulb
        bulking burger burgers burgundy butter butterfat buttermilk butternut by cabbage cake caking candy cane canola capers capsicum caramel
        caramelised caramelized carbon carbonated carob carrot carrots cashew cashews casing cassava cauliflower cayenne celery centre cereal cereals
        certified cheddar cheese cherries cherry chestnut chestnuts chicken chickpea chickpeas chicory chiles chilli chip chips chive chives chloride
        chocolate chopped chunks cider cilantro cinnamon citric citrus clam clams clove cloves coarse coated coating cob cocoa coconut coconutmilk
        coconuts cod coffee cold collagen colored coloring colors colour coloured colouring colours concentrate concentrated concentrates condensed
        conditioner conditioners confectioners contain contained containing contains content cooked cookie cookies cooking copper coriander corn
        cornflakes cornflour cornmeal cornstarch cottonseed couscous cow cows crab cracked cracker crackers cracklings cranberries cranberry cream
        creamed creamer creamy crisp crisped crisps crispy crumbs crunchy crushed crust cucumber culture cultured cultures cumin curd curds cured
        currants curry custard cut cutlet daikon dairy dark date dates defatted dehydrated demerara derived diced dill dioxide distilled dough
        doughnut dressing dried drink drops dry durum dye each edible egg eggplant eggs elderberry emulsifier emulsifiers encapsulated enhancer
        enhancers enriched enzyme enzymes evaporated expeller extract extracted extractive extractives extracts facility fair fat fats fatty fennel
        fermented fiber fig figs filberts filet fillet fillets filling filtered fine finely firming fish flake flaked flakes flavor flavored
        flavoring flavorings flavors flavour flavoured flavouring flavourings flavours flax flaxseed flour flower folic following food foods for form
        fortified free freeze fresh freshly freshness fried from frozen fruit fry fudge full fully fumaric garbanzo garlic gelatin gelatine gelling
        germ ghee ginger glaze glazing gluten goat golden gooseberries grade graham grain grains granulated grape grapefruit grapes grass grated
        greek green grill grilled grits groats ground guava gum gums half ham hard hazelnut hazelnuts heart hearts heat hemp hens herb herbs high
        honey honeycomb honeydew horseradish hot hulled humectant hummus husk hydrogen hydrogenated hydrolysed hydrolyzed hydroxide ice identical if
        improver including ingredient ingredients inhibitor instant into invert iodised iodized iron is isolate isolated it jalapeno jam jelly juice
        juices kale kernel kernels kidney king kosher lactase lactic lamb lanolin lard leaf lean leavening leaves leek lemon lemons lentil lentils
        less lettuce light lime linseed linseeds liquid liquor live liver lobster locust low lowfat made maintain maize malic malted mangoes maple
        marjoram marshmallow marshmallows mashed mass may meal meat melon microbial milk milkfat milled millet minced minimum mint mix mixed mixture
        modified moisture molasses mold money monk more mould mozzarella mushroom mushrooms mussels mustard naturally nectarine no non nonfat noodle
        noodles not nougat nut nutmeg nutrients nutritional nuts oat oatmeal oatmilk oats of oil oils okra olive onion onions only or organic origin
        other oxide oyster oysters palm papaya parmesan parsley parsnip part partially passion passionfruit paste pasteurised pasteurized pastry pea
        peach peaches peanut peanuts pear pears peas pecan pecans peel peeled pepper peppercorns peppermint peppers peptide peptides permeate petals
        phosphoric pickle pickled pickles pie pieces pine pineapple pink pistachio pistachios pitted plain plant plantain plum plums pollen
        pomegranate popcorn poppy pork possible potato potatoes powder powdered powders praline pralines prawn prawns prepared preservative
        preservatives preserve preserved preserving pressed prevent processed processes produced product products propellant proportions protect
        protein proteins prune prunes puffed pulp pumpkin pure puree purified quality radish raised raising rapeseed raspberries raspberry raw
        reconstituted red reduced refined regulator regulators rennet rhubarb rice rich rind ripe ripened roast roasted rock rolled root rosemary rye
        safflower saffron sage salmon salted sausage scallops sea seasoned seasoning seaweed seed seeds semi semisweet semolina separation sesame
        shallot shallots shea shell shellac shelled sherry shiitake shortening shoulder shredded shrimp silica skim skimmed skin skinless sliced
        slices slivered smoke smoked soaked soda soft solids soluble solution sorbic sorghum sorrel soup sour sourdough soy soybean soybeans
        spearmint spelt spice spices spinach spirit sponge spread spring sprout sprouted sprouts squash squeezed stabiliser stabilisers stabilizer
        stabilizers standardised starch starches starter steamed steel stock stone strawberries strawberry stuffed style substances sugar sugars
        suitable sulfite sulfites sulfur sulphate sulphites sulphur sultana sultanas sunflower sustainable sweet sweetcorn sweetened sweetener
        sweeteners sweetness syrup table tahini tallow tamarind tarragon tart tartaric tea tender tenders than that the these thick thickener
        thickeners thigh this thyme toasted tomato tomatoes topping trace traces trade treated treatment tree triple tuna turbinado turkey turmeric
        turnip unbleached unmodified unrefined unsalted unsweet unsweetened used uses vanilla varying vegan vegetable vegetables vegetarian veggie
        vine vinegar virgin vital walnut walnuts wasabi wash water watermelon wax wheat wheatgerm whey whip whipped whipping white whites whole
        wholegrain wholemeal wholesome wholewheat wine with without yam yams yeast yellow yoghurt yogurt yolk yolks zest zinc zucchini
        """,
    )

    /** Words that look the same in several languages and so say nothing about which one a text is in. */
    val neutral = words(
        """
        acai acerola acesulfame acidophilus alginate aloe alpha also ammonium an animal aspartame avocado b bacillus banana base basilikum benzoate
        beta bicarbonate bifidobacterium bifidum bio biotin bulgaricus c ca cacao caffeine calcium carbonate carotene carrageenan casei cellulose
        chia chili chromium citrate coagulans color curcumin curry cyanocobalamin d dextrose dha di diglycerides disodium e epa erythritol extra
        fibre fibres fructose fruits g gellan gluconate glucose glutamate glycerides glycosides guanylate guar hydrochloride in inosinate inulin
        isomalt k kcal kg kiwi kj lactate lactis lactobacillus lactose lecithin lion long lutein magnesium malt maltitol maltodextrin mango mannitol
        matcha mg mineral minerals ml molybdenum mono monoglycerides mononitrate monosodium natural niacin niacinamide nitrates nitrite olives omega
        on orange oranges oregano oz palmitate pantothenate paprika pasta pectin per phosphate pizza potassium propionate pyridoxine quinoa raisin
        raisins rebaudioside rhamnosus riboflavin salsa salt sauce sauces selenium sodium soja sorbate sorbitol soya stearate stevia steviol
        streptococcus sucralose sucrose sulfate tapioca taurine thermophilus thiamin thiamine tocopherol tocopherols tofu tripotassium trisodium type
        vera vitamin vitamins warm wild xanthan xylitol
        """,
    )

    /** Bacteria, and what packs say about a food. A text of nothing else does not say what is in it. */
    val notFoods = words(
        """
        culture cultures live bio probiotic bacteria bifidus bifidobacterium acidophilus lactobacillus bulgaricus thermophilus streptococcus casei lactis rhamnosus
        high low rich source calcium vitamin vitamins british fresh organic semi skimmed pasteurised homogenised pint pints litre litres
        delicious deliciously food enjoyed part diet sold photo cooking grown strict
        """,
    )

    /** What a British nutrition table is made of. Most of these also turn up in lists, so only several together mean a table. */
    val nutritionSummary = words(
        """
        energy kj kcal fat saturates saturated carbohydrate carbohydrates sugars fibre protein salt sodium typical values value per nutrition nutritional which reference intake adult average
        """,
    )

    /** The ones among them that no list contains. */
    val nutritionHeadings = words("energy kj kcal saturates carbohydrate carbohydrates typical nutrition nutritional")

    /** Real words that belong to the nutrition table. They show that a word was read correctly, not that a list is readable. */
    val nutritionTable = words("daily value values serving servings size container percent diet day calories calorie total amount facts nutrition")

    /**
     * Claims, instructions and addresses printed around the list. They say neither that a list is there nor that it is in English,
     * so a text of nothing else is not a list and a good list is not spoiled by them.
     */
    val packaging = words(
        """
        see www co uk ltd plc keep use using used by best before end once opened open opening consume consumed within day days hour hours week weeks month months minute minutes mins until then
        store stored storage cool dry place away direct sunlight heat refrigerate refrigerated refrigerator fridge freezer freezing refreeze defrost defrosted thawed chilled
        warning caution instructions information info advice your you our we us please children small choking hazard supervision suffocation danger babies adults adult pregnant women
        recycle recycled recycling recyclable remove film tray lid sleeve bottle jar sachet bag pouch carton foil packaging packaged packed pack packs atmosphere protective
        cook oven microwave preheat piping thoroughly stir serve serves serving served suggestion portion portions approx approximately average appliances vary guidelines
        careline customer customers freephone freepost visit website contact tel email questions comments address road street house park london dublin belfast northern ireland england scotland
        wales britain kingdom united country origin eu non produced manufactured made in for from the and or to of on at a an is are be not may can do don t this these which that has have been with
        highlighted shown listed marked bold capitals capital underlined allergens allergen allergy allergies allergic intolerance sufferers sufferer including include suitable unsuitable
        vegetarian vegetarians vegan vegans coeliac coeliacs home certified alliance rainforest fairtrade registered trademark
        free no without gm gmo halal kosher
        when make so net dish eye sake hey re out care some under over add healthy well balanced source limited should provides varied replace reach remain lifestyle recommend recommended weight units unit refund eat eating sold return
        will important responsibly perfect how rights regularly where take taken shake call specially below above time times get does statutory directions suggest exceed avoid love happy find
        stand through further why way years year try but ready reheat delicious sight pour drained drain rinse allow age help code purchase purchased imported here glass company boil boiling throughout
        temperature plastic results pan fan safety know just affect widely contributes additional cover satisfied attention hand hands carefully finished activity guide clean sourced farms produce
        touch seal sure marks supermarket supermarkets consumption due off bring let talk occasionally halfway gently least reduce simmer real price west east south life little immediately
        excessive required front bowl heating batch bottom entirely both empty scan preparation those selected promise two number leave point main professional different follow according first old
        conditions between equivalent room stirring middle onto ask provide local while family world prepare give turning must pressurised factory during inside could handles still yet drop
        reference raw piece pieces stone stones bones bone shell made using mail write writing consult large new top more than any all
        cereal cereals containing contains contain ingredient ingredients label back state since recipe always check every ensure although effort great taste enjoy
        """,
    )

    /** What people type when they have no list to enter. */
    val placeholder = words(
        """
        n a na none nil null unknown unspecified undefined missing test tbd tbc todo x xx xxx no yes not available applicable provided listed known given
        see label labels pack package packaging packet product box back side the on for ingredients ingredient refer to read please check list of
        """,
    )

    /** Foods made of several ingredients. Alone, they name a product rather than list what is in it. */
    val composite = words(
        """
        bar biscuit bread burger cake candy cereal chocolate cookie cracker crisp cup dessert dinner dip dough doughnut dressing granola gravy jam jelly
        loaf meal mix muesli muffin noodle pasta pastry pie pizza pretzel roll sandwich sauce sausage seasoning snack soup spread stock syrup
        topping tortilla wafer waffle wrap ravioli salad curry stew casserole lasagne risotto pudding cheesecake tart crumble trifle selection brownie bun chips broth spices flavoring flavouring ketchup mayonnaise yogurt yoghurt
        """,
    ) - setOf("syrup", "jam", "yogurt", "yoghurt", "crisp")

    /** What names and categories call foods that take several ingredients. Pasta, cereal and yogurt can be made of one, so they are not here. */
    val takesSeveral = words("bacon biscuit bread brownie cake candy chocolate confectionery cookie donut doughnut ham loaf muffin pie pizza pudding ravioli sandwich sausage sorbet soup")

    /** Words for what is added to a food. "Glucose syrup" is never all of it, unless the name says so too: "golden syrup". */
    val additions = words("acid dioxide gelatin gelatine gum hydroxide lecithin syrup vinegar")

    fun isEnglish(word: String): Boolean = singulars(word).any { it in english }
    fun isKnown(word: String): Boolean = singulars(word).any { it in english || it in neutral || it in nutritionTable || it in packaging || it in nutritionSummary }
}
