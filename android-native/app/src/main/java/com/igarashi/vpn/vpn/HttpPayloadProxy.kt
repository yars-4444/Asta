package com.igarashi.vpn.vpn

import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Proxy
import com.jcraft.jsch.SocketFactory
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.nio.charset.StandardCharsets

/** HTTP CONNECT-style proxy with an optional, portable request template. */
internal class HttpPayloadProxy(
    private val proxyHost: String,
    private val proxyPort: Int,
    private val template: String,
) : Proxy {
    @Volatile private var socket: Socket? = null

    override fun connect(socketFactory: SocketFactory, host: String, port: Int, timeout: Int) {
        val connection = socketFactory.createSocket(proxyHost, proxyPort)
        socket = connection
        try {
            connection.soTimeout = timeout
            val request = render(host, port)
            val output = connection.getOutputStream()
            output.write(request.toByteArray(StandardCharsets.ISO_8859_1))
            val terminator = when {
                request.endsWith("\r\n\r\n") -> ""
                request.endsWith("\r\n") -> "\r\n"
                else -> "\r\n\r\n"
            }
            if (terminator.isNotEmpty()) output.write(terminator.toByteArray(StandardCharsets.ISO_8859_1))
            output.flush()

            val header = readHeader(connection.getInputStream())
            val status = String(header.toByteArray(), StandardCharsets.ISO_8859_1)
                .lineSequence().firstOrNull().orEmpty().trim()
            val code = status.split(Regex("\\s+"), limit = 3).getOrNull(1)?.toIntOrNull()
            if (code == null || code !in 200..299) throw JSchException("HTTP proxy rejected the SSH tunnel.")
            connection.soTimeout = 0
        } catch (error: Exception) {
            close()
            if (error is JSchException) throw error
            throw JSchException("Could not establish an HTTP proxy tunnel.", error)
        }
    }

    private fun render(host: String, port: Int): String {
        val hostPort = if (host.contains(':') && !host.startsWith('[')) "[$host]:$port" else "$host:$port"
        val source = template.ifBlank {
            "CONNECT [host_port] HTTP/1.1\\r\\nHost: [host_port]\\r\\n\\r\\n"
        }
        return source
            .replace("[host_port]", hostPort)
            .replace("[host]", host)
            .replace("[port]", port.toString())
            .replace("[crlf]", "\r\n")
            .replace("\\r\\n", "\r\n")
            .replace("\\r", "\r")
            .replace("\\n", "\n")
    }

    /** Read without buffering beyond the header so SSH bytes remain available to JSch. */
    private fun readHeader(input: InputStream): ByteArrayOutputStream {
        val bytes = ByteArrayOutputStream()
        while (bytes.size() < MAX_HEADER_BYTES) {
            val value = input.read()
            if (value < 0) throw JSchException("HTTP proxy closed before replying.")
            bytes.write(value)
            val data = bytes.toByteArray()
            val size = data.size
            if (size >= 4 && data[size - 4] == 13.toByte() && data[size - 3] == 10.toByte() &&
                data[size - 2] == 13.toByte() && data[size - 1] == 10.toByte()
            ) return bytes
        }
        throw JSchException("HTTP proxy response headers are too large.")
    }

    override fun getInputStream(): InputStream = socket?.getInputStream()
        ?: throw IllegalStateException("HTTP proxy is not connected.")

    override fun getOutputStream(): OutputStream = socket?.getOutputStream()
        ?: throw IllegalStateException("HTTP proxy is not connected.")

    override fun getSocket(): Socket = socket ?: throw IllegalStateException("HTTP proxy is not connected.")

    override fun close() {
        runCatching { socket?.close() }
        socket = null
    }

    private companion object {
        const val MAX_HEADER_BYTES = 16 * 1024
    }
}
