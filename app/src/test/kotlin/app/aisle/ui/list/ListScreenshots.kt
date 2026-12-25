package app.aisle.ui.list

import android.app.Application
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.core.MultiBuy
import app.aisle.data.Store
import app.aisle.ui.list.Samples.item
import app.aisle.ui.list.Samples.ready
import app.aisle.ui.list.Samples.withPad
import app.aisle.ui.theme.AisleTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE, application = Application::class)
class ListScreenshots {
    @get:Rule(order = 0) val largeText = LargeTextRule()
    @get:Rule(order = 1) val compose = createComposeRule()

    private fun show(state: ListState, dark: Boolean = false, draft: String = "", modifier: Modifier = Modifier) = compose.setContent {
        AisleTheme(dark) { Surface(color = MaterialTheme.colorScheme.background) { ListContent(state, draft, ListActions(), modifier) } }
    }

    private fun shootWith(name: String, text: String) {
        compose.onAllNodesWithText(text, substring = true).onFirst().assertIsDisplayed()
        shoot(name)
    }

    private val remembered = item(13, "Veda", 175, remembered = true, picked = true)
    private val longNames = ready(
        toGet = listOf(
            item(1, "Gluten free seeded sourdough bread from the bakery counter, the small one", 1_325, quantity = 12, remembered = true),
            item(2, "Washing-up liquid", 185, offer = MultiBuy(2, 300), quantity = 2),
            item(3, "Milk"),
            item(4, "Semi-skimmed milk", 165, remembered = true),
        ),
        trolley = listOf(item(10, "Fabric conditioner, unscented", 12_450, quantity = 3, picked = true)),
        limit = 30_000,
        shop = Store(1, "The Big Farm Shop and Garden Centre on the Coast Road"),
    )

