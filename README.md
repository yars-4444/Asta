# Asta

## IGARASHI Android VPN app

The native Android Studio project is in [`android-native/`](android-native/README.md). It is a separate Kotlin/Jetpack Compose app; the existing Asta files at the repository root are retained.

### Download a test APK on your phone

1. Open the [Actions tab](https://github.com/yars-4444/Asta/actions) and select **IGARASHI Android APK**.
2. Open the latest successful run and download the `igarashi-debug-apk` artifact ZIP.
3. Extract the ZIP, then open/install `app-debug.apk`. If Android asks, allow your browser or file manager to install apps from that source.
4. On first VPN connection, accept Android's VPN permission request and verify the SSH host-key fingerprint out of band before trusting it.

The workflow runs Android unit tests and builds a debug APK whenever Android project changes are pushed to `main`; it can also be started manually from **Actions > IGARASHI Android APK > Run workflow**. Debug APKs are for testing, not Play Store distribution. The app supports authorized SSH IPv4 TCP tunneling; read the native project README for setup and limitations, including unsupported UDP/IPv6 routing and the absence of a kill switch.

## Python App Builder

A separate Termux/Kivy utility for wrapping a chosen Python script into a Buildozer Android project is available in [`python-app-builder/`](python-app-builder/README.md). It has its own APK workflow: **Actions → Python App Builder APK**. This does not replace or modify the IGARASHI Android VPN app or its workflow.
