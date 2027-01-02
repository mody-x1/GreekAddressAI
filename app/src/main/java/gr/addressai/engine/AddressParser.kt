package gr.addressai.engine

enum class Warning { NO_STREET, NO_NUMBER, NO_AREA_NO_POSTAL, POSTAL_AREA_CONFLICT, OCR_CORRECTED, SPELLING_GUESS, AMBIGUOUS_K, MANY_NUMBERS, LABEL_GUESS }

data class ParsedAddress(
    val street: String? = null,
    val number: String? = null,
    val postalCode: String? = null,
    val area: String? = null,
    val warnings: Set<Warning> = emptySet(),
    /** 0..100: how well the TEXT was understood. It says nothing about the map. */
    val confidence: Int = 0,
    val floor: String? = null,
    val city: String? = null
) {
    /** Only address parts. Names and phone numbers are never included. */
    fun query(): String = listOfNotNull(
        listOfNotNull(street, number).joinToString(" ").ifBlank { null },
        listOfNotNull(postalCode, area).joinToString(" ").ifBlank { null },
        "Ελλάδα"
    ).joinToString(", ")
}

object AddressParser {
    private const val END = "(?![A-ZΑ-Ω])"
    private const val START = "(?<![A-ZΑ-Ω0-9])"
    private fun abbr(pattern: String) = Regex("$START(?:$pattern)$END\\.?")

    private val phoneLabel = Regex("$START(ΤΗΛ|ΚΙΝ|TEL)$END\\.?\\s*:?[\\d +\\-]{6,}")
    private val phone = Regex("(?<!\\d)(\\+30\\s?)?(69|2\\d)\\d{2}[ \\-]?\\d{3}[ \\-]?\\d{3}(?!\\d)")
    private val noiseLine = abbr("ΟΡΟΦΟΣ|ΟΡ\\.|ΚΟΥΔΟΥΝΙ|ΥΠΟΨΗ|ΠΑΡΑΛΗΠΤΗΣ|ΟΝΟΜΑ|ΚΟΣ|ΚΑ\\.")
    private val postalRegex = Regex("(?<!\\d)([1-8]\\d{2})[ ]?(\\d{2})(?!\\d)")
    private val postalLabel = abbr("Τ\\.\\s?Κ|ΤΚ|T\\.\\s?K|TK")
    private val addressLabel = abbr("ΔΙΕΥΘΥΝΣΗ|ΔΙΕΥΘ|Δ/ΝΣΗ|ΠΕΡΙΟΧΗ|ΠΕΡ\\.|ΔΗΜΟΣ|ΔΗΜΟΥ")
    private val streetMarker = abbr("ΟΔΟΣ|ΟΔΟΥ|ΟΔ")
    private val cities = setOf("ΑΘΗΝΑ", "ΠΕΙΡΑΙΑΣ", "ΘΕΣΣΑΛΟΝΙΚΗ", "ΠΑΤΡΑ", "ΗΡΑΚΛΕΙΟ", "ΛΑΡΙΣΑ", "ΚΕΡΑΤΣΙΝΙ",
        "ΝΙΚΑΙΑ", "ΚΟΡΥΔΑΛΛΟΣ", "ΠΕΡΑΜΑ", "ΚΑΛΛΙΘΕΑ", "ΠΕΡΙΣΤΕΡΙ", "ΑΙΓΑΛΕΩ", "ΓΛΥΦΑΔΑ", "ΜΑΡΟΥΣΙ", "ΧΑΛΑΝΔΡΙ")
    private val numberLabel = abbr("ΑΡΙΘΜΟΣ|ΑΡΙΘΜ|ΑΡΙΘ|ΑΡ|NO")
    private val numberToken = Regex("\\d{1,4}([Α-ΩA-Z])?([-/]\\d{1,4}[Α-ΩA-Z]?)?")

    // Printed delivery receipts: every field has its own label.
    // A/E/Y/O may come back as Latin letters, so the patterns accept both.
    private val streetField = Regex("$START[ΔA]?[ΙI1][EΕ][YΥ]Θ(?:[YΥ]N[ΣS]H)?\\s*[.:;]+|$START[ΔA][ΙI1][EΕ][YΥ]Θ(?:[YΥ][ΝN]ΣΗ)?$END[.:;]*")
    private val areaField = Regex("$START[ΠN][EΕ][PΡ][ΙI1ΤT][OΟ][XΧ][HΗ]Ξ?\\s*[.:;]*")
    private val floorField = Regex("$START(?:[OΟ]Ρ[OΟ]Φ[OΟ]Σ|[OΟ][PΡ](?=[ .:\\-]{0,4}\\d))[ .:\\-]*(\\d{1,2})(?!\\d)")
    private val receiptMarker = Regex("ΣΥΝΟΛΟ|ΗΜΕΡΟΜΗΝΙΑ|(?<!\\d)\\d{1,2}/\\d{1,2}/\\d{2,4}(?!\\d)")

    private fun clean(s: String) = s.replace(Regex("\\s+"), " ").trim(' ', '.', ',', ':', ';', '-', '|')

