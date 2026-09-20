# Use this update

This update is based on Darren7218/StorageLens commit `faff80383cc2529e7f4049b40c5de64f3e43bedf` (version 0.2.0).
The connected GitHub account exposed read-only repository access, so no remote branch, pull request or merge was created.

## Open the complete project

Extract the release ZIP to a new folder, open its `StorageLens` subfolder in Android Studio, and let Gradle sync.
Use JDK 17 and Android SDK 36. Build and run using your normal Android Studio setup.
Do not overwrite an existing checkout that contains uncommitted work.

## Apply the patch to an existing Git checkout

Keep or commit any existing changes first. From the project folder, use PowerShell:

```powershell
git switch -c improve/storage-cleanup-v03
git apply --check "C:\path\to\StorageLens-v0.3.patch"
git apply "C:\path\to\StorageLens-v0.3.patch"
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug
```

Replace the patch path with the extracted file's actual location. If `git apply --check` reports a conflict, stop and compare the affected files; do not force or overwrite your local changes. The patch includes the missing Gradle wrapper JAR and scripts.

## Included debug APK

The APK in `test-build` is a test build, not a production release. It uses the original application ID `com.example.storagelens` and a temporary debug signing key.
If StorageLens is already installed with a different key, Android will reject the update. Build the supplied source with your original signing key to preserve that installation and its settings. Do not uninstall your existing app merely to bypass a signing mismatch.

To install your locally built APK in PowerShell:

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" devices
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r ".\app\build\outputs\apk\debug\app-debug.apk"
```

StorageLens asks you to review and confirm file deletion. Deletion is permanent and has no recycle bin. Start with disposable test files. See `VERIFICATION.md` for completed automated checks and the remaining phone acceptance checklist.
