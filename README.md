# Remmium

Lightweight Android browser using the system WebView. Android 8.0 (API 26) and newer.

## Features

- Compact vector browser controls, a swipe-paged menu, segmented tab sheet, circular start shortcuts, folders, history and full-screen management pages. Light/dark/system themes with matching web darkening, four selectable rounded-corner launcher icons, desktop mode and site settings. Settings includes About with the release version and developer link.
- Normal and incognito tab sets, link/image context menus, HTTPS-first navigation, permissions, uploads, fullscreen video, QR scan/share, search engines and selective versioned backups with optional history.
- EasyList, AdGuard filters 2 and 11 and uBlock Origin filters, custom lists, cosmetic filters, manual element selection and popup/redirect blocking.
- Last-played video download control retained during pause, HLS/DASH variants, audio/subtitle selection, progressive Range transfers, live recording, AES-128 HLS and platform remuxing.
- Persistent download queue, unlimited or capped concurrency, original-link/cookie-aware redirects, Range-to-single and live-WebView streaming fallback, actual HTTP errors, pause/resume, speed limit, background transfer notifications, selectable folders and offline/storage-full handling.

DRM and YouTube downloading are unsupported. Provider-specific behaviour and media/container compatibility require real-device verification. See [testing](docs/TESTING.md) and [known limitations](docs/PROGRESS.md).

## Build

Install JDK 21 and the Android SDK (stable API 37.2). Set ANDROID_HOME or the SDK path in local.properties.

```powershell
.\gradlew.bat -q assembleDebug
.\gradlew.bat -q assembleRelease
```

On macOS/Linux, use `./gradlew` in place of `.\gradlew.bat`. The release uses local signing properties and a private keystore. Keep both backed up outside the repository. APKs from build milestones are copied into the git-ignored `dist/` directory.

Read [SPEC.md](SPEC.md), [AGENTS.md](AGENTS.md) and [progress](docs/PROGRESS.md) before contributing. Device testing is manual; compile locally before committing.