    /** Reads only the labelled fields. Anything not found stays empty. */
    private fun parseReceipt(lines: List<String>): ParsedAddress {
        val warnings = mutableSetOf<Warning>()
        var street: String? = null
        var number: String? = null
        var area: String? = null
        var postal: String? = null
        var floor: String? = null
        for ((i, line) in lines.withIndex()) {
            if (floor == null) floor = floorField.find(line)?.groupValues?.get(1)
            val s = streetField.find(line)
            val a = areaField.find(line)
            if (s != null && street == null) {
                val words = clean(line.substring(s.range.last + 1)).split(" ").map { it.trim(',', '.') }
                    .filter { it.isNotBlank() }.toMutableList()
                val at = words.indexOfLast { numberToken.matches(it) }
                if (at >= 0) number = words.removeAt(at)
                street = clean(expand(words.joinToString(" "))).ifBlank { null }
                // the number alone on the next row (slightly lower on the paper)
                if (number == null) number = listOfNotNull(lines.getOrNull(i + 1), lines.getOrNull(i - 1))
                    .map(::clean).firstOrNull { numberToken.matches(it) }
            } else if (a != null && area == null) {
                var rest = line.substring(a.range.last + 1).replace(floorField, " ")
                postalRegex.find(rest)?.let {
                    postal = it.groupValues[1] + it.groupValues[2]
                    rest = rest.removeRange(it.range)
                }
                area = clean(rest.substringBefore(',')).ifBlank { null }
                area?.let { written -> Areas.find(written)?.let { found ->
                    area = found.first.name
                    if (found.second) warnings += Warning.SPELLING_GUESS
                } }
            }
        }
        if (street == null) guessStreet(lines)?.let {
            street = expand(it.first).trim()
            number = it.second
            warnings += Warning.LABEL_GUESS
        }
        return result(street, number, postal, area, Areas.all.firstOrNull { it.name == area }, warnings, floor)
    }

    private val otherLabel = Regex("ΤΗΛ|ΟΝΟΜ|ΩΡΑ|ΗΜΕΡ|ΜΗΝΙΑ|ΣΥΝ|ΑΠΟΔ|ΠΕΡ|ΚΟΥΔ")
    private val guessedStreet = Regex("((?:[Α-Ω0-9]+ ){0,2}[Α-Ω]{4,}(?: [Α-Ω]{3,}){0,3}) (\\d{1,3}[Α-Δ]?)")

    /**
     * OCR sometimes spoils the word ΔΙΕΥΘ itself. On a receipt, the one line shaped
     * "something: STREET NAME 75" is then offered as the address, flagged for checking.
     */
    private fun guessStreet(lines: List<String>): Pair<String, String>? = lines.mapNotNull { line ->
        val colon = line.lastIndexOf(':')
        if (colon < 0 || otherLabel.containsMatchIn(line.substring(0, colon))) null
        else guessedStreet.matchEntire(clean(line.substring(colon + 1)))?.destructured?.let { (s, n) -> s to n }
    }.singleOrNull()

    private fun expand(line: String): String {
        var s = line
        s = s.replace(abbr("ΛΕΩΦΟΡΟΣ|ΛΕΩΦ|Λ\\."), " ΛΕΩΦΟΡΟΣ ")
        s = s.replace(abbr("ΠΛΑΤΕΙΑ|ΠΛ\\."), " ΠΛΑΤΕΙΑ ")
        s = s.replace(abbr("ΣΤ\\."), " ΣΤΑΘΜΟΣ ")
        return s
    }

    private fun prepare(raw: String, warnings: MutableSet<Warning>): String {
        var text = GreekText.normalize(raw)
        text = text.replace(phoneLabel, " ").replace(phone, " ")

        // OCR clean-up, token by token
        text = text.lines().joinToString("\n") { line ->
            line.split(Regex("\\s+")).joinToString(" ") { token ->
                val fixed = GreekText.fixDigits(GreekText.fixLookAlikes(token))
                if (fixed != token) warnings += Warning.OCR_CORRECTED
                fixed
            }
        }
        return text
    }

    /** Reads labelled receipt fields only; any other text gives an empty address. */
    fun receipt(raw: String): ParsedAddress {
        val warnings = mutableSetOf<Warning>()
        return parseReceipt(prepare(raw, warnings).lines())
    }

    fun isStreetRow(row: String) = streetField.containsMatchIn(prepare(row, mutableSetOf()))

    fun isAreaRow(row: String) = areaField.containsMatchIn(prepare(row, mutableSetOf()))

