# Aisle: in-store shopping app for Android

## Intent

Help one person while they are walking around a grocery store. Open the app, see what to
get next in the order they walk the store, choose the best-value package by pointing the
camera at the shelf, check a product against their diet, and know the total before the
register.

What the user asked for, in their words: "One that helps while walking around the store",
"something more advanced than that" (than a list with walking order and a running total),
"Implement the app and do 1 and 2" (1 = it sees the shelf, 2 = it knows what suits you), and "have it
where it will rank how healthy something is and how artificial the product is as well". Later: "visualise the store over time as I scan shelves",
and that the map should tell where every product is. So it serves two people: the
shopper with a list, and someone who is asked "where do I find the cornflour?" and has to answer while the customer waits.
Everything else below is a builder's call and can be changed.

## Where it is used

Shops in the UK and Ireland, small ones included. So the UK comes first everywhere; US formats are
kept because they work, but when the two pull apart the UK wins.

- **Words:** British English in everything the user reads: colour, flavour, fibre, soya, sulphites, crisps,
  biscuits, trolley, till, tin. The default currency is `£`, `€` when the phone's region is Ireland.
- **Prices include VAT**, so totals in £ or € are what gets paid. "Before tax" appears only with `$`.
- **Tags:** `£4.30`, `£2`, `39p`, `89p` with a crossed-out `99p`, `3 for £10`, `2 for £7`, "Any 3 for £5",
  half price, "was £3 now £2". Unit prices are per 100 g, kg, 100 ml or litre ("46p per 100g",
  "£1.25 per litre"). "Clubcard Price", "Nectar price", "Lidl Plus" and similar are member prices.
  Independent shops also use handwritten tags ("3-50 each"), which often will not read.
- **Electronic shelf labels** are common in small shops too: grey screen in a white frame, tiny name on
  top, big price ("£145.00", "£2.50", "99p"), then "£145.00 per ITEM" and a barcode number. Offers are white on dark
  red: "ONLY £2", "ONLY £1.40". "ONLY" is part of the offer, not the name. Many sit behind reflective fridge
  doors, so the live view has to cope with glare: move closer, or use the shutter button.
- **Packs labelled in the shop** (butcher, deli, bakery) carry the shop's name in a black band, then the product
  name, then the price of that pack ("Turkey Fillet, £42.79"). The shop's name is not the product name. The same
  product at different prices is different packs, not a misread. Several identical labels in view count once.
- **Units:** g, kg, ml, l, cl, pints; "4 x 125g", "6 x 330ml", "4 pack", "24s". Loose items are per kg or each.
  Compare per 100 g or 100 ml.
- **Receipts:** often quantity, description, unit price and amount in columns; VAT letters (A, B, D, F, Z, `*`,
  `<`) after the price; "2 x £0.39" on the item's own row; "0.624 kg @ £1.99/kg" below it. Offers ("Multi-save",
  "Meal deal", "Fruit Offer") come off after the items. "TOTAL" may be before savings with "BALANCE DUE" after:
  the first is the subtotal, the second the total. An offer that cannot be tied to one item, money off the
  whole shop or a refund is never spread over items or reported as an overcharge.
- **Ingredients:** UK labels stress allergens in bold or capitals, and the data marks them with underscores
  ("_wheat_ flour", "skimmed _MILK_ powder"). UK wording: "contains cereals containing gluten", "may also
  contain nuts", "not suitable for milk allergy sufferers", "made in a factory that handles". Additives are
  usually E-numbers, so show both: "Allura Red (E129), artificial colour".
- **Shopping words:** mince, gammon, courgettes, aubergine, rocket, crisps, biscuits, squash, fizzy drinks, loo roll,
  kitchen roll, tin foil, washing-up liquid, nappies, tea bags, and local ones: soda farls, potato bread, wheaten
  bread, Veda, vegetable roll, champ.
- **Barcodes** starting with 2 are printed in the shop for weighed items and mean nothing elsewhere. Don't look them
  up: say the shop packed it, and offer to read the label with the camera for its price and ingredients.

## Goals

