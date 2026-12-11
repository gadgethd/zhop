# Zhop

A modern, LAN-only Android dashboard for a mixed 3D-printer fleet. One screen for Klipper machines through Moonraker and Bambu Lab printers either directly over LAN-only MQTT or through [Bambuddy](https://github.com/maziggy/bambuddy).

**Status:** v0.5.0 development build. Built with Kotlin and Jetpack Compose (Material 3 Expressive), no cloud, no telemetry, no accounts.

## Screenshots

<p align="center">
  <img src="docs/screenshots/fleet.png" width="250" alt="Fleet dashboard with a printing printer">
  <img src="docs/screenshots/overview.png" width="250" alt="Printer overview with camera and temperatures">
  <img src="docs/screenshots/controls.png" width="250" alt="Controls tab with bed mesh and temperature presets">
</p>
<p align="center">
  <img src="docs/screenshots/files.png" width="250" alt="Print files and folders">
  <img src="docs/screenshots/jobs.png" width="250" alt="Queue, timelapse and print history">
  <img src="docs/screenshots/materials.png" width="250" alt="AMS trays and Spoolman inventory">
</p>

More captures in [`docs/screenshots/`](docs/screenshots/README.md). The screenshots use a debug-only demo profile with synthetic data — no real printer address, serial, access code, account or personal data is shown.

## What it does

- **Fleet view** — every printer at a glance: live state, progress, ETA, temperatures, camera, HMS alerts; add printers from the top bar and choose compact cards for machines without a camera.
- **Mixed drivers** — Moonraker over WebSocket for Klipper; direct Bambu Lab LAN MQTT or Bambuddy REST for Bambu Lab.
- **Pre-print readiness** — local G-code/3MF metadata check with material/nozzle/bed and filament comparisons; warnings require acknowledgement and hard blocks cannot start.
- **Printer detail** — live MJPEG camera with snapshot fallback, job status, temperature and fan controls, macros, temperature presets, pause/resume/cancel, movement, motors off, files, AMS trays, G-code console.
- **File management** — folder browsing and creation, rename, single/batch move, batch delete, PNG thumbnails and previews, plus upload, download, delete and a printed-file indicator. Bambuddy multi-plate previews are supported.
- **Timelapse** — lists Moonraker timelapse files and Bambuddy archive videos, then opens them in the device player.
- **Bed mesh** — smoothed read-only heatmap on the Controls tab for Moonraker printers, with a zero marker, min/max values and probe-grid details.
- **Spoolman** — connection status and spool list, hidden when Spoolman is disabled.
- **Klipper config** — read-only view of the printer configuration from the System sheet.
- **Jobs** — print history with print-again, plus the printer's queue with start, pause, reorder and removal.
- **Offline HMS explanations** — known Bambu error codes get a plain-English cause and suggested action; unknown codes retain their raw code.
- **Scheduling and maintenance** — one-shot approximate scheduled starts for Moonraker/Bambuddy, plus a local Moonraker maintenance ledger.
- **Temperature overlay** — an optional nozzle/bed overlay on the live camera.
- **Automatic local backups** — scheduled JSON exports to a user-selected SAF folder, secret-safe by default, with retention.
- **Per-printer notifications** — event and low-spool overrides per printer, with a configurable low-spool threshold.
- **Custom presets and macro shortcuts** — persisted temperature presets and recent/favourite macros while keeping printer grouping.
- **Background monitoring** — optional local notifications with per-event switches for start, finish, pause/resume, errors, M117 status messages and progress; choose a 10%, 25% or 50% progress interval, and attach the latest camera snapshot when one is available. No cloud relay.
- **Printing at a glance** — three home-screen widgets: **Zhop fleet** (responsive 2×1–4×4), **Zhop printer** (configure one machine per widget) and **Zhop active print** (follows whichever printer is printing). Each includes live progress, temperatures and the right level of detail for its size.
- **Working tile + Quick Settings** — an ongoing “Zhop is printing” notification with progress, ETA and Pause/Resume, plus a Zhop Quick Settings tile for flicking back to the fleet.
- **Edit a printer** — change a printer’s name, server URL, API key or card size (compact or with camera) from Settings without re-adding it.
- **Backup / restore** — export printers, groups and appearance settings to JSON, with an optional API-key include; import restores it.
- **Fleet print** — send a file to several same-driver printers at once, with an explicit confirmation; Moonraker targets receive a copy first.
- **Printer groups** — create groups in Settings, tick their printers, then filter the fleet with the group chips.
- **Reorder printers** — move printers up/down in Settings; the fleet grid follows the saved order.
- **Keep screen awake** — optional setting that holds the printer screen on while a print is running.
- **Power devices** — Moonraker device-power switches and Bambuddy smart plugs, with confirmation and print-lock protection.
- **Exclude object** — Moonraker object list with a per-object exclude action during a print.
- **System panel** — Moonraker component update status and Bambu firmware/maintenance status, with mark-done for Bambu maintenance.
- **Material/AMS view** — Bambu AMS trays with load controls; Klipper sensors and fans.
- **Offline is normal** — a powered-off printer greys out without affecting the rest of the fleet.
- **Material You** — dynamic colour, dark/light/system, AMOLED black, per-printer accent colours.
- **LAN only by construction** — the app refuses non-private hosts. No analytics, crash reporting, or cloud calls.

## Supported hardware

| Driver | What it talks to | Tested with |
|---|---|---|
| Moonraker | Klipper + Moonraker HTTP/WebSocket API | Voron 0.1, Sovol SV08 |
| Bambu Lab (LAN) | Printer LAN-only MQTT on port 8883 | 2× Bambu Lab A1 mini |
| Bambuddy | Bambuddy self-hosted API | 2× Bambu Lab A1 mini |

The Moonraker driver works with any Klipper printer that exposes Moonraker. The Bambu Lab (LAN) driver pairs directly with a printer in its normal LAN-only mode using the printer IP, serial number and access code. The Bambuddy driver works with any Bambu printer managed by a reachable Bambuddy instance for archive history, queueing and Bambuddy-specific features.

## Setup

### Klipper / Moonraker

1. Make sure Moonraker is reachable on your LAN, e.g. `http://printer.local:7125`.
2. In Zhop, tap **Add printer** → **Klipper / Moonraker**.
3. Enter the Moonraker address and tap **Test connection**.
4. Save.

Moonraker's trusted-LAN mode (no API key) is supported. If you have enabled authentication, paste the API key.

For HTTPS, use a certificate whose hostname matches the printer URL. Zhop trusts the Android system store and user-installed CAs; install a private CA in Android Settings only if you control it. Direct Bambu LAN uses its own access-code TLS path and remains limited to trusted private networks.

### Bambu Lab (LAN-only)

1. On the printer, enable **LAN Only Mode** and note the IP address, serial number and LAN access code shown in its network settings. Some firmware versions also require **Developer Mode** before third-party apps can send controls; live status works regardless.
2. In Zhop, tap **Add printer** → **Bambu Lab (LAN)**.
3. Enter the printer IP, serial number and access code, then tap **Test connection**.
4. Save.

This path talks to the printer directly and is entirely local: MQTT/TLS on 8883, implicit FTPS on 990 and the A1/P1 chamber camera on 6000. It covers live status, notifications, temperatures, AMS, light, speed, pause/resume/stop, temperature/fan/home commands, SD-card browsing, upload/download, delete, folders, rename/move, print start from `.3mf` or `.gcode`, plate PNG previews and the chamber camera. X1-series RTSPS cameras, print history, timelapse and the Bambuddy queue are not available over the direct protocol.

### Bambu Lab / Bambuddy

1. Run Bambuddy and make sure its UI is reachable, e.g. `http://bambuddy.local:8000`.
2. In Zhop, tap **Add printer** → **Bambu via Bambuddy**.
3. Enter the Bambuddy address and tap **Test connection**.
4. Select the printers to import and save.

Bambuddy remains the path for archive history, the queue, multi-printer import and Bambuddy-specific features. It can manage the same printers in LAN-only mode.

### Widgets and live status

Add any of **Zhop fleet**, **Zhop printer** or **Zhop active print** from the Android widget picker. The printer widget opens a configuration screen so each widget can watch a different machine; resize any of them to choose a compact strip, square card or large detail view. Widgets follow the app’s **Light**, **Dark** or **System** theme (including AMOLED), and adapt their type scale to large display/font settings. Tap to open Zhop. Enable **Settings → Background monitoring** to keep widgets and the ongoing print notification fresh while the app is in the background. The same monitor adds a **Zhop** tile to Quick Settings.

## Build

Requirements: JDK 17, Android SDK 37, Android Studio or the command line.

```bash
export ANDROID_HOME=$HOME/android-sdk
export JAVA_HOME=$HOME/java
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Unit tests:

```bash
./gradlew :app:testDebugUnitTest
```

## Releases

Pushing a tag matching `v*` runs [`.github/workflows/release.yml`](.github/workflows/release.yml). A preflight job runs lint and the JVM suite and checks that the tag matches `versionName`; only then does it build an APK, write its SHA-256 checksum, and attach both to the GitHub Release.

Without a persistent release key, the workflow publishes an installable **debug-signed preview** APK. That is useful for testing, but a debug key is not a stable update identity: a later CI run can produce a different signer, and Android/Obtainium will refuse an in-place update. Use a release-signed APK for any supported channel. Add these repository secrets before tagging:

| Secret | Value |
|---|---|
| `RELEASE_KEYSTORE_BASE64` | Base64-encoded release keystore |
| `RELEASE_STORE_PASSWORD` | Keystore password |
| `RELEASE_KEY_ALIAS` | Key alias |
| `RELEASE_KEY_PASSWORD` | Key password |

When all four are present, the workflow builds `:app:assembleRelease` instead. Keep an offline backup of the keystore and passwords; losing the key prevents future in-place updates. The workflow refuses to publish a signed release whose certificate does not match the pinned fingerprint, so a regenerated key can never ship a build that would strand existing installs. Testers moving from a debug preview to a release-signed build must export a backup, uninstall the preview once, install the signed build, re-import the backup and re-add widgets. From v0.4.0 onward every release is signed with the same key, so updates install in place and keep printers, keys, groups and settings.

## Architecture

```
app/
  core/model        Pure Kotlin models shared by drivers and UI
  core/data         Profiles, encrypted secrets, settings, fleet sessions
  driver/api        PrinterDriver SPI and typed commands
  driver/moonraker  Moonraker HTTP + WebSocket client and mapper
  driver/bambuddy  Bambuddy REST client and mapper
  driver/bambu     Direct Bambu LAN MQTT, FTPS and camera bridge
  ui/               Compose screens, design system, view models
```

Each printer runs in its own supervised session. Moonraker sessions hold a WebSocket subscription; Bambuddy sessions poll status on a short interval; direct Bambu sessions hold one MQTT/TLS connection and bridge the chamber camera locally. The UI only renders capabilities the driver declares, so unsupported actions are absent rather than broken.

See [`docs/architecture.md`](docs/architecture.md) for details. Domain vocabulary is pinned in [`GLOSSARY.md`](GLOSSARY.md); architectural decisions are recorded under [`docs/adr/`](docs/adr/).

## Privacy and security

- `INTERNET` is used only for private-network addresses. An OkHttp guard rejects public hosts (see `core/net/PrivateNetworkInterceptor.kt` and `core/net/LanHttp.kt`).
- API keys are stored in `EncryptedSharedPreferences` backed by the Android Keystore.
- No third-party SDKs, analytics, ads, or crash reporters.
- Plain HTTP is supported for trusted LAN devices. HTTPS uses the Android system store and user-installed CAs, with hostname verification intact.

## Roadmap

- v0.1 — fleet dashboard, two drivers, live cameras, PNG file previews, core controls, files, AMS view, themes.
- v0.3 — renamed to Zhop (previous working name LayerFleet); ships the local Mobileraker-parity build: macros/presets/pins, full file manager, jobs/history/queue, local notifications, full-screen cameras, bed mesh, G-code viewer, timelapse, printer groups, fleet print, backup/restore.
- v0.4 — print readiness, offline HMS explanations, scheduling, maintenance ledger, local timelapse and temperature overlay, per-printer notifications, automatic backups, HTTPS/user CAs, custom presets, R8 release builds, string extraction and instrumentation tests. Tablet pass complete; signed releases published.
- v0.5 — adaptive tablet and foldable layouts (list-detail fleet, two-pane settings, book and tabletop postures), accessibility pass, widget composition tests, lint clean.
- Later — localization, iOS, Wear OS.

## Licence

GPL-3.0-or-later. See [`LICENSE`](LICENSE) and [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).

See [`docs/ui-audit.md`](docs/ui-audit.md) for the UI pass and frame measurements, and [`docs/release-audit.md`](docs/release-audit.md) for the current release-gate result: signed builds pass, with fleet-print execution and a physical-device spot check still open.

Zhop is an independent project. Klipper, Moonraker, Bambu Lab, and Bambuddy are separate projects with their own licences and trademarks.
