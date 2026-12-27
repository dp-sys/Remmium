# Context

Single Kotlin Android application (com.remmium), system WebView, platform Views and ViewBinding.

- app/build.gradle: SDK, dependencies and signing.
- MainActivity.kt, TabSets.kt, BrowserNavigation.kt: native browser UI, mode-specific tabs, intents, navigation and fullscreen. TaskTabs.kt encrypts private tab/session recovery in Android saved activity state, scoped to the existing recent-apps task. Normal tabs and the ten most recent closed tabs use stable IDs. Fresh launch opens a new blank tab; saved/renderer-reclaimed entries create WebViews only on selection.
- BrowserTab.kt and DownloadOrigins.kt: WebView settings, HTTPS-first navigation, original link/source-page tracking across redirects.
- BrowserWebView.kt: per-tab WebView and private IME flag.
- BrowserStore.kt, TabStateStore.kt: persistent settings, normal tab URL/title metadata, closed tabs and atomic normal-only WebView state files in no-backup private storage. Restore URL if state cannot be read.
- MediaDetector.kt + assets/media.js: one latest-played video per tab, capture/programmatic playback and canvas/WebGL-backed video detection, inherited-origin iframe messaging, request candidates and blob protocol. Manual Media can list known media when playback messages are unavailable. MediaOverlayGestures.kt handles fullscreen horizontal drag; the WebView overlay uses pointer capture and shares its tab-local normalized position with native fullscreen.
- MediaModels.kt, TransferResponse.kt, ManifestReader.kt, MediaSheet.kt: origin-scoped HTTP headers, actual status/explicit expiry and HTML checks, playlist catalog parsing, native quality and track picker.
- DownloadData.kt: SQLite durable transfer records and state; session-scoped private tasks, completion removes private records while preserving output files.
- Downloads.kt, TransferServices.kt, DownloadsUi.kt: user-initiated jobs, foreground service, queue, private-session cleanup, live speed/progress rows and inline/bulk controls.
- TransferControl.kt, FileTransfer.kt, RangeProgress.kt, FileTransferSession.kt, StreamRequests.kt, DownloadNetwork.kt, DownloadStorage.kt, DownloadFolder.kt: original-link Range/single and stream requests, single seekable temporary output with synced atomic range checkpoints and legacy part migration, scoped response-cookie sharing, captured request headers, redacted redirect logs, throttling, network pauses and output storage.
- FrameSource.kt, WebViewDownloadBridge.kt, WebViewTransfers.kt, assets/download.js: trusted document origin including inherited frames, shared frame ID, normal containing/frame page, and user-confirmed HTTP 403 fallback for file and stream resources with acknowledged 32 KiB fetch chunks and validated ranges.
- HlsSegments.kt, DashSegments.kt, DashIndex.kt, StreamSegments.kt, StreamMuxer.kt, Transfers.kt: playlist expansion, DASH SIDX, parallel segment transfer, AES-128, discontinuity groups and platform remuxing.
- AdRules.kt, RuleCache.kt, AdBlocker.kt, FilterUi.kt: ABP subset, indexed matching, lazy regex compilation, compiled cache, initial rule fetch, manual updates, opt-in launch/periodic updates and service-worker interception. BrowserTab applies grouped cosmetic CSS on page visibility.
- ElementPicker.kt, assets/element-picker.js: native manual selection controls and per-site CSS rules.
- PrivateSession.kt: per-session WebView profile or separate private-process data directory, with restricted legacy fallback.
- IncognitoLock.kt: optional device-local private access gate using an opaque secure activity with Android biometric/device credential authentication, relock on background/mode exit, and tracked private dialogs. No added dependency or stored password.
- SitePermissions.kt: per-origin camera, microphone, location and file-chooser callbacks.
- LibraryDb.kt, LibraryUi.kt, HistoryRetention.kt, SearchSuggestions.kt, GoogleSuggestions.kt: SQLite normal history and searches use a serial background writer, indexed kind/URL lookups and retention cleanup with first-run consent. Bookmarks, folders and shortcuts stay intact. Independent Google suggestion switches default on for normal and off for incognito. Online results stay in the active adapter, using cookie-free, cache-free HTTPS requests. Private navigation never records history or search terms.
- PrivacyUi.kt: selective clearing of history and WebView data.
- BrowserMenu.kt, PageContextMenu.kt, assets/context-menu.js, DownloadActions.kt and DownloadRefresh.kt: menu including Exit, link/image actions, transfer confirmation and original-link refresh/retry.
- Paused file downloads requeue the existing record; Retry attempts the saved URL even for a temporary-only record. Explicit Refresh can recover an original link from the source page.
- SettingsUi.kt, BrowserContent.kt, assets/english.js and dark.js: settings and About, locale hints, document-start language and theme-aligned color-only CSS darkening. No document-wide filter; media pixels preserved. Fullscreen suspends CSS and native fallback; playing video suppresses native fallback. The dark-content control is visible only for Dark.
- AppUpdater.kt, UpdateUi.kt and ReleaseClient.kt: About → Update, numeric GitHub release tag comparison, app-open-only daily/weekly/monthly checks, incognito/lifecycle cancellation, notification and popup with Ignore today, signed APK validation and public Downloads publication using DownloadStorage. The update frequency is part of Settings backups; check history, ignore date and downloaded APK URIs are device-local.
- LauncherIcons.kt: 13-option numeric preview picker, package-manager launcher aliases and backup setting. Original image files in assets/icon_1.png through icon_13.png are build-excluded. Optimized 192×192 alpha-preserving mipmap resources are packaged, with icon 1 as default. MainActivity remains the enabled browser/deep-link activity.
- QrActivity.kt, ShareUrlQr.kt: platform camera scanning and offline ZXing URL QR preview.
- BackupCodec.kt, BackupUi.kt: selective version 2 JSON, compatible version 1 decoder, optional normal history and SAF import/export; restored history respects the active retention limit.
- res/layout/activity_main.xml: browser shell.
- Ui.kt: theme colors, icon rows, buttons, rounded bottom sheets, full-screen dialogs, empty states and one-pass native inset handling. Handled inset types are dispatched as zeroes so web safe areas do not duplicate native padding. ShortcutIcons.kt: bounded local normal-only favicon cache.
- MenuPager.kt, MenuOrder.kt and TabGestures.kt: compact animated menu pages, configurable rows/columns, editable saved action order backed up with Settings, current-mode tab tap/hold/swipe handling and lightweight transitions. TabSets updates local mode/close changes in-place; legacy separate-process switching suppresses sheet animations. BrowserTab provides default page zoom.
- app/src/main/assets: web page scripts.

Build on Windows with JDK 21; SDK location in ignored local.properties. Device testing is manual only.
Local release signing uses ignored signing.properties and release/remmium-release.jks. Back up both. Release uses R8 and resource shrinking; no native dependencies.