1. **List** in walking order, learned per store from the order things are ticked off.
2. **Running total**: in the cart, projected at checkout, and against a spending limit.
3. **Shelf scan**: read price tags with the camera, rank by price per unit, add to cart
   with the price filled in.
4. **Receipt check**: photograph the receipt, flag anything that rang up above the price
   the cart expected.
5. **Diet check**: scan a barcode, compare the product with the user's allergens, diets and
   words to avoid, explain why, and suggest swaps.
6. **Health and artificial ratings**: for every product, how healthy and how artificial it is, why,
   and a ranked list to compare products by either one.
7. **Store map**: a picture of each shop that fills in as shelves are scanned and items ticked off.
   **Find a product**: type a word, see which aisle it is in and what it stands next to.
8. **Label fallback**: when a product is not in the database, read the ingredients list off
   the package with the camera.

## Non-goals

Accounts, sharing, sync, online price comparison, coupons, in-store navigation, Play Store
release, tax calculation.

## Anti-goals: these make it a failure even if it works

- **Telling someone a product is safe.** The app never uses "safe", "OK to eat", "free
  from" or a green tick for a diet result. The best result is "Nothing found, check the
  label". Open Food Facts data is incomplete in practice: Nutella's allergen field lists
  only nuts while its ingredients text has skimmed milk powder and soya lecithin.
- **Showing a misread price as fact.** Live shelf prices appear only after agreeing across
  several camera frames. A tag whose size could not be read is listed but never ranked.
- **Needing signal in the aisle.** Only looking up a product that is neither built in nor
  cached may use the network. It fails with a plain message and a way forward.
- **A good health rating hiding an allergen.** The diet result always comes first, and a
  product that conflicts with the user's diet ranks below every product that doesn't.
- **Slowing the user down.** Ticking an item takes one tap plus an optional price.
- **Sending a customer to the wrong aisle.** Where something was seen and where it is only likely to be never look alike, and
  every answer says when it was last seen.

## Constraints

- Kotlin, Jetpack Compose, Material 3. minSdk 26. Single activity.
- `:core` is a pure Kotlin/JVM module with all decision logic and no Android imports.
  `:app` holds storage, camera, network and UI.
- Text and barcode recognition use the bundled ML Kit models, so they work offline from
  first launch. Images are never stored or sent anywhere.
- Product data comes from Open Food Facts (ODbL; credit shown in the app), two ways:
  - **Built in:** a compact list of the most-scanned UK and Irish products, made from the official bulk
    download by `tools/build_products.py`. Lookups, ratings and swaps work from it offline.
  - **Online, one barcode at a time:** `GET /api/v2/product/{code}` for anything not built in
    or cached. At most 15 a minute. User-Agent: `Aisle/<version> (Android)`.
  - **Never use the search endpoints**, in the app, in tests or while developing. Open Food
    Facts limits anonymous search because of automated abuse and asks for the bulk download
    to be used instead. Swaps therefore come only from built-in and cached products.
- Money is `Long` cents. No floating-point money.

## Approaches considered

- **Kotlin + Compose + CameraX + ML Kit (chosen).** Best camera support, offline
  recognition, smallest number of layers. Android only, which is what was asked.
- **Flutter or React Native.** Would leave a door open to iPhone, at the cost of a bridge
  between the UI and the live camera pipeline, the hardest part of this app.
- **Cloud vision model for the shelf.** Reads messy tags better, but needs signal in the
  aisle, costs money per scan and sends photos off the phone.

## Behaviour

### List and trip

- One active trip at a time, belonging to the active store.
- Unticked items on top in walking order; ticked items in a collapsible "In cart" section,
  most recent first.
- Header: store name, items left, amount in cart, limit, "about £X at the till". The projection counts unticked items at their last known price and says how many
  have no price. Going over the limit is shown in words, not only colour.
- Ticking opens a number pad with the last price filled in: accept, change or skip.
- Adding an item suggests past items by prefix, most frequent first.
- "Finish trip" saves the order things were ticked, keeps unticked items for next time if
  the user wants, and starts a new trip.

### Walking order

