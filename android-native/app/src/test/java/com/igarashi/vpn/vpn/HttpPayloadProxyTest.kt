package com.igarashi.vpn.vpn

import com.jcraft.jsch.JSchException
import com.jcraft.jsch.SocketFactory
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class HttpPayloadProxyTest {
    @Test fun substitutesDestinationTokensAndAcceptsSuccessfulTunnelResponse() {
        val listener = ServerSocket(0)
        val executor = Executors.newSingleThreadExecutor()
        val requestFuture = executor.submit<String> {
            listener.accept().use { peer ->
                val request = readHeaders(peer.getInputStream())
                peer.getOutputStream().write("HTTP/1.1 200 Connection established\r\n\r\n".toByteArray())
                peer.getOutputStream().flush()
                request
            }
        }
        val proxy = HttpPayloadProxy(
            "127.0.0.1",
            listener.localPort,
            "CONNECT [host_port] HTTP/1.1[crlf]Host: [host][crlf][crlf]",
        )
        try {
            proxy.connect(PlainSocketFactory, "origin.example", 443, 3_000)
            val request = requestFuture.get(5, TimeUnit.SECONDS)
            assertTrue(request.startsWith("CONNECT origin.example:443 HTTP/1.1\r\n"))
            assertTrue(request.contains("Host: origin.example\r\n"))
        } finally {
            proxy.close()
            listener.close()
            executor.shutdownNow()
        }
    }

    @Test fun rejectsNonSuccessfulProxyResponse() {
        val listener = ServerSocket(0)
        val executor = Executors.newSingleThreadExecutor()
        val requestFuture = executor.submit {
            listener.accept().use { peer ->
                readHeaders(peer.getInputStream())
                peer.getOutputStream().write("HTTP/1.1 407 Proxy Authentication Required\r\n\r\n".toByteArray())
                peer.getOutputStream().flush()
            }
        }
        val proxy = HttpPayloadProxy("127.0.0.1", listener.localPort, "")
        try {
            try {
                proxy.connect(PlainSocketFactory, "origin.example", 22, 3_000)
                fail("Expected a rejected proxy response.")
            } catch (_: JSchException) {
                requestFuture.get(5, TimeUnit.SECONDS)
            }
        } finally {
            proxy.close()
            listener.close()
            executor.shutdownNow()
        }
    }

    private fun readHeaders(input: InputStream): String {
        val bytes = ByteArrayOutputStream()
        while (bytes.size() < 16 * 1024) {
            val value = input.read()
            if (value < 0) break
            bytes.write(value)
            val data = bytes.toByteArray()
            val size = data.size
            if (size >= 4 && data[size - 4] == 13.toByte() && data[size - 3] == 10.toByte() &&
                data[size - 2] == 13.toByte() && data[size - 1] == 10.toByte()
            ) return bytes.toString(StandardCharsets.ISO_8859_1)
        }
        return bytes.toString(StandardCharsets.ISO_8859_1)
    }

    private object PlainSocketFactory : SocketFactory {
        override fun createSocket(host: String, port: Int): Socket = Socket(host, port)
        override fun getInputStream(socket: Socket): InputStream = socket.getInputStream()
        override fun getOutputStream(socket: Socket): OutputStream = socket.getOutputStream()
    }
}
