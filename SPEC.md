# Remmium: build specification and AI instructions

You are building **Remmium**, a lightweight Android browser on the system WebView, in this repo (`Remmium`). Build it fully and autonomously. **Use as few tokens as possible to develop fast, without dropping or weakening any feature.**

## 0. Work rules

- **Resume first.** If `docs/PROGRESS.md` exists, read it and `docs/CONTEXT.md`, then continue from "Next". Do not restart or redesign.
- Don't ask questions unless blocked (missing SDK, license acceptance, credentials, destructive action). Otherwise choose the simplest option and log it in `docs/DECISIONS.md`.
- Save tokens: search before reading, read only needed files, edit with patches, never reprint whole files, run Gradle with `-q`, show only error lines, keep replies under 10 lines.
- Keep files small (about 300 lines max), one responsibility each. No speculative abstractions.
- **I am the tester.** Don't write tests, test servers or test scripts, and don't try to test features. Only compile, and fix build errors.
- After each task: build and update docs. Commit and push after the user releases the current explicit no-commit/no-push hold. Never commit a broken build.
- No GitHub Actions or other CI. Build locally.
- Keep one next-patch version name and versionCode throughout an unreleased feature branch, based on the last published release. Change them only for a new release cycle after the user explicitly authorizes merging and publishing. Preserve compatibility with already-built branch APKs.

## 1. Handoff docs (mandatory, so any AI can continue)

Create in the first commit and keep current:

- `AGENTS.md`: "Read SPEC.md, docs/PROGRESS.md and docs/CONTEXT.md before working", plus build commands. `CLAUDE.md` contains only a pointer to it.
- `docs/CONTEXT.md`: architecture, module map (file to purpose), gotchas. Max 150 lines.
- `docs/PROGRESS.md`: milestone checklist, **Now**, **Next** (exact next step), known bugs.
- `docs/DECISIONS.md`: one line per decision with its reason.
- `docs/TESTING.md`: real-phone checklist. Each item is `untested`, `pass` or `fail`.

**Update docs often, not just at the end:** PROGRESS before and after every task and after any significant step or bug fix; CONTEXT, DECISIONS and TESTING as soon as something changes. Assume the session can stop at any moment. Keep updates short.

## 2. Environment and stack

- Windows, macOS or Linux (detect it), VS Code, JDK 21, Python 3.12. **No emulator.** I test on a real phone.
- First check for the Android SDK. If missing, set up the command-line tools and ask me to accept the licenses.
- Kotlin, Android Views with ViewBinding, coroutines, androidx.webkit, OkHttp, SQLite (SQLiteOpenHelper). ZXing for QR. Add other dependencies only if clearly needed, and log why.
- `minSdk 28` (Android 9.0). `compileSdk` and `targetSdk` = latest stable. Look up current stable versions of Android, AGP, Gradle, Kotlin and libraries; don't rely on memory.
- **No native `.so` libraries** (no FFmpeg), so one universal APK runs on every CPU architecture, 32 or 64 bit. Verify the APK has no `lib/` folder.
- WebView versions vary: guard every newer feature with `WebViewFeature.isFeatureSupported` and provide a fallback.
- Release build uses R8 and resource shrinking. Target APK under 8 MB. Keep keystores out of git.

## 3. UI

