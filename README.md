# WebrPi

**WebrPi 是一个适用于 rpi-web 的 Android WebView 壳 App。**

It is a thin Kotlin `Activity` + system WebView client for a remote **rpi-web** HTTPS node. The APK does **not** bundle the rpi-web frontend, backend, credentials, or a model runtime; the selected node serves the workspace UI.

- Android 8.0+ (API 26), target/compile API 35, Java 17.
- Application ID: `app.webrpi.shell`.
- Version source: [`version.properties`](version.properties).
- No personal site, IP, gateway certificate, signing key, or password is included in this repository.

## What it does

- Loads a selected remote HTTPS rpi-web node in the system WebView.
- Lets the user add, rename, select and remove HTTPS sites from the app.
- Supports build-time first-run site suggestions through environment variables; no site is hardcoded.
- Trusts system and user-installed CAs for private HTTPS nodes without disabling WebView chain verification. No certificate is bundled; install a private gateway's CA in the device trust store once.
- Keeps cleartext traffic disabled and rejects mixed content.
- Handles Android Back, refresh, retry, IME/system-bar insets and the system document picker.
- Supports voice input (WebRTC / `MediaRecorder`) from the microphone button on a trusted site's page: declares `RECORD_AUDIO` (runtime) and `MODIFY_AUDIO_SETTINGS` (install-time, required by WebView/WebRTC audio routing and `MODE_IN_COMMUNICATION`) and handles `WebChromeClient.onPermissionRequest` by granting only audio capture from the exact same origin of a trusted HTTPS site (including `/local`), requesting Android's runtime `RECORD_AUDIO` permission when needed. Camera, cross-origin, popup and untrusted-site requests are denied.
- Reports finished, interrupted, or waiting sessions via Android notifications, including while the app is in the background or the screen is off:
  - a foreground service (tries `mediaPlayback` with an inaudible AudioTrack, then `connectedDevice`, `specialUse`, and `remoteMessaging`, keeping the first type the system accepts) keeps the node-wide live stream open and re-reads the session list on every event, on every keep-alive, and when the stream goes silent past its read timeout, so short runs and quiet connections are not missed;
  - the service survives the task being swiped away (`stopWithTask="false"`), holds a partial wake lock and a Wi-Fi lock while watching, and is backed by a 2-minute allow-while-idle watchdog alarm that re-arms itself and falls back to a one-shot check if Android refuses a background service start;
  - the settlement baseline and last-check time are persisted, so a restarted or watchdog-checked watcher catches up on runs that ended while it was gone instead of treating them as new baseline; a brand-new session that appears already settled after the baseline is also reported, returning to the app nudges or performs a catch-up read, and the watch restores itself after a reboot or an app update;
  - notifications are grouped in explicit lanes (`NotificationLane`) with two tiers: the standing “WebrPi 监控中” watch notice is the colorized foreground-service notice, so it sits in SystemUI’s foreground-service section, stays ongoing, and “Clear all” keeps it while the user can still dismiss it manually. Finished/interrupted/waiting session alerts, the test notice and settled download notices are ordinary event notices: `IMPORTANCE_DEFAULT` (no heads-up banner), non-ongoing, `setAutoCancel(true)`, and they expire after one hour if the user does not clear them.
  - Settings → Background has one static “Background management” row; opening it shows battery-optimization, notification, and app-launch shortcuts to the system pages plus Droitong/HarmonyOS guidance (HarmonyOS 4.x launch management vs HarmonyOS 5+ automatic management and Droitong notification/lock/recents steps) and a test notification.
  - Background survival on HarmonyOS through Droitong is not guaranteed: field logs show the container can still freeze the app while it is in the background. The standing notification is just a quiet “WebrPi 监控中” marker; no check-freshness text or refresh button is shown in the notification or settings.
- Follows Android day/night mode for native chrome.
- Sends off-origin HTTP/HTTPS links to the system browser after explicit confirmation; it does not open them inside the WebView.
- Downloads attachments from the connected site inside the app: the shell fetches the file with the WebView's session cookie, shows progress in the download list and in a notification, and opens or shares the saved file. The in-app download list shows up to three rows at a time and scrolls to the rest. The toolbar's download button carries the state itself — a ring that fills while a file arrives, a tick when it is saved, a cross when it failed — so a finished download is visible without opening the list. Off-origin downloads keep the browser confirmation. "Open" shows the shell's own picker rather than the system chooser: the system chooser lists only the apps that registered the file's MIME type, which for a markdown or Python file means mail clients and generic text viewers and never the file manager. The picker puts **文件管理** first — it copies the file to the public Downloads collection (replacing an earlier copy of the same name) and shows it in the device's file manager — followed by the apps the system would have offered. File managers are found by intent (`APP_FILES`, the DocumentsUI root), never by package name, so the manifest carries no `<queries>` block: some vendor installers refuse to parse that element and report "problem parsing the package".