- Learned from pairwise precedence between items across finished trips at that store,
  recent trips weighing more.
- An item never bought at this store goes where the store map has seen it. If the map has not
  seen it, it goes next to other items of its category when a category can be guessed, and
  otherwise last.
- The list never moves because something was scanned or ticked. It uses the newest map the next
  time something is added or renamed, or the trip or shop changes.
- With no history, what the map has seen comes first in its order, and the rest as it was added.
- Ticks made in a burst (someone ticking everything at the register) are ignored.

### Shelf scan

- Reads a tag's product name, price, package size, printed unit price and multi-buy offer
  ("2 for $5"). "3 for 2" costs twice the single price, and is no offer without one. "5 for 4" may have lost a pound
  sign: where both would save something it is no offer, and the tag is to be checked.
- Ranks by effective price per unit, comparing only like with like: weight, volume, count.
- **Barcode on the label.** Electronic labels print the product's barcode under a price that reads well and a name that
  often does not. So barcodes are read from the same frames: one inside or right beside a tag gives that tag its product
  name and size from the built-in or cached list, without the network. It only fills in or corrects the name and size, never the
  price. A barcode that may be on a pack above the shelf or on the next label names nothing: no name is better than a wrong one.
  When the size on the tag and the listed size disagree, the tag's own wins and it is marked "check the tag". Many
  shops print their own numbers on labels; one that is not found changes nothing.
- Best value gets a star only when at least two comparable tags were read. Ties share it. The only certain tag among them gets it only if no doubtful one is cheaper.
- A printed unit price that disagrees with price ÷ size lowers confidence and is shown.
- Member prices ("Member Price", "with Prime") are kept apart from the price anyone pays. They count
  toward ranking and totals only when the user has switched on "I have this store's card".
- "Add to cart" fills in the price of the matching list item, raises the quantity of the same thing already in the cart
  unless its price or offer is known to be another one, or adds a new one. Last time's price gives way to the one on the tag.
  The share of an offer and a price per kilo are not the price of one, so that is left empty.
- A shutter button reads one full-resolution photo for shelves the live view struggles with.

### Receipt check

- Reads line items, quantities, discounts, subtotal, tax and total. Long receipts can be
  taken in several overlapping photos.
- Matches abbreviated receipt names ("BNLS CHKN THGH") to cart items and flags lines
  charged above the expected price, with the difference. Uncertain matches are marked
  "worth checking", never stated as an overcharge.
- Prices confirmed by a receipt become the remembered price.

### Diet check

Results, worst first:

| Result | Meaning | Shown as |
|---|---|---|
| CONFLICT | an ingredient or allergen field names it | "Contains milk" + the matching text |
| MAY_CONTAIN | traces or an ambiguous ingredient | "May contain milk" + the matching text |
| UNKNOWN | not enough information to tell | "Can't tell" + what is missing |
| NOTHING_FOUND | full ingredients read, no match | "Nothing found, check the label" |

- Every source is checked and the worst result wins: allergen field, traces field,
  ingredients text, analysis tags. A "free from" label never cancels a finding. Only the doubt
  about mono- and diglycerides (E471, E472) is dropped for products marked vegetarian or vegan,
  and the doubt from a dairy or egg name for products marked vegan that list a plant base.
- NOTHING_FOUND requires an ingredients list in a language the checker supports, a product
  name that suggests no allergen the list lacks, and no warning about unnamed "other allergens".
  One part of a food that takes several ("wheat flour" for biscuits) is not a full list.
- "Coconut milk", "peanut butter", "cocoa butter", "buckwheat", "nutmeg" and similar must
  not trigger the wrong allergen.
- Swaps come from the same category, are checked by the same rules, and only
  NOTHING_FOUND products are offered. Among equally similar ones, the healthier and less
  artificial come first.
- With no diet set up, the screen says so and links to setup; it does not show a result.
- The first time a diet is set up, and on each result, the app says it can miss things and
  that the package label is what counts.

### Health and artificial ratings

Two separate ratings, never blended into one number, because they answer different questions: a diet
soda can score well on nutrition and be highly artificial.

