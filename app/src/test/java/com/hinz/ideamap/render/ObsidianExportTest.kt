package com.hinz.ideamap.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ObsidianExportTest {
    @Test fun usesTheMapTitleAndOneMarkdownExtension() {
        assertEquals("Garden plan.md", obsidianNoteName("  Garden   plan.MD  "))
        assertEquals("Küchenplan.md", obsidianNoteName("Küchenplan"))
    }

    @Test fun makesMetadataSafeAsASinglePortableFilename() {
        assertEquals("Garden plan A B.md", obsidianNoteName("../Garden\\plan: A|B?"))
        assertEquals("IdeaMap - NUL.md", obsidianNoteName("NUL"))
        assertEquals("IdeaMap.md", obsidianNoteName(" . / ?: "))
    }

    @Test fun capsTheTitleWithoutBreakingUnicode() {
        val prefix = "a".repeat(79)
        val name = obsidianNoteName(prefix + "🌿" + " more text")
        assertEquals("$prefix.md", name)
        assertFalse(name.any { it.isSurrogate() })
    }
}
