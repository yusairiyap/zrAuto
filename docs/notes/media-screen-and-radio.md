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
- **What cannot be played directly** (log of 44e8ded): videos "made for children" are given out to YouTube's iPhone and Android apps only
  (`YtStreamResolver.CLIENTS`; the first two answer "This video is not available"), and those addresses get a 403 without a token the app does not have.
  `YtDirect` remembers per song which apps were refused and never asks one again (it asked the iPhone one 6 times a song); with none left the song is
  `MusicTrackItem.isRefused` for 10 minutes. The next songs are tried (3), then the card says to open zrAuto on the phone, with the song that was asked
  for waiting for Play (`car_youtube_needs_app`). Not the connection's trouble, so `OfflineFallback.ON_STALL` does not come into it. An address that did
  play and is refused later is only too old: the same app is asked again.
- **A YouTube video outside the Music queue** (Favorites, a playlist, the last one watched) with no window: `MediaSessionCallback#playWithoutWindow` plays it
  as music with its list behind it. It used to go to MediaPlayer and VLC as the address of a web page, which "ended" after 4 s.
- **Search**: Android Auto searches at each letter, and what is tapped may be of an earlier search. `CarBrowser.found` keeps the last 150 results.
- A restored video whose title was never heard of is asked for (`nameResumed`), instead of showing its id.
- Log lines: `ENGINE needs the app's window`, `TRANSPORT YouTube video without a window: as music`, `HOST media screen connected / list / play / search`, `MUSIC play without the app's window`.

## `discover/`

- `PlayHistory` (a song counts after 20 s; not in Private Mode and not while listening is private), `NewReleases`, `RadioPlayer` (recent stations) keep their lists in their own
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

## First round in the car (26 December 2026), from the user's photos

- **Covers were squeezed**: Android Auto puts whatever it gets into a square. `provider/CoverArt` cuts the middle out (`cover:<address>`, drawn by the
  provider when asked, like `IconTile`), for the lists and the session's queue; the session's own cover is made square only while a car uses the screen
  (`MediaSessionCallback#forCar`), the phone keeps the wide one.
- **The brown square** in the player's header was the app's icon: `SmallIcon` / `TintableAttributionIcon` have to be a shape on nothing, both were the
  launcher picture (the phone's status bar showed a square for the same reason). Now `zr_mark`; `launcher_mono` for themed launcher icons.
- **"Continue listening" said it failed and went on with another song.** A song played directly has an address its server may refuse. Now: asked for in
  parts and through the same kind of connection it was resolved with (`ChunkedDataSource`, not Cronet), and when refused the same song is tried again from
  another address (`MediaSessionCallback#retryDirect`, `YtDirect.of(id, refused)`: sound and picture in one, then YouTube's next app), before it is ever
  passed over. The tile's id is `car:continue`, so it is the queue as it is when tapped. A position was dropped where a song's length is not known yet.
  The user's log showed it: `ENGINE engine error ... Response code: 403`, 4 s after the start (ExoPlayer tried the refused address again and again; it no
  longer does, `ExoPlayerEngine.RefusedPolicy`), and the same address again on the next tap. `direct stream refused` in a log says the new way was taken.
- **The Queue button showed one song**: the session's queue was only set when a song started with a new list, and never from YouTube's page or as a radio
  grew. `syncSessionQueue` follows the list of what plays (`getListItem`) and its changes.
- **Moods** play from YouTube Music's own playlists for the mood (`Mood`'s ids, `YoutubeMusic#playlist`, shuffled; the next one follows when it has played).
  They started from a search before, which finds almost only hour-long mixes: Workout found nothing at all, Road trip the same one song each time. YouTube's
  page of a mood (`FEmusic_moods_and_genres_category`) answers only some of the requests (seen from the cloud session), the playlists all of them, so their
  ids are kept in the app. Since the round below that is only for a user without any listening to go by; a search is still the last resort.
- A song that takes 10 to 20 s to begin, or a pause of that length after one, in YouTube's page may be YouTube's advert (`page paused during a switch`
  every 10 s, `ad=true` in the `PLAY` line).
