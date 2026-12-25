# Phone pairing page

The installed APK serves the HTML and bundled JavaScript directly from app/src/main/assets/pair. There are no CDN requests. The only external link opens TMDB settings in a separate tab. Use only a trusted private network. The local HTTP page does not authenticate the TV to the browser against an active network attacker.

The QR fragment carries a random 32-byte session key. Browser code removes the fragment from the address bar, then encrypts the six-digit comparison code and token with AES-GCM using a fresh 12-byte IV. The TV accepts a single authenticated submission, closes the listening socket, and waits for remote approval before validating the token over HTTPS and replacing the saved credential. Each attempt is bound to the TV’s active private IPv4 LAN address. The listener expires after five minutes and closes when the pairing screen stops. A pending code expires after 90 seconds of inactivity.

The subtitle transfer screen uses a separate one-use session and subtitles.html. The phone sends a UTF-8 SRT or WebVTT file up to 2 MB. This session never writes a TMDB credential. Only the TV renders the imported file, which is held in memory during playback.

The JS source is phone.js. Rebuild the committed bundle with Node and npm in this directory:

```sh
npm install --no-save --package-lock=false @noble/ciphers@2.1.1 esbuild@0.25.12
npx --no-install esbuild phone.js --bundle --minify --target=es2020 --outfile=../app/src/main/assets/pair/pair.js
```

Include the MIT license for noble-ciphers alongside the source and in distributions. Avoid logging QR fragments, request bodies, passwords and tokens. The JavaScript bundle and HTML ship inside the signed APK. Changing them requires a new release.
