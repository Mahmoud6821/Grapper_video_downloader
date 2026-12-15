# Grapper_video_downloader
Video Downloading app

A personal Android app for saving videos and audio from a link, for content you have the right to save.
Downloads run on the phone with [yt-dlp](https://github.com/yt-dlp/yt-dlp) through
[youtubedl-android](https://github.com/yausername/youtubedl-android). There is no server.

## How it works

1. Paste a link on Home, or tap **Share** in any app and pick **Grabber**.
2. Pick a quality (4K down to 144p as MP4, or audio only as M4A or MP3).
3. The download runs in the background with a notification, and you can cancel it.
4. Finished files go to `Movies/Grabber` (video) or `Music/Grabber` (audio), so your gallery sees them.
   The **Saved** tab lets you play, share or delete them.
5. **Settings > Update engine** updates yt-dlp when a site stops working.

## Install on your phone

GitHub Actions builds the APKs on every push to `main` (see the **Actions** tab, artifact `grabber-apks`).
To make a phone-friendly download, publish a release on GitHub (Releases > Draft a new release, new tag like `v0.1.0`).
The build then attaches the APKs to that release. Pushing a `v*` tag does the same.

- Most phones need `app-arm64-v8a-*.apk`.
- Open it on the phone and allow your browser or file manager to install unknown apps when Android asks.
- Android 10 or newer is required.

### Signing (so updates install over the old version)

Without a signing key, CI builds a debug APK signed with a throwaway key that changes on every run,
so each new build has to be installed after uninstalling the old one. To fix that, create a keystore yourself
and add these repository secrets: `GRABBER_KEYSTORE_BASE64` (the .jks file, base64), `GRABBER_KEYSTORE_PASSWORD`,
`GRABBER_KEY_ALIAS`, `GRABBER_KEY_PASSWORD`. CI then builds a signed release APK.

```sh
keytool -genkeypair -v -keystore grabber.jks -alias grabber -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 grabber.jks
```

Keep the .jks file and passwords somewhere safe and out of the repo.

## Project layout

- `core/`: plain Kotlin logic with unit tests (quality options, yt-dlp arguments, link parsing, sizes).
- `app/`: the Android app (Jetpack Compose UI, Room history, WorkManager background downloads, Coil thumbnails).

Build locally with Android Studio, or `./gradlew :core:test :app:assembleDebug`.

## License note

youtubedl-android is GPL-3.0, so if you ever share this app, share its source under GPL-3.0 too.
