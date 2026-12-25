# example

**Aisle** is an Android app for use while walking around a grocery store.

- A shopping list that learns the order you walk each store
- A running total, checked against your spending limit
- Point the camera at a shelf to see which package is the best value
- Scan a product to check it against your allergens, diet and words to avoid
- Photograph the receipt to see if anything rang up above the shelf price

Everything stays on your phone. The only thing that uses the internet is looking up a product
in [Open Food Facts](https://world.openfoodfacts.org) (data under the ODbL).

**The diet check can miss things. The package label is always what counts.**

## Build

Needs JDK 21 and the Android SDK (`ANDROID_HOME`, or `sdk.dir` in `local.properties`).

    ./gradlew :app:assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
    ./gradlew :core:test :app:testDebugUnitTest

`core/` has all the decision logic in plain Kotlin. `app/` has storage, camera, network and screens.
See the [design](docs/superpowers/specs/2026-12-25-aisle-shopping-app-design.md).
