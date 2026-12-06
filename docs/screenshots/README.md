# Screenshots

These captures use the debug-only **demo profile** (`Workshop A1 mini`). The profile is backed by synthetic data and a generated camera frame; it never touches a printer or the network.

- No real printer addresses, serial numbers, access codes, API keys, file names, account details or personal data are shown.
- Android status and navigation bars are cropped out.
- The demo profile is only available in debug builds; it is not part of the release UI.

| Screen | What it shows |
|---|---|
| `fleet.png` | Fleet summary, filters, live printer card |
| `overview.png` | Camera, active job, temperatures, machine state |
| `controls.png` | Quick actions, bed mesh, presets and temperature controls |
| `files.png` | Folders, print files, print estimates and start actions |
| `jobs.png` | Queue, timelapse and print history |
| `materials.png` | AMS trays, remaining filament and Spoolman |
| `system.png` | Firmware/component status and maintenance |
| `settings.png` | Appearance and local notification settings |
| `add-printer.png` | Driver selection and LAN pairing form (empty) |

The gallery is generated from a debug emulator build. To reproduce it, build the debug APK, clear app data, tap **Load demo fleet** on the empty fleet screen, then capture the screens.
