package app.aisle.ui.shelf

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.core.map.Aisle
import app.aisle.core.MultiBuy
import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.core.PackSize
import app.aisle.core.SizeUnit
import app.aisle.core.UnitPrice
import app.aisle.core.shelf.ReadQuality
import app.aisle.core.shelf.ShelfTag
import app.aisle.core.shelf.ShelfTagParser
import app.aisle.ui.aisles.AisleActions
import app.aisle.ui.aisles.AisleChoice
import app.aisle.ui.theme.AisleTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h781dp-420dpi", application = android.app.Application::class)
class ShelfContentTest {
    @get:Rule val compose = createComposeRule()

    private val done = mutableListOf<String>()
    private val actions = object : ShelfActions {
        override fun hold() { done += "hold" }
        override fun scanAgain() { done += "scan again" }
        override fun backToLive() { done += "live" }
        override fun choose(mark: String) { done += "choose $mark" }
        override fun dismissChoice() { done += "dismiss" }
        override fun editName() { done += "edit name" }
        override fun editPrice() { done += "edit price" }
        override fun setName(name: String) { done += "name $name" }
        override fun setPrice(price: String) { done += "price $price" }
        override fun pickAnother() { done += "another" }
        override fun showWholeList() { done += "whole list" }
        override fun addToTrolley(itemId: Long?) { done += "trolley $itemId" }
        override fun addToList() { done += "list" }
        override fun undoAdding() { done += "undo" }
        override fun forgetAdded(id: Int) { done += "forget $id" }
        override fun notSavedSeen() { done += "not saved" }
    }

    private var aisle by mutableStateOf(AisleChoice())
    private val aisleActions = object : AisleActions {
        override fun open() { done += "aisles" }
        override fun close() { done += "close aisles" }
        override fun choose(aisle: Aisle) { done += "to ${aisle.name}" }
        override fun goTo(name: String) { done += "to $name" }
        override fun leaveOut() { done += "leave out" }
        override fun movedOn() { done += "moved on" }
        override fun stillHere() { done += "still here" }
    }

    private fun tag(name: String, cents: Long, grams: Int?, at: Int = 0, quality: ReadQuality = ReadQuality.GOOD, offer: MultiBuy? = null, member: Long? = null, unit: SizeUnit = SizeUnit.G) =
        ShelfTag(name, cents, grams?.let { PackSize(it.toDouble(), unit) }, null, offer, OcrBox(40 + at % 3 * 380, 60 + at / 3 * 260, 340 + at % 3 * 380, 220 + at / 3 * 260), quality, member)

    /** Two metres of cereal with everything that can go wrong. */
    private val busy = listOf(
        tag("Oat Crunchy Granola with Raisins, Almonds & Honey", 230, 500, 0),
        tag("Corn Flakes", 189, 720, 1, ReadQuality.DOUBTFUL),
        tag("Wheat Biscuits", 325, 860, 2, offer = MultiBuy(2, 550)),
        tag("Fruit & Fibre", 279, 500, 3, member = 215),
        tag("Porridge Oats", 145, 1000, 4),
        tag("Hazelnut Muesli", 450, 750, 5, ReadQuality.DOUBTFUL),
        tag("Oat Drink", 180, 1000, 6, unit = SizeUnit.ML),
        tag("", 250, null, 7, ReadQuality.DOUBTFUL),
        tag("Turkey Fillet", 4279, null, 8),
    )
    private val frame = jamShelf()

    private fun live(tags: List<ShelfTag> = ShelfTagParser.parse(frame), hasCard: Boolean = false): ShelfState = readingOf(tags, hasCard).let { r ->
        ShelfState(results = r.results, outlines = r.outlines { Rect(it.left * 0.9f, it.top + 200f, it.right * 0.9f, it.bottom + 200f) }, help = null)
    }

    private lateinit var systemBack: OnBackPressedDispatcher

