package com.hinz.ideamap.models

import okhttp3.OkHttpClient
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
import java.util.concurrent.CancellationException

class LiteRtCacheTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun removingOneModelLeavesOtherModelsAndSharedCache() {
        val cache = temp.newFolder("cache")
        val linked = temp.newFile("linked.gguf").apply { writeText("linked") }
        val store = ModelStore(temp.newFolder("models"), cache) { linked.isFile }
        val largeWeights = fixture(store.directory(ModelCatalog.large), "model.litertlm", "large")
        val smallWeights = fixture(store.directory(ModelCatalog.small), "model.litertlm", "small")
        val speech = fixture(store.directory(ModelCatalog.speech), "whisper", "speech")
        val managedGguf = fixture(store.directory(ModelCatalog.gguf), "model.gguf", "managed")
        val largeCache = store.withLiteRtModel(ModelCatalog.large) { fixture(it, "nested/weights", "xnnpack") }
        val smallCache = store.withLiteRtModel(ModelCatalog.small) { fixture(it, "weights", "small cache") }
        val legacy = fixture(cache, "model.litertlm.xnnpack_cache", "legacy")
        val export = fixture(cache, "map-export-123.tmp", "map")

        assertEquals(5L, store.managedModelBytes(ModelCatalog.large))
        assertEquals(7L, store.modelCacheBytes(ModelCatalog.large))
        store.remove(ModelCatalog.large)
        store.remove(ModelCatalog.large)

        assertFalse(largeWeights.exists())
        assertFalse(largeCache.exists())
        assertEquals("small", smallWeights.readText())
        assertEquals("small cache", smallCache.readText())
        assertEquals("speech", speech.readText())
        assertEquals("managed", managedGguf.readText())
        assertEquals("linked", linked.readText())
        assertTrue(store.linkedGgufReady())
        assertEquals("legacy", legacy.readText())
        assertEquals("map", export.readText())
    }

    @Test fun cacheOnlyClearingWorksWithAndWithoutManagedFiles() {
        val cache = temp.newFolder("cache")
        val store = ModelStore(temp.newFolder("models"), cache)
        val weights = fixture(store.directory(ModelCatalog.small), "model.litertlm", "weights")
        val smallCache = store.withLiteRtModel(ModelCatalog.small) { fixture(it, "weights", "small") }
        val orphan = store.withLiteRtModel(ModelCatalog.large) { fixture(it, "weights", "orphan") }

        store.clearModelCache(ModelCatalog.small)
        assertEquals("weights", weights.readText())
        assertFalse(smallCache.exists())
        assertTrue(orphan.exists())
        assertEquals(0L, store.managedModelBytes(ModelCatalog.large))
        assertEquals(6L, store.modelCacheBytes(ModelCatalog.large))
        store.clearModelCache(ModelCatalog.large)
        assertFalse(orphan.exists())
        assertEquals(0L, store.modelCacheBytes(ModelCatalog.large))
    }

    @Test fun legacyCleanupOnlyTargetsKnownTopLevelRegularFiles() {
        val cache = temp.newFolder("cache")
        val store = ModelStore(temp.newFolder("models"), cache)
        val old = fixture(cache, "model.litertlm.xnnpack_cache", "old")
        val versioned = fixture(cache, "model.litertlm_123456_2659053760.xnnpack_cache", "four")
        val preserved = listOf(
            fixture(cache, "model.litertlm_123456_invalid.xnnpack_cache", "unknown suffix"),
            fixture(cache, "other.litertlm_123456_2659053760.xnnpack_cache", "unknown model"),
            fixture(cache, "model.litertlm.xnnpack_cache.tmp", "temporary file"),
            fixture(cache, "export/model.litertlm.xnnpack_cache", "nested"),
            fixture(cache, "model.litertlm_1_2.xnnpack_cache/recording", "directory"),
            fixture(cache, "map-export-123.tmp", "export"),
        )
        val scoped = store.withLiteRtModel(ModelCatalog.small) { fixture(it, old.name, "scoped") }

        assertEquals(7L, store.legacyLiteRtCacheBytes())
        store.clearLegacyLiteRtCache()
        store.clearLegacyLiteRtCache()
        assertEquals(0L, store.legacyLiteRtCacheBytes())
        assertFalse(old.exists())
        assertFalse(versioned.exists())
        assertTrue(preserved.all(File::isFile))
        assertEquals("scoped", scoped.readText())
    }

    @Test fun reservedCacheRejectsMutationsAndReleasesAfterCancellation() {
        val cache = temp.newFolder("cache")
        val store = ModelStore(temp.newFolder("models"), cache)
        val weights = fixture(store.directory(ModelCatalog.large), "model.litertlm", "weights")
        val legacy = fixture(cache, "model.litertlm.xnnpack_cache", "legacy")

        assertThrows(CancellationException::class.java) {
            store.withLiteRtModel(ModelCatalog.large) {
                fixture(it, "weights", "cache")
                assertThrows(IllegalStateException::class.java) { store.remove(ModelCatalog.large) }
                assertThrows(IllegalStateException::class.java) { store.clearModelCache(ModelCatalog.large) }
                assertThrows(IllegalStateException::class.java) { store.clearLegacyLiteRtCache() }
                assertThrows(IllegalStateException::class.java) { store.withLiteRtModel(ModelCatalog.small) {} }
                assertThrows(IllegalStateException::class.java) {
                    store.install(ModelCatalog.large, OkHttpClient(), cancelled = { true }) {}
                }
                throw CancellationException()
            }
        }

        assertEquals("weights", weights.readText())
        assertEquals("legacy", legacy.readText())
        assertEquals(5L, store.modelCacheBytes(ModelCatalog.large))
        store.clearModelCache(ModelCatalog.large)
        store.clearLegacyLiteRtCache()
        assertEquals(0L, store.modelCacheBytes(ModelCatalog.large))
        assertEquals(0L, store.legacyLiteRtCacheBytes())
    }

    @Test fun cacheCleanupNeverTraversesSymbolicLinks() {
        val cache = temp.newFolder("cache")
        val store = ModelStore(temp.newFolder("models"), cache)
        val protected = temp.newFolder("protected")
        val recording = fixture(protected, "recording.wav", "recording")
        val modelCache = store.withLiteRtModel(ModelCatalog.small) { it }
        val scopedLink = File(modelCache, "other")
        val legacyLink = File(cache, "model.litertlm.xnnpack_cache")
        try {
            Files.createSymbolicLink(scopedLink.toPath(), protected.toPath())
            Files.createSymbolicLink(legacyLink.toPath(), recording.toPath())
        } catch (failure: FileSystemException) {
            assumeNoException(failure)
        } catch (failure: UnsupportedOperationException) {
            assumeNoException(failure)
        }

        assertEquals(0L, store.modelCacheBytes(ModelCatalog.small))
        assertEquals(0L, store.legacyLiteRtCacheBytes())
        store.clearModelCache(ModelCatalog.small)
        store.clearLegacyLiteRtCache()
        assertEquals("recording", recording.readText())
        assertFalse(Files.isSymbolicLink(scopedLink.toPath()))
        assertTrue(Files.isSymbolicLink(legacyLink.toPath()))
    }

    private fun fixture(root: File, name: String, content: String): File =
        File(root, name).apply {
            checkNotNull(parentFile).mkdirs()
            writeText(content)
        }
}
