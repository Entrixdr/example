package app.aisle.ui.map

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.core.map.Answers
import app.aisle.core.map.Guess
import app.aisle.ui.list.LargeText
import app.aisle.ui.list.LargeTextRule
import app.aisle.ui.list.PHONE
import app.aisle.ui.list.SMALL_PHONE
import app.aisle.ui.list.shoot
import app.aisle.ui.map.MadeUpShop.Companion.afterEightTrips
import app.aisle.ui.map.MadeUpShop.Companion.aisles
import app.aisle.ui.theme.AisleTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val ON_ITS_SIDE = "w891dp-h411dp-land-mdpi"

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE, application = Application::class)
class FindScreenshots {
    @get:Rule(order = 0) val largeText = LargeTextRule()
    @get:Rule(order = 1) val compose = createComposeRule()

    private val asked by lazy { Asked() }

    private fun show(state: FindState, map: MapState = asked.ready, dark: Boolean = false, query: String = state.answered?.query.orEmpty()) = compose.setContent {
        AisleTheme(dark) { Surface(color = MaterialTheme.colorScheme.background) { MapContent(map, MapActions(), find = find(state, query)) } }
    }

    private fun shootWith(name: String, text: String) {
        compose.onAllNodes(hasText(text, substring = true) or hasContentDescription(text, substring = true)).onFirst().assertIsDisplayed()
        shoot(name)
    }

    /** Everything an answer can be, worst first in the names and best first on the screen. */
    private val mixed = Answers(
        listOf(
            seen("Cornflour 250g", aisles[3], listOf("Plain flour", "Baking powder")),
            seen("Gluten free cornflour with a very long name that somebody at head office thought up, 500g", aisles[3], listOf("Self-raising flour"), daysAgo = 9),
            seen("Cornflour sachets", aisles[1], listOf("Gravy granules", "Stock cubes"), daysAgo = 52, mayHaveMoved = true, also = listOf(placeIn(aisles[4], daysAgo = 80, mayHaveMoved = true))),
            seen("Cornflour, big bag", null, listOf("Bread flour")),
            seen("Cornflour biscuits", app.aisle.core.map.Aisle(9, "Confectionery and gifts"), also = listOf(placeIn(aisles[4], daysAgo = 2))),
        ),
        emptyList(),
    )
    private val guesses = Answers(emptyList(), listOf(Guess(aisles[3], null, listOf("Baked beans", "Chopped tomatoes")), Guess(aisles[0], null, listOf("Green beans"))))
    private val close = Answers(listOf(seen("Cornflour 250g", aisles[3], listOf("Plain flour"), isOnlyClose = true)), listOf(Guess(null, null, listOf("Corn flakes", "Porridge oats"))))

    @Test fun `the map with its aisles`() { show(asked.closed); shootWith("find_map", "Find a product") }
    @Test fun `the map with its aisles, dark`() { show(asked.closed, dark = true); shoot("find_map_dark") }
    @Config(qualifiers = SMALL_PHONE) @LargeText
    @Test fun `the map, small phone, large letters`() { show(asked.closed); shoot("find_map_large") }
    @Config(qualifiers = ON_ITS_SIDE)
    @Test fun `the map, on its side`() { show(asked.closed); shoot("find_map_side") }
    @Config(qualifiers = ON_ITS_SIDE) @LargeText
    @Test fun `the map, on its side, large letters`() { show(asked.closed); shoot("find_map_side_large") }
    @Test fun `the shape with its aisles`() { show(asked.closed, asked.shop.withShape(asked.ready)); shoot("find_shape") }
    @Config(qualifiers = ON_ITS_SIDE)
    @Test fun `the shape, on its side`() { show(asked.closed, asked.shop.withShape(asked.ready), dark = true); shoot("find_shape_side_dark") }

    @Test fun `the aisles`() { show(asked.open); shootWith("find_aisles", "Aisle 1") }
    @Config(qualifiers = SMALL_PHONE) @LargeText
    @Test fun `the aisles, small phone, large letters, dark`() { show(asked.open, dark = true); shoot("find_aisles_large_dark") }
    @Test fun `in an aisle`() { show(asked.inside(aisles[3])); shootWith("find_in_aisle", "Aisle 4") }
    @Config(qualifiers = SMALL_PHONE) @LargeText
    @Test fun `in an aisle, small phone, large letters`() { show(asked.inside(aisles[3])); shoot("find_in_aisle_large") }
    @Test fun `an aisle nothing was seen in`() { show(asked.open.copy(aisle = InAisle(aisles[0], emptyList()))); shoot("find_in_empty_aisle") }

