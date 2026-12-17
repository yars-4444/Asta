package com.igarashi.vpn.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class ProfileCodecTest {
    private val sample = VpnConfig(
        host = "ssh.example.net",
        port = "443",
        username = "test-user",
        password = "not-for-export",
        privateKey = "PRIVATE KEY DATA",
        keyPassphrase = "key-secret",
        proxyHost = "proxy.example.net",
        proxyPort = "8080",
        payloadTemplate = "CONNECT [host_port] HTTP/1.1\\r\\nHost: [host_port]\\r\\n\\r\\n",
    )

    @Test fun exportOmitsAllCredentialFieldsAndRoundTripsSettings() {
        val json = ProfileCodec.exportJson(sample)
        assertFalse(json.contains("not-for-export"))
        assertFalse(json.contains("PRIVATE KEY DATA"))
        assertFalse(json.contains("key-secret"))
        assertFalse(json.contains("\"password\":"))
        val restored = ProfileCodec.importJson(json)
        assertEquals("ssh.example.net", restored.host)
        assertEquals("443", restored.port)
        assertEquals("test-user", restored.username)
        assertEquals("proxy.example.net", restored.proxyHost)
        assertEquals(sample.payloadTemplate, restored.payloadTemplate)
        assertEquals("", restored.password)
        assertEquals("", restored.privateKey)
    }

    @Test fun unexpectedCredentialKeysAreIgnoredOnImport() {
        val json = ProfileCodec.exportJson(sample).replace("\"username\":\"test-user\"", "\"username\":\"test-user\",\"password\":\"inject\"")
        assertEquals("", ProfileCodec.importJson(json).password)
    }

    @Test fun rejectsWrongFormatAndInvalidPorts() {
        assertThrows(IllegalArgumentException::class.java) { ProfileCodec.importJson("{}") }
        val badPort = """{"format":"igarashi-android-ssh-profile","version":1,"protocol":"SSH","config":{"host":"ssh.test","port":"70000"}}"""
        assertThrows(IllegalArgumentException::class.java) { ProfileCodec.importJson(badPort) }
    }
}