- "Show the queue when playing" also counts for Start radio / Play in a row's menu (`MediaItemMenuHandler#onPlay`), and the New, Radio and Recent widgets have it.

## Moods, genres and the widgets, second round

- **Moods and genres** are one enum, `Mood` (`isGenre`); stations are `mood:<NAME>`, never kept among the user's own. They are made from what the user
  listens to (`MOODS_MINE`, on by default): `Taste` collects the YouTube songs of the history (plays, the last three weeks double), Favorites, playlists and
  downloads; `Taste#seeds` draws a few of them, others each time and of different artists; `YoutubeMusic#tuned` gives the radio of each tuned to the mood
  (`RadioPlayer#own`), and they take turns, songs by the user's own artists first. Going on, it is made anew from other songs.
- **`RDAT<code>v<videoId>`** is the list behind the buttons over YouTube Music's queue (Chill, Rock...). The codes in `Mood` were read from those buttons on 26
  December 2026. They work for songs that show no such button too, for most songs; an unknown pair answers with nothing, then the next song is tried.
  J-pop, Mandopop, classical and reggae have no short code: the plain radio of a song known to be of it, else YouTube Music's playlists.
- **Which genre a song is of**: the names of those buttons (`Station#tags`, matched by `Mood#isTag`), kept as `kind:<videoId>` and cleared with the history.
  `loadArt` asks for the songs listened to most, eight at a time. Genres played most come first (`RadioPlayer#genres`), and such songs are drawn 12 times
  likelier for that mood or genre; ones known for something else hardly (Chill from a metal song is no chill). Malay and Indonesian songs often have no
  buttons: they still seed everything, they only say nothing about the order.
- A search for "artist + mood" was tried first and was poor (covers, reversed versions). `RadioPlayer#isSong` leaves out mixes, clips and the like.
- **Covers**: `provider/StationArt` (`station:` addresses, for the app and the car): four album arts under the mood's colour and icon, a song's station its own
  art under the radio sign. Drawn once per set of pictures, then a file. The veil is light on purpose (the user asked to see more of the art).
- **States**: `RadioPlayer#getLoading` / `getPlaying`; `TileGlow` draws the ring that turns while a station loads and the lit edge while it plays. It only
  animates while loading. New releases: `refresh` tells how many songs are new, for the message.
  Its covers are dimmed (`SongsWidget#isAsked`) only while the user's own tap on refresh is being answered: the look every 12 h gives way to songs
  being started and can take minutes, and the row just looked greyed out.
- **Switched off**: the Radio widget has a switch for each (`moods`, `genres`); in the car the rows `MOODS` and `GENRES` (`CarRow`), off, leave Home and Browse.
- **`KEEP_STATIONS`** (`radio_keep`): whether a song a radio was started from stays among the stations.
- **Widgets** `new`, `radio`, `recent`, `most` go down to 1x1; one cell high they are a strip (`SongsWidget`). `most` is `PlayHistory#most` with the counts; an old
  `recent` card set to "most played" becomes one (`HomeModel`).

## Now playing in the car: the buttons, the length (second round)

- **The buttons beside play are the user's own** (`discover/CarButton`, page `CarButtonsFragment`: Settings > Android Auto > Now playing buttons): order and
  on/off in one string, `DiscoverPrefs.CAR_BUTTONS`. `MediaSessionCallback#addButtons` makes them; the phone's media card gets the same ones. Android Auto
  decides how many fit and puts the rest behind its own ⋮ panel, which the app cannot close, move or style.
- **Add to playlist** (`discover/CarPlaylist`): one tap, to `CAR_PLAYLIST`, else the list last added to, else a new "From the car". Library > "Add this song to
  a playlist" offers every list (`car:addto`). What happened is said by `carMessage`: an error *message* on a state that is not an error is shown as a
  notice, cleared after 4 s. No toast is seen there.
