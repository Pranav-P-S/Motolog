<p align="center">
  <img src="docs/banner.svg" alt="MotoLog + Speedometer" width="100%">
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-7%2B-00E676?logo=android&logoColor=white" alt="Android 7+">
  <img src="https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.0">
  <img src="https://img.shields.io/badge/ads-none-19FF00" alt="No ads">
  <img src="https://img.shields.io/badge/account-not_needed-19FF00" alt="No account needed">
</p>

Two small Android apps for people who ride. No ads and no accounts. Install either one, or both.

| | What it does | Size | Needs | |
| --- | --- | --- | --- | --- |
| **MotoLog** | Tracks fuel, servicing, tyres and running costs | 3.6 MB | Android 7+ | [**Download APK**](https://github.com/Pranav-P-S/Motolog/raw/main/releases/MotoLog-v2.1.0.apk) |
| **Speedometer** | Shows your GPS speed and records trips | 152 KB | Android 8+ | [**Download APK**](https://github.com/Pranav-P-S/Motolog/raw/main/releases/Speedometer-v1.3.0.apk) |

## Install

1. Tap a download link above on your phone, then open the file.
2. If Android asks, allow your browser or file manager to install unknown apps.
3. Tap **Install**.

Both APKs are signed. Play Protect may still say it doesn't know the developer, as it can for any app from outside the Play Store.

### Coming from MotoLog 1.1.0?

Version 2 installs as a separate app, so the old one won't update by itself:

1. In the old app, open **Settings** and tap **Full Backup (JSON)**.
2. Install version 2, add any vehicle to get started, then open **Settings** and tap **Restore From Backup**.
3. Check your records, then uninstall the old app.

Receipt photos and saved manuals aren't part of the old app's backup, so keep the old app if you still need them.

## MotoLog

Know what your bike drinks, what it needs next, and what each kilometre really costs.

<p align="center">
  <img src="docs/motolog.webp" alt="MotoLog: fuel dashboard, service schedule, ownership costs and tyre pressures" width="100%">
</p>

- ⛽ **Fuel:** log by odometer or trip distance. Partial and missed fills are handled, and past figures recalculate when you edit history.
- 📈 **Efficiency:** trend chart, best and worst fills, fuel-grade comparison and warnings when consumption jumps.
- 🔧 **Service:** reminders by distance and time, a service history, and a storage mode for winter.
- 🔔 **Documents:** insurance, emissions test, registration and licence, with a reminder 30 days, 7 days and 1 day before each runs out.
- 💰 **Cost:** fuel plus insurance, tax, tolls, parking and fines, as one true cost per kilometre. Charts by month and year, fuel prices over time, and your vehicles side by side.
- 🛞 **Tyres:** pressure log in PSI or bar, checked against the factory figures.
- 📷 **Receipt scan:** reads the numbers on your phone and lets you check them before saving. Needs Google Play services.
- 📱 **Quick access:** a home screen widget and a Quick Settings tile.
- 📦 **Your data:** Fuelio-compatible CSV import and export, a PDF service record, and a full backup in one file, photos and manuals included.

## Speedometer

A clean GPS speedometer that keeps recording with the screen off.

<p align="center">
  <img src="docs/speedometer.webp" alt="Speedometer: gauge, digital, map and trip detail screens" width="100%">
</p>

- 🏁 **Three views:** gauge, digital and live map.
- 🎯 **Your dial:** set the gauge to end at 100, 240 or anything from 10 to 500. The number keeps counting past it.
- 🛣️ **Trips:** distance, time, average and top speed, and height climbed, with the route on a map. Name them, and see totals for the week, month and year.
- ⏸️ **Auto-pause:** stops the trip's clock while you stand still. Off by default.
- 📤 **Your data:** share a trip as GPX or CSV, and back up every trip to one file.
- 🔔 **Speed alert:** a sound and a mark on the dial.
- 🪞 **Mirror mode:** reflects the right way round in your windscreen at night.
- 📐 **Any phone angle:** acceleration, braking and cornering are measured however the phone sits.
- 🧪 **Experimental, off by default:** keep a trip going through tunnels, and read engine RPM from sound. Tested on a computer so far, not on the road.
- 🪶 **Light:** no third-party libraries. It used about 17 MB of memory on the gauge and 24 MB on the map on an Android 16 emulator.

More in the [Speedometer README](speedometer/README.md).

## Privacy

Your records are stored on your phone. These features go online:

- **MotoLog:** looking up a station's name sends that spot's coordinates to Google. Receipt scanning uses Google's ML Kit: the photo is read on your phone, but Google may collect usage data.
- **Speedometer:** map images come from OpenStreetMap, whose servers can see which area you're viewing. Searching for a destination sends your search text and position to outside services. The engine sound option uses the microphone, and no audio is saved or sent.

MotoLog's app lock is a convenience, not encryption. It stays locked if your phone has no screen lock set up.

Neither app is included in Android's own backup, so nothing is copied to your Google account. Before changing phones, save a backup from each app and copy the files over:

- **MotoLog:** **Settings → Full Backup**. On the new phone, add any vehicle to get started, then tap **Restore From Backup**. This replaces everything in the app. Units, currency and other settings aren't included.
- **Speedometer:** **History → ⋮ → Back up all trips**. Restoring adds the trips that aren't there yet.

## Build it yourself

You need JDK 17 or later and the Android SDK (platform 35).

```bash
./gradlew :app:assembleDebug             # MotoLog
./gradlew :speedometer:assembleDebug     # Speedometer
./gradlew testDebugUnitTest              # all unit tests
```

To sign release builds, put a `keystore.properties` file in the project root for MotoLog, or in `speedometer/` for Speedometer:

```properties
storeFile=release.keystore
storePassword=...
keyAlias=...
keyPassword=...
```

| | MotoLog | Speedometer |
| --- | --- | --- |
| Screens | Jetpack Compose, Material 3 | Android views |
| Storage | Room | SQLite |
| Background work | WorkManager | Foreground service |
| Code | [`app/`](app/) | [`speedometer/`](speedometer/) |
