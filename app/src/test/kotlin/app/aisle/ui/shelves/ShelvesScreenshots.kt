package app.aisle.ui.shelves

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.ui.list.LargeText
import app.aisle.ui.list.LargeTextRule
import app.aisle.ui.list.PHONE
import app.aisle.ui.list.SMALL_PHONE
import app.aisle.ui.list.shoot
import app.aisle.ui.shelf.CameraControls
import app.aisle.ui.shelf.FakeShelf
import app.aisle.ui.shelf.jamShelf
import app.aisle.ui.theme.AisleTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE, application = Application::class)
class ShelvesScreenshots {
    @get:Rule(order = 0) val largeText = LargeTextRule()
    @get:Rule(order = 1) val compose = createComposeRule()

    private val taps = Taps()

    private fun show(state: ShelvesState, dark: Boolean = false, camera: CameraControls? = CameraControls(false, {}, {})) = compose.setContent {
        AisleTheme(dark) {
            Surface(color = MaterialTheme.colorScheme.background) { ShelvesContent(state, taps, taps, camera, {}) { FakeShelf(jamShelf()) } }
        }
    }

    private fun picture(name: String, state: ShelvesState, dark: Boolean = false, camera: CameraControls? = CameraControls(false, {}, {})) {
        show(state, dark, camera)
        compose.waitForIdle()
        shoot("shelves_$name")
    }

    private val whichAisle = Walk.start.copy(page = ShelvesPage.WHICH_AISLE, aisle = Walk.start.aisle.copy(aisle = null, next = "Aisle 6"))

    @Test fun `which shop`() = picture("shop", ShelvesState(ShelvesPage.WHICH_SHOP))
    @Test fun `which aisle`() = picture("aisle", whichAisle)
    @Test fun `which aisle, the first one`() =
        picture("aisle_first", whichAisle.copy(aisle = whichAisle.aisle.copy(aisles = emptyList(), next = "Aisle 1")))
    @LargeText @Config(qualifiers = SMALL_PHONE)
    @Test fun `which aisle, large, dark`() = picture("aisle_large_dark", whichAisle, dark = true)
    @Config(qualifiers = LYING)
    @Test fun `which aisle, turned`() = picture("aisle_turned", whichAisle)

    @Test fun `the start`() = picture("start", Walk.start)
    @Test fun `halfway`() = picture("halfway", Walk.halfway)
    @Test fun `halfway, dark`() = picture("halfway_dark", Walk.halfway, dark = true)
    @LargeText @Config(qualifiers = SMALL_PHONE)
    @Test fun `halfway, large`() = picture("halfway_large", Walk.halfway)
    @LargeText @Config(qualifiers = SMALL_PHONE)
    @Test fun `the start, large, dark`() = picture("start_large_dark", Walk.start.copy(hint = ShelvesHint.TRY_PHOTO), dark = true)
    @Config(qualifiers = LYING)
    @Test fun `halfway, turned`() = picture("halfway_turned", Walk.halfway)
    @LargeText @Config(qualifiers = LYING_SMALL)
    @Test fun `halfway, turned, large, dark`() = picture("halfway_turned_large_dark", Walk.halfway, dark = true)

    @Test fun `walked on`() = picture("question", Walk.walkedOn)
    @LargeText @Config(qualifiers = SMALL_PHONE)
    @Test fun `walked on, large, dark`() = picture("question_large_dark", Walk.walkedOn, dark = true)
    @Config(qualifiers = LYING)
    @Test fun `walked on, turned`() = picture("question_turned", Walk.walkedOn)
    @Test fun `the wrong aisle`() = picture("together", Walk.halfway.copy(together = Together(3, "Aisle 3", "Aisle 4")))
    @Test fun `lookups`() = picture("lookups", Walk.lookUps)
    @LargeText @Config(qualifiers = SMALL_PHONE)
    @Test fun `lookups, large`() = picture("lookups_large", Walk.lookUps)
    @Test fun `full`() = picture("full", Walk.halfway.copy(isFull = true))
    @Test fun `full, dark`() = picture("full_dark", Walk.halfway.copy(isFull = true), dark = true)
    @Test fun `without an aisle`() = picture("no_aisle", Walk.withoutAisle)
    @Test fun `reading a photo`() = picture("photo", Walk.halfway.copy(photo = ImageBitmap(10, 10)))
    @Test fun `no camera`() = picture("camera_failed", Walk.start, camera = CameraControls(false, null, {}, hasFailed = true))

    @Test fun `typing only`() = picture("typing_only", Walk.halfway.copy(isTypingOnly = true), camera = null)
    @LargeText @Config(qualifiers = SMALL_PHONE)
    @Test fun `typing only, large, dark`() = picture("typing_only_large_dark", Walk.start.copy(isTypingOnly = true), dark = true, camera = null)

    @Test fun `typing a product`() = picture("type", Walk.halfway.copy(sheet = ShelvesSheet.Type("Cornflour")))
    @LargeText @Config(qualifiers = SMALL_PHONE)
    @Test fun `typing a product, large, dark`() = picture("type_large_dark", Walk.halfway.copy(sheet = ShelvesSheet.Type("Cornflour")), dark = true)
    @Test fun `putting a name right`() =
        picture("change_name", Walk.halfway.copy(sheet = ShelvesSheet.ChangeName("a", 2, "Homemade Style Self Raising Flour with Baking Powder")))
    @Test fun `naming a barcode, dark`() = picture("name_barcode_dark", Walk.halfway.copy(sheet = ShelvesSheet.NameBarcode("4006381333931")), dark = true)
    @Test fun `picking another aisle`() = picture("other_aisle", Walk.halfway.copy(aisle = Walk.halfway.aisle.copy(isOpen = true)))

    private companion object {
        const val LYING = "w891dp-h411dp-land-420dpi"
        const val LYING_SMALL = "w640dp-h320dp-land-xhdpi"
    }
}
