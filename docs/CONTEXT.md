# Context

Single Kotlin Android application (com.remmium), system WebView, platform Views and ViewBinding.

- app/build.gradle: SDK, dependencies and signing.
- MainActivity.kt, TabSets.kt, BrowserNavigation.kt: native browser UI, mode-specific tabs, intents, navigation and fullscreen. Incognito URLs/profile references retained only in memory during Activity recreation.
- BrowserTab.kt: WebView settings and clients, HTTPS-first navigation.
- BrowserWebView.kt: per-tab WebView and private IME flag.
- BrowserStore.kt: persistent settings and normal tab URLs.
- MediaDetector.kt + assets/media.js: one latest-played video per tab, cross-frame visibility messaging, request candidates and blob protocol.
- MediaModels.kt, TransferResponse.kt, ManifestReader.kt, MediaSheet.kt: origin-scoped HTTP headers, actual status/explicit expiry and HTML checks, playlist catalog parsing, native quality and track picker.
- DownloadData.kt: SQLite durable transfer records and state.
- Downloads.kt, TransferServices.kt, DownloadsUi.kt: user-initiated jobs, foreground service, queue, progress and actions.
- TransferControl.kt, FileTransfer.kt, DownloadNetwork.kt, DownloadStorage.kt, DownloadFolder.kt: throttling, cancel-and-clean Range fallback to normal GET, network pauses, destination picker, SAF/MediaStore/legacy export and preflight/storage-full handling.
- HlsSegments.kt, DashSegments.kt, DashIndex.kt, StreamSegments.kt, StreamMuxer.kt, Transfers.kt: playlist expansion, DASH SIDX, parallel segment transfer, AES-128, discontinuity groups and platform remuxing.
- AdRules.kt, RuleCache.kt, AdBlocker.kt, FilterUi.kt: ABP subset, indexed matching, compiled cache, periodic updates and service-worker interception.
- ElementPicker.kt, assets/element-picker.js: native manual selection controls and per-site CSS rules.
- PrivateSession.kt: per-session WebView profile or separate private-process data directory, with restricted legacy fallback.
- SitePermissions.kt: per-origin camera, microphone, location and file-chooser callbacks.
- LibraryDb.kt, LibraryUi.kt: SQLite history, bookmarks, folders and editable shortcuts.
- PrivacyUi.kt: selective clearing of history and WebView data.
- BrowserMenu.kt, PageContextMenu.kt, assets/context-menu.js and DownloadActions.kt: browser menu, link/image actions and transfer confirmation dialogs.
- SettingsUi.kt, BrowserContent.kt, assets/english.js and dark.js: settings, locale hints, document-start language and guarded darkening.
- LauncherIcons.kt: four-option preview picker, package-manager launcher aliases and backup setting. Original images in assets/icon_1.png through icon_4.png are build-excluded; optimized 192×192 mipmap resources are packaged. MainActivity remains the enabled browser/deep-link activity.
- QrActivity.kt, ShareUrlQr.kt: platform camera scanning and offline ZXing URL QR preview.
- BackupCodec.kt, BackupUi.kt: selective version 2 JSON, compatible version 1 decoder, optional normal history and SAF import/export.
- res/layout/activity_main.xml: browser shell.
- app/src/main/assets: web page scripts.

Build on Windows with JDK 21; SDK location in ignored local.properties. Device testing is manual only.
Local release signing uses ignored signing.properties and release/remmium-release.jks. Back up both. Release uses R8 and resource shrinking; no native dependencies.
