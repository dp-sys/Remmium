# Real-phone checklist

All items remain untested until the user reports a result. Builds and APK inspection are not device-behaviour tests.

## Browser shell
- Install and launch on Android 9+ — untested
- Thin address bar, progress, secure status, reload/stop and back/forward — untested
- URL entry, chosen search engine and custom search URL — untested
- New/close/switch tabs and restoration across restart — untested
- Light, dark, follow-system themes; rotation and fullscreen video — untested
- Home shortcuts add, edit, remove; bookmark folders and add to start page — untested
- Default-browser links and web search from other apps — untested
- External links disabled by default; opt-in custom schemes — untested
- HTTPS-first and HTTP fallback confirmation; SSL errors blocked — untested
- Desktop mode, per-site overrides, find, share and copy — untested
- Camera, microphone and location site prompts; denied by default — untested
- File chooser upload, single and multiple files — untested
- English language preference, dark content and existing dark websites — untested
- QR scanner: tap preview to refocus on a small QR code; result dialog Cancel, Copy to clipboard, and Open — untested

## Private browsing and data
- Private session cookies/storage isolated from signed-in normal session — untested
- Close private tabs, restart and confirm no private restore/history/suggestions — untested
- Private URL and page inputs use no-personalized-learning IME flag — untested
- Older WebView fallback without normal cookies/storage deletion — untested
- Clear history by range and cookies/cache/storage/forms by type — untested
- Backup exported as one versioned file, import validation and restore — untested

## Media
- Small overlay on last-played video only, including pause, switching players, removal, scroll, orientation and fullscreen — untested
- Cross-origin iframe, shadow DOM and dynamically inserted video detection — untested
- Progressive files, HLS, DASH, extensionless MIME and MSE mapping — untested
- Real Blob extraction and unavailable Blob/MSE notice — untested
- Thumbnail, editable name, quality list, codec and size/estimate — untested
- Separate audio and subtitle tracks, ad/segment filtering and correct player match — untested
- DRM/SAMPLE-AES and YouTube unsupported notice — untested
- No transfer before native confirmation — untested

## Transfers
- Normal file downloads with cookies and request headers — untested
- Range 1–16 threads, non-Range fallback, global speed limit — untested
- Queue concurrency (0 = Unlimited, 1–10), raising the limit with queued jobs, pause/resume/cancel, retry and restart — untested
- Changed remote validators and expired-link refresh — untested
- Background progress notification on Android 14+ and Android 8–13 — untested
- MediaStore export and Android 8–9 storage permission — untested
- Open, share, rename and delete finished files — untested
- HLS master/media, byte ranges, fMP4, AES-128 and discontinuities — untested
- DASH SegmentTemplate/Timeline, SegmentList, SegmentBase/SIDX and separate tracks — untested
- Live recording and stop, MP4/WebM muxing, usable source files on failure — untested

## Blocking and release
- EasyList, AdGuard 2/11 and uBlock Origin updates; migrate an existing EasyPrivacy/custom-list install, dedupe, add GitHub raw URL, toggle/remove; failed update retains cache — untested
- Domain/path rules, third-party/resource/domain options, exceptions and cosmetic rules — untested
- Page and service-worker traffic; blocked count — untested
- Manual block selection, widen/narrow, preview, confirm and undo — untested
- Popup and automatic redirects blocked, user navigation allowed — untested
- Signed release installation and upgrade with same key — untested

## 1.1.0 upgrade checks
- Upgrade over signed 1.0.0 without uninstalling; existing settings, library, history, normal tabs and downloads survive — untested
- Play and pause video A, play video B in another iframe, confirm only B has icon; remove B and navigate away; test fullscreen and paused fullscreen — untested
- Set simultaneous limit 1, queue multiple files, raise to 3 then 0 and confirm jobs start — untested
- Selective backup: defaults all except History, deselect all disables Export, inspect JSON, restore a single category, include history and import old v1 file — untested
- Default filter migration keeps custom lists, removes EasyPrivacy and enables the three new URLs — untested
- Long press/right click text links and images; verify foreground/background/incognito opens, link text/address, sharing and downloads — untested
- Normal/Incognito mode switch, counts, new tabs and links retain mode, close last/all, private cookies cleared without affecting normal login and no private history after restart — untested
- Direct Share url qr button: disabled on home, black/white QR in both themes, URL displayed, long URL notice — untested
- Choose a custom SAF folder and reset to Downloads; file open/share/rename/delete; insufficient-space required/available warning, storage-full pause/resume — untested

