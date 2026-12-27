package gr.addressai.engine

/** Confidence per field, 0..100. Based only on what the two engines actually read. */
data class Reading(val address: ParsedAddress, val fields: Map<String, Int>, val agreed: Boolean)

/**
 * Compares the address read by the primary engine (PaddleOCR) and the second one (Tesseract).
 * Nothing is invented: each value comes from one of them; agreement raises its score.
 */
object Consensus {
    private fun same(a: String, b: String) = GreekText.normalize(a).replace(" ", "") == GreekText.normalize(b).replace(" ", "")

    private fun field(a: String?, b: String?): Pair<String?, Int> = when {
        a != null && b != null -> if (same(a, b)) a to 95 else a to 40
        a != null -> a to 60
        b != null -> b to 45
        else -> null to 0
    }

    fun combine(primary: ParsedAddress, second: ParsedAddress): Reading {
        val street = field(primary.street, second.street)
        val number = field(primary.number, second.number)
        val postal = field(primary.postalCode, second.postalCode)
        val area = field(primary.area, second.area)
        val floor = field(primary.floor, second.floor)
        val city = field(primary.city, second.city)
        val source = if (primary.street != null) primary else second
        // safe to go on without the user: both engines read the same street and number from a labelled row
        val agreed = street.second == 95 && number.second == 95 &&
            Warning.LABEL_GUESS !in primary.warnings && Warning.LABEL_GUESS !in second.warnings &&
            (area.second == 95 || postal.second == 95)
        val warnings = source.warnings.toMutableSet()
        if (street.first != null) warnings -= Warning.NO_STREET
        if (number.first != null) warnings -= Warning.NO_NUMBER
        if (area.first != null || postal.first != null) warnings -= Warning.NO_AREA_NO_POSTAL
        val merged = ParsedAddress(street.first, number.first, postal.first, area.first, warnings,
            (street.second * 40 + number.second * 35 + maxOf(area.second, postal.second) * 25) / 100,
            floor.first, city.first)
        return Reading(merged, mapOf("street" to street.second, "number" to number.second,
            "area" to area.second, "postal" to postal.second, "city" to city.second), agreed)
    }
}
