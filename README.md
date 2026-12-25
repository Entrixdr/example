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
