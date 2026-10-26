package com.hinz.ideamap.gemini

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.security.KeyStore

@RunWith(AndroidJUnit4::class)
class GeminiSettingsTest {
 @Test fun keyEncryptedAtRestRestoredAndRemoved() {
   val context=InstrumentationRegistry.getInstrumentation().targetContext
   val name="test_gemini_${System.nanoTime()}"
   try {
     val settings=GeminiSettings(context,name)
     settings.save(GeminiClient.DEFAULT_MODEL,"fictional-test-key-not-a-real-secret")
     val stored=context.getSharedPreferences(name,Context.MODE_PRIVATE).getString("key",null)!!
     assertFalse(stored.contains("fictional-test-key"))
     assertEquals("fictional-test-key-not-a-real-secret",GeminiSettings(context,name).key())
     settings.save("gemini-test-model","")
     assertEquals("fictional-test-key-not-a-real-secret",settings.key())
     assertEquals("gemini-test-model",settings.model())
     settings.forget();assertFalse(settings.hasKey());assertNull(settings.key())
   } finally {
     context.deleteSharedPreferences(name)
     KeyStore.getInstance("AndroidKeyStore").apply{load(null)}.deleteEntry("ideamap.$name.aes.v1")
   }
 }
}
