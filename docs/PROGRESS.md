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
Remmium 1.2.2 (versionCode 21) compiled in debug and signed release variants. It adds optional device-local Android biometric/screen-credential incognito locking and opt-in filter refresh, disabled by default. The full 1.1.8–1.2.1 work is included, including video/request fixes, compact controls, customizable menu, private downloads, live transfer progress, default zoom and recent-apps tab recovery. README provides end-user instructions. The user authorized merging `ui-redesign` into an up-to-date `main` and pushing `main`, retaining the UI branch. ApplicationId, release signing key and database schemas remain unchanged; no added dependency or native library.

- dist/Remmium-1.2.2-release.apk — 765,666 bytes
- dist/Remmium-1.2.2-debug.apk — 3,939,703 bytes

README includes the clickable APK download banner, latest-release link and a four-column HTML table using the original screenshots.

## Next
Install signed 1.2.2 over the installed version. Verify private lock authentication, lock/unlock across backgrounding and mode changes, secure Recents preview, filter defaults and manual updates using the 1.2.2 checklist, then remaining prior checks in TESTING.md. Device testing belongs to the user.

## Known bugs
User reported resume incorrectly prompts for original link in 1.1.3. Read-only logs from the user's connected emulator showed native HTTP 403 followed by WebView HTTP 200 for the MP4; transfer completion remains unverified. No device feature tests or test scripts were run during development.
User reported excess web bottom space and embedded download HTTP 403 in 1.1.8. Screenshots and code indicate duplicated system insets; 1.1.9 handles them once. Device was disconnected for this report, so exact server response and specific embedded site are unknown. Request-context and streaming fallback corrections are built, with manual verification pending.
User reported normal and incognito tabs disappearing after switching apps in 1.2.0. The renderer callback previously closed tabs and activity destruction ended private sessions. 1.2.1 preserves task recovery and restores reclaimed URLs. Android can still reclaim live page content, form inputs, playback position and navigation history; if the system removes the task or its saved state, private tabs start fresh. Device verification pending.
Pre-document-start WebViews inject into the main document on page finish; WebViews without web messaging cannot offer the frame overlay.
Blob and WebView-streamed transfers require a matching live source frame. HTTP 403 WebView fallback respects browser CORS and can be unavailable with older providers, closed pages or the separate legacy private process. Inaccessible WebView headers are supplemented from URL-scoped cookies and source-page context.
Progressive Resume/Retry attempts the retained URL; old temporary-only records may require reselecting the original file link via explicit Refresh. Validated Range parts can resume; single-stream and WebView partials restart when no validator is available. Redirect logs redact query strings and token-like path components. The reported site was not fetched or tested during development.
Platform muxer support depends on source codecs and containers; failed merges retain source files. Complex DASH periods/discontinuities and live timelines require phone verification.
Advanced filter syntax outside the supported ABP subset is skipped; cross-frame cosmetic and element selection are limited to the main document.
Private profile deletion can be deferred until process restart by WebView; cookies/storage are cleared on session end. Providers without multi-profile use a separate private window where a WebView directory suffix is supported. On the oldest providers, restricted incognito disables cookies, JavaScript and DOM storage, retains both tab sets, and restores normal cookie acceptance when switching. WebView cookie/cache/storage clearing is all-time; history supports time ranges.
English uses process locale, explicit navigation headers and document-start language hints; individual sites or the WebView network stack may select their own language. User reports 1.1.7 inverted pixels on certain fullscreen videos; 1.1.8 replaces inversion with color-only recoloring and suspends darkening in fullscreen. `RemmiumTheme` logs page handling and native fallback without URLs. Site-authored styles, gradients, images and embedded frames may retain their own colors. Embedded players without accessible playback events can expose media via the manual Media action when requests are observed; no automatic icon for unconfirmed playback. Device verification pending.
Extensionless media is detected from playback sources, response MIME or request probes; inaccessible manifests or opaque/unmapped MediaSource requests can be unavailable. Sizes are estimates when exact lengths are unavailable.
Private downloads are explicit persistent transfers and may retain request credentials until completion or deletion; completed records scrub credentials. Private source pages are not stored for refresh.
Image context menus support network images and small base64 data images; opaque blob-image URLs can be copied/shared as addresses but opening/saving them can require the original frame and is unavailable in the context menu. Media video blob extraction remains supported.
Custom SAF folders with inaccessible volume statistics preflight temporary storage only; provider storage-full errors pause transfers. Unknown media sizes use a minimum-space preflight. Partial history/backup imports do not alter categories absent from the file; system folder grants are device-local.
Launcher icon changes affect the launcher entry. Android launchers can cache or mask icons and system app-info screens can retain the application-level default icon. Existing pinned launcher shortcuts may need re-pinning after switching aliases.
