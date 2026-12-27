# Android app

TurboKeep for Android is a native app (Jetpack Compose) with the same pages as the browser: Home, the Archive, the Bin and Settings along the bottom, search along the top. It adds **home-screen widgets** and a **share target**. It talks to **your server** with a token of its own, which you can revoke.

## Install
1. On the phone, open the repository's **Releases** page on GitHub and download the newest `turbokeep-<version>-android.apk`.
2. Open it; Android asks once to allow *install unknown apps* for the browser or file manager you used.
3. Open TurboKeep and pair it with a code (below), or type your server's address (`https://keep.example.com` through a tunnel, or `http://192.168.1.20:47901` on your home network, which only works at home) and sign in.

The app checks for a newer release when it opens and offers it in **Settings > This app > Android app**; Android always asks you to confirm an install. While the repository is private, that card has a field for a GitHub token with read access.

## The widgets
Long-press the home screen, **Widgets**, **TurboKeep**. There are two.

**TurboKeep list** shows your **tasks in your own order** (the order you dragged things into in the app; pinned first; overdue dates in red), or **the notes of one tag**. Every pixel is items, each in its own outlined card; two small round buttons float over the corners:
- The top-right button shows a **gear** while it opens the widget's settings and the **open arrow** when it opens the app. The settings are a small window (tap anywhere outside it to close it): **Show** (tasks, or a tag), **text size** (down to 50%), the **space between items** (down to -10 dp: below 0 the cards lose their own padding, a list cannot overlap its rows, so at the lowest they touch), **button size** (Android 12 and later), **colours** (the theme: *Match the app* wears whatever theme and light/dark the app is showing, *Match the phone* uses the TurboKeep light or dark pair, or pick one of the turboengine palettes, such as TurboKeep, Slate, Nord, Dracula, Gruvbox or Spotify; the **font** of an engine style; an accent that overrides the theme's; how see-through the background is; square, rounded or very round corners; outlines on the items on or off; they apply to both widgets). A widget cannot use the app's web fonts, so the nearest font Android has is used (Roboto for Inter, a condensed face for the condensed styles, monospace for the pixel ones), **show the tags on items** (off by default; due dates always show), the **order**, and **Open TurboKeep** and **Server and Cloudflare Access**. If you turn off *The open button shows these settings first*, the button goes straight into the app; the settings are then one long press on the widget away (**Reconfigure**, Android 12 and later). The same window opens when you add the widget, so you pick tasks or a tag right then.
- **Refresh** (bottom right) always works, even when the list is empty, shows a spinner while it runs and says what happened ("Updated", or "Could not reach the server"). The widget also refreshes by itself every 30 minutes, whenever you change something in the app, and whenever you leave the app.
- **Tap an item** and it opens over the **whole widget** (no scrolling, the buttons are hidden): its description, with two buttons floating over the text. For tasks: **Complete** (top right; finishes it) and **Send to tags** (bottom right; an item that already has tags goes straight to them, one without opens the app on it with the tag picker ready). An item with no title of its own (or only the date the app put there) shows just its text. For a tag's notes: **Archive** and **Send to tasks**. **Tap the text** to close it again. Taps inside the widget never bring the app forward (even when it is in Recents); only the open button does. The widget picker previews the widgets small (2 × 2 cells).
- It uses the same API token as the app, which is made the first time you sign in (you will see "Android app" under Settings > Account > API tokens; delete it to sign the widget out), or which comes with a pairing code (below). If the widget says to sign in, open the app once.

**TurboKeep note** shows **one note**, chosen when you add it (or later with Reconfigure), as lines that scroll when the note is long. **Open** (top right) opens that note in the app; **Refresh** (bottom right) as above.

## Pair the phone with a code
In a browser, open Settings > This app > **Pair a phone** and press **Make a code**. In the app press **Scan the code** and point the phone at the picture (the phone's own camera works too; then the app asks before it connects), or copy the code and paste it on the app's first screen (later: Settings > This app > Server).

- **Address:** use one that works from where the phone will be: the tunnel address for mobile data, not a home-network one.
- **Behind Cloudflare Access**, the phone needs a **service token**: your browser gets through with your own sign-in, a phone cannot. Save its Client ID and Client secret in the same card. It is kept on your TurboKeep server and goes into every code you make. The server tries it first and gives no code when Access turns it away.
- The code *is* the credentials: send it only to yourself. If it leaks, revoke *Paired device* under Account > API tokens, and rotate the service token if the code had one.

## Swipe an item
Swipe an item to the **right** to archive it and to the **left** to move it to the Bin (both with an *Undo*). **Settings > Items > Swiping an item** sets what each direction does: archive, bin, pin, edit, tags, due date, or nothing.

## Share into TurboKeep
In any app, **Share > TurboKeep** adds the shared text to your list.

## Behind Cloudflare Access
Setting it up is in [CLOUDFLARE_TUNNEL.md](CLOUDFLARE_TUNNEL.md). When the phone cannot connect, the app says so in a sentence; **Details** under it says which step failed:
- **It has no service token:** the code was made without one. Save the token in the browser's Pair a phone card and make a new code.
- **The service token is wrong, was replaced, or no Service Auth policy lets it in:** make a new token in Zero Trust, or add a policy with the action **Service Auth** that includes it to the application protecting **this** address (each hostname has its own), then save it and pair again.
- **This code's sign-in is no longer valid:** the token was revoked: make a new code.
- **Nothing answered:** the address is wrong, or cannot be reached from where the phone is.

## Good to know
- Exports (Settings > Import & export) are saved into the phone's **Downloads** folder.
- There is no offline mode: the app needs the server.
- Not verified on every phone. Reports of what breaks are welcome.
