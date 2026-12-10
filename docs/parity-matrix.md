# Zhop / Mobileraker parity matrix

Status: **Phase 0 evidence, 2026-12-05; refreshed 2026-12-09.** Read-only probe results from a private lab; addresses and serials are intentionally omitted.
Reference: Mobileraker 2.9.15 README/changelog. This file is the source of truth for
what is built, partial, missing, excluded, or a Bambuddy gap.

## Live baseline

- Zhop `0.5.0`; 316 JVM tests + 22 instrumentation tests, 0 failures; lint 0 errors / 0 warnings.
- Android test device: Android 13 phone; no device identifiers retained.
- Moonraker printer: Klipper/Voron with a Mainsail webcam.
- Bambuddy: two Bambu Lab A1 mini printers on the lab LAN.

## Verified API surface

| API | Result |
|---|---|
| Moonraker `/printer/objects/list` | 50 `gcode_macro` objects plus `configfile`, `output_pin` candidates |
| Moonraker `/printer/objects/query?configfile=config` | 200; macro `description`, `gcode`, and config sections available |
| Moonraker `/server/job_queue/status` | 200; `queue_state: paused`, empty queue |
| Moonraker `/server/history/list?limit=5` | 200; jobs with metadata |
| Moonraker `/machine/device_power/devices` | 200; one Home Assistant switch |
| Moonraker `/machine/update/status` | 200; update manager data present |
| Moonraker `/server/spoolman/status` | 404; not installed on this Voron |
| Bambuddy `/api/v1/queue/` | 200; 75 array entries (large payload; page it) |
| Bambuddy `/api/v1/print-log/?limit=5` | 200; `items`, `total` |
| Bambuddy `/api/v1/library/files/?limit=5` | 200; 35 array entries; folders exist |
| Bambuddy `/api/v1/library/folders` | 200; one `MakerWorld` folder |
| Bambuddy `/api/v1/spoolman/status` | 200; disabled |
| Bambuddy `/api/v1/smart-plugs/` | 200; empty |
| Bambuddy `/api/v1/system/info` | 200; app/database/printers/storage/system |
| Bambuddy `/api/v1/firmware/updates` | 200; updates list |
| Bambuddy `/api/v1/maintenance/overview` | 200; two printers |

## Matrix

Legend: **Have** = shipped and verified; **Partial** = some path works; **Missing** = no user path;
**Bambu gap** = Bambuddy does not expose it; **Excluded** = deliberate LAN-only exclusion.

| Area | Capability | Zhop | Target |
|---|---|---|---|
| Fleet | Multiple printers / offline isolation | Have | — |
| Fleet | Groups / fleet print / reorder | Have — custom groups with filter chips, persisted reorder, print one file on several same-driver printers (Moonraker copies the file first) | — |
| Control | Pause/resume/stop, progress, ETA, layers | Have | add ETA polish |
| Control | Jog, home, heaters, fans | Have | multiple fans/pins |
| Control | Motors off | Have Moonraker and Bambu LAN; Bambuddy gap | — |
| Control | Macros discovery/groups/parameters/recent | Partial — discovery, parameters, run, recent/favourite ordering; custom groups still default | Phase 1 follow-up |
| Control | Emergency stop | Have Moonraker; Bambu gap | gate |
| Control | Temperature presets | Have — built-in PLA/PETG/ABS plus persisted custom presets | — |
| Control | Pins/LEDs | Partial — Bambu light + Moonraker output_pin/pwm_tool; no LED effects | Phase 1 follow-up |
| Control | Flow/limits/Z-offset/tools | Partial/Missing | Phase 1/6 |
| Files | Browse/start/preview PNG | Have | — |
| Files | Folders/upload/download/delete/move | Have — folder browsing/create, upload/download/delete, rename, single and batch move, batch delete | Phase 2 follow-up |
| Files | Printed indicator | Have | — |
| Files | G-code 2D viewer / timelapse | Have — Moonraker `.gcode` and Bambu/Moonraker `.gcode.3mf` layer viewer; timelapse | — |
| Camera | MJPEG + snapshot | Have | — |
| Camera | Multiple cameras | Partial — full-screen pager and Moonraker camera-list parsing; Bambu exposes one | Phase 3 follow-up |
| Camera | Rotation/flip/fullscreen/temp overlay | Have — rotation, independent flips, fullscreen and optional nozzle/bed overlay | — |
| Camera | WebRTC | Missing | Phase 6 optional |
| Monitoring | Background local notifications / M117 | Partial — configurable start/finish/pause/errors/progress alerts, per-printer overrides and low-spool thresholds; M117-specific tones still missing | Phase 4 follow-up |
| Monitoring | Remote/cloud push | Excluded | — |
| Ops | Print history / print again | Have — history + confirmed print-again on Moonraker and Bambu | — |
| Ops | Job queue | Have — read, cancel, start, pause, reorder | — |
| Ops | Spoolman | Partial — status + spool list on both drivers, hidden when disabled | Phase 5B follow-up |
| Ops | Power devices / smart plugs | Partial — read + on/off with confirmation; locked-while-printing respected | Phase 5B follow-up |
| Ops | Update manager | Partial — Moonraker component versions and Bambu firmware status shown; no install/update action | Phase 5B follow-up |
| Ops | Maintenance / system info | Have — local Moonraker usage ledger with due rules and service history, plus Bambu maintenance with mark-done | — |
| Advanced | Exclude object | Partial — list + exclude action on Moonraker | Phase 6 follow-up |
| Advanced | Klipper config viewer | Have — read-only rendered config on Moonraker | — |
| Advanced | Bed mesh | Partial — read-only heatmap on Moonraker, empty state; no profile editing | — |
| UX | Themes / AMOLED / accent | Have | — |
| UX | Printer edit / import-export | Have — edit name/URL/API key in Settings; backup import/export for printers, groups and appearance | — |
| UX | Keep screen awake | Have — optional setting, active while a print runs | — |
| Platform | iOS / Wear / remote access | Excluded | — |

## Phase 0 decisions

- Bambu parity is capability-gated; macros/console/bed mesh are Bambu gaps. A direct Bambu Lab LAN driver covers telemetry, notifications, controls, SD-card files, print start and A1/P1 camera; X1 RTSPS, print history, timelapse and the Bambuddy queue remain gaps.
- Spoolman is unavailable on the current Voron and disabled in Bambuddy; build the panels but hide them when status says disabled.
- Moonraker macro metadata comes from `configfile.config`; no `configfile` HTTP endpoint exists.
- Bambuddy queue is large; the client pages before rendering the whole list.
