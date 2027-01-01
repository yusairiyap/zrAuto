# Share, Spotify import, transition screen, backup and restore

Moved verbatim out of CLAUDE.md so it is only read when a task touches this area.

## Backup and restore, scheduled backups

Settings > Backup and restore (above Other) holds the backup folder, Back up now, Restore from backup
(system file picker, so Google Drive works with no Drive API, OAuth or extra dependency) and the automatic
backup switch, interval, hour and count. A PreferenceSet row's Opts is built again on every bind (the
supplier runs each time), so a dynamic subtitle must be set inside the row's builder, never on a captured
Opts; `SettingsFragment#refreshBackupPage` just redraws the page. A missed alarm is caught up: the
planned time is kept in `AUTO_BACKUP_DUE` and `BackupManager.init` backs up at app start when it has
passed; everything is traced in the Diagnostic log under BACKUP. `backup/BackupManager` writes the zip and keeps ONE inexact alarm set for the chosen interval and hour,
fired into `backup/BackupReceiver` (which backs up, then sets the next alarm; a boot receiver re-sets it,
and `FermataApplication` does at start and on any change of the `AUTO_BACKUP*` prefs). The destination is a
folder picked with `ACTION_OPEN_DOCUMENT_TREE` (persistable permission), else the app's own
`getExternalFilesDir/backups`; `zrAuto_auto_*.zip` beyond the "keep" count are pruned. Google Drive's
provider doesn't offer a folder to pick, so Drive is manual only.

**Parts.** A backup is made of `backup/BackupPart`s (Settings, Home, Library, History, Usage records, Fuel log, Downloads, Other
files). `BackupPart#ofPref(file, key)` and `#ofFile(path)` say which part each stored thing belongs to, or none: caches, the Spotify
login and what belongs to one install (`INSTALL_KEYS`: the picked folder, the wizard's state, the traffic counter's base). **A new
shared-prefs file, or a new file in `files/`, that should not count as Settings has to be added there**, or it is not backed up as it
should be (files are left out unless named). `BackupFlow` is the UI for both ways (settings and wizard): `ui/view/BackupPartsCard`
(a switch per part, all on), then a `ModalProgressPopup` with Cancel. The automatic backup takes `BackupPart.small()` (all but
Downloads and Other files). Ones made by hand are `zrAuto_backup_*.zip` and never pruned.

**The zip** (`backup/BackupArchive`) is streamed, `manifest.json` first (parts, sizes, app id), so the restore card needs only its
first bytes; sound and video are stored without compression. A zip without a manifest is one from before there were parts and still
restores.

**Restoring** puts Downloads and Other files in place at once. All the rest is laid down in `files/restore` and applied by
`applyPending`, the first thing `FermataApplication#attachBaseContext` does: the running app holds preferences, Home's layout and the
usage records in memory and would write them back over what was restored. A restored part replaces what is there; a part the backup has
nothing of stays. The app's own paths hold its id, which differs between the test builds and the release, so it is rewritten in every
preference. If anything fails while reading, nothing is applied. Tests: `BackupTest`, `BackupCardTest` (`tools/gw app-tests`).

## Spotify Liked Songs, duplicate popup, Share (Wi-Fi)

- **Liked Songs** import/sync only reads the latest N songs (`SpotifyPrefs.LIKES_LIMIT`, default 50, Settings >
  Import from Spotify). `Playlist.limit` overrides it per import (`LIMIT_DEFAULT` follows Settings, 0 = all); the
  picker/"Liked Songs" chip counts the account's likes first (`SpotifyApi.getLikedTotal`) and asks "Latest N or
  All?" when there are more. They land in the local playlist named `SpotifyApi.LIKED_PLAYLIST_NAME` ("Liked from
  Spotify"): created as the first playlist (the user may reorder), can't be renamed (`DefaultPlaylist#rename`, menu
  hides Rename), and a sync of a playlist with that name reads Liked Songs (`SpotifyPlaylistSync`).
  (then of at least as many songs as the playlist was given, so older ones it lost can come back; only the latest N count as new).