## 1.1.1 reported download fix
- Play and download the reported example: https://file-examples.com/storage/fe094505d16b2fa44a337cd/2017/04/file_example_MP4_1920_18MG.mp4 — untested
- If a Range probe/part fails, verify normal single-thread restart, cleared partial parts and no intermediate error — untested
- Verify playback-dependent cookies/Referer/Origin/User-Agent; cross-origin redirects do not send source credentials — untested
- Reject an HTML response on a video URL, and show actual final HTTP status (e.g. 403 Forbidden) with Retry and Refresh link from page; expiry only when explicitly indicated — untested
- Disconnect internet or fill storage during transfer; verify paused state and manual resume, with no repeated attempts — untested

## 1.1.2 launcher icons
- Upgrade from signed 1.1.1 and confirm icon 1 is the default, the artwork stays rounded and normal browser links still open — untested
- Settings → App icon: preview and select each of the four images, verify one launcher entry and the selected icon after restart — untested
- Export Settings backup with a non-default icon and restore it; confirm older backups without icon choice preserve the current selection — untested

## 1.1.3 redirected MOV and WebView fallback
- Open https://file-examples.com/index.php/sample-video-files/sample-mov-files-download/ and download https://file-examples.com/wp-content/storage/2018/04/file_example_MOV_1920_2_2MB.mov — untested
- Inspect `adb logcat -s RemmiumTransfer:I` for redacted original → temporary redirect hops, actual HTTP statuses and no Cookie/Set-Cookie values — untested
- Verify each Range probe/part, single fallback, Retry and Refresh link from page starts at the original public URL even when the redirect token changes — untested
- Verify fresh redirect cookies stay within their scope and the original page is the Referer — untested
- If single GET returns 403 while the source page is open, verify WebView fallback streams the complete playable file, respects pause/cancel and rejects HTML — untested
- On an old task with only a temporary URL, refresh the source page and recover/reselect the original link — untested
- Exit is the last menu-grid item; normal tabs restore, private tabs close, existing background transfers continue — untested

## 1.1.4 pause and resume fix
- 1.1.3: user reports pause then Resume prompts for original link selection — fail
- Upgrade to 1.1.4, resume the existing paused temporary-URL download and verify it attempts the saved URL directly, including WebView fallback — untested
- Pause/resume a Range-capable download; verify validated parts are retained, and Retry attempts the saved link after failure. Explicit Refresh can still recover an original URL — untested

## 1.1.5 themes and About
- 1.1.4: user reports light content in dark browser theme and vice versa — fail
- Switch Light, Dark and Follow system with system theme both light and dark; reload and open new tabs, including incognito. Confirm ordinary light pages are darkened only in dark mode, authored dark sites remain readable, and the global/per-site opt-outs work — untested
- Settings > About shows Mariappan and 1.1.5, and the GitHub URL opens in a tab in the current mode — untested

## 1.1.6 theme retry
- 1.1.5: user reports the same inverse web theme issue — fail
- Settings > Theme: the Dark web content checkbox appears immediately on selecting Dark, disappears on Light/Follow system, retains its value, and controls darkening after Save — untested
- Verify a light page (including a page opting out of native darkening) becomes dark in Dark mode, then returns to light in Light mode. Verify image/video colors, already-dark sites, native authored themes, and per-site opt-out — untested
- Check on Chrome WebView 124 and a recent WebView, including navigation, reload, normal/incognito tabs and Follow system — untested
- If darkening still fails, inspect `adb logcat -s RemmiumTheme:D` for page handling and native fallback status — untested

