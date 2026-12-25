package app.aisle.core.trip

import app.aisle.core.itemKey
import app.aisle.core.trip.Category.*
import org.junit.Assert.assertEquals
import org.junit.Test

/** Names as people write them on a list. Only names that belong to one department beyond doubt. */
class EverydayItemsTest {
    private fun check(category: Category?, names: String) {
        val wrong = names.trim().split(Regex(",\\s+")).mapNotNull { name ->
            val actual = Categories.of(itemKey(name))
            if (actual == category) null else "$name: $actual"
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test fun `produce`() = check(
        PRODUCE,
        """
        bananas, gala apples, baby spinach, romaine lettuce, roma tomatoes, cherry tomatoes, yellow onions,
        green onions, garlic, russet potatoes, sweet potatoes, avocados, lemons, limes, fresh basil, cilantro,
        ginger root, baby carrots, celery, broccoli crowns, bell peppers, red pepper, jalapenos, strawberries,
        blueberries, seedless grapes, watermelon, mushrooms, zucchini, corn on the cob, bagged salad, caesar
        salad kit, kale, asparagus, butternut squash, butter lettuce, brussels sprouts, cucumber, pears,
        clementines, eggplant, bananas organic, apples honeycrisp, veggie tray, cut fruit, honeycrisp apples,
        navel oranges, meyer lemon, vidalia onion, sweet onion, red onion, shallots, baby bella mushrooms,
        english cucumber, yukon gold potatoes, fingerling potatoes, grape tomatoes, hearts of romaine, arugula,
        fresh herbs
        """,
    )

    @Test fun `bakery`() = check(
        BAKERY,
        """
        sourdough bread, whole wheat bread, hamburger buns, hot dog buns, bagels, english muffins, blueberry
        muffins, croissants, flour tortillas, corn tortillas, pita bread, birthday cake, banana bread, dinner
        rolls, donuts, naan, oat bran muffins, bread, bread whole wheat
        """,
    )

    @Test fun `deli`() = check(
        DELI,
        """
        sliced turkey, deli ham, hummus, rotisserie chicken, salami, potato salad, chicken salad, egg salad
        """,
    )

    @Test fun `meat`() = check(
        MEAT,
        """
        ground beef, chicken breast, chicken thighs, boneless skinless chicken breasts, bacon, turkey bacon,
        pork chops, italian sausage, ground turkey, hot dogs, ribeye steak, stew meat, whole chicken, lamb
        chops, chicken wings, beer brats, chicken, chicken breast boneless skinless family pack, taco meat,
        steak, filet mignon, baby back ribs, pork shoulder, pork loin, ground pork, breakfast sausage, chicken
        drumsticks
        """,
    )

    @Test fun `seafood`() = check(
        SEAFOOD,
        """
        salmon, salmon fillets, raw shrimp, tilapia, cod, crab meat
        """,
    )

    @Test fun `dairy`() = check(
        DAIRY,
        """
        milk, 2 milk, whole milk, oat milk, almond milk, chocolate milk, butter, unsalted butter, shredded
        cheddar, cream cheese, sour cream, greek yogurt, strawberry yogurt, half and half, heavy cream, string
        cheese, cottage cheese, coffee creamer, whipped cream, mozzarella, almond milk creamer, eggnog, organic
        2 percent milk 1 gallon, milk 2, cream, mexican blend cheese, vanilla yogurt, yogurt tubes, chobani,
        lactose free milk, skim milk, vanilla almond milk, soy milk vanilla, half n half
        """,
    )

    @Test fun `eggs`() = check(
        EGGS,
        """
        eggs, dozen large eggs, egg whites, eggs 12 ct
        """,
    )

    @Test fun `frozen`() = check(
        FROZEN,
        """
        frozen pizza, ice cream, vanilla ice cream, frozen broccoli, frozen blueberries, tater tots, frozen
        waffles, popsicles, chicken nuggets, fish sticks, ice cream sandwiches, hot pockets, chicken pot pie,
        corn dogs, egg rolls, chocolate ice cream, strawberry ice cream, cookies and cream ice cream, mint
        chocolate chip ice cream, veggie burgers, bagel bites, hash browns, frozen fruit, frozen veggies, frozen
        burritos, frozen fish
        """,
    )

    @Test fun `canned`() = check(
        CANNED,
        """
        black beans, canned corn, diced tomatoes, crushed tomatoes, tomato paste, tomato soup, chicken noodle
        soup, chicken broth, beef broth, vegetable stock, chickpeas, refried beans, canned tuna, coconut milk,
        kidney beans, baked beans, cream of mushroom soup, water chestnuts, beef stew, clam chowder, bone broth,
        chicken bouillon cubes, vegetable soup, can of black beans, great northern beans, rotel, artichoke
        hearts
        """,
    )

    @Test fun `pasta rice`() = check(
        PASTA_RICE,
        """
        egg noodles, spaghetti, penne, elbow macaroni, white rice, brown rice, jasmine rice, quinoa, mac and
        cheese, ramen, lasagna noodles, couscous, rice, pasta, rotini, angel hair pasta, bow tie pasta, sushi
        rice, wild rice, rice a roni, instant ramen
        """,
    )

    @Test fun `baking`() = check(
        BAKING,
        """
        all purpose flour, sugar, brown sugar, powdered sugar, baking powder, baking soda, vanilla extract,
        chocolate chips, cake mix, yeast, almond flour, corn starch, bread flour, cocoa powder, sprinkles,
        brownie mix, muffin mix, corn meal
        """,
    )

    @Test fun `spices`() = check(
        SPICES,
        """
        salt, black pepper, garlic powder, cinnamon, cumin, chili powder, taco seasoning, paprika, bay leaves,
        ground ginger, lemon pepper, onion powder, dried oregano, italian seasoning, sea salt, kosher salt,
        crushed red pepper, cayenne, steak seasoning
        """,
    )

    @Test fun `oils sauces`() = check(
        OILS_SAUCES,
        """
        olive oil, vegetable oil, coconut oil, ketchup, mustard, mayo, soy sauce, hot sauce, bbq sauce, ranch
        dressing, pasta sauce, marinara, apple cider vinegar, balsamic vinegar, fish sauce, rice vinegar, sesame
        oil, wine vinegar, red wine vinegar, oil, blue cheese dressing, italian dressing, avocado oil, avocado
        oil spray, a1 sauce, caesar dressing, stir fry sauce, alfredo sauce, rao s marinara sauce, sweet relish
        """,
    )

    @Test fun `breakfast`() = check(
        BREAKFAST,
        """
        maple syrup, cereal, cheerios, oatmeal, rolled oats, granola, pop tarts, corn flakes, rice krispies,
        frosted flakes, lucky charms, mini wheats, special k, rice chex, honey nut cheerios, sugar free syrup
        """,
    )

    @Test fun `snacks`() = check(
        SNACKS,
        """
        tortilla chips, potato chips, pretzels, crackers, goldfish crackers, popcorn, oreos, protein bars,
        almonds, mixed nuts, trail mix, milk chocolate, dark chocolate, beef jerky, rice cakes, fruit snacks,
        raisins, gum, cheese crackers, peanut butter cups, graham crackers, butter crackers, watermelon gummies,
        banana chips, chips, salt and vinegar chips, chips ahoy, ritz, doritos cool ranch, takis, snickers,
        peanuts, cashews, sunflower seeds, dried mango, apple chips, veggie straws, pepperidge farm goldfish,
        rice krispies treats, candy canes, chewing gum
        """,
    )

    @Test fun `drinks`() = check(
        DRINKS,
        """
        coffee, ground coffee, green tea, sparkling water, bottled water, diet coke, coke, ginger ale, apple
        juice, lemonade, gatorade, coconut water, hot chocolate, root beer, tonic water, energy drinks, water,
        juice, la croix lime, sprite, pepsi max, diet dr pepper, perrier, monster energy, red bull peach, sprite
        lemon lime, gatorade blue, cranberry juice, k cups, coffee beans, decaf coffee, chai tea, kool aid, v8
        """,
    )

    @Test fun `alcohol`() = check(
        ALCOHOL,
        """
        beer, red wine, ipa, vodka, hard seltzer, bud light, coors light, corona, white wine, pinot noir,
        cabernet, tito s vodka
        """,
    )

    @Test fun `household`() = check(
        HOUSEHOLD,
        """
        paper towels, toilet paper, dish soap, laundry detergent, trash bags, aluminum foil, ziploc bags,
        sponges, bleach, dishwasher pods, paper plates, light bulbs, aa batteries, parchment paper, glass
        cleaner, napkins, garbage bags, tin foil, saran wrap, tide pods, tide, dawn dish soap, swiffer pads,
        clorox wipes, kleenex, tissues, candles, air filter, dryer sheets, charmin, bounty, red solo cups
        """,
    )

    @Test fun `personal care`() = check(
        PERSONAL_CARE,
        """
        shampoo, conditioner, toothpaste, body wash, deodorant, tampons, razors, ibuprofen, shaving cream,
        cotton balls, sunscreen, band aids, hair spray, rubbing alcohol, chapstick, mouthwash, face wash, hand
        lotion, q tips, advil, cough drops, vitamin d, vitamins, condoms
        """,
    )

    @Test fun `baby`() = check(
        BABY,
        """
        diapers, baby wipes, baby food, baby formula, pull ups, pampers size 4, baby cereal
        """,
    )

    @Test fun `pet`() = check(
        PET,
        """
        dog food, cat food, cat litter, dog treats, kitty litter, milk bones, puppy pads, cat treats, dog chews
        """,
    )

    @Test fun `things that are not groceries get no department`() = check(
        null,
        """
        birthday card, gift card, magazine, stamps, stuff for tacos, mom s thing, lunch for tomorrow, zzz, phone
        charger, prescription, hair dryer, mothers day card, banana costume, beer koozies, fish tank, chicken
        wire, rice cooker, cake stand, salad spinner, coffee table
        """,
    )
}
