# ETUZA Android APK build

The Android APK is built by GitHub Actions from the `self-hosted-backend` branch.

## Build outputs

The workflow `.github/workflows/android-apk.yml` compiles the Rust JNI library for:
- Android ARM64 (`arm64-v8a`)
- Android ARMv7 (`armeabi-v7a`)
- Android x86_64 (`x86_64`)

It then runs `./gradlew assembleDebug` and uploads the installable debug APK as the workflow artifact named `ETUZA-Downloader-debug`.

## Download

Open the repository's Actions tab, select **Build ETUZA Android APK**, open the latest successful run, and download **ETUZA-Downloader-debug** under Artifacts. Extract the ZIP and install the APK.

## Notes

- This is a debug/test APK, not a Play Store release.
- The APK is not considered tested on a physical phone until it has been installed and exercised on that device.
- The self-hosted API endpoint still needs to be configured and reachable before cloud media/admin features can work in the app.
- Telegram MTProto requires the app owner's own Telegram API ID/hash and an authorized Telegram account. Never commit API credentials or session strings.
