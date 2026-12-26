# Progress

- [x] 1. Toolchain, skeleton, docs, APK
- [x] 2. Browser shell
- [x] 3. Media detection and selection
- [x] 4. Downloads and stream merging
- [x] 5. Ad and element blocking
- [ ] 6. Privacy, permissions and library
- [ ] 7. Settings, QR, dark content and backup
- [ ] 8. Release

## Now
Milestone 5 compiled: list updates, indexed request blocking, cosmetics, manual picker and navigation protection.

## Next
Milestone 6: private browsing isolation, site permissions, history, bookmarks and shortcuts.

## Known bugs
All device behaviour untested.
Pre-document-start WebViews inject into the main document on page finish; WebViews without web messaging cannot offer the frame overlay.
Blob transfers require the source frame to remain open until chunk extraction finishes. Expired links require selecting refreshed media from the source page.
Platform muxer support depends on source codecs and containers; failed merges retain source files. Complex DASH periods/discontinuities and live timelines require phone verification.
Advanced filter syntax outside the supported ABP subset is skipped; cross-frame cosmetic and element selection are limited to the main document.
