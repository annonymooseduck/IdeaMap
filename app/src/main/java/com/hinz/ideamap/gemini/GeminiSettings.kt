package com.hinz.ideamap.gemini

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface GeminiPreferences {
    fun model(): String
    fun key(): String?
}
/** Only ciphertext is stored in preferences. The AES key stays in Android Keystore. */
class GeminiSettings(context: Context, preferenceName: String = "gemini_settings") : GeminiPreferences {
    private val prefs = context.getSharedPreferences(preferenceName, Context.MODE_PRIVATE)
    private val alias = "ideamap.$preferenceName.aes.v1"
    override fun model() = prefs.getString("model", GeminiClient.DEFAULT_MODEL)!!
    fun hasKey() = prefs.contains("key")
    private fun secret(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return (store.getKey(alias, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    }
    @Synchronized override fun key(): String? {
        val stored = prefs.getString("key", null) ?: return null
        val bytes = Base64.decode(stored, Base64.NO_WRAP)
        require(bytes.size > 28)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        return cipher.doFinal(bytes.copyOfRange(12, bytes.size)).toString(Charsets.UTF_8)
    }
    @Synchronized fun save(model: String, replacement: String) {
        require(GeminiClient.validModel(model)) { "Use a Gemini model ID, not a URL." }
        val editor = prefs.edit().putString("model", model)
        if (replacement.isNotEmpty()) {
            require(replacement.length in 10..512 && replacement.all { it.code in 33..126 }) { "The API key must not contain spaces or line breaks." }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, secret())
            editor.putString("key", Base64.encodeToString(cipher.iv + cipher.doFinal(replacement.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP))
        }
        check(editor.commit()) { "Could not save settings." }
    }
    @Synchronized fun forget() { check(prefs.edit().remove("key").commit()) { "Could not remove the saved key." } }
}
