# Speedometer

Ad-free GPS speedometer and trip recorder for Android 8 and later. A separate app from MotoLog; it only shares this Gradle build.

<p align="center">
  <img src="../docs/speedometer.webp" alt="Speedometer: gauge, digital, map and trip detail screens" width="100%">
</p>

## Install

1. On your phone, download [`Speedometer-v1.3.0.apk`](https://github.com/Pranav-P-S/Motolog/raw/main/releases/Speedometer-v1.3.0.apk) (one file for every phone) and open it.
2. If Android asks, allow your browser or file manager to install unknown apps.
3. Open Speedometer and allow **precise** location. Without it there is no speed to show.

Play Protect may warn that it does not know the developer, as it does for apps from outside the Play Store. In countries where Google requires developer verification, Android may block the install or ask for extra steps.

To check that the file is genuine, compare its signing certificate:

```bash
apksigner verify --print-certs Speedometer-v1.3.0.apk
# SHA-256: 9feb22776bc7bb07ac2249e5821c3cc491752d54c2ece9f20fedba4ff91c71ca
```

## Features

- Gauge, seven-segment and map views of the current speed
- Trip recording with pause, distance, average and top speed; continues with the screen off
- Optional auto-pause, which stops the trip's clock while you stand still
- Heading and height above sea level while riding; metres climbed per trip
- History with route thumbnails, trip details, names for trips, totals for the week, month and year, and multi-select delete
- Share a trip as GPX (for Strava, OsmAnd or Google Earth) or as CSV for a spreadsheet
- Back up all trips and odometers to one ZIP file and restore them, also on another phone; restoring only adds what is missing
- An odometer per vehicle, settable to match the real one; deleting trips does not roll it back
- Adjustable gauge maximum per vehicle (menu, or hold the gauge); the number keeps counting past the end of the dial
- Speed alert, shown on the gauge along with the trip's top speed
- Mirrored windscreen display, screen rotation, km/h, mph or knots
- Acceleration, braking and cornering measured with the phone at any angle: GPS teaches the motion sensors the direction of travel, so there is nothing to level and no compass to upset

### Experimental

Off until you turn them on under menu → **Experimental features**.

**Keep going without GPS.** In tunnels and car parks, speed, distance and position are estimated from the motion sensors, for up to 3 minutes on a mount or 1 minute in a pocket. Estimates are labelled on screen. When GPS returns, the estimated path is bent to meet it, or dropped for a straight line if it was far off. Top speed and speed alerts use GPS alone.

**Engine speed from sound.** Shows the RPM above the gauge. Calibrate once per vehicle: parked in neutral, hold a few engine speeds by the dashboard and record each for 6 seconds. The app learns which harmonics your engine makes and looks for that pattern, which is how it tells the engine from wind and traffic. It shows a dash when unsure. A few things to know:

- Calibrate idle too: speeds well below the lowest calibrated one can be misread.
- Readings lag or go blank during hard acceleration.
- Electric vehicles have nothing to listen to.

How well they work so far, all measured on a computer, **not yet on the road**:

| Test | Result |
| --- | --- |
| Simulated 780 m tunnel with a bend and braking, 12 random phone angles | Estimated end point 0 to 17 % of the distance off |
| Steady engine speeds, 8 engines the code was not tuned on, quiet | Shown 98.6 % of the time; all of those within 5 % |
| The same, with wind noise as loud as the engine | Shown 91.9 %; 96.5 % of those within 5 % |
| Changing engine speed, quiet | Shown 80 %; 87 % of those within 5 % |

The engine clips come from the [Procedural Engine Sounds Dataset](https://arxiv.org/abs/2603.07584) (synthesised from analysis of real engines; CC BY-NC 4.0). None of it is in this app or repository. Some of its speed labels contradict the sound; those were corrected from the sound or left out.

## Build

```bash
./gradlew :speedometer:assembleRelease     # speedometer/build/outputs/apk/release/
./gradlew :speedometer:testDebugUnitTest
```

Release signing reads `keystore.properties` in this folder (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`; not in git). Without it, the APK is signed with your debug key: it installs, but not over the published one.

## Privacy

Trips stay in the app's private storage and are left out of Android's own backups. They leave the phone only when you share one or save a backup file yourself; neither is encrypted, and both show where you have been. Map tiles come from OpenStreetMap, whose servers therefore see which areas are shown, including those of past trips when History is open. Searching for a destination sends what you typed to OpenStreetMap's Nominatim, and your position and the chosen place to the OSRM routing service. Nothing else is sent, and nothing at all unless a map is on screen.

The microphone is used only for the experimental engine speed, only while the gauge or digital view is on screen, and during calibration. Sound is analysed in memory and never saved or sent; calibration keeps only how strong each harmonic was.

## Design

No runtime libraries: framework views, `LocationManager` and SQLite only.

| File | Role |
| --- | --- |
| `Tracker` | GPS, running trip and storage access |
| `Preferences` | Settings |
| `TripMeter`, `Route` | Distance filtering and the bounded route; plain Kotlin, unit-tested |
| `MotionCollector`, `MotionFusion` | Levelled motion samples, matched to GPS fixes by time |
| `CourseAligner` | Learns the direction of travel from GPS and acceleration; unit-tested |
| `DeadReckoner` | Speed and position without GPS; unit-tested |
| `EngineSpectrum`, `EngineProfile` | Harmonics, calibration and RPM tracking; unit-tested |
| `EngineMic` | Microphone, and the live tachometer |
| `AutoPause` | Notices standing still and moving on; unit-tested |
| `GaugeView`, `Glide` | The dial, and how its needle moves between fixes without passing the measured speed; `Glide` is unit-tested |
| `GaugeScale` | Labels for any gauge maximum; unit-tested |
| `Db` | Trips, and odometers maintained by triggers |
| `TripExport`, `ExportProvider` | GPX and CSV files, lent to the app you share them with; formats unit-tested |
| `TripBackup` | The backup file; refuses damaged or foreign ones; unit-tested |
| `MapView`, `Tiles` | Slippy map with memory and disk tile caches |