**How healthy**: the Nutri-Score grade A to E from Open Food Facts, shown as "A, best" to "E, worst",
with the reasons that matter in the aisle: high or low sugar, salt, saturated fat, fibre, protein
per 100 g. No grade in the data means "Can't rate", with what is missing. The app does not invent
one. It compares similar products; it is not advice about one person's health.

**How artificial**: four levels, from the NOVA processing group plus what the ingredients say.

| Level | Shown as | Basis |
|---|---|---|
| 1 | Not processed | NOVA 1 |
| 2 | Kitchen ingredient | NOVA 2 |
| 3 | Processed | NOVA 3 |
| 4 | Highly processed | NOVA 4, or ingredients only factories use |

- Under the level: how many additives, and each one named in plain words with what it does
  ("Allura Red (E129), artificial colour"; "citric acid (E330), sharpens taste").
- An additive is not automatically artificial. Artificial colours, artificial flavours, artificial
  sweeteners and synthetic preservatives are listed first as "artificial"; the rest (vitamin C,
  citric acid, pectin) are listed as "other additives".
- Within a level, products are ordered by number of artificial ingredients, then other additives.
- When the data has no NOVA group, clear markers in the ingredients (such as glucose-fructose
  syrup, hydrogenated oil, artificial flavour) give level 4, marked "estimated from the
  ingredients". The absence of markers never gives a low level: that is "Can't rate".
- "Artificial" describes how a product is made. The app does not say it is harmful.

**Ranking**: products scanned on this trip form a compare list, sorted by "Healthiest" or "Least
artificial". Unrated products go last, labelled, and products that conflict with the diet go below
those that don't whatever their rating. Products that could not be checked for the diet go below
those with nothing found, under a heading that says so.

Ratings use position on a scale and words. They avoid green, for the same reason as diet results.

### Store map

Two views of the same map:

- **Route**, always available: like a tube map, the right sections in the right order, not to scale.
- **Shape**, once step tracking has earned it: the same sections placed where the user's steps say they are. It is a sketch
  from footsteps, and says so. A confident wrong plan is worse than an honest route, so Shape is only offered when
  separate trips agree with each other; until then the screen says how many more tracked trips it is likely to need.

- **What feeds it:** every product read on a shelf scan (not only the ones added to the list), every tick, and every product
  scan within half an hour of one of those on the same trip: a packet can be checked at home as well. Products read together
  in one view are at the same place: the strongest evidence there is. Nothing extra to do.
- **What is stored:** product name, price, time and which view it was in. Never the photo. Deleting a shop deletes its map.
- **Sections:** products that sit together become a section ("Yogurts and desserts", "Butcher") named from what is in it.
  Sections follow the walking order from the door.
- **Certainty:** a section seen once is drawn as a sketch (dashed), and firms up as later trips agree. A section not passed
  in a long time fades. When products turn up somewhere new, the map moves them after two trips agree.
- **Use in the shop:** shows where the things on the list are, which section was seen last on this trip ("you were last here"),
  and what is between. Tapping a section lists its products with the last price seen and when.
- **Items never seen:** shown beside the map as "not found here yet", with a likely section when the category gives one.
- **Step tracking** is off until the user turns it on from the map, with a few words on what it does and the notification it
  shows. It needs the "physical activity" permission; refusing it leaves Route working.
  - Distance comes from the phone's step detector and turns from its motion sensors. The compass is not used: steel
    shelving and fridge motors bend it. GPS and location permission are never used.
  - It runs only during a trip, from the first shelf scan or tick to "Finish trip", with a notification that can stop it. The
    map has a Stop button too, for when the phone shows no notification. It ends by itself after 45 minutes without a
    scan or tick, and never runs in the background otherwise. It keeps going when the phone is in a pocket.
  - Errors grow with every step. They are held down by assuming aisles run at right angles, and by lining trips up
    on shelves that were scanned before.
  - Between scans a dot shows roughly where the user is, with a circle that grows as certainty drops. After a scan it
    snaps to that section.
  - Stored: the path as metres walked from the first shelf of the trip. No position in the world, only on the phone, deleted with
    the shop, and "Delete my step data" removes all of it and ends tracking for the current trip.
