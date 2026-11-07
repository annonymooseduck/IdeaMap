package com.hinz.ideamap.render

import java.net.URI

/** Only these APK assets can be read by the map WebView; no file or network fallback. */
object MapAssetPolicy {
    const val PAGE = "https://appassets.androidplatform.net/mindmap/index.html"
    private val files = mapOf("index.html" to "text/html", "map.js" to "application/javascript", "layouts.js" to "application/javascript", "vendor/mermaid.min.js" to "application/javascript", "map.css" to "text/css",
        "vendor/d3.min.js" to "application/javascript", "vendor/markmap-lib.js" to "application/javascript", "vendor/markmap-view.js" to "application/javascript")
    fun resolve(url: String): Pair<String, String>? = try {
        val uri = URI(url)
        if (uri.scheme != "https" || uri.host != "appassets.androidplatform.net" || uri.port != -1 || uri.userInfo != null || uri.rawQuery != null || uri.rawFragment != null) null
        else {
            val name = uri.rawPath.removePrefix("/mindmap/")
            if (uri.rawPath != "/mindmap/$name") null else files[name]?.let { "mindmap/$name" to it }
        }
    } catch (_: Exception) { null }
}
