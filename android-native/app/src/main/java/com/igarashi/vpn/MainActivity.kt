package com.igarashi.vpn

import android.Manifest
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.igarashi.vpn.model.ProfileCodec
import com.igarashi.vpn.model.VpnConfig
import com.igarashi.vpn.security.ConfigRepository
import com.igarashi.vpn.vpn.IgarashiVpnService
import com.igarashi.vpn.vpn.TunnelUiState

private val Night = Color(0xFF061B2B)
private val CardBlue = Color(0xFF0C2B40)
private val Sky = Color(0xFF52C9F5)
private val Ice = Color(0xFFD9F6FF)
private val Muted = Color(0xFF9CB8C7)

class MainActivity : ComponentActivity() {
    private lateinit var vpnPermissionLauncher: ActivityResultLauncher<Intent>
    private lateinit var notificationPermissionLauncher: ActivityResultLauncher<String>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vpnPermissionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) startVpnService()
            else Toast.makeText(this, "VPN permission is required to start a tunnel.", Toast.LENGTH_LONG).show()
        }
        notificationPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            requestVpnConsent()
        }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Sky,
                onPrimary = Night,
                background = Night,
                surface = CardBlue,
                onSurface = Ice,
                secondary = Color(0xFF8BE1FF),
                error = Color(0xFFFF8A91),
            )) {
                IgarashiScreen(
                    activity = this,
                    requestConnect = ::requestConnect,
                    disconnect = ::disconnect,
                )
            }
        }
    }

    private fun requestConnect(config: VpnConfig) {
        ConfigRepository.save(this, config)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else requestVpnConsent()
    }

    private fun requestVpnConsent() {
        val consent = VpnService.prepare(this)
        if (consent == null) startVpnService() else vpnPermissionLauncher.launch(consent)
    }

    private fun startVpnService() {
        val intent = Intent(this, IgarashiVpnService::class.java).setAction(IgarashiVpnService.ACTION_START)
        ContextCompat.startForegroundService(this, intent)
    }

    private fun disconnect() {
        startService(Intent(this, IgarashiVpnService::class.java).setAction(IgarashiVpnService.ACTION_STOP))
    }
}

