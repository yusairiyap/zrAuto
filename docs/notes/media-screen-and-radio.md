# Android Auto's media screen, YouTube radio, New releases, Recently played

Built December 2026. The parts that only a car can show are listed at the end: nothing here had run in one when this was written.

## Two car screens, do not mix them up

- **The app's own car screen** (`MainCarActivity`): our window, all features. Android Auto gives it a display that ends at its bar: the user's log
  has `HOST window shape | window=1146x720@0,0 display=1146x720 bars=0,0,0,0`, every inset 0. Nothing in `aauto.aar` asks for another size, so
  **it cannot be stretched behind the bar from inside the app**.
- **The media screen** (what the Now playing widget opens): Android Auto draws it, bars, stretch and all, from the lists `FermataMediaService`
  gives as a `MediaBrowserService`. This is how Spotify's is made. Before, it got the library's own folders: opaque tab pictures (Android Auto
  colours a tab's icon by its shape, so they were black squares) and tabs the user had hidden.

## `media/service/CarBrowser`

- Only for Android Auto's clients (`CARS`), unless "Simple folder list" (`CAR_CLASSIC`) is on; every other browser still gets the library.
- Four tabs, the most Android Auto shows: Home, Recents, Browse, Library. Icons are white shapes on nothing (`IconTile.tab`).
- Rows are `..._CONTENT_STYLE_GROUP_TITLE`: items with the same title **must be next to each other**, or the heading comes twice (tested).
- Ids start with `car:`. `car:play/<list>/<key>` plays the whole list from that song (`MusicPlayer.playList`), `car:shuffle/<list>`,
  `car:radio/<station>`, `car:list/<library id>`. Parts are URI-encoded.
- Pictures: `IconTile.uri` is a `tile:<icon>:<colour>:<version>` address that `FermataContentProvider` draws when asked.
- Lists are told to have changed 1.2 s after the last change (`changed`), and never before a car has asked for something.
- Buttons on songs (Start radio, Add to queue) only where Android Auto says it takes them (`..._CUSTOM_BROWSER_ACTION_LIMIT`).
- `TopToast` is not visible there: while something is looked up with nothing playing, `MediaSessionCallback#showLookingUp` / `#lookUpFailed`
  say so through the playback state.
- **No window of the app** (`MusicPlayer.playbackActivity() == null`): YouTube's page has nowhere to play, so the song is played directly by ExoPlayer
  (`YtDirect`, `MusicPlayer.startWithoutWindow`, `MusicTrackItem#prepareSource`). The address is good for hours, not for ever: asked again after 3.
- Log lines: `HOST media screen connected / list / play / search`, `MUSIC play without the app's window`.

## `discover/`

- `PlayHistory` (a song counts after 20 s; not in Private Mode), `NewReleases`, `RadioPlayer` (recent stations) keep their lists in their own
  `SharedPreferences` (`SongStore`). `Discover` listens to the session, with or without a window.
- **Radio**: `YoutubeMusic.radio` posts `next` as `WEB_REMIX` with `playlistId: "RDAMVM" + id`, `params: "wAEB"` (50 songs), YouTube's own Mix (`"RD" + id`)
  if that fails. The continuation brings many repeats, so ids already queued are dropped. As music it is the Music queue, filled up when fewer
  than 5 songs are left; over a watched video it is Up next. The playing song goes on, only what follows changes.
- **New releases**: the 25 artists played most (history, Favorites, playlists, downloads), each channel's feed `feeds/videos.xml?playlist_id=UULF...`
  (no Shorts), 35 days, two per artist, twice a day. With nothing to go by: YouTube Music's "New music videos" (`isGeneral`).
- These endpoints are not an official API: every call has a quiet way to fail.
- **Where it shows in the normal app**: Home widgets `new`, `radio`, `recent` (`SongsWidget`: covers in as many rows as fit, or a list), "Start radio" in every
  YouTube song's menu (`RadioMenu`), `Action.START_RADIO`, the page `DiscoverFragment` (Settings > Interface > Music discovery: New releases, play history).
  **Shared settings go there**, never in `CarMediaFragment` (Android Auto media screen), which only has that screen's own tabs and rows.

## Tests

- `tools/gw app-tests --tests "*CarBrowserTest"` asks as Android Auto does and plays what it taps; `DiscoverTest`, `YoutubeMusicTest`.
- `SHOTS=<dir> tools/gw app-tests --tests "*DiscoverShotsTest.phone"` draws the widgets (needs the covers of `tools/pictures/covers.js`), one test at a time.
- **Not covered**: how Android Auto lays the lists out, and the direct stream (YouTube's media servers could not be reached from the cloud session).

Sources: https://developer.android.com/training/cars/media/create-media-browser/content-hierarchy , `.../content-styles` , `.../custom-browse-actions` ,
https://developer.android.com/training/cars/media/enable-playback
