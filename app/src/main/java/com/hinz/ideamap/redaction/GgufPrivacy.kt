package com.hinz.ideamap.redaction

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import com.hinz.ideamap.BuildConfig
import com.hinz.ideamap.probe.GgufRuntime
import java.security.MessageDigest

internal object GgufPrivacy {
    const val URI_KEY = "privacy-gguf-uri"
    private const val MODEL_BYTES = 2_497_280_256L
    private const val MODEL_SHA256 = "10f436515fdf60a2bfcd7ca66fb0af367582017537311f90df6836c7c4851a0e"
    private const val MAX_BATCH_SECTIONS = 6
    private const val STOPPED = "Name scan stopped. Nothing was sent."

    private val expectedDigest = MODEL_SHA256.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    fun hasAccess(context: Context): Boolean = selectedUri(context) != null

    fun verify(context: Context, uri: Uri) {
        check(BuildConfig.DEBUG && BuildConfig.GGUF_PROBE) { "GGUF privacy is unavailable in this build." }
        try {
            open(context, uri).use { verifyDescriptor(it) { false } }
        } catch (_: Exception) {
            error("Could not verify the supported Qwen3 4B GGUF file.")
        }
    }

    fun scan(
        context: Context,
        text: String,
        cancelled: () -> Boolean,
        progress: (String) -> Unit,
    ): List<EntityMention> {
        check(!cancelled()) { STOPPED }
        val uri = checkNotNull(selectedUri(context)) { "Select the GGUF privacy model again in Local models." }
        progress("Verifying the local GGUF model")
        val descriptor = try {
            open(context, uri)
        } catch (_: Exception) {
            error("Could not open the GGUF privacy model. Select it again in Local models.")
        }
        descriptor.use {
            try {
                verifyDescriptor(it, cancelled)
            } catch (_: Exception) {
                check(!cancelled()) { STOPPED }
                error("Could not verify the GGUF privacy model. Select it again in Local models.")
            }

            val chunks = LocalNameScan.sections(text, 500)
            val all = linkedSetOf<EntityMention>()
            var scanned = 0
            for (batch in chunks.chunked(MAX_BATCH_SECTIONS)) {
                check(!cancelled()) { STOPPED }
                val first = scanned + 1
                val last = scanned + batch.size
                progress("Scanning names locally with GGUF. Sections $first to $last of ${chunks.size}")
                val outputs = try {
                    GgufRuntime.privacyBatch(it.fd, batch)
                } catch (_: Exception) {
                    check(!cancelled()) { STOPPED }
                    error("GGUF could not complete the local name scan.")
                }
                check(!cancelled()) { STOPPED }
                check(outputs.size == batch.size) { "GGUF returned an incomplete local name scan." }
                batch.forEachIndexed { index, section ->
                    val entities = try {
                        RedactionRules.parseEntities(section, outputs[index])
                    } catch (_: Exception) {
                        val sectionNumber = scanned + index + 1
                        error("GGUF returned an invalid name scan for section $sectionNumber.")
                    }
                    all += entities
                }
                scanned += batch.size
            }
            check(!cancelled()) { STOPPED }
            return all.toList()
        }
    }

    private fun selectedUri(context: Context): Uri? {
        if (!BuildConfig.DEBUG || !BuildConfig.GGUF_PROBE) return null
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

    private fun verifyDescriptor(descriptor: ParcelFileDescriptor, cancelled: () -> Boolean) {
        require(descriptor.statSize == MODEL_BYTES)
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
                require(bytes <= MODEL_BYTES)
                digest.update(buffer, 0, read)
            }
        }
        require(bytes == MODEL_BYTES && MessageDigest.isEqual(expectedDigest, digest.digest()))
        Os.lseek(descriptor.fileDescriptor, 0L, OsConstants.SEEK_SET)
    }
}