- Light, dark and follow-system themes with explicit white/charcoal colors, blue accent, purple incognito and red destructive actions. Rounded framework dialogs, shared icon rows and full-screen pages; no new UI dependencies. Settings has an About section showing developer Mariappan, a clickable https://github.com/dp-sys link and the installed release version.
- Settings → About → Update checks the installed version against the latest stable GitHub release tag. Auto check for update & notify has Daily (default, every app open), Once a week and Once a month. Weekly/monthly checks run on normal app open when due; entering incognito or leaving cancels checks. A new release shows a notification when permitted and a popup with Update (opens the update page) and Ignore today (suppresses automatic alerts until the next local calendar day). Manual Check for update remains available; Update now downloads the matching signed APK to public Downloads, launches the Android installer and retains the file with a permission notice if installation is unavailable. No scheduled updater job or background service.
- App icon setting with the 13 supplied PNG images in numeric order. Icon 1 is the default and the chosen launcher icon survives restart. Use optimized icon-sized resources with their aspect ratios and transparency preserved.
- Top: compact 28dp-minimum address bar with progress line, title and URL at rest, URL-only editing, vector security icon, reload/stop and start-page QR scan. It also searches. Default page zoom is configurable from 50–150% with reset to 100%.
- Apply safe-area and keyboard padding once at the native root. Dispatch zero for those handled inset types to WebView, including when they change; avoid site-specific layout fixes.
- Bottom: 34dp bar with vector Back, Forward, Home, Tabs (rounded count), Menu. Long-press the tab count to open a new tab in the current mode; swipe it left/right to select adjacent tabs in that mode. Menu is a compact rounded bottom sheet with configurable 1–3 rows and 3–5 columns (default 2×5), animated pages and page dots. A pencil opens persistent menu ordering. Default first page: Bookmarks, Bookmark page, Add shortcut, Downloads, History, Share, Share url qr, Copy link, Find, Scan QR. The current profile icon/name opens the full-screen profile switcher next to the pencil. Exit, Settings and Close are fixed in the footer. Ignore saved grid Settings entries.
- Exit closes the browser while preserving normal tab restoration and background downloads.
- Start page: selected Remmium icon, name, pill search field that clears after search and returning home, editable four-column circular shortcuts, bounded normal-only favicon cache and colored-letter fallback. Compact sort label/icon on the right below the search field: Old to new (default), New to old and Custom. Custom enables drag ordering on the grid with Done; new shortcuts append in oldest-first and custom modes. Edits preserve creation order and custom positions; backup both the sort setting and shortcut positions. Settings, downloads, bookmark folders and entries, history, filters and blocked elements use full-screen pages, and tabs use a segmented rounded sheet. Preserve all labels, actions and settings.
- Long-press Menu to refresh the current tab, including the start page.
- Bookmarks with folders, add to start page. Bookmark editor can also save a shortcut using the same name and URL.

## 4. Browser features

