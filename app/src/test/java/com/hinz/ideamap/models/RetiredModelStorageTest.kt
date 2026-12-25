package com.hinz.ideamap.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNoException
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.FileSystemException
import java.nio.file.Files

class RetiredModelStorageTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun obsoleteFilesSurviveUpgradeUntilConfirmedThenOnlyKnownPathsAreRemoved() {
        val models = temp.newFolder("models")
        val cache = temp.newFolder("cache")
        val linked = temp.newFile("linked.gguf").apply { writeText("linked") }
        val old = listOf(
            fixture(models, "qwen3-1.7b-int4-79bf066/model.litertlm"),
            fixture(models, "qwen3-4b-int4-fb1bd43/model.litertlm.part"),
            fixture(models, "qwen3.5-2b-int8-f24013b/model.litertlm"),
            fixture(cache, "litert/qwen3-1.7b-int4-79bf066/nested/weights"),
            fixture(cache, "litert/qwen3-4b-int4-fb1bd43/weights"),
            fixture(cache, "model.litertlm.xnnpack_cache"),
            fixture(cache, "model.litertlm_123456_2659053760.xnnpack_cache"),
        )
        val preserved = listOf(
            fixture(models, "${ModelCatalog.speech.id}/whisper"),
            fixture(models, "${ModelCatalog.gguf.id}/Qwen3-4B-Q4_K_M.gguf"),
            fixture(models, "qwen3-unknown/model.litertlm"),
            fixture(cache, "litert/qwen3-unknown/weights"),
            fixture(cache, "model.litertlm_123456_invalid.xnnpack_cache"),
            fixture(cache, "model.litertlm.xnnpack_cache.tmp"),
            fixture(cache, "map-export-123.tmp"),
            fixture(cache, "model.litertlm_1_2.xnnpack_cache/nested"),
            fixture(cache, "export/model.litertlm_2_2.xnnpack_cache"),
            linked,
        ).associateWith(File::readText)

        val store = ModelStore(models, cache) { linked.isFile }
        assertEquals(old.sumOf(File::length), store.retiredModelBytes())
        assertTrue(old.all(File::isFile))
        store.removeRetiredModelFiles()
        store.removeRetiredModelFiles()

        assertEquals(0L, store.retiredModelBytes())
        assertTrue(old.none(File::exists))
        assertTrue(store.linkedGgufReady())
        preserved.forEach { (file, contents) -> assertEquals(contents, file.readText()) }
    }

    @Test fun noRetiredStorageIsAValidState() {
        val store = ModelStore(File(temp.root, "models"), File(temp.root, "cache"))
        assertEquals(0L, store.retiredModelBytes())
        store.removeRetiredModelFiles()
    }

    @Test fun cleanupDoesNotFollowSymlinksInRetiredStorage() {
        val models = temp.newFolder("models")
        val cache = temp.newFolder("cache")
        val protected = temp.newFolder("protected")
        val recording = fixture(protected, "recording.wav")
        val scope = File(cache, "litert")
        val scopedLink = File(scope, "qwen3-4b-int4-fb1bd43")
        val legacyLink = File(cache, "model.litertlm.xnnpack_cache")
        check(scope.mkdir())
        try {
            Files.createSymbolicLink(scopedLink.toPath(), protected.toPath())
            Files.createSymbolicLink(legacyLink.toPath(), recording.toPath())
        } catch (failure: FileSystemException) {
            assumeNoException(failure)
        } catch (failure: UnsupportedOperationException) {
            assumeNoException(failure)
        }

        val store = ModelStore(models, cache)
        assertEquals(0L, store.retiredModelBytes())
        store.removeRetiredModelFiles()
        assertEquals("recording.wav", recording.readText())
        assertFalse(Files.isSymbolicLink(scopedLink.toPath()))
        assertTrue(Files.isSymbolicLink(legacyLink.toPath()))

        check(scope.delete())
        Files.createSymbolicLink(scope.toPath(), protected.toPath())
        assertThrows(IllegalStateException::class.java) { store.removeRetiredModelFiles() }
        assertEquals("recording.wav", recording.readText())
    }

    private fun fixture(root: File, path: String) = File(root, path).apply {
        checkNotNull(parentFile).mkdirs()
        writeText(path)
    }
}
