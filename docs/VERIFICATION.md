# Verification

Verified on 2026-09-20 with JDK 17, Gradle 8.13 and Android SDK 36.

- Clean build: `clean testDebugUnitTest assembleDebug lintDebug` — successful.
- Unit tests: 15 passed, 0 failures, 0 errors (12 cleanup-policy/executor tests and 3 duplicate-finder tests).
- Lint: 0 errors, 9 warnings. Advisory categories: `ScopedStorage`, `UseKtx`.
- Debug APK: generated successfully; version 0.3.0 (code 3), application ID `com.example.storagelens`.
- Patch: exported against commit `faff80383cc2529e7f4049b40c5de64f3e43bedf`.

The manifest contains two declaration-specific lint exceptions: `PACKAGE_USAGE_STATS` is an explicitly user-enabled app-op, and the full installed-app inventory intentionally requires `QUERY_ALL_PACKAGES`. The reasoning is documented beside each permission. This does not constitute Google Play policy approval.

The tests use real temporary files to check path confinement, symlink/protected-path rejection, changed/unknown targets, duplicate revalidation and copy retention, empty-folder safety, successful-delete accounting, cleanup classification, full-hash collision filtering and cancellation. They also check that app cache is not counted twice.

No emulator or physical-device UI/permission/cache-cleaning test was performed. The APK is a debug test artifact, not a production-certified release. Perform the following acceptance checks on your phone before cleaning personal files.

Device acceptance checklist (requires an Android 13–16 device; Samsung S24 FE recommended):

- Grant/revoke All files access in Settings; returning to the app updates the dashboard.
- Scan a fixture folder containing exact copies, old partial downloads, backups, chat media and screenshots.
- Cancel during indexing/hashing; previous completed results remain and deletion is disabled during a scan.
- Select a subset of files, search/change category, and verify hidden selections are cleared.
- Open an image/document and inspect file paths before deleting. Confirm duplicate KEEP copies remain.
- Protect a file/folder, rescan, verify it is excluded, then remove protection and rescan.
- After deletion, check category totals, folder counts and history; denied or changed files report skips.
- Test dark mode, large system fonts, rotation, 360dp screen width and landscape.
- Exercise Android cache cleanup/manage-space/uninstall on the actual phone; OEM support varies.

StorageLens has no recycle bin. Use disposable fixture files for acceptance testing.
