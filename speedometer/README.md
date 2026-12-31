# Speedometer

Ad-free GPS speedometer and trip recorder for Android 8 and later. A separate app from MotoLog; it only shares this Gradle build.

<p align="center">
  <img src="../docs/speedometer.webp" alt="Speedometer: gauge, digital, map and trip detail screens" width="100%">
</p>

## Install

1. On your phone, download [`Speedometer-v1.1.0.apk`](https://github.com/Pranav-P-S/Motolog/raw/main/releases/Speedometer-v1.1.0.apk) (one file for every phone) and open it.
2. If Android asks, allow your browser or file manager to install unknown apps.
3. Open Speedometer and allow **precise** location. Without it there is no speed to show.

Play Protect may warn that it does not know the developer, as it does for apps from outside the Play Store. In countries where Google requires developer verification, Android may block the install or ask for extra steps.

To check that the file is genuine, compare its signing certificate:

```bash
apksigner verify --print-certs Speedometer-v1.1.0.apk
# SHA-256: 9feb22776bc7bb07ac2249e5821c3cc491752d54c2ece9f20fedba4ff91c71ca
```

## Features

- Gauge, seven-segment and map views of the current speed
- Trip recording with pause, distance, average and top speed; continues with the screen off
- History with route thumbnails, trip details and multi-select delete
- An odometer per vehicle, settable to match the real one; deleting trips does not roll it back
- Adjustable gauge maximum per vehicle (menu, or hold the gauge); the number keeps counting past the end of the dial
- Speed alert, shown on the gauge along with the trip's top speed
- Mirrored windscreen display, screen rotation, km/h, mph or knots

## Build

```bash
./gradlew :speedometer:assembleRelease     # speedometer/build/outputs/apk/release/
./gradlew :speedometer:testDebugUnitTest
```

Release signing reads `keystore.properties` in this folder (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`; not in git). Without it, the APK is signed with your debug key: it installs, but not over the published one.

## Privacy

Trips stay in the app's private storage and are excluded from backups. The only network traffic is map tiles from OpenStreetMap, whose servers therefore see which areas are shown, including those of past trips when History is open. Nothing is requested unless a map is on screen.

## Design

No runtime libraries: framework views, `LocationManager` and SQLite only.

| File | Role |
| --- | --- |
| `Tracker` | GPS, running trip and storage access |
| `Preferences` | Settings |
| `TripMeter`, `Route` | Distance filtering and the bounded route; plain Kotlin, unit-tested |
| `GaugeScale` | Labels for any gauge maximum; unit-tested |
| `Db` | Trips, and odometers maintained by triggers |
| `MapView`, `Tiles` | Slippy map with memory and disk tile caches |
