package app.aisle.ui.check

import android.Manifest
import android.app.Application
import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.core.diet.Allergen
import app.aisle.core.diet.Diet
import app.aisle.core.diet.DietProfile
import app.aisle.core.quality.RankBy
import app.aisle.ui.check.Samples.bare
import app.aisle.ui.check.Samples.chocolateBiscuits
import app.aisle.ui.check.Samples.item
import app.aisle.ui.check.Samples.label
import app.aisle.ui.check.Samples.oatBiscuits
import app.aisle.ui.check.Samples.porridge
import app.aisle.ui.check.Samples.rated
import app.aisle.ui.check.Samples.result
import app.aisle.ui.check.Samples.sweets
import app.aisle.ui.list.BetweenBars
import app.aisle.ui.list.LargeText
import app.aisle.ui.list.LargeTextRule
import app.aisle.ui.list.ON_ITS_SIDE
import app.aisle.ui.list.PHONE
import app.aisle.ui.list.SMALL_PHONE
import app.aisle.ui.list.shoot
import app.aisle.ui.theme.AisleTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE, application = Application::class)
class CheckScreenshots {
    @get:Rule(order = 0) val largeText = LargeTextRule()
    @get:Rule(order = 1) val compose = createComposeRule()

    @Before
    fun allowCamera() = shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(Manifest.permission.CAMERA)

    private fun show(state: CheckState, dark: Boolean = false, typed: TypedBarcode = TypedBarcode(), modifier: Modifier = Modifier) = compose.setContent {
        AisleTheme(dark) {
            Surface(color = MaterialTheme.colorScheme.background) { CheckContent(state, typed, FakeCamera(), CheckActions(), modifier) }
        }
    }

    private fun show(view: CheckView, dark: Boolean = false, typed: TypedBarcode = TypedBarcode(), modifier: Modifier = Modifier) =
        show(CheckState(view), dark, typed, modifier)

    private fun shootWith(name: String, text: String) {
        compose.onAllNodesWithText(text, substring = true).onFirst().assertIsDisplayed()
        shoot("check_$name")
    }

    private fun scrollTo(text: String) = compose.onAllNodesWithText(text, substring = true).onFirst().performScrollTo()

    private val everything = DietProfile(
        setOf(Allergen.MILK, Allergen.TREE_NUTS, Allergen.EGGS, Allergen.SOY, Allergen.GLUTEN), setOf(Diet.VEGAN), setOf("palm oil"),
    )
    private val longName = chocolateBiscuits.copy(
        name = "Deliciously thick milk chocolate digestive biscuits with caramel and hazelnut pieces",
        brand = "The Old Bakery at the Harbour", quantityText = "2 x 266 g",
    )
    private val comparison = CheckView.Compare(
        RankBy.HEALTHIEST,
        listOf(porridge, oatBiscuits, sweets).mapIndexed { i, p -> ComparedProduct(i + 1L, rated(p)) },
        listOf(ComparedProduct(7, rated(bare))),
        listOf(ComparedProduct(8, rated(sweets.copy(name = "Sour chews", tracesTags = setOf("en:milk"))))),
        listOf(ComparedProduct(9, rated(chocolateBiscuits)), ComparedProduct(10, rated(label.copy(ingredientsText = "Pork, skimmed MILK powder, salt.")))),
    )

    @Test fun `scan`() {
        show(CheckView.Scan(checked = 3))
        shootWith("scan", "Hold the barcode")
    }

