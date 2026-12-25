package app.aisle.core.map

/**
 * What there is to say to someone who asks for a product, best answer first. [guesses] are for when it was never seen: a screen
 * that shows them has to call them that.
 */
data class Answers(val found: List<Found>, val guesses: List<Guess>)

/** A product that was seen in the shop, and where. */
data class Found(
    val itemKey: String,
    val name: String,
    /** Where it was seen last. */
    val place: SeenPlace,
    /** Where else it was seen, the newest first: a promotion at the end of an aisle, or where it stood before it moved. */
    val otherPlaces: List<SeenPlace>,
    /** All the spellings it was read by, for taking it out or putting its name right. */
    val itemKeys: Set<String>,
    /** True when nothing was called what was typed, and this name is only a letter or two away. It may be another thing. */
    val isOnlyClose: Boolean,
)

data class SeenPlace(
    /** Null when nobody said which. */
    val aisle: Aisle?,
    /** The section that stands for this place on the map. Null when the drawing leaves it out, which it does with old trips. */
    val sectionId: String?,
    /** Names of at most two products read together with it, those that tell most first. Empty for one that was noticed by itself. */
    val beside: List<String>,
    val lastSeenAtMillis: Long,
    /**
     * True when it was not seen for weeks, or its neighbours or most of the aisle were seen since and it was not. Never show the
     * aisle without this.
     */
    val mayHaveMoved: Boolean,
)

/** Where things like the product asked for are. Nobody has seen it there. */
data class Guess(
    /** Null when nobody said which. */
    val aisle: Aisle?,
    val sectionId: String?,
    /** Names of at most two products there that it is like. */
    val like: List<String>,
)
