# Third-party components

This project includes or depends on the following software. Keep the included license texts with redistributed builds.

| Component | Version / source | License | Use |
|---|---|---|---|
| HEV SOCKS5 Tunnel | 2.21.0; pinned AAR at `app/libs/hev-socks5-tunnel.aar` | MIT | Native TUN-to-SOCKS engine; Android AAR includes `arm64-v8a`, `armeabi-v7a`, `x86`, and `x86_64` binaries. |
| mwiede JSch | 2.28.0; Maven Central | BSD-style (3-clause terms in `licenses/JSCH-BSD-LICENSE.txt`) | SSH2 client, host-key handling, SSH direct-tcpip channels. |
| Bouncy Castle provider | 1.80; Maven Central | MIT-style license | SSH algorithm support for private-key authentication. |
| Gson | 2.12.1; Maven Central | Apache License 2.0 | Portable profile JSON. |
| AndroidX / Jetpack Compose | pinned in `app/build.gradle.kts` | Apache License 2.0 | Android UI, lifecycle, and compatibility helpers. |

The HEV AAR SHA-256 is `1bbdf035cf1185bcff63a3c8396b4949cff8cf385023d3f4d16dff786902ad34`. Its upstream tagged release is [2.21.0](https://github.com/heiher/hev-socks5-tunnel/releases/tag/2.21.0). The JSch license follows the BSD-style terms in its upstream [LICENSE.txt](https://github.com/mwiede/jsch/blob/master/LICENSE.txt).

This project does not copy HTTP Injector code, assets, or branding.
