# Refactor decision log — 2026-12-06

## Problems found

- `ui/printer/PrinterDetailScreen.kt` was 2,178 lines: tab definitions, 25 dialogs, G-code loading, file pickers, fleet print, bed-mesh rendering, and every tab's UI shared one file and one state block.
- `ui/components/Common.kt` mixed image loading/caching, cards, chips, and formatting.
- `FleetRepository` repeated the same profile/driver/secret lookup and exception mapping in ~30 operations.
- Both drivers and both mappers defined their own copies of the same `JsonObject` accessors.
- The UI asked `profile.driver == DriverType.MOONRAKER`/`BAMBUDDY` for bed mesh, queue pause, maintenance, and config; capabilities already existed but were bypassed.
- `AppSettings.themeMode` was a free-form string compared in three places.
- Any profile change (rename, card size, reorder) restarted every printer session; reordering wrote one profile at a time and caused N fleet reconnects.
- New printers used `System.currentTimeMillis().toInt()` as sort order; a multi-printer Bambuddy import could collide and overflow in 2038.
- Dead capability values, commands, profile fields, and an unused `AddDriver` enum duplicated `DriverType`.
- No shared vocabulary or decision record.

## Fixes

- Detail screen is now a 176-line orchestrator. Each tab owns its loads and dialogs in `PrinterOverviewContent`, `PrinterControlsContent`, `PrinterFilesContent`, `PrinterJobsContent`, `PrinterMaterialsContent`, and `PrinterConsoleContent`; dialogs and the G-code viewer are separate files.
- `Common.kt` split into `Images.kt`, `Cards.kt`, and `Formatting.kt`.
- Repository operations share `read`, `readOrNull`, and `runCommand`; command results map failures identically.
- Live sessions moved out of `FleetRepository` into `FleetSessions`, which owns the per-printer jobs, generations, and restart diff.
- Both protocol adapters now delegate file work and machine queries to feature classes (`MoonrakerFilesApi`, `MoonrakerMachineApi`, `BambuddyLibraryApi`, `BambuddyMachineApi`); the driver facade keeps only connection, command, and camera behaviour.
- Shared `driver/api/JsonValues.kt` replaces four copies of the JSON helpers; Bambuddy speed modes have one mapping in `BambuddySpeed`.
- UI gates use `Capability` (including new `BED_MESH`, `QUEUE_PAUSE`, `CONFIG`, `MAINTENANCE_ACTION`) and driver display strings live in `DriverLabels.kt`.
- `ThemeMode` enum replaces free-form strings; storage and backup keep the existing string values.
- Sessions restart only on connection-identity or API-key changes; reorder is one batch write.
- `nextSortOrder()` assigns distinct orders; `normalizeBaseUrl()` is shared by add and edit; persisted `EXPANDED` card sizes coerce to `STANDARD` instead of corrupting the profile store.
- Fleet group chips stay visible when a zero-member group is selected, so the state is escapable; the background-monitor service now has one lifecycle owner and permission denial keeps the preference off.
- File batch verbs share one implementation; uploads refresh the folder listing; Bambuddy now emits normalized `webcams` so the UI no longer reconstructs a fallback camera.
- Removed unused `EXPANDED`, `advancedEnabled`, `apiKeyRef`, `UnloadAmsTray`, `ClearPlate`, unused capabilities, and `AddDriver`.
- Added `GLOSSARY.md`, `docs/adr/0001-express-feature-support-as-capabilities.md`, and updated architecture notes.

## Deliberately deferred

These are larger API changes, not local tangles. They remain on the table but were not forced through in this pass:

- The legacy driver SPI still carries profile/API-key parameters. A bound `PrinterSession` now fronts the repository, monitoring and fleet paths; deleting the legacy signatures is a follow-up once every driver test uses the session directly.
- Replace empty-list/null fallbacks with a `Loadable<T>`/error state so the UI can distinguish "none" from "request failed". The repository currently treats read failures as empty.
- Share one HTTP transport between Moonraker and Bambuddy. The clients still differ in auth header, timeout and error-body shape; the shared JSON accessors are already in place.
- Remove the scalar camera fields once every mapper guarantees normalized `webcams`. The UI no longer synthesizes a fallback, but the old fields remain for compatibility.
- G-code parsing and fleet printing moved to view-model state; timelapse download/playback and the Settings backup transfer still need the same migration.


## Second pass — 2026-12-06 (GitHub preparation)

### Security and data safety

