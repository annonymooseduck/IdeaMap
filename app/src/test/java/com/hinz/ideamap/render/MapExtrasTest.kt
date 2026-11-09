package com.hinz.ideamap.render

import com.hinz.ideamap.stt.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class MapExtrasTest {
    @Test fun linksAreUniqueAndUseSectionBoundaries() {
        val sections = listOf(TimedSection("Maya brings chairs", 0, 320000), TimedSection("Water the garden", 320000, 640000))
        assertEquals(AudioRange(0, 20000), AudioLinks.match("Maya brings chairs.", sections, 16000))
        assertEquals(AudioRange(0, 40000), AudioLinks.match("chairs Water", sections, 16000))
        assertNull(AudioLinks.match("Maya brings tables", sections, 16000))
        assertNull(AudioLinks.match("chairs", sections + TimedSection("chairs", 640000, 960000), 16000))
        assertNull(AudioLinks.match("", sections, 16000))
        assertNull(AudioLinks.match("too many words to match this", sections, 16000))
    }
    @Test fun staleAndCorruptIndexesAreNotUsed() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val audio = File(dir, "test.wav").apply { writeBytes(ByteArray(1044)) }
            val rows = listOf(TimedSection("A garden", 0, 500))
            AudioLinks.save(audio, 16000, rows)
            assertEquals(rows, AudioLinks.read(audio, 16000))
            assertTrue(AudioLinks.read(audio, 8000).isEmpty())
            audio.appendBytes(byteArrayOf(0, 0))
            assertTrue(AudioLinks.read(audio, 16000).isEmpty())
            AudioLinks.file(audio).writeText("broken")
            assertTrue(AudioLinks.read(audio, 16000).isEmpty())
        } finally { dir.deleteRecursively() }
    }
    private val json = """{"title":"Garden","summary":"A plan","nodes":[{"id":"bad; id","label":"<script>[x]","detail":"Bring chairs","tier":0,"parent_id":null,"source_quote":"Garden"},{"id":"2","label":"Water","detail":"Soon","tier":1,"parent_id":"bad; id","source_quote":"Water"}],"cross_links":[{"from":"bad; id","to":"2","relation":"needs","confidence":"high"}],"gaps":[{"about_node":"2","question":"Who waters it?"}]}"""
    @Test fun exportsKeepHierarchyAndEscapeLabels() {
        val mermaid = MapExports.mermaid(json)
        assertFalse(mermaid.contains("bad; id"))
        assertTrue(mermaid.contains("n0 --> n1"))
        assertTrue(mermaid.contains("#60;script#62;#91;x#93;"))
        val md = MapExports.markdown(json, mapOf(0 to ("Maya" to true)))
        assertTrue(md.contains("- [x] Who waters it?"))
        assertTrue(md.contains("Local answer: Maya"))
        assertFalse(md.contains("<script>"))
        assertTrue(md.contains("Source: Garden"))
        assertTrue(md.contains("  - **Water**"))
    }
}
