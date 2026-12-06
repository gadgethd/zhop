# Third-party notices

Zhop is licensed under GPL-3.0-or-later. The following projects informed or were
adapted into parts of the implementation:

- **Layerwatch** — <https://github.com/d01/layerwatch>, GPL-3.0. The implicit-FTPS
  client shape in `driver/bambu/BambuFtpsClient.kt` (TLS session reuse by reporting
  the control port on the data socket) and the A1/P1 JPEG camera framing were
  adapted from Layerwatch's protocol implementation.
- **OpenBambuAPI** — <https://github.com/Doridian/OpenBambuAPI>, documentation-only
  reference for the Bambu LAN MQTT and camera protocols.
- **Bambu Lab / Bambuddy / Moonraker / Klipper** are separate projects and
  trademarks of their respective owners. Zhop is not affiliated with them.
- AndroidX, Jetpack Compose, Material 3, Kotlin, OkHttp and kotlinx.serialization
  are used under their respective Apache-2.0 licences.
