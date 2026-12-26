<p align="center">
  <img src="assets/nicorier-icon.svg" width="88" alt="Nicorier app icon">
</p>
<h1 align="center">Nicorier</h1>
<p align="center"><strong>An unofficial Niconico video client for Android.</strong></p>
<p align="center"><a href="README.md">日本語</a> · English</p>
<p align="center"><a href="https://github.com/inaho-tech/Nicorier/releases">GitHub Releases</a></p>

## About

Nicorier brings Niconico search, playback, comments, playlists, and offline downloads together in an Android app. It uses Kotlin, Jetpack Compose, and Material 3.

## Features

- Hourly, daily, weekly, monthly, and all-time upload windows ranked by cumulative views from the Snapshot Search API
- Keyword, tag, and video ID search
- Fullscreen, mini-player, picture-in-picture, and background playback
- Synchronized comments, scrolling comments, and extra historical comments with login
- Offline playback with downloaded thumbnails and comments
- On-device playlists, history, and channel follows

## Build

Install Android Studio, JDK 17 or later, and Android SDK Platform 37.

```powershell
.\gradlew.bat :app:assembleDebug
```

## Updates

Check for updates on launch or from Settings. Nicorier reads [GitHub Releases](https://github.com/inaho-tech/Nicorier/releases) and opens the Android installer for a compatible release APK.

## License

Nicorier is licensed under the [GNU General Public License v3.0](LICENSE). Third-party notices are bundled under [assets/licenses](app/src/main/assets/licenses).

## Author

[Inaho Tech](https://github.com/inaho-tech)
