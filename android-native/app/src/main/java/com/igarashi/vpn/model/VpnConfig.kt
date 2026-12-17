package com.igarashi.vpn.model

import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** SSH authentication credentials stay in memory/Keystore and are absent from portable profiles. */
data class VpnConfig(
    val host: String = "",
    val port: String = "22",
    val username: String = "",
    val authType: String = "password",
    val password: String = "",
    val privateKey: String = "",
    val keyPassphrase: String = "",
    val proxyHost: String = "",
    val proxyPort: String = "8080",
    val payloadTemplate: String = "",
)

object ProfileCodec {
    private const val FORMAT = "igarashi-android-ssh-profile"
    private const val VERSION = 1
    private const val MAX_PROFILE_SIZE = 32_000

    fun exportJson(config: VpnConfig): String {
        require(config.payloadTemplate.length <= 4096) { "HTTP payload template must not exceed 4 KB." }
        val root = JsonObject().apply {
            addProperty("format", FORMAT)
            addProperty("version", VERSION)
            addProperty("credentialsIncluded", false)
            addProperty("payloadTemplateMayContainSecrets", config.payloadTemplate.isNotBlank())
            addProperty("protocol", "SSH")
            add("config", JsonObject().apply {
                addProperty("host", config.host)
                addProperty("port", config.port)
                addProperty("username", config.username)
                addProperty("authType", config.authType)
                addProperty("proxyHost", config.proxyHost)
                addProperty("proxyPort", config.proxyPort)
                addProperty("payloadTemplate", config.payloadTemplate)
            })
        }
        return root.toString()
    }

    fun importJson(text: String): VpnConfig {
        require(text.length <= MAX_PROFILE_SIZE) { "Profile exceeds 32 KB." }
        val root = try { JsonParser.parseString(text) } catch (_: Exception) {
            throw IllegalArgumentException("Profile is not valid JSON.")
        }
        require(root.isJsonObject) { "Profile must be a JSON object." }
        val obj = root.asJsonObject
        require(obj.string("format", "", 64) == FORMAT) { "Unsupported profile format." }
        require(obj.int("version", -1) == VERSION) { "Unsupported profile version." }
        require(obj.string("protocol", "", 16) == "SSH") { "Only SSH profiles are supported." }
        val config = obj.getAsJsonObject("config") ?: throw IllegalArgumentException("Profile settings are missing.")
        val host = config.string("host", "", 253)
        val port = config.string("port", "22", 5)
        val username = config.string("username", "", 128)
        val authType = config.string("authType", "password", 16)
        val proxyHost = config.string("proxyHost", "", 253)
        val proxyPort = config.string("proxyPort", "8080", 5)
        val payloadTemplate = config.string("payloadTemplate", "", 4096)
        require(authType == "password" || authType == "privateKey") { "Unsupported SSH authentication type." }
        if (host.isNotBlank()) require((port.toIntOrNull() ?: 0) in 1..65535) { "Invalid SSH port." }
        if (proxyHost.isNotBlank()) require((proxyPort.toIntOrNull() ?: 0) in 1..65535) { "Invalid HTTP proxy port." }
        return VpnConfig(
            host = host,
            port = port,
            username = username,
            authType = authType,
            password = "",
            privateKey = "",
            keyPassphrase = "",
            proxyHost = proxyHost,
            proxyPort = proxyPort,
            payloadTemplate = payloadTemplate,
        )
    }

    private fun JsonObject.string(key: String, default: String, maxLength: Int): String {
        val value = get(key) ?: return default
        require(value.isJsonPrimitive && value.asJsonPrimitive.isString) { "Invalid $key value." }
        return value.asString.also { require(it.length <= maxLength) { "$key is too long." } }
    }

    private fun JsonObject.int(key: String, default: Int): Int {
        val value = get(key) ?: return default
        require(value.isJsonPrimitive && value.asJsonPrimitive.isNumber) { "Invalid $key value." }
        return value.asInt
    }
}
