# Context

Single Kotlin Android application (com.remmium), system WebView, platform Views and ViewBinding.

- app/build.gradle: SDK, dependencies and signing.
- MainActivity.kt, TabSets.kt, BrowserNavigation.kt: native browser UI, mode-specific tabs, intents, navigation and fullscreen. Incognito URLs/profile references retained only in memory during Activity recreation.
- BrowserTab.kt and DownloadOrigins.kt: WebView settings, HTTPS-first navigation, original link/source-page tracking across redirects.
- BrowserWebView.kt: per-tab WebView and private IME flag.
- BrowserStore.kt: persistent settings and normal tab URLs.
- MediaDetector.kt + assets/media.js: one latest-played video per tab, cross-frame visibility messaging, request candidates and blob protocol.
- MediaModels.kt, TransferResponse.kt, ManifestReader.kt, MediaSheet.kt: origin-scoped HTTP headers, actual status/explicit expiry and HTML checks, playlist catalog parsing, native quality and track picker.
- DownloadData.kt: SQLite durable transfer records and state.
- Downloads.kt, TransferServices.kt, DownloadsUi.kt: user-initiated jobs, foreground service, queue, progress and actions.
- TransferControl.kt, FileTransfer.kt, FileTransferSession.kt, DownloadNetwork.kt, DownloadStorage.kt, DownloadFolder.kt: original-link Range/single requests, session cookie jar, redacted redirect logs, throttling, network pauses and output storage.
- WebViewDownloadBridge.kt, WebViewTransfers.kt, assets/download.js: document-start link hints and user-confirmed HTTP 403 fallback with acknowledged 32 KiB fetch chunks from a live matching WebView frame.
- HlsSegments.kt, DashSegments.kt, DashIndex.kt, StreamSegments.kt, StreamMuxer.kt, Transfers.kt: playlist expansion, DASH SIDX, parallel segment transfer, AES-128, discontinuity groups and platform remuxing.
- AdRules.kt, RuleCache.kt, AdBlocker.kt, FilterUi.kt: ABP subset, indexed matching, compiled cache, periodic updates and service-worker interception.
- ElementPicker.kt, assets/element-picker.js: native manual selection controls and per-site CSS rules.
- PrivateSession.kt: per-session WebView profile or separate private-process data directory, with restricted legacy fallback.
- SitePermissions.kt: per-origin camera, microphone, location and file-chooser callbacks.
- LibraryDb.kt, LibraryUi.kt: SQLite history, bookmarks, folders and editable shortcuts.
- PrivacyUi.kt: selective clearing of history and WebView data.
- BrowserMenu.kt, PageContextMenu.kt, assets/context-menu.js, DownloadActions.kt and DownloadRefresh.kt: menu including Exit, link/image actions, transfer confirmation and original-link refresh/retry.
- Paused file downloads requeue the existing record; Retry attempts the saved URL even for a temporary-only record. Explicit Refresh can recover an original link from the source page.
- SettingsUi.kt, BrowserContent.kt, assets/english.js and dark.js: settings and About, locale hints, document-start language and theme-aligned darkening. The activity and WebView explicitly use the selected theme. Darkening runs at page commit/finish with CSS on script-capable pages and native fallback when injection fails or JavaScript is disabled. The dark-content checkbox is visible only for Dark.
- LauncherIcons.kt: four-option preview picker, package-manager launcher aliases and backup setting. Original images in assets/icon_1.png through icon_4.png are build-excluded; optimized 192×192 mipmap resources are packaged. MainActivity remains the enabled browser/deep-link activity.
- QrActivity.kt, ShareUrlQr.kt: platform camera scanning and offline ZXing URL QR preview.
- BackupCodec.kt, BackupUi.kt: selective version 2 JSON, compatible version 1 decoder, optional normal history and SAF import/export.
- res/layout/activity_main.xml: browser shell.
- Ui.kt: theme colors, icon rows, buttons, rounded bottom sheets, full-screen dialogs and empty states. ShortcutIcons.kt: bounded local normal-only favicon cache.
- app/src/main/assets: web page scripts.

Build on Windows with JDK 21; SDK location in ignored local.properties. Device testing is manual only.
Local release signing uses ignored signing.properties and release/remmium-release.jks. Back up both. Release uses R8 and resource shrinking; no native dependencies.
