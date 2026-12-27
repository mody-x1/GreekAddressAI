package gr.addressai.engine

/** Known areas. postalPrefixes is used only to WARN, never to fill in data. */
data class Area(val name: String, val aliases: List<String> = emptyList(), val postalPrefixes: List<String> = emptyList(),
    /** false for neighbourhoods that map services rarely name. */
    val mustMatch: Boolean = true)

object Areas {
    val all = listOf(
        Area("ΑΘΗΝΑ", listOf("ΑΘΗΝΩΝ", "ATHENS", "ATHINA"), listOf("10", "11")),
        Area("ΠΕΙΡΑΙΑΣ", listOf("ΠΕΙΡΑΙΑ", "ΠΕΙΡΑΙΕΥΣ", "PIRAEUS"), listOf("185", "186")),
        Area("ΚΕΡΑΤΣΙΝΙ", listOf("ΚΕΡΑΤΣΙΝΙΟΥ", "KERATSINI"), listOf("187")),
        Area("ΔΡΑΠΕΤΣΩΝΑ", postalPrefixes = listOf("186")),
        Area("ΝΙΚΑΙΑ", listOf("ΝΙΚΑΙΑΣ"), listOf("184")),
        Area("ΚΟΡΥΔΑΛΛΟΣ", listOf("ΚΟΡΥΔΑΛΛΟΥ"), listOf("181")),
        Area("ΠΕΡΑΜΑ", listOf("ΠΕΡΑΜΑΤΟΣ"), listOf("188")),
        Area("ΑΜΦΙΑΛΗ", postalPrefixes = listOf("187")),
        Area("ΑΓΙΑ ΣΟΦΙΑ", listOf("ΑΓ ΣΟΦΙΑ", "ΑΓ. ΣΟΦΙΑ"), mustMatch = false),
        Area("ΤΑΜΠΟΥΡΙΑ"), Area("ΚΟΥΚΑΚΙ"), Area("ΚΥΨΕΛΗ"), Area("ΠΑΓΚΡΑΤΙ"), Area("ΕΞΑΡΧΕΙΑ"),
        Area("ΑΜΠΕΛΟΚΗΠΟΙ"), Area("ΠΑΤΗΣΙΑ"), Area("ΚΑΤΩ ΠΑΤΗΣΙΑ"), Area("ΑΝΩ ΠΑΤΗΣΙΑ"),
        Area("ΚΑΛΛΙΘΕΑ", postalPrefixes = listOf("176")), Area("ΝΕΑ ΣΜΥΡΝΗ", postalPrefixes = listOf("171")),
        Area("ΠΑΛΑΙΟ ΦΑΛΗΡΟ", postalPrefixes = listOf("175")), Area("ΜΟΣΧΑΤΟ"), Area("ΓΛΥΦΑΔΑ"),
        Area("ΜΑΡΟΥΣΙ"), Area("ΧΑΛΑΝΔΡΙ", postalPrefixes = listOf("152")),
        Area("ΠΕΡΙΣΤΕΡΙ", postalPrefixes = listOf("121")), Area("ΑΙΓΑΛΕΩ", postalPrefixes = listOf("122")),
        Area("ΘΕΣΣΑΛΟΝΙΚΗ", postalPrefixes = listOf("54", "55", "56")), Area("ΠΑΤΡΑ"), Area("ΗΡΑΚΛΕΙΟ"), Area("ΛΑΡΙΣΑ")
    )

    /** Returns the area and whether a spelling mistake had to be tolerated. */
    fun find(text: String): Pair<Area, Boolean>? {
        all.firstOrNull { text == it.name || text in it.aliases }?.let { return it to false }
        if (text.length < 6 || text.any(Char::isDigit)) return null
        val close = all.filter { a -> (a.aliases + a.name).any { GreekText.distance(text, it) <= if (text.length >= 9) 2 else 1 } }
        return close.singleOrNull()?.let { it to true }
    }
}