@Composable
private fun IgarashiScreen(
    activity: MainActivity,
    requestConnect: (VpnConfig) -> Unit,
    disconnect: () -> Unit,
) {
    var config by remember { mutableStateOf(ConfigRepository.load(activity)) }
    var importText by remember { mutableStateOf("") }
    var exportedJson by remember { mutableStateOf("") }
    var showSecret by remember { mutableStateOf(false) }
    val status by TunnelUiState.status.collectAsState()
    val logs by TunnelUiState.logs.collectAsState()
    val hostPrompt by TunnelUiState.hostKeyPrompt.collectAsState()
    val connected = status == "Connected" || status.startsWith("Network changed")
    val busy = status.startsWith("Connecting") || status.startsWith("Waiting")

    if (hostPrompt != null) {
        AlertDialog(
            onDismissRequest = { TunnelUiState.answerHostKeyApproval(false) },
            title = { Text("Verify SSH server fingerprint") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Compare this fingerprint with your VPS administrator or a trusted out-of-band source. Do not approve a key you cannot verify.", color = Muted)
                    Surface(color = Night, shape = RoundedCornerShape(12.dp)) {
                        Text(hostPrompt.orEmpty(), modifier = Modifier.padding(14.dp), color = Ice, fontSize = 13.sp)
                    }
                    Text("Approving saves the key locally. A different key will require a new review.", color = Muted, fontSize = 12.sp)
                }
            },
            confirmButton = { TextButton(onClick = { TunnelUiState.answerHostKeyApproval(true) }) { Text("TRUST THIS KEY") } },
            dismissButton = { TextButton(onClick = { TunnelUiState.answerHostKeyApproval(false) }) { Text("REJECT") } },
            containerColor = CardBlue,
            titleContentColor = Ice,
            textContentColor = Ice,
        )
    }

    Surface(modifier = Modifier.fillMaxSize(), color = Night) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF092A40), Night)))
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(13.dp), color = Sky, modifier = Modifier.size(46.dp)) {
                    androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                        Text("ϟ", color = Night, fontSize = 30.sp, fontWeight = FontWeight.Black)
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("IGARASHI", color = Ice, fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
                    Text("SECURE SSH TUNNEL", color = Sky, fontSize = 10.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
                }
                StatusPill(status)
            }

            Card(colors = CardDefaults.cardColors(containerColor = CardBlue), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (connected) "TUNNEL ACTIVE" else if (busy) "SECURE HANDSHAKE" else "TUNNEL CONTROL", color = Sky, fontSize = 11.sp, letterSpacing = 1.8.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(9.dp))
                    Text(status, color = Ice, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = { if (connected) disconnect() else if (!busy) requestConnect(config) },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().height(58.dp),
                        shape = RoundedCornerShape(17.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = if (connected) Color(0xFFFF747F) else Sky, contentColor = Night),
                    ) {
                        Text(if (connected) "DISCONNECT" else if (busy) "CONNECTING…" else "CONNECT", fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("The Android VPN permission prompt appears before any traffic is routed.", color = Muted, fontSize = 11.sp)
                }
            }

            SectionCard("SSH SERVER", "IPv4 TCP via an SSH server you are authorized to use") {
                AppField("Server hostname / IP", config.host, { config = config.copy(host = it) }, placeholder = "ssh.example.com")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppField("SSH port", config.port, { config = config.copy(port = it) }, Modifier.weight(0.8f), "22")
                    AppField("Username", config.username, { config = config.copy(username = it) }, Modifier.weight(1.2f), "vpn-user")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { config = config.copy(authType = "password") }, modifier = Modifier.weight(1f)) { Text(if (config.authType == "password") "● Password" else "Password") }
                    OutlinedButton(onClick = { config = config.copy(authType = "privateKey") }, modifier = Modifier.weight(1f)) { Text(if (config.authType == "privateKey") "● Private key" else "Private key") }
                }
                if (config.authType == "password") {
                    AppField("SSH password", config.password, { config = config.copy(password = it) }, placeholder = "Stored encrypted on this device", secret = true, reveal = showSecret, onReveal = { showSecret = !showSecret })
                } else {
                    AppField("OpenSSH private key", config.privateKey, { config = config.copy(privateKey = it) }, placeholder = "-----BEGIN OPENSSH PRIVATE KEY-----", secret = true, multiline = true, reveal = showSecret, onReveal = { showSecret = !showSecret })
                    AppField("Key passphrase (optional)", config.keyPassphrase, { config = config.copy(keyPassphrase = it) }, placeholder = "Only if the key is encrypted", secret = true, reveal = showSecret, onReveal = { showSecret = !showSecret })
                }
                Text("Passwords, private keys, key passphrases, and payload templates are encrypted locally with Android Keystore-backed AES-GCM.", color = Muted, fontSize = 11.sp)
            }

            SectionCard("OPTIONAL HTTP PROXY + PAYLOAD", "Used only to reach the SSH server") {
                AppField("Proxy hostname / IP", config.proxyHost, { config = config.copy(proxyHost = it) }, placeholder = "Leave empty to connect directly")
                AppField("Proxy port", config.proxyPort, { config = config.copy(proxyPort = it) }, placeholder = "8080")
                AppField(
                    "HTTP request payload template",
                    config.payloadTemplate,
                    { config = config.copy(payloadTemplate = it) },
                    placeholder = "CONNECT [host_port] HTTP/1.1\\r\\nHost: [host_port]\\r\\n\\r\\n",
                    multiline = true,
                )
                Text("Tokens: [host], [port], [host_port], [crlf]. Empty payload uses a standard CONNECT request. The template is sent only to the proxy and included in profile export.", color = Muted, fontSize = 11.sp)
                Text("Review exported payloads for hard-coded tokens or credentials before sharing.", color = Color(0xFFFFD27A), fontSize = 11.sp)
                Text("Proxy authentication is not implemented in this build.", color = Muted, fontSize = 11.sp)
            }

            SectionCard("PORTABLE PROFILE", "Versioned JSON; SSH credential fields are omitted") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = {
                        val json = ProfileCodec.exportJson(config)
                        exportedJson = json
                        TunnelUiState.log("SSH profile exported; SSH credential fields are omitted.")
                        val share = Intent(Intent.ACTION_SEND).apply {
                            type = "application/json"
                            putExtra(Intent.EXTRA_TEXT, json)
                        }
                        activity.startActivity(Intent.createChooser(share, "Export IGARASHI profile"))
                    }, modifier = Modifier.weight(1f)) { Text("EXPORT JSON") }
                    OutlinedButton(onClick = {
                        try {
                            config = ConfigRepository.importProfile(activity, importText)
                            importText = ""
                            exportedJson = ""
                            TunnelUiState.log("Profile imported; enter its SSH password or key again.")
                            Toast.makeText(activity, "Imported. Re-enter SSH credentials.", Toast.LENGTH_LONG).show()
                        } catch (error: Exception) {
                            Toast.makeText(activity, error.message ?: "Invalid profile.", Toast.LENGTH_LONG).show()
                        }
                    }, modifier = Modifier.weight(1f)) { Text("IMPORT JSON") }
                }
                AppField("Paste exported JSON", importText, { importText = it }, placeholder = "igarashi-android-ssh-profile", multiline = true)
                if (exportedJson.isNotBlank()) {
                    Text("Latest export: SSH secrets omitted; review payload text before sharing:", color = Sky, fontSize = 11.sp)
                    Text(exportedJson, color = Muted, fontSize = 10.sp)
                }
            }

            SectionCard("NETWORK SCOPE & LIMITATIONS", "Read before connecting") {
                Bullet("IPv4 TCP routes through the SSH server. UDP is not tunneled; UDP-only apps and QUIC may fail.")
                Bullet("IPv6 routes are not installed and may use the underlying network. No kill switch is provided.")
                Bullet("DNS is pointed at the local tun2socks DNS mapper; its no-leak behavior still needs real-device verification.")
                Bullet("Apps using their own encrypted DNS and device-specific routing rules may behave differently.")
                Bullet("This app does not claim that DNS or traffic leak protection is fully tested.")
            }

            SectionCard("ACTIVITY", "Operational messages only; secrets are never logged") {
                if (logs.isEmpty()) Text("No events yet.", color = Muted)
                logs.take(12).forEach { line ->
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
                        Text(line.time, color = Muted, fontSize = 10.sp)
                        Spacer(Modifier.width(9.dp))
                        Text(line.message, color = if (line.warning) Color(0xFFFFD27A) else Ice, fontSize = 11.sp)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun StatusPill(text: String) {
    Surface(shape = RoundedCornerShape(30.dp), color = if (text == "Connected") Color(0xFF174D46) else Color(0xFF233A49)) {
        Text(text.uppercase(), color = if (text == "Connected") Color(0xFF8FF0C7) else Muted, modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp), fontSize = 9.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SectionCard(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = CardBlue), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, color = Sky, fontSize = 12.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.ExtraBold)
            Text(subtitle, color = Muted, fontSize = 11.sp)
            Divider(color = Color(0xFF24465A))
            content()
        }
    }
}

@Composable
private fun AppField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    secret: Boolean = false,
    multiline: Boolean = false,
    reveal: Boolean = false,
    onReveal: (() -> Unit)? = null,
) {
    Column(modifier = modifier) {
        Text(label, color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(placeholder, color = Muted.copy(alpha = 0.65f), fontSize = 12.sp) },
            singleLine = !multiline,
            minLines = if (multiline) 3 else 1,
            maxLines = if (multiline) 5 else 1,
            visualTransformation = if (secret && !reveal) PasswordVisualTransformation() else VisualTransformation.None,
            trailingIcon = if (secret && onReveal != null) ({ TextButton(onClick = onReveal) { Text(if (reveal) "HIDE" else "SHOW") } }) else null,
            shape = RoundedCornerShape(12.dp),
        )
    }
}

@Composable
private fun Bullet(text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text("•", color = Sky, fontWeight = FontWeight.Black)
        Spacer(Modifier.width(8.dp))
        Text(text, color = Muted, fontSize = 11.sp, lineHeight = 17.sp)
    }
}
