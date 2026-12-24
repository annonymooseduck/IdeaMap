package com.hinz.ideamap.models
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import java.security.MessageDigest
import java.io.File

class ModelStoreTest {
    @get:Rule val temp=TemporaryFolder()
    private val server=MockWebServer()
    @Before fun start(){server.start()}
    @After fun stop(){server.shutdown()}
    private fun entry(name:String="model",text:String="model bytes")=ModelFile(name,server.url("/$name").toString(),text.toByteArray().size.toLong(),MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString(""){"%02x".format(it)})
    @Test fun verifiedDownloadSurvivesNewStoreAndDoesNotRedownload(){
        val model=LocalModel("test","Test",listOf(entry()));val store=ModelStore(temp.root)
        server.enqueue(MockResponse().setBody("model bytes"))
        store.install(model,OkHttpClient(),{false},{})
        assertTrue(ModelStore(temp.root).ready(model));store.verify(model)
        store.install(model,OkHttpClient(),{false},{})
        assertEquals(1,server.requestCount)
        assertEquals("GET",server.takeRequest().method)
    }
    @Test fun corruptResponseIsNeverReadyAndPartialRemoved(){
        val model=LocalModel("test","Test",listOf(entry()));val store=ModelStore(temp.root)
        server.enqueue(MockResponse().setBody("wrong bytes"))
        assertThrows(IllegalStateException::class.java){store.install(model,OkHttpClient(),{false},{})}
        assertFalse(store.ready(model));assertFalse(File(store.directory(model),"model.part").exists())
    }
    @Test fun interruptionRetainsCompletedFilesAndRetryFetchesOnlyMissingFile(){
        val model=LocalModel("test","Test",listOf(entry("one"),entry("two")));val store=ModelStore(temp.root)
        var cancel=false;server.enqueue(MockResponse().setBody("model bytes"))
        assertThrows(Exception::class.java){store.install(model,OkHttpClient(),{cancel},{cancel=true})}
        assertFalse(store.ready(model))
        // A stop before EOF may discard the current file. A verified existing file is kept on retry.
        File(store.directory(model),"one").writeText("model bytes")
        server.enqueue(MockResponse().setBody("model bytes"))
        store.install(model,OkHttpClient(),{false},{})
        assertTrue(store.ready(model));assertEquals(2,server.requestCount)
    }
    @Test fun damagedInstalledFileRejectedEvenIfLengthUnchanged(){
        val model=LocalModel("test","Test",listOf(entry()));val store=ModelStore(temp.root)
        server.enqueue(MockResponse().setBody("model bytes"));store.install(model,OkHttpClient(),{false},{})
        File(store.directory(model),"model").writeText("wrong bytes")
        assertThrows(IllegalStateException::class.java){store.verify(model)}
        store.remove(model);assertFalse(store.ready(model))
    }
    @Test fun linkedGgufIsReadyWithoutASecondCopy() {
        var grant = true
        val store = ModelStore(temp.root) { grant }
        assertTrue(store.ready(ModelCatalog.gguf))
        assertFalse(store.managedReady(ModelCatalog.gguf))
        assertFalse(store.directory(ModelCatalog.gguf).exists())
        assertFalse(store.ready(ModelCatalog.large))
        grant = false
        assertFalse(store.ready(ModelCatalog.gguf))
    }

    @Test fun ggufDefaultsPreserveExplicitLiteRtSelections() {
        assertEquals(ModelCatalog.gguf, ModelCatalog.cleanupModel(null))
        assertEquals(ModelCatalog.gguf, ModelCatalog.privacyModel(null))
        assertEquals(ModelCatalog.gguf, ModelCatalog.get(ModelCatalog.gguf.id))
        for (model in listOf(ModelCatalog.small, ModelCatalog.large)) {
            assertEquals(model, ModelCatalog.cleanupModel(model.id))
            assertEquals(model, ModelCatalog.privacyModel(model.id))
        }
    }

    @Test fun httpFailureCannotInstall(){
        val model=LocalModel("test","Test",listOf(entry()));val store=ModelStore(temp.root)
        server.enqueue(MockResponse().setResponseCode(503))
        assertThrows(IllegalStateException::class.java){store.install(model,OkHttpClient(),{false},{})}
        assertFalse(store.ready(model))
    }
}
