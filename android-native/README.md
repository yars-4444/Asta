# IGARASHI for Android

This folder is a standalone Kotlin/Jetpack Compose Android Studio project. The existing Expo preview remains at the repository root; this native implementation is separate so the earlier UI prototype is preserved.

## Environment and prerequisites

The inspected Manus sandbox is Linux ARM64. A full JDK 21 was installed to replace the initially runtime-only Java installation, and the Gradle 8.13 wrapper runs. Android SDK/platform tools, Android Studio, ADB, and an emulator are still absent. `./gradlew testDebugUnitTest` was attempted but stopped before task execution because no Android SDK location is configured. Separately, five Android-independent JVM tests for profile JSON and HTTP payload proxy behavior passed in a temporary JVM-only harness; this is not a native Android build or device test.

Install Android Studio with a JDK 17 or newer, Android SDK Platform 35, and Android SDK Build-Tools 35.0.0. NDK is not needed for the normal app build because the pinned HEV Android AAR is bundled in `app/libs/` and provides four common ABIs. Open this `android-native/` folder in Android Studio and allow Gradle sync.

## Build and install

From this folder:

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

On Windows, use `gradlew.bat` instead. The debug APK is unsigned for release distribution; configure an Android Studio signing key before publishing. Android Studio can also build it with **Build > Build Bundle(s) / APK(s) > Build APK(s)**.

## Build APK through GitHub Actions

The repository includes `.github/workflows/android.yml`. On each push or pull request to `main`, and when manually started with **Actions > IGARASHI Android APK > Run workflow**, GitHub installs JDK 17 and Android SDK 35, runs `testDebugUnitTest`, builds the debug APK, and uploads `igarashi-debug-apk` as a workflow artifact. To download it on a phone, open the repository in a browser, go to **Actions**, select a successful **IGARASHI Android APK** run, then download the artifact ZIP. Extract the APK and install it; Android may ask you to allow installation from that browser/file manager. This debug APK is for testing, not Play Store release distribution.

## What is implemented

- Original IGARASHI sky-blue Compose interface, SSH password or private-key authentication, optional unauthenticated HTTP CONNECT proxy, explicit connect/disconnect status, operational logs, and an ongoing foreground notification.
- Android `VpnService.prepare()` permission flow; default IPv4 route; protected SSH/proxy sockets using `VpnService.protect()` before connecting; cleanup closes the TUN descriptor and stops the native engine.
- SSH host keys are checked with JSch `StrictHostKeyChecking=ask`. On first use or key change, the app displays JSch's fingerprint prompt and pauses until the user explicitly accepts or rejects. Verify it independently with the server administrator; never accept an unverified key.
- A loopback-only SOCKS5 CONNECT bridge maps TCP flows to SSH `direct-tcpip` channels. The bridge does not implement SOCKS UDP ASSOCIATE.
- Passwords, pasted private keys, key passphrases, and payload templates are AES-GCM encrypted using an Android Keystore-backed key. Versioned JSON export/import includes SSH host, port, username, proxy settings, and an optional HTTP request payload template, but omits SSH password/key/passphrase values; importing JSON clears stored SSH credentials so they must be entered again. Because a user-authored payload may itself contain a token, review it before sharing the exported JSON.
- The optional payload template is sent to the configured HTTP proxy and supports `[host]`, `[port]`, `[host_port]`, and `[crlf]`. Empty template uses a standard `CONNECT` request. It must yield a successful HTTP response before the SSH handshake. The template is user-controlled; review it for embedded tokens or other secrets before sharing an exported profile.

## Components and licenses

