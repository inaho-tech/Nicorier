<p align="center">
  <img src="assets/nicorier-icon.svg" width="88" alt="Nicorier app icon">
</p>
<h1 align="center">Nicorier</h1>
<p align="center"><strong>An unofficial Niconico video client for Android.</strong></p>
<p align="center"><a href="README.md">日本語</a> · English</p>
<p align="center"><a href="https://github.com/inaho-tech/Nicorier/releases">GitHub Releases</a></p>

## Screenshots

<table>
  <tr>
    <td align="center"><img src="screen-shot/Home.png" width="220" alt="Home and ranking screen"><br><sub>Home and rankings</sub></td>
    <td align="center"><img src="screen-shot/Search.png" width="220" alt="Video search screen"><br><sub>Search</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="screen-shot/Video.png" width="220" alt="Video playback screen"><br><sub>Video player</sub></td>
    <td align="center"><img src="screen-shot/Library.png" width="220" alt="Library screen"><br><sub>Library</sub></td>
  </tr>
</table>

## About

Nicorier brings Niconico search, playback, comments, playlists, and offline downloads together in an Android app. It uses Kotlin, Jetpack Compose, and Material 3.

Current development version: **0.9.24** (build 43).

## Features

- Niconico's official hourly, 24-hour, weekly, monthly, and all-time rankings by genre. Choose the startup period and genre in Settings
- Keyword, tag, and video ID search
- Fullscreen, mini-player, picture-in-picture, and background playback
- Synchronized and scrolling comments, plus a configurable multiplier for historical comments when signed in
- Offline playback with saved thumbnails and optional saved comments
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
