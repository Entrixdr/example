package app.aisle.ui.check

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.core.OcrLine
import app.aisle.core.diet.Allergen
import app.aisle.core.diet.DietChecker
import app.aisle.core.diet.DietProfile
import app.aisle.core.diet.FactsSource
import app.aisle.core.diet.Nutrition
import app.aisle.core.diet.ProductFacts
import app.aisle.core.quality.ProductRater
import app.aisle.core.quality.RatedProduct
import app.aisle.data.ListItem
import app.aisle.data.ProductRepository
import app.aisle.data.ProductResult
import app.aisle.data.Settings
import app.aisle.data.SettingsRepository
import app.aisle.data.keyOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal object Samples {
    val milkAndNuts = DietProfile(allergens = setOf(Allergen.MILK, Allergen.TREE_NUTS, Allergen.EGGS))

    val chocolateBiscuits = ProductFacts(
        "5000168001234", "Milk chocolate digestives", "McVitie’s", "266 g",
        ingredientsText = "Milk chocolate (30%) (sugar, cocoa butter, cocoa mass, dried skimmed _milk_, dried whey (_milk_), butter oil " +
            "(_milk_), vegetable fats (palm, shea), emulsifiers (_soya_ lecithin, E476), natural vanilla flavouring), flour (_wheat_ flour, " +
            "calcium, iron, niacin, thiamin), vegetable oil (palm), wholemeal _wheat_ flour, sugar, glucose-fructose syrup, raising agents " +
            "(sodium bicarbonate, malic acid, ammonium bicarbonate), salt. May contain _nuts_.",
        ingredientsLanguage = "en", categoryTags = listOf("en:snacks", "en:biscuits-and-cakes", "en:biscuits", "en:chocolate-biscuits"),
        nutriScore = 'e', novaGroup = 4, additiveTags = setOf("en:e322", "en:e476", "en:e500", "en:e503", "en:e296"),
        nutrition = Nutrition(sugars = 29.5, salt = 0.9, saturatedFat = 12.0, fiber = 3.0, protein = 6.7),
    )
    val oatBiscuits = ProductFacts(
        "5000168005294", "Oaty biscuits", "Nairn’s", "160 g",
        ingredientsText = "Wholegrain oats (81%), sugar, vegetable oil (sustainable palm fruit, rapeseed), raising agents (sodium bicarbonate, " +
            "ammonium carbonate), partially inverted sugar syrup, sea salt.",
        ingredientsLanguage = "en", categoryTags = listOf("en:snacks", "en:biscuits-and-cakes", "en:biscuits"),
        nutriScore = 'c', novaGroup = 3, nutrition = Nutrition(17.0, 0.6, 3.9, 8.2, 8.9),
    )
    val sweets = ProductFacts(
        "5000159461122", "Fruit chews", "Skittles", "152 g",
        ingredientsText = "Sugar, glucose syrup, palm fat, citric acid, malic acid, modified starch, flavourings, dextrin, maltodextrin, " +
            "colours (Allura Red, Tartrazine, E133), acidity regulator (E331), sweetener (aspartame), glazing agent (E903).",
        ingredientsLanguage = "en", categoryTags = listOf("en:snacks", "en:sweet-snacks", "en:confectioneries"),
        nutriScore = 'e', novaGroup = 4, nutrition = Nutrition(89.0, 0.02, 2.5, 0.0, 0.0),
    )
    val porridge = ProductFacts(
        "5010029000016", "Porridge oats", "White’s", "1 kg", ingredientsText = "100% rolled oats.", ingredientsLanguage = "en",
        categoryTags = listOf("en:cereals", "en:porridge"), nutriScore = 'a', novaGroup = 1, nutrition = Nutrition(1.0, 0.0, 1.5, 9.0, 11.0),
    )
    val bare = ProductFacts("5391516590012", "Wheaten bread", "Irwin’s", "400 g")
    val label = ProductFacts(
        null, "", ingredientsText = "Pork (72%), water, rusk (WHEAT flour, salt), potato starch, spices, preservative (sodium metabisulphite), " +
            "stabiliser (E451), beef casing. Allergens: see ingredients in CAPITALS.",
        source = FactsSource.LABEL_PHOTO,
    )

    fun rated(facts: ProductFacts, profile: DietProfile? = milkAndNuts) =
        RatedProduct(facts, ProductRater.rate(facts), profile?.let { DietChecker.check(it, facts) })

    fun result(
        facts: ProductFacts,
        profile: DietProfile? = milkAndNuts,
        swaps: List<ProductFacts>? = null,
        listed: ListItem? = null,
        naming: Naming? = null,
        others: Int = 0,
    ): CheckState {
        val product = rated(facts, profile)
        return CheckState(
            CheckView.Result(
                id = 1, product = product, diet = product.diet?.inWords(),
                swaps = swaps?.let { Swaps.Found(it.map { swap -> rated(swap, profile) }) } ?: Swaps.NotNeeded,
                source = sourceOf(facts, 1_798_156_800_000, 1_803_000_000_000), listed = listed, naming = naming, others = others,
            ),
            hasBack = true,
        )
    }

    fun item(name: String, quantity: Int = 1, picked: Boolean = false) =
        ListItem(1, name, keyOf(name), quantity, null, null, false, if (picked) 1 else null, 1, null)

    /** Lines one below the other, as on the back of a packet. */
    fun frame(vararg lines: String) = OcrFrame(
        1_000, 1_000, lines.mapIndexed { i, text -> OcrLine(text, OcrBox(50, 100 + i * 50, 50 + text.length * 14, 140 + i * 50)) },
    )
}