- Saved tabs contain URL, title and normal-only saved WebView Back state. Create WebViews, scripts and bridges only when a tab is selected. Fresh launch selects an existing unvisited blank tab or creates one when none exists (or uses that tab for an external intent), retaining prior tabs unloaded. A profile switch restores its selected normal tab. Reopen closed tab in menu and normal tab list restores the latest of ten normal tabs, including Back history. Clear browsing data clears saved states and the closed-tab list.
- Incognito and normal tab sets coexist with a mode switch, separate counts, a clear indicator and Close all incognito tabs. The tab sheet updates in place, with single-line ellipsized titles and URLs. Closing a tab or reaching the end of Back history selects the next or previous tab in that mode, opening a fresh tab when needed. The menu Incognito button toggles the entire private session. New tabs/links keep the current mode. Both modes can use suggestions from normal history, recent searches, bookmarks and shortcuts in the address and start-page search fields. No saved incognito history, searches, fresh-launch restore or form data. Set `IME_FLAG_NO_PERSONALIZED_LEARNING` on both search fields **and** on web page inputs (override `onCreateInputConnection`). Isolate cookies and storage with WebView multi-profile where supported; otherwise clear them safely without wiping the normal session, and document the limit. Closing the last incognito tab clears its previous session. Long-press Home to focus the address bar.
- Keep both tab sets and their selected tabs when backgrounded or rotated, including recovery of the existing recent-apps task after Android reclaims the activity or WebView renderer. Encrypt private recovery state with an Android Keystore key and restrict restoration to Android's saved task state. Closing the private session invalidates its recovery key. Normal tabs restore WebView state on selection and fall back to their saved URL if unavailable. Private recovery continues to use the existing task-only URL restoration.
- Optional device-local incognito lock, off by default. Use platform Android authentication (biometric and device credential on API 30+, screen lock on older versions). Lock after leaving private mode or backgrounding the app, hide the private page, protect the recent-apps preview and require authentication to enable or disable the lock. Preserve normal access and explicit private-session closing. Exclude the lock setting from backups.
- Clear browsing data by type and time range where WebView allows it.
- Search engine choice, including custom URL.
- Default browser support; open links and searches from other apps.
- Setting "Allow links to open other apps", **off by default**. When off, block `intent://` and custom schemes and show a short notice.
- Fullscreen video, file uploads, and camera, microphone and location prompts (per site, default deny until allowed). Retry denied Android runtime permissions when the feature is used again, and provide a visible App info > Permissions recovery action if Android denies or suppresses a prompt. Apply this to QR camera, site permissions, notifications and legacy storage. Notifications are optional for downloads and updates. Settings includes an App permissions entry.
- Popup and redirect blocker that still allows user-initiated navigation.
- HTTPS-first with fallback prompt. Never silently proceed past SSL errors.
- Per-site switches: ad blocking off, dark content off, desktop mode.
- Find in page, desktop mode, share, copy link, QR scanner (show the result before opening it). Long-press/right-click link and image context menus with new/background/incognito tabs, copy, share and download/save actions. Direct "Share url qr" menu item generates the current URL's black-on-white QR offline, disabled on the start page.
- Setting "Request sites in English", on by default: use en-US for `Accept-Language` and `navigator.languages`. No page translation. Sites that pick language by location may ignore this.
- Dark web content follows the selected browser theme by default, respecting authored themes, the global darkening toggle and the per-site opt-out. Show the dark web content checkbox only when Dark is selected. Recolor page text, backgrounds and borders without inverting rendered pixels; leave video, images, canvas and embedded content unfiltered. Suspend darkening during fullscreen; use native fallback only when page recoloring is unavailable and no video is active. Never apply darkening in light theme or darken sites that are already dark.
- Selective versioned JSON backup: Settings, Bookmarks, Shortcuts, Filter list URLs, Blocked elements, History (unchecked by default). Disable export with no selections. Restore only included categories, including legacy backups. Never include incognito data or cookies.
- Both search fields also show live Google query suggestions in normal and incognito. Independent Settings → General switches default to on for normal and off for incognito, preserving previously saved choices and including both in Settings backups. Use the existing HTTP dependency, a short typing delay and memory-only results; cancel pending requests on tab changes, focus loss, settings changes and backgrounding. Requests send the current search text without browser cookies or credentials. Never save private queries or reuse their suggestion results in another tab. Keep local suggestions available if online suggestions are disabled or fail.
- Settings → Privacy → Keep history for offers 30 days, 90 days (default), 1 year and Forever. Save normal history and recent searches on a background writer and prune them on startup, setting changes and backup restore. Existing installs choose a limit after seeing the 90-day removal notice before first cleanup. Keep other library records and downloads intact; index (kind, url) with a nondestructive database upgrade.

## 4a. Profiles

- Main retains existing storage and starts as default. Full-screen startup chooser with a centered, scrollable four-column grid, centered partial rows, aligned icons/names and add tile, and a checked-by-default Show at startup toggle at the bottom. External links use the chosen or default profile after PIN authentication.
- Create/edit names up to eight characters, color with hue/random controls or a private 128 px image from the picker. Optional matching four-digit PIN. Use salted PBKDF2, persistent exponential retry delay after five failures, relock after 60 seconds backgrounded and secure windows/recents.
- Settings manages profiles, default and chooser; PIN changes/removal require the old PIN. Removal requires confirmation and the profile or default PIN if configured. Main, active and default profiles cannot be removed.
- Profile-specific WebView suffix, prefs, databases, files, cache and task state; bootstrap in a separate lightweight chooser process and task, restart browser/private processes on switch, and keep the chooser available until browser startup succeeds. On unsupported WebView isolation or failure, show a clear message and prevent opening shared data. Cancel old jobs/notifications, restore selected tabs, close private sessions. Share URL-keyed filter files. Disable web autofill when multiple profiles exist; require supported WebView directory isolation.

