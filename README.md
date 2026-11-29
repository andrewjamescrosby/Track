# Track

An Android app that records where you go and shows it on an OpenStreetMap map.

- **Start / Stop** a recording. It keeps going with the screen off or the app in the background; a notification shows while it runs.
- **Save** the track with a name when you stop, or discard it.
- **Choose how often** a position is recorded: from every second to every five minutes.
- **Saved tracks** are listed newest first. Tap one to see it drawn on the map with its distance, duration and number of points.
- Rename, delete, or **export as GPX** from the track's menu.

Tracks are stored on the phone only. The app needs the internet only to download map tiles.

## Installing

Every push builds an APK on GitHub: open the repository's **Actions** tab, pick the latest **Build** run, and download **track-apk**. Unzip it and open `app-debug.apk` on the phone (Android 8 or later). Android will ask you to allow installing from that source.

All builds are signed with the same key (`debug.keystore`, kept in this repository), so a newer build installs over an older one and keeps your tracks.

## Building and testing

```
./gradlew testDebugUnitTest          # distance and GPX tests, no device needed
./gradlew assembleDebug              # app/build/outputs/apk/debug/app-debug.apk
./gradlew connectedDebugAndroidTest  # records a track end to end; needs an emulator or phone
```

The workflow in `.github/workflows/build.yml` runs all three, the last on an emulator.

## How it is built

Kotlin, Android views, no Google Play Services. Positions come from the phone's GPS through `LocationManager` in a foreground service (`TrackingService`). Points go into SQLite (`TrackDb`) as they arrive, so a recording survives the app being killed: the next time the app opens it offers to save what was recorded. The map is [osmdroid](https://github.com/osmdroid/osmdroid) showing OpenStreetMap's standard tiles.

Map data © OpenStreetMap contributors.
