# Decisions

- Compile against installed stable Android 37.2 SDK and target API 37; API 26 minimum.
- Use AGP 9.5.3 with built-in Kotlin and compatible Gradle 9.7.1; versions confirmed against Maven metadata and Android documentation.
- Use platform widgets for compact UI and minimal APK size.
- Media overlay uses a document-start script and supported WebView messaging; fullscreen uses a native overlay tied to playing state.
- Downloads use SQLite state, app-private partial files, platform MediaExtractor/MediaMuxer, and MediaStore output to avoid native libraries.
- Ad lists compile into indexed domain and literal-token buckets, with binary caches atomically replaced after successful updates.
- Incognito uses a fresh named profile where supported, a private-process WebView directory otherwise, and a restricted cookie/script-free mode on the oldest providers to protect normal data.
- Default dark web content is off; use algorithmic darkening with a dark app theme and computed-background-aware CSS elsewhere.
- Backup contains only explicit browser settings, bookmark folders, bookmarks, shortcuts, filter URLs and blocked elements. Site permission grants remain local.
- Retain transfer credentials only as needed for resumable transfers in private app storage, scrub completed transfer credentials and omit private source-page history.
- Checked current stable Kotlin 2.5.0 and Gradle 9.9.4; retain AGP built-in Kotlin and verified compatible Gradle 9.7.1. Pin WebKit 1.18.0, coroutines 1.11.0, OkHttp 5.5.1 and ZXing 3.6.0 from stable Maven metadata.
- Generate a local RSA 3072-bit signing key with an ignored signing configuration; the release APK uses R8/resource shrinking and a universal architecture-independent package.
