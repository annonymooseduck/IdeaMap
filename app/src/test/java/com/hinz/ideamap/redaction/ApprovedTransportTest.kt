package com.hinz.ideamap.redaction

import com.hinz.ideamap.gemini.*
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import retrofit2.Retrofit

class ApprovedTransportTest {
    @Test fun actualBodyContainsOnlyRedactedNoteAndOneAttempt()=runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(503))
            val client=GeminiClient(Retrofit.Builder().baseUrl(server.url("/")).client(GeminiClient.httpClient()).build().create(GeminiApi::class.java))
            val redacted=RedactionRules.redact("Write to maya@example.org")
            try{client.generateNote(ApprovedNote(redacted.text),"gemini-test","fictional-key");fail()}catch(_:GeminiFailure){}
            assertEquals(1,server.requestCount)
            val request=server.takeRequest();val body=request.body.readUtf8()
            assertFalse(body.contains("maya@example.org"));assertFalse(body.contains("mappingJson"));assertFalse(body.contains("fictional-key"))
            val json=JSONObject(body)
            assertTrue(json.getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text").endsWith(redacted.text))
            assertEquals("fictional-key",request.getHeader("x-goog-api-key"))
        }
    }
}
