package app.aisle.core.trip

import app.aisle.core.itemKey
import app.aisle.core.trip.Category.*
import org.junit.Assert.assertEquals
import org.junit.Test

class CategoriesTest {
    private fun check(vararg expected: Pair<String, Category?>) {
        val wrong = expected.mapNotNull { (name, category) ->
            val actual = Categories.of(itemKey(name))
            if (actual == category) null else "$name: expected $category, got $actual"
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    @Test fun `plain everyday items land in their department`() = check(
        "apples" to PRODUCE, "bread" to BAKERY, "salami" to DELI, "chicken" to MEAT, "salmon" to SEAFOOD,
        "milk" to DAIRY, "eggs" to EGGS, "ice cream" to FROZEN, "soup" to CANNED, "rice" to PASTA_RICE,
        "flour" to BAKING, "cinnamon" to SPICES, "ketchup" to OILS_SAUCES, "cereal" to BREAKFAST,
        "chips" to SNACKS, "coffee" to DRINKS, "beer" to ALCOHOL, "bleach" to HOUSEHOLD,
        "shampoo" to PERSONAL_CARE, "diapers" to BABY, "kitty litter" to PET,
    )

    @Test fun `the head noun decides, not the first word that matches`() = check(
        "milk chocolate" to SNACKS, "chocolate milk" to DAIRY, "chicken stock" to CANNED, "chicken soup" to CANNED,
        "vegetable oil" to OILS_SAUCES, "tomato soup" to CANNED, "banana bread" to BAKERY, "apple juice" to DRINKS,
        "apple pie" to BAKERY, "lemon pepper" to SPICES, "onion rings" to FROZEN, "garlic salt" to SPICES,
        "corn tortillas" to BAKERY, "potato chips" to SNACKS, "rice noodles" to PASTA_RICE, "beef jerky" to SNACKS,
        "salted butter" to DAIRY, "honey ham" to DELI, "cheese crackers" to SNACKS, "wine vinegar" to OILS_SAUCES,
    )

    @Test fun `compounds that mean something else than their last word`() = check(
        "coconut milk" to CANNED, "peanut butter" to BREAKFAST, "almond butter" to BREAKFAST,
        "coconut water" to DRINKS, "cream of tartar" to BAKING, "cream of mushroom soup" to CANNED,
        "condensed milk" to BAKING, "butter beans" to CANNED, "butternut squash" to PRODUCE, "eggplant" to PRODUCE,
        "hot dogs" to MEAT, "hot dog buns" to BAKERY, "corn dogs" to FROZEN, "ginger beer" to DRINKS,
        "root beer" to DRINKS, "coffee dark roast" to DRINKS, "fish sauce" to OILS_SAUCES, "baking soda" to BAKING, "jelly beans" to SNACKS,
        "coffee beans" to DRINKS, "green beans" to PRODUCE, "tomato sauce" to CANNED, "chocolate chips" to BAKING,
        "corn flakes" to BREAKFAST, "rice cakes" to SNACKS, "shaving cream" to PERSONAL_CARE, "tea bags" to DRINKS,
        "peanut butter cookies" to SNACKS, "ice cream sandwiches" to FROZEN, "chili powder" to SPICES,
        "washing powder" to HOUSEHOLD, "milk of magnesia" to PERSONAL_CARE, "nutmeg" to SPICES,
        "doughnuts" to BAKERY, "string cheese" to DAIRY, "mozzarella sticks" to FROZEN,
    )

    @Test fun `pepper is a spice and peppers are vegetables`() = check(
        "pepper" to SPICES, "black pepper" to SPICES, "peppers" to PRODUCE, "red pepper" to PRODUCE,
        "bell peppers" to PRODUCE, "red pepper flakes" to SPICES,
    )

    @Test fun `wheats are a cereal, whatever fills them`() = check(
        "apricot wheats" to BREAKFAST, "blueberry wheats" to BREAKFAST, "raisin wheats" to BREAKFAST, "malted wheats" to BREAKFAST,
        "wholegrain apricot wheats" to BREAKFAST, "whole wheat bread" to BAKERY, "bread whole wheat" to BAKERY, "apricots" to PRODUCE,
    )

    @Test fun `frozen wins over what is frozen`() = check(
        "frozen peas" to FROZEN, "peas frozen" to FROZEN, "frozen chicken breast" to FROZEN,
        "bag of frozen corn" to FROZEN, "frozen yogurt" to FROZEN, "frozen dog food" to PET,
    )

    @Test fun `canned moves food to the canned aisle but not drinks or pet food`() = check(
        "canned corn" to CANNED, "tinned tomatoes" to CANNED, "can of peaches" to CANNED, "tuna in oil" to CANNED,
        "peaches in syrup" to CANNED, "canned dog food" to PET, "can of beer" to ALCOHOL,
    )

    @Test fun `pet and baby words claim what follows, except food names that start with baby`() = check(
        "dog food" to PET, "cat treats" to PET, "dog shampoo" to PET, "bird seed" to PET,
        "baby wipes" to BABY, "baby shampoo" to BABY, "baby food" to BABY,
        "baby carrots" to PRODUCE, "baby spinach" to PRODUCE, "baby back ribs" to MEAT, "baby corn" to CANNED,
    )

    @Test fun `household and personal care are told apart`() = check(
        "paper towels" to HOUSEHOLD, "toilet paper" to HOUSEHOLD, "dish soap" to HOUSEHOLD,
        "hand soap" to PERSONAL_CARE, "body wash" to PERSONAL_CARE, "cough syrup" to PERSONAL_CARE,
        "sandwich bags" to HOUSEHOLD, "coffee filters" to HOUSEHOLD, "hand cream" to PERSONAL_CARE,
        "wipes" to null, "paper roll" to HOUSEHOLD,
    )

    @Test fun `sizes, numbers and descriptions around the name do not matter`() = check(
        "milk 2%" to DAIRY, "2 lb ground beef" to MEAT, "eggs large free range" to EGGS,
        "gluten free bread" to BAKERY, "milk lactose-free" to DAIRY, "yogurt with fruit" to DAIRY,
        "crackers no salt" to SNACKS, "chicken breast, boneless" to MEAT, "organic whole milk 1 gal" to DAIRY,
        "6 pack of beer" to ALCOHOL, "loaf of bread" to BAKERY, "head of lettuce" to PRODUCE,
    )

    @Test fun `two things joined by and count only when they are shelved together`() = check(
        "salt and pepper" to SPICES, "half & half" to DAIRY, "mac & cheese" to PASTA_RICE,
        "macaroni and cheese" to PASTA_RICE, "bacon and eggs" to null,
    )

    @Test fun `a flavour written after the product does not change what it is`() = check(
        "greek yogurt vanilla" to DAIRY, "yogurt strawberry flavored" to DAIRY, "crackers sea salt" to SNACKS,
        "goldfish cheddar" to SNACKS, "ice cream chocolate" to FROZEN, "sparkling water lime" to DRINKS,
        "granola bars honey" to SNACKS, "tea lemon" to DRINKS, "dark chocolate orange" to SNACKS,
        "strawberry flavored" to null, "honey crisp apples" to PRODUCE, "strawberries" to PRODUCE, "vanilla" to BAKING,
    )

    @Test fun `ice cream is never a flavour of something else`() = check(
        "chocolate ice cream" to FROZEN, "coffee ice cream" to FROZEN, "mint chocolate chip ice cream" to FROZEN,
        "cookies and cream ice cream" to FROZEN, "strawberry ice cream" to FROZEN,
    )

    @Test fun `a flavour after a brand does not turn the product into fruit`() = check(
        "sprite lemon lime" to DRINKS, "red bull peach" to DRINKS, "la croix lime" to DRINKS,
        "doritos cool ranch" to SNACKS, "english muffins cinnamon raisin" to BAKERY, "pop tarts strawberry" to BREAKFAST,
    )

    @Test fun `a lone fruit or vanilla after an unknown name could be the flavour of anything`() = check(
        "oikos pro peach" to DAIRY, "newtons strawberry" to null, "light greek vanilla" to null, "simply orange" to null,
        "ripe mango" to PRODUCE, "large pineapple" to PRODUCE, "pure vanilla" to BAKING, "meyer lemon" to PRODUCE,
        "black cherry" to PRODUCE, "navel oranges" to PRODUCE,
    )

    @Test fun `names whose last word misleads`() = check(
        "swedish fish" to SNACKS, "tootsie rolls" to SNACKS, "pizza rolls" to FROZEN, "garlic cloves" to PRODUCE,
        "grape nuts" to BREAKFAST, "xanthan gum" to BAKING, "crab meat" to SEAFOOD, "milk bones" to PET,
        "veggie straws" to SNACKS, "crushed red pepper" to SPICES, "sunflower seed butter" to BREAKFAST,
        "soap bar" to PERSONAL_CARE, "rubbing alcohol" to PERSONAL_CARE,
    )

    @Test fun `common brands are known`() = check(
        "chobani" to DAIRY, "frosted flakes" to BREAKFAST, "special k" to BREAKFAST, "takis" to SNACKS,
        "chips ahoy" to SNACKS, "m&ms" to SNACKS, "pepsi max" to DRINKS, "gatorade blue" to DRINKS,
        "bud light" to ALCOHOL, "tide pods" to HOUSEHOLD, "charmin" to HOUSEHOLD, "nyquil" to PERSONAL_CARE,
    )

    @Test fun `a pair of flavours in front of the product does not make it unclear`() = check(
        "salt and vinegar chips" to SNACKS, "cheese & onion crisps" to SNACKS, "strawberry and banana yogurt" to DAIRY,
        "oats n honey granola bars" to SNACKS, "milk and cookies" to null, "apples and yogurt" to null,
        "honey and tea" to null, "yogurt and strawberries" to null,
    )

    @Test fun `words that describe a product may follow it`() = check(
        "bread whole wheat" to BAKERY, "ritz crackers the original" to SNACKS, "coca cola zero" to DRINKS,
        "rolled oats old fashioned" to BREAKFAST, "mayonnaise made with avocado oil" to OILS_SAUCES,
        "onions red" to PRODUCE, "cheddar sharp" to DAIRY,
    )

    @Test fun `singular and plural are the same item`() = check(
        "tomato" to PRODUCE, "tomatoes" to PRODUCE, "strawberry" to PRODUCE, "strawberries" to PRODUCE,
        "peach" to PRODUCE, "peaches" to PRODUCE, "cookie" to SNACKS, "cookies" to SNACKS,
        "radishes" to PRODUCE, "loaves of bread" to BAKERY, "molasses" to BAKING, "swiss" to DAIRY,
    )

    @Test fun `nothing is guessed when the head noun is not known`() = check(
        "milk frother" to null, "butter dish" to null, "apple watch" to null, "bread knife" to null,
        "wine glasses" to null, "banana hammock" to null, "mystery thing" to null, "gift card" to null,
        "free" to null, "large" to null, "and" to null, "of" to null, "" to null, "2" to null, "牛乳" to null,
    )
}