/** Shows a barcode drawn on a packet, and gives out what the test holds up to it. */
internal class FakeCamera : CheckCamera {
    private var onBarcodes: ((List<String>) -> Unit)? = null
    private var photo = CompletableDeferred<OcrFrame>()
    val isReading get() = onBarcodes != null
    override var torchIsOn by mutableStateOf(false)
    override var hasFailed by mutableStateOf(false)

    override fun setTorch(on: Boolean) {
        torchIsOn = on
    }

    fun see(vararg codes: String) {
        onBarcodes?.invoke(codes.toList())
    }

    fun give(frame: OcrFrame) {
        photo.complete(frame)
    }

    fun fail() {
        photo.completeExceptionally(IllegalStateException("no picture"))
    }

    override suspend fun readText(): OcrFrame = try {
        photo.await()
    } finally {
        photo = CompletableDeferred()
    }

    @Composable
    override fun View(modifier: Modifier, onBarcodes: ((List<String>) -> Unit)?) {
        this.onBarcodes = onBarcodes
        Canvas(modifier) {
            drawRect(Color(0xFFB9A88C))
            drawRect(Color(0xFFF7F4EC), Offset(size.width * 0.2f, size.height * 0.36f), Size(size.width * 0.6f, size.height * 0.28f))
            var x = size.width * 0.26f
            for ((i, width) in "3112231213122113312132113121".withIndex()) {
                val w = (width - '0') * size.width * 0.0084f
                if (i % 2 == 0) drawRect(Color.Black, Offset(x, size.height * 0.4f), Size(w, size.height * 0.19f))
                x += w
            }
        }
    }
}

internal class FakeProducts : ProductRepository {
    val listed = mutableMapOf<String, ProductResult>()
    val alike = mutableListOf<ProductFacts>()
    val asked = mutableListOf<String>()
    var gate: CompletableDeferred<Unit>? = null

    fun list(vararg facts: ProductFacts) {
        for (f in facts) listed[f.barcode!!] = ProductResult.Found(f, 500, fromCache = true)
    }

    override suspend fun lookup(barcode: String): ProductResult {
        asked += barcode
        gate?.await()
        return listed[barcode] ?: ProductResult.NotFound
    }

    override suspend fun swapCandidates(facts: ProductFacts, suits: (ProductFacts) -> Boolean): List<ProductFacts> = alike.filter(suits)
}

internal class FakeSettings(profile: DietProfile = DietProfile()) : SettingsRepository {
    override val settings = MutableStateFlow(Settings(profile))
    override suspend fun setProfile(p: DietProfile) = settings.update { it.copy(profile = p) }
    override suspend fun setLimit(cents: Long?) = Unit
    override suspend fun setCurrencySymbol(s: String) = Unit
    override suspend fun setDietNoticeSeen() = Unit
    override suspend fun setStepTracking(on: Boolean) = Unit
}
