# Streambert TV

Browse movies and shows, save favorites, and pick up where you left off with an Android TV remote. Each profile has its own watchlist, viewing history, and playback settings.

**[Download the TV APK](https://github.com/Huythvu/streambert/releases/tag/tv-v1.0.10)** · [All releases](https://github.com/Huythvu/streambert/releases) · [Android source code](https://github.com/Huythvu/streambert/tree/tv/compose-preview/app)

![Streambert TV home with Whiteout selected and the offline catalog below](docs/tv/home.png)

| Movie details | Watchlist |
| --- | --- |
| ![Night Shift synopsis and resume controls](docs/tv/details.png) | ![Saved titles in the offline preview](docs/tv/saved.png) |
| **Preview player** | **First launch** |
| ![The Crossing with the timeline and playback controls](docs/tv/preview.png) | ![Connect TMDB, pair a phone, or open Offline preview](docs/tv/setup.png) |

*Rendered from the Android TV app at 1920 × 1080. The sample titles and simulated playback are from Offline preview. Select an image to see it full size.*

## Install on Android TV or Google TV

1. On a device running Android TV 8.0 or later, download **Streambert-TV-37.apk** from the [1.0.10 preview release](https://github.com/Huythvu/streambert/releases/tag/tv-v1.0.10) under **Assets**. You can also transfer the APK to your TV using a USB drive.
2. Open the APK with a file manager. If Android asks, allow that file manager to install apps, then choose **Install**.
3. Launch **Streambert** from the TV's apps menu. To try the remote and browse sample titles before connecting an account, choose **Offline preview**. Playback in this demo uses still images and a simulated timeline. Press **Back** from the demo home screen to return to setup.

## Connect your TV

TMDB supplies the catalog, descriptions, and artwork. You'll need a free TMDB account and an **API Read Access Token** for the live catalog.

1. Connect your phone and TV to the same trusted home network. Choose **Pair with phone** on the TV and scan the QR code with the countdown. Keep that screen open.
2. On your phone, open [TMDB API settings](https://www.themoviedb.org/settings/api). Copy the long **API Read Access Token** beginning with `eyJ`. The short API key won't work.
3. Return to the pairing page, paste the token, and tap **Send to TV**. Check that the six digits match on both screens before pressing **Confirm** on the TV.

| Connect your TV | Send subtitles during playback |
| :---: | :---: |
| <img src="docs/tv/index.png" width="320" alt="Phone pairing page with the TMDB token field and Send to TV button"> | <img src="docs/tv/subtitles.png" width="320" alt="Phone subtitle page with a file picker and Send to TV button"> |

If the page won't open, check for a guest network or VPN and scan a fresh code. You can also choose **Enter token** on the TV, paste the token with a keyboard, and select **Connect**.

## Watch a movie or episode

Open **Search** or **Browse**, select a poster, and press **Play**. For a series, choose a season and episode first. Return to **Continue Watching** on Home to resume, or open **Library** for your watchlist, favorites, and history.

| Remote button | During web playback |
| --- | --- |
| OK | Pause or resume |
| Left / Right | Skip back or forward 10 seconds with controls hidden |
| Up | Focus the timeline. Move left or right, then press OK to seek or Back to cancel |
| Down | Open controls for speed, subtitles, and player settings |
| Back | Close the controls, then press again to leave playback |

**Subtitles.** Press **Down → CC** to choose an available track. To use your own file, choose **Send from phone**, scan the QR code, and send a UTF-8 SRT or WebVTT file up to 2 MB. The TV clears the file when you leave playback.

**Playback issues.** Try **Retry** first. If Vidrift still fails, open the player settings and choose **Playback source → Backup sources**. Vidfast, Vidnest, and Aether are available manually by default. Availability, ads, captions, and video quality vary by provider. Only play content you have permission to access.

## Update without losing your library

Open **Settings → TMDB connection and updates → Updates**. Select **Preview** for preview releases, check for updates, then choose **Download update → Install** and confirm **Update** in Android. Keep the existing signed app installed to preserve profiles and history.

## Build the TV app

The Android project lives on [tv/compose-preview](https://github.com/Huythvu/streambert/tree/tv/compose-preview). The default branch contains the desktop project. For the TV build, use JDK 17, Android SDK 35, and Build Tools 35.0.0.

```bash
git clone --branch tv/compose-preview https://github.com/Huythvu/streambert.git
cd streambert
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

On Windows use `gradlew.bat`. The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Use a separate test device for debug builds because their signing key differs from the release key.

[TV development guide](https://github.com/Huythvu/streambert/blob/tv/compose-preview/TV-PREVIEW.md) · [Phone pairing and privacy](https://github.com/Huythvu/streambert/blob/tv/compose-preview/pairing/README.md) · [GPL-3.0 license](LICENSE)

Based on [Streambert](https://github.com/truelockmc/streambert). This product uses the TMDB API but is not endorsed or certified by TMDB.
