package app.aisle.core

/**
 * Stable identity for an item name: "  Whole  Milk " and "whole milk" are the same item.
 * Lower-cases, turns punctuation into spaces and collapses whitespace. Keeps letters and digits of any script.
 */
fun itemKey(name: String): String =
    name.lowercase().replace(Regex("[^\\p{L}\\p{M}\\p{N}]+"), " ").trim()
