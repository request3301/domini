<p align="center"><img src="assets/domini.svg" alt="" width="128" height="128"></p>
<h1 align="center">Domini for Android</h1>

Route selected domains through NordVPN. Everything else connects directly. Toggle routing from the app or the Android Quick Settings panel.

[Download the signed APK](https://github.com/request3301/domini/releases/latest/download/domini-arm64.apk) · [Releases](https://github.com/request3301/domini/releases)

Requires Android 10 or later, a 64-bit ARM device, and a NordVPN subscription. This is an independent, experimental client.

## Get started

**Upgrading from v0.1.0?** The built-in OpenAI list replaces custom rules. Previously added domains outside this list will connect directly.

1. Choose **NordVPN** and tap **Open Nord Account**.
2. Select NordVPN → Advanced settings → Get access token. Verify your email, generate a temporary token and copy it.
3. Return to Domini, tap **Paste**, then **Connect**. Approve Android’s VPN request. This replaces any other VPN in the same Android profile.
4. Use the power button to disconnect and reconnect. To pick a country, disconnect and tap **Location**.
5. Scroll down and tap **Quick Settings tile** to add the switch. Once linked and approved, tap the tile to connect, cancel a connection in progress, or disconnect without opening Domini.

Tapping **Provider** lets you unlink NordVPN and remove the saved key from this device. Manage tokens separately in Nord Account.

## Transfer a connection

On the linked device, tap **Show QR code** and confirm your screen lock if prompted. On the new device, choose **Scan QR code** during setup, allow camera access, and tap **Import and connect**. Scanning happens on-device.

The code contains the NordLynx private key. Anyone who copies it can use that credential. The view closes after one minute, but the key does not expire with the view. Keep the code private.

## What goes through the tunnel

The [built-in list](router/domain-suffixes.txt) covers ChatGPT and other OpenAI services. Each entry matches the domain itself and all its subdomains.

Domini assigns local placeholder addresses to listed names. It routes TCP and UDP connections to those addresses over WireGuard. Other destination addresses bypass the router. System DNS requests are handled by Domini and upstream lookups go to NordVPN through the tunnel, including lookups for unlisted sites.

**This is selective routing with no kill switch.** Apps using private resolvers, cached IPs or existing connections can bypass domain rules. For predictable results, disable custom encrypted DNS in Android and the browser, then reopen the app you want to route. IPv6-only destinations are unsupported through the tunnel. If the VPN stops, ordinary network routing resumes.

## Credentials and updates

The app sends the access token directly to NordVPN and retains only the NordLynx private key, encrypted with an Android Keystore key. It uses an unofficial credentials endpoint that may change. The token can remain on the system clipboard until cleared. There is no Domini server or analytics service.

Android schedules a daily check for GitHub releases. Scroll down to turn off **Automatic updates** or tap **Check for updates** at any time. Domini checks the package name, signing certificate and version before installing an update. Installation waits until routing is off. When required, tap **Install update** and grant Android permission to install apps from Domini. Some devices also require confirmation for each update.

Release signing certificate SHA-256

```
24c513e78a4de646c72ce21a72d0236b8c99fd44651288506822d2105aea0732
```

## Build

Use JDK 17, Android SDK 35 with Build Tools 35.0.0, and Go 1.26.10. Set `ANDROID_HOME` to the SDK directory.

```sh
(cd router && go test ./... && go vet ./...)
./gradlew assembleDebug lintRelease
```

Debug builds have a separate package name and do not schedule release updates. For a signed build, run `./gradlew assembleRelease` followed by `./sign-release.sh`. The script reads `release.p12` and `password` from `DOMINI_KEYS` (default `~/.config/domini`). Forks should change the release repository in `Updates.java` and use their own signing key.

[Third-party notices](app/src/main/assets/NOTICE.txt)
