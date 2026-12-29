# Streambert TV review

## 1.0.10-preview — Build 37

- Manually select Vidfast. Check for pop-ups and overlays at startup,
  during pause/resume, after a ten-second seek and between episodes.
  Repeat on the Sony TV. The default provider order is unchanged.
- In the Android 10 test app with WebView 139, Sintel decoded at 1920 × 1080.
  A third-party script host was blocked. A synthetic ad overlay and linked
  image dialog were hidden while the caption container, alert and ordinary
  dialog stayed visible. The same two test ads were visible under Build 36.
- On Vidfast with Sintel, select English (full). Verify dialogue at 1:55,
  switch Off, then reselect and reopen playback. The provider can also
  list English without the suffix, which failed to load during testing.
- Open player Settings during playback. Verify a single resolution readout
  above the menu. It should reflect the current video dimensions as they
  change, independently of the TV's display resolution.
- Network rules ship in the APK. The stylesheet uses browser selectors for
  late inserts. Older engines without :has() only get the simpler element
  rules. Unmarked overlays and ads embedded in video may still appear.

## Local 1.0.9-preview — Build 36

- During playback, open Settings and press Down to Vidrift streams. Press Up
  repeatedly until Subtitles is selected and fully visible. Repeat while a
  notice is visible or a subtitle file adds delay controls. Check the same
  behavior with the longer language list.
- Keep Vidrift as the default. Vidfast, Vidnest and Aether remain manual
  unless automatic backups have been explicitly enabled.
- Before adding a source, verify moving video at 1920 × 1080 across titles
  and repeated starts. Check for overlays at startup, after seeking and on
  episode changes. Verify D-pad control, resume and captions on the TV.
  An advertised quality option alone doesn't establish decoded resolution.

### Provider spot checks

Used a separate test APK with the TV WebView settings on Android 10.
The emulator updated WebView from 83 to 139 during the run. Candidate
URLs used the Vidrift player wrapper with the normal navigation restrictions.
Results describe short startup checks, not provider-wide availability.

- Vidrift played Sintel at 1920 × 1080 with advancing frames. Big Buck Bunny
  did not start in the first check.
- Vidfast decoded Sintel at 1920 × 1080 twice on WebView 139. Seek, pause
  and resume worked on the repeat run. The captured frames had no visible
  ad, but intermittent overlays were reported on the Sony TV.
- Vidnest showed no decoded frames for either test title within 18 seconds.
- Aether reported 1676 × 720 and a duration of 7,819 seconds for Big Buck
  Bunny (TMDB 10378). Treat this as a likely mismatch.