- Added `LanHttp`: private DNS, redirects disabled and a network interceptor on REST, image, camera and WebSocket clients. Moonraker's WebSocket now shares the boundary.
- FTPS exceptions and logs no longer include the rejected command or reply; `PASS` access codes cannot leak through upload/delete errors.
- Secret storage reports unavailable instead of silently dropping writes; save callers surface the failure, and the edit dialog can remove a saved credential.
- Corrupt profile JSON is preserved in `files/recovery/`, marks `StoreHealth.CORRUPT`, and refuses further writes instead of replacing the fleet with an empty list.
- Camera bridge requires a random loopback token and closes the active camera socket on teardown.
- Notifications are `VISIBILITY_PRIVATE`; stale progress cards are cancelled outside printing/preparing/paused.
- Widgets render one cache; missing snapshots show UNKNOWN rather than a fabricated OFFLINE fleet.

### Structure and state ownership

- G-code download/extract/parse moved from the Files composable to `PrinterDetailViewModel`.
- Fleet print moved to view-model state with per-target status and a final summary.
- File upload/download moved behind `FileGateway` and view-model methods.
- Tab selection is by enum identity, not list index.
- `BambuLanDriver` file storage moved to `BambuFileStore`; driver form labels moved to `DriverUiSpec`.
- Jobs tab is gated by `Capability.HISTORY`.
- Cancellation is rethrown at repository boundaries instead of becoming an empty result.

### Still deliberate

- The legacy unbound driver signatures remain behind the adapter; a typed `Loadable`/`DataResult` migration and Bambu MQTT/FTPS fixtures are follow-ups.
- Bambu TLS remains trust-on-first-use without certificate pinning; cleartext HTTP remains an explicit LAN-only trade-off.
- Timelapse transfers, Settings backup transfers and the monitor reducer can still be extracted further.
- Backup with API keys is plaintext JSON behind an explicit warning; encrypted export is not implemented.

## Tests and comments

- 93 unit tests still pass after the refactor; no disabled or flaky tests were found.
- No comment restated implementation. The two security/protocol comments in `PrivateNetworkInterceptor` and the Moonraker webcam-origin note describe external constraints and were kept.

### Third pass — 2026-12-06 (widget and connection stability)

- The active-print widget renders every active job, not just the first, and shows printer rows in the quiet state on shorter widgets.
- Widget redraws now use a trailing update and force a redraw when the printer/job state changes, so a burst of snapshots cannot leave the widget showing the previous job for up to 30 minutes.
- Bambuddy no longer emits CONNECTING before every three-second status poll; camera snapshot/stream failures are optional and no longer take a healthy printer offline.
- Moonraker WebSockets use a 20-second ping interval and a normal-close backoff, reducing reconnect churn.
- Fleet cards distinguish initial CONNECTING from Ready instead of showing both at once.

### Fourth pass — 2026-12-06 (full review remediation)

- Fleet reconciliation now has one serialized, complete-configuration owner; profile and credential writes are staged and committed together with truthful failure reporting.
- Bambuddy start requests no longer skip filament checks or silently replay a second queue write; Moonraker waits for a valid subscription baseline before reporting live telemetry.
- Files navigation, pairing probes, fleet-print results and LAN-permission recovery now have explicit state and regression tests.
- Glance widgets observe cache/theme changes inside the composition; configured printer widgets no longer fall back to an unrelated printer.
- The release workflow runs lint/tests and tag/version preflight before building. Release signing remains a manual secrets prerequisite.
### Camera continuity — 2026-12-06

- Camera metadata is optional during a session start or reconnect. Fleet snapshots retain the last known camera link for a short grace period instead of treating one missing poll as camera removal.
- The direct-Bambu camera bridge now stays alive across MQTT reconnects, so its loopback URL does not become invalid while status reconnects.
### v0.4 phase 2A — readiness, scheduling, maintenance and camera

- Print start now runs a local metadata/readiness review; blocked files cannot be started and warnings require acknowledgement.
- HMS errors have a bundled offline explanation catalog with raw-code fallback.
- Moonraker/Bambuddy jobs support one-shot approximate scheduling; direct Bambu hides the control.
- Moonraker gains a local maintenance ledger; Bambu maintenance remains authoritative.
- Camera supports opt-in local timelapse capture and an optional temperature overlay.
### v0.4 phase 2B — notifications, backup, presets and macros

- Per-printer notification overrides and deduplicated low-spool alerts use a pure policy layer; global settings remain the fallback.
- Automatic backup writes plain JSON to a persisted local SAF folder with retention and secret-safe defaults.
- HTTPS uses system/user CAs with hostname verification; direct Bambu's separate LAN trust path is unchanged.
- Custom temperature presets and macro recent/favourite state are persisted per printer; existing macro grouping remains intact.
