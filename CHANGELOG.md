# Changelog

All notable changes to UltimateOsmo. Format based on [Keep a Changelog](https://keepachangelog.com/); versions follow [SemVer](https://semver.org/).

## [Unreleased]

### Removed
- The old View-based interface (MainActivity, MediaPreviewActivity) and the resources only it used.

### Changed
- Build toolchain: AGP 9.5, Gradle 9.9, Kotlin 2.5, compileSdk 37.1.

### Added
- Fork of Osmosis 1.6.1-rc1 (upstream commit 0de3bfc) as `com.qtekfun.ultimateosmo`.
- Version derived from `appVersion`, release signing from environment variables, CI and release workflows.
- New interface in Jetpack Compose and Material 3, with dynamic color and light and dark themes.
- Cameras screen: one card per camera, connect button, pull to refresh, menu for GPS sync and forgetting a camera.
- Connection as steps (Bluetooth, pairing, camera Wi‑Fi, reading content) with an error card and its action for each failure; "network blocked" opens the app settings (GrapheneOS Network permission).
- Gallery: grid with day headers, filters (all, photos, videos, favorites), downloaded and queued badges, selection by long press, drag or whole day, favorite and delete in bulk, older media loaded while scrolling.
- Background downloads: a batch keeps going after leaving the app, with a progress notification (pause, resume, cancel) and a summary when it ends.
- Downloads sheet: per-file and total progress, speed, pause, resume, cancel, retry and a summary; waits for the camera Wi‑Fi to come back.
- Viewer: swipe between items, pinch and double-tap zoom, video playback with highlights, trim, frame capture, burst frames, RAW or WAV companion offer, details, share and edit of the saved copy.
- RTMP livestream from a camera card: form with network, address, resolution, bitrate and stabilization; banner with progress, battery and stop.
- Camera cards show the last known battery and storage.
- All upstream adb test hooks work in the new interface.
- Material 3 Expressive: expressive motion, shape-morphing loading indicator, connected theme buttons, floating toolbar for selected media, secure password fields.
- Drone pairing shows where the power button is, blinking; the Osmo Nano shows voltage, current and dock state.
- Settings: theme, dynamic colors, save and share logs, downloads folder, about and credits.
