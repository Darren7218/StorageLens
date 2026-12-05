# StorageLens 0.3

An offline Android storage analyzer and cleaner. Android 13+ (API 33), targeting Android 16 (API 36). No Internet permission, ads, accounts or telemetry.

- **Latest Release APK (`v0.3.0`):** [GitHub Releases](https://github.com/Darren7218/StorageLens/releases)

## What's new

- A redesigned dashboard with a storage ring, free-space summary, scan progress, cleanup cards and a shared-storage breakdown.
- A searchable file review queue with size/date/name sorting, batch selection, image previews, open-in-app and a permanent-deletion confirmation listing every selected file.
- Review categories for old downloads, files over 100 MiB, WhatsApp/Telegram shared media, archives/backups, stale logs/temp files and zero-byte text/temp files.
- Exact duplicates show a retained **KEEP** copy. Before deleting a duplicate, the engine verifies the selected copy and an unselected original again using SHA-256.
- Protect individual files or entire folders from scans and deletion. Manage protections from the shield button.
- A local history of the last 30 cleanups: deleted file bytes/count, skipped files and removed empty folders. History does not retain filenames.
- Cancellable scans, background deletion, permission refresh when returning from Settings, and refreshed file/category/folder totals after cleanup.
- A launcher icon, reproducible Gradle wrapper, deletion regression tests and GitHub Actions build/test/lint workflow.

## What is suggested versus review-only?

| Category | Suggested queue | Selection |
| --- | --- | --- |
| Exact duplicate copies | Yes; newest copy kept | User selects |
| Partial downloads unchanged 7+ days | Yes | User selects |
| `.tmp`/`.temp` in cache/temp folders, unchanged 14+ days | Yes | User selects |
| `.thumbnails` artifacts unchanged 7+ days | Yes | User selects |
| APK same/older than installed version, unchanged 7+ days | Yes | User selects |
| Backups, archives, logs, ordinary temporary files | Review only | User selects |
| Large files, chat media, old downloads, empty text/temp files | Review only | User selects |
| Similar photos, screenshots/memes | Review only | Individual confirmation |
| Unreadable/newer/not-installed APKs | Review only | User selects |
| Empty folders | Separate Folders action | User confirms |

Nothing is preselected or automatically deleted. File age means **last modified**, not last opened. Categories can overlap; do not add card totals together. The suggested total is deduplicated by path and excludes duplicate keepers. Deleted bytes are the successful files' logical sizes, not a promise of an identical immediate filesystem free-space increase.

**Deletion is permanent; there is no recycle bin or undo.** Protected paths, files changed since scanning, unknown paths, symlinks/out-of-root paths and last verified duplicate copies are skipped. Deleting folders is non-recursive and rechecks that they are empty. A filesystem can change concurrently: metadata/hash checks reduce risk but cannot provide an atomic snapshot against other apps writing at the exact moment of deletion.

## Other tools retained

- Exact duplicates: size grouping → first/last 64 KiB SHA-256 → full SHA-256.
- Similar photos: on-device perceptual dHash and aspect-ratio comparison; at most 4,000 eligible images. Similar images are suggestions, not guaranteed duplicates.
- Screenshots/memes: filename/folder heuristics, not image-content classification.
- Folder treemap and recursive size/count inventory.
- App analytics with optional Usage Access; last-used hints, size/cache totals, Android manage-space and user-confirmed uninstall.

## Android limits

The scan covers primary shared storage, excluding protected paths and restricted `Android/data` and `Android/obb` folders. It is not a full filesystem or SD-card scan. Unreadable folder counts are reported separately; restricted and user-excluded paths are intentionally omitted. Android controls other apps' private caches; the system cleanup shortcut may not be available on every phone. StorageLens does not bypass app isolation, use accessibility automation or claim to remove every unnecessary file.

## Build and run

1. Extract/open this folder in Android Studio. Use JDK 17 and Android SDK 36.
2. Sync Gradle, then run on an Android 13–16 phone or emulator.
3. On Clean, grant **All files access** and return to the app. Tap **Analyze storage**.
4. Review a category, select files, tap **Review deletion**, inspect the full list and confirm.
5. Optional: enable **Usage Access** on Apps for usage/storage analytics.

Windows PowerShell:

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r ".\app\build\outputs\apk\debug\app-debug.apk"
```

macOS/Linux:

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug
```

To install over an existing version, build with the same signing key as that installation. Avoid uninstalling simply to work around a signing mismatch if you want to preserve app settings.

Build stack: AGP 8.13.2, Gradle 8.13, Kotlin 2.3.21, Compose BOM 2026.04.01. Tests exercise real temporary files, not the phone's storage. See [verification notes](docs/VERIFICATION.md) for execution results and remaining device checks.

## Research and implementation

The review-first cleanup categories were informed by [Files by Google's cleanup help](https://support.google.com/files/answer/9713869). Protected paths and separate maintenance tools are common patterns illustrated by [SD Maid SE](https://github.com/d4rken-org/sdmaid-se). Implementation is original; no source code, icons or assets were copied from those projects.

Android behavior follows [all-files access documentation](https://developer.android.com/training/data-storage/manage-all-files). App totals use app bytes + data bytes because [data bytes already include cache](https://developer.android.com/reference/android/app/usage/StorageStats#getDataBytes()).

`MANAGE_EXTERNAL_STORAGE` and `QUERY_ALL_PACKAGES` are policy-sensitive permissions. Store distribution still requires review of the app's qualifying core functionality.