## 5. Ad blocking

- Parse Adblock Plus/EasyList syntax: domain and path rules, exceptions, common options (third-party, resource type, domain=), cosmetic rules. Skip unsupported rules safely.
- Default lists: `https://easylist.to/easylist/easylist.txt`, `https://filters.adtidy.org/extension/ublock/filters/2.txt`, `https://filters.adtidy.org/extension/ublock/filters/11.txt`, `https://ublockorigin.github.io/uAssets/filters/filters.min.txt`. Migrate existing installs from EasyPrivacy, preserve custom lists and remove duplicates. User can add, toggle, update and remove filter URLs, including GitHub `.txt` links (convert `blob` URLs to raw).
- Fast indexed matching off the main thread with regex compilation on first match attempt, cached compiled form, manual updates and optional launch/periodic updates (off by default), keep the last good copy on failure. Rebuild the index only when filter data changes after the initial load. Download initial rules for new lists even when auto updates are disabled. Apply cosmetic styles when a page becomes visible and insert about 100 selectors per CSS rule, with individual fallback and duplicate-application protection.
- Intercept both page and service worker requests. Show a blocked count.
- Manual element blocker like Brave: "Block element" mode, tap to highlight, widen or narrow selection, preview, confirm. A three-line handle at the right of the controls moves the bar between top and bottom to expose obscured elements. Saved per site, with a list to undo.

## 6. Media grabber (most important, do it well)

On/off setting. When on:

- Show a **very small** download icon only on the most recently played video, including while paused. Move it on playback of a different video and remove it if the video or page disappears. It follows scroll, resize, rotation, iframes and fullscreen. Drag horizontally across the player to uncover its controls; tapping opens the media picker and dragging does not. Keep a touch area of at least 32dp and retain the chosen horizontal position per live tab, including switching between inline and fullscreen.
- Inject a document-start script into all frames, including cross-origin iframes, using `addDocumentStartJavaScript` and `addWebMessageListener`. Watch `play`/`playing`, new video elements, shadow DOM, `fetch`/XHR and MediaSource.
- Recover playback in inherited-origin embedded frames and monitor programmatic playback and real videos drawn into 2D/WebGL canvases. The manual Media action can offer detected request candidates if playback messages are unavailable; automatic icons still require confirmed video playback.
- Combine with native request sniffing in `shouldInterceptRequest` to detect HLS (`.m3u8`), DASH (`.mpd`), progressive MP4/WebM and audio, including URLs without extensions (probe the content type).
- MSE `blob:` URLs: map to the underlying manifest or media requests of that frame. Real Blob objects: stream out in chunks. If neither works, say so clearly.
- Reuse cookies, Referer, Origin, User-Agent and other captured headers. Never log them or include them in backups.
- Filter out ads, tiny clips and individual segments. Match media to the correct player.
- Tapping the icon opens a loading-first sheet. Show thumbnail, editable file name, **every available resolution** with codec and size, audio track picker, subtitles if present after validating available options. Exact size when known, otherwise an estimate from bitrate and duration marked `≈`, else "unknown". Show an error when all options fail.
- Page scripts are untrusted: validate every message, and never start a download without a tap in the native sheet.
- HLS: master and media playlists, byte ranges, fMP4, AES-128 with an openly served key, discontinuities. DASH: SegmentTemplate, SegmentList, SegmentBase, separate audio and video.
- Merge to MP4/WebM with Android or Media3 APIs without re-encoding. If merging fails, keep the usable source files and say why.
- Live streams: offer "Record" with a Stop button.
- **Out of scope:** DRM (Widevine, SAMPLE-AES) and YouTube downloading. Detect these and show "not supported". Never try to bypass DRM.

## 7. Download manager