## 1.1.7 UI restyle
- Upgrade signed 1.1.6 to 1.1.7, retain settings, tabs, library and downloads; check white light/charcoal dark and Android 8 compatibility — untested
- Main vector controls, progress, start-page QR, selected app icon, search, four-column shortcuts, fallback letters and normal-only cached favicons; long-press Edit/Remove and add shortcut — untested
- Swipe both menu pages, tap page dots, verify all 20 grid actions, Exit/Close footer and disabled Share url qr at home; verify both tab modes/counts, select/new/close/close all and separate-window fallback — untested
- Settings sections/switches, Dark-only option, custom search, validation, Save/Cancel/system Back, all action rows and About — untested
- Full-screen Downloads live progress and every state-dependent action, Bookmarks folders/entries, History Clear, Filters toggle/remove/add/update, Blocked elements undo and empty screens — untested
- Context menu link/image actions, media quality/audio/subtitles/download/record/cancel, element picker controls, Find previous/next/close, QR scan result and QR preview with black-on-white margin — untested
- Large fonts, narrow landscape, keyboard, system Back, rotation and cutout insets for pages, sheets, dialog forms and scanner — untested

## 1.1.8 video colors and compact navigation
- 1.1.7: user reports negative-looking fullscreen video and missing embedded media overlay on some sites — fail
- Dark theme with inline/fullscreen video, cross-origin and inherited-origin iframes, hidden video rendered into canvas/WebGL, pause/resume and exit fullscreen; verify normal video colors and dark page restoration — untested
- Play different videos and confirm only the latest gets its icon; check Media menu fallback on a page with network media but no player event, DRM/YouTube restrictions and no automatic icon on unplayed media — untested
- Check 28dp-minimum address bar, 34dp bottom bar, reduced menu tiles, unchanged actions, normal/purple incognito icon color and opening/closing/swipe transitions — untested
- Search from homepage, go back/home/new tab and verify empty center search. Tap tab count, long press for new same-mode tab, swipe left/right and verify adjacent same-mode selection/animation — untested
- Pencil menu order: move via drag/arrows, Save, restart, swipe pages, cancel edits, export/restore Settings and ensure all actions plus Exit/Close remain — untested

## 1.1.9 insets and embedded downloads
- 1.1.8: user supplied screenshots showing excess space below a website bottom navigation bar and reported embedded downloads returning HTTP 403 — fail
- Compare websites with fixed bottom navigation and CSS safe-area padding; check gesture/three-button system navigation, landscape/cutouts, keyboard and fullscreen exit. No duplicate bottom area — untested
- Play and download a permitted cross-origin embedded progressive video, HLS or DASH stream. Verify original/frame/top source context, actual captured Referer/Origin, URL-scoped cookies, manifest redirects and segment downloads. Region-restricted servers should show the actual restriction — untested
- On a permitted stream where native GET receives 403, verify live-frame fallback handles manifest, segment and open AES-128 key, strict byte ranges, pause/resume and closed source page. Check `adb logcat -s RemmiumTransfer:I` for redacted statuses; no cookie values — untested
- Retry a saved 1.1.8 transfer; verify existing settings and data survive and Refresh opens the containing page where available — untested

## 1.2.0 sessions, downloads and browser settings
- Upgrade over 1.1.9; old completed private records disappear without deleting saved files. Download in incognito, verify only current-session incomplete transfers are visible and completion removes the record; close/reopen private session cannot reveal prior downloads. Normal downloads remain intact — untested
- Toggle Incognito in menu once to create, again to close all, including when normal tabs coexist. Switch modes and close individual/all tabs in the same sheet without reopening animation; check separate-window handoff — untested
- Downloads: small filename, speed/size metrics, progress bars, inline Pause/Resume/Retry/Stop, pause and resume all visible tasks, unknown totals, offline/storage pause and existing action menu — untested
- Media sheet loops an indeterminate indicator until validated qualities/tracks are ready; test success, unknown size, HTTP error, unsupported media, cancel, live and multiple-quality options — untested
- Default menu order, larger pencil, 1–3 rows and 3–5 columns, custom order migration, settings backup/restore and retaining all actions plus Exit/Close — untested
- Bookmark checkbox saves matching shortcut name and URL; address shows title/URL at rest and URL on focus, search/autocomplete still navigates. Set zoom 50, 100/reset, 150 on existing and new tabs — untested

## 1.2.1 recent-apps tab recovery
- Open multiple normal and incognito pages, select a private page, switch to other apps for an hour, then return via Recents. Verify both sets, order, selected mode and page remain available — untested
- Enable Android's Don't keep activities option or let the background process be reclaimed; return via Recents and verify selected URLs restore, incognito downloads remain session-scoped and normal data stays intact — untested
- Check WebView renderer termination, including fullscreen, with multiple tabs; pages should remain in their tab positions and reload when selected. Repeated renderer failures remain manually reloadable — untested
- Explicitly close individual tabs, close all incognito tabs, Exit and dismiss the task from Recents; a new private session must start empty. Verify separate-process and restricted private-mode fallback — untested