- With Sintel (TMDB 45745), [EmbedWave](https://embedwave.cc/) returned
  HTTP 522, [Stellar](https://stellar.rip/en/api) returned HTTP 403 and
  [Mapple](https://mappletv.uk/) produced no decoded frames during the check.
  None qualified for integration.

## Local 1.0.8-preview — Build 35

- Upgrade a profile that previously had Vidfast, Vidnest or Aether pinned.
  Check Settings → Backup sources defaults to Manual only. The normal player
  should start with Vidrift and offer a choice if it fails.
- Pick a backup on one episode. Check the warning, switch episodes and verify
  Vidrift is selected again. Automatic backups require a separate profile opt-in.

- On Home press Down once, then Up. The shelf should glide under the banner
  over 220 ms. Try both directions between Continue Watching and a poster row.
- Hold Down, reverse direction and release. The last focused row should settle
  without playing earlier transitions in sequence. Left and Right keep it level.
- Open details and return. The saved row should appear immediately.
- The vertical sidebar is a separate design study. This APK keeps the top bar.

## Local 1.0.7-preview — Build 34

- On a series with more seasons than fit onscreen, start at S1 E1. Up, Left,
  Right, Down should visit Season 1, Back, Season 1, then Episode 1. Move to
  Season 6 and repeat Up from its first episode. Check Left and Right from
  a later episode return to that same episode without changing the season.
- In the first Home row, move several posters over. Up should select Home
  and Down should restore that poster. Check the same round trip between
  the navigation bar and Discover filters, Library tabs and Search categories.
- From the first row of results, Up should reach the active category or
  Back on an expanded shelf. Left from the Search grid returns to the
  keyboard. Check that Right at the end of a full grid row stays put.

- Check Home on bright and dark artwork from normal viewing distance. The white
  focus ring should stay visible without changing poster size. Press Down then
  Right on several rows and check the row heading stays in place.
- Visit Discover, Library and Search. Check the red active indicator and white
  focus, including the keyboard, long filter values and the last row of results.
- Open a movie and a series. Check the title, rating, metadata links and action
  buttons against the backdrop. Browse several seasons and return from an episode.
- In Settings and the player, check longer option labels, selected language,
  and the distinction between focus and the saved value. Verify silent skips
  and timeline scrubbing with the Sony remote.

## Local 1.0.6-preview — Build 33

- On a movie, go up from Play and choose a genre, year or language. Check
  the filter in Discover, refine it and open a result. Back should retrace
  the grid, filters and original title without changing the main Discover tab.
- Open a director, cast member or collection. Check the posters and Back
  navigation. Cast & info includes additional credits and the trailer when available.
- On a series, move up from episode one. Hold Right through several seasons,
  pause on a tab and check the new episodes appear without OK. Down or OK
  should enter the season. Revisit a season to check its last focused episode.
- Check a long season on the Sony TV for remote response and artwork loading.
  Try a network interruption, then retry. Confirm unaired episodes stay unavailable.

## Local 1.0.5-preview — Build 32

- Cold-start several times with the network available. The first banner, poster focus
  and visible row should agree even if the Home feeds arrive out of order. Hold Left
  or Right, change rows, open details and press Back. Check Search and Live Discover.
- Home waits for focus to settle before downloading banner art and logos. The image
  cache scales with the device's memory class. On a low-memory device check that
  artwork reloads after returning from standby.
- Open several episodes of a single season and try Next, Previous and resume. Details,
  seasons, episodes, logos and related titles have separate bounded caches per client.
  Concurrent requests for the same key share a fetch. Errors are not cached.
- History and Watched are built in one background pass. Confirm a recently started
  episode can appear in History while a completed one remains in Watched.
- On a network media error during playback, the player attempts one reload at the
  confirmed position before normal fallback. Test Home and resume, rapid source
  switches and repeated exits. Verify sound stops when leaving the player.
- To compare rendering, focus the first Trending movies poster in the emulator,
  set ANDROID_HOME and run `scripts/Measure-TvNavigation.ps1 -Serial emulator-5582`.
  The script sends six Right presses and six Left presses per run. Compare cold
  and repeated runs separately. Frame times do not measure remote input latency.

### Local Android 10 TV emulator measurements

The same six-right, six-left sequence ran three times per signed build on the
first Trending movies poster at 1080p with software rendering. A separate Build
31 run that started on the navigation bar was excluded.

| Build | Frame time p95, ms | App PSS, KiB |
| --- | --- | --- |
| 31 | 19, 18, 12 | 74652, 84104, 78044 |
| 32 | 11, 9, 10 | 86730, 82626, 82411 |

Build 32 trades some graphics memory for smoother navigation. It shortens the
focus animation and caches the Home backdrop layer on non-low-RAM devices up
to 1080p. These short runs do not establish physical TV or long-session performance.
An isolated player test simulated a media network error after seven seconds and
confirmed playback advanced from the restored position. Six WebViews were released
after detaching, with zero reported by Android after the final exit.

## 1.0.4-preview — Build 31

- Open Discover. Choose Genres, press OK on Action, then highlight Adventure. After
  350 ms the Preview heading should show both. OK keeps the genre. OK again removes
  it immediately. Change Match genres from All to Any and compare the results.
- Right browses the visible preview without saving it. Left from the first column
  or Back returns to the highlighted option. Left or Back from a submenu returns
  to the filters you kept. Up from the top of the rail returns to navigation.
- Try movies and TV, sort order, individual years, decades, minimum TMDB ratings
  and original language. Changing type clears incompatible genres. Reset filters
  restores popular movies. Search → Genre opens the same live genre list.
- Scroll past 20 titles, open details and press Back. Check focus returns to that
  title. Scroll quickly through genres, then stop. Only the last selection should
  update the grid. A failed request should keep the last posters and offer retry.
- The most recent 12 first pages are cached in memory for three minutes. Additional
  pages load only while browsing near the end of the grid.

## 1.0.3-preview — Build 30

- Check the red Streambert mark and name in the TV app drawer. On Search, enter the same
  letter twice and wait for results after each press. Focus should stay on that letter.
- Home mounts rows on demand. Move through several rows, open details and press Back.
  Cards retain episode, watched and progress indicators. Scores appear on banners and details.
- Anime tries AniList, then IMDb via Cinemeta, then TMDB. Other titles try IMDb then TMDB.
  No score appears before release. Public ratings use up to 100 memory entries and 2,000 SQLite
  rows shared across profiles. First-choice scores refresh after a day for recent releases
  or seven days for older titles. Network failures retain the previous score when available.
- Choose Audio in profile settings or Audio track in the Vidrift player. Try Japanese audio
  with English captions, then another episode. Languages depend on the stream. Check CC Off,
  size and color across restarts. A missed resume seek retries twice before timing out.
- Finish an episode. Check Continue Watching for the next available unwatched episode.
  Up Next offers Play or Resume and episode details. The ten-second countdown runs only
  with autoplay enabled, the app in front and the play action focused.
- Embedded players filter known advertising and tracking hosts from the desktop list.
  Test video, subtitles and seeks on each source. Same-host and in-video ads can remain.

## 1.0.2-preview — Build 29

- On Vidrift, change subtitle size, color and background. Skip ten seconds in each direction
  with the controls hidden and check that captions stay near the bottom.
- In the player settings, check Audio track and Vidrift streams. Available choices vary by
  title and stream. If the wrong video plays, change streams or choose Source → Vidfast.
- Auto tries Vidfast after Vidrift by default. A remembered working source can go first.
  A playable but incorrect video won't trigger automatic fallback.
- Test Vidfast with both a movie and an episode. Check seeking and CC → Request language.

## 1.0.1-preview — Build 28

- Home adds Cinemeta popular movies, popular series, popular anime, new releases and highly rated
  movies (IMDb 7.5+ from Featured). Catalog artwork uses MetaHub when TMDB art is absent.
  Discover filters still apply to TMDB. Anime uses AniList on focus.
- Recommended for you blends TMDB results for up to three profile titles, excludes history and
  saved titles, and boosts high IMDb scores by up to four positions where catalog scores exist.
  Because you watched uses the latest history entry and excludes the first eight recommendations.
- Start with a comfortable TV volume. The player restores embedded muted or near-zero audio at
  startup. Settings → Restore player sound manually resets the embedded player to full gain.
  Android system volume stays unchanged.
- In CC, choose a listed track directly. Vidrift also offers Request language to reload at the
  current checkpoint with a preferred language. It cannot guarantee a track exists. Hardcoded
  subtitles cannot be removed.
- Android 10 emulator checks covered Cinemeta rows, season navigation, zero-volume recovery in a
  test video and switching Vidrift subtitles on Spirited Away between English, Arabic and Off.
  Physical TV sound still needs verification.

## Local build 27 — player

- Enable Play next episode in Settings. At the end of an episode with a released successor,
  check the artwork and ten-second countdown. Focus Cancel to pause, select it to stay on
  the next episode's details, or choose Play now. Backgrounding should suspend the timer.
- Change size, text color and background in Settings → Subtitle appearance or the player gear menu.
  Check a second profile retains its own settings. File timing controls are specific to imports.
  Provider-rendered subtitles may ignore WebVTT styling.
- In Auto mode, a stalled stream with a remaining source switches after 12 idle samples.
  Startup and final or manually selected sources retain the 25-sample limit. Check that a paused
  video stays paused and a switch keeps speed, imported subtitles and their delay for that episode.
- Verified with an isolated Android 10 test app using generated video and sample artwork.
  Autoplay, cancellation, a frozen source, recovery and styled English captions passed.
  Live provider behavior on a physical Sony TV remains to be tested.

## Local build 26 — ratings

Focus a title briefly to load its score. TMDB remains the source for Discover sorting and filters.
Movie and series lookups send the IMDb ID and media type to Cinemeta. Japanese animation lookups
send the title to AniList and check year and format locally. Missing or ambiguous matches retain TMDB scores.
Only TMDB receives the viewer's TMDB credential. Scores are cached in memory per profile session.
Anime scores describe the matched entry for the original release year, not each subsequent season.

On the Android 10 emulator, Home showed IMDb and Attack on Titan showed AniList in build 25.
Build 26 drops the discontinued [Jikan public API](https://github.com/jikan-me/jikan-rest/issues/613).
Review third-party usage terms before public distribution. No NyanTV service or account is required.

The [public preview](https://github.com/Huythvu/streambert/releases/tag/tv-v0.8.0) is **0.8.0-preview** (APK 15). The checklist below covers this version. The local **1.0.0-preview** changes are listed separately at the end.

## Checked locally

- The signed APK installed over 0.4.0-preview on Android TV 10 without uninstalling. A dummy token reached QR confirmation and was canceled before contacting TMDB.
- All 49 release unit tests passed. Coverage includes metadata parsing, title and episode identity, provider routing, progress, search and filter requests, recommendations, subtitle parsing and pairing.
- An isolated test app used sample TMDB responses and a generated video with two real WebView subtitle tracks. The Android TV remote selected English, Swedish and Off. A simulated phone sent an encrypted sample SRT over the emulator’s virtual network, and the TV rendered the text.
- The test app exercised previous and next across seasons, countdown cancellation and automatic advance, genre filters, Favorites, Mark watched, and profile isolation.

## Sony TV review

1. Check that the existing watchlist and Continue Watching appear under Home. Start an unfinished movie, skip ten seconds in each direction and check that Streambert stays hidden.
2. Pause with OK. Check the center button, then use Up from hidden playback for the timeline. Hold Right, cancel with Back, then repeat and confirm with OK.
3. Use Down and move right to CC. Try each provider with a title you can play. Record which tracks it exposes, whether the text appears and whether Off works. Some players use a separate subtitle system inaccessible to Streambert.
4. Choose Send from phone. Use trusted Wi-Fi, match both codes, confirm, then resume playback. Check subtitle timing and size under the gear. An imported file applies only to the current playback session.
5. Test a series with several seasons. Check that previous and next match the actual episodes. Try Library → Play next episode near the end of a video. Check both Cancel and the full countdown.
6. Try Browse filters, For you, More like this and recent searches with the live TMDB connection. Create another profile and confirm the Home profile’s library is unchanged.

The physical TV, live provider behavior, a real phone upload and a GitHub update to 0.8.0 still need review.

## Local 1.0 preview

### Browsing in build 23

- **Home** shows a preview as you move between posters. See all is the last card in a row. Customize Home rows under Settings. Continue Watching, Watchlist, For you and Favorites appear when populated.
- **Discover** has filters above the grid. New pages load as you approach the last row. Open a movie and return to check that focus stays with the poster. Back from deep in a grid returns to its top.
- **Library** includes Watchlist, Favorites, Continue Watching, History and Watched. Select the sort control to cycle through default order, A-Z and newest release year. Autoplay and TMDB connection and updates are under Settings.
- **Search** accepts the remote letter pad, physical keys, system keyboard and voice input on devices with a speech recognizer. Search text goes to TMDB after a short pause. Opening a result saves that query to the active profile. People opens a filmography.
- **Series** shows the season tabs and episode list in a separate panel. Check progress, watched status and upcoming dates against the selected season.

### Playback and profiles

APK 16 passed 55 unit tests and installed over APK 15 on an isolated Android TV 16 emulator. A separate generated video and sample catalog were used to exercise the toolbar, hidden skips, CC, season transitions, cast browsing and Home focus restoration. Live streams, external trailer handling, profile deletion and real-device behavior still need testing.

1. From hidden playback, press OK to pause or Down to focus play/pause. Speed sits on the left. Previous and next appear beside play/pause when available. CC and Settings sit on the right. Check hidden ten-second skips and use Up for the timeline. Each tap seeks immediately. Hold for accelerated seeking. Back or OK dismisses the timeline and keeps the new position.
2. In Home, move down through movies, TV, your watchlist, top-rated movies and favorites. Empty personal rows are omitted. Return from details and check focus.
3. Use Cast & info to browse a cast member’s other work, a movie collection or an official trailer in an external YouTube handler. Availability depends on TMDB.
4. Open Settings from the top bar. Test autoplay, Auto priority, preferred captions, imported subtitle size and the shared startup profile prompt. The first entry opens TMDB setup and updates.
5. In Auto, try another episode of the same series. Last working prioritizes the last source that played for this profile. A fixed manual source still overrides Auto. Check video dimensions in player settings.
6. Create a disposable profile. Check deletion cancellation, then confirm removal and verify the original Home profile is preserved.

APK 18 removes the temporary Paste buttons from APK 17. Test Ctrl+V or Shift+Insert with a keyboard. Pasting replaces the full token or inserts at the cursor in other fields. For phone pairing, use a physical TV on the same local network as the phone. The emulator’s virtual Wi-Fi address is normally unreachable from a physical phone.

APK 20 covers new player pages until the video is ready and the provider controls have been suppressed. For each available source, test both directions with the TV overlay hidden. The video should jump ten seconds with no extra controls. Check Up, pause and resume, live seeking, and CC. Verify that captions remain readable after a skip. Repeat with a series and change episodes to check for a flash of old controls.

Keep the 1.0 preview local until approved for publication.
