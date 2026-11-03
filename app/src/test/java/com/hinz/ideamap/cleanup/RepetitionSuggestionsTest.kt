package com.hinz.ideamap.cleanup

import org.junit.Assert.*
import org.junit.Test

class RepetitionSuggestionsTest {
    private fun clean(s: String): String { val found=RepetitionSuggestions.find(s); return RepetitionSuggestions.apply(s,found,found.indices.toSet()) }
    @Test fun repeatedWordsAndPhrases() {
        assertEquals("A filler, and the next step is ready.",clean("A filler, filler, filler, and the next step the next step the next step is ready."))
    }
    @Test fun choicesAreIndependentAndKeepIsLossless() {
        val raw="  Chairs, chairs for Maya.\n\nNext step next step tomorrow!  "
        val found=RepetitionSuggestions.find(raw)
        assertEquals(2,found.size)
        assertEquals(raw,RepetitionSuggestions.apply(raw,found,emptySet()))
        assertEquals("  Chairs, chairs for Maya.\n\nNext step tomorrow!  ",RepetitionSuggestions.apply(raw,found,setOf(1)))
    }
    @Test fun protectsMeaningNumbersAndNegations() {
        val raw="I had had enough. Very very good. That that matters. No no. Bring 12 12. We don't don't agree."
        assertTrue(RepetitionSuggestions.find(raw).isEmpty())
    }
    @Test fun doesNotCrossSentenceOrParagraph() {
        val raw="Go. Go!\nGo\nGo — go; go?"
        assertTrue(RepetitionSuggestions.find(raw).isEmpty())
    }
    @Test fun unicodeAndCasePreserved() { assertEquals("École demain 😀",clean("École école demain 😀")) }
    @Test fun noStemmingOrSubstrings() { assertEquals("Keep keeping it. Art cart.",clean("Keep keeping it. Art cart.")) }
    @Test fun longestRunOfPrimitivePhrase() { assertEquals("go now!",clean("go now go now go now go now!")) }
    @Test fun preservesUnfinishedThoughtAndWhitespace() { assertEquals("Need chairs, but I am  ",clean("Need need chairs, but I am  ")) }
}
