# ETUZA MEDIA DOWNLOADER

Android media catalogue and player. The interface is Kotlin, with a Rust native library (JNI) that validates public Telegram post links and parses media URLs exposed by Telegram's public embed HTML.

## Public catalogue (no VPS required)

The app reads the public JSON file at:

`https://raw.githubusercontent.com/erickturwa0-netizen/mziki-movie-game/etuzamedia-rust/catalog.json`

The admin can tap **ADMIN: EDIT PUBLIC CATALOGUE** in the app. GitHub opens the catalogue editor; the repository owner must sign in and have write access. Save the JSON, then users tap **REFRESH CATALOGUE** in their apps. No private GitHub token is stored in the APK.

Example catalogue entry:

```json
{
  "version": 1,
  "updated_at": "2026-12-02",
  "items": [
    {
      "id": "movie-001",
      "title": "Sample Movie",
      "category": "Movies",
      "telegram_url": "https://t.me/public_channel/123",
      "poster_url": "https://example.com/poster.jpg",
      "download_url": "https://example.com/video.mp4"
    }
  ]
}
```

Required fields: `title`, `category`, and `telegram_url`. The `id` is recommended. `poster_url` is optional metadata. `download_url` is optional and must be a direct HTTPS media-file URL; it is not the Telegram post URL.

## Playback and downloads

- **PLAY** opens Telegram's official embed view for a public channel post.
- **SAVE** first uses an explicit `download_url`; otherwise the app checks whether Telegram's public embed HTML exposes a direct video URL and downloads it when available.
- Telegram does not expose a direct downloadable MP4 for every public post. Some content may only play in Telegram's embed, require Telegram itself, or be unavailable to logged-out visitors. The app must report that rather than pretending a download started.
- Only publish media the administrator has permission to distribute. Private channel posts are not supported by this no-login public-link mode.

The catalogue is public, so anyone can read its links. Do not put private tokens, account credentials, Telegram API hashes, or session strings in this file or in the APK.

## Build

GitHub Actions builds the Android APK and the Rust `arm64-v8a` / `armeabi-v7a` native libraries on pushes to `etuzamedia-rust`.