## What it is not

- Not a native rpi-web chat UI.
- Not a bundled rpi-web frontend, backend, provider, or model runtime.
- Not an rpi extension and not a replacement for `rpi-web` itself.
- Not a TLS bypass. Certificate chains are still verified; user-installed CAs only expand the trust anchors.

## Security model

- Connections to rpi-web nodes require HTTPS.
- Main-frame TLS errors fail closed.
- Cleartext traffic is refused in `network_security_config.xml`.
- No broad storage permission, third-party cookies or file URL access. Downloads stay in app-private storage and reach other apps only through a non-exported content provider that grants read access per URI. The one exception is the picker's **文件管理** row, which writes a copy to the public Downloads collection (through `MediaStore`, no storage permission) because that is the only place a file manager can show.
- Site bookmarks and the session-watch baseline (session ids, status flags and timestamps only — no titles, messages or tokens) are stored only in app-private `SharedPreferences`, excluded from backup and device transfer.
- The WebView has a single narrow, one-way bridge: the page may ask the shell to toggle full screen. No data flows into the page.
- Every HTTPS node is verified against system and user-installed CAs; no certificate is bundled, no domain is pinned or restricted. Cleartext is refused.

## Build-time site suggestions

Actual node addresses are not committed. Optional first-run suggestions come only from the environment:

| Variable | Purpose |
| --- | --- |
| `RPI_WEB_ANDROID_DEFAULT_ORIGIN` | Optional HTTPS root origin suggested on first run |
| `RPI_WEB_ANDROID_DEVELOPMENT_ORIGIN` | Optional second HTTPS root origin |

Both are optional and are only suggestions. Users can rename or remove every site. A build with no configured origins starts with an empty site list and an add-site prompt.

Copy `.env.example` to `.env.local` for local Python helper builds; `.env.local` is ignored. Direct `gradlew` invocations use exported environment variables only.

## Build

Prerequisites: Java 17, Python 3.10+, Android SDK platform 35 and build-tools 35.0.0, Gradle wrapper (8.14.3).

```bash
python tools/build.py --variant debug
python tools/build.py --variant unsigned-release
# With release signing environment injected:
python tools/build.py --variant release
```

Windows:

```powershell
./build.ps1 -Variant release
```

Build outputs are under `dist/` and include the APK, SHA-256 checksum, and a JSON manifest. No signing material is included in the repository or outputs.

## Signing

Release builds require environment-only signing configuration:

| Variable | Purpose |
| --- | --- |
| `RPI_WEB_ANDROID_KEYSTORE_PATH` | Absolute path to the private PKCS#12 keystore |
| `RPI_WEB_ANDROID_STORE_PASSWORD` | Keystore password |
| `RPI_WEB_ANDROID_KEY_ALIAS` | Signing alias |
| `RPI_WEB_ANDROID_KEY_PASSWORD` | Key password |
| `RPI_WEB_ANDROID_CERT_SHA256` | Expected public certificate SHA-256 |

Never commit keystores, passwords, `.env.local`, or signing secrets.

## Tests

Offline Python contract tests:

```bash
python -m unittest discover -s tools -p 'test_*.py' -v
```

Android unit tests and lint run through `tools/build.py` or the GitHub Actions workflow. Optional emulator smoke scripts under `tools/` require a disposable Android emulator and a configured CDP port.

## Release

Releases are built from `main` through `.github/workflows/build-android.yml`.

- PRs and pushes run unsigned checks.
- Signed artifacts require manual workflow dispatch from `main` with the protected `webrpi-release` environment.
- Publish uses a tag matching `webrpi-vX.Y.Z` and the same version in `version.properties`.
- The workflow verifies tag ancestry and version before secrets are available.

## Compatibility note

The public application ID is `app.webrpi.shell`. Earlier local preview builds used a different application ID and are not upgraded in place; uninstall any old preview APK before installing the official build.

## License

Add the project license before the first public commit.
