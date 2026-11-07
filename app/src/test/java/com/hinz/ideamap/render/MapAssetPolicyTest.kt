package com.hinz.ideamap.render

import org.junit.Assert.*
import org.junit.Test

class MapAssetPolicyTest {
    @Test fun onlyBundledMapFilesAreReadable() {
        assertEquals("mindmap/layouts.js" to "application/javascript",MapAssetPolicy.resolve("https://appassets.androidplatform.net/mindmap/layouts.js"))
        assertEquals("mindmap/vendor/mermaid.min.js" to "application/javascript",MapAssetPolicy.resolve("https://appassets.androidplatform.net/mindmap/vendor/mermaid.min.js"))
        assertNull(MapAssetPolicy.resolve("https://appassets.androidplatform.net/mindmap/vendor/chunks/unknown.js"))
        assertEquals("mindmap/index.html" to "text/html", MapAssetPolicy.resolve(MapAssetPolicy.PAGE))
        assertEquals("mindmap/vendor/d3.min.js" to "application/javascript", MapAssetPolicy.resolve("https://appassets.androidplatform.net/mindmap/vendor/d3.min.js"))
    }
    @Test fun externalOriginsAndSchemesBlocked() {
        listOf("https://example.com/mindmap/index.html", "http://appassets.androidplatform.net/mindmap/index.html",
            "file:///data/data/com.hinz.ideamap/shared_prefs/gemini_settings.xml", "content://notes/1", "javascript:alert(1)",
            "https://appassets.androidplatform.net.example.com/mindmap/index.html").forEach { assertNull(it,MapAssetPolicy.resolve(it)) }
    }
    @Test fun privateAssetsAndTraversalBlocked() {
        listOf("../whisper-base/base-tokens.txt", "%2e%2e/secret", "vendor/../../index.html", "vendor/d3.min.js?key=x", "index.html#x", "../index.html", "not-bundled.js")
            .forEach { assertNull(it,MapAssetPolicy.resolve("https://appassets.androidplatform.net/mindmap/" + it)) }
    }
    @Test fun portsAndCredentialsBlocked() {
        assertNull(MapAssetPolicy.resolve("https://user@appassets.androidplatform.net/mindmap/index.html"))
        assertNull(MapAssetPolicy.resolve("https://appassets.androidplatform.net:443/mindmap/index.html"))
    }
}
