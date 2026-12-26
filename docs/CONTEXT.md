# Context

Single Kotlin Android application (com.remmium), system WebView, platform Views and ViewBinding.

- app/build.gradle: SDK, dependencies and signing.
- MainActivity.kt: native browser UI, tabs, intents, navigation, fullscreen and menu.
- BrowserTab.kt: WebView settings and clients, HTTPS-first navigation.
- BrowserWebView.kt: per-tab WebView and private IME flag.
- BrowserStore.kt: persistent settings and normal tab URLs.
- MediaDetector.kt + assets/media.js: per-frame player observations, native request candidates, document-start messaging and blob protocol.
- MediaModels.kt, ManifestReader.kt, MediaSheet.kt: HTTP requests, playlist catalog parsing, native quality and track picker.
- DownloadData.kt: SQLite durable transfer records and state.
- Downloads.kt, TransferServices.kt, DownloadsUi.kt: user-initiated jobs, foreground service, queue, progress and actions.
- TransferControl.kt, FileTransfer.kt, DownloadStorage.kt: throttling, validated Range transfers and MediaStore or legacy export.
- HlsSegments.kt, DashSegments.kt, DashIndex.kt, StreamSegments.kt, StreamMuxer.kt, Transfers.kt: playlist expansion, DASH SIDX, parallel segment transfer, AES-128, discontinuity groups and platform remuxing.
- AdRules.kt, RuleCache.kt, AdBlocker.kt, FilterUi.kt: ABP subset, indexed matching, compiled cache, periodic updates and service-worker interception.
- ElementPicker.kt, assets/element-picker.js: native manual selection controls and per-site CSS rules.
- PrivateSession.kt: per-session WebView profile or separate private-process data directory, with restricted legacy fallback.
- SitePermissions.kt: per-origin camera, microphone, location and file-chooser callbacks.
- LibraryDb.kt, LibraryUi.kt: SQLite history, bookmarks, folders and editable shortcuts.
- PrivacyUi.kt: selective clearing of history and WebView data.
- BrowserMenu.kt and DownloadActions.kt: native menu and transfer confirmation dialogs.
- SettingsUi.kt, BrowserContent.kt, assets/english.js and dark.js: settings, locale hints, document-start language and guarded darkening.
- QrActivity.kt: platform camera preview and ZXing QR decoding with result confirmation.
- BackupCodec.kt, BackupUi.kt: versioned validated JSON, SAF open/create and import confirmation.
- res/layout/activity_main.xml: browser shell.
- app/src/main/assets: web page scripts.

Build on Windows with JDK 21; SDK location in ignored local.properties. Device testing is manual only.
Local release signing uses ignored signing.properties and release/remmium-release.jks. Back up both. Release uses R8 and resource shrinking; no native dependencies.
