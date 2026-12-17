package com.igarashi.vpn.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.igarashi.vpn.model.ProfileCodec
import com.igarashi.vpn.model.VpnConfig
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object ConfigRepository {
    private const val PREFS = "igarashi_config"
    private const val PROFILE = "portable_profile"
    private const val SEALED_SECRETS = "sealed_secrets"
    private const val KEY_ALIAS = "igarashi.ssh.config.aes"
    private val gson = Gson()

    fun load(context: Context): VpnConfig {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val profile = prefs.getString(PROFILE, null)?.let {
            runCatching { ProfileCodec.importJson(it) }.getOrNull()
        } ?: VpnConfig()
        val secrets = prefs.getString(SEALED_SECRETS, null)?.let { runCatching { decrypt(it) }.getOrNull() }
        return if (secrets == null) profile else profile.copy(
            password = secrets.get("password")?.asString.orEmpty(),
            privateKey = secrets.get("privateKey")?.asString.orEmpty(),
            keyPassphrase = secrets.get("keyPassphrase")?.asString.orEmpty(),
            payloadTemplate = secrets.get("payloadTemplate")?.asString ?: profile.payloadTemplate,
        )
    }

    fun save(context: Context, config: VpnConfig) {
        require(config.payloadTemplate.length <= 4096) { "HTTP payload template must not exceed 4 KB." }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val secrets = JsonObject().apply {
            addProperty("password", config.password)
            addProperty("privateKey", config.privateKey)
            addProperty("keyPassphrase", config.keyPassphrase)
            addProperty("payloadTemplate", config.payloadTemplate)
        }
        prefs.edit()
            .putString(PROFILE, ProfileCodec.exportJson(config.copy(payloadTemplate = "")))
            .putString(SEALED_SECRETS, encrypt(secrets.toString()))
            .apply()
    }

    /** Imported profiles encrypt their payload locally and clear SSH secrets for re-entry. */
    fun importProfile(context: Context, text: String): VpnConfig {
        val config = ProfileCodec.importJson(text)
        val sealedData = JsonObject().apply {
            addProperty("password", "")
            addProperty("privateKey", "")
            addProperty("keyPassphrase", "")
            addProperty("payloadTemplate", config.payloadTemplate)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(PROFILE, ProfileCodec.exportJson(config.copy(payloadTemplate = "")))
            .putString(SEALED_SECRETS, encrypt(sealedData.toString()))
            .apply()
        return config
    }

    private fun encrypt(plainText: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val sealed = cipher.iv + cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(sealed, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): JsonObject {
        val sealed = Base64.decode(encoded, Base64.NO_WRAP)
        require(sealed.size > 12) { "Encrypted config is incomplete." }
        val iv = sealed.copyOfRange(0, 12)
        val ciphertext = sealed.copyOfRange(12, sealed.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return JsonParser.parseString(String(cipher.doFinal(ciphertext), Charsets.UTF_8)).asJsonObject
    }

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build())
        return generator.generateKey()
    }
}
