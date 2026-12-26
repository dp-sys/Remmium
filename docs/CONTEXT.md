# Context

Single Kotlin Android application (com.remmium), system WebView, platform Views and ViewBinding.

- app/build.gradle: SDK, dependencies and signing.
- MainActivity.kt: native browser UI, tabs, intents, navigation, fullscreen and menu.
- BrowserTab.kt: WebView settings and clients, HTTPS-first navigation.
- BrowserWebView.kt: per-tab WebView and private IME flag.
- BrowserStore.kt: persistent settings and normal tab URLs.
- MediaDetector.kt + assets/media.js: per-frame player observations, native request candidates, document-start messaging and blob protocol.
- MediaModels.kt, ManifestReader.kt, MediaSheet.kt: HTTP requests, playlist catalog parsing, native quality and track picker.
- res/layout/activity_main.xml: browser shell.
- app/src/main/assets: web page scripts.

Build on Windows with JDK 21; SDK location in ignored local.properties. Device testing is manual only.
