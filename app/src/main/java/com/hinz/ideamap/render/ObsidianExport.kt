package com.hinz.ideamap.render

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import java.io.File
import java.util.Locale

private val invalidNoteCharacters = Regex("""[\p{Cc}/\\:*?"<>|#^\[\]]+""")
private val whitespace = Regex("""\s+""")
private val reservedFileStem = Regex("""CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]""")

internal fun obsidianNoteName(title: String): String {
    val trimmed = title.trim().trimEnd('.').trimEnd()
    val withoutExtension = if (trimmed.endsWith(".md", ignoreCase = true)) trimmed.dropLast(3) else trimmed
    val stem = withoutExtension.replace(invalidNoteCharacters, " ").replace(whitespace, " ").trim(' ', '.')
    val shortened = stem.take(80)
    val safe = if (shortened.lastOrNull()?.isHighSurrogate() == true) shortened.dropLast(1) else shortened
    val base = safe.trimEnd(' ', '.').ifBlank { "IdeaMap" }
    val firstComponent = base.substringBefore('.').trimEnd().uppercase(Locale.ROOT)
    val portable = if (reservedFileStem.matches(firstComponent)) "IdeaMap - $base" else base
    return "$portable.md"
}

/** Create and write a new document inside the one tree selected for this export. */
internal fun saveObsidianNote(resolver: ContentResolver, tree: Uri, noteName: String, source: File): String {
    require(tree.scheme == ContentResolver.SCHEME_CONTENT && DocumentsContract.isTreeUri(tree))
    val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    // Match Android's MIME mapping so the folder provider keeps the .md extension.
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension("md") ?: "application/octet-stream"
    return source.inputStream().use { input ->
        val note = checkNotNull(DocumentsContract.createDocument(resolver, parent, mime, noteName))
        var saved = false
        try {
            val column = DocumentsContract.Document.COLUMN_DISPLAY_NAME
            val displayName = checkNotNull(resolver.query(note, arrayOf(column), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            })
            check(displayName.endsWith(".md", ignoreCase = true))
            checkNotNull(resolver.openOutputStream(note, "w")).use { output -> input.copyTo(output) }
            saved = true
            displayName
        } finally {
            if (!saved) runCatching { DocumentsContract.deleteDocument(resolver, note) }
        }
    }
}
