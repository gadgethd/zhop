# Changelog

All notable changes to Zhop.

## [0.5.1] - 2026-12-11

### Changed

- A completed job no longer leaves the printer labelled **Finished**: the header chip, fleet cards and widgets now show **Idle**, while the job card keeps the completion result.
- Temperature presets are labelled with units and a `nozzle / bed °C` legend.
- Speed and fan sliders show `Now x% · set y%` and disable **Set** until the value differs, so a dragged slider is never mistaken for an applied change.
- The bed-mesh empty state is one sentence instead of two near-identical ones.
- Scheduled prints with scheduling off now say how to enable it instead of showing a dead button with no reason.
- The low-spool threshold is labelled as a global setting under per-printer overrides.
- A chosen backup folder now explains that Automatic backups must be switched on to use it.

### Fixed

- Widgets refresh immediately on app start, so a reinstall cannot leave a home-screen widget showing a previous install's printers.

## [0.5.0] - 2026-12-10

### Added

- Adaptive two-pane layouts: the fleet list and printer detail share the screen on tablets and unfolded foldables, and Settings uses a section rail instead of one long column.
- Book and tabletop posture handling with real hinge-aware spacing, so interactive content does not sit under a fold.
- Accessibility semantics (headings and merged labels) plus automated Espresso accessibility checks.
- Glance composition tests for the fleet, single-printer and active-print widgets at small, medium and large sizes.

### Changed

- Fleet filter chips wrap onto multiple lines instead of scrolling off the edge of a narrow list pane.
- Count strings use Android plurals; lint is now clean.

### Fixed

- Printer selection and the selected Settings section survive fold/unfold and activity recreation.

### Removed

- Local timelapse recording. It recorded only while a printer was open in the app, which made it unreliable and cluttered the Overview; printer-side timelapse files remain available under Jobs.

## [0.4.1] - 2026-12-09

### Added

- **Motors off** — disable steppers from the printer Controls tab on Moonraker and direct Bambu LAN, with a confirmation and a print lock.

### Changed

- The live camera now stays visible above the tab content on every printer detail tab instead of only Overview.

## [0.4.0] - 2026-12-09

### Added

- **Print readiness** — bounded G-code/3MF metadata parsing with material, nozzle, bed and filament comparisons; warnings need acknowledgement and hard blocks cannot start.
- **Offline HMS explanations** — bundled catalog of known Bambu codes with a plain-English cause and suggested action, plus raw-code fallback.
- **Scheduling** — one-shot approximate starts for Moonraker and Bambuddy, with edit/cancel and unconfirmed-state handling.
- **Maintenance ledger** — local Moonraker usage tracking with due rules and service history.
- **Local timelapse and temperature overlay** — opt-in on-device H.264 recordings with retention, and an optional nozzle/bed overlay on the live camera.
- **Per-printer notifications and low-spool warnings** — global fallback with per-printer mute/event overrides, quiet hours, deduplicated AMS threshold alerts and a configurable threshold.
- **Automatic local backups** — scheduled JSON exports to a user-selected SAF folder, with retention and API keys excluded by default.
- **HTTPS and user-installed CAs** — standard TLS validation against the Android system store and user CAs, with hostname verification intact.
- **Custom temperature presets and macro ordering** — persisted presets plus recent/favourite macros.

### Changed

- Release builds now run R8 and resource shrinking; the unsigned release APK drops from 20 MB to 4.4 MB.
- User-facing copy is extracted into 703 string resources plus plurals, ready for localization.
- Added Compose instrumentation smoke tests for fleet, printer detail, add-printer, settings and activity recreation.

## [0.3.2] - 2026-12-06

### Fixed

- Camera preview no longer disappears during transient snapshot gaps (#17).
- Full-codebase review remediation across file actions, groups, monitoring and Bambuddy webcams (#14).

### Added

- Expanded regression coverage across core flows (#15).

## [0.3.1] - 2026-12-06

### Fixed

- Active-print widget state and random printer disconnects (#12).

## [0.3.0] - 2026-12-06

### Changed

- Renamed the project and app from LayerFleet to **Zhop**.
- New application id `io.github.hermesgadget.zhop`; debug builds install as `io.github.hermesgadget.zhop.debug`.
- Backups now export as `zhop-backup.json`; imports still accept legacy `LayerFleet` backup files.

### Added

- Post-refactor audit fixes: legacy card-size migration, fleet group escape hatch, single monitoring lifecycle, normalized Bambuddy webcams, batch file actions and folder refresh.
- Release UI polish: full-height console, compact no-camera cards, complete file/history/timelapse lists, clearer transfer errors, motion safety while printing, accessible tab navigation, and confirmation for group deletion.
- Three responsive home-screen widget families (2×1 through 4×4): fleet overview, per-widget configurable single printer, and live active print.
- Widget redesign: clearer status hierarchy, deliberate idle/offline states, consistent metric tiles, and full-width layouts that no longer lose rows or footers to the 10-child Glance container limit.
- Widgets now follow the in-app Light/Dark/AMOLED theme and stay legible across launcher sizes, display zoom and large font settings.
- Ongoing “Zhop is printing” notification with progress and Pause/Resume, plus a Quick Settings tile.
- Configurable printer notifications: start, finish, pause/resume, errors/warnings, M117 status and progress (10/25/50%) toggles, a separate high-priority error channel, and camera snapshots embedded in event notifications when the printer exposes one.
- Direct Bambu Lab LAN-only pairing: enter the printer IP, serial number and LAN access code; live status, notifications, AMS, temperatures, light/speed, controls, SD-card browsing/upload/download/delete/folders/rename/move and print start all work without Bambuddy or the cloud. A1/P1 chamber cameras are bridged through a loopback MJPEG/snapshot server for the existing camera UI and notification images; X1 RTSPS cameras remain unsupported.

## [0.2.0] - 2026-12-05

### Added

- Mobileraker-parity features: macros/presets/pins, full file manager, jobs/history/queue, local notifications, full-screen cameras, bed mesh, G-code viewer, timelapse, printer groups, fleet print, backup/restore.

## [0.1.0] - 2026-12-05

### Added

- Fleet dashboard with adaptive cards, filters, and live summaries.
- Moonraker driver: WebSocket status subscriptions, temperatures, job progress, files, pause/resume/cancel, macros/G-code, home, jog, extrusion, E-stop.
- Bambuddy driver: printer import, status polling, Bambu library files, queue start, temperatures, pause/resume/stop, light, home, jog, AMS load.
- MJPEG/snapshot camera support for both drivers.
- Material 3 theme with dynamic colour, dark/light/system, AMOLED and per-printer accents.
- Encrypted API-key storage; LAN-only guard.
- Unit tests for both mappers and HTTP clients.

### Known limitations

- No direct Bambu LAN MQTT driver yet (Bambuddy required).
- No job queue editing or upload UI yet.
- Background monitoring, notifications, and widgets are v0.2.
- Klipper has no AMS support.
