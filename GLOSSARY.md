# Zhop glossary

Domain nouns used in code, tests, and UI. One line each. Source: `core/model`, `driver/api`, `core/data`.

| Term | Means | Not to be confused with |
|---|---|---|
| Fleet | All saved printers shown by Zhop. | A printer group; groups are user-made subsets of the fleet. |
| Printer profile | A saved printer entry: id, display name, driver, base URL, card/layout preferences, and driver options; its API key is stored separately by profile id. | The live printer; a profile can be offline, renamed, or removed while the printer keeps running. |
| Driver | The protocol adapter that talks to one class of print server (`Moonraker`, `Bambuddy`, or direct Bambu LAN). | A printer model or vendor; two A1 minis can use either Bambuddy or direct LAN. |
| Driver type | The enum key that selects a driver (`MOONRAKER`, `BAMBUDDY`, `BAMBU_LAN`). | The base URL; two profiles with the same driver can point at different servers. |
| Capability | A feature a driver declares it can perform, used to hide unsupported controls. | A guarantee that the current printer is reachable or idle. |
| Session | The supervised observation of one saved printer, owned by `FleetRepository`. | A driver instance; drivers are shared, sessions are per profile. |
| Snapshot | The latest immutable view of a printer: connection, state, job, temperatures, camera, capabilities, and messages. | A command result; a snapshot describes, a result answers an action. |
| Probe | A one-off connection/authentication check for a profile being added. | Discovery; discovery lists printers behind a shared server. |
| Discovery | The list of printers a server reports, used when importing Bambuddy printers. | Probe; a probe can succeed without discovering anything. |
| Print file | A file or archive in a printer's file browser, with an id, path, size, and optional preview URLs. | A history entry or queue item; those reference a file by name. |
| File preview | A server-rendered image of a print file (thumbnail, plate, or page). | A downloaded G-code file or a live camera frame. |
| Print job | The job currently loaded on a printer: filename, progress, layers, time, and filament. | A history entry (finished) or queue item (waiting). |
| History entry | A completed or attempted print recorded by the server. | A queue item; history is history, not pending work. |
| Queue item | A file waiting to print on a server queue. | A print job; the active job is separate from the queue. |
| Bed mesh | The printer's saved height map, exposed as probe points and/or a processed mesh grid. | A mesh calibration; Zhop loads an existing mesh and never starts one. |
| Probed matrix | Raw heights measured at each probe point. | Mesh matrix; the processed/interpolated grid. |
| Mesh matrix | The processed bed-mesh grid preferred for display when present. | Probed matrix; the raw fallback. |
| Timelapse | A recorded video associated with a print, listed by the server. | A camera stream or a file preview. |
| Spoolman | Optional filament/spool inventory exposed by a print server. | A printer's AMS trays; AMS is the machine's own material system. |
| Pin | A controllable Moonraker output pin with a numeric value, optionally PWM. | A power device; power devices are named on/off switches. |
| Power device | A named on/off device (Moonraker device-power or Bambuddy smart plug). | A pin; pins expose a numeric value. |
| Macro | A named Klipper G-code macro with optional parameters. | A temperature preset; presets set heater targets. |
| Temperature preset | A saved nozzle/bed target pair (PLA, PETG, ABS, or custom). | A macro; presets are UI shortcuts, not G-code programs. |
| Card size | The fleet-card presentation choice: compact (no camera) or standard (with camera). | A printer capability; card size is a user preference. |
| Fleet filter | The All/Printing/Idle/Offline view applied to the fleet. | A printer group; filters are fixed, groups are user-defined. |
| Printer group | A named, user-created subset of printer profiles. | A fleet filter; groups are persisted in settings. |
| Fleet print | Sending the same file to several profiles that share a driver, copying it first for Moonraker and direct Bambu targets. | Queueing; fleet print starts jobs, it does not build a queue. |
| Backup | A JSON export of profiles, groups, and appearance settings, optionally including API keys. | A profile export; backups are whole-fleet. |
