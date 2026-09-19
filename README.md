# MotoLog

MotoLog is an offline-first fuel, maintenance, and cost tracker for motorcycles.
Log every fill-up, watch your real-world consumption, keep on top of service
intervals, and know exactly what each kilometre costs you — all stored locally
on your device.

## Features

- **Fuel logging** — odometer or trip-distance input, full/partial fills, missed
  fill-up handling, and automatic full-to-full consumption calculation with
  retroactive recalculation whenever history changes.
- **Efficiency analytics** — running averages, best/worst fill-ups, octane-grade
  comparison, consumption-spike detection, and an efficiency trend chart.
- **Maintenance scheduler** — distance and time intervals, urgency colours,
  seasonal storage mode with a winterization checklist, and a running service
  history.
- **Total cost of ownership** — fuel plus recurring expenses (insurance, road
  tax, tolls, parking, fines) with a true cost-per-km figure.
- **Tyre pressure log** — PSI/bar, quick checks against factory recommendations.
- **Receipt scanning** — on-device text recognition powered by Google Play
  Services' ML Kit (bundled on most devices; on de-Googled ROMs the scanner is
  unavailable and manual entry is used). Detected values are shown for review
  before anything is filled in.
- **Home screen widget and Quick Settings tile** for glanceable odometer,
  next-service info, and rapid fuel logging.
- **Privacy** — no analytics, no cloud sync, no background location. Station
  tags use a single foreground GPS shot, and everything (including receipt
  photos and workshop manuals) lives in app-internal storage.
  **Disclosures:** (1) optionally, station-tag name lookup performs one
  reverse-geocoding request to Google with the shot's coordinates — the
  coordinates leave the device for that lookup only, nothing else is sent;
  (2) the database and receipts are stored in plain (sandboxed) app storage —
  the biometric lock is a convenience gate, not encryption, and OS backups of
  the app are disabled to keep the data off Google Drive; (3) the app-lock
  fails closed: if you remove your device PIN/biometrics, the app shows a
  "set up a screen lock" notice instead of unlocking.
- **App lock** — optional biometric/device-credential lock that re-engages when
  the app leaves the foreground.
- **Data ownership** — Fuelio-compatible CSV import/export with duplicate
  detection, a formatted PDF service ledger for resale, and a full JSON backup
  that can be restored on any device.

## Download

Prebuilt signed APKs live in the [`releases/`](releases/) folder
(`MotoLog-v<version>.apk`). Install by allowing "install unknown apps" for your
file manager, then opening the APK.

## Building

Requirements: Android Studio (or the Android SDK with build tools 35) and
JDK 17.

```bash
./gradlew assembleDebug          # debug APK
./gradlew assembleRelease        # release APK (R8-minified)
./gradlew testDebugUnitTest      # unit tests
```

Release signing is read from `keystore.properties` in the project root:

```properties
storeFile=release.keystore
storePassword=...
keyAlias=...
keyPassword=...
```

If that file is absent, the release build still completes and produces an
unsigned APK.

## Tech notes

- Kotlin + Jetpack Compose (Material 3), Room database with proper schema
  migrations, WorkManager for proactive maintenance reminders, and the
  Play-Services (unbundled) ML Kit text recognizer so the recognition model
  stays out of the APK — the release binary ships at roughly 3 MB.
- Every unit the user sees (distance, volume, consumption, pressure) is stored
  canonically (km, litres, km/L, PSI) and converted at display time.
