# Streambert TV review

The combined build is **0.8.0-preview** (APK 15). It includes the redesigned player from **0.5.0-preview** (APK 14). APK 13 was an earlier design. Neither new milestone has been published.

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

The physical TV, live provider behavior, a real phone upload and a GitHub update to this local build still need review.
