package com.hinz.ideamap.models

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/** Storage left by older versions. These IDs are never offered for download or inference. */
internal class RetiredModelStorage(private val models: File, private val cache: File?) {
    fun bytes(): Long = files().sumOf(::directoryBytes)

    fun remove() = files().forEach(::deleteModelFiles)

    private fun files(): List<File> = buildList {
        addAll(children(models, RETIRED_MODEL_IDS))
        val appCache = cache ?: return@buildList
        val root = appCache.toPath()
        if (Files.notExists(root, NOFOLLOW_LINKS)) return@buildList
        check(Files.isDirectory(root, NOFOLLOW_LINKS)) { "Invalid app cache directory." }
        addAll(children(File(appCache, "litert"), RETIRED_MODEL_IDS))
        Files.newDirectoryStream(root) {
            LEGACY_WEIGHTS.matches(it.fileName.toString()) && Files.isRegularFile(it, NOFOLLOW_LINKS)
        }.use { entries -> addAll(entries.map(Path::toFile)) }
    }

    private fun children(parent: File, ids: List<String>): List<File> {
        val path = parent.toPath()
        if (Files.notExists(path, NOFOLLOW_LINKS)) return emptyList()
        check(Files.isDirectory(path, NOFOLLOW_LINKS)) { "Invalid model storage directory." }
        return ids.map { File(parent, it) }
    }

    private companion object {
        val RETIRED_MODEL_IDS = listOf("qwen3-1.7b-int4-79bf066", "qwen3-4b-int4-fb1bd43", "qwen3.5-2b-int8-f24013b")
        val LEGACY_WEIGHTS = Regex("""model\.litertlm(?:_\d+_\d+)?\.xnnpack_cache""")
    }
}

internal fun directoryBytes(directory: File): Long {
    val path = directory.toPath()
    if (Files.notExists(path, NOFOLLOW_LINKS)) return 0L
    var bytes = 0L
    Files.walkFileTree(path, object : SimpleFileVisitor<Path>() {
        override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
            if (attrs.isRegularFile) bytes += attrs.size()
            return FileVisitResult.CONTINUE
        }
    })
    return bytes
}

internal fun deleteModelFiles(directory: File) {
    val path = directory.toPath()
    if (Files.notExists(path, NOFOLLOW_LINKS)) return
    Files.walkFileTree(path, object : SimpleFileVisitor<Path>() {
        override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
            Files.deleteIfExists(file)
            return FileVisitResult.CONTINUE
        }

        override fun postVisitDirectory(dir: Path, error: IOException?): FileVisitResult {
            if (error != null) throw error
            Files.deleteIfExists(dir)
            return FileVisitResult.CONTINUE
        }
    })
}