    @Test fun `scan the first`() {
        show(CheckView.Scan(checked = 0), dark = true)
        shootWith("scan_first_dark", "Hold the barcode")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `scan, small phone, large letters`() {
        show(CheckView.Scan(checked = 12))
        shootWith("scan_large", "Hold the barcode")
    }

    @Test fun `scan without the camera`() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).denyPermissions(Manifest.permission.CAMERA)
        show(CheckView.Scan(checked = 0))
        shootWith("scan_not_allowed", "Allow camera")
    }

    @Test fun `typing`() {
        show(CheckView.Scan(0, isTyping = true), typed = TypedBarcode("5000168198492", "One of the digits must be wrong. Compare them with the packet."))
        shootWith("typing", "One of the digits")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `typing, small phone, large letters`() {
        show(CheckView.Scan(0, isTyping = true), dark = true, typed = TypedBarcode("50001"))
        shootWith("typing_large_dark", "Type the barcode")
    }

    @Test fun `conflict`() {
        show(result(chocolateBiscuits, swaps = listOf(oatBiscuits)))
        shootWith("conflict", "Contains milk")
    }

    @Test fun `conflict, dark`() {
        show(result(chocolateBiscuits, swaps = listOf(oatBiscuits)), dark = true)
        shootWith("conflict_dark", "Contains milk")
    }

    @Test fun `conflict, further down`() {
        show(result(chocolateBiscuits, swaps = listOf(oatBiscuits, porridge), others = 2))
        scrollTo("Oaty biscuits")
        shootWith("conflict_down", "Oaty biscuits")
    }

    @Test fun `many findings`() {
        show(result(longName, profile = everything))
        shootWith("many_findings", "Contains milk")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `conflict, small phone, large letters`() {
        show(result(longName, swaps = listOf(oatBiscuits)))
        shootWith("conflict_large", "Deliciously thick")
        scrollTo("How healthy")
        shoot("check_conflict_large_2")
        scrollTo("Highly processed")
        shoot("check_conflict_large_3")
        scrollTo("Oaty biscuits")
        shoot("check_conflict_large_4")
    }

    @Test fun `artificial`() {
        show(result(sweets, profile = null))
        shootWith("no_diet", "No allergens or diet set up")
        compose.onNode(hasText("other additives", substring = true)).performScrollTo().performClick()
        compose.onNode(hasText("What does this mean?")).performScrollTo().performClick()
        compose.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        shoot("check_artificial")
    }

    @Test fun `the ratings have none of the colours of a diet result`() {
        var colours = emptySet<Color>()
        compose.setContent {
            AisleTheme(dark = false) {
                // White is also the colour of the page's own buttons.
                colours = AisleTheme.colors.run { listOf(conflict, mayContain, unknown, nothingFound) }.flatMap { listOf(it.container, it.content) }.toSet() - Color.White
                Surface(color = MaterialTheme.colorScheme.background) { CheckContent(result(porridge, profile = null), TypedBarcode(), FakeCamera(), CheckActions()) }
            }
        }
        for (text in listOf("How healthy", "What does this mean?")) {
            scrollTo(text)
            shootWith("ratings_ink", text)
            val picture = BitmapFactory.decodeFile("build/shots/check_ratings_ink.png")
            val seen = IntArray(picture.width * picture.height).also { picture.getPixels(it, 0, picture.width, 0, 0, picture.width, picture.height) }.toSet()
            assertEquals(emptyList<Color>(), colours.filter { it.toArgb() in seen })
        }
    }

    @Test fun `nothing found`() {
        show(result(porridge))
        shootWith("nothing_found", "Nothing found, check the label")
    }

    @Test fun `nothing found, dark, in the trolley`() {
        show(result(oatBiscuits, listed = item("Oaty biscuits", 2, picked = true)).copy(notice = CheckNotice.Added("2 in the trolley", UndoAdd.Remove(1))), dark = true)
        shootWith("nothing_found_dark", "2 in the trolley")
    }

    @Test fun `little data`() {
        show(result(bare))
        shootWith("unknown", "Can’t tell")
    }

    @Test fun `label`() {
        show(result(label))
        shootWith("label", "Read from your photo")
    }

    @Test fun `naming`() {
        show(result(label, naming = Naming.ADD_TO_TROLLEY))
        shootWith("naming", "Name this product")
    }

    @Test fun `label camera`() {
        show(CheckView.Label("Wheaten bread"))
        shootWith("label_camera", "Fill the frame")
    }

    @Test fun `label being read`() {
        compose.mainClock.autoAdvance = false
        show(CheckView.Label("Wheaten bread", isReading = true))
        compose.mainClock.advanceTimeBy(1_000)
        shootWith("label_reading", "Reading the label")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `label camera with a problem, small phone, large letters`() {
        show(CheckView.Label(null, problem = LabelProblem.NO_LIST), dark = true)
        shootWith("label_camera_large_dark", "No ingredients list found")
    }

    @Test fun `no signal`() {
        show(CheckView.NoResult("5000168198491", Trouble.NO_SIGNAL))
        shootWith("no_signal", "No signal")
    }

    @Test fun `packed in the shop, dark`() {
        show(CheckView.NoResult("2012345004201", Trouble.PACKED_IN_SHOP), dark = true)
        shootWith("packed_dark", "Packed in the shop")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `server trouble, small phone, large letters`() {
        show(CheckView.NoResult("5000168198491", Trouble.SERVER))
        shootWith("server_large", "The product list is not answering")
    }

    @Test fun `looking up`() {
        show(CheckView.LookingUp("5000168198491"))
        compose.mainClock.advanceTimeBy(1_000)
        shootWith("looking_up", "Looking it up")
    }

    @Test fun `compare`() {
        show(comparison)
        shootWith("compare_list", "Porridge oats")
    }

    @Test fun `compare nothing`() {
        show(CheckView.Compare(RankBy.HEALTHIEST, emptyList(), emptyList(), emptyList(), emptyList()))
        shootWith("compare_empty", "Nothing to compare")
    }

    @Test fun `compare by how artificial, dark`() {
        show(comparison.copy(by = RankBy.LEAST_ARTIFICIAL), dark = true)
        compose.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        shootWith("compare_dark_down", "Does not suit your diet")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `compare, small phone, large letters`() {
        show(comparison)
        shootWith("compare_list_large", "Porridge oats")
    }

    /** Measured on the picture, some way in from the left, where nothing but the frame is white. */
    private fun frameHeight(name: String): Float {
        val picture = BitmapFactory.decodeFile("build/shots/check_$name.png")
        val lines = (0 until picture.height).filter { picture.getPixel(picture.width * 3 / 20, it) == Color.White.toArgb() }
        return (lines.last() - lines.first()) / ApplicationProvider.getApplicationContext<Application>().resources.displayMetrics.density
    }

    @Config(qualifiers = ON_ITS_SIDE)
    @LargeText
    @Test fun `scan on its side, large letters, with room for a barcode in the frame`() {
        show(CheckView.Scan(checked = 3), dark = true, modifier = BetweenBars)
        shootWith("scan_side_large_dark", "Hold the barcode")
        assertTrue("${frameHeight("scan_side_large_dark")} dp", frameHeight("scan_side_large_dark") > 100)
    }

    @Config(qualifiers = ON_ITS_SIDE)
    @Test fun `label camera on its side`() {
        show(CheckView.Label("Wheaten bread"), modifier = BetweenBars)
        shootWith("label_camera_side", "Fill the frame")
    }

    @Config(qualifiers = "w592dp-h336dp-land-xhdpi")
    @Test fun `little data, small phone on its side`() {
        show(result(bare, listed = item("Wheaten bread")), modifier = Modifier.padding(bottom = 80.dp))
        shootWith("unknown_side_small", "Can’t tell")
    }

    @Config(qualifiers = "w592dp-h336dp-land-xhdpi")
    @LargeText
    @Test fun `compare on its side, small phone, large letters`() {
        show(comparison, modifier = Modifier.padding(bottom = 80.dp))
        shootWith("compare_side_small_large", "Porridge oats")
    }

    @Config(qualifiers = ON_ITS_SIDE)
    @Test fun `compare on its side`() {
        show(comparison, modifier = BetweenBars)
        shootWith("compare_side", "Porridge oats")
    }

    @Config(qualifiers = ON_ITS_SIDE)
    @LargeText
    @Test fun `compare on its side, large letters, dark`() {
        show(comparison, dark = true, modifier = BetweenBars)
        shootWith("compare_side_large_dark", "Porridge oats")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Oaty biscuits"))
        compose.onNode(hasText("Oaty biscuits")).run { assertEquals(getUnclippedBoundsInRoot(), getBoundsInRoot()) }
        shoot("check_compare_side_large_dark_2")
    }

    @LargeText
    @Test fun `with large letters the buttons under a result are of one height`() {
        show(result(porridge))
        shootWith("nothing_found_large", "Porridge oats")
        val (next, add) = listOf("Scan next", "Add to trolley").map { compose.onNode(hasText(it) and hasClickAction()).getBoundsInRoot() }
        assertEquals(next.top to next.bottom, add.top to add.bottom)
    }
}