## 1.2.2 incognito lock and filter updates
- Confirm lock is off by default. Enable using Android biometrics/credential, cancel or fail authentication, enter incognito, switch normal/private, background with private page/dialog/fullscreen and return via Recents. Verify content is concealed until authentication and normal/close-all actions remain available — untested
- Check Android 8–10 screen-lock fallback, missing screen lock, activity/process restoration and separate private window; disabling requires confirmation and backup restoration does not change the device-local lock — untested
- Verify filter auto-update is off on fresh and upgraded installs; existing caches keep working, missing lists initially download, manual Update works, enabling schedules refresh and disabling cancels it. Verify Settings backup preserves the filter preference — untested

## 1.2.3 movable video download icon
- Play a video whose controls overlap the download icon. Drag the icon left and right to expose the controls, tap the moved icon to open the media sheet, and verify dragging never opens the sheet. Check paused and switched videos, embedded/iframe players, scroll and rotation — untested
- Enter native fullscreen after dragging the inline icon, drag again and return to inline playback. Verify position follows the player and normal controls remain clickable, including in incognito — untested

## 1.2.5 app updates
- Verify About → Update shows the installed version and exactly Daily, Once a week and Once a month. Daily checks on each normal app open, weekly/monthly check when due, and changing tabs or waiting in the app triggers no timer — untested
- Verify version detection, the Update popup action and Ignore today. Reopening the app on the ignored date produces no automatic notification or popup, manual Check for update still works, and the next local calendar day permits alerts again — untested
- Check that leaving the app or entering incognito cancels checks and suppresses update popups, including the separate private window — untested
- With a newer signed release available, download it to public Downloads and verify the installer opens. Deny install permission and confirm the APK remains saved with an explanation. Test the Android 8–9 storage permission path — untested

## 1.2.6 launcher icons
- Confirm the new icon 1 is the default, the picker shows the 13 supplied images in numeric order, and the chosen icon appears in the launcher and on the start page. Verify selection and Settings backup restoration for icons 5–13 — untested

## 1.2.7 tab navigation, suggestions and download sizes

- Long titles/URLs in both tab sets occupy two consistent lines with trailing ellipses — untested
- Close first, middle and last tabs, and press Back through page history. Confirm nearest same-mode tab selection and fresh same-mode replacement; explicit Close all incognito clears the session — untested
- Hold Home and confirm the address bar focuses and opens the keyboard — untested
- Type in either search field and select matching normal history, recent search, bookmark and shortcut entries. In incognito, confirm normal suggestions appear and private searches never appear in either mode, including after restart. Clear history and verify recent searches disappear — untested
- Select media with a displayed size. Confirm the queue retains it during unknown-length downloads and completed downloads show actual output size — untested

## 1.2.8 live search suggestions

- Type a search in either field with an internet connection. Confirm local results appear first, Google suggestions follow, and a selected suggestion opens a search — untested
- Type quickly, switch tabs, enter and leave incognito, and background the app during a pending lookup. Confirm stale results never appear in other tabs — untested
- Submit an incognito query, open a different private or normal tab, and confirm the private search is absent from local recent searches, history and backups. Normal saved suggestions remain available in both modes — untested
- Disconnect the network and confirm matching local suggestions remain available — untested

## 1.2.9 Google suggestion settings

- Disable normal suggestions, save, and confirm normal tabs use only local results while incognito retains online suggestions; repeat with the settings reversed and with both disabled — untested
- Verify both settings persist after restart, survive Settings backup and restore, and work in the legacy separate incognito window — untested
- Change a switch and Cancel, then reopen Settings to confirm the saved value was retained — untested
## 1.3.0 tab, download and history improvements

