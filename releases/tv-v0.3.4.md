Streambert TV 0.3.4 preview adds local QR pairing.

1. On the TV, open setup or the gear and select **Pair with phone**.
2. Connect your phone to the same trusted home network as the TV. Scan the new QR and open the page in your browser.
3. Copy the long API Read Access Token from TMDB settings, paste it into the phone page and tap **Send to TV**.
4. Confirm on the TV only when both screens show the same six digits.

The TV serves the page locally over HTTP. The phone encrypts the token before sending it. Use trusted Wi-Fi only. Each QR expires in five minutes or after one submission. If guest Wi-Fi or a VPN blocks the page, use your main network or enter the token manually.

Existing tokens and watchlists stay in place when upgrading the signed 0.3.3 release. There is no need to pair again unless you want to change the token.