- **"0:00" and no seeking**: the length was read once as the song started, and stayed 0 if YouTube's page did not know it yet or showed an advert.
  `learnLength` asks again (0.4 to 60 s) and publishes it. `YoutubeWebView#getDuration` says 0 for an advert's length.
- **The heart saved "current"**: the session's item for YouTube is a stand-in (`youtube:current`), a Music queue entry another. Whatever is *kept* of
  what plays goes through `MediaSessionCallback#favoritable` / `Discover#playing`, never `getCurrentItem()`. `YoutubeAddon#getItem` answers nothing for the
  stand-ins' ids, so an entry saved by the old version is left out of its list. The heart also follows changes made in the app (`favoritesListener`).

## Tests

- `tools/gw app-tests --tests "*CarBrowserTest"` asks as Android Auto does and plays what it taps; `DiscoverTest`, `YoutubeMusicTest`.
- `SHOTS=<dir> tools/gw app-tests --tests "*DiscoverShotsTest.phone"` draws the widgets (needs the covers of `tools/pictures/covers.js`), one test at a time.
- `LIVE="<videoId>=<artist>,..." tools/gw app-tests --tests "*LiveRadioTest"` asks YouTube for real and prints every mood's and genre's songs (`MOODS=CHILL,ROCK`
  for some; needs `music.youtube.com`). `TasteTest`, `StationArtTest`. `StartTest` must run alone.
- **Not covered**: how Android Auto lays the lists out, and the direct stream (YouTube's media servers could not be reached from the cloud session).

Sources: https://developer.android.com/training/cars/media/create-media-browser/content-hierarchy , `.../content-styles` , `.../custom-browse-actions` ,
https://developer.android.com/training/cars/media/enable-playback

## Cleared apart, bars, hidden moods (December 26)

- **Recently played and Most played are cleared apart** though both are `PlayHistory`: `clearRecent` drops the time of a song (`Song.time` 0: not in `recent()`)
  and forgets the ones played once; `clearMost` sets `plays` to 0. For what was played lately ask `recent()`, not `list()` (that one is for the taste).
- **Most played has a bar** under the artist (`ShareBar`, `Tile.share`: against the song played most), in a list with the number at its end.
- **Hiding a mood or genre**: `Mood#isShown/setShown` (`DiscoverPrefs.MOODS_HIDDEN`), by chips in Music discovery or by holding one on the Radio card. `Mood.shown(genres)`
  is what to offer (card and car), `Mood.all` everything there is.
- **One cell high** the title is under the cover (`STRIP_NAME`), not beside it; without the height for that the covers go without.

## Covers or list row by row, and the names on Home's Now playing card (December 27)

- **Each row has its own look**: `CarRow#isList/setList` (`DiscoverPrefs.CAR_ROWS_LIST`), put on every entry as `..._CONTENT_STYLE_SINGLE_ITEM` (`CarBrowser#look`),
  which wins over the tab's own style. The Browse tab's groups follow the row of the same name, its two tiles New releases. The old single switch (`CAR_COVERS`) is only
  read: off means every row is a list until one is chosen. In the settings it is a button of the row (`ReorderListFragment.Row#option`), under the title on a phone.
- **A video's id as the title, no channel** (the user's log: `home media: new item ... to=youtube:_LfGOeoyf8Q` 2 s before `YT playing ... title=Suay`): the card shows the
  library item of the video, and the YouTube addon had never heard of a radio's song. The title came with the page, but the card took it for the same song and kept the id.
  Now: `MusicTrackItem#getFavoritableItem` tells the addon what the queue knows (`VideoTitleCache.fill`), `YoutubeVideoItem#isMediaDataValid` drops metadata read before the title or
  channel was known, and `MediaWidget#loadWords` looks again when the same song is reported again or the queue has found a channel. An id is never shown. `NowPlayingWordsTest`.

## Two switches for what is played

"Remember what I play" (`HISTORY`) is Recently played only; "Count my plays" (`COUNT_PLAYS`) is Most played and what genres, moods and New releases
learn from. With the first off a song's time is kept as a negative number: never shown, but `Taste` still knows it was listened to lately.

