package app.tuji.android.capture

import app.tuji.android.credits.CreditCaptureModel
import org.junit.Assert.assertEquals
import org.junit.Test

/** 人工校正's name: what may be sent, and when the form says why it may not. */
class CaptureNameTest {

    private fun form(lemma: String) =
        CreditCaptureModel.State(selectedCandidateId = "c1", lemma = lemma, displayZhHant = "水壺")

    @Test fun `a name the server refuses cannot be sent`() {
        // Hyphen, full-width, en and em dash, and any of them with spaces.
        for (name in listOf("", "  ", "-", " - ", "－", "–—", "- -")) {
            assertEquals("\"$name\"", false, form(name).canConfirm)
        }
    }

    @Test fun `a name with anything else in it can`() {
        // The Japanese long mark is a letter, not a dash.
        for (name in listOf("kettle", "T-shirt", "ー", "１", "-a")) {
            assertEquals("\"$name\"", true, form(name).canConfirm)
        }
    }

    @Test fun `only a name made of dashes needs the reason spelled out`() {
        assertEquals(true, form("- -").nameIsOnlyDashes)
        // An empty field already says what is missing.
        assertEquals(false, form(" ").nameIsOnlyDashes)
        assertEquals(false, form("T-shirt").nameIsOnlyDashes)
    }
}