- Open several normal and private tabs; fresh launch selects one blank normal tab, older entries load only when selected, repeated launches retain earlier tabs, external links use the fresh tab — untested
- Switch apps, rotate, and restore a reclaimed task; selected tab/mode and normal Back history survive. Close and reopen up to ten normal tabs, and clear browsing data to remove saved histories and closed tabs. Confirm private closures never appear — untested
- Compare blocked requests and element hiding on slow-loading pages, including invalid selectors and per-site edits — untested
- Pause and resume a parallel file download, force app restart during a range, change thread count, resume a legacy partial, and verify the final file, storage usage and single-connection fallback — untested
- Confirm incognito Google suggestions default off on a fresh install and existing switch choices survive upgrade — untested
- Upgrade with older history, select each retention option, restart, restore history backups and verify normal history/search age limits. Bookmarks, shortcuts, folders and downloads remain intact — untested

## 1.3.2 permissions, shortcuts and controls

- Deny camera once, reopen QR scanner from the menu or home address bar, deny again, and reopen. Confirm an Android prompt when available and a visible permission dialog every time access is denied. Use App info > Permissions > Camera, allow access and reopen to scan — untested
- Deny and re-request site camera/microphone/location permissions on HTTPS sites; confirm app permission guidance, approximate location acceptance and separate saved per-site Allow/Block behavior — untested
- Deny Android 13+ notification permission twice while starting downloads, then start another download. Confirm downloads continue and App info/Notifications guidance appears. Re-enable notifications. Check the update alert with notifications blocked and older Android app-level notification settings — untested
- On Android 8–9, deny storage permission for transfers and update downloads, retry, and grant through App info. Verify the download succeeds and Notifications remain optional — untested
- Upgrade an existing shortcut library; default Old to new shows newest entries last. Add from the menu, home and bookmarks, edit existing shortcuts, choose New to old, then Custom. Hold and drag across rows, confirm Done restores normal tap/hold actions, add a new shortcut and restart — untested
- Export and restore Settings and Shortcuts separately and together; confirm chronological sorting, custom positions and previous shortcut backups remain usable — untested
- Use Block element with an obscured element near the bottom and top of a page. Toggle the three-line handle between top and bottom, complete Widen/Narrow/Preview/Block or Cancel, and confirm Blocked elements undo still works — untested
- Hold Menu on a loaded web page, an actively loading page and the start page; verify the current tab refreshes and a normal tap still opens the menu — untested

## 1.3.3 profiles

- Upgrade 1.3.2 with cookies, logins, tabs, history, searches, bookmarks/folders, shortcuts, permissions, blocked elements, filter settings, downloads and custom settings; verify Main keeps every record in place — untested
- Create, rename and edit Main/other profiles with eight-character names, color slider/random, image picker/crop and optional PIN; check startup checkbox/default and external HTTP/search intents — untested
- Confirm separate logins, cookies, site storage, WebView cache, permissions, history, searches/suggestions, normal and closed tabs, selected tab, settings, favicons, downloads and filters; verify shared filter cache and disabled page autofill — untested
- Switch repeatedly during playback, downloads, filter updates and incognito; verify old notifications/jobs end, downloads recover on return, selected tabs restore, private tabs close, task state cannot cross profiles — untested
- Verify PIN changes/removal need old PIN, five incorrect attempts trigger persistent doubling delay, background 59/61 seconds, screenshot/recents protection, protected QR and dialogs, protected external links and task recreation — untested
- Check deletion confirmation and either PIN if configured, restrictions on Main/default/active, private storage removal and public file retention; verify unsupported WebView disables profile creation — untested
- Upgrade custom menu order containing Settings; profile switch header and Exit | Settings | Close footer; confirm earlier tabs remain lazy on fresh start — untested

## 1.3.3 profile layout

- Open the chooser with one through nine profiles, including the Add tile. Verify centered four-column rows, centered partial rows and names, equal icon sizes, vertical centering, startup checkbox at the bottom, and scrolling in landscape or large font sizes — untested
- Verify profile manager row spacing, default label, centered edit preview, Random slider position, equal-width image/color actions, centered and spaced PIN fields, and menu header profile alignment — untested

- 1.3.3 switch repeatedly from menu, settings/normal/private windows and external links; verify no closure, selected tabs restored and no additional empty tabs. Close/reopen with an unused blank tab and confirm reuse; check first-time profiles have one tab. Verify Android 9 minimum and unsupported/failed WebView popup, plus recovery to Main without sharing data — untested

Release approval: The user accepted 1.3.3 for publication after the profile fixes. Individual checklist items remain untested unless the user explicitly reports their results.