    @Test fun `answers`() { show(asked.answered("cornflour", mixed)); shootWith("find_answers", "Cornflour 250g") }
    @Test fun `answers, dark`() { show(asked.answered("cornflour", mixed), dark = true); shoot("find_answers_dark") }
    @Config(qualifiers = SMALL_PHONE)
    @Test fun `answers, small phone`() { show(asked.answered("cornflour", mixed)); shoot("find_answers_small") }
    @Config(qualifiers = SMALL_PHONE) @LargeText
    @Test fun `answers, small phone, large letters`() { show(asked.answered("cornflour", mixed)); shoot("find_answers_large") }
    @Config(qualifiers = ON_ITS_SIDE)
    @Test fun `answers, on its side`() { show(asked.answered("cornflour", mixed)); shoot("find_answers_side") }
    @Config(qualifiers = ON_ITS_SIDE) @LargeText
    @Test fun `answers, on its side, large letters, dark`() { show(asked.answered("cornflour", mixed), dark = true); shoot("find_answers_side_large_dark") }

    @Test fun `two hundred answers`() {
        val many = Answers(List(20) { seen("Crisps, flavour ${it + 1}", aisles[it % 5], listOf("Crisps, flavour ${it + 2}")) }, emptyList())
        show(asked.answered("crisps", many))
        shoot("find_many")
    }

    @Test fun `only a guess`() { show(asked.answered("kidney beans", guesses)); shootWith("find_guess", "Not on the map yet") }
    @Test fun `only a guess, dark`() { show(asked.answered("kidney beans", guesses), dark = true); shoot("find_guess_dark") }
    @Config(qualifiers = SMALL_PHONE) @LargeText
    @Test fun `only a guess, small phone, large letters`() { show(asked.answered("kidney beans", guesses)); shoot("find_guess_large") }
    @Test fun `only close to it`() { show(asked.answered("cornfluor", close)); shoot("find_close") }
    @Test fun `nothing`() { show(asked.answered("birthday candles", Answers(emptyList(), emptyList()))); shootWith("find_nothing", "Not on the map yet") }
    @Test fun `a fault`() { show(asked.answered("cornflour", null)); shootWith("find_fault", "The search is not working") }

    private val nowhere by lazy { Asked(afterEightTrips(), emptyList()) }

    @Test fun `answers without aisles`() { show(nowhere.answered("milk"), nowhere.ready); shoot("find_no_aisles_answers") }
    @Test fun `no aisles`() { show(nowhere.open, nowhere.ready); shootWith("find_no_aisles", "Type what they ask for") }
    @Test fun `an empty shop`() { Asked(MadeUpShop(emptyList()), emptyList()).let { show(it.open, it.ready) }; shootWith("find_empty", "Nothing to find yet") }
    @Test fun `while the map is drawn`() { show(asked.closed, MapState.Loading); shoot("find_loading") }
    @Test fun `the map could not be drawn`() { show(asked.closed, MadeUpShop(emptyList()).state().copy(hasFailed = true)); shootWith("find_failed", "The map could not be drawn") }

    @Test fun `a product on the map`() { show(asked.chosen("custard"), query = "custard"); shootWith("find_product", "Not here any more") }
    @Test fun `a product on the map, dark`() { show(asked.chosen("custard"), query = "custard", dark = true); shoot("find_product_dark") }
    @Config(qualifiers = SMALL_PHONE) @LargeText
    @Test fun `a product, small phone, large letters`() { show(asked.chosen("spaghetti"), query = "spaghetti"); shoot("find_product_large") }
    @Config(qualifiers = ON_ITS_SIDE)
    @Test fun `a product, on its side`() { show(asked.chosen("spaghetti"), query = "spaghetti"); shoot("find_product_side") }
    @Test fun `a product on the shape`() { show(asked.chosen("custard"), asked.shop.withShape(asked.ready), query = "custard"); shoot("find_product_shape") }
    @Test fun `a product at the end of the route`() { show(asked.chosen("bin bags"), query = "bin bags"); shoot("find_product_end") }
    @Test fun `a product low on the shape`() { show(asked.chosen("bananas"), asked.shop.withShape(asked.ready), query = "bananas"); shoot("find_product_shape_low") }
    @Test fun `a product that was lit up and closed`() {
        show(asked.chosen("oven chips").let { it.copy(chosen = it.chosen!!.copy(isOpen = false)) }, query = "oven chips")
        shoot("find_lit")
    }

    @Test fun `where did you see it`() { show(asked.answered("birthday candles", Answers(emptyList(), emptyList())).copy(adding = "birthday candles")); shootWith("find_adding", "Where did you see it?") }
    @Config(qualifiers = SMALL_PHONE) @LargeText
    @Test fun `where did you see it, small phone, large letters, dark, at the end`() {
        show(asked.answered("birthday candles", Answers(emptyList(), emptyList())).copy(adding = "birthday candles"), dark = true)
        compose.onAllNodesWithText("Add Aisle", substring = true).onFirst().performScrollTo()
        shoot("find_adding_large_dark")
    }
}
