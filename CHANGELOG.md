# Changelog

## 0.3.0

- Redesign dashboard and add adaptive launcher icon.
- Add searchable, sortable batch file review with explicit permanent-deletion confirmation.
- Add old downloads, large files, shared chat media, archive/backup, stale logs/temp and zero-byte review categories.
- Add protected files/folders and local cleanup history.
- Revalidate duplicate hashes and retain at least one unselected original at cleanup time.
- Reject unknown, changed, excluded, symlinked and out-of-root deletion targets.
- Move deletion and analysis work off the UI thread; prevent simultaneous cleanup/scan operations.
- Add cancellable scans with atomic completed-result publication.
- Refresh permissions on resume, report unsupported system actions, refresh category/folder totals and notify the media index after deletion.
- Fix app cache double-counting in storage totals.
- Remove broad `.bak`/log/temporary-extension rules from suggested cleanup; unreadable APKs are review-only.
- Add Gradle wrapper, regression tests and build/lint/test workflow.

## 0.2.0

- Android 13-16 support (minSdk 33, targetSdk 36)
- New Safe Clean aggregate workflow
- Exact duplicates included in Safe Clean
- Similar-photo detector with perceptual dHash
- Screenshot/meme review with thumbnails
- APK archive version comparison
- Replaced/invalid APK cleanup
- Empty-folder discovery/removal
- Proportional top-level folder treemap
- App cleanup score
- Per-app custom manage-space flow when supported
- More conservative deletion rules and clearer Android limitations
- Removed unused v0.1-specific UI paths and kept zero-network design