- **Empty at first:** says what will make it appear, and appears from the first scan.
- Shelf readings are noisy: "Avonmre Custard" and "Avonmore Custard" are one product. Only readings the shelf reader settled on
  feed the map.
- Shelf sightings also improve the walking order for things never bought before.

### Finding a product

For a question from a customer: one hand, a few seconds, no signal, no list needed.

- **Where:** a search field at the top of the Map tab, in both views, and a "Find a product" shortcut on the app's icon.
- **Answers while typing**, from the second letter. Each says the product, the aisle, what it stands next to and when it was last seen:
  "Cornflour 250g. Aisle 3, next to Plain flour and Baking powder. Seen today". Tapping one lights up its section on the map.
- **What matches:** any word of the name in any order, the start of a word, plurals, a slip of a letter, and everyday words for a kind
  of thing ("ketchup", "loo roll"). Best match first. Of several that match alike, those in the aisle where most of them are come
  first, then the newest sighting: whoever asks for tea does not mean the one packet on offer by the till.
- **Sounds sure only when it is:** a product that merely has the word in it ("oranges" and orange squash) shows as a close match
  with a guess beside it, never as the answer.
- **Seen in two places** (its shelf and a promotion at the end of an aisle): both are listed, the newest first.
- **Old answers say so:** "not seen since 3 November, so it may have moved", after six weeks, or when what stood beside it or much of
  its aisle was read again without it. Every product ever seen in the shop can be found,
  however long ago; only the drawing leaves old trips out.
- **Never seen:** "Not on the map yet", and under it, plainly marked as a guess, the aisle where things like it are. Never a
  guess that reads like a sighting. With nothing to go by it says so, and offers to add it.
- **Aisles** are the shop's own names for its places ("Aisle 4", "Aisle 4 left", "Freezers", "Butcher"), typed once and then picked.
  The app suggests the next number. Sections of the map show their aisle. Things in different aisles are never one section.
  They can be renamed and removed; removing one leaves its products on the map without an aisle.
- **Adding shelves**, from the Map tab and from the empty map, is a walk with the camera and no list: say which aisle you are in,
  then point at the shelves. What gets added is listed as it happens, newest first, with a way to take each back or put its name right.
  - It takes names from settled shelf labels and from barcodes, on labels or on packs, that are in the built-in or stored
    products. A barcode it does not know is shown as such, with "Look it up" (one request, on a tap) and "Type its name". Anything
    else can be typed: small shops have labels no camera reads.
  - The aisle stays until it is changed, and is always in view. It is asked for again after 20 minutes without a
    scan, on another day and in another shop. When several products in a row are known from another aisle, the app asks whether the user
    has moved on: it does not decide for them.
  - While that question is open, what is read is kept without an aisle, and the answer puts it where it belongs. Without an answer
    it stays that way.
  - Nothing follows the user into the next aisle: labels still in view when the aisle changes are left out until they are gone from
    view, and a photo belongs to the aisle it was taken in, however late it is read.
  - The Shelf tab shows the same aisle, and leaves it out when none was given. Checking a product does not use it: the packet
    may come from anywhere.
- **Corrections:** "Not here any more" on a product takes it out of that aisle, with Undo.
- **Rounds without a list:** the map learns from separate rounds, and someone who never finishes a trip would only ever have one. A
  gap of more than three hours starts a new round for the map.
- What was mapped is never lost by changing shop, finishing a trip or clearing the list. Only deleting the shop or taking a
  product out removes it.

## Risks

- **Messy or handwritten tags.** Tested against real photos run through the real
  recognizer (Open Prices, a public collection of store photos with known prices); untested on
  a real store. Manual entry is always one tap away.
- **Step tracking in a real shop.** Tested only with simulated walks. A trolley smooths out steps, and people hold
  phones in many ways. Shape checks itself between trips and stays hidden when it does not add up.
- **Gaps in product data.** Handled by UNKNOWN and by the label fallback.
