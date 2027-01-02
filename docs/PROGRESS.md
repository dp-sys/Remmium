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
1.4.1 (versionCode 33) centers the startup/switch profile grid in four columns with centered partial rows and aligned names, and improves manager, editor, PIN and menu spacing. Debug and signed release builds passed; release has no lib/ entries. Device layout remains untested.

- dist/Remmium-1.4.1-release.apk: 1,385,910 bytes (+828 vs 1.4.0).
- dist/Remmium-1.4.1-debug.apk: 4,184,542 bytes.

### Profile implementation
1.4.0 (versionCode 32) adds isolated browser profiles, startup chooser, PIN access, profile management and profile-aware menu, tab and transfer behavior. Main retains existing storage. Debug and signed release builds passed. Release has no lib/ entries and remains below 8 MB. Device behavior is untested.

- dist/Remmium-1.4.0-release.apk: 1,385,082 bytes (+15,728 vs main 1.3.2).
- dist/Remmium-1.4.0-debug.apk: 4,698,840 bytes (+547,450 vs main 1.3.2).

### Previous release
Remmium 1.3.2 (versionCode 31) adds Android permission denial guidance and App info access, home shortcut sorting (oldest first by default, newest first and custom drag order), movable element-blocking controls, long-press Menu refresh and a compact README inventory of menu, settings and browser features. The SQLite schema v3 migration preserves library records and adds a backed-up custom shortcut position.

- dist/Remmium-1.3.2-release.apk — 1,369,354 bytes
- dist/Remmium-1.3.2-debug.apk — 4,151,390 bytes

Debug and signed release builds succeeded. Release certificate matches 1.3.1, the APK contains no native libraries, and it is below the 8 MB target. Device behavior remains untested.

GitHub release tag: 1.3.2. Release asset: Remmium-1.3.2-release.apk (package com.remmium, versionName 1.3.2, versionCode 31).

## Next
Manually verify the 1.4.1 layout and 1.4.0 profile checklists in docs/TESTING.md using an upgrade from 1.3.2 and a fresh installation.

Install the signed 1.3.2 release and check repeated camera/notification denials, App info recovery, all shortcut sort modes and persistence, element controls top/bottom and Menu hold-to-refresh. Device testing belongs to the user.

## Known bugs
Profile switch cancels transfer jobs and restarts processes; transfers recover when that profile next opens. WebView may defer deletion of temporary in-process incognito profiles until that profile is opened again. Public downloaded files are retained during profile deletion. PIN lock uses activity background time, including extended visits to other activities. Profile lifecycle and isolation require phone verification.
User reported QR scanning silently closes after Android denies camera access repeatedly in 1.3.1. The 1.3.2 scanner shows permission recovery guidance whenever the request is denied, including suppressed prompts; retry the feature or grant the permission using App info. Site and download runtime denial paths also provide guidance. Device verification pending.
Live Google suggestions depend on Google's unofficial autocomplete endpoint. Local suggestions remain available if it is unavailable.
User reported resume incorrectly prompts for original link in 1.1.3. Read-only logs from the user's connected emulator showed native HTTP 403 followed by WebView HTTP 200 for the MP4; transfer completion remains unverified. No device feature tests or test scripts were run during development.
User reported excess web bottom space and embedded download HTTP 403 in 1.1.8. Screenshots and code indicate duplicated system insets; 1.1.9 handles them once. Device was disconnected for this report, so exact server response and specific embedded site are unknown. Request-context and streaming fallback corrections are built, with manual verification pending.
User reported normal and incognito tabs disappearing after switching apps in 1.2.0. Task recovery preserves tab metadata. 1.3.0 also restores normal WebView Back history when valid state is available. Android can still reclaim live page content, form inputs and playback position; private recovery remains scoped to the existing task. Device verification pending.
User reported the fixed video download icon covering player controls. 1.2.3 permits horizontal dragging in the WebView and native fullscreen with a tap/drag threshold. Device verification pending.
Pre-document-start WebViews inject into the main document on page finish; WebViews without web messaging cannot offer the frame overlay.
Blob and WebView-streamed transfers require a matching live source frame. HTTP 403 WebView fallback respects browser CORS and can be unavailable with older providers, closed pages or the separate legacy private process. Inaccessible WebView headers are supplemented from URL-scoped cookies and source-page context.
Progressive Resume/Retry attempts the retained URL; old temporary-only records may require reselecting the original file link via explicit Refresh. Validated range checkpoints and compatible legacy parts can resume; single-stream and WebView partials restart when no validator is available. Redirect logs redact query strings and token-like path components. The reported site was not fetched or tested during development.
Platform muxer support depends on source codecs and containers; failed merges retain source files. Complex DASH periods/discontinuities and live timelines require phone verification.
Advanced filter syntax outside the supported ABP subset is skipped; cross-frame cosmetic and element selection are limited to the main document.
Private profile deletion can be deferred until process restart by WebView; cookies/storage are cleared on session end. Providers without multi-profile use a separate private window where a WebView directory suffix is supported. On the oldest providers, restricted incognito disables cookies, JavaScript and DOM storage, retains both tab sets, and restores normal cookie acceptance when switching. WebView cookie/cache/storage clearing is all-time; history supports time ranges.
English uses process locale, explicit navigation headers and document-start language hints; individual sites or the WebView network stack may select their own language. User reports 1.1.7 inverted pixels on certain fullscreen videos; 1.1.8 replaces inversion with color-only recoloring and suspends darkening in fullscreen. `RemmiumTheme` logs page handling and native fallback without URLs. Site-authored styles, gradients, images and embedded frames may retain their own colors. Embedded players without accessible playback events can expose media via the manual Media action when requests are observed; no automatic icon for unconfirmed playback. Device verification pending.
Extensionless media is detected from playback sources, response MIME or request probes; inaccessible manifests or opaque/unmapped MediaSource requests can be unavailable. Sizes are estimates when exact lengths are unavailable.
Private downloads are explicit persistent transfers and may retain request credentials until completion or deletion; completed records scrub credentials. Private source pages are not stored for refresh.
Image context menus support network images and small base64 data images; opaque blob-image URLs can be copied/shared as addresses but opening/saving them can require the original frame and is unavailable in the context menu. Media video blob extraction remains supported.
Custom SAF folders with inaccessible volume statistics preflight temporary storage only; provider storage-full errors pause transfers. Unknown media sizes use a minimum-space preflight. Partial history/backup imports do not alter categories absent from the file; system folder grants are device-local.
Launcher icon changes affect the launcher entry. Android launchers can cache or mask icons and system app-info screens can retain the application-level default icon. Existing pinned launcher shortcuts may need re-pinning after switching aliases.
