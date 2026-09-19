# StorageLens v0.2

A free, local-first Android storage cleaner for **Android 13, 14, 15 and 16**.

- Minimum Android: 13 / API 33
- Target / compile SDK: Android 16 / API 36
- No Internet permission
- No ads, account, telemetry or subscriptions

## v0.2 features

### Safe Clean
High-confidence batch cleanup only:

- exact duplicate copies (keeps newest)
- stale `.crdownload`, `.part`, `.partial`, `.download`
- old `.tmp`, `.temp`, `.log`, `.dmp`, and very old `.bak`
- generated `.thumbnails` files
- APK installers whose installed app is the same version or newer
- old invalid APK files
- removable empty folders (standard top-level folders excluded)

The Safe Clean button deliberately does **not** automatically remove similar photos, screenshots/memes, ordinary old files, documents, or apps.

### Duplicate detection
Size grouping -> first/last 64 KiB quick SHA-256 -> full SHA-256 verification.

### Similar photo detection
On-device 64-bit perceptual dHash, aspect-ratio check, and an 8-segment candidate index to avoid brute-force all-pairs comparisons. Limited to the first 4,000 decodable images per scan to bound RAM/CPU work.

### Screenshots / memes review
Finds images using screenshot/screen-capture/meme filenames and folders and shows local thumbnails for review.

### APK cleanup
Parses `.apk` archives with PackageManager and compares the APK version code with the currently installed package. APKs that appear to be upgrades or apps that are not installed are review-only.

### Folder analyzer
- recursive folder size
- recursive file count
- top-level proportional treemap
- empty-folder removal

### Apps
With Usage Access:

- last-used history
- app/data/cache storage stats
- 0-100 cleanup score based on inactivity + occupied storage
- Android manage-space/app-details flow
- user-confirmed uninstall flow

## Android restrictions respected

Even with All files access, Android does not expose other apps' private `Android/data` and `Android/obb` content to normal third-party cleaners. Clearing other apps' cache is also mediated by Android's system UI. StorageLens does not use accessibility tricks, root assumptions, hidden APIs, or fake cleanup numbers.

## Build

1. Open the project folder in Android Studio.
2. Use JDK 17.
3. Install Android SDK 36 if prompted.
4. Sync Gradle.
5. Run on Android 13-16.
6. Grant **All files access** when prompted by the Clean screen.
7. Optional: grant **Usage Access** for app analytics.

Build stack: AGP 8.13.2, Gradle 8.13, Kotlin 2.3.21, Jetpack Compose.

## Google Play note

`MANAGE_EXTERNAL_STORAGE` and `QUERY_ALL_PACKAGES` are policy-sensitive permissions. They make sense for a genuine file manager/storage cleaner, but Google Play still reviews whether the app's core purpose qualifies. For personal sideloading/testing, Android itself can grant the special access through Settings.

## Clean-room note

The project uses common storage-cleaner techniques and is intentionally implemented from scratch rather than copying GPL source from existing cleaners.
