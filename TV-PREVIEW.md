# Streambert TV preview

## Install and update

Download the signed APK from [TV releases](https://github.com/Huythvu/streambert/releases). The signed edition starts at 0.3.3. The 0.1–0.3.2 debug previews require a one-time uninstall before switching signing keys. Uninstalling removes local data. Keep your TMDB token available and record any saved titles first.

Open the gear, then **Updates**. The initial TMDB setup screen also has this button. Preview includes prereleases. Stable excludes them. Checks run on launch or resume at most once per six hours after a successful check. Manual checks ignore skipped versions. Android may require permission to install from Streambert. From 0.3.5, return after granting permission, choose **Download update**, then select **Install** after verification. Confirm **Update** in Android. If no prompt appears, press Back and try **Alternate installer**. On older signed releases, choose **Update now** again after granting permission. If the prompt never appears, install the signed APK manually over the existing app. Do not uninstall a signed release to update it.

## Publish a TV release

The Windows maintainer increments versionCode and versionName in app/build.gradle.kts and adds releases/tv-vX.Y.Z.md. Use a fresh three-part version for every publication, including stable promotions. Commit and push tv/compose-preview. With JDK 17, Android SDK 35, PowerShell and authenticated GitHub CLI available, run `./scripts/Release-TV.ps1` or add `-Stable` for a version without the -preview suffix. The script tests and builds before signing locally and publishing. The private key stays off GitHub. Signing requires the original Windows user profile and the signing directory in LocalAppData/StreambertTV. Back up the keystore and recovery password separately in secure storage before migrating computers. The DPAPI file alone is not portable.

The updater reads the first 100 GitHub releases and considers published tv-vX.Y.Z tags with an uploaded Streambert-TV-CODE.apk asset and a GitHub SHA-256 digest. CODE is Android's integer versionCode. The app checks package identity, version and signer before offering the file to the system installer.

Open the repository root in Android Studio with JDK 17, Android SDK 35 and Build Tools 35.0.0. The Gradle project builds only the Android app. The older Electron files are still present for reference during this prototype.

On Windows run `gradlew.bat :app:assembleDebug :app:testDebugUnitTest`. On macOS or Linux run `./gradlew :app:assembleDebug :app:testDebugUnitTest`.

Install the debug APK on Android TV 8.0 or later with `adb install -r app/build/outputs/apk/debug/app-debug.apk` on a connected test device. Launch Streambert from the TV launcher.

## Review build 0.8

The original profile is Home. The person icon lets you create, rename and switch profiles. Each profile keeps separate favorites, viewing progress, watched titles, searches, watchlist, source and playback settings. Everyone uses the same TMDB connection and can select any profile. These are convenience profiles without access controls.

Browse offers popular and top-rated lists and filters by media type, genre, year, rating and sort order. The results row has page controls. For you combines TMDB recommendations for up to three titles drawn from favorites, history, progress and saved titles. More like this uses the current title. These actions request recommendations by numeric title ID from TMDB.

Use Library for Watchlist, Favorites, History and Watched. The same menu lets you opt into a ten-second next-episode countdown. Clearing viewing history asks for confirmation and removes the current profile’s watched status and resume positions. Search has a separate recent-query list and clear action.

## Movies and series

Version 0.3.1 fixes a collapsed WebView viewport. For playback regression checks, inspect the emulator window directly. Verify a visible scene, pause and seek ten seconds, and check that the picture changes. The decoder clock can advance even when video height is zero. Protected Android screenshots alone cannot confirm a black screen.

Open **TV shows** for trending series or use Search for movies and shows. Select a season, choose an episode and press Play. The watchlist saves a series once. Episode progress stays separate for each season and episode. Next episode opens the next available entry, including across seasons. At the end of playback Streambert opens the following episode’s details when available.

**Web player controls**

- Press OK to play or pause. Left and Right skip ten seconds without showing Streambert controls.
- Press Up to focus the timeline. Left and Right preview a new time. Hold to move faster, press OK to confirm or Back to cancel.
- Press OK to pause and reveal the center controls. On a series, use Left and Right from Play to choose the previous or next episode.
- Press Down during playback for 30-second skips, speed, CC and Settings. Source is inside Settings. Press Back again with controls closed to exit playback.
- Choose CC for embedded subtitle tracks, Off or a UTF-8 SRT/WebVTT file. Use Send from phone on trusted home Wi-Fi or the TV file picker if installed. Local files stay in memory during the current video. Adjust their timing and size in Settings.

Build 35 starts with Vidrift. If it fails, choose Retry or open Playback source → Backup sources. Vidfast, Vidnest and Aether may show ads that cannot be closed with a TV remote. Manual choices last only while viewing the current movie or episode. Old source preferences and last-working records no longer start a backup automatically.

Settings → Backup sources defaults to Manual only for every profile. To allow automatic fallback, select Automatic after Vidrift fails. The player then tries Vidfast, Vidnest and Aether in order, resuming from the last confirmed position when possible. A manual selection overrides this setting.

On the Home screen, **Continue Watching** shows unfinished movies and the most recently viewed unfinished episode of each show. Progress is local to the current TV profile. It is saved about every five seconds and on exit. The row omits the first five seconds and titles at or past 95% of their runtime. Open details to **Resume**, **Start over** or **Remove from Continue Watching**. Direct links and the offline demo stay separate.

Web players receive the numeric TMDB ID and, for series, the season and episode numbers and make their own network requests. They never receive the app's TMDB credential. Only play media you have permission to access. Availability, ads, video quality, captions and regional restrictions depend on the provider. The app blocks new windows, filters known ad hosts and restricts top-level navigation to the selected movie or episode. In-page overlays may still appear. Players that hide video in nested frames may be inaccessible to remote controls or time out. Resume depends on a visible video element with a finite duration and support for seeking.

**Source → Open direct link in Media3** still plays your own HTTPS MP4 or HLS link. Streambert doesn't save this URL. A provider page is HTML, so it uses Android System WebView instead of Media3.

Desktop references are `src/utils/api.js` (source list, default and URL options), `src/utils/useSourceId.js` (ID mapping), `src/pages/MoviePage.jsx` (player lifecycle), and `index.js` (Electron interception). The three selected routes require only a TMDB ID. DeVideoSrc and KinoHub require alternate IDs, VidSrc and Frembed depend on desktop interception, and HiAnime is a separate workflow. Vidfast and Vidlove failed initial connectivity checks.

## Connect TMDB

From version 0.3.4, choose **Pair with phone** on the setup screen or under the gear. Use the new QR that has a countdown. Keep the TV on that screen. On your phone, open TMDB settings, copy the API Read Access Token, return to the pairing page and select **Send to TV**. Compare the six digits on both devices before pressing **Confirm**. You can cancel without changing the saved token.

Use your trusted home network. The TV can be wired or on Wi-Fi. Both devices must be able to reach each other over private IPv4. Guest networks, client isolation and VPNs may block pairing. The phone page is served over local HTTP and encrypts the token before sending. See [pairing notes](pairing/README.md).

### Keyboard alternative

1. Choose **Get a TMDB token** and scan the settings QR on a phone or open [TMDB API settings](https://www.themoviedb.org/settings/api). Sign in and copy the **API Read Access Token**. The shorter API key and a TMDB password will not work. The QR contains only the settings URL.
2. Select **Enter token**. Use the keyboard of a [paired Google TV remote](https://support.google.com/chromecast/answer/11221499) to paste if supported. A hardware keyboard or the on-screen keyboard also works. Confirm with **Connect**. Avoid sharing the credential in chats or screenshots.
3. Streambert tests the token against weekly trending movies. If the connection drops, retry in the same dialog. The app encrypts the validated token with an Android Keystore key. Open the gear to replace or forget it. A failed replacement leaves the previous token intact.
4. Browse Trending, Popular and Top rated or select the magnifying glass to search. Each view loads one page of English-language results. Select a poster for details and save it to the local heart tab. Saved movies and series remain on this TV when you change tokens. TMDB provides metadata and images only.

This product uses the TMDB API but is not endorsed or certified by TMDB.

## Offline preview smoke test

Choose **Offline preview** from initial setup. Press Back from the preview home screen to return to setup.

1. Confirm Resume has initial focus. Move down and across the four sample titles. Check that the backdrop and summary follow focus.
2. Select a card. Save it, return with Back and open the heart in the left rail. Verify the title remains saved after a relaunch.
3. Choose Restart. The sample player uses a still image and simulated timeline. Pause, advance ten seconds and return to check the remaining time. No sample film is streamed.
4. Choose Open stream on Home. Use a direct HTTPS MP4 or HLS link you have permission to play. Test play, pause, seek and Back with the Media3 controls. The app does not persist the URL or track progress for external links.
5. Check retry behavior with an unavailable address. Press Home during playback and confirm audio stops.

The demo catalog works offline and stays separate from live movie playback. The app does not require the Electron process.
