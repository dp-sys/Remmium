# Progress

- [x] 1. Toolchain, skeleton, docs, APK
- [x] 2. Browser shell
- [x] 3. Media detection and selection
- [x] 4. Downloads and stream merging
- [x] 5. Ad and element blocking
- [x] 6. Privacy, permissions and library
- [x] 7. Settings, QR, dark content and backup
- [ ] 8. Release

## Now
Milestone 7 compiled: all settings, QR, English hints, web darkening and backup.

## Next
Milestone 8: harden download/privacy edge cases, review spec, sign and build release, inspect APK and update README.

## Known bugs
All device behaviour untested.
Pre-document-start WebViews inject into the main document on page finish; WebViews without web messaging cannot offer the frame overlay.
Blob transfers require the source frame to remain open until chunk extraction finishes. Expired links require selecting refreshed media from the source page.
Platform muxer support depends on source codecs and containers; failed merges retain source files. Complex DASH periods/discontinuities and live timelines require phone verification.
Advanced filter syntax outside the supported ABP subset is skipped; cross-frame cosmetic and element selection are limited to the main document.
Private profile deletion can be deferred until process restart by WebView; cookies/storage are cleared on session end. Legacy WebViews without profile or separate directory support disable cookies, JavaScript and DOM storage in private tabs, then restore cookie acceptance without clearing normal data. WebView cookie/cache/storage clearing is all-time; history supports time ranges.
English uses process locale, explicit navigation headers and document-start language hints; individual sites or the WebView network stack may select their own language. CSS darkening is a fallback and varies by site.
