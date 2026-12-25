# Aisle: in-store shopping app for Android

## Intent

Help one person while they are walking around a grocery store. Open the app, see what to
get next in the order they walk the store, choose the best-value package by pointing the
camera at the shelf, check a product against their diet, and know the total before the
register.

What the user asked for, in their words: "One that helps while walking around the store",
"something more advanced than that" (than a list with walking order and a running total),
"Implement the app and do 1 and 2" (1 = it sees the shelf, 2 = it knows what suits you).
Everything else below is a builder's call and can be changed.

## Goals

1. **List** in walking order, learned per store from the order things are ticked off.
2. **Running total**: in the cart, projected at checkout, and against a spending limit.
3. **Shelf scan**: read price tags with the camera, rank by price per unit, add to cart
   with the price filled in.
4. **Receipt check**: photograph the receipt, flag anything that rang up above the price
   the cart expected.
5. **Diet check**: scan a barcode, compare the product with the user's allergens, diets and
   words to avoid, explain why, and suggest swaps.
6. **Label fallback**: when a product is not in the database, read the ingredients list off
   the package with the camera.

## Non-goals

Accounts, sharing, sync, online price comparison, coupons, in-store navigation, Play Store
release, tax calculation (totals are labelled "before tax").

## Anti-goals: these make it a failure even if it works

- **Telling someone a product is safe.** The app never uses "safe", "OK to eat", "free
  from" or a green tick for a diet result. The best result is "Nothing found, check the
  label". Open Food Facts data is incomplete in practice: Nutella's allergen field lists
  only nuts while its ingredients text has skimmed milk powder and soya lecithin.
- **Showing a misread price as fact.** Live shelf prices appear only after agreeing across
  several camera frames. A tag whose size could not be read is listed but never ranked.
- **Needing signal in the aisle.** Only looking up a product that isn't cached, and
  finding swaps, may use the network. Both fail with a plain message and a way forward.
- **Slowing the user down.** Ticking an item takes one tap plus an optional price.

## Constraints

- Kotlin, Jetpack Compose, Material 3. minSdk 26. Single activity.
- `:core` is a pure Kotlin/JVM module with all decision logic and no Android imports.
  `:app` holds storage, camera, network and UI.
- Text and barcode recognition use the bundled ML Kit models, so they work offline from
  first launch. Images are never stored or sent anywhere.
- Product data comes from Open Food Facts (ODbL; credit shown in the app). Limits:
  15 product reads/min and 10 searches/min per user. User-Agent: `Aisle/<version> (Android)`.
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
- Header: store name, items left, amount in cart, limit, "about $X by checkout, before
  tax". The projection counts unticked items at their last known price and says how many
  have no price. Going over the limit is shown in words, not only colour.
- Ticking opens a number pad with the last price filled in: accept, change or skip.
- Adding an item suggests past items by prefix, most frequent first.
- "Finish trip" saves the order things were ticked, keeps unticked items for next time if
  the user wants, and starts a new trip.

### Walking order

- Learned from pairwise precedence between items across finished trips at that store,
  recent trips weighing more.
- An item never bought at this store is placed next to other items of its category when a
  category can be guessed; otherwise it goes last.
- With no history, items stay in the order they were added.
- Ticks made in a burst (someone ticking everything at the register) are ignored.

### Shelf scan

- Reads a tag's product name, price, package size, printed unit price and multi-buy offer
  ("2 for $5").
- Ranks by effective price per unit, comparing only like with like: weight, volume, count.
- Best value gets a star only when at least two comparable tags were read. Ties share it.
- A printed unit price that disagrees with price ÷ size lowers confidence and is shown.
- Member prices ("Member Price", "with Prime") are kept apart from the price anyone pays. They count
  toward ranking and totals only when the user has switched on "I have this store's card".
- "Add to cart" fills in the price of the matching list item, or adds a new one.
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
  ingredients text, analysis tags. A "free from" label never cancels a finding.
- NOTHING_FOUND requires an ingredients list in a language the checker supports.
- "Coconut milk", "peanut butter", "cocoa butter", "buckwheat", "nutmeg" and similar must
  not trigger the wrong allergen.
- Swaps come from the same category, are checked by the same rules, and only
  NOTHING_FOUND products are offered.
- With no diet set up, the screen says so and links to setup; it does not show a result.
- The first time a diet is set up, and on each result, the app says it can miss things and
  that the package label is what counts.

## Risks

- **Messy or handwritten tags.** Tested against real photos run through the real
  recognizer (Open Prices, a public collection of store photos with known prices); untested on
  a real store. Manual entry is always one tap away.
- **Gaps in product data.** Handled by UNKNOWN and by the label fallback.
