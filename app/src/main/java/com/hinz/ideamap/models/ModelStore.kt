package com.hinz.ideamap.models

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import okhttp3.OkHttpClient
import okhttp3.Request

/** Only verified, atomically renamed files can become usable. No note data enters this API. */
class ModelStore(
    private val root: File,
    appCache: File? = null,
    private val externalGgufReady: () -> Boolean = { false },
) {
    private val liteRtCache = appCache?.let(::LiteRtCache)

    fun directory(model: LocalModel) = File(root, model.id)

    fun managedReady(model: LocalModel): Boolean =
        model.files.isNotEmpty() && File(directory(model), "verified").isFile && model.files.all {
            val file = File(directory(model), it.name)
            file.isFile && file.length() == it.bytes
        }

    fun linkedGgufReady(): Boolean = externalGgufReady()

    fun ready(model: LocalModel): Boolean =
        managedReady(model) || (model == ModelCatalog.gguf && linkedGgufReady())

    fun verify(model: LocalModel): File {
        check(managedReady(model) && model.files.all { valid(File(directory(model), it.name), it) }) {
            "Download this model in Local models before processing. If it is damaged, remove and download it again."
        }
        return directory(model)
    }
    fun managedModelBytes(model: LocalModel): Long = directoryBytes(managedPath(model))

    fun modelCacheBytes(model: LocalModel): Long =
        if (isLiteRtModel(model)) liteRtCache?.modelBytes(model) ?: 0L else 0L

    fun legacyLiteRtCacheBytes(): Long = liteRtCache?.legacyBytes() ?: 0L

    fun clearModelCache(model: LocalModel) {
        if (isLiteRtModel(model)) withCacheAccess(model) { liteRtCache?.clearModel(model) }
    }

    fun clearLegacyLiteRtCache() {
        liteRtCache?.let { cache -> cache.exclusive(cache::clearLegacy) }
    }

    /** Keep the cache reserved from before initialization until after the engine closes. */
    internal inline fun <T> withLiteRtModel(model: LocalModel, action: (File) -> T): T {
        val cache = checkNotNull(liteRtCache) { "LiteRT cache storage is unavailable." }
        return cache.exclusive { action(cache.prepare(model)) }
    }

    fun remove(model: LocalModel) = withCacheAccess(model) {
        if (isLiteRtModel(model)) liteRtCache?.clearModel(model)
        deleteModelFiles(managedPath(model))
    }

    private fun managedPath(model: LocalModel): File {
        val path = directory(model)
        check(path.parentFile == root && path.name == model.id && model.id !in listOf(".", "..") &&
            !Files.isSymbolicLink(root.toPath())) { "Invalid model directory." }
        return path
    }

    private inline fun <T> withCacheAccess(model: LocalModel, action: () -> T): T {
        val cache = liteRtCache
        return if (cache != null && isLiteRtModel(model)) cache.exclusive(action) else action()
    }

    fun install(model: LocalModel, client: OkHttpClient, cancelled: () -> Boolean, progress: (Long) -> Unit) {
        withCacheAccess(model) { installFiles(model, client, cancelled, progress) }
    }

    private fun installFiles(model: LocalModel, client: OkHttpClient, cancelled: () -> Boolean, progress: (Long) -> Unit) {
        val dir = directory(model); check(dir.isDirectory || dir.mkdirs()) { "Cannot create model storage." }
        File(dir, "verified").delete()
        var completed = 0L
        for (entry in model.files) {
            if (cancelled()) throw IOException("Download stopped. Tap Download to retry; verified files are kept.")
            val target = File(dir, entry.name)
            if (valid(target, entry)) { completed += entry.bytes; progress(completed); continue }
            val part = File(dir, entry.name + ".part")
            part.delete()
            check(dir.usableSpace > entry.bytes + 128L*1024*1024) { "Not enough storage for this model. Free space and retry." }
            try {
                client.newCall(Request.Builder().url(entry.url).get().build()).execute().use { response ->
                    check(response.isSuccessful) { "Model download failed (HTTP ${response.code}). Retry when online." }
                    val body = checkNotNull(response.body)
                    check(body.contentLength() == -1L || body.contentLength() == entry.bytes) { "Unexpected model download size." }
                    val digest = MessageDigest.getInstance("SHA-256")
                    var count = 0L
                    body.byteStream().use { input -> part.outputStream().use { output ->
                        val buffer = ByteArray(128*1024)
                        while (true) {
                            if (cancelled()) throw IOException("Download stopped. Tap Download to retry; verified files are kept.")
                            val n = input.read(buffer); if (n < 0) break
                            count += n; check(count <= entry.bytes) { "Model download exceeds expected size." }
                            output.write(buffer, 0, n); digest.update(buffer, 0, n); progress(completed + count)
                        }
                        output.fd.sync()
                    } }
                    check(count == entry.bytes && hex(digest.digest()) == entry.sha256) { "Model integrity check failed. Please retry the download." }
                }
                check((!target.exists() || target.delete()) && part.renameTo(target)) { "Cannot save downloaded model." }
                completed += entry.bytes
            } finally { part.delete() }
        }
        File(dir,"verified").writeText(model.id)
    }
    private fun valid(file: File, entry: ModelFile): Boolean {
        if (!file.isFile || file.length() != entry.bytes) return false
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input -> val b=ByteArray(128*1024); while(true) { val n=input.read(b); if(n<0) break; hash.update(b,0,n) } }
        return hex(hash.digest()) == entry.sha256
    }
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
}