- **What a sync adds** (`SpotifyPlaylistSync#find`): the Spotify tracks the local playlist doesn't have, whether new (`Found.NEW`) or removed
  from it (`REMOVED`, brought back with the video it had last, `SpotifyOriginals#videoOf`). Whether a track is there is told by the songs' originals
  (`SpotifyOriginals.Presence`), not by which keys were synced once. `sure` is false where a song of unknown origin may be it: then only the
  user adds it. Two tracks with one video are `addTwin`s, or the second would count as removed for ever.
- **The end of a sync by hand** is a toast (`TopToast.showWhenSeen`: held back until the app is in front again), not a second card; while songs are
  added, `ModalProgressPopup#setTrack` shows which one.
- **Picking**: a sync the user started shows `SyncPickCard` before anything is searched (`Callback#onFound`; closing it adds nothing). An automatic
  one adds everything and ends with one toast for all playlists, whose "Pick songs" opens the same card to take some out again
  (`AutoSync#tellAdded`, `SpotifyPlaylistSync#leaveOut`). Songs not ticked are left out from then on (`SPOTIFY_SYNC_SKIP_<ref>`), until ticked under
  "Left out before". `SpotifyMissingTest`, `SyncCardsTest`.
- **The Auto Sync card** (`AutoSyncCard`) and `SyncPickCard` share `ModalCard` (dimmed screen, panel, header, main button, `Tick`): use it for new ones.
- **The original of each song** (`spotify/SpotifyOriginals`, pref `SPOTIFY_SYNC_SONGS`, in a backup's Library part; read from the older
  `SPOTIFY_SYNC_ORIGINALS` until first written): Spotify's title, artists, album, length and cover by video id, written with the playlist by import and sync, and carried to the new video by "Find alternatives".
  Playlists from before it have none: `learn` tells them when the Spotify playlist is read again (any sync, or once per app start when "Find
  alternatives" opens on a song of it). `match` goes by title and artist, then the album kept in `VideoInfo` (only Spotify's writer sets it, so it
  tells even a completely wrong video), and leaves out whatever is not clear. `SpotifyOriginalsTest`. The cover (`SpotifyArt`) is an address from the Web API, or for playlists read from
  Spotify's public page the track's uri, whose cover Spotify's oEmbed tells when it is shown.
- The Spotify import header uses chips (`ChipFlowLayout#chip`, Music-tab palette, the accent-filled one is the main
  action); `bindChips` rebuilds the row only when it would look different, since the header is rebound on every
  matched track and a rebuild under a finger drops the tap.
- **Adding a duplicate to a playlist**: `MainActivityDelegate#addCheckingDuplicates` compares `getOrigId()`s and asks
  with `TopConfirm` (Yes adds everything via `Playlist#addItems(items, true)`, No adds only the new ones). Only the
  plain "Add to playlist" path asks; Spotify/Share imports still skip duplicates silently.
- **Share** (`share/` package, `ui/view/ShareSheet`): phones on the same Wi-Fi find each other with NSD
  (`ShareDiscovery`, `_zrauto-share._tcp`), announced while the app's activity exists and Settings > Share allows
  it. `ShareManager` serves/starts the TCP transfers (header JSON, receiver accepts via `TopConfirm`, raw bytes,
  final ack); `ShareService` is the dataSync foreground service with the progress notification and Cancel;
  `ShareImporter` stores what arrives: downloaded YouTube files via `YtDownloads#importFile`, other files in
  `<external files>/Shared/<name>` (added to Folders), and a playlist with the shared name (unless a folder was sent).
  "Share as link" hands the youtu.be links to Android's share sheet. The sockets must never be used on the main
  thread. None of this has been run on a device yet, check the Diagnostic log (SHARE) and Log output first.