    private fun show(state: ShelfState, dark: Boolean = false, fontScale: Float = 1f, hasFailed: Boolean = false, content: (@Composable () -> Unit)? = null) = compose.setContent {
        systemBack = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
            AisleTheme(dark) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    if (content != null) content() else ShelfContent(state, actions, CameraControls(false, {}, { done += "photo" }, hasFailed), { done += "shop" }, aisle, aisleActions) { FakeShelf(frame) }
                }
            }
        }
    }

    private fun shoot(name: String) {
        compose.waitForIdle()
        shootScreen("shelf_$name")
    }

    private fun row(start: String) = compose.onNode(SemanticsMatcher("starts with $start") { node ->
        node.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription) { null }?.any { it.startsWith(start) } == true
    } and hasClickAction())

    @Test fun `something that could not be stored is said`() {
        show(live().copy(isNotSaved = true))
        compose.onNodeWithText("That was not saved").assertIsDisplayed()
        compose.onNodeWithText("OK").performClick()
        assertEquals(listOf("not saved"), done)
    }

    @Test fun `results read as one sentence each and open when tapped`() {
        show(live())
        compose.onNodeWithContentDescription("1: Raspberry Jam. Best value. £1.60. 35.2p per 100 g. 454 g").assertIsDisplayed().performClick()
        assertEquals(listOf("hold", "choose 1"), done)
        shoot("live")
    }

    @Test fun `dark`() {
        show(live(), dark = true)
        row("1: Raspberry").assertIsDisplayed()
        shoot("live_dark")
    }

    @Test fun `a tap on a tag in the picture opens it too`() {
        show(live())
        compose.onNodeWithContentDescription("Take a photo").assertIsDisplayed()
        val best = live().outlines.first { it.isBest }.box
        compose.onNode(SemanticsMatcher("root") { it.isRoot }).performTouchInput { down(best.center); up() }
        compose.mainClock.advanceTimeBy(500)
        assertEquals(listOf("choose 1"), done)
    }

    @Test fun `a doubtful price is never plain and says it may be cheaper`() {
        show(live(busy))
        row("1: Porridge Oats. Best value").assertIsDisplayed()
        compose.onNodeWithText("Compared by weight").assertIsDisplayed()
        shoot("busy")
    }

    @Test fun `without a best value it says which tag to check and asks for more`() {
        show(live(listOf(tag("Corn Flakes", 89, 720, 0, ReadQuality.DOUBTFUL), tag("Porridge Oats", 145, 1000, 1))))
        compose.onNodeWithContentDescription("1: Corn Flakes. looks like £0.89", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Check the tag: cheapest, if this is right", substring = true).assertIsDisplayed()
        row("2: Porridge Oats. £1.45").assertIsDisplayed()
        compose.onNodeWithText("It takes two or more clear tags to find the best value.").assertIsDisplayed()
        shoot("no_best")
    }

    @Test fun `the panel pulls up over the picture`() {
        show(live(busy.map { if (it.name == "Corn Flakes") it.copy(priceCents = 89) else it }))
        row("1: Corn Flakes. looks like £0.89").assertIsDisplayed()
        row("2: Porridge Oats. Best value we’re sure of").assertIsDisplayed()
        compose.onNode(hasContentDescription("9 prices. Best value we’re sure of: Porridge Oats")).assertIsDisplayed()
        compose.onNodeWithText("9 prices").performTouchInput { down(center); moveBy(Offset(0f, -900f)); up() }
        compose.waitForIdle()
        shoot("busy_pulled_up")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription("B: Turkey", substring = true))
        shoot("busy_pulled_up_end")
        row("B: Turkey Fillet. £42.79").assertIsDisplayed()
    }

    @Test @Config(qualifiers = "w320dp-h640dp-320dpi")
    fun `large text on a small phone`() {
        show(live(busy), fontScale = 1.6f)
        row("1: Porridge Oats").assertIsDisplayed()
        shoot("large_text")
    }

    @Test @Config(qualifiers = "w320dp-h640dp-320dpi")
    fun `large text while nothing is read`() {
        show(ShelfState(help = ShelfHelp.TRY_PHOTO), fontScale = 1.6f)
        shoot("large_text_try_photo")
        compose.onNodeWithText("Take a photo instead").performScrollTo().performClick()
        assertEquals(listOf("photo"), done)
    }

    @Test @Config(qualifiers = "w781dp-h411dp-land-420dpi")
    fun `a turned phone has the picture next to the list`() {
        show(live())
        row("3: Apricot").assertIsDisplayed()
        shoot("landscape")
    }

    /** The phone draws its clock in the colour that goes with the theme, which cannot be read on a dark or a pale picture. */
    private fun pictureStaysBelowTheClock(state: ShelfState, name: String, picture: SemanticsMatcher) {
        val clock = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 63, 0, 0)).build()
        show(state) {
            DeviceConfigurationOverride(DeviceConfigurationOverride.WindowInsets(clock)) {
                ShelfContent(state, actions, CameraControls(false, {}, {}), {}, aisle, aisleActions) { Box(Modifier.testTag("live")) { FakeShelf(frame) } }
            }
        }
        shoot("below_clock_$name")
        assertEquals(24f, compose.onNode(picture).getUnclippedBoundsInRoot().top.value, 0.5f)
    }

    @Test fun `the clock is not on the live picture`() = pictureStaysBelowTheClock(live(), "live", hasTestTag("live"))

    @Test @Config(qualifiers = "w781dp-h411dp-land-420dpi")
    fun `the clock is not on the live picture of a turned phone`() = pictureStaysBelowTheClock(live(), "landscape", hasTestTag("live"))

    @Test fun `the clock is not on a photo`() = pictureStaysBelowTheClock(
        ShelfState(ShelfMode.PHOTO, help = null, photo = ShelfPhoto(ImageBitmap(1200, 1000), PhotoStatus.FAILED)), "photo", hasContentDescription("Photo of the shelf"),
    )

    @Test fun `labels that cannot be read are said on the picture too`() {
        show(live().copy(resultsAreOld = true, outlines = emptyList(), help = ShelfHelp.TRY_PHOTO))
        compose.onNodeWithText("Can’t read these labels. Try a photo").assertIsDisplayed()
    }

    @Test fun `nothing read yet says what helps`() {
        show(ShelfState())
        compose.onNodeWithText("Move closer, about 30 cm from the labels", substring = true).assertIsDisplayed()
        shoot("empty")
    }

    @Test fun `after a while the photo is offered`() {
        show(ShelfState(help = ShelfHelp.TRY_PHOTO))
        shoot("try_photo")
        compose.onNodeWithText("Take a photo instead").assertIsDisplayed().performClick()
        assertEquals(listOf("photo"), done)
    }

    @Test fun `with an old list the advice is on the picture`() {
        show(live().copy(resultsAreOld = true, outlines = emptyList(), help = ShelfHelp.MOVE_CLOSER))
        compose.onNodeWithText("Last shelf").assertIsDisplayed()
        compose.onNodeWithText("Move closer, about 30 cm from the labels").assertIsDisplayed()
        shoot("old_list")
    }

    @Test fun `on hold it says so and scans again on request`() {
        show(live().copy(mode = ShelfMode.HELD, outlines = emptyList()))
        compose.onNodeWithText("On hold").assertIsDisplayed()
        shoot("held")
        compose.onNodeWithText("Scan again").performClick()
        assertEquals(listOf("scan again"), done)
    }

    @Test fun `a camera that does not open is explained`() {
        show(ShelfState(), hasFailed = true)
        compose.onNodeWithText("The camera did not open").assertIsDisplayed()
        compose.onNodeWithText("Close other apps that use it. Then leave this page and open it again.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Take a photo").assertDoesNotExist()
        shoot("camera_failed")
    }

    @Test fun `a photo shows its marks and the way back`() {
        val r = readingOf(ShelfTagParser.parse(frame), false)
        val image = ImageBitmap(frame.width, frame.height).also { b -> Canvas(b).let { c -> drawShelf(c, frame, 1f, 0f) } }
        show(ShelfState(ShelfMode.PHOTO, r.results, outlines = r.outlines { Rect(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat()) }, help = null, photo = ShelfPhoto(image, PhotoStatus.READ)))
        shoot("photo")
        val photo = compose.onNodeWithContentDescription("Photo of the shelf")
        photo.performTouchInput { 
            // On the middle tag.
            val tag = Offset(width * 0.45f, height * 0.25f)
            pinch(tag.copy(x = tag.x - 60), tag.copy(x = tag.x - 160), tag.copy(x = tag.x + 60), tag.copy(x = tag.x + 160))
         }
        shoot("photo_zoomed")
        compose.onNodeWithText("Back to live view").performClick()
        assertEquals(listOf("live"), done)
    }

    @Test fun `back leaves the photo, not the shelf`() {
        show(ShelfState(ShelfMode.PHOTO, help = null, photo = ShelfPhoto(ImageBitmap(1200, 1000), PhotoStatus.FAILED)))
        Espresso.pressBack()
        compose.waitForIdle()
        assertEquals(listOf("live"), done)
    }

    @Test fun `a photo being read and one that gave nothing`() {
        val image = ImageBitmap(1200, 1000)
        show(ShelfState(ShelfMode.PHOTO, help = null, photo = ShelfPhoto(image, PhotoStatus.FAILED)))
        compose.onNodeWithText("No prices could be read").assertIsDisplayed()
        shoot("photo_failed")
    }

    private val picked = Choice("Raspberry Jam", "1.60", isDoubtful = false)

    @Test fun `picking something on the list ticks it off`() {
        show(live().copy(mode = ShelfMode.HELD, choice = picked.copy(matches = ListMatches(same = ListOption(7, "Raspberry jam", 2)))))
        compose.onNodeWithText("Ticks off Raspberry jam × 2 on your list.").assertIsDisplayed()
        shoot("choice_on_list")
        compose.onNodeWithText("Add to trolley").performClick()
        compose.onNodeWithText("Save the price only").performClick()
        compose.onNodeWithText("It is something else").performClick()
        assertEquals(listOf("trolley 7", "list", "another"), done)
    }

    @Test fun `a price per kilo says so and asks for the one on the sticker`() {
        val potatoes = Choice("Rooster Potatoes", "", isDoubtful = false, soldPer = SizeUnit.KG, soldPerCents = 110, isEditingPrice = true)
        show(live().copy(mode = ShelfMode.HELD, choice = potatoes))
        compose.onNodeWithText("£1.10 per kg").assertIsDisplayed()
        compose.onNodeWithText("Price on the sticker").assertIsDisplayed()
        compose.onAllNodesWithText("Price for one").assertCountEquals(0)
        shoot("choice_per_kilo")
    }

    @Test fun `three for two is never shown in pounds`() {
        show(live().copy(mode = ShelfMode.HELD, choice = picked.copy(price = "2.00", offerQuantity = 3, offerCents = 400, paidFor = 2)))
        compose.onNodeWithText("Offer: 3 for 2").assertIsDisplayed()
        val tag = tag("Toothpaste", 200, 75, unit = SizeUnit.ML, offer = MultiBuy(3, 400)).copy(paidFor = 2)
        assertEquals("1: Toothpaste. £2.00. £1.78 per 100 ml. 75 ml, 3 for 2", spoken(readingOf(listOf(tag), false).results.rows.single(), "£"))
    }

    @Test fun `a row with a price per kilo says so`() {
        val tag = tag("Rooster Potatoes", 110, null).copy(printedUnitPrice = UnitPrice(110.0, SizeUnit.KG), soldPer = SizeUnit.KG)
        val large = tag.copy(size = PackSize(1.0, SizeUnit.KG))
        for (one in listOf(tag, large)) {
            assertEquals("1: Rooster Potatoes. £1.10. 11p per 100 g. Price per kg", spoken(readingOf(listOf(one), false).results.rows.single(), "£"))
        }
    }

    @Test fun `the back gesture returns to the live view first`() {
        var state by mutableStateOf(ShelfState(ShelfMode.PHOTO, help = null, photo = ShelfPhoto(ImageBitmap(1200, 1000), PhotoStatus.READ)))
        show(state) { ShelfContent(state, actions, CameraControls(false, {}, {}), {}, aisle, aisleActions) { FakeShelf(frame) } }
        compose.runOnIdle { systemBack.onBackPressed() }
        assertEquals(listOf("live"), done)
        state = live().copy(mode = ShelfMode.HELD)
        compose.runOnIdle { systemBack.onBackPressed() }
        assertEquals(listOf("live", "scan again"), done)
        state = live()
        compose.runOnIdle { assertFalse("the next one leaves", systemBack.hasEnabledCallbacks()) }
    }

    @Test fun `the back gesture lowers a panel that was pulled up`() {
        show(live(busy))
        compose.runOnIdle { assertFalse(systemBack.hasEnabledCallbacks()) }
        val low = row("1:").getUnclippedBoundsInRoot().top
        compose.onNodeWithText("9 prices").performTouchInput { down(center); moveBy(Offset(0f, -900f)); up() }
        compose.waitForIdle()
        assertTrue(row("1:").getUnclippedBoundsInRoot().top < low)
        compose.runOnIdle { systemBack.onBackPressed() }
        compose.waitForIdle()
        assertEquals(low, row("1:").getUnclippedBoundsInRoot().top)
        compose.runOnIdle { assertFalse("the next one leaves", systemBack.hasEnabledCallbacks()) }
    }

    private val unsure = picked.copy(
        name = "Oat Crunchy Granola with Raisins, Almonds & Honey", price = "2.30", isDoubtful = true, offerQuantity = 3, offerCents = 600,
        matches = ListMatches(likely = listOf(ListOption(1, "Granola", 1), ListOption(2, "Porridge oats", 1)), others = List(5) { ListOption(10L + it, "Thing $it", 1) }),
    )

    @Test fun `likely things on the list are one tap`() {
        show(live().copy(mode = ShelfMode.HELD, choice = unsure))
        compose.onNodeWithText("This may be misread. Check it against the tag.").assertIsDisplayed()
        shoot("choice_unsure")
        compose.onNodeWithText("Granola").performClick()
        compose.onNodeWithText("Show the rest of the list (5)").performScrollTo().performClick()
        compose.onNodeWithText("Add to trolley as new").performClick()
        assertEquals(listOf("trolley 1", "whole list", "trolley null"), done)
    }

    @Test fun `one more of what is in the trolley is called that`() {
        show(live().copy(mode = ShelfMode.HELD, choice = unsure.copy(isOneMore = true)))
        compose.onNodeWithText("Add to trolley as new").assertDoesNotExist()
        compose.onNodeWithText("Add one more to the trolley").performClick()
        assertEquals(listOf("trolley null"), done)
    }

    @Test fun `a name that is on the list already is explained`() {
        show(live().copy(mode = ShelfMode.HELD, choice = picked.copy(isAnother = true, isEditingName = true, nameIsTaken = true)))
        compose.onNodeWithText("This name is on your list already. Type another one.").assertIsDisplayed()
    }

    @Test fun `tags left out of the comparison are not all said to lack a size`() {
        show(live(listOf(tag("Butter", 230, 250), tag("Spread", 200, 500, 1), tag("Cream Cheese", 150, 200, 2, member = 150))))
        compose.onNodeWithText("The pack size or the price without a card could not be read on these tags.").assertIsDisplayed()
    }

    @Test fun `choice in the dark`() {
        show(live().copy(mode = ShelfMode.HELD, choice = unsure), dark = true)
        compose.onNodeWithText("Add to trolley as new").assertIsDisplayed()
        shoot("choice_dark")
    }

    @Test @Config(qualifiers = "w320dp-h640dp-320dpi")
    fun `choice in large text keeps the main action in reach`() {
        show(live().copy(mode = ShelfMode.HELD, choice = unsure), fontScale = 1.6f)
        compose.onNodeWithText("Add to trolley as new").assertIsDisplayed()
        shoot("choice_large_text")
    }

    @Test fun `name and price can be typed and wrong ones are explained`() {
        show(live().copy(choice = picked.copy(name = "", price = "1.x", isEditingName = true, isEditingPrice = true, nameIsMissing = true, priceIsUnreadable = true)))
        compose.onNodeWithText("Type a name first").assertIsDisplayed()
        compose.onNodeWithText("Type a price like 2.50").assertIsDisplayed()
        shoot("choice_typing")
        compose.onNode(hasText("1.x")).performTextReplacement("1.60")
        assertTrue("price 1.60" in done)
    }

    @Test fun `without a shop it asks for one`() {
        show(live().copy(choice = picked.copy(hasShop = false)))
        shoot("choice_no_shop")
        compose.onNodeWithText("Set up your shop").performClick()
        compose.onAllNodesWithText("Add to trolley").assertCountEquals(0)
        assertEquals(listOf("shop"), done)
    }

    @Test fun `after adding it shows the new total with undo, for a while`() {
        compose.mainClock.autoAdvance = false
        show(live(busy).copy(added = Added(4, "Porridge oats", AddedWhere.TROLLEY, 3140, 2)))
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("Trolley £31.40, 2 without a price").assertIsDisplayed()
        shoot("added")
        compose.onNodeWithText("Undo").performClick()
        compose.mainClock.advanceTimeBy(9_000)
        assertEquals(listOf("undo", "forget 4"), done)
    }

    // --- the aisle ---

    private val aisles = listOf(Aisle(1, "Aisle 4"), Aisle(2, "Aisle 5"), Aisle(3, "Freezers"))
    private val inAisle4 = AisleChoice(aisles[0], aisles, next = "Aisle 5", hasShop = true, isKnown = true)

    @Test fun `the aisle is on the picture and one tap from the others`() {
        aisle = inAisle4
        show(live())
        compose.onNodeWithContentDescription("You are in Aisle 4. Change the aisle").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf("aisles"), done)
        shoot("aisle")
        aisle = inAisle4.copy(isOpen = true)
        compose.onNodeWithText("Which aisle are you in?").assertIsDisplayed()
        shoot("aisle_choice")
        compose.onNodeWithText("Freezers").performClick()
        compose.onNodeWithText("Next: Aisle 5").performClick()
        assertEquals(listOf("aisles", "to Freezers", "to Aisle 5"), done)
    }

    @Test fun `without an aisle it asks for one, and without a shop it does not`() {
        show(ShelfState())
        compose.onNodeWithContentDescription("Which aisle?").assertDoesNotExist()
        aisle = AisleChoice(aisles = aisles, hasShop = true, isKnown = true)
        compose.onNodeWithContentDescription("Which aisle?").assertIsDisplayed()
        shoot("aisle_unknown")
    }

    @Test fun `it asks whether the user has walked on`() {
        aisle = inAisle4.copy(question = aisles[1])
        show(live(), dark = true)
        compose.onNodeWithText("Are you in Aisle 5 now?").assertIsDisplayed()
        shoot("aisle_question_dark")
        compose.onNodeWithText("Yes, Aisle 5").performClick()
        compose.onNodeWithText("No, still Aisle 4").performClick()
        assertEquals(listOf("moved on", "still here"), done)
    }

    @Test @Config(qualifiers = "w320dp-h640dp-320dpi")
    fun `the aisle and the advice both fit on a small phone with large text`() {
        aisle = inAisle4.copy(aisle = Aisle(4, "World foods and home baking"), question = aisles[1])
        show(live(busy).copy(help = ShelfHelp.MOVE_CLOSER, resultsAreOld = true, outlines = emptyList()), fontScale = 1.6f)
        compose.onNodeWithContentDescription("You are in World foods", substring = true).assertIsDisplayed()
        compose.onNodeWithText("No, still World foods and home baking").assertIsDisplayed()
        shoot("aisle_large_text")
    }

    @Test @Config(qualifiers = "w781dp-h411dp-land-420dpi")
    fun `the aisle on a turned phone`() {
        aisle = inAisle4
        show(live())
        compose.onNodeWithContentDescription("You are in Aisle 4. Change the aisle").assertIsDisplayed()
        shoot("aisle_landscape")
    }
}

/** White labels on a dark shelf, with the words where the recognizer found them. */
@Composable
internal fun FakeShelf(frame: OcrFrame) = Canvas(Modifier.fillMaxSize()) { drawFrame(frame, 0.9f, 200f) }

private fun DrawScope.drawFrame(frame: OcrFrame, by: Float, down: Float) = drawShelf(drawContext.canvas, frame, by, down)

private fun drawShelf(canvas: Canvas, frame: OcrFrame, by: Float, down: Float) {
    canvas.drawRect(Rect(Offset.Zero, Size(5000f, 5000f)), Paint().apply { color = Color(0xFF5A544C) })
    for (line in frame.lines.filter { it.box.height > 60 }) {
        val b = line.box
        canvas.drawRect(Rect(b.left * by - 12, b.top * by - 50 + down, b.left * by + 310, b.bottom * by + 60 + down), Paint().apply { color = Color.White })
    }
    val ink = android.graphics.Paint().apply { color = android.graphics.Color.BLACK }
    for (line in frame.lines) {
        ink.textSize = line.box.height * by
        canvas.nativeCanvas.drawText(line.text, line.box.left * by, line.box.bottom * by + down, ink)
    }
}
