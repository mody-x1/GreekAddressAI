package gr.addressai

import gr.addressai.engine.*
import org.junit.Assert.*
import org.junit.Test

class EngineTest {
    private fun check(input: String, street: String?, number: String?, postal: String?, area: String?) {
        val r = AddressParser.parse(input)
        assertEquals("street of <$input>", street, r.street)
        assertEquals("number of <$input>", number, r.number)
        assertEquals("postal of <$input>", postal, r.postalCode)
        assertEquals("area of <$input>", area, r.area)
    }

    @Test fun abbreviations() {
        check("ΟΔ. ΚΟΛΟΚΟΤΡΩΝΗ ΑΡ. 12, Τ.Κ. 18535, ΠΕΙΡΑΙΑΣ", "ΚΟΛΟΚΟΤΡΩΝΗ", "12", "18535", "ΠΕΙΡΑΙΑΣ")
        check("Διεύθ.: Λεωφ. Δημοκρατίας 67\nΤΚ 187 56 Κερατσίνι", "ΛΕΩΦΟΡΟΣ ΔΗΜΟΚΡΑΤΙΑΣ", "67", "18756", "ΚΕΡΑΤΣΙΝΙ")
        check("ΠΛ. ΚΟΡΑΗ 3 ΠΕΙΡΑΙΑ", "ΠΛΑΤΕΙΑ ΚΟΡΑΗ", "3", null, "ΠΕΙΡΑΙΑΣ")
    }

    @Test fun unusualOrder() {
        check("18535 ΠΕΙΡΑΙΑΣ, 12 ΚΟΛΟΚΟΤΡΩΝΗ", "ΚΟΛΟΚΟΤΡΩΝΗ", "12", "18535", "ΠΕΙΡΑΙΑΣ")
        check("Αθήνα\n10558\nΕρμού 25", "ΕΡΜΟΥ", "25", "10558", "ΑΘΗΝΑ")
    }

    @Test fun numbersInsideStreetNames() {
        check("25ης Μαρτίου 14Α, Κερατσίνι", "25ΗΣ ΜΑΡΤΙΟΥ", "14Α", null, "ΚΕΡΑΤΣΙΝΙ")
    }

    @Test fun ocrMistakes() {
        // Latin look-alikes, letter O instead of zero, capital I instead of one
        check("EPMOY I2, 1O558 AΘHNA", "EPMOY", "12", "10558", "ΑΘΗΝΑ")
        check("ΕΡΜOΥ 1O, 10558 ΑΘΗΝΑ", "ΕΡΜΟΥ", "10", "10558", "ΑΘΗΝΑ")
    }

    @Test fun spellingMistakeInArea() {
        val r = AddressParser.parse("Ερμού 5, Κερατσίνη")
        assertEquals("ΚΕΡΑΤΣΙΝΙ", r.area)
        assertTrue(Warning.SPELLING_GUESS in r.warnings)
    }

    @Test fun namesAndPhonesAreNotSent() {
        val r = AddressParser.parse("ΥΠΟΨΗ: ΠΑΠΑΔΟΠΟΥΛΟΣ\nΤΗΛ. 6941234567\nΟΔΟΣ ΑΘΗΝΑΣ 8, ΑΘΗΝΑ 10551\n3ος ΟΡΟΦΟΣ")
        assertEquals("ΑΘΗΝΑΣ 8, 10551 ΑΘΗΝΑ, Ελλάδα", r.query())
    }

    @Test fun missingDataIsNotGuessed() {
        val r = AddressParser.parse("ΟΔΟΣ ΕΡΜΟΥ")
        assertNull(r.number); assertNull(r.postalCode); assertNull(r.area)
        assertTrue(r.confidence < 50)
        assertNull(AddressParser.parse("").street)
    }

    @Test fun contextOfKAndConflicts() {
        assertTrue(Warning.AMBIGUOUS_K in AddressParser.parse("Κ. Παλαμά 4, Αθήνα").warnings)
        assertEquals("ΚΑΤΩ ΠΑΤΗΣΙΑ", AddressParser.parse("Αχαρνών 300, Κ. Πατήσια").area)
        assertTrue(Warning.POSTAL_AREA_CONFLICT in AddressParser.parse("Ερμού 5, 18756 Αθήνα").warnings)
    }

    private val good = Candidate("a", 37.94, 23.64, "Θεοδώρου Κολοκοτρώνη", "12", "185 35", listOf("Πειραιάς"))
    private val parsed = AddressParser.parse("Κολοκοτρώνη 12, 18535 Πειραιάς")

    @Test fun exactMatch() = assertEquals(Verdict.EXACT, Matcher.match(parsed, listOf(good)).verdict)

    @Test fun wrongNumberIsOnlyApproximate() =
        assertEquals(Verdict.APPROXIMATE, Matcher.match(parsed, listOf(good.copy(number = null))).verdict)

    @Test fun sameStreetInAnotherTownIsRejected() = assertEquals(Verdict.NOT_FOUND,
        Matcher.match(parsed, listOf(good.copy(postalCode = "26221", areas = listOf("Πάτρα")))).verdict)

    @Test fun similarStreetIsRejected() {
        assertEquals(Verdict.NOT_FOUND, Matcher.match(parsed, listOf(good.copy(street = "Κουντουριώτου"))).verdict)
        assertTrue(Matcher.streetSimilarity("ΔΗΜΗΤΡΙΟΥ", "Αγίου Δημητρίου") < 0.75)
    }

    @Test fun noAreaNeverExact() {
        val r = Matcher.match(AddressParser.parse("Κολοκοτρώνη 12"), listOf(good))
        assertEquals(Verdict.AMBIGUOUS, r.verdict)
    }

    @Test fun twoExactPlacesAreAmbiguous() = assertEquals(Verdict.AMBIGUOUS,
        Matcher.match(parsed, listOf(good, good.copy(lat = 37.95))).verdict)
}
