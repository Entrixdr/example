package app.aisle.ui.settings

import app.aisle.core.diet.Allergen
import app.aisle.core.diet.Allergen.*
import app.aisle.core.diet.DietProfile

/** What the 14 allergens are called on UK labels. */
internal val Allergen.ukName: String
    get() = when (this) {
        CELERY -> "Celery"
        GLUTEN -> "Cereals containing gluten"
        CRUSTACEANS -> "Crustaceans"
        EGGS -> "Eggs"
        FISH -> "Fish"
        LUPIN -> "Lupin"
        MILK -> "Milk"
        MOLLUSCS -> "Molluscs"
        MUSTARD -> "Mustard"
        TREE_NUTS -> "Nuts"
        PEANUTS -> "Peanuts"
        SESAME -> "Sesame"
        SOY -> "Soya"
        SULPHITES -> "Sulphites"
    }

/** What it is in, where the name alone does not say. */
internal val Allergen.examples: String?
    get() = when (this) {
        GLUTEN -> "wheat, rye, barley, oats"
        CRUSTACEANS -> "prawns, crab, lobster"
        LUPIN -> "a flour used in some breads"
        MILK -> "butter, cheese, whey"
        MOLLUSCS -> "mussels, squid, oysters"
        TREE_NUTS -> "almonds, hazelnuts, walnuts, cashews, but not peanuts"
        SESAME -> "tahini"
        SOY -> "tofu, soya lecithin"
        SULPHITES -> "in wine and dried fruit"
        else -> null
    }

internal val allergensByName: List<Allergen> = Allergen.entries.sortedBy { it.ukName }

/** "Milk, soya, vegan, palm oil", or null when nothing was chosen. */
internal fun DietProfile.summary(): String? =
    (allergensByName.filter { it in allergens }.map { it.ukName } + diets.sorted().map { it.label } + avoidWords.sorted())
        .joinToString(", ") { it.lowercase() }
        .replaceFirstChar(Char::uppercase)
        .ifEmpty { null }
