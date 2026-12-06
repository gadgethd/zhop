# Printer setup

## Klipper via Moonraker

Open `moonraker.conf` and confirm the server binds to the LAN, then browse to:

```
http://<printer-ip>:7125/server/info
```

If that returns JSON with `"klippy_state": "ready"`, Zhop can use it.

Trusted LAN mode (`trusted: true`) needs no API key. If authentication is enabled, create an API key in Moonraker and paste it into Zhop.

Webcams are optional. Moonraker's `/server/webcams/list` is used first; the app falls back to a direct `:8080` snapshot only when a webcam is declared.

## Bambu Lab (LAN-only)

1. On the printer, open its network settings, enable **LAN Only Mode** and note the IP address, serial number and LAN access code.
2. In Zhop, choose **Add printer → Bambu Lab (LAN)**.
3. Enter the IP, serial and access code, then test and save.
4. If controls are rejected by the firmware, enable **Developer Mode** as well; telemetry works without it.

Zhop talks directly to the printer: MQTT/TLS on 8883 for status and control, implicit FTPS on 990 for the SD card, and the A1/P1 chamber camera on 6000. No Bambu cloud account or Bambuddy server is involved. The direct path covers live status, notifications, temperatures, AMS, light, speed, pause/resume/stop, temperature/fan/home, SD-card browsing/upload/download/delete/folders/rename/move, print start from `.3mf` or `.gcode`, plate previews and the chamber camera. X1 RTSPS cameras, print history, timelapse and the Bambuddy queue remain gaps.

## Bambu Lab via Bambuddy

Bambuddy must be able to reach the printers over the LAN. Confirm:

```
http://<bambuddy-host>:8000/api/v1/printers/
```

returns the printer list. In Zhop, add the Bambuddy address once and select the printers to import. If Bambuddy authentication is enabled, paste its API key.

The A1 mini camera is exposed by Bambuddy as a snapshot endpoint; Zhop polls it at a low frame rate to keep CPU and battery use reasonable.