- Multi-threaded Range downloads (1–16 threads, default 4) write directly into one temporary file with validated, durable per-range progress. Migrate compatible legacy part files on resume. If the probe or any range fails, stop all Range workers, remove range state and retry with a normal single-thread GET. Preserve the captured WebView User-Agent, cookies, Referer and Origin for both attempts; strip credentials on cross-origin redirects. Reject HTML error responses for media. Parallel segments for HLS/DASH.
- For progressive downloads, retain the original link and source page alongside the observed media URL. Every probe, part, retry and refresh starts at the original link with the source Referer and a scoped redirect-cookie jar. Log each redirect hop with query/token redaction and no credential values. Following a final HTTP 403, use the live source WebView fetch stream with bounded, acknowledged chunks.
- Preserve the captured Referer and Origin and the actual embedded frame; retain its frame page and containing page for normal transfers. Resolve relative manifest URLs against the final response URL, refresh URL-scoped request headers from the matching live WebView, and allow the same bounded browser fallback for stream manifests, segments and open AES-128 keys on HTTP 403. Share only response cookies with their domain/path scope across stream requests. Explicit regional restriction errors are reported accurately.
- Setting for simultaneous downloads (0 = Unlimited, or 1–10, default 3) with a queue. Raising the limit starts queued downloads.
- Global speed limiter (off by default).
- Pause, resume, retry with backoff for transient stream failures, cancel. State survives app restart. Verify the file hasn't changed before resuming. After the progressive single-thread fallback fails, show its actual HTTP status/error with Retry and Refresh link from page. Label expiry only when the server explicitly indicates it. Pause instead of retrying if offline or out of storage.
- Resume and Retry attempt the retained URL even for old temporary-only records. Original-link recovery or reselection is triggered by the explicit Refresh link from page action. Retain validated range checkpoints and verify every range before publishing; restart single-stream partials when they cannot be validated.
- Background downloading with progress notifications. Use user-initiated data transfer jobs on Android 14+ and a foreground service below that. Request notification permission on 13+.
- Default download folder is Downloads; user can change it via the system folder picker. MediaStore on Android 10+, legacy storage permission on Android 9, and SAF for a custom destination. Sanitize file names, preflight free space once and show required/available if insufficient; pause with a notice on storage-full errors.
- Also handles normal file downloads with cookies and headers.
- Downloads screen: live speed, downloaded/total size, progress bar, inline pause/resume/record-stop, pause all/resume all and existing open, share, rename, retry, refresh and delete actions. Retain the selected media size as an approximate total when the transfer lacks an exact length; completed transfers show the actual output size. Private completed downloads retain the actual file without a download history record; incomplete private tasks are visible only to the originating session. Closing the session hides its records and removes terminal records; active explicit transfers may finish in the background without leaving history.

## 8. Build and APK delivery

- Build locally with the Gradle wrapper. After every milestone, copy the installable APK to `dist/Remmium-<version>-<debug|release>.apk` (ignored by git) and tell me its path.
- Sign the release APK with a local keystore kept out of git; tell me to back it up. Once the user authorizes merge and publication, merge the completed branch without force pushing, create the matching GitHub release tag and attach the signed APK with release notes. Update the project website on gh-pages when requested.
- Upgrades retain the existing applicationId and signing key, increase versionCode, and preserve databases, settings and data.
- A successful build is not proof a feature works. Keep device behaviour `untested` in `docs/TESTING.md` until I report it. When I report a bug, log it, fix it and give me a new APK.

## 9. Milestones (in order)

1. Toolchain check, project skeleton, docs, installable APK.
2. Browser shell: UI, themes, tabs, navigation.
3. Media detection, overlay and quality sheet.
4. Download manager, then HLS/DASH download and merge.
5. Ad blocking, element blocker, popup blocker.
6. Incognito, permissions, history, bookmarks, start page.
7. Remaining settings, QR, dark content, backup.
8. Hardening: edge cases, APK size, README, release build.

After each milestone, give me the APK path and a short list of what to test, then continue without waiting.

**Done** means every item above is implemented, the release APK builds and is in `dist/`, docs are current, and anything unfinished or untested is listed honestly.
