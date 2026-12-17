# Implementation sources

Checked 2026-12-17.

- Android [`VpnService` API reference](https://developer.android.com/reference/android/net/VpnService): a VPN app must request user authorization with `prepare()`, create its TUN interface with `Builder.establish()`, and can call `protect(Socket)` to exclude upstream sockets from its own VPN routes. The app uses these APIs; hardware behavior still requires device testing.
- Android [foreground-service types](https://developer.android.com/develop/background-work/services/fgs/service-types): API 34+ foreground services must declare an appropriate type and type permission. The native service declares `systemExempted` / `FOREGROUND_SERVICE_SYSTEM_EXEMPTED` for the VPN-service use case.
- HEV [`hev-socks5-tunnel`](https://github.com/heiher/hev-socks5-tunnel): upstream documents Android builds, a Java/Kotlin API taking the VPN TUN file descriptor, IPv4/IPv6 and TCP/UDP support, and the MIT license. The app bundles release [2.21.0](https://github.com/heiher/hev-socks5-tunnel/releases/tag/2.21.0) (AAR, SHA-256 in `THIRD_PARTY_NOTICES.md`). The app's own SSH SOCKS bridge supports CONNECT only, so HEV's UDP capability is not treated as end-to-end UDP support.
- mwiede [`jsch`](https://github.com/mwiede/jsch): upstream identifies the actively maintained fork and Maven coordinates; its [BSD-style license](https://raw.githubusercontent.com/mwiede/jsch/master/LICENSE.txt) is included. The chosen JSch API provides strict/ask host-key checking and SSH direct-tcpip channels; compare the displayed host fingerprint out of band.

These sources substantiate the chosen interfaces and licensing, not end-to-end VPN correctness. No native APK build or real-device test was possible in the inspected sandbox.

The actual bundled AAR manifest (`AndroidManifest.xml`, package `hev.socks5.tunnel`) declares `android:minSdkVersion="29"`; Android Gradle Plugin manifest-merging output confirmed that API 26 was incompatible. The project's `minSdk` is therefore set to 29 rather than bypassing the dependency check with `tools:overrideLibrary`. Upstream project and release sources: https://github.com/heiher/hev-socks5-tunnel and https://github.com/heiher/hev-socks5-tunnel/releases/tag/2.21.0.
