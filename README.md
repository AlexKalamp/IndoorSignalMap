# Indoor Mobile Signal Map

An Android app that reads live mobile signal strength and builds an indoor signal heatmap on a floor plan.

Tap anywhere on a floor plan to record the signal at that spot. Each measurement is saved, and the map colours the area by signal quality, so weak and strong spots are easy to see at a glance.

Built as a 7th-semester university project (Mobile and Satellite Communications, Hellenic Mediterranean University).

## What it does

- **Live signal reading** — shows current signal strength in dBm and network type (e.g. 4G / 5G) via `TelephonyManager`, with a colour-coded quality indicator.
- **Tap to measure** — tap the floor plan to record a measurement at that exact spot.
- **Heatmap or markers** — switch between a radial heatmap view and individual measurement markers, with zoom and pan.
- **Three floors** — ground, 1st and 2nd floor, each with its own floor plan and saved measurements.
- **Custom floor plans** — upload your own floor-plan image per floor, or use the built-in generated plan.
- **Saved measurements** — measurements are stored locally with Room, per floor.
- **Demo mode** — add 9 sample measurements across the full dBm range (-48 to -118 dBm) to see the whole colour scale at once.
- **Simulated signal** — test mode with a slider from -125 to -40 dBm, used automatically when there is no SIM or no permission.
- **Export** — export all measurements as CSV or JSON.
- **Undo / clear** — remove the last measurement, or clear one floor or all floors.

## Tech stack

- Kotlin, Android SDK 34 (min SDK 26), Java 17
- AndroidX, Material Components
- Room (local database), Kotlin Coroutines
- `TelephonyManager` for live cellular signal readings

## Permissions

The app asks for location (`ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION`) and phone state (`READ_PHONE_STATE`), which Android requires to read cellular signal strength. Without them, it falls back to simulated dBm test mode.

## Build and run

### Local (Android Studio)

1. Open `IndoorSignalMap/` in Android Studio.
2. Let Gradle sync, then run on a physical Android device or an emulator.
3. Grant location and phone permissions when asked.
4. Tap the floor plan to record measurements, or use Demo Fill to see sample data.

A physical device with a SIM gives live readings. On an emulator, or without a SIM, use the simulated dBm slider.

### On-demand APK build (GitHub Actions)

You can build an installable APK on demand via `.github/workflows/build-apk.yml`:

- **GitHub UI:** Go to **Actions → Build Android APK → Run workflow**, choose `debug`, `release`, or `both`, and optionally toggle **Publish GitHub Release**.
- **GitHub CLI:**
  ```bash
  gh workflow run build-apk.yml -f build_type=debug
  # Or also create a GitHub Release with the APK attached:
  gh workflow run build-apk.yml -f build_type=debug -f create_release=true
  ```

## Project structure

```
.github/workflows/
  build-apk.yml                  # On-demand Android APK build workflow
docs/
  ΑΝΑΦΟΡΑ_ΕΡΓΑΣΙΑΣ.docx          # Greek-language project report
  project 1 - indoor mobile signal map.docx  # Assignment specification
IndoorSignalMap/                 # Android Studio project
  app/src/main/java/gr/uni/kinites/indoorsignalmap/
    MainActivity.kt              # Main screen: signal banner, floors, heatmap
    data/                        # Room database and measurement entities
    ui/                          # Heatmap floor-plan view
    util/                        # Signal reader, colour mapping, export, floor plans
```