- **Refresh thumbnail** (`ytdl/YtThumbnails`, one item, a selection, a whole list or a playlist's own menu): drops every
  cached thumbnail size and then looks up channel/duration (`YoutubeSearch`, by video id, then by title) for videos
  whose cached `VideoInfo` lacks them. `BitmapCache` only remembers a failed image for a minute (`markInvalid`): remembering
  it for good left half of an imported playlist without pictures after one burst of timeouts, and a failed
  maxresdefault now falls back to hqdefault.
- `SelectionPanel` lives in `R.id.main_activity` (below the 10dp menus), not the window's content frame, so the nav/FAB
  menus open in front of it. Share notifications are skipped while the app is in front (`ShareManager#isUiVisible`);
  an incoming transfer shows `ShareReceiveCard` (progress + Cancel) at the top.

## Transition screen, YouTube sign-in window, hotspot Share, car keys on settings pages

- **Transition screen** (`ui/transition/`, page `ui/fragment/TransitionSettingsFragment`, Settings > Playback > Transition screen): a full-window
  `TransitionView` over `R.id.main_activity` (elevation 18dp) shown when a new song starts. `TransitionController#onTrackStarted` is called from
  `MediaSessionCallback#onEngineStarted`; it is shown on every registered `MainActivityDelegate` (phone and car each have their own set and their own
  switch, `TransitionConfig.load(car)`; registered in `onActivityCreate`/`onActivityDestroy`), only when the song differs from the last one
  (`firstSong` also allows the first after app start), by "Where" (fullscreen video / outside / everywhere). It waits up to 1 s for the cover
  (`HomeArt.cover`) and puts a late one in. Back (`dismissOpen(this)` in `MainActivityDelegate#onBackPressed`) and a tap (option) close it.
  Data: title (media data), channel (`MusicTrackItem.cleanArtist`), playlist (parent when a `Playlist`/`Favorites`), art.
- **Model**: `TransitionConfig` is one JSON per screen (`TRANSITION_PHONE`/`TRANSITION_CAR` prefs): screen options (background Clear/Dim/Album art/Picture/Glass,
  darkness, softness, hold, in/out animation + ms) and a list of `Element`s (title, channel, album art, playlist, custom text). Positions and sizes are
  *fractions of the screen* (centre x/y, width, text height as a fraction of screen height), so the preview and any screen agree. Each element has font, bold,
  italic, align, colour, fill (none/solid/glass), corner radius, padding, edge line, its own entrance/exit animation, durations and delay. Element ids are
  saved: never renumber. The picked picture is `files/transition_bg[_aa].jpg` (not in backups).
- **Preview is the editor, full page**: `TransitionSettingsFragment` (a `ReorderListFragment` only for its palette, `initPalette`; it builds its own root) shows the
  screen as large as the room allows (`Stage`, the screen's own aspect) with the real now-playing title/channel/playlist/cover on it
  (`TransitionController#loadInto`; samples when nothing plays). `TransitionView#setEditor` makes it editable: tap picks, drag moves (snaps to the centre
  lines), the corner handle sets the width, a pinch sets the text size (art width). Chips over it: Phone / Android Auto (top left), Play preview, add, gear (top right).
  The options are one card (`buildPanel`: chips to pick Screen / each element / add, then the rows): on a wide window (>= 720dp or the car screen) it is a permanent
  column on the right that cross-slides on every pick; on a phone it is a bottom sheet over the preview (58% of the height, Back closes it). The card is a `CarNav`
  scope and its chips pick elements, so the steering wheel can do everything. Choices with a picture are tiles (`tilesRow` + `TransitionDemos`): the animation
  tiles loop the real animation (only while visible), backgrounds, fills, fonts and alignments are drawn as they will look. Rows have their own helpers and one
  `sync` list that is rebuilt with each card. "Glass" is a frosted look (blurred cover + pale veil + rim), not a live blur of the app behind (nothing can read a
  WebView / fullscreen video). **Never run on a device.**
- **Phone flow** (not wide): a touch on the preview only *picks* (so it can be dragged at once); a small bar in the hint's place (`selBar`: name, Edit, hide, delete, close)
  and a second tap on the picked element (`Editor#onTapSelected`) open the options sheet (46% of the height; the preview shrinks above it, `Stage#setInset`). Top chips
  are icon-only round chips so five fit a phone's width; rows are compact (`compact()`) and the groups fold (`group`: only the first is open on a phone). Back closes the
  sheet, then the pick. Wide screens pick and open the side column at once.
- **Same on screen as in the preview**: padding, corner radius (text) and edge are in "units" of a 400th of the screen's height (`TransitionView#unitPx`), not dp, so a
  preview a third of the size draws the same picture; positions, widths and text sizes were already fractions. The preview takes the real screen's shape: this window's
  for the phone's set, and for the car's set the car screen's as last seen (`TransitionConfig.CAR_ASPECT`, remembered by the controller when it shows there; 2:1 until then).
- **Entrance without a flicker**: the controller adds the view at alpha 0 and `TransitionView#playIn` makes it visible only after every part has its start pose; the parts
  animate from hardware layers (`setLayers`). The preview's play button toggles to pause and `TransitionView#stop` interrupts it.
- **Options card on a phone and the car**: the card (`createPanelCard`) is made once and its chips and body are refreshed in place (`refreshPanel`, a 130 ms body fade), never
  rebuilt with a sliding animation; chips are 34dp `smallChip`s, the corner buttons 40dp round icons; rows are compact on a phone and on the car screen (`compact()`), and the
  column is at most 40% of the screen. Settings > Playback has "Transition screen" as its first entry (a root button grouped by title, `groupRootAtLeast` skips its icon).
- **Channel and playlist on the screen**: the channel falls back to the download's saved channel (`YtDownloads.getEntry(videoId).artist`) for a downloaded file; the playlist is
  the parent of the Music queue entry's own source (`MusicTrackItem#getSource`), else of the item, when that parent is a Playlist or Favorites.
- **Text boxes**: a text element has a box (width and, when set, height as fractions of the screen; the corner handle sets both, the right-edge handle the width, the bottom handle the
  height; "Height: Auto" = as tall as the text), "Wrap lines" with "Most lines", "Show ... when cut" (`ellipsis`) and "Fit the size to the box" (`autoFit`: the size shrinks by 10% steps
  until nothing is cut and the height fits). Only the lines that fit a set height are shown, and the text sits in the middle of a taller box (`TransitionView.ElementView#measureIn`).
- **The preview follows the song**: `TransitionSettingsFragment#refreshSong` (on every `FermataServiceUiBinder.Listener#onPlayableChanged`, again 900 ms later) calls
  `TransitionController#loadInto`, which clears the cover first and ignores answers of an earlier call (a token in the view's tag).
- **Playlist name**: `MusicQueue#getOrigin` (set in `replace`: the first item's parent when it is a Playlist or Favorites), else the playing queue item's parent
  (`MediaEngine#getQueueItem`), else the queue entry's source, else the item. Not kept across an app restart.
- **Background fade**: the background never moves or scales by much (6%/5% drift, 0.94 or 1.06 scale) and always fades with its animation; sliding it a whole screen showed its hard edges.
- **Keys over fullscreen video**: Settings > Video "Keep video clean on media keys" (`KEYS_HIDE_VIDEO_UI`) makes `ControlPanelView#showKeyFeedback` skip the controls/title for
  play/pause/next/previous/stop keys (the seek bubble of FF/RW stays).
- **Over the status and navigation bars**: the screen is added to the window's top view (`TransitionController#overlayHost`: `getAppActivity().getWindow().getDecorView()`), not to
  `main_activity`, which stops below the system bars; the settings preview takes that view's shape too.
- **Options card**: a grip at its top moves it (`PanelDrag`, kept inside the page; a tap on the grip puts it back, a hard pull down closes the phone's sheet); the parents do not clip
  children so it can leave its slot. Header chips have equal padding and the picked chip is only scrolled into view when it was not wholly visible.
- **Bigger than the screen**: a cover's width goes up to 300% of the screen's and positions from -50% to 150% (`Element#clamp`); the overlay clips to the screen. The background has a **Zoom**
  (100 to 300%, `TransitionConfig#zoom`, applied in `TransitionView.Bg`) like Home's.
- **Fonts**: `TransitionFonts` (the 8 system families first, then ten bundled OFL fonts in `res/font/tr_*.ttf`: Bebas, Pacifico, Orbitron, Marker, Righteous, Pixel, Abril, Monoton,
  Bungee, Cinzel; the index is saved, new fonts only at the end), plus Capital letters and Letter spacing (`spacing` in hundredths of an em).
- **Why it did not show at first**: `onEngineStarted` can come before the engine's source is set (YouTube), so `TransitionController#onTrackStarted(engine)` asks for it again
  up to 4 times 400 ms apart, then takes the item the UI says plays; a song is one key by its YouTube video id (else its item id). Every skip is in the Diagnostic log
  (`MUSIC transition screen ...`: skipped / no song to show / no screen registered / shown). The real cause was the YouTube engine's `getSource()`: one placeholder item with a constant id, so every song after the first looked like the same one; the controller keys songs by `engine.getFavoritableItem()` (the real video item).
- **YouTube sign-in** (YouTube tab's nav bar menu > Sign in to YouTube): "In a window over the app" opens `ui/view/WebLoginCard`, a plain `WebView` in a
  modal card that shares the app's cookie jar (so the YouTube tab's account is the one signed in; hidden in Private Mode, whose profile has its own jar) and
  closes itself when the page returns to youtube.com after the Google sign-in pages, then reloads the tab; "In this tab" loads the sign-in URL in the tab.
- **Share over a hotspot** (`ShareManager`): mDNS (NSD) is unreliable across a phone's hotspot and needs a router, so the receiver also listens on the fixed
  port `SHARE_PORT` (47653, any port if taken) and answers a `ZRPROBE1` hello with its id and name; while the Share window is open the sender tries that
  port on the /24 of every Wi-Fi / hotspot / USB-tether interface (`wlan*`, `ap*`, `swlan*`, `softap*`, `rndis*`, ... never the mobile network), every 7 s,
  and lists what answers next to the NSD finds (`scan:` service names; a scan-found phone that stops answering is dropped). So one phone's hotspot and the
  other phone joined to it, with no internet, is enough. Until just before 1.0.0
  `receive()` never answered the hello, so this never found anyone: **both** phones need a build with `answerProbe`. A second copy of the app listens on 47654. Each look is
  logged: `SHARE looked for phones | networks=.. zrAuto=.. otherDevices=..`, and the window says when there is no network or only devices where zrAuto does not answer
  (`ShareManager.Scan`). `isLocalNetwork` leaves out mobile and VPN interfaces by name, as hotspot names differ per phone. `ShareProbeTest` runs the hello over real sockets.
- **Car keys on settings pages**: `CarNav#findScope` only walked `MediaLibFragment`, `DownloadsFragment` and `SettingsFragment`, so every page built in code
  (`ReorderListFragment` pages: Home, Power, Sleep, Transition, ...; Captions/Lyrics, UI style, All in One) could not be walked on the car screen. Every
  `MainActivityFragment` that says `isSettingsPage()` is a scope now, and long Previous on such a page (not Settings itself) is always "up" (`onBackPressed`).

### Transition screen: more elements, resizable options column

- **New element kinds** (ids at the end, saved: never renumber): `T_NEXT` ("Next: title", from the Music queue's play order), `T_QUEUE` ("3 of 12"),
  `T_CLOCK` (`Element#opt`: time / date / both), `T_SOURCE` (YouTube / Downloaded / On this device, by `YtOffline.useLocal`), `T_QUALITY` (a download's height, else
  `QualityIcon.getLabel()`, asked again once the overlay is up), `T_PICTURE` (a picked image, copied shrunk into `files/transition_pic_<ms>.jpg`, its path in `Element#text`),
  `T_SHAPE` (fill, edge and corners only; width and a thin height, so a divider is a shape 0.4% high) and `T_INFO` (the chosen keys of `INFO_KEYS` in `Element#text`, in order, joined
  with bullets by `TransitionFacts#info`; Settings has a switch and up/down arrows per fact). `Element#isBox()` = text or shape (has its own height and the edge handles).
  `TransitionController#extrasOf` fills next/queue/source/quality (`TransitionView#setExtra`). The info row is text with a separator, not the Info overlay's `InfoOverlayView`.
- **The options column's resize grip** is drawn like `SettingsSplit`'s divider (no panel behind it; `SettingsStyle.Colors#textSecondary`); width in `TRANSITION_PANEL_PERCENT`. Never run on a device.
- **The options column** (wide layout) is a flat pane filled from the theme (`paneColor`: the window's own background with the settings tiles' veil, never the Music palette's near-black panel fill),
  with the grip inside its left padding. The X closes it (`closeSide`: nothing is picked, the pane slides and fades out over 240 ms while the preview grows into the room, `animateSide`);
  a tap on an element or on the add / settings chips brings it back, a tap on empty preview does not.

## App sharing, session data limit, offline fallback, seek preview

- **Share zrAuto app** (Settings > Other): `ShareSource#createApp` offers the installed base APK as a
  `ShareOffer.KIND_APP`; the receiver keeps it in `Shared/<title>` and `ShareImporter#offerInstall` asks via
  `TopConfirm`, then opens the installer through the Auto flavor's FileProvider (the mobile flavor has none, it
  just says where the file is). Split installs (app bundles) can't be shared. Once installed, the received file is
  deleted at the next app start (`share/ReceivedAppCleanup`, from `FermataApplication#onCreate`): an `.apk` under
  `Shared/*/` that is byte for byte the installed `sourceDir` APK; any other `.apk` is left alone.
- **Android Auto session limit** (`addon/data/DataSessionLimit`): a session runs from Android Auto connecting
  to disconnecting (car activity, mirroring, or the phone's car UI mode), polled with each
  `DataUsageTracker` reading, counting what it books (mobile only when the tracker counts mobile only). Set on
  the Data usage tab's card; past the limit a `TopConfirm` offers `OfflineFallback#playDownloaded`. Info
  overlay item `data_session` (mini bar and used/left in its row menu, `INFO_OVERLAY_DATA_SESSION_*`).
- **OfflineFallback** (`ytdl/`): next downloaded item of the playing playlist/Favorites, else the Music
  queue's offline track, else all downloads. `ON_STALL` (Settings > Playback) makes YouTube stalls use it
  with a toast instead of `NetworkIssuePopup`.
- **Seek preview** (`ui/view/SeekPreview`, hooked into `FermataServiceUiBinder`'s seek bar): YouTube via
  storyboard sheets (`ytcaptions/YtStoryboard`, spec from the player request, 80 px pictures on metered
  networks), local/downloaded video via `MediaMetadataRetriever`. Never run against live YouTube from the
  cloud session; check the Diagnostic log (SEEK).
- **Comments panel** shows views/likes from the `next` response (`YtComments#views/likes`, best effort).
- **Download picker** shows sizes per quality (`DownloadsAddon#estimateSizes`, one player request per video,
  up to 10 videos).

The transition screen's editor (`TransitionSettingsFragment`) has the screen to itself: `barsAway` puts the control panel, the floating buttons and the nav
bar away while it is open; the tool bar, with Back, stays.

### Restoring from Google Drive

- `openAssetFileDescriptor` on a Drive file returns only once Drive has downloaded all of it. `BackupFlow.Opening` shows a card with the size meanwhile (after 250 ms); Cancel goes through a
  `CancellationSignal`. Drive does not tell how far it is, so the bar has no percentage until the restore itself.
- A file picked while the activity was made anew behind the picker was dropped without a word: `ActivityBase.orphans` hands it to the new one, and `MainActivityDelegate.live(a)` is the screen to
  show things on. Log: `BACKUP file picker closed | picked=.. newScreen=..`, `opening a backup`, `backup opened | took=..`.
