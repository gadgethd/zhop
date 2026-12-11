# Zhop release audit — v0.5.0 (2026-12-11)

**Scope:** v0.5.0 release candidate; 2026-12-11.
**Verdict:** **PASS — v0.5.0 builds, runs on a real phone and started a real print from the app.**
The app builds cleanly, passes its JVM and instrumentation suites across phone, tablet and foldable configurations, has no cloud/telemetry dependency and ships a minified, release-signed APK. One release-candidate item stays open: an offline backup of the release keystore. Fleet print is implemented but has no same-driver pair in this fleet to exercise it.

## v0.5.0 evidence

| Check | Result |
|---|---|
| Clean build | `./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease` — **PASS** |
| JVM unit tests | **316 passed, 0 failed** |
| Instrumentation tests | **22 passed, 0 failed** on tablet (2560×1600) and unfolded foldable (674 dp); phone (1080×2400) runs 19 with 3 wide-only layout tests skipped |
| Android lint | **0 errors / 0 warnings** (`app/lint.xml` documents the adaptive-icon qualifier exception) |
| Release APK | **4.4 MB**, signed with the project release key, R8 + resource shrinking; `versionCode 8`, `versionName 0.5.0`, minSdk 26, targetSdk 37 |
| Debug APK | 28 MB (pre-0.5 baseline; size unchanged) |
| Install and smoke test | **PASS** — signed 4.4 MB release APK installed on API 34; empty fleet, Settings and Add printer exercised; no R8 class/method errors or crashes |
| Physical device | **PASS** — signed APK installed on a Galaxy Note 20 Ultra (Android 13, API 33); two Moonraker printers added through the UI with live status, temperatures and cameras |
| Real print from the app | **PASS** — `port-dustremover-03_PETG_2m29s.gcode` (PETG, 2 m 29 s) started from the app's Start flow on a Voron 0.1 and completed at 100 %, 464 mm filament |
| v0.5.0 removals | Local timelapse recording removed (card, recorder, encoder and preferences). Printer-side timelapse files remain in Jobs |
| v0.5.0 features | Two-pane fleet list-detail, two-pane Settings, fold posture handling, accessibility semantics/checks, Glance widget composition tests |
| Foldable pass | Unfolded (674 dp) list-detail and Settings rail verified visually; book posture side-by-side verified; tabletop stacking covered by injected-posture tests (emulator does not expose a non-flat hinge to apps — see below) |
| 200% font pass | Fleet, detail, tabs and Settings readable without text collisions on the unfolded foldable |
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

None. The eight compound-count strings that lint flags heuristically (G-code layer/move counts, mesh dimensions, "+N more", "%N printing" and the three-count fleet summary) carry explicit `tools:ignore="PluralsCandidate"` because they format more than one quantity; the adaptive-icon `v26` qualifier is excused in `app/lint.xml` because AAPT requires it.

## Parity result

From `docs/parity-matrix.md`: no in-scope core workflow is Missing. Remaining partials are incremental: macro groups, LED effects, flow limits/Z-offset/tool selection, M117-specific tones, Spoolman actions, update installation, exclude-object polish and bed-mesh editing.

## UI audit pass — 2026-12-10 (tablet/foldable)

On the unfolded 7.6" foldable (674 dp), the fleet list and printer detail render side by side, Settings shows a section rail plus one section, and filter chips wrap instead of scrolling off the pane. At 200% font the layouts remain readable; the detail tab row scrolls horizontally. On a clamshell AVD the hinge is reported flat by the emulator even at a 90° hinge angle, so the tabletop split is verified with injected-posture Compose tests rather than a screenshot. The 2026-12-06 phone UI findings remain fixed.

## Release blockers

1. **Keystore custody (open).** v0.5.0 is signed with the project release key (`CN=Zhop, O=Ben, C=GB`). The keystore and passwords in `~/.secrets/zhop` still need an offline backup; losing them prevents future in-place updates.
2. **Fleet-print execution remains unexercised (no valid pair).** The confirmation sheet and unit tests are covered, but no real fleet copy has run. The Voron 0.1 and Sovol SV08 are both Moonraker yet not a valid copy target for each other, so this fleet cannot exercise the path. Revisit when a same-driver pair exists.
3. **Physical-device matrix is partial.** A real phone pass now exists (Galaxy Note 20 Ultra, Android 13 / API 33). An API 37 device and a real foldable remain emulator-only. The emulator exposes the hinge as flat even at a 90° hinge-angle, so tabletop stacking is covered by injected-posture tests rather than a visual device pass.

## Rollback

Revert to the previous APK or `git revert` the release commits. Profiles, groups and settings can be restored from the explicit JSON backup; no cloud state exists to roll back.

## Recommendation

Publish the signed tag. Complete the offline keystore backup before the next release, and revisit the fleet-print copy path when the fleet has a same-driver pair.
