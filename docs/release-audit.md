# Zhop release audit — v0.4.1 (2026-12-09)

**Scope:** v0.4.1 release candidate; 2026-12-09.
**Verdict:** **CONDITIONAL PASS — v0.4.1 is published as a signed release.**
The app builds cleanly, passes its JVM and instrumentation suites, has no cloud/telemetry dependency and ships a minified, release-signed APK. Two verification gaps remain: fleet-print execution and a physical-device spot check.

## v0.4.1 evidence

| Check | Result |
|---|---|
| Clean build | `./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease` — **PASS** |
| JVM unit tests | **310 passed, 0 failed** |
| Instrumentation tests | **6 passed, 0 failed** on phone (1080×2400) and tablet (2560×1600) emulator configurations |
| Android lint | **0 errors**, 24 warnings (22 `PluralsCandidate`, 1 typography ellipsis, 1 pre-existing `ObsoleteSdkInt`) |
| Release APK | **4.4 MB**, signed with the project release key, R8 + resource shrinking; `versionCode 7`, `versionName 0.4.1`, minSdk 26, targetSdk 37 |
| Debug APK | **28 MB** |
| v0.4.1 features | Motors off for Moonraker/direct Bambu LAN; camera persists across all printer tabs — both covered by instrumentation |
| Install and smoke test | **PASS** — release APK installed on API 34; fleet empty state, Settings and Add printer exercised with no R8 class/method errors |
| Tablet/large-screen pass | **PASS** — fleet, printer detail and Settings render without clipping or overlap at 2560×1600 / 320 dpi |
| Package backup flag | `allowBackup=false`, `fullBackupContent=false`, explicit `data_extraction_rules` exclude all domains |
| Telemetry / crash SDKs | None found (Firebase, Crashlytics, Sentry, Amplitude, Mixpanel, Datadog, App Center all absent) |
| Hard-coded secrets | None found by gitleaks across the worktree and public history |
| TODO / FIXME / HACK markers | None in `app/src/main/java` |
| Licence | GPL-3.0-or-later with `LICENSE` present |

## Permissions present

`INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE`, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `ACCESS_LOCAL_NETWORK`.

No location, contacts, camera, microphone, broad-storage or background-location permission is requested. Camera streams are consumed over HTTP, not captured by the app. File access uses the system picker and a non-exported `FileProvider`.

## Security posture

- API keys live in `EncryptedSharedPreferences` backed by the Android Keystore.
- OkHttp hosts are checked twice against private-network rules: a custom `Dns` and a network interceptor reject public addresses and redirects.
- Plain HTTP is intentionally allowed because local Moonraker/Bambuddy endpoints commonly serve HTTP. This is a documented LAN-only trade-off, not an accidental cleartext fallback.
- HTTPS uses the Android system store and user-installed CAs with hostname verification intact.
- Android auto-backup and device-transfer are excluded, so printer URLs/keys do not leave the device through Google backup. Backup is explicit JSON export instead; API keys are excluded unless the user ticks the warning-gated option.
- Exported surface: launcher activity, three app-widget receivers, the widget config activity, and the Quick Settings tile service guarded by `BIND_QUICK_SETTINGS_TILE`; the monitor service and FileProvider are non-exported.

## Lint warnings (non-blocking)

- 22 `PluralsCandidate` — count phrases such as “%d printers” are still strings; converting them to `<plurals>` is the next localization polish item.
- 1 `TypographyEllipsis` and 1 `ObsoleteSdkInt` — the latter is the intentional `mipmap-anydpi-v26` qualifier, required for adaptive icons.

## Parity result

From `docs/parity-matrix.md`: no in-scope core workflow is Missing. Remaining partials are incremental: macro groups, LED effects, flow limits/Z-offset/tool selection, M117-specific tones, Spoolman actions, update installation, exclude-object polish and bed-mesh editing.

## UI audit pass — 2026-12-06 (carried forward)

The release-candidate UI pass fixed the duplicate G-code console, dead refresh action, full-height console layout, no-camera placeholders, hidden file/history/timelapse rows, transfer failures that failed silently, motion controls active during prints, and tab clipping at larger font scales.

## Release blockers

1. **Keystore custody.** v0.4.1 is signed with the project release key (`CN=Zhop, O=Ben, C=GB`). The keystore and passwords in `~/.secrets/zhop` need an offline backup; losing them prevents future in-place updates.
2. **Fleet-print execution has not been exercised end-to-end.** The confirmation sheet is covered, but no real multi-printer print has been started from the app.
3. **Physical-device matrix is still emulator-only.** The v0.4.1 pass used API 34 phone/tablet emulator configurations; an API 37 device and a real tablet/foldable remain unverified.

## Rollback

Revert to the previous APK or `git revert` the release commits. Profiles, groups and settings can be restored from the explicit JSON backup; no cloud state exists to roll back.

## Recommendation

v0.4.1 is published and release-signed. Before calling the release fully verified, run one supervised fleet-print test and a spot check on a physical API 37 device, then update this audit.