    @Test fun `first start`() {
        show(ListState.NoShop)
        shootWith("list_first_start", "Which shop are you going to?")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `first start, small phone, large letters`() {
        show(ListState.NoShop)
        shootWith("list_first_start_large", "Which shop are you going to?")
    }

    @Test fun `empty`() {
        show(ready(emptyList(), emptyList()))
        shootWith("list_empty", "Your list is empty")
    }

    @Test fun `light`() {
        show(ready())
        shootWith("list_light", "Bananas")
    }

    @Test fun `dark`() {
        show(ready(), dark = true)
        shootWith("list_dark", "Bananas")
    }

    @Test fun `scrolled`() {
        show(ready())
        compose.onNode(hasScrollToNodeAction()).performTouchInput { swipeUp() }
        shootWith("list_scrolled", "Chicken thighs")
    }

    @Config(qualifiers = SMALL_PHONE)
    @Test fun `small phone`() {
        show(ready())
        shootWith("list_small", "Bananas")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `small phone, large letters`() {
        show(longNames)
        shootWith("list_large", "Gluten free")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `small phone, large letters, dark, at the end`() {
        show(longNames, dark = true)
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Fabric", substring = true))
        shootWith("list_large_dark_end", "Fabric")
    }

    @Test fun `long names`() {
        show(longNames)
        shootWith("list_long", "Gluten free")
    }

    @Test fun `over the limit`() {
        show(ready(limit = 1_500))
        shootWith("list_over_limit", "over your £15.00 limit")
    }

    @Test fun `over the limit, dark, scrolled`() {
        show(ready(limit = 1_500), dark = true)
        compose.onNode(hasScrollToNodeAction()).performTouchInput { swipeUp() }
        shootWith("list_over_limit_dark", "over your £15.00 limit")
    }

    @Test fun `all picked`() {
        show(ready(toGet = emptyList()))
        shootWith("list_all_picked", "That’s everything")
    }

    @Test fun `typing with suggestions`() {
        show(ready().copy(suggestions = listOf("Milk", "Mince", "Mushy peas", "Marmalade", "Mayonnaise")), draft = "2 milk, m")
        compose.onNode(hasSetTextAction()).performClick()
        shootWith("list_typing", "Mushy peas")
    }

    @Test fun `price pad`() {
        show(ready().withPad(remembered))
        shootWith("list_pad", "Still £1.75")
    }

    @Test fun `price pad with an offer, dark`() {
        show(ready().withPad(remembered) { it.toggleOffer().digit(3).digit(0).digit(0) }, dark = true)
        shootWith("list_pad_offer_dark", "Save 2 for £3.00")
    }

    @Test fun `price pad without a price`() {
        show(ready().withPad(item(11, "Courgettes", quantity = 3, picked = true)))
        shootWith("list_pad_empty", "Save price")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `price pad, small phone, large letters`() {
        show(longNames.withPad(item(10, "Fabric conditioner, unscented", 12_450, quantity = 3, remembered = true, picked = true)))
        shootWith("list_pad_large", "Fabric")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `price pad with an offer, small phone, large letters`() {
        show(longNames.withPad(item(10, "Fabric conditioner, unscented", 12_450, MULTI, MultiBuy(3, 12_500), picked = true)))
        shootWith("list_pad_offer_large", "Fabric")
    }

    @Config(qualifiers = ON_ITS_SIDE)
    @Test fun `price pad on its side`() {
        show(ready().withPad(remembered) { it.digit(7).digit(9).digit(0) }, modifier = BetweenBars)
        shootWith("list_pad_side", "Save £7.90")
    }

    @Config(qualifiers = ON_ITS_SIDE)
    @LargeText
    @Test fun `price pad with an offer on its side, large letters, dark`() {
        show(longNames.withPad(item(10, "Fabric conditioner, unscented", 12_450, MULTI, MultiBuy(3, 12_500), picked = true)), dark = true, modifier = BetweenBars)
        shootWith("list_pad_side_large_dark", "Save 3 for £125.00")
    }

    @Config(qualifiers = "w592dp-h336dp-land-xhdpi")
    @LargeText
    @Test fun `price pad on its side, small phone, large letters`() {
        show(ready().withPad(item(12, "Potato bread", 120, quantity = 2, remembered = true, picked = true)), modifier = Modifier.padding(bottom = 80.dp))
        shootWith("list_pad_side_small_large", "Still £1.20")
    }

    @Test fun `deleted`() {
        show(ready().copy(notice = Notice.Deleted(Samples.toGet[0])))
        shootWith("list_deleted", "Bananas deleted")
    }

    @Test fun `change item`() {
        show(ready().copy(sheet = ListSheet.EditItem(2)))
        shootWith("list_edit", "How many")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `change item, small phone, large letters`() {
        show(longNames.copy(sheet = ListSheet.EditItem(1)), dark = true)
        compose.onNodeWithText("Change this item").assertIsDisplayed()
        shoot("list_edit_large")
    }

    @Test fun `shops`() {
        show(ready().copy(sheet = ListSheet.Shops))
        shootWith("list_shops", "Big Barn")
    }

    @Test fun `delete a shop`() {
        show(ready().copy(sheet = ListSheet.DeleteShop(1)))
        shootWith("list_delete_shop", "Delete Corner Shop?")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `add a shop, small phone, large letters`() {
        show(ready().copy(sheet = ListSheet.AddShop))
        shootWith("list_add_shop_large", "Add a shop")
    }

    @Test fun `another shop in the middle of a trip`() {
        show(ready().copy(sheet = ListSheet.ChangeShop(2)))
        shootWith("list_change_shop", "Moving on to Big Barn?")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `another shop in the middle of a trip, small phone, large letters`() {
        show(ready().copy(sheet = ListSheet.ChangeShop(2)), dark = true)
        shootWith("list_change_shop_large", "Moving on to Big Barn?")
    }

    @Test fun `finish`() {
        show(ready().copy(sheet = ListSheet.FinishTrip))
        shootWith("list_finish", "Finish this trip?")
    }

    @Config(qualifiers = SMALL_PHONE)
    @LargeText
    @Test fun `finish, small phone, large letters`() {
        show(longNames.copy(sheet = ListSheet.FinishTrip), dark = true)
        compose.onNodeWithText("Finish this trip?").assertIsDisplayed()
        shoot("list_finish_large")
    }

    private companion object {
        const val MULTI = 3
    }
}
