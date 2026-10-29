package com.hinz.ideamap.cleanup
import org.junit.Test
import org.junit.Assert.*
class SentenceSectionsTest {
    @Test fun sendsEachSentenceSeparately(){val text="Bring chairs. Call Maya! Ready?";assertEquals(listOf("Bring chairs. ","Call Maya! ","Ready?"),SentenceSections.split(text))}
    @Test fun preservesParagraphWhitespace(){val text="  Bring chairs.\r\n\r\nCall Maya.  ";assertEquals(text,SentenceSections.split(text).joinToString(""))}
    @Test fun capsUnpunctuatedSpeech(){val text="garden chairs ".repeat(90);val parts=SentenceSections.split(text);assertTrue(parts.all{it.length<=200});assertEquals(text,parts.joinToString(""))}
    @Test fun keepsUnfinishedTail(){assertEquals(listOf("Bring chairs. ","But I am"),SentenceSections.split("Bring chairs. But I am"))}
    @Test fun keepsUnicodeAndNoEmptyInferenceSections(){val text="🌳".repeat(250)+".\n\nEnd.";val parts=SentenceSections.split(text);assertEquals(text,parts.joinToString(""));assertTrue(parts.none{it.isBlank()});assertTrue(parts.none{Character.isHighSurrogate(it.last())})}
    @Test fun changedSentenceKeepsParagraphBoundary(){val parts=SentenceSections.split("Um bring chairs.\n\nCall Maya.");assertEquals("Bring chairs.\n\nCall Maya.",CleanupAssembly.section(parts[0],"Bring chairs.")+parts[1])}
}
