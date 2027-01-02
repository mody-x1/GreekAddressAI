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

    @Test fun deliveryReceipt() {
        val r = AddressParser.parse("ΗΜΕΡΟΜΗΝΙΑ: 22/12/26\nΔΙΕΥΘ:ΜΕΓΑΛΟΥ ΑΛΕΞΑΝΔΡΟΥ 48\nΤΗΛΕΦΩΝΟ: 6900000000\nΠΕΡΙΟΧΗ:ΑΓ ΣΟΦΙΑ, ΟΡ.:3\nΣΥΝΟΛΟ: 16,70")
        assertEquals("ΜΕΓΑΛΟΥ ΑΛΕΞΑΝΔΡΟΥ", r.street)
        assertEquals("48", r.number)
        assertEquals("ΑΓΙΑ ΣΟΦΙΑ", r.area)
        assertEquals("3", r.floor)
        assertNull(r.postalCode)
    }

    @Test fun receiptWithoutAddressLabelIsNotGuessed() {
        val r = AddressParser.parse("ΗΜΕΡΟΜΗΝΙΑ 22/12/96 33\n1 ΜΠΙΦΤΕΚΙ\nΣΥΝΟΛΟ: 16,70")
        assertNull(r.street); assertNull(r.number)
    }

    @Test fun numberFarToTheRightStaysOnItsRow() {
        val text = Rows.build(listOf(
            Word("48", 760, 92, 790, 122), Word("ΔΙΕΥΘ:ΜΕΓΑΛΟΥ", 340, 100, 480, 130),
            Word("ΑΛΕΞΑΝΔΡΟΥ", 490, 97, 575, 127), Word("ΤΗΛΕΦΩΝΟ:", 340, 280, 450, 300)))
        assertEquals("ΔΙΕΥΘ:ΜΕΓΑΛΟΥ ΑΛΕΞΑΝΔΡΟΥ 48\nΤΗΛΕΦΩΝΟ:", text)
    }

    @Test fun floorWrittenWithoutPunctuation() =
        assertEquals("3", AddressParser.parse("ΔΙΕΥΘ ΕΡΜΟΥ 5\nΠΕΡΙΟΧΗ ΑΘΗΝΑ ΟΡ3").floor)

    // seen in the on-device OCR test: Ι of ΠΕΡΙΟΧΗ read as Τ
    @Test fun areaLabelMisreadByOcr() =
        assertEquals("ΑΓΙΑ ΣΟΦΙΑ", AddressParser.parse("ΔΙΕΥΘ:ΕΡΜΟΥ 5\nΠΕΡΤΟΧΗ:ΑΓ ΣΟΦΙΑ, ΟΡ. :3").area)

    @Test fun surerReadingWinsEachRow() {
        val normal = listOf(Word("ΠΤΙ", 0, 0, 100, 40, 20f), Word("ΣΥΝΟΛΟ", 0, 60, 100, 80, 90f))
        val wide = listOf(Word("ΔΙΕΥΘ", 0, 2, 100, 41, 85f), Word("ΣΥΝΟΛΩ", 0, 61, 100, 81, 40f))
        assertEquals("ΔΙΕΥΘ\nΣΥΝΟΛΟ", Rows.text(Rows.best(normal, wide)))
    }

    // as read by the on-device test
    @Test fun floorAfterDashes() =
        assertEquals("3", AddressParser.parse("ΔΙΕΥΘ:ΕΡΜΟΥ 5\nΠΕΡΙΟΧΗ-ΑΓ ΣΟΦΙΑ, ΟΡ --3").floor)

    // exactly as read from a real photo: the label itself is spoiled
    @Test fun spoiledAddressLabel() {
        val r = AddressParser.parse("----- : ΜΡΥΒ:ΜΕΓΑΛΟΥ ΑΛΕΞΑΝΔΡΟΥ 48\n5 ΚΑΛΑΜΑΚΙ ΧΡΙΡΤΝΟ\nσυνΩωλΩ: 16, {0")
        assertEquals("ΜΕΓΑΛΟΥ ΑΛΕΞΑΝΔΡΟΥ", r.street)
        assertEquals("48", r.number)
        assertTrue(Warning.LABEL_GUESS in r.warnings)
    }

    @Test fun labelledRowBeatsSurerNoise() {
        val normal = listOf(Word("ΠΕΡΙΟΧΗ:ΑΓ", 0, 0, 100, 20, 40f), Word("ΠΤΙ", 0, 60, 100, 100, 90f))
        val wide = listOf(Word("ΠΕΠ", 0, 0, 100, 20, 80f), Word("ΔΙΕΥΘ:ΕΡΜΟΥ", 0, 60, 100, 100, 30f))
        assertEquals("ΠΕΡΙΟΧΗ:ΑΓ\nΔΙΕΥΘ:ΕΡΜΟΥ", Rows.text(Rows.best(normal, wide)))
    }

    @Test fun misreadNeighbourhoodIsCorrectedAndFlagged() {
        val r = AddressParser.parse("ΔΙΕΥΘ:ΕΡΜΟΥ 5\nΠΕΡΙΟΧΗ:ΑΓ ΣΟΦΤΑ, ΟΡ.:3")
        assertEquals("ΑΓΙΑ ΣΟΦΙΑ", r.area)
        assertTrue(Warning.SPELLING_GUESS in r.warnings)
    }

    private fun reading(a: String, b: String) = Consensus.combine(AddressParser.parse(a), AddressParser.parse(b))
    private val receipt = "ΔΙΕΥΘ:ΕΡΜΟΥ 25\nΠΕΡΙΟΧΗ:ΑΘΗΝΑ"

    @Test fun enginesThatAgreeMayGoOn() = assertTrue(reading(receipt, receipt).agreed)

    @Test fun differentNumbersNeverGoOn() {
        val r = reading(receipt, receipt.replace("25", "23"))
        assertFalse(r.agreed)
        assertEquals(40, r.fields["number"])
    }

    @Test fun oneEngineAloneNeverGoesOn() = assertFalse(reading(receipt, "").agreed)

    @Test fun cityOnlyWhenWritten() {
        assertEquals("ΑΘΗΝΑ", AddressParser.parse(receipt).city)
        assertNull(AddressParser.parse("ΔΙΕΥΘ:ΕΡΜΟΥ 25\nΠΕΡΙΟΧΗ:ΑΓ ΣΟΦΙΑ").city)
    }

    private fun read(a: String, b: String) = Extraction.of(a, b)

    @Test fun sameReadingIsSure() {
        val e = read(receipt, receipt)
        assertTrue(e.sure)
        assertEquals("ΕΡΜΟΥ", e.street.value)
        assertEquals("25", e.number.value)
    }

    @Test fun conflictingNumbersAreNeverChosen() {
        val e = read(receipt, receipt.replace("25", "258"))
        assertEquals("", e.number.value)
        assertEquals(listOf("25", "258"), e.number.options)
        assertFalse(e.sure)
    }

    @Test fun textWithoutAddressLabelGivesNothing() =
        assertFalse(read("ΕΡΜΟΥ 25 ΑΘΗΝΑ", "ΚΑΛΑΜΑΚΙ 2").found)

    @Test fun gibberishIsNotShown() {
        assertNull(Extraction.cleanStreet("ΕΡ#Q~ΟΥ"))
        assertNull(Extraction.cleanStreet("WQLF"))
        assertEquals("ΕΡΜΟΥ", Extraction.cleanStreet("EPMOY"))
    }

    @Test fun numberOnTheRowAbove() =
        assertEquals("48", AddressParser.receipt("48\nΔΙΕΥΘ:ΕΡΜΟΥ\nΠΕΡΙΟΧΗ:ΑΘΗΝΑ").number)

    @Test fun mapsTextHasCityOnce() {
        assertEquals("ΕΡΜΟΥ 5, ΑΓΙΑ ΣΟΦΙΑ, Πάτρα, Ελλάδα", Extraction.query("ΕΡΜΟΥ", "5", "ΑΓΙΑ ΣΟΦΙΑ", "", "Πάτρα"))
        assertEquals("ΕΡΜΟΥ 5, ΑΘΗΝΑ, Ελλάδα", Extraction.query("ΕΡΜΟΥ", "5", "ΑΘΗΝΑ", "", "Αθήνα"))
    }
}
