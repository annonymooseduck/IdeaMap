package com.hinz.ideamap.probe

import com.hinz.ideamap.redaction.RedactionRules
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ProbePrivacyScanTest {
    private val transcript = "Ari passed the keys to Véa at Stillwater Hall."
    private val case = ProbeCase("scan", "Transcript data:\n$transcript", RedactionRules.nerPrompt)

    @Test fun constrainsOnlyPrivacyScanAndUsesTranscriptAsData() {
        val ordinary = ProbeCase("ordinary", "Transcript data:\n$transcript", "Clean up the transcript.")
        assertEquals("", ordinary.qwenGrammar())
        assertTrue(case.qwenGrammar().startsWith("root ::="))
        assertTrue(case.qwenPrompt().contains(transcript))
        assertTrue(case.qwenPrompt().endsWith("<think>\n\n</think>\n\n"))
    }

    @Test fun acceptsExactSpansAndRecordsRejectedResponses() {
        val valid = JSONObject().put("output", """[{"text":"Véa","kind":"PERSON"}]""")
        annotatePrivacyScan(case, valid)
        assertTrue(valid.getBoolean("privacyScanAccepted"))
        assertEquals(1, valid.getInt("privacyScanEntityCount"))
        val invalid = JSONObject().put("output", """[{"text":"Not present","kind":"PERSON"}]""")
        annotatePrivacyScan(case, invalid)
        assertFalse(invalid.getBoolean("privacyScanAccepted"))
        assertFalse(invalid.has("privacyScanEntityCount"))
        assertTrue(invalid.getString("output").contains("Not present"))
    }
}