    fun parse(raw: String): ParsedAddress {
        val warnings = mutableSetOf<Warning>()
        var text = prepare(raw, warnings)
        val lines = text.lines()
        val hasStreet = streetField.containsMatchIn(text)
        val hasArea = areaField.containsMatchIn(text)
        if ((hasStreet && hasArea) || ((hasStreet || hasArea) && receiptMarker.containsMatchIn(text)) ||
            (!hasStreet && guessStreet(lines) != null))
            return parseReceipt(lines)
        // A receipt without a readable address label: do not guess from the date or the items
        if (receiptMarker.containsMatchIn(text))
            return result(null, null, null, null, null, warnings, null)
        text = text.replace(postalLabel, "\n")

        var postal: String? = null
        postalRegex.find(text)?.let {
            postal = it.groupValues[1] + it.groupValues[2]
            text = text.removeRange(it.range).let { t -> t.substring(0, it.range.first) + "\n" + t.substring(it.range.first) }
        }

        val segments = text.split(Regex("[\\n,;]+"))
            .filterNot { noiseLine.containsMatchIn(it) }
            .map { expand(it.replace(addressLabel, " ")).replace(Regex("[:]"), " ").replace(Regex("\\s+"), " ").trim(' ', '.', '-') }
            .filter { it.isNotBlank() }
            .toMutableList()

        // Area: a whole segment, or the last words of a segment
        var area: Area? = null
        for (i in segments.indices.reversed()) {
            if (area != null) break
            if (streetMarker.containsMatchIn(segments[i])) continue
            val words = segments[i].split(" ")
            for (n in minOf(3, words.size) downTo 1) {
                val tail = words.takeLast(n).joinToString(" ")
                val found = Areas.find(tail.replace(Regex("^Κ\\. ?"), "ΚΑΤΩ ")) ?: continue
                // "ΑΘΗΝΑΣ 12" style street names are not areas
                val rest = words.dropLast(n).joinToString(" ")
                if (rest.endsWith("ΛΕΩΦΟΡΟΣ") || rest.endsWith("ΠΛΑΤΕΙΑ")) continue
                area = found.first
                if (found.second) warnings += Warning.SPELLING_GUESS
                segments[i] = rest
                break
            }
        }
        segments.removeAll { it.isBlank() }

        // Street segment: marked one first, then one with letters and a number, then any with letters
        fun hasLetters(s: String) = s.replace(numberLabel, "").count { it.isLetter() } >= 3
        val index = segments.indexOfFirst { streetMarker.containsMatchIn(it) }.takeIf { it >= 0 }
            ?: segments.indexOfFirst { it.contains("ΛΕΩΦΟΡΟΣ") || it.contains("ΠΛΑΤΕΙΑ") }.takeIf { it >= 0 }
            ?: segments.indexOfFirst { hasLetters(it) && it.any(Char::isDigit) }.takeIf { it >= 0 }
            ?: segments.indexOfFirst { hasLetters(it) }

        var street: String? = null
        var number: String? = null
        if (index >= 0) {
            var s = segments[index]
            val marker = streetMarker.find(s)
            if (marker != null) s = s.substring(marker.range.last + 1)
            val labelled = Regex("${numberLabel.pattern}\\s*(${numberToken.pattern})").find(s)
            if (labelled != null) {
                number = labelled.groupValues[1]
                s = s.removeRange(labelled.range)
            }
            s = s.replace(numberLabel, " ")
            val words = s.split(" ").filter { it.isNotBlank() }.toMutableList()
            val numbers = words.filter { numberToken.matches(it) }
            if (number == null && numbers.isNotEmpty()) {
                number = numbers.last()
                if (numbers.size > 1) warnings += Warning.MANY_NUMBERS
            }
            words.removeAll { numberToken.matches(it) }
            // number written on its own line
            if (number == null) {
                number = segments.getOrNull(index + 1)?.replace(numberLabel, "")?.trim()?.takeIf { numberToken.matches(it) }
            }
            street = words.joinToString(" ").trim(' ', '.', '-').ifBlank { null }
        }
        if (street != null && Regex("(^| )Κ\\.").containsMatchIn(street!!)) warnings += Warning.AMBIGUOUS_K

        return result(street, number, postal, area?.name, area, warnings, floorField.find(lines.joinToString("\n"))?.groupValues?.get(1))
    }

    private fun result(
        street: String?, number: String?, postal: String?, areaName: String?, area: Area?,
        warnings: MutableSet<Warning>, floor: String?
    ): ParsedAddress {
        if (street == null) warnings += Warning.NO_STREET
        if (number == null) warnings += Warning.NO_NUMBER
        if (postal == null && areaName == null) warnings += Warning.NO_AREA_NO_POSTAL
        val p = postal
        val a = area
        if (p != null && a != null && a.postalPrefixes.isNotEmpty() && a.postalPrefixes.none { p.startsWith(it) })
            warnings += Warning.POSTAL_AREA_CONFLICT

        var score = 0
        if (street != null) score += 40
        if (number != null) score += 25
        if (postal != null) score += 20
        if (areaName != null) score += 15
        if (Warning.OCR_CORRECTED in warnings) score -= 5
        if (Warning.SPELLING_GUESS in warnings) score -= 10
        if (Warning.AMBIGUOUS_K in warnings) score -= 10
        if (Warning.MANY_NUMBERS in warnings) score -= 15
        if (Warning.LABEL_GUESS in warnings) score -= 20
        if (Warning.POSTAL_AREA_CONFLICT in warnings) score -= 30
        // a city is only reported when it was actually written
        return ParsedAddress(street, number, postal, areaName, warnings, score.coerceIn(0, 100), floor,
            areaName?.takeIf { it in cities })
    }
}
