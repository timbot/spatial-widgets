# Spatial Widgets

Float any 1P or 3P Android app widget in **Android XR Home Space** — each in its own independent, resizeable spatial window.

Built and tested on **XReal Aura** (Android XR / Android 14, API 34).

## Why?

Android XR's Home Space lets you arrange 2D Android apps around your room, but its stock launcher does not natively host Android `AppWidget`s — even though `AppWidgetService` and all of your installed 1P/3P widget providers (Clock, Calendar, Gmail, Home Assistant, Spotify, Wyze, etc.) are already running on the device.

**Spatial Widgets** bridges that gap with a floating-first `AppWidgetHost`: every widget you add opens in its own standalone Home Space window so you can place glanceable live widgets anywhere around your workspace alongside your other apps.

## Features

- **Floating-first workflow:** Adding any 1P or 3P widget immediately opens it in an independent Android XR Home Space panel (`FLAG_ACTIVITY_NEW_DOCUMENT`).
- **Floating Widgets Manager:** Clean overview of all saved widgets with live **Floating / Closed** status, one-tap **Float / Focus / Close**, **Open All / Close All**, **Refresh**, **Configure**, and **Delete** controls.
- **Auto-restore with side-by-side fan-out:** Pinned widgets automatically reopen on launch via chained `FLAG_ACTIVITY_LAUNCH_ADJACENT` placement so they fan out instead of stacking, with an optional setting to hide the manager window once widgets open (reopen anytime from the app launcher or any widget's `•••` menu).
- **Remembers window size:** Resizing a floating widget dynamically updates responsive widget layouts (`updateAppWidgetSize`) and persists your preferred `width × height` for the next launch.
- **Optical see-through mode:** Defaults to pure black (`#000000`), which emits zero light on additive micro-OLED XR optics (such as XReal Aura) so only the widget floats in mid-air. The subtle top-right `•••` pill auto-fades after 3 seconds of idle and lets you cycle per-widget backdrops (*See-Through Black*, *Subtle Glass*, *Dark Slate*), refresh, configure, or jump back to the manager.
- **Searchable, app-grouped widget picker:** Browse installed widgets by app with icons, cell sizes, descriptions, and previews.
- **Reliable collection/list widgets & Force Refresh:** Creates fresh Activity-bound `AppWidgetHostView` instances per window, keeps `AppWidgetHost` listening across window focus changes, silently rebinds non-configurable widgets on cold start/refresh, and includes a one-click **Force Refresh (`⚡`)** button that wakes the provider app briefly in Home Space before rebinding and refocusing the widget.

## Requirements

- Android XR device running Android 14+ (API 34+) with `adb` enabled for sideloading
- JDK 17+ and Android SDK Platform 34 (`build-tools;34.0.0`, `platforms;android-34`)

## Build & Sideload

1. Create `local.properties` pointing to your Android SDK (ignored by git):
   ```properties
   sdk.dir=/path/to/Android/sdk
   ```
2. Build the debug APK and install over `adb`:
   ```bash
   ./gradlew assembleDebug
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
3. *(Optional, recommended)* Pre-grant widget bind permission so adding widgets skips the per-widget system confirmation prompt:
   ```bash
   adb shell appwidget grantbind --package com.xrwidgets.host --user 0
   ```

## Platform Notes (Android XR Home Space)

- **3D Window Positions:** In Android XR Home Space, 3D room poses `(x, y, z, rotation)` are owned exclusively by the system shell (`XrSystemUI`), so apps cannot read or restore exact 3D coordinates. `WidgetWindowActivity` sets `android:persistableMode="persistAcrossReboots"` so Android XR's own task persistence can keep open windows placed where supported.
- **Feature Flag Quirk:** Some Android XR builds omit `android.software.app_widgets` from `PackageManager` features even though `AppWidgetService` is active. Spatial Widgets intentionally does not require that `<uses-feature>` flag in its manifest.

## Project Structure

- `app/src/main/java/com/xrwidgets/host/XRWidgetApp.kt` — Application entry point owning the singleton `WidgetHostController`.
- `app/src/main/java/com/xrwidgets/host/host/WidgetHostController.kt` — `AppWidgetHost` wrapper, bind/configure orchestration, provider refresh nudges, and state management.
- `app/src/main/java/com/xrwidgets/host/MainActivity.kt` — Floating Widgets manager activity, bind/configure result handling, and staggered auto-restore.
- `app/src/main/java/com/xrwidgets/host/WidgetWindowActivity.kt` — Standalone single-widget Home Space window with debounced size persistence and compact floating controls.
- `app/src/main/java/com/xrwidgets/host/ui/` — Jetpack Compose UI (`FloatingManagerScreen`, `WidgetPickerDialog`, `WidgetHostViewBox`).
- `app/src/main/java/com/xrwidgets/host/model/` — Data models and JSON state persistence (`WidgetStore`).

## License

MIT — see [LICENSE](LICENSE).
