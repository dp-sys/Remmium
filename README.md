# Remmium

Lightweight Android browser using the system WebView. Android 8.0 (API 26) and newer.

## Features

- Compact browser controls, restored tabs, start shortcuts, folders, history, light/dark/system themes, desktop mode and site settings.
- Private browsing, HTTPS-first navigation, permission prompts, file uploads, fullscreen video, QR scanning, search engines and versioned backups.
- EasyList and EasyPrivacy, custom filter URLs, cosmetic filters, manual element selection and popup/redirect blocking.
- Playing-video download control, HLS/DASH variants, audio/subtitle selection, progressive Range transfers, live recording, AES-128 HLS and platform remuxing.
- Persistent download queue, pause/resume, speed limit, Android background transfer notifications and MediaStore export.

DRM and YouTube downloading are unsupported. Provider-specific behaviour and media/container compatibility require real-device verification. See [testing](docs/TESTING.md) and [known limitations](docs/PROGRESS.md).

## Build

Install JDK 21 and the Android SDK (stable API 37.2). Set ANDROID_HOME or the SDK path in local.properties.

```powershell
.\gradlew.bat -q assembleDebug
.\gradlew.bat -q assembleRelease
```

On macOS/Linux, use `./gradlew` in place of `.\gradlew.bat`. The release uses local signing properties and a private keystore. Keep both backed up outside the repository. APKs from build milestones are copied into the git-ignored `dist/` directory.

Read [SPEC.md](SPEC.md), [AGENTS.md](AGENTS.md) and [progress](docs/PROGRESS.md) before contributing. Device testing is manual; compile locally before committing.
