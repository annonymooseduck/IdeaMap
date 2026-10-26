package com.hinz.ideamap.gemini

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Retrofit
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class GeminiTransportTest {
 private fun client(server: MockWebServer) = GeminiClient(Retrofit.Builder().baseUrl(server.url("/"))
     .client(GeminiClient.httpClient()).build().create(GeminiApi::class.java))
 @Test fun singlePostContainsOnlyBuiltInTextAndKeyInHeader() = runBlocking {
  MockWebServer().use { server ->
   server.enqueue(MockResponse().setBody(envelope()))
   assertEquals(validMap(),client(server).generate("garden-v1",GeminiClient.DEFAULT_MODEL,"fake-test-key"))
   val req=server.takeRequest(2,TimeUnit.SECONDS)!!;val body=req.body.readUtf8()
   assertEquals("POST",req.method);assertEquals("fake-test-key",req.getHeader("x-goog-api-key"))
   assertFalse(req.path!!.contains("fake-test-key"));assertFalse(body.contains("fake-test-key"))
   val json=JSONObject(body);assertTrue(json.getJSONArray("contents").toString().contains("fictional community garden"))
   assertTrue(json.getJSONObject("generationConfig").has("responseJsonSchema"));assertEquals(1,server.requestCount)
  }
 }
 @Test fun redirectsNotFollowed() = runBlocking {
  MockWebServer().use { server ->
   server.enqueue(MockResponse().setResponseCode(307).addHeader("Location",server.url("/elsewhere")))
   try{client(server).generate("garden-v1",GeminiClient.DEFAULT_MODEL,"fake-test-key");fail()}catch(_:GeminiFailure){}
   assertEquals(1,server.requestCount)
  }
 }
 @Test fun quotaErrorSanitizedAndNotRetried() = runBlocking {
  MockWebServer().use { server ->
   server.enqueue(MockResponse().setResponseCode(429).setBody("fake-test-key private server error"))
   try{client(server).generate("garden-v1",GeminiClient.DEFAULT_MODEL,"fake-test-key");fail()}catch(e:GeminiFailure){assertFalse(e.message!!.contains("fake-test-key"))}
   assertEquals(1,server.requestCount)
  }
 }
 @Test fun serviceUnavailableRetryAfterZeroStillOnlyOneExchange() = runBlocking {
  MockWebServer().use { server ->
   server.enqueue(MockResponse().setResponseCode(503).addHeader("Retry-After","0"))
   server.enqueue(MockResponse().setBody(envelope()))
   try{client(server).generate("garden-v1",GeminiClient.DEFAULT_MODEL,"fake-test-key");fail()}catch(_:Exception){}
   assertEquals(1,server.requestCount)
  }
 }
 @Test fun unknownFixtureAndUrlModelRejectedBeforeNetwork() = runBlocking {
  MockWebServer().use { server ->
   try{client(server).generate("real-note",GeminiClient.DEFAULT_MODEL,"fake-test-key");fail()}catch(_:IllegalArgumentException){}
   try{client(server).generate("garden-v1","https://other.example","fake-test-key");fail()}catch(_:IllegalArgumentException){}
   assertEquals(0,server.requestCount)
  }
 }
}
