package com.hinz.ideamap.redaction

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.models.ModelCatalog
import com.hinz.ideamap.probe.GGUF_PRIVACY_GRAMMAR
import com.hinz.ideamap.probe.GgufRuntime
import com.hinz.ideamap.probe.ggufPrivacyPrompt
import com.hinz.ideamap.probe.ggufPrivacyRetryPrompt
import com.hinz.ideamap.probe.normalizeGgufPrivacyOutput
import java.io.File
import java.security.MessageDigest

internal object GgufPrivacy {
    const val URI_KEY = "privacy-gguf-uri"
    private const val STOPPED = "Local model verification or generation stopped."

    private val model get() = ModelCatalog.gguf
    private val file get() = model.files.single()

    fun hasAccess(context: Context): Boolean {
        val uri = selectedUri(context) ?: return false
        return try {
            open(context, uri).use {
                it.statSize == file.bytes && Os.lseek(it.fileDescriptor, 0L, OsConstants.SEEK_SET) == 0L
            }
        } catch (_: Exception) {
            false
        }
    }

    fun verify(context: Context, uri: Uri) {
        try {
            open(context, uri).use { verifyDescriptor(it, imported = true) { false } }
        } catch (_: Exception) {
            error("Could not verify the supported Qwen3 4B GGUF file.")
        }
    }

    fun openVerified(context: Context, cancelled: () -> Boolean = { false }): ParcelFileDescriptor {
        check(!cancelled()) { STOPPED }
        val app = context.applicationContext as IdeaMapApp
        fun verified(imported: Boolean, openDescriptor: () -> ParcelFileDescriptor): ParcelFileDescriptor? {
            var descriptor: ParcelFileDescriptor? = null
            return try {
                val candidate = openDescriptor().also { descriptor = it }
                verifyDescriptor(candidate, imported, cancelled)
                candidate
            } catch (_: Exception) {
                runCatching { descriptor?.close() }
                check(!cancelled()) { STOPPED }
                null
            }
        }

        if (app.models.managedReady(model)) {
            verified(imported = false) {
                ParcelFileDescriptor.open(File(app.models.directory(model), file.name), ParcelFileDescriptor.MODE_READ_ONLY)
            }?.let { return it }
        }
        selectedUri(context)?.let { uri ->
            verified(imported = true) { open(context, uri) }?.let { return it }
        }
        error("Could not open or verify Qwen3 4B GGUF. Download it again or select a verified file in Local models.")
    }

    fun scan(
        context: Context,
        text: String,
        cancelled: () -> Boolean,
        progress: (String) -> Unit,
    ): List<EntityMention> {
        check(!cancelled()) { "Name scan stopped. Nothing was sent." }
        progress("Verifying the local GGUF model")
        val all = linkedSetOf<EntityMention>()
        val chunks = LocalNameScan.sections(text, 500)
        val preferGpu = context.getSharedPreferences("local-models", Context.MODE_PRIVATE).getBoolean("gpu", true)
        openVerified(context, cancelled).use { descriptor ->
            progress("Loading Qwen3 4B GGUF for the local name scan")
            GgufRuntime.open(descriptor.fd, preferGpu, cancelled).use { session ->
                for ((index, section) in chunks.withIndex()) {
                    check(!cancelled()) { "Name scan stopped. Nothing was sent." }
                    val sectionNumber = index + 1
                    progress("Scanning names locally with GGUF. Section $sectionNumber of ${chunks.size}")
                    all += scanGgufPrivacySection(section, sectionNumber, onRetry = {
                        progress("Rechecking for person names locally with GGUF. Section $sectionNumber of ${chunks.size}")
                    }) { prompt ->
                        session.generate(prompt, cancelled, GGUF_PRIVACY_GRAMMAR)
                    }
                }
            }
        }
        check(!cancelled()) { "Name scan stopped. Nothing was sent." }
        return all.toList()
    }

    private fun selectedUri(context: Context): Uri? {
        return try {
            val stored = context.getSharedPreferences("local-models", Context.MODE_PRIVATE).getString(URI_KEY, null)
                ?: return null
            val uri = Uri.parse(stored)
            if (uri.scheme != "content") return null
            uri.takeIf {
                context.contentResolver.persistedUriPermissions.any { grant -> grant.isReadPermission && grant.uri == uri }
            }
        } catch (_: RuntimeException) {
            null
        }
    }

    private fun open(context: Context, uri: Uri): ParcelFileDescriptor {
        require(uri.scheme == "content") { "Choose the GGUF file using Android's document picker." }
        return checkNotNull(context.contentResolver.openFileDescriptor(uri, "r"))
    }

    private fun verifyDescriptor(descriptor: ParcelFileDescriptor, imported: Boolean, cancelled: () -> Boolean) {
        val expectedBytes = file.bytes
        val expectedHashes = if (imported) listOf(file.sha256, ModelCatalog.ggufImportedSha256) else listOf(file.sha256)
        require(descriptor.statSize == expectedBytes)
        Os.lseek(descriptor.fileDescriptor, 0L, OsConstants.SEEK_SET)
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(256 * 1024)
        var bytes = 0L
        // The duplicate shares the original open file, and the stream owns only the duplicate.
        val duplicate = ParcelFileDescriptor.dup(descriptor.fileDescriptor)
        ParcelFileDescriptor.AutoCloseInputStream(duplicate).use { input ->
            while (true) {
                check(!cancelled()) { STOPPED }
                val read = input.read(buffer)
                if (read == -1) break
                bytes += read
                require(bytes <= expectedBytes)
                digest.update(buffer, 0, read)
            }
        }
        val actualHash = digest.digest()
        require(bytes == expectedBytes && expectedHashes.any { hash ->
            MessageDigest.isEqual(hash.chunked(2).map { it.toInt(16).toByte() }.toByteArray(), actualHash)
        })
        Os.lseek(descriptor.fileDescriptor, 0L, OsConstants.SEEK_SET)
    }
}

private val emptyGgufPrivacyArray = Regex("""[ \t\r\n]*\[[ \t\r\n]*][ \t\r\n]*""")

internal fun scanGgufPrivacySection(
    section: String,
    sectionNumber: Int,
    onRetry: () -> Unit,
    generate: (String) -> String,
): List<EntityMention> {
    fun validate(output: String): List<EntityMention> = try {
        RedactionRules.parseEntities(section, normalizeGgufPrivacyOutput(section, output))
    } catch (_: Exception) {
        error("GGUF returned an invalid name scan for section $sectionNumber.")
    }

    val firstOutput = generate(ggufPrivacyPrompt(section))
    val entities = validate(firstOutput)
    // A nonempty list can normalize to no suggestions. Retry only an explicit empty array.
    if (!emptyGgufPrivacyArray.matches(firstOutput)) return entities

    onRetry()
    val retryOutput = generate(ggufPrivacyRetryPrompt(section))
    return validate(retryOutput).filter { it.kind == "PERSON" }
}