**The card before anything plays** ("zrAuto Media Service / Tap to open", dead buttons): `MediaSessionCallback#prepare` restores the last song paused, but its
metadata was dropped as stale (`publishMetadata` compared it with `getCurrentItem()`, null without an engine), so the card had only the service's label. Now the
restored item counts (`getResumeItem`), and `setResumeState` publishes its title, artist and cover through `buildMetadata`. After a stop nothing was restored;
`onCarConnected` (from `CarBrowser#root`, the simple folder list included) does it. **`CAR_LAST`** ("Show the last track", Android Auto screen settings, on by
default): off, the session is given no metadata until something plays (`sendMetadata`, `played`). The service's label is just "zrAuto" now.
`CarBrowserTest.theLastSongIsOffered`. Not confirmed in a car.

**"Your stations" in the car are the Radio card's** (`CarBrowser#stations`, the logic of `RadioWidget#tiles`): the radio of what plays unless it is one of them, and
the stations kept. The row used to be filled up with songs played most ("ones to try"); the user wants the two the same. `CarBrowserTest.theStationsAreTheUsersOwn`.

**Spotify's small cards (cover left, name right, two side by side) cannot be had from this screen.** A `MediaBrowserService` has four looks only, list, grid and the
two with icons (`CONTENT_STYLE_*` 1 to 4, still so in androidx.media 1.8.0 and media3 1.12.0-rc02). Those cards look like the Car App Library's `CondensedItem` in a
`SectionedItemTemplate` (in 1.8.0; the app has 1.7.0; `CondensedSection` came in the 1.9.0 alphas): another screen altogether, a `CarAppService` of category MEDIA with the
`MEDIA_TEMPLATES` permission, car API level 8 and our own browse and player screens. Google calls it beta, for Play's internal and closed testing tracks; whether
Android Auto shows it for an app that is not from Play is not known.

**The screen of cards, a trial, taken out again before 1.0.0** (the user's yes both times; the code is in commit `0977250`, to be had back with `git cherry-pick` if zrAuto is ever
installed through Google Play). What it was: A `CarAppService` of category MEDIA, "zrAuto cards", beside the
media screen and not instead of it. It is `enabled="false"` in the manifest; "Test the new card screen" (`CarMediaFragment#setCards`) switches the component itself,
so there is no preference and a backup does not carry it.
- `CardPages` draws `CarBrowser`'s own lists (`MediaSessionCallback#getCarList`), a tap goes through `onPlayFromMediaId`: nothing of the lists is written twice.
- What may be sent depends on `getCarAppApiLevel()`: 8 has rows and covers (`RowSection`, `GridSection`) and the player (`MediaPlaybackTemplate`); 9 adds cards, chips, banners,
  spotlight, progress bars, header pictures and the tab bar's end button. Google hides level 9 behind **Enable CAL Beta Features** in Android Auto's developer settings.
- Rules the library throws on: one `ChipSection` and only as the first section, three items at least in a spotlight, no empty title, an action button needs a colour.
- It needs `androidx.car.app` 1.9.0-alpha04, which the mirror service (`MirrorServiceFS`) uses too; the app is back on 1.7.0.
- `automotive_app_desc.xml` still has `template` commented out, as upstream does. Google's guide asks for it, but it is for the whole app and cannot be switched: if the
  car does not list "zrAuto cards", that is the next thing to try.
