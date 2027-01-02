package gr.addressai.engine

/** One field as the two engines read it. [value] stays empty when they contradict each other. */
data class Field(val value: String, val options: List<String>, val agreed: Boolean)

/** The address of one receipt. Nothing here is invented or taken from unlabelled text. */
data class Extraction(val street: Field, val number: Field, val area: Field, val postal: Field) {
    /** Both engines read the same street and number. */
    val sure get() = street.agreed && number.agreed
    val found get() = street.value.isNotEmpty() || street.options.isNotEmpty()

    companion object {
        private const val LATIN = "ABEZHIKMNOPTYX"
        private const val GREEK = "ΑΒΕΖΗΙΚΜΝΟΡΤΥΧ"
        private val streetShape = Regex("[Α-Ω0-9 .'’\\-]+")
        private val numberShape = Regex("\\d{1,3}[Α-Δ]?([-/]\\d{1,3}[Α-Δ]?)?")

        /** A street that is not clean Greek is rejected rather than shown as gibberish. */
        fun cleanStreet(raw: String?): String? {
            if (raw == null) return null
            val s = raw.split(" ").joinToString(" ") { word ->
                if (word.all { !it.isLetter() || it in LATIN || GreekText.isGreek(it) })
                    word.map { c -> LATIN.indexOf(c).let { if (it >= 0) GREEK[it] else c } }.joinToString("")
                else word
            }.trim()
            return s.takeIf { streetShape.matches(it) && it.count(GreekText::isGreek) >= 3 }
        }

        fun cleanNumber(raw: String?): String? = raw?.takeIf { numberShape.matches(it) }

        private fun field(a: String?, b: String?, trusted: Boolean): Field {
            fun key(s: String) = s.replace(" ", "").replace(".", "")
            return when {
                a != null && b != null && key(a) == key(b) -> Field(a, emptyList(), trusted)
                a != null && b != null -> Field("", listOf(a, b), false)
                else -> Field(a ?: b ?: "", emptyList(), false)
            }
        }

        fun of(first: String, second: String): Extraction {
            val a = AddressParser.receipt(first)
            val b = AddressParser.receipt(second)
            val labelled = Warning.LABEL_GUESS !in a.warnings && Warning.LABEL_GUESS !in b.warnings
            return Extraction(
                field(cleanStreet(a.street), cleanStreet(b.street), labelled),
                field(cleanNumber(a.number), cleanNumber(b.number), labelled),
                field(a.area, b.area, true),
                field(a.postalCode, b.postalCode, true)
            )
        }

        /** Text handed to Google Maps. */
        fun query(street: String, number: String, area: String, postal: String, city: String): String {
            val place = listOf(postal, area).filter { it.isNotBlank() }.joinToString(" ")
            val town = city.trim().takeUnless { GreekText.normalize(it) == GreekText.normalize(area.trim()) }.orEmpty()
            return listOf("${street.trim()} ${number.trim()}".trim(), place, town, "Ελλάδα")
                .filter { it.isNotBlank() }.joinToString(", ")
        }
    }
}
