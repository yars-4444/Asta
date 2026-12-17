package com.igarashi.vpn.vpn

import com.jcraft.jsch.JSchException
import com.jcraft.jsch.SocketFactory
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket

/** Connects upstream sockets only after VpnService.protect() bypasses the TUN route. */
internal class ProtectedSocketFactory(private val protect: (Socket) -> Boolean) : SocketFactory {
    override fun createSocket(host: String, port: Int): Socket {
        val socket = Socket()
        try {
            if (!protect(socket)) throw JSchException("Android could not protect the upstream SSH socket.")
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(host, port), 20_000)
            return socket
        } catch (error: Exception) {
            runCatching { socket.close() }
            if (error is JSchException) throw error
            throw JSchException("Could not open the protected upstream socket.", error)
        }
    }

    override fun getInputStream(socket: Socket): InputStream = socket.getInputStream()
    override fun getOutputStream(socket: Socket): OutputStream = socket.getOutputStream()
}
