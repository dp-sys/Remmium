# Progress

- [x] 1. Toolchain, skeleton, docs, APK
- [x] 2. Browser shell
- [x] 3. Media detection and selection
- [ ] 4. Downloads and stream merging
- [ ] 5. Ad and element blocking
- [ ] 6. Privacy, permissions and library
- [ ] 7. Settings, QR, dark content and backup
- [ ] 8. Release

## Now
Milestone 3 compiled: media observations, overlay, HLS/DASH catalog, native quality sheet.

## Next
Milestone 4: implement durable downloads, queue, segment transfers, merging and blob extraction.

## Known bugs
All device behaviour untested.
Pre-document-start WebViews inject into the main document on page finish; WebViews without web messaging cannot offer the frame overlay. Actual transfer begins in milestone 4.
