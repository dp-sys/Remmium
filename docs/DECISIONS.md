# Decisions

- Compile against installed stable Android 37.2 SDK and target API 37; API 26 minimum.
- Use AGP 9.5.3 with built-in Kotlin and compatible Gradle 9.7.1; versions confirmed against Maven metadata and Android documentation.
- Use platform widgets for compact UI and minimal APK size.
- Media overlay uses a document-start script and native single-player selection across frames; paused/ended videos stay eligible until removed or superseded. Fullscreen uses the corresponding native overlay.
- Downloads use SQLite state, app-private partial files, platform MediaExtractor/MediaMuxer, and MediaStore output to avoid native libraries.
- Ad lists compile into indexed domain and literal-token buckets, with binary caches atomically replaced after successful updates.
- Incognito and normal tab sets coexist; use a fresh named profile where supported, a retained separate private-process window otherwise, and restricted cookie/script-free mode on the oldest providers. Per-site incognito switches and manual rules stay in memory.
- Default dark web content is off; use algorithmic darkening with a dark app theme and computed-background-aware CSS elsewhere.
- Backup version 2 includes only checked categories, with optional normal history and legacy version 1 support. Site permission and download-folder URI grants remain device-local.
- Retain transfer credentials only as needed for resumable transfers in private app storage, scrub completed transfer credentials and omit private source-page history.
- Checked current stable Kotlin 2.5.0 and Gradle 9.9.4; retain AGP built-in Kotlin and verified compatible Gradle 9.7.1. Pin WebKit 1.18.0, coroutines 1.11.0, OkHttp 5.5.1 and ZXing 3.6.0 from stable Maven metadata.
- Generate a local RSA 3072-bit signing key with an ignored signing configuration; the release APK uses R8/resource shrinking and a universal architecture-independent package.
- Filter defaults migrate once to EasyList, AdGuard filters 2/11 and uBlock Origin filters; preserve custom list toggles, deduplicate normalized URLs and compile caches on IO.
- Unlimited simultaneous downloads uses value 0; storage preflight accounts for temporary files and destination space where providers expose it, while ENOSPC pauses transfers for resume.
- Keep the com.remmium applicationId, database schema and original signed-release certificate for 1.1.0 (versionCode 9).
- For progressive media, a Range/probe/part failure cancels sibling requests and removes parts before a single normal GET. Both use identical captured WebView credentials; HTML media responses and final HTTP errors are reported explicitly. Offline and storage-full errors pause without fallback/retry.
- Use the four supplied images as 192×192 lossless, alpha-preserving rounded-corner launcher icons; retain original art in assets but exclude it from APK packaging.
- Switch exactly one launcher activity alias using the package manager (atomic on API 33+, enable-before-disable on older devices). Keep actual MainActivity enabled for browsing and preserve the selected icon in settings backups. [Activity aliases](https://developer.android.com/guide/topics/manifest/activity-alias-element) and [PackageManager](https://developer.android.com/reference/android/content/pm/PackageManager#setComponentEnabledSettings(java.util.List)).
