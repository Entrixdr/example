# Aisle

An Android app for use while walking around a supermarket. It is made for the UK and Ireland first: prices with VAT,
UK allergens, UK price tags and receipts, £ and €.

## What it does

- **Shopping list in walking order.** Tick things off as you go. The app learns the order you walk each shop in, and
  sorts the next list that way. It keeps a running total, says about how much you will pay at the till, and says so when
  you go over your limit.
- **Shelf scanner.** Point the camera at the price tags. The app ranks them by price per 100 g, 100 ml or item, and stars
  the best value. Put a product in the trolley or on the list with its price filled in.
- **Product check.** Scan a barcode to compare the product with your allergens, your diet and words you want to avoid. If the
  product is not in the list, photograph the ingredients instead.
- **Health and artificial ratings.** For each product: how healthy it is, how artificial it is, and why. Compare the
  products from this trip by either one.
- **Receipt check.** Photograph the receipt to see if anything rang up above the shelf price.
- **Store map.** A picture of each shop that fills in as you scan shelves and tick things off. If you turn on step tracking, your
  steps during a trip give the map its shape.
- **Find a product.** Someone asks where the cornflour is. Type a few letters and the app says the aisle, what stands next to it and
  when it was last seen there. It knows everyday words such as "loo roll", and needs neither a signal nor a shopping list.

## Map a shop and find things in it

1. On the Map tab, tap **Add shelves** and say which aisle you are in. Use the shop's own names: "Aisle 4", "Freezers", "Butcher".
2. Walk along the shelves with the camera about 30 cm from the labels. What was read shows in a list. Take back what is wrong, or
   put its name right. Barcodes work too, and anything the camera cannot read can be typed.
3. At the end of the aisle, tap **Next**. If the app thinks that you have walked on without saying so, it asks.
4. To find something, type it at the top of the Map tab. From the home screen, hold the app's icon and tap **Find a product**.

How sure an answer is shows in how it looks:

- **A solid sign with the aisle:** it was seen there.
- **"Close match":** nothing has that name, but this comes near.
- **"Was in":** it was not seen for six weeks, or that shelf was read again without it. It may have moved.
- **"Maybe", with a dashed edge:** a guess. Nobody has seen it, but things like it are there.

When something has gone, tap it and then **Not here any more**. When shelves were moved, walk along them again. **Aisles** on the Map
tab renames, arranges and removes aisles. Finishing a trip or changing shop never takes anything off a map. Deleting the shop does.

## What the ratings are based on

- **How healthy:** the Nutri-Score grade, A (best) to E (worst), from Open Food Facts, with the reasons: sugar, salt, saturated
  fat, fibre and protein.
- **How artificial:** the NOVA group from Open Food Facts (1 is not processed, 4 is highly processed) and the additives in
  the ingredients. If the group is missing but the ingredients clearly show factory-made additions, the rating says it
  is estimated.
- With too little data the app says "Can't rate". It does not guess.
- The two ratings are never mixed into one. "Artificial" is about how something is made, not a claim that it is harmful.

## Offline and private

About 95,000 UK and Irish products are built in, and text and barcodes are read on the phone. So the app works without signal.

- **Goes over the internet:** the barcode of a product that is not built in, or that could not be unpacked for lack of space,
  unless it was found in the last 30 days. It is sent to [Open Food Facts](https://world.openfoodfacts.org), at most 15 times a
  minute. Nothing about you goes with it.
- **Stays on the phone:** your list, prices, diet, trips, maps and steps. Pictures are read and then dropped, never saved
  or sent. There are no accounts, no adverts and no usage reports. The app never asks for your location.

## Limits

- **The diet check can miss things. The label on the packet is always what counts.** The app never says that a product is safe.
- Product data is written by volunteers. It has gaps and can be out of date. About a quarter of the built-in products
  have no ingredients, and as many have no Nutri-Score.
- Handwritten tags, glare and small print often do not read. You can always type the price.
- **The app only knows what it was shown.** If a product was moved and nobody has walked past it since, the app still names the old
  aisle, and sounds sure for up to six weeks.
- Not every label is read. From a distance most are not, so check the list as you walk and go closer, or scan the barcode or
  type the name.
- On the first walk through a shop the app cannot notice that you are in another aisle. Tap **Next** each time.
- A search can miss a word that customers use and labels do not. Then there is a guess or nothing, and you can add the product by hand.
- Finding products and adding shelves have been tested with made-up shops and photos of shelves, not yet in a real shop.
- The map is a sketch, not a floor plan. Its shape appears only when separate trips agree with each other. So far it has only been tested
  with simulated walks.
- The built-in products need about 60 MB of free space. On a phone with less, every barcode you check is
  looked up over the internet, unless it was found in the last 30 days.
- There is no backup. If you uninstall the app, your data is gone.

## Build

You need JDK 21 and the Android SDK (`ANDROID_HOME`, or `sdk.dir` in `local.properties`).

    ./gradlew :app:assembleDebug
    ./gradlew :core:test :app:testDebugUnitTest

`core/` holds all the decisions in plain Kotlin. `app/` holds storage, camera, network and screens.
`tools/build_products.py` makes the built-in product list.
The [design](docs/superpowers/specs/2026-12-25-aisle-shopping-app-design.md) says what each part should do and why.

### A version to install

Make a key once and keep it safe, with its password. Android only accepts an update that is signed with the same key. If you
lose it, the app has to be uninstalled first, and its data goes with it.

    keytool -genkeypair -keystore aisle.keystore -alias aisle -keyalg RSA -keysize 4096 -validity 10957 -dname CN=Aisle

Say where the key is with environment variables, or with Gradle properties of the same names in
`~/.gradle/gradle.properties`. Never put them in this repository.

    export AISLE_KEYSTORE=/path/to/aisle.keystore
    export AISLE_KEYSTORE_PASSWORD=...
    export AISLE_KEY_ALIAS=aisle
    export AISLE_KEY_PASSWORD=...
    ./gradlew :app:assembleRelease -PaisleAbis=arm64-v8a,armeabi-v7a

The result is one file, `app/build/outputs/apk/release/app-release.apk`. It fits 32-bit and 64-bit ARM phones, which is nearly
all of them, with Android 8 or later. With `arm64-v8a` alone it is smaller, but a phone that runs 32-bit Android refuses it. Add
`x86_64` for the emulator. Without a key the build still works, but the result is unsigned and cannot be installed.

For every new version, raise `versionCode` in `app/build.gradle.kts`. That is also what makes the phone unpack a new product list.
When a table in `data/db/Entities.kt` changes, also raise the version in `AisleDatabase` and write a migration, or the app cannot
open the list that is already on the phone.

## Credits and licences

- **Product data:** contains information from [Open Food Facts](https://world.openfoodfacts.org), made available here under the
  [Open Database License](https://opendatacommons.org/licenses/odbl/1-0/) (ODbL). The built-in list,
  `app/src/main/assets/products.bin`, was made from it and is under the same licence.
- **Font:** Barlow Condensed, Copyright 2017 The Barlow Project Authors, under the
  [SIL Open Font License](app/src/main/assets/licenses/BarlowCondensed-OFL.txt).
- **Software:** AndroidX, Kotlin, OkHttp, Google ML Kit and others. The [full list](app/src/main/assets/licenses/Software.txt) is
  also in the app, under Settings.
