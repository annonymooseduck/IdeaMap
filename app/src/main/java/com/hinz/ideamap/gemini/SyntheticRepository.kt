package com.hinz.ideamap.gemini

import com.hinz.ideamap.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import java.util.UUID

class SyntheticRepository(private val dao: SyntheticTestDao, private val settings: GeminiPreferences, private val gateway: SyntheticGateway) {
    val tests = dao.observe()
    suspend fun get(id: String): SyntheticTest? = dao.get(id)
    private val sendLock = Mutex()
    suspend fun recover() { dao.recover() }
    suspend fun create(fixtureId: String): String {
        val fixture = SyntheticFixtures.get(fixtureId)
        val model = settings.model()
        require(GeminiClient.validModel(model))
        val id = UUID.randomUUID().toString()
        dao.insert(SyntheticTest(id, fixture.id, fixture.text, model, System.currentTimeMillis()))
        return id
    }
    suspend fun delete(id: String) { check(dao.delete(id) == 1) { "Wait for the send to finish before deleting this test." } }
    suspend fun send(id: String) {
        check(sendLock.tryLock()) { "A test is already sending." }
        try {
            val test = checkNotNull(dao.get(id)) { "Test not found." }
            val fixture = SyntheticFixtures.get(test.fixtureId)
            check(test.inputText == fixture.text) { "Only unchanged built-in synthetic text may be sent." }
            val key = try { settings.key() } catch (_: Exception) { throw GeminiFailure("Could not unlock your saved key. Remove it and enter it again.") }
            check(!key.isNullOrBlank()) { "Save your API key first." }
            if (dao.claim(id) != 1) return // Terminal tests are never re-sent.
            var raw: String? = null
            try {
                raw = gateway.generate(fixture.id, test.model, key)
                val result = MapContract.validate(raw, fixture.text, groundQuestions = true)
                check(dao.finish(id, "SUCCEEDED", result.formattedJson, result.warnings.joinToString("\n").ifEmpty { null }, null) == 1)
            } catch (e: CancellationException) {
                withContext(NonCancellable) { dao.finish(id, "INTERRUPTED", raw, null, "Send interrupted; delivery to Google is uncertain. No automatic retry.") }
                throw e
            } catch (e: Exception) {
                val message = when(e) {
                    is InvalidMap -> "Invalid map: ${e.message}"
                    is GeminiFailure -> e.message
                    else -> "The request or local save failed. Delivery to Google may be uncertain. Check your connection; no automatic retry was made."
                }
                dao.finish(id, if (e is InvalidMap) "INVALID" else "FAILED", raw, null, message)
            }
        } finally { sendLock.unlock() }
    }
}
