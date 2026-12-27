package com.hinz.ideamap.gemini

import org.junit.Assert.*
import org.junit.Test

class SourceQuoteTest {
    @Test fun formattingCanDifferWhileWordsMustStayIntact() {
        assertTrue(SourceQuote.matches("We’ll use CPU, then GPU.\nNext step.", "we'll use cpu then gpu"))
        assertFalse(SourceQuote.matches("Use CPU, not GPU", "Use CPU GPU"))
        assertFalse(SourceQuote.matches("Bring 12 chairs", "Bring 20 chairs"))
        assertFalse(SourceQuote.matches("Choose a model", "Choose the model"))
        assertFalse(SourceQuote.matches("A note", ""))
    }
    @Test fun highlightsOnlyOneVerifiedPassage() {
        val transcript = "Earlier context. We’ll bring 12 chairs\nand a table. Later context."
        val range = checkNotNull(SourceQuote.uniqueRange(transcript, "we'll bring 12 chairs and a table"))
        assertEquals("We’ll bring 12 chairs\nand a table", transcript.substring(range))
        assertNull(SourceQuote.uniqueRange(transcript, "bring 20 chairs"))
        assertNull(SourceQuote.uniqueRange("Bring chairs. We can bring chairs.", "bring chairs"))
    }

    @Test fun recommendationsAreIndependentOfInitialRenderer() {
        val request = GeminiClient.request("garden-v1")
        val prompt = request.getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text")
        assertFalse(prompt.contains("Layout requested: mind_map"))
        assertTrue(prompt.contains("Choose suggested_layout independently"))
        assertTrue(prompt.contains("Do not paraphrase"))
    }
}