- Level 10 has video in the car's own player (`setVideoEnabled`, experimental), not used.
- Log lines: `cards screen opened | level=..`, `cards screen look`, `cards screen failed`. Tests: `tools/app-tests/.../auto/cards/CarCardsTest` (the library's test car, levels 7 to 9).
- **Tried in the user's car (27 Dec): never opened.** No `cards screen opened` in the log, and Android Auto's developer overlay said `Media App Type: MBS` (a media browser service).
  Google's testing page says why: "Unknown sources" is for media, messaging and parked apps and "doesn't apply to apps built using the Android for Cars App Library"; those have to come
  from Google Play (its internal test track or Internal App Sharing will do). Spotify has the cards because it does. Other sideloaded players report the same, one of them that Android Auto
  dropped the **whole app** once it had such a service, so do not add `template` to `automotive_app_desc.xml` in the APK build. Third-party installers that claim to be the Play
  store get mixed reports.

## Marks on the entries: on the phone, and how far (December 27)

- **Downloaded**: `CarBrowser#playable` puts `EXTRA_DOWNLOAD_STATUS` on every YouTube song that is on the phone (`#downloaded`; the queue's rows too).
  `YtDownloads` tells its listeners twice a second while it works, so the lists are only refreshed when the number of finished ones changes.
- **How far**: `discover/LongPlays` keeps the place in anything of 10 minutes or more, by `Song` id without its playlist's or Favorites' prefix
  (one place whichever list it is played from). It follows the playback states (`Discover#onPlaybackStateChanged`) and works out how far a skipped
  one got; nothing is kept for under a minute, and heard to 95% it is forgotten. The music queue itself only knows the place in its current song.
- A tap on a marked entry **goes on from there** (`MusicPlayer.playList(cb, items, idx, pos)`); the queue's rows and search results have no mark, as they
  start from the beginning. Only the car's media screen does this, the app's own lists still start such a track over.
- It belongs to Recently played: not kept while that is off or in Private Mode, cleared with it, in the same part of a backup (`long_plays`).
- Android Auto decides how the marks look. Tests: `CarBrowserTest.aLongOneGoesOnWhereItWasLeft`, `.aDownloadedSongIsMarked`. Not seen in a car yet.

## Private listening and Last.fm

- **Private listening** (`discover/PrivateListening`, pref `PRIVATE_LISTENING`, `Action.PRIVATE_LISTENING`, Settings > Privacy): one switch, like Spotify's private session. While
  it is on nothing goes into `PlayHistory` / `LongPlays` / the stations, nothing goes to Last.fm, and YouTube's page cannot report what is watched: `addon/web/yt/WatchReports` answers
  `/api/stats/playback|watchtime|delayplay` and `/youtubei/v1/log_event` itself, with a 204, for the page and for its service worker. Unlike Private Mode the user stays signed in and no
  page is loaded again. It stays on over a restart, and a card says so once when the app comes up. Anything new that remembers or reports what plays must ask `PrivateListening.isActive()`
  (which Private Mode counts for, too). **Not checked against a real YouTube account**: YT `watch report held back` (debug) says that it took one; the proof is YouTube's own history.
- **Last.fm** (`lastfm/`, Settings > Add-ons > Last.fm, `Action.LASTFM_TOGGLE` pauses and resumes): the user enters an API key and secret of their own, as with Spotify, because
  one built into an open source app would be everybody's. Since December 2026 Last.fm asks for Pro to *make* a key; keys made before, and the four methods used here, go on without it. Other
  open source apps (Pano Scrobbler, Web Scrobbler) ship one key of their maker, put in at build time. Login is last.fm's flow for desktop apps (`auth.getToken`, the page in the user's browser, `auth.getSession` once the app is in front
  again, `LastFm.onAppVisible`), which needs no address to come back to. `Scrobbler` listens to the session, with or without a window; `Play` is the rule (over 30 s, half of it or 4 minutes *heard*, up
  to 20 minutes long; a repeat counts again) and has no Android in it. A song during any part of which scrobbling was paused or listening was private is left out as a whole. What was
  heard waits in `ScrobbleQueue` (prefs `lastfm_queue`, up to 14 days) until there is a connection. Watched videos count when they look like a song (`SongName.looksLikeSong`, or a known Spotify
  original), what the Music tab plays always, a file when it has an artist. Login, key and queue are in no backup (`BackupPart`). LASTFM log lines never hold a key. **Not run against the real
  Last.fm.**
- Tests: `SongNameTest`, `PrivateListeningTest`, `LrcLibTest`, `LastFmTest`, `ScrobbleTest` (songs really played), `ListeningSettingsTest` in `tools/app-tests`.
