package com.igarashi.vpn.vpn

import android.app.Service
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.VpnService
import android.os.Build
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.content.pm.ServiceInfo
import android.app.NotificationManager
import com.igarashi.vpn.security.ConfigRepository
import com.igarashi.vpn.model.VpnConfig
import com.jcraft.jsch.JSch
import com.jcraft.jsch.UserInfo
import hev.htproxy.TProxyService
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.io.File
import java.security.Security
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class IgarashiVpnService : VpnService() {
    companion object {
        const val ACTION_START = "com.igarashi.vpn.action.START"
        const val ACTION_STOP = "com.igarashi.vpn.action.STOP"
        const val ACTION_TRUST_DECISION = "com.igarashi.vpn.action.TRUST_DECISION"
        const val EXTRA_TRUST = "approved"
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val stopping = AtomicBoolean(false)
    @Volatile private var tunnel: ParcelFileDescriptor? = null
    @Volatile private var sshSession: com.jcraft.jsch.Session? = null
    @Volatile private var socksServer: SshSocks5Server? = null
    @Volatile private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onBind(intent: Intent?): IBinder? = super.onBind(intent)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TRUST_DECISION -> TunnelUiState.answerHostKeyApproval(intent.getBooleanExtra(EXTRA_TRUST, false))
            ACTION_STOP -> {
                TunnelUiState.answerHostKeyApproval(false)
                executor.execute { stopTunnel("Disconnected by user.") }
            }
            ACTION_START -> {
                if (!stopping.get()) {
                    startAsForeground("Starting securely…")
                    executor.execute { connectTunnel() }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startAsForeground(text: String) {
        VpnNotification.createChannel(this)
        val notification = VpnNotification.build(this, text)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(VpnNotification.NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        } else {
            startForeground(VpnNotification.NOTIFICATION_ID, notification)
        }
    }

    private fun updateStatus(status: String, log: String? = null, warning: Boolean = false) {
        TunnelUiState.setStatus(status)
        if (log != null) TunnelUiState.log(log, warning)
        getSystemService(NotificationManager::class.java)?.notify(
            VpnNotification.NOTIFICATION_ID,
            VpnNotification.build(this, status),
        )
    }

    private fun connectTunnel() {
        if (sshSession?.isConnected == true || tunnel != null) return
        stopping.set(false)
        val config = ConfigRepository.load(this)
        try {
            validate(config)
            updateStatus("Connecting to SSH…", "Starting an SSH connection.")
            if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
                Security.addProvider(BouncyCastleProvider())
            }

            val knownHosts = File(filesDir, "known_hosts")
            val jsch = JSch().apply { setKnownHosts(knownHosts.absolutePath) }
            if (config.authType == "privateKey") {
                jsch.addIdentity(
                    "igarashi-user-key",
                    config.privateKey.toByteArray(Charsets.UTF_8),
                    null,
                    config.keyPassphrase.takeIf { it.isNotEmpty() }?.toByteArray(Charsets.UTF_8),
                )
            }

            val ssh = jsch.getSession(config.username, config.host, config.port.toInt())
            sshSession = ssh
            ssh.setSocketFactory(ProtectedSocketFactory { socket -> protect(socket) })
            ssh.setConfig("StrictHostKeyChecking", "ask")
            ssh.setConfig("PreferredAuthentications", if (config.authType == "privateKey") "publickey" else "password")
            ssh.setServerAliveInterval(15_000)
            ssh.setServerAliveCountMax(3)
            ssh.setUserInfo(object : UserInfo {
                override fun getPassphrase(): String? = null
                override fun getPassword(): String? = null
                override fun promptPassphrase(message: String?): Boolean = false
                override fun promptPassword(message: String?): Boolean = false
                override fun promptYesNo(message: String?): Boolean {
                    val prompt = message?.takeIf { it.contains("fingerprint", ignoreCase = true) }
                        ?: "The SSH server presented a host key. Verify its fingerprint with your server administrator before trusting it."
                    updateStatus("Waiting for SSH host-key approval…")
                    return TunnelUiState.requestHostKeyApproval(prompt)
                }
                override fun showMessage(message: String?) { /* Never write SSH diagnostics or credentials to logs. */ }
            })
            if (config.authType == "password") ssh.setPassword(config.password)
            if (config.proxyHost.isNotBlank()) {
                ssh.setProxy(HttpPayloadProxy(config.proxyHost, config.proxyPort.toInt(), config.payloadTemplate))
            }

            // SSH sockets use the custom socket factory so protect() occurs before the TUN routes are installed.
            ssh.connect(25_000)
            if (!ssh.isConnected) error("SSH server did not complete authentication.")
            socksServer = SshSocks5Server(ssh).start()
            establishTun(socksServer!!.port)
            registerNetworkObserver()
            updateStatus("Connected", "SSH tunnel is connected. IPv4 TCP is routed through SSH.")
        } catch (error: Exception) {
            val message = safeMessage(error)
            stopTunnel("Connection failed: $message", warning = true)
        }
    }

    private fun establishTun(socksPort: Int) {
        val configFile = File(filesDir, "hev-tun.yml")
        configFile.writeText(
            """tunnel:
  name: tun0
  mtu: 1500
  ipv4: 198.18.0.1
  icmp: 'off'
socks5:
  address: 127.0.0.1
  port: $socksPort
  udp: 'udp'
mapdns:
  address: 198.18.0.2
  port: 53
  network: 100.64.0.0
  netmask: 255.192.0.0
misc:
  log-level: warn
"""
        )
        val tun = Builder()
            .setSession("IGARASHI")
            .setMtu(1500)
            .addAddress("198.18.0.1", 30)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("198.18.0.2")
            .establish() ?: error("Android did not create the VPN interface. Check VPN permission and device policy.")
        tunnel = tun
        if (!TProxyService.TProxyStartService(configFile.absolutePath, tun.fd)) {
            error("The tun-to-SOCKS engine could not start.")
        }
    }

    private fun validate(config: VpnConfig) {
        require(config.host.isNotBlank()) { "Enter an SSH server host." }
        require((config.port.toIntOrNull() ?: 0) in 1..65535) { "Enter a valid SSH port." }
        require(config.username.isNotBlank()) { "Enter the SSH username." }
        if (config.authType == "password") require(config.password.isNotEmpty()) { "Enter the SSH password." }
        else require(config.privateKey.isNotBlank()) { "Paste an SSH private key." }
        if (config.proxyHost.isNotBlank()) require((config.proxyPort.toIntOrNull() ?: 0) in 1..65535) { "Enter a valid HTTP proxy port." }
        require(config.payloadTemplate.length <= 4096) { "HTTP payload template must not exceed 4 KB." }
    }

    private fun safeMessage(error: Exception): String {
        val details = error.message.orEmpty().lowercase()
        return when {
            "auth fail" in details || "authentication" in details -> "SSH authentication failed. Check the username and password/key."
            "unknownhost" in details || "unknown host" in details -> "SSH host name could not be resolved."
            "timed out" in details || "timeout" in details -> "Connection timed out. Check the server, port, and proxy."
            "fingerprint" in details || "hostkey" in details || "host key" in details -> "SSH host-key verification was not approved or failed."
            "refused" in details -> "The server or HTTP proxy refused the connection."
            else -> "${error.javaClass.simpleName}. Check connectivity, SSH settings, and the host key."
        }
    }

    private fun registerNetworkObserver() {
        val manager = getSystemService(ConnectivityManager::class.java) ?: return
        runCatching {
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onLost(network: Network) {
                    TunnelUiState.log("Underlying network changed. The SSH socket may need a manual reconnect.", warning = true)
                    TunnelUiState.setStatus("Network changed — reconnect if traffic stops")
                }
            }
            manager.registerDefaultNetworkCallback(callback)
            networkCallback = callback
        }
    }

    private fun stopTunnel(message: String, warning: Boolean = false) {
        if (!stopping.compareAndSet(false, true)) return
        TunnelUiState.answerHostKeyApproval(false)
        runCatching { networkCallback?.let { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(it) } }
        networkCallback = null
        runCatching { TProxyService.TProxyStopService() }
        tunnel?.let { runCatching { it.close() } }
        tunnel = null
        runCatching { socksServer?.close() }
        socksServer = null
        runCatching { sshSession?.disconnect() }
        sshSession = null
        updateStatus(if (warning) "Connection failed" else "Disconnected", message, warning)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onRevoke() {
        TunnelUiState.answerHostKeyApproval(false)
        executor.execute { stopTunnel("VPN permission was revoked by Android.", warning = true) }
        super.onRevoke()
    }

    override fun onDestroy() {
        TunnelUiState.answerHostKeyApproval(false)
        if (!stopping.get()) {
            runCatching { TProxyService.TProxyStopService() }
            runCatching { tunnel?.close() }
            runCatching { socksServer?.close() }
            runCatching { sshSession?.disconnect() }
        }
        tunnel = null; socksServer = null; sshSession = null
        executor.shutdownNow()
        super.onDestroy()
    }
}
