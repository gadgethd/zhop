# Architecture

## Modules

Zhop is a single Gradle module with package-level boundaries:

- `core/model` — serializable domain models (`PrinterProfile`, `PrinterSnapshot`, `PrinterCommand`).
- `core/data` — `ProfileStore` (DataStore), `SecretStore` (Keystore-backed), `SettingsStore`, `FleetRepository`.
- `driver/api` — the `PrinterDriver` SPI, `DriverException`, typed failures.
- `driver/moonraker` — HTTP/WebSocket client, state mapper, file API and machine-query helpers.
- `driver/bambuddy` — REST client, state mapper, library and machine-query helpers.
- `driver/bambu` — direct Bambu LAN MQTT/TLS, implicit FTPS and the loopback camera bridge.
- `ui` — Compose screens, design system, view models. The printer detail screen is an orchestrator; each tab lives in its own `ui/printer/*Content.kt` file and owns its loading and dialogs.

## Data flow

```
Compose screen
  → ViewModel
    → FleetRepository
      → PrinterDriver (one instance per driver type)
        → OkHttp / WebSocket
```

`FleetRepository` owns one supervised coroutine per saved printer. Sessions are restarted only when their connection identity changes (driver, base URL, driver options, or API key), not when a profile is renamed or reordered. A session emits `PrinterSnapshot` values; a failure marks only that printer offline and leaves siblings running. Profiles and settings come from DataStore; API keys never enter DataStore.

Feature support is expressed through `Capability`, not by checking `DriverType` in the UI. See [`adr/0001-express-feature-support-as-capabilities.md`](adr/0001-express-feature-support-as-capabilities.md).

## Moonraker driver

1. `GET /server/info` confirms Klippy is reachable.
2. `GET /printer/objects/list` discovers optional temperature/filament sensors.
3. `GET /printer/objects/query` seeds state.
4. `printer.objects.subscribe` over `ws://host:7125/websocket`; `notify_status_update` diffs are merged into the local JSON state.
5. Reconnect uses exponential backoff. A closed socket ends the flow; the session emits offline and the driver reconnects.

Commands are HTTP POSTs with URL-encoded query parameters. No non-idempotent command is retried automatically.

## Bambu LAN driver

The direct Bambu path uses the printer's MQTT-over-TLS broker on port 8883. A small in-process MQTT client handles CONNECT, SUBSCRIBE, PUBLISH (QoS 1 for commands) and keepalive; the printer's self-signed certificate is accepted because the LAN access code is the authentication factor and the host is restricted to a private address. `pushing.pushall` seeds a full report, then A1/P1 incremental reports are merged into the same object before mapping to `PrinterSnapshot`.

Files use a minimal implicit-FTPS client on port 990. Bambu's vsftpd requires the data connection to resume the control connection's TLS session; the data socket reports the control port so Conscrypt reuses the cached session. The A1/P1 chamber camera is a TLS JPEG stream on port 6000 (80-byte auth packet, 16-byte frame header). It is bridged through a loopback-only HTTP MJPEG/snapshot server so the existing Compose camera UI and notification image loader work without a WebView or second app. X1 RTSPS cameras are not handled by this bridge.

## Bambuddy driver

Bambuddy has no event stream, so each printer polls `GET /api/v1/printers/{id}/status` every 2.5 s while observed. Commands are query-param POSTs. Library files come from `GET /api/v1/library/files/`; starting a file creates a queue item and then starts it.

## Security boundary

All HTTP clients share a private-network guard: the resolved host must be a private IPv4/IPv6 address, link-local, or loopback. This is enforced in code rather than relying on the user to type a LAN address. HTTPS is supported by URL; custom CA/pinning is still open.

## Testing strategy

- Pure unit tests for the three mappers, HTTP/WebSocket clients and the direct Bambu protocol parsers (MockWebServer).
- Compose UI is kept thin; view models are constructor-injected and testable. Each detail tab owns its own `LaunchedEffect` loads, so tab state is not duplicated in the screen.
- Manual hardware checks use read-only probes first; actuating commands are only tested on idle machines with the owner present.
