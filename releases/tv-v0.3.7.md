Streambert TV 0.3.7 preview fixes a false signing certificate mismatch on Android TV 9 and 10. The updater now distinguishes an unreadable certificate from a different signing key. Both still block installation.

**If your current updater reports a certificate mismatch**, download **Streambert-TV-10.apk** from this release and install it manually over your existing signed Streambert TV app. You can upgrade directly from 0.3.5. Keep the existing app installed to preserve your token and watchlist.

Reopen Streambert and check that **Settings → Updates** shows **Installed 0.3.7-preview**. Leave the channel on **Preview** to receive future test releases.

Tested on an Android TV 10 emulator. All 24 unit tests passed.
