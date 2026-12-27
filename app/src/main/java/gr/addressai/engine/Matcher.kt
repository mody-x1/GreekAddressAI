package gr.addressai.engine

/** One answer from a geocoding service. */
data class Candidate(
    val label: String,
    val lat: Double,
    val lon: Double,
    val street: String? = null,
    val number: String? = null,
    val postalCode: String? = null,
    /** city, suburb, municipality ... */
    val areas: List<String> = emptyList(),
    /** true for OpenStreetMap data, where a house number is a mapped building, not an estimate. */
    val fromOsm: Boolean = false
)

enum class Verdict { EXACT, AMBIGUOUS, APPROXIMATE, NOT_FOUND }

data class Scored(val candidate: Candidate, val score: Int, val exact: Boolean)
data class MatchResult(val verdict: Verdict, val options: List<Scored>)

/** Never trust the geocoder: check its answer against what was actually written. */
object Matcher {
    private val generic = setOf("ΟΔΟΣ", "ΛΕΩΦΟΡΟΣ", "ΛΕΩΦ", "ΠΛΑΤΕΙΑ", "ΠΛ")
    private val saints = setOf("ΑΓΙΟΥ", "ΑΓΙΑΣ", "ΑΓΙΩΝ", "ΑΓ", "ΝΕΑ", "ΝΕΟΣ", "ΑΝΩ", "ΚΑΤΩ", "ΠΑΛΑΙΑ")

    private fun words(s: String) = GreekText.normalize(s).split(Regex("[\\s.]+")).filter { it.isNotBlank() && it !in generic }

    fun streetSimilarity(written: String, found: String): Double {
        val a = words(written)
        val b = words(found)
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val full = GreekText.similarity(a.joinToString(" "), b.joinToString(" "))
        // "ΚΟΛΟΚΟΤΡΩΝΗ" may be listed as "ΘΕΟΔΩΡΟΥ ΚΟΛΟΚΟΤΡΩΝΗ". Initials are ignored.
        val core = a.filter { it.length > 1 }
        if (core.isEmpty() || b.size < core.size) return full
        val extra = b.dropLast(core.size)
        val tail = GreekText.similarity(core.joinToString(" "), b.takeLast(core.size).joinToString(" "))
        return if (extra.none { it in saints } && tail >= 0.9) maxOf(full, 0.9) else full
    }

    private fun areaMatches(area: String, c: Candidate): Boolean {
        val names = Areas.all.firstOrNull { it.name == area }?.let { it.aliases + it.name } ?: listOf(area)
        return c.areas.any { GreekText.normalize(it).let { n -> names.any { x -> n == x || n.endsWith(" $x") } } }
    }

    fun match(p: ParsedAddress, candidates: List<Candidate>): MatchResult {
        val street = p.street ?: return MatchResult(Verdict.NOT_FOUND, emptyList())
        val scored = candidates.mapNotNull { c ->
            val sim = c.street?.let { streetSimilarity(street, it) } ?: 0.0
            if (sim < 0.75) return@mapNotNull null
            val numberOk = p.number != null && c.number != null &&
                GreekText.normalize(p.number) == GreekText.normalize(c.number)
            val postalGiven = p.postalCode != null
            val postalOk = postalGiven && c.postalCode?.filter(Char::isDigit) == p.postalCode
            val postalConflict = postalGiven && c.postalCode != null && !postalOk
            val areaOk = p.area != null && areaMatches(p.area, c)
            // an unrelated place: neither the postal code nor the area agrees
            val knownArea = Areas.all.any { it.name == p.area && it.mustMatch }
            if ((postalGiven || knownArea) && !postalOk && !areaOk) return@mapNotNull null
            val exact = sim >= 0.85 && numberOk && (postalOk || areaOk) && !postalConflict
            val score = (sim * 40).toInt() + (if (numberOk) 30 else 0) + (if (postalOk) 20 else 0) + (if (areaOk) 10 else 0)
            Scored(c, score, exact)
        }.sortedByDescending { it.score }
            .distinctBy { "%.4f,%.4f".format(it.candidate.lat, it.candidate.lon) }

        val exact = scored.filter { it.exact }
        val verdict = when {
            scored.isEmpty() -> Verdict.NOT_FOUND
            exact.size == 1 && Warning.POSTAL_AREA_CONFLICT !in p.warnings && Warning.MANY_NUMBERS !in p.warnings &&
                Warning.LABEL_GUESS !in p.warnings -> Verdict.EXACT
            exact.isNotEmpty() -> Verdict.AMBIGUOUS
            p.postalCode == null && p.area == null -> Verdict.AMBIGUOUS
            else -> Verdict.APPROXIMATE
        }
        return MatchResult(verdict, scored.take(5))
    }
}
