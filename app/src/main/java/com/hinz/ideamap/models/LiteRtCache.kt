package com.hinz.ideamap.models

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.atomic.AtomicBoolean

internal class LiteRtCache(private val appCache: File) {
    private val busy = AtomicBoolean(false)
    private val root = File(appCache, "litert")

    inline fun <T> exclusive(action: () -> T): T {
        check(busy.compareAndSet(false, true)) { "LiteRT is in use. Wait for the current operation to finish and retry." }
        try {
            return action()
        } finally {
            busy.set(false)
        }
    }

    private fun directory(model: LocalModel): File {
        check(isLiteRtModel(model)) { "This model does not use a LiteRT cache." }
        check(!Files.isSymbolicLink(appCache.toPath()) &&
            (Files.notExists(root.toPath(), NOFOLLOW_LINKS) || Files.isDirectory(root.toPath(), NOFOLLOW_LINKS))) {
            "Invalid LiteRT cache directory."
        }
        return File(root, model.id)
    }

    fun prepare(model: LocalModel): File {
        val directory = directory(model)
        Files.createDirectories(directory.toPath())
        check(Files.isDirectory(directory.toPath(), NOFOLLOW_LINKS)) { "Invalid LiteRT cache directory." }
        return directory
    }

    fun modelBytes(model: LocalModel): Long = directoryBytes(directory(model))

    fun clearModel(model: LocalModel) = deleteModelFiles(directory(model))

    fun legacyBytes(): Long = legacyFiles().sumOf { Files.size(it) }

    fun clearLegacy() = legacyFiles().forEach { Files.deleteIfExists(it) }

    private fun legacyFiles(): List<Path> {
        val root = appCache.toPath()
        if (Files.notExists(root, NOFOLLOW_LINKS)) return emptyList()
        check(Files.isDirectory(root, NOFOLLOW_LINKS)) { "Invalid app cache directory." }
        return Files.newDirectoryStream(root) {
            LEGACY_WEIGHTS.matches(it.fileName.toString()) && Files.isRegularFile(it, NOFOLLOW_LINKS)
        }.use { it.toList() }
    }

    companion object {
        private val LEGACY_WEIGHTS = Regex("""model\.litertlm(?:_\d+_\d+)?\.xnnpack_cache""")
    }
}

internal fun isLiteRtModel(model: LocalModel): Boolean = model == ModelCatalog.small || model == ModelCatalog.large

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
