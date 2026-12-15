# Track

An Android app that records where you go and shows it on an OpenStreetMap map.

- **Start / Stop** a recording. It keeps going with the screen off or the app in the background; a notification shows while it runs.
- **Pause / Resume** a recording, from the app or the notification. While paused, GPS is off, so a pause costs no battery. Paused time is left out of the track's duration, and the map doesn't draw a line across the pause or count it in the distance.
- **Save** the track with a name when you stop, or discard it.
- **Choose how often** a position is recorded: from every second to every five minutes.
- **Saved tracks** are listed newest first. Tap one to see it drawn on the map with its distance, duration and number of points.
- Each saved track shows a **timeline**: where you stopped, for how long, and the journeys in between (walk, cycle or drive, judged by speed). Tap a row to see it on the map.
- **Names for stops**, if you allow it: the app asks OpenStreetMap what is at each stop, such as a shop, café, gallery or an address, and shows the likeliest with the next two as alternatives.
- **Play back** a saved track: a marker travels the route in its recorded time, speeded up (1× to 600×; it starts at a speed that plays the whole track in about a minute). Drag the slider to jump to any moment. Paused time is skipped. The screen stays on while it plays. The readout under the slider shows the time, distance so far, speed and direction of travel.
- **Speed and direction** are recorded with every point, as the GPS reports them, and shown while recording ("40 km/h · N 0°"). Each journey in the timeline shows its average speed. GPX exports carry them as `<speed>` (m/s) and `<course>` (degrees) in each point's `<extensions>`.
- **Kilometres or miles**, from the main screen's menu: distances in metres or yards when short, speeds in km/h or mph.
- Rename, delete, or **export as GPX** from the track's menu.

Tracks are stored on the phone only. The app uses the internet to download map tiles and, if you agree, to look up stops. That sends each stop's position, and nothing else, to OpenStreetMap's Overpass and Nominatim services, and to Komoot's Photon (a search service built on OpenStreetMap) when Overpass is down. Answers are kept on the phone, so a place is asked about once. The first time a track has stops, the app asks; you can change it later from the track's menu.

### How stops are found

A stop is somewhere you stayed within 75 m for five minutes or more. When GPS goes quiet for a while, usually because you went indoors, the app assumes you stayed until just long enough before the next fix to have walked to it. Fixes reported as worse than 100 m are ignored when finding stops. This works best with a recording interval of a minute or less. The rules are in `Timeline.kt` and the tests that hold them in `TimelineTest.kt`.

## Installing

Every push builds an APK on GitHub: open the repository's **Actions** tab, pick the latest **Build** run, and download **track-N**, where N is the build number. Unzip it and open `track-N.apk` on the phone (Android 8 or later). Android will ask you to allow installing from that source. The main screen shows the version installed: build N is version 0.1.N.

All builds are signed with the same key (`debug.keystore`, kept in this repository), so a newer build installs over an older one and keeps your tracks.

## Building and testing

```
./gradlew testDebugUnitTest          # distance, GPX, stops and place tests; no device needed
./gradlew assembleDebug              # app/build/outputs/apk/debug/app-debug.apk
./gradlew connectedDebugAndroidTest  # records a track end to end; needs an emulator or phone
```

The workflow in `.github/workflows/build.yml` runs all three, the last on an emulator.

## How it is built

Kotlin, Android views, no Google Play Services. Positions come from the phone's GPS through `LocationManager` in a foreground service (`TrackingService`). Points go into SQLite (`TrackDb`) as they arrive, so a recording survives the app being killed: the next time the app opens it offers to save what was recorded. The map is [osmdroid](https://github.com/osmdroid/osmdroid) showing OpenStreetMap's standard tiles.

Map data © OpenStreetMap contributors.
