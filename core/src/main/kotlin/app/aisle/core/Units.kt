package app.aisle.core

enum class Dimension { WEIGHT, VOLUME, COUNT }

/** [toBase] converts to the dimension's base unit: grams, millilitres or pieces. */
enum class SizeUnit(val dimension: Dimension, val toBase: Double, val label: String) {
    G(Dimension.WEIGHT, 1.0, "g"),
    KG(Dimension.WEIGHT, 1000.0, "kg"),
    OZ(Dimension.WEIGHT, 28.349523125, "oz"),
    LB(Dimension.WEIGHT, 453.59237, "lb"),
    ML(Dimension.VOLUME, 1.0, "ml"),
    L(Dimension.VOLUME, 1000.0, "L"),
    FL_OZ(Dimension.VOLUME, 29.5735295625, "fl oz"),
    PT(Dimension.VOLUME, 473.176473, "pt"),
    QT(Dimension.VOLUME, 946.352946, "qt"),
    GAL(Dimension.VOLUME, 3785.411784, "gal"),
    COUNT(Dimension.COUNT, 1.0, "ct"),
}

/** Package size. "6 x 330 ml" is amount=330, unit=ML, packs=6. */
data class PackSize(val amount: Double, val unit: SizeUnit, val packs: Int = 1) {
    val dimension: Dimension get() = unit.dimension
    val baseAmount: Double get() = amount * packs * unit.toBase
}

/** A price for [per] of [unit], in fractional cents because unit prices need it. "21.8¢/oz" is 21.8 per 1 OZ. */
data class UnitPrice(val cents: Double, val unit: SizeUnit, val per: Double = 1.0) {
    val dimension: Dimension get() = unit.dimension
    val centsPerBase: Double get() = cents / (per * unit.toBase)
}

/** "2 for $5" is quantity=2, totalCents=500. */
data class MultiBuy(val quantity: Int, val totalCents: Long)
