package com.igarashi.vpn.vpn

import com.jcraft.jsch.ChannelDirectTCPIP
import com.jcraft.jsch.Session
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** A minimal loopback SOCKS5 CONNECT endpoint. No authentication is exposed off-device. */
internal class SshSocks5Server(private val session: Session) : AutoCloseable {
    private val running = AtomicBoolean(false)
    private val workers: ExecutorService = Executors.newFixedThreadPool(32)
    private val listener = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = listener.localPort

    fun start(): SshSocks5Server {
        check(running.compareAndSet(false, true))
        Thread({
            while (running.get()) {
                try {
                    val client = listener.accept()
                    workers.execute { serve(client) }
                } catch (_: Exception) {
                    if (running.get()) TunnelUiState.log("Local SSH proxy listener stopped.", warning = true)
                }
            }
        }, "igarashi-socks5-accept").apply { isDaemon = true }.start()
        return this
    }

    private fun serve(client: Socket) {
        var channel: ChannelDirectTCPIP? = null
        try {
            client.use { socket ->
                socket.soTimeout = 30_000
                val input = DataInputStream(socket.getInputStream())
                val output = DataOutputStream(socket.getOutputStream())
                if (input.readUnsignedByte() != 5) return
                val methodCount = input.readUnsignedByte()
                val methods = ByteArray(methodCount)
                input.readFully(methods)
                if (methods.none { it.toInt() == 0 }) {
                    output.write(byteArrayOf(5, 0xff.toByte())); output.flush(); return
                }
                output.write(byteArrayOf(5, 0)); output.flush()

                val version = input.readUnsignedByte()
                val command = input.readUnsignedByte()
                input.readUnsignedByte() // reserved
                val addressType = input.readUnsignedByte()
                if (version != 5 || command != 1) {
                    reply(output, 7); return
                }
                val host = when (addressType) {
                    1 -> InetAddress.getByAddress(ByteArray(4).also(input::readFully)).hostAddress
                    3 -> {
                        val length = input.readUnsignedByte()
                        require(length in 1..253) { "Invalid SOCKS hostname." }
                        String(ByteArray(length).also(input::readFully), Charsets.US_ASCII)
                    }
                    4 -> InetAddress.getByAddress(ByteArray(16).also(input::readFully)).hostAddress
                    else -> { reply(output, 8); return }
                }
                val destinationPort = input.readUnsignedShort()
                val ssh = session.openChannel("direct-tcpip") as ChannelDirectTCPIP
                channel = ssh
                ssh.setHost(host)
                ssh.setPort(destinationPort)
                ssh.setOrgIPAddress(socket.inetAddress.hostAddress ?: "127.0.0.1")
                ssh.setOrgPort(socket.port)
                ssh.connect(15_000)
                reply(output, 0)
                socket.soTimeout = 0
                val toSsh = ssh.outputStream
                val fromSsh = ssh.inputStream

                val upload = Thread({
                    try { pump(input, toSsh) } catch (_: Exception) { }
                    // Closing JSch's channel output stream sends SSH_MSG_CHANNEL_EOF.
                    finally { runCatching { toSsh.close() } }
                }, "igarashi-socks5-up")
                val download = Thread({
                    try { pump(fromSsh, output) } catch (_: Exception) { }
                    finally { runCatching { ssh.disconnect() }; runCatching { socket.close() } }
                }, "igarashi-socks5-down")
                upload.isDaemon = true; download.isDaemon = true
                upload.start(); download.start()
                runCatching { upload.join() }
                runCatching { download.join() }
            }
        } catch (_: EOFException) {
            // Client closed its connection.
        } catch (_: Exception) {
            // Avoid emitting hostnames or request data in logs.
            runCatching { DataOutputStream(client.getOutputStream()).also { reply(it, 1) } }
        } finally {
            runCatching { channel?.disconnect() }
        }
    }

    private fun reply(output: DataOutputStream, status: Int) {
        output.write(byteArrayOf(5, status.toByte(), 0, 1, 0, 0, 0, 0, 0, 0))
        output.flush()
    }

    private fun pump(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return
            output.write(buffer, 0, count)
            output.flush()
        }
    }

    override fun close() {
        if (running.compareAndSet(true, false)) runCatching { listener.close() }
        workers.shutdownNow()
    }
}
