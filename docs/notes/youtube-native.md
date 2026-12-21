# Native YouTube (experimental) and the app-made fullscreen

Nothing here has run against live YouTube or on a device from the cloud session: the parser was run on recorded responses, `youtube_fill.js`
on a mock page in desktop Chromium. Check the Diagnostic log first.

## How it fits together

- **The page stays the player.** YouTube's page is loaded in the same WebView as before; the native screens are an opaque view over it. Clients
  that play the streams themselves need YouTube's SABR and PO tokens and break often, so that was not done.
- `ytbrowse/` (core module, so other tabs can use it): `YtApi` (InnerTube requests, cookies unless Private Mode), `YtParser` (finds renderers by
  key anywhere in the answer, old and new layouts), `YtBrowse` (feeds, trending, search, channel, playlist, watch page; blocking; 10 min cache,
  keyed by signed in or not, `clearCache()` on sign in and profile switch), `YtItem` / `YtPage` (the results).
- YouTube removed its general Trending page: Trending is the charts and the category pages (music, gaming, movies, live, podcasts).
- `YoutubeNativeView`: a stack of screens (12 at most), each with its own list. `FeedScreen` is any list; `WatchScreen` is the page of the video that
  plays. Settings: `YT_NATIVE_UI` (off by default), `YT_NATIVE_FULLSCREEN`. In car mode videos always go straight to fullscreen.
- `WatchScreen` leaves a hole; `onPreDraw` tells the WebView where it is (`YoutubeWebView#setInlineFill`, fractions of the WebView) and
  `youtube_fill.js` stretches the page's player there. **Never resize the WebView for this**: YouTube's player restarts. The bars don't collapse
  while it is shown (`collapsesBarsOnScroll`).
- `YoutubeFragment#nativeOverlay`: with the setting off (or its web version asked for), "Go to channel" puts the same view up for that channel only.
  It keeps music mode (`showKeepingMusicMode`) and goes away with the last back.
- Back never reaches `WebView#goBack()` while the native screens are up: that stops playback.
- A page only the website has (signing in, a pasted link) closes the native screens (`webShown`); Home in the tool bar brings them back.
- "Go to channel": `YtChannelMenu.addTo`, beside `YtDownloadMenu.addTo` in every single-item menu.

## App-made fullscreen

Chromium only lets a page go fullscreen from a recent touch on the page itself, so Now playing, Play as video and picture-in-picture were refused.
`YoutubeWebView#requestFullScreen` still asks the page first; refused, or no answer in 1.5 s, `YoutubeChromeClient#enterAppFullScreen` stretches the
player over the page and moves the WebView into the fullscreen container (`PageHolder`). After one refusal it is used at once until the app restarts.
Setting `YT_FULLSCREEN_APP`, on by default; the older tap workaround is only used with it off.

Log lines (YT): `page fullscreen refused`, `app fullscreen entered`, `app fullscreen left`, `native page loaded`, `native page failed`.