- [HEV SOCKS5 Tunnel](https://github.com/heiher/hev-socks5-tunnel), pinned upstream release 2.21.0, MIT: maintained native TUN-to-SOCKS implementation. Its prebuilt Android AAR and license are included; SHA-256 is listed in `THIRD_PARTY_NOTICES.md`.
- [mwiede JSch](https://github.com/mwiede/jsch), pinned Maven dependency 2.28.0, BSD-style license: SSH2 client and host-key verification. Its license text is in `licenses/JSCH-BSD-LICENSE.txt`.
- Bouncy Castle, Gson, AndroidX and Jetpack Compose licenses and dependency details are listed in `THIRD_PARTY_NOTICES.md`.

## Authorized SSH server setup (Ubuntu VPS)

Only connect to a server you own or have permission to use. A dedicated unprivileged SSH account and public-key authentication are preferred.

1. On the VPS, install and start OpenSSH Server:
   ```bash
   sudo apt update
   sudo apt install openssh-server
   sudo systemctl enable --now ssh
   ```
2. Create a dedicated account and install its public key using your provider console or a trusted administrator:
   ```bash
   sudo adduser igarashi
   sudo install -d -m 700 -o igarashi -g igarashi /home/igarashi/.ssh
   sudo install -m 600 -o igarashi -g igarashi /dev/null /home/igarashi/.ssh/authorized_keys
   ```
   Append only the public key corresponding to the private key entered in IGARASHI. Never paste or send the private key to a server administrator.
3. Allow SSH through the provider firewall and host firewall only from networks you intend to use. Example for a standard SSH port:
   ```bash
   sudo ufw allow OpenSSH
   sudo ufw status
   ```
   Avoid enabling password login over the public Internet. If you intentionally test password login, use a strong unique password and revert to key-only authentication afterward.
4. Obtain the SSH host public-key fingerprint out of band on the VPS:
   ```bash
   sudo ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub -E sha256
   ```
   Compare the displayed `SHA256:` fingerprint with IGARASHI's first-use dialog. If they differ, reject and investigate. A changed key may be legitimate after server reinstallation, but verify it out of band before replacing trust.
5. Keep the OS and OpenSSH patched, use a non-root account, retain provider-console access, and do not expose the app's passwords or private keys in screenshots or logs.

A corporate HTTP proxy may be entered as host/port if it allows the SSH connection. The optional payload editor can customize the request sent to that proxy; proxy username/password authentication is not implemented.

## Device test plan

Use a personal test phone with Android 10/API 29 or later. The included HEV Android library declares API 29 as its minimum. Install the debug APK, use only an authorized SSH server, and verify its host fingerprint before accepting it.

1. Connect, accept Android's VPN permission dialog, then compare the SSH fingerprint to the VPS value above.
2. After connection, check a public IPv4 address (for example `https://icanhazip.com`) and confirm it matches the VPS egress. This checks an IPv4 TCP request, not all traffic types.
3. Run a DNS leak test and compare the reported resolver with the expected egress. DNS is directed to the local HEV `mapdns` endpoint, but DNS-leak behavior has **not** been verified on real Android hardware; do not treat the test plan or configuration as a guarantee.
4. Test a wrong password/key, closed SSH port, unreachable host, rejected fingerprint, and unavailable proxy. Confirm an actionable failed state, no false “connected” state, and no credentials in the activity log.
5. Disconnect from the app and notification. Repeat after changing Wi-Fi/mobile networks. This build signals that manual reconnection may be needed; it does not promise seamless reconnect.
6. Test IPv6 and UDP-only applications separately. IPv6 is not routed by this build and may bypass the tunnel. UDP (including QUIC, many games, calls, and other UDP apps) is not carried by the SSH SOCKS bridge and will fail or behave inconsistently.

## Important limitations and security notes

- **No kill switch is implemented.** Android's VPN route alone is not a lockdown guarantee; a user or OS network transition may expose traffic.
- Only IPv4 is included in the VPN route. IPv6 is not protected and can use the underlying network.
- The tunnel is TCP-only. SOCKS5 UDP ASSOCIATE is rejected; UDP is unsupported. This includes DNS traffic paths that do not use the configured mapper.
- The app configures HEV `mapdns` and the Android VPN DNS address, but this behavior is not device-tested here. Do not claim comprehensive DNS leak protection.
- Per-app routing, captive-portal handling, automatic reconnection, proxy authentication, and a tested kill switch are not implemented.
- Real SSH/VPS interoperability, a built APK, and Android-device test results remain unverified because this sandbox has no Android SDK, ADB, emulator, or attached device. Run the build and test plan above before relying on the tunnel.
