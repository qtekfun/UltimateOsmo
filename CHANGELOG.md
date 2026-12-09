# Changelog

All notable changes to UltimateOsmo. Format based on [Keep a Changelog](https://keepachangelog.com/); versions follow [SemVer](https://semver.org/).

## [Unreleased]

### Added
- Fork of Osmosis 1.6.1-rc1 (upstream commit 0de3bfc) as `com.qtekfun.ultimateosmo`.
- Version derived from `appVersion`, release signing from environment variables, CI and release workflows.
- New interface in Jetpack Compose and Material 3, with dynamic color and light and dark themes.
- Cameras screen: one card per camera, connect button, pull to refresh, menu for GPS sync and forgetting a camera.
- Connection as steps (Bluetooth, pairing, camera Wi‑Fi, reading content) with an error card and its action for each failure; "network blocked" opens the app settings (GrapheneOS Network permission).
- Settings: theme, colors from wallpaper, save and share logs, downloads folder, about and credits.
