# ETUZA MEDIA DOWNLOADER

Android client with a Rust native validation engine. The Android UI is Kotlin; Rust is built as an Android shared library and loaded through JNI.

## Backend contract
Configure the HTTPS backend URL in the app. It expects:
- GET /api/public/media -> JSON array of published media objects with id and title (or name).
- GET /api/public/media/{id}/stream -> authorized media stream; the backend should support HTTP Range.

The backend must authenticate the administrator's Telegram session securely and only publish media the administrator is authorized to distribute. Telegram API credentials and session secrets must never be embedded in the APK.

This APK client requires a deployed backend implementing the contract above. Building the APK does not deploy or authenticate the Telegram backend.
