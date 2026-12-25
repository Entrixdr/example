package app.aisle.data

import java.text.Normalizer
import java.util.Locale

/** The Open Food Facts tag for the locale's country, such as "en:united-states", or null when there is none. */
internal fun countryTag(locale: Locale): String? {
    val code = locale.country
    if (code !in isoCountries) return null
    val name = differentNames[code] ?: Normalizer
        .normalize(Locale.Builder().setRegion(code).build().getDisplayCountry(Locale.ENGLISH), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .lowercase(Locale.ROOT)
        .replace(Regex("[^a-z0-9]+"), "-")
        .trim('-')
    return "en:$name"
}

private val isoCountries = Locale.getISOCountries().toSet()

/** Countries whose tag is not their English display name. From the Open Food Facts countries taxonomy. */
private val differentNames = mapOf(
    "AG" to "antigua-and-barbuda",
    "AQ" to "antarctic",
    "BA" to "bosnia-and-herzegovina",
    "BL" to "saint-barthelemy",
    "BS" to "the-bahamas",
    "CD" to "democratic-republic-of-the-congo",
    "CG" to "republic-of-the-congo",
    "CZ" to "czech-republic",
    "FM" to "federated-states-of-micronesia",
    "GS" to "south-georgia-and-the-south-sandwich-islands",
    "HK" to "hong-kong",
    "HM" to "heard-island-and-mcdonald-islands",
    "KN" to "saint-kitts-and-nevis",
    "LC" to "saint-lucia",
    "MF" to "saint-martin",
    "MK" to "north-macedonia",
    "MM" to "myanmar",
    "MO" to "macau",
    "PM" to "saint-pierre-and-miquelon",
    "PN" to "pitcairn",
    "PS" to "state-of-palestine",
    "SH" to "saint-helena",
    "SJ" to "svalbard-and-jan-mayen",
    "ST" to "sao-tome-and-principe",
    "SZ" to "swaziland",
    "TC" to "turks-and-caicos-islands",
    "TF" to "french-southern-and-antarctic-lands",
    "TR" to "turkey",
    "TT" to "trinidad-and-tobago",
    "UM" to "united-states-minor-outlying-islands",
    "VC" to "saint-vincent-and-the-grenadines",
    "VI" to "virgin-islands-of-the-united-states",
    "WF" to "wallis-and-futuna",
)
