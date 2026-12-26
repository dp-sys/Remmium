# Progress

- [x] 1. Toolchain, skeleton, docs, APK
- [x] 2. Browser shell
- [x] 3. Media detection and selection
- [x] 4. Downloads and stream merging
- [x] 5. Ad and element blocking
- [x] 6. Privacy, permissions and library
- [x] 7. Settings, QR, dark content and backup
- [x] 8. Release

## Now
Remmium 1.1.2 (versionCode 11) compiled in debug and signed release variants. Four 192×192 rounded-corner launcher icon resources, icon 1 enabled by default, settings preview picker and backup support are implemented. Original source images retained and excluded from the APK. Release certificate matches 1.1.1; no native libraries.

- dist/Remmium-1.1.2-release.apk — 672,715 bytes
- dist/Remmium-1.1.2-debug.apk — 3,352,548 bytes

## Next
Install the signed 1.1.2 release over 1.1.1 and follow the launcher icon checklist in TESTING.md on-device.

## Known bugs
All device behaviour untested. No emulator, test scripts or automated feature tests were used.
Pre-document-start WebViews inject into the main document on page finish; WebViews without web messaging cannot offer the frame overlay.
Blob transfers require the source frame to remain open until chunk extraction finishes. Refresh link from page requires selecting refreshed media from the source page; inaccessible WebView headers can only be supplemented from the URL-scoped cookie manager and source-page context.
Platform muxer support depends on source codecs and containers; failed merges retain source files. Complex DASH periods/discontinuities and live timelines require phone verification.
Advanced filter syntax outside the supported ABP subset is skipped; cross-frame cosmetic and element selection are limited to the main document.
Private profile deletion can be deferred until process restart by WebView; cookies/storage are cleared on session end. Providers without multi-profile use a separate private window where a WebView directory suffix is supported. On the oldest providers, restricted incognito disables cookies, JavaScript and DOM storage, retains both tab sets, and restores normal cookie acceptance when switching. WebView cookie/cache/storage clearing is all-time; history supports time ranges.
English uses process locale, explicit navigation headers and document-start language hints; individual sites or the WebView network stack may select their own language. CSS darkening is a fallback and varies by site.
Extensionless media is detected from playback sources, response MIME or request probes; inaccessible manifests or opaque/unmapped MediaSource requests can be unavailable. Sizes are estimates when exact lengths are unavailable.
Private downloads are explicit persistent transfers and may retain request credentials until completion or deletion; completed records scrub credentials. Private source pages are not stored for refresh.
Image context menus support network images and small base64 data images; opaque blob-image URLs can be copied/shared as addresses but opening/saving them can require the original frame and is unavailable in the context menu. Media video blob extraction remains supported.
Custom SAF folders with inaccessible volume statistics preflight temporary storage only; provider storage-full errors pause transfers. Unknown media sizes use a minimum-space preflight. Partial history/backup imports do not alter categories absent from the file; system folder grants are device-local.
Launcher icon changes affect the launcher entry. Android launchers can cache or mask icons and system app-info screens can retain the application-level default icon. Existing pinned launcher shortcuts may need re-pinning after switching aliases.
