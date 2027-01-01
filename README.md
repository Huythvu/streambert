# Streambert

Streambert is an Electron desktop app for Windows, Linux, and macOS. Browse movies, TV shows, and anime, play them through third-party sources, and keep a local library of saved titles, watch history, and downloads.

![Streambert home screen with trending titles](screenshots/trending.png)

## Get started

For a packaged app, download an [upstream Streambert release](https://codeberg.org/truelockmc/streambert/releases/latest). These builds may differ from this fork. To run the code in **Huythvu/streambert**, [start from source](#run-from-source).

| Platform | Installation |
| --- | --- |
| Windows | Run the `.exe` installer. |
| macOS | Open the universal `.dmg` and drag Streambert into Applications. |
| Linux (x64) | Install the `.deb`, `.rpm`, or `.pacman` package for your distribution, or make the `.AppImage` executable and run it. |

### First launch

1. Open [TMDB API settings](https://www.themoviedb.org/settings/api) and copy the **API Read Access Token**. Look for the long value beginning with `eyJ`. The shorter API key won't work. See the [illustrated TMDB guide](tmdb-tutorial.md) for help.
2. Paste the token into Streambert's setup screen. Streambert saves it locally. You can change it later in Settings.
3. Search for a title, open it, and choose a playback source. If a stream is unavailable, try another source. Language options, progress tracking, and download support vary by provider.

Choose **Skip for now** to open the app without a token. TMDB catalog features need a valid token and an internet connection. Your saved library and downloaded videos are available offline.

## Playback and downloads

- **Anime** uses AniList metadata and supports sources including HiAnime. With HiAnime selected, you can enable AniSkip to skip openings and endings when timings are available.
- **Subtitles** require a provider key for search and download. Add a free [Wyzie API key](wyzie-tutorial.md) under **Settings → Subtitles**, or enter a SubDL key to make SubDL the primary provider.
- **Controls** include keyboard shortcuts and gamepad navigation. You can also customize the home screen and enable autoplay for episodes.
- **Discord Rich Presence** is off by default. Enable it in Settings with the Discord desktop client running to show what you're watching on your profile.

### Set up video downloads

1. Download the [video downloader release](https://github.com/truelockmc/vid-dl-cli-only/releases/latest) for your operating system and extract the entire archive. Keep the executable and its `_internal` directory together. Make sure [FFmpeg](https://ffmpeg.org/download.html) is available for media processing.
2. Start playback and open **Download**. When prompted, select the extracted folder containing both the executable and `_internal`. On Linux, check that the binary has execute permission if Streambert can't find it.
3. Select an available stream and start the download. Open **Downloads** to track progress or play completed files.

<details>
<summary>More screenshots</summary>

![Series and episode selection](screenshots/series.png)
![Anime playback](screenshots/anime.png)
![Subtitle search](screenshots/subs.png)
![Video download options](screenshots/download.png)

</details>

## Run from source

Use [Node.js](https://nodejs.org/) 22.12 or newer with npm on a desktop system.

```bash
git clone https://github.com/Huythvu/streambert.git
cd streambert
npm ci
npm start
```

`npm start` builds the React renderer with Vite and launches Electron. For renderer development, run `npm run dev` in a second terminal and reload the app after a rebuild. The watcher only rebuilds files. Restart Electron after changing the main process or preload scripts.

### Package the app

Run the appropriate command from the project root after installing dependencies. electron-builder writes packages to `dist/`. Use the target operating system for the most straightforward build.

| Target | Command |
| --- | --- |
| Windows NSIS installer | `npm run dist:win` |
| Universal macOS DMG | `npm run dist:mac` |
| All Linux packages | `npm run dist:linux` |
| Individual Linux packages | `npm run dist:deb`, `npm run dist:rpm`, `npm run dist:arch`, or `npm run dist:appimage` |

`npm run dist` runs the Linux, Windows, and macOS builds in sequence. It requires a host configured for all three targets.

On Arch Linux, install `libxcrypt-compat` if you encounter a missing `libcrypt.so.1` error. If a package requires `http-parser`, it is available from the AUR.

## Code guide

| Area | Where to start |
| --- | --- |
| Electron window and renderer bridge | [index.js](index.js), [preload.js](preload.js) |
| React app and views | [App.jsx](src/App.jsx), [pages](src/pages), [components](src/components) |
| Catalog requests and playback sources | [api.js](src/utils/api.js) defines `PLAYER_SOURCES`, TMDB requests, and AniList lookups |
| Native playback, downloads, and subtitles | [IPC handlers](src/ipc), including [HiAnime](src/ipc/hianime.js) and [downloads](src/ipc/downloads.js) |
| Interface translations | [Locale files](src/locales) |

## Privacy and responsible use

Streambert stores settings, library data, and viewing progress locally. Catalog requests, playback, subtitle searches, and update checks contact external services. Those services may collect request data. The built-in ad and tracker blocker cannot block every request.

Streambert uses third-party providers and does not host their catalogs. The app is intended for educational and personal use. Only stream or download content you have permission to access, and follow applicable laws.

## Contributing and license

Read the [contributing guidelines](CONTRIBUTING.md) or help translate the upstream app on [Weblate](https://hosted.weblate.org/projects/streambert/).

Streambert is licensed under the [GNU General Public License v3.0](LICENSE).
