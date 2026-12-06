# Zhop release audit — 2026-12-06

**Scope:** local Mobileraker-parity build, rebranded to Zhop; 2026-12-06.
**Verdict:** **CONDITIONAL PASS for internal/debug use. NOT release-ready.**
The app builds cleanly, passes its unit suite, and has no cloud/telemetry dependency. Release signing, tablet validation, and the documented parity partials still block a public release.

## Evidence

| Check | Result |
|---|---|
| Clean build | `./gradlew clean :app:lintDebug :app:testDebugUnitTest :app:assembleDebug` — **PASS** (41 s) |
| Unit tests | **170 passed, 0 failed** |
| Android lint | **0 errors, 1 warning** |
| APK | debug, **27 MB**, `versionCode 5`, `versionName 0.3.2-debug`, minSdk 26, targetSdk 37 |
| Install on an Android test device | **PASS** — `adb install -r`, app opens to the migrated fleet |
| Package backup flag | `ALLOW_BACKUP` **absent**; `allowBackup=false`, `fullBackupContent=false`, and explicit `data_extraction_rules` exclude all domains |
| Telemetry / crash SDKs | None found (Firebase, Crashlytics, Sentry, Amplitude, Mixpanel, Datadog, App Center all absent) |
| Hard-coded secrets | None found by gitleaks across the worktree and the clean public history |
| TODO / FIXME / HACK markers | None in `app/src/main/java` |
| Licence | GPL-3.0-or-later with `LICENSE` present |

## Permissions present

`INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE`, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `ACCESS_LOCAL_NETWORK`.

No location, contacts, camera, microphone, broad-storage, or background-location permission is requested. Camera streams are consumed over HTTP, not captured by the app. File access uses the system picker and a non-exported `FileProvider`.

## Security posture

- API keys live in `EncryptedSharedPreferences` backed by the Android Keystore.
- OkHttp hosts are checked against private-network rules; public hosts are rejected.
- Plain HTTP is intentionally allowed because local Moonraker/Bambuddy endpoints commonly serve HTTP. This is a documented LAN-only trade-off, not an accidental cleartext fallback.
- Android auto-backup and device-transfer are both excluded, so printer URLs/keys do not leave the device through Google backup. Backup is explicit JSON export instead; API keys are excluded unless the user ticks the warning-gated option.
- Exported surface: launcher activity, three app-widget receivers, the widget config activity, and the Quick Settings tile service guarded by `BIND_QUICK_SETTINGS_TILE`; the monitor service and FileProvider are non-exported.

## Lint warnings (non-blocking)

- `ObsoleteSdkInt` — `mipmap-anydpi-v26` keeps the qualifier because AAPT rejects adaptive icons placed in `mipmap-anydpi` without it. The folder is intentional; the warning is suppressed by leaving the resource qualifier in place rather than moving it.

## Parity result

From `docs/parity-matrix.md`: 16 rows Have, 13 Partial, 1 Missing (optional WebRTC), 2 deliberately Excluded. No in-scope core workflow is Missing.

Remaining partials:

- Macro groups, recent and per-printer visibility.
- Custom temperature presets beyond the built-in PLA/PETG/ABS set.
- LED effects beyond outputs/on-off; flow limits, Z-offset and tool selection.
- Per-printer notification settings.
- Camera temperature overlay; multiple cameras on Bambu is limited by Bambuddy to one.
- Update manager is read-only; maintenance model is Bambu-only.
- Exclude-object and bed-mesh editing remain read-only/limited.

## UI audit pass — 2026-12-06

The release-candidate UI pass fixed the duplicate G-code console, dead refresh action, full-height console layout, no-camera placeholders, hidden file/history/timelapse rows, transfer failures that failed silently, motion controls active during prints, and tab clipping at larger font scales. The remaining unused space is intentional Settings/Add-printer breathing room; the camera placeholder only appears when no camera URL exists.

## Release blockers

1. **Stable signing is not configured.** The tag workflow can produce a release-signed APK only when the four signing secrets are present; otherwise it publishes a debug-signed preview. Debug keys differ between CI runs, so they cannot support in-place updates. Do not call the debug preview a stable channel.
2. **This is a debug preview.** `v0.3.0` and `v0.3.1` are published debug-signed previews; `v0.3.2` is scheduled as the same preview channel unless the signing secrets are configured. No persistent release-signed artifact or stable-channel release notes exist yet.
3. **Tablet/large-screen audit not run.** Verified on a phone only. No tablet or foldable pass.
4. **Fleet-print execution not exercised end-to-end.** The confirmation sheet was verified on Voron and Multi-Mini, but no real multi-printer print was started (would start hardware prints).
5. **SV08 live pass not repeated in this audit.** Two Klipper printers and two Bambu printers were exercised during the parity work.
6. **Instrumentation/UI tests absent.** Coverage is JVM unit tests plus on-device manual checks.

## Rollback

Revert to the previous debug APK or `git revert` the audit commits. Profiles, groups and settings can be restored from the explicit JSON backup; no cloud state exists to roll back.

## Recommendation

Keep this as an internal debug build. To pass the release gate: add a signed release config, run the tablet audit and one supervised fleet-print test, then repeat this audit and obtain Ben's explicit publish approval. Do not push the repository publicly before that.
