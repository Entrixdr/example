package app.aisle.core.map

import org.junit.Assert.assertEquals
import org.junit.Test

class KindsTest {
    private fun check(vararg expected: Pair<String, String?>) {
        val names = ProductNames()
        assertEquals(expected.toList(), expected.map { (name, _) -> name to Kinds.of(names.read(name)) })
    }

    @Test fun `every plural of a known thing is that thing`() = check(
        "Maryland Cookies 200g" to "Biscuits",
        "Rice Krispies 430g" to "Cereals",
        "Innocent Smoothies" to "Juice and squash",
        "Fruit Pastilles" to "Sweets",
    )

    @Test fun `what something is packed in or tastes of is not what it is`() = check(
        "Del Monte Peach Slices in Juice 415g" to "Tinned fruit",
        "Dole Pineapple Chunks in Syrup" to "Tinned fruit",
        "Batchelors Mushy Peas 300g" to "Tinned vegetables",
        "Loyd Grossman Tomato & Basil 350g" to "Cooking sauces",
        "Jordans Country Crisp 500g" to "Cereals",
        "Foxs Crunch Creams 230g" to "Biscuits",
        "Aunt Bessies Yorkshire Puddings 12 Pack" to "Frozen sides",
        "Heinz Tomato Ketchup No Added Sugar" to "Table sauces",
        "Heinz Ketchup Reduced Salt 460g" to "Table sauces",
        "Kettle Chips Sea Salt" to "Crisps",
        "Alpro Almond Unsweetened 1L" to "Milk",
        "Alpro Vanilla 500g" to "Yogurts",
        "Cadbury Mini Eggs 80g" to "Chocolate",
        "Terrys Chocolate Orange" to "Chocolate",
    )

    @Test fun `tinned fish is not the oil or the water it lies in`() = check(
        "Tuna Chunks in Spring Water 4 x 145g" to "Tinned fish",
        "Tuna Steak in Sunflower Oil" to "Tinned fish",
        "Sardines in Olive Oil 120g" to "Tinned fish",
        "Ballygowan Spring Water 2L" to "Water",
        "Light in Colour Olive Oil 1L" to "Cooking oils",
    )

    @Test fun `soup, crisps and biscuits at the end of a name are never a flavour`() = check(
        "Butternut Squash Soup 600g" to "Soup",
        "Garden Pea & Ham Soup" to "Soup",
        "Mature Cheddar & Red Onion Crisps" to "Crisps",
        "Sea Salt & Cider Vinegar Crisps" to "Crisps",
        "Dark Chocolate Chip Oat Biscuits" to "Biscuits",
        "Belgian White Chocolate Cookies" to "Biscuits",
        "Digestives Milk Chocolate 266g" to "Biscuits",
        "Tomato Ketchup 50% Less Sugar & Salt" to "Table sauces",
        "Tayto Smoky Bacon" to "Crisps",
    )

    @Test fun `British names that mean something else word by word`() = check(
        "Fig Rolls 200g" to "Biscuits",
        "Wheat Biscuits 24 Pack" to "Cereals",
        "Rice Pops 375g" to "Cereals",
        "Mini Cheddars 6 Pack" to "Crisps",
        "Prawn Crackers" to "Crisps",
        "Greek Style Salad Cheese" to "Cheese",
        "Victoria Sponge" to "Cakes and pastries",
        "Trifle Sponges 8 Pack" to "Cakes and pastries",
        "White Wine Vinegar 350ml" to "Table sauces",
        "Haagen-Dazs Vanilla 460ml" to "Ice cream",
        "Cheese & Onion Quiche" to "Picnic food",
        "Bounty 4 Pack" to "Chocolate",
        "Rock Salt" to "Herbs and spices",
        "Coffee Beans 1kg" to "Tea and coffee",
        "Baker Street White Bread" to "Bread",
    )

    @Test fun `counters and cupboards of a shop here have a kind too`() = check(
        "Scotch Egg 2 Pack" to "Picnic food",
        "Egg Mayonnaise 200g" to "Dips and salads",
        "Barmbrack" to "Cakes and pastries",
        "Pancakes 6 Pack" to "Cakes and pastries",
        "Hovis Soft White 800g" to "Bread",
        "Neills Plain Flour 1.5kg" to "Home baking",
        "Tate & Lyle Icing Sugar 500g" to "Home baking",
        "Pancake Mix" to "Home baking",
        "Schwartz Paprika 40g" to "Herbs and spices",
        "Saxa Table Salt 750g" to "Herbs and spices",
        "gravy granules" to "Gravy and stock",
        "Oxo Beef Stock Cubes" to "Gravy and stock",
        "Twinings Earl Grey 50s" to "Tea and coffee",
        "Gillette Blue Razors 5 Pack" to "Shaving",
        "Restaurant Grade Charcoal 5kg" to "Barbecue",
        "Heinz Baked Beans 415g" to "Baked beans",
        "New York Cheesecake 2 Pack" to "Desserts",
        "Panna Cotta" to "Desserts",
    )

    @Test fun `frozen, tinned and for pets come before the thing itself`() = check(
        "Frozen Mixed Vegetables" to "Frozen vegetables",
        "Tinned Carrots" to null,
        "Tuna Dog Food" to "Dog food",
        "Garden Peas 450g" to "Frozen vegetables",
    )
}
