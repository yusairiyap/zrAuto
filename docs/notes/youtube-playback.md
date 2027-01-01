# YouTube engine, playback pitfalls, captions/lyrics, comments, offline mode, downloads, PLAY log, open issues

Moved verbatim out of CLAUDE.md so it is only read when a task touches this area.

## YouTube comments, dynamic floating buttons

- **YouTube comments** (`ui/view/YoutubeCommentsView`, data in `ytcomments/YtComments`, action `YOUTUBE_COMMENTS`, so All
  in One, a floating button or a key): a modal card like `PlaylistPicker`. `YtComments` talks to InnerTube (`next` for the
  comments section token, then continuation tokens for pages, sorting and replies; `comment/create_comment` and
  `create_comment_reply` to post). It finds what it needs by key anywhere in the response (`findString`/`findObject`),
  since the layout of those responses changes (the newer `commentViewModel` points by key into
  `frameworkUpdates.entityBatchUpdate.mutations`, the older `commentRenderer` holds it all). Writing needs the browser's
  cookies (`CookieManager`, so Private Mode and signed out read only) and YouTube only includes `createCommentParams` /
  `createReplyParams` when signed in: the box and Reply buttons show only when those are there, never in car mode. **None of
  this has run against live YouTube from the cloud session (no route to it); check the Diagnostic log / Log output first.**
- **Floating buttons are slots FAB2 to FAB10**; `FAB_COUNT` (and `FAB_COUNT_AA`) is how many are in use (default 5, the old
  five). FAB settings adds the next slot / removes one (later slots shift up), capped by how many fit the screen width at the
  chosen size. Slots 7 to 10 have their own view classes and mediators (`Septenary` to `Denary`, in the three `main_activity*`
  layouts); `MainActivityDelegate#getExtraFloatingButtons` lists all nine. Use `MainActivityPrefs.fabEnabled/fabAction(slot)`.
- **All in One card**: a drag down only closes it when the list was at its top when the touch began; scrolling the list
  back up to the top never closes it in the same gesture (`DraggableCard#scrolled`).
- **Refresh thumbnail** drops the item's cached *metadata* too (`PlayableItem#refreshMetadata`), not only its description;
  without that the artist/duration it found was cached but never shown. It falls back to YouTube's oEmbed
  (`YoutubeSearch.lookUpById`) for the channel when searching misses; adding a never-played video to Favorites looks the
  channel up in the background (`YoutubeAddon#recordAddedVideo`).

## Lyrics, Captions, comments beside the video

- **YouTube captions** (`ytcaptions/YtCaptions`): the InnerTube `player` endpoint, asked as several of YouTube's
  apps in turn (`CLIENTS`; the first that gives readable `json3` captions wins), then the track's `baseUrl` with
  `fmt=json3`. Manual captions in the preferred language, then English, then any; auto-generated ones only when
  `CAPTIONS_AUTO` allows. **None of it has run against live YouTube from the cloud session**; the Diagnostic log
  (CAPTIONS) says which app answered what. `CaptionsHub` is the one place that follows the playing video's id
  (`Action.getFavoritableItem` + `YtDownloads.videoIdOf`) and position (`MediaEngine#getPosition`, 4x/s); it only
  runs while something has `acquire`d it, and the views do that only while they are on screen
  (`onVisibilityAggregated`), so lyrics/captions off cost nothing. A new song's captions are fetched 1 s in, and the next
  song's 8 s into the current one (`prefetchNext`, Music queue only, from `MusicQueue#getPlayOrder`; never an item's `getNextPlayable`, which walks its folder/favorites and steps a shared shuffle), so lyrics show at once on Next.
- **Lyrics**: `ui/view/LyricsView` draws the lines in one pass (a fractional scroll position glides to the playing
  line; alpha by distance: the line before dim, gone after the third after). Over the Music tab's cover it sits in
  the art card under the loading dim (`MusicPlayerFragment#addLyricsOverlay`, shown by `LYRICS_ON`, the Lyrics chip
  = fifth optional chip of `updateEffectsChip`) and takes no touches: a tap on the cover opens `LyricsCard` (modal,
  in the look of the timer/playlist picker; tap a line to seek). `Action.LYRICS`: Music tab = show/hide over the
  cover, elsewhere = the card.
- **Where lyrics come from** (`ytcaptions/LyricsSource`, pref `LYRICS_SOURCE`, Settings > Lyrics; another one for the playing song in the lyrics' language
  menu, kept in the prefs file `lyrics_source` only when that source has the song): YouTube's captions, or LRCLIB (`ytcaptions/LrcLib`, lrclib.net, open, no key), or
  the best of both: captions somebody wrote, then LRCLIB, then the auto-generated ones. There are two `CaptionsHub`s: `get()` is the video's captions and always YouTube's (over
  fullscreen video, the captions panel), `lyrics()` is what the Music tab, `LyricsCard` and Home show; `of(activity)` is the one the Lyrics / Captions button means now. What YouTube answered is
  kept once for both. LRCLIB is asked by name, so files on the phone have lyrics too: `discover/SongName` reads the artist and the song out of a video's title and channel (a known Spotify
  original goes first). An entry has to have the same title, and the same artist or the same length; nothing rather than a guess. Timed lines are used as such only when the
  lengths are at most 3 s apart; otherwise (and for lyrics nobody has timed) `Result.timed` is false: no playing line, no seeking, the lines drift with the song until they are
  dragged. **lrclib.net could not be reached from the cloud session**: CAPTIONS `lrclib:` lines say what it answered.
- **One action for lyrics and captions**: `Action.LYRICS` ("Lyrics / Captions") is the only one (`CAPTIONS` is gone);
  `LyricsCard#action` decides: fullscreen video = captions on/off, Music tab = lyrics over the cover on/off, anywhere
  else = the card. `ActionFabMediator.labelFor/iconFor` and the All in One tile follow `isVideoMode()`. A vertical drag
  on `LyricsView` (or on the Music tab's cover, forwarded by `enableArtSwipe` via `beginBrowse/browseBy/endBrowse`)
  scrubs; release seeks (`CaptionsHub#seekTo`, with a guard against the player still reporting the old position).
  `LyricsView` listens to the `LYRICS_*` prefs while on screen, so the cover follows Settings. Settings > Captions and
  > Lyrics are `TextStyleFragment` pages (live preview from the real views: `CaptionsOverlayView#preview`,
  `LyricsView#setPreview`). `Action.SETTINGS` is also an action; the FAB long-press menu ends with it as its own item.
- **Leaving fullscreen / PiP closes the docked comments at once** (`YoutubeCommentsView#onVideoLeft`, called from
  `setVideoMode(false)`; `onPictureInPicture` from `onPictureInPictureChanged`): no slide, a short fade with the video.
- **Captions over fullscreen video**: every `VideoView` carries a `CaptionsOverlayView` under its controls
  (`CAPTIONS_ON`, `Action.CAPTIONS`); the look is `CaptionStyle` (the `CAPTION_*` prefs, Settings > Captions). The
  YouTube page's own captions are left alone by `hideFullscreenControlsJs`, so with the page's CC on they double up.
- **Comments beside the video**: `YoutubeCommentsView` docks (`shouldDock`: fullscreen video, `COMMENTS_SPLIT`, car
  screen or a landscape tablet with min side >= 480dp) as a column on the right with no scrim; the video is shrunk
  with `VideoView#setSplitShare`, a *transform* (pivot top-left/centre, black backdrop view under it), never a
  resize, because resizing restarts the YouTube player. The strip on the column's left edge drags the width
  (`COMMENTS_SPLIT_PERCENT`). While docked, `watchDock` follows the video: the next video's comments load in the
  same column, leaving fullscreen closes it (two misses, a page can drop out of fullscreen for a moment).
  `CommentsSkeletonView` is the shimmering placeholder while a batch loads. The column's elevation (7dp) is below
  the control panel/FABs (10dp) on purpose.

## Local video / playback pitfalls (learned the hard way)

- **SurfaceView, not a normal view.** Local video (ExoPlayer/MediaPlayer/VLC) draws into the two
  `SurfaceView`s of `VideoView` (children 0 and 1). A SurfaceView reacts only to its *own* visibility
  and never follows a parent's alpha: fading/hiding the video pane does not reliably reach the
  surface, and a surface kept alive in a hidden pane could come back black (frames drawn, pane up,
  sound playing). So: fade the picture with the black `fadeOverlay` view on top
  (`VideoView.fadeInFromBlack/fadeToBlack/liftBlack`), never with the pane's alpha; and anything that
  brings local video back should get fresh surfaces (`VideoView.recreateSurfaces()` then
  `onSurfaceCreated`, as `MusicPlayer.switchToVideo` does). YouTube plays in a WebView and fades fine.
- **Don't switch ExoPlayer's video track back on mid-play** to bring a picture back (music -> video):
  it once raced through the rest of the file with a black picture. Restart the item at its position
  with the picture on instead (`MusicPlayer.startTrack(.., true)`).
- **SubGen gates the sound.** With on-device subtitle generation on, `AudioTranscriptProcessor` only
  releases audio Whisper has read, so a slow/throttled Whisper freezes playback (READY, position
  stuck). `PendingLoadAudioProcessor.setBypass` takes it out (applied at the next flush): Music tab
  tracks always bypass it, and the Exo stall watchdog (`checkStall`) bypasses it on a stall.
- **Item-scoped state.** Session metadata is published per item (`publishMetadata(m, item)` drops
  stale ones; `metadata`/`metadataItem` is what the subtitle callback re-publishes). Music tab "watch"
  requests are tied to their track (`MusicPlayer.StartRequest`).
- **Fullscreen controls overlay.** Every `VideoView` (YouTube's too) carries a `VideoControlsOverlay`
  on top: title, prev/play-pause/next in the middle and the double tap seek feedback. `ControlPanelView`
  decides when it shows (`showVideoControls`): the buttons always together with the panel, the title
  only on a single tap; a double tap seek hides them all (`hideVideoUi`) and shows only its feedback.
  While buffering, the play button shrinks away for the loading circle (YouTube's own, or the overlay's).
  The floating buttons' look is all in `FabPillView`: by default (`FAB_PILL`) one pill painted behind
  whichever buttons show (buttons flat, side by side, not draggable), else separate round buttons; over
  fullscreen video the dark see-through look with white icons. No shadows on see-through buttons: the
  theme's black outline shadow showed through, so `noShadow` drops the outline itself.
  The overlay takes every touch that misses its buttons and hands it to `VideoView.onTouchEvent`, which
  also keeps taps off YouTube's page (its own player controls are hidden in fullscreen by CSS, see
  `YoutubeWebView#hideFullscreenControlsJs`). In fullscreen the panel hides its whole transport row
  (seek bar line only, plus a bottom gap for the gesture area). A double tap streak makes one seek when
  the taps stop (`applyPendingSeek`): a seek per tap paused local video.
- **Don't change visibility from a layout callback.** A view shown/hidden inside its parent's
  `onLayoutChange` asks for a layout the parent never gets (it still counts as mid-layout), leaving stale
  positions on screen (the Music tab chips row had a hole and a clipped more button for that). Post the
  change and `requestLayout()` the parent (see `MusicPlayerFragment#updateEffectsChip`).
  The reverse trap: an `onLayoutChange` listener fires on *every* layout of its view, not only when
  its bounds change, so anything it (or a `post` from it) does that calls `requestLayout()` again,
  even setting the same compound drawable or text, loops a layout every frame. The Music tab once
  drew ~240 mA more than other tabs (paused too), very likely because the chips row's listener reset the Favorite chip's
  icon each time; only touch views there when the value actually changes.
  Same family: anything animating nonstop (an endless marquee) redraws the whole screen every frame,
  so the Music tab title scrolls only `marqueeRepeatLimit` times (tap to scroll again), and a text
  that changes every second (the timer countdown) gets a fixed width so it doesn't relayout the block,
  which also restarted that marquee each second (`fixCountdownWidth`).
- **Grid vs list** for media lists comes from the grid preference, never from `isGridView()` (which
  asks the active tab and is wrong while tabs switch).
- Known open items: a YouTube hand-over
  whose page never starts leaves the local engine muted with no error.
  **Open: an occasional micro stutter at the start of a YouTube song on the Music tab** (play, tiny
  pause, play; never seen in fullscreen video, seeking is fine; see open issue 6 for the latest lead: the media
  clock running ~80 ms ahead in the first second, i.e. the WebView's sound output starting late). Already ruled out or fixed: router
  navigation (Music swaps in the player), quality switched while the song starts (now set before the
  swap; `YT media quality` lines log any switch), the fade holding the start silent, Web Audio when no
  effect is on. Still possible: YouTube's own player or the WebView's audio start (the log once showed
  the playback position jumping ~50-80 ms ahead in the first 1.5 s on the plain path), and the effects
  path (Web Audio) on Bluetooth (`out=` ~400 ms). Untried ideas: compare against m.youtube.com in
  Chrome, and skipping with the screen off (to rule the Music tab's own UI work in or out).
- **Background polls.** The end-of-track fade watcher (`MediaEngineBase#endWatch`) sleeps until the
  last seconds (at most 1 s between looks, 150 ms near the end); the control panel's and the Music
  tab's progress polls skip their work while their window isn't visible (for YouTube each tick is a
  script run in the page). Keep new periodic work off when nothing is on screen.
- **Local engines fade like YouTube's page** (`MediaEngineBase`, the same constants and curves as `youtube_fade.js`): a new track
  from 25% evenly in dB over 500 ms, a resume eased from silence over 700 ms, pause/skip eased out over 350 ms plus 80 ms held
  silent. `MediaSessionCallback#playItem` fades a playing local engine out before the item it was asked for starts (a tapped row, a
  queue track), as Next does; the last request wins.
- **A local engine replacing YouTube** must silence the page (`MediaSessionCallback#playPreparedItem`
  calls `yieldToLocal()`; the page's `close()` is inert on purpose). After that the page may not take
  the session back on its own (`YoutubeMediaEngine#yielded`, checked in `playing()`): only a video the
  app asked for (pending id), a tap on the page, or play pressed with the YouTube tab in front.
- **YouTube queue skips in music mode, or with the page hidden** swap the video inside the player
  (`loadVideoById`), not through YouTube's router: a hidden page's router navigation is partly
  deferred until shown, which restarted songs on return to the app and left Android Auto's Music tab
  stuck on the loading circle. `YoutubeMediaEngine#watchSwitch` retries a switch that never plays.
- **YouTube quality is never switched on a video that is playing** (`applyQualityPolicy(target, now)`):
  by itself (a new song in music mode): the player reloads it for that (heard as the song starting
  twice). The lowest applies as each video is set up or buffers (and YouTube's stored
  `yt-player-quality` is set to 144p); the user switching into music or back to video switches the
  playing song at once, as they expect. In music mode the swap sets the lowest range *before* `loadVideoById`, and a switch is never made while a song is starting (`kept ... at the start` in the YT media log): one then made the player load the song again, heard as play, pause, play, only on the Music tab. A page pause during a switch is ignored
  (`YoutubeMediaEngine#isSwitchPause`): rapid skips used to pause the session. `youtube_fade.js` takes a volume YouTube sets while a fade
  holds the level down (it does per video, on load) as the target and puts the held level back. A new video fades
  in from `loadstart` (`startFade`: from 25% over 0.5 s of its playback time, even in dB (`rise`); the switch's fade out stays 300 ms, 150 felt abrupt, never from silence): holding it at zero until
  `playing` cut off each song's first moment.
- **YouTube Effects route the page's sound through Web Audio** (`createMediaElementSource`, irreversible per
  element), which can make a new video's first second choppy on a phone. `youtube_equalizer.js` only takes an
  element over when an effect really changes the sound (`anyEffectEnabled` checks values, not just switches), and
  with effects turned off afterwards the next queue switch (not in fullscreen) loads a page instead (`routedButIdle`, the
  'reload' result of `navigateToVideoJs`) to get the plain path back. `fade=gain` vs `element` in the YT media log.
- **A YouTube video can stop at its very end with no `ended`** (the last piece of the stream never arrives, seen
  with the screen off; YouTube's player then pauses the element itself, or it just waits until the stall check plays
  a download): `endCheck` in `YoutubeWebView#attachListeners` (on `pause` and `waiting` in the last 5 s) reports it
  as `JS_VIDEO_ENDED` with `'stuck'` when no real `ended` or progress follows within 2 s
  (`YoutubeMediaEngine#stuckAtEnd`, skipped for a pause the app asked for), well before the 10 s stall, and `play()`
  rewinds a video stopped within 1.5 s of its end. A third form: YouTube's player ends it itself, back to 0:00 under its
  replay button (player state 0) with no `ended`; `endCheck` reports that state at any position (`stuck:state`), and
  `play()` restarts it through the player API (`seekTo(0)` + `playVideo()`), since the element's `play()` just waits there. Before, Repeat One stopped there and play only buffered until the stall fallback.
  A fourth form (seen on Android Auto): YouTube pauses the song at its end and puts it back to 0:00 in another player state (not 0), so the
  position is no longer near the end; `endCheck` reports it as `stuck:reset ps=..` when the same video was in its last 5 s under 10 s before
  (`__fermataNearEndAt` / `__fermataNearEndId`, kept by a `timeupdate` listener), or YouTube cued a video by itself (state 5).
  YouTube's replay screen (the player's `ended-mode` class) counts like state 0. **Open (Oct 28, Android Auto)**: a song showed the replay
  button at 0:00 only ~30 s in (paused by the page, no `ended`, no end-check line), and stayed there. When the check finds no end it now
  writes `YT media end check: not the end, ps=.. t=.. paused=.. ready=.. lastSecondsAgo=.. sameVideo=..` (or `an ad is showing`): ask for
  that line to see what the player reported.
  **An ad's last seconds never count** for the `stuck:reset` memory (`__fermataAdShowing` or the player's `ad-showing` / `ad-interrupting`
  class, and nothing under 30 s): a 6 s ad ended, the song began at 0:00 and was taken for its end (skipped right after the ad).
  **A song YouTube ends early is resumed** (seen signed out / Private Mode, Oct 29: the page's own `ended` ~31 s into a 3 min song, likely a stream
  YouTube cut short): `interceptEndedJs` reports `early:t/len` when the player's `getDuration()` says more than 10 s were left, and
  `YoutubeMediaEngine#endedEarly` loads the same video again at that time (`loadVideoById` with `startSeconds`), at most twice per video, then
  goes on as for a real end. Log: `YT video ended early: resuming at=..`. Not run on a device.
- **YouTube's "Continue watching?" prompt is answered** (`YoutubeWebView#hideAppPromoBanners`): `ytm-you-there-renderer` used to be only
  hidden, so YouTube paused under an invisible question (in the background, after a while with no touch on the page), and the pause retry
  then toasted "Window too small" at full size. Its button is pressed now (`YT media you-there prompt answered:` in the log), `_lact` is
  refreshed every minute, and the size toast only shows when the page is under ~240 dp (`YoutubeMediaEngine#isPageSmall`). Not run on a device.
- **Shuffle changes reach the queue's listeners** (`MusicQueue#shuffleListener`, on its own prefs' `SHUFFLE`): the play order changes, but only the
  setting used to change, so the Home Queue card (which only follows `MusicQueue.Listener`) kept the old order after Shuffle on Home's card.
- **A page restored after the app was killed** (the fragment's saved `url`, with YouTube not playing then) is kept
  quiet until asked (`YoutubeMediaEngine#quietRestoredPage`): its autoplay used to start the old song on app open.
- **Previous / Next go nowhere past the ends of a list** (Previous on the first song only with "Previous starts the song over first" off): on the first / last song of the Music queue (its
  play order), a playlist or Favorites with Repeat off (`MediaSessionCallback#isAtListEdge`; for YouTube, the
  engine's queue item; a playlist/Favorites with Shuffle on never counts) they are dimmed and take no taps in the
  control panel (`FermataServiceUiBinder#updateSkipButtons`), the fullscreen overlay
  (`VideoControlsOverlay#setSkipAvailable`, via `ControlPanelView#syncVideoControls`) and the Music tab
  (`updateSkipButtons`, from `updateModes`); the cover swipe there only gives a little and springs back (`canSwipeTrack(next)`); the session leaves them out of its actions (`withSkipActions`,
  so Android Auto and the system media controls follow) and `onSkipToNext/Previous` ignore them from media
  buttons, instead of fading the song out and back in. The queue does not go on with YouTube's suggestions.
  The "end" placeholder between videos shows the video just over (`Placeholder`), never its made-up address.

## Back closes the YouTube comments, but the video pauses (tested OK on device)

Status: the page-side consume (the first hide returning early, and its time guard) was reverted, so Back with
the comments open once again leaves fullscreen (and the column closes with it); the comment view's own Back
handling (`YoutubeCommentsView.dismissOpen`, search first) is kept. The notes below describe the reverted
attempt, and the pause question still stands for the plain fullscreen exit.

Symptom (reported on the device, several times): with the comments open beside fullscreen video, the Back
gesture closes the comment column as intended, but the video playback pauses (the frame stops, the audio
may go on). Fullscreen is also left, which is what Back must not do.

What the logs show (`VIDEO` lines, added for this):
- The first hide of the custom view (`FermataChromeClient#onHideCustomView`, comments open) is consumed:
  `YoutubeCommentsView.dismissOpen()` closes the column (search line first), and the method returns without
  calling the custom-view callback, so the page stays fullscreen.
- About 2.4 s later a second `onHideCustomView` arrives with the comments already closed
  (`VIDEO hide custom view comments open=false ms since a back closed them=2370`). That one runs the real
  exit (`exitFullScreenUi` -> `setFullScreen(false)` -> `VIDEO left fullscreen`), so the page leaves
  fullscreen, which is the playback-pause the user sees.
- Nothing in our code requests the second call, so it is most likely WebView/Chromium redelivering the back.
  An 800 ms guard missed it; 3000 ms was added in `FermataChromeClient` (`BACK_REPEAT_MS`). That covers the
  observed gap but also means a Back pressed within 3 s of closing the comments does not leave fullscreen.

Not yet checked:
- Whether the pause comes from the page's own exit (YouTube pauses when leaving its fullscreen element) or
  from something of ours (`YoutubeFragment`/`MusicPlayer` reacting to the fullscreen change, the dock's
  `watchDock`, the video's `setSplitShare` transform). Look at the `VIDEO` and `YT` lines around the pause.
- Whether the redelivered back can be ignored more precisely: for example, by remembering the custom view
  that was kept, and treating a hide for that same view as the echo of the consumed back only while the
  page is still playing, instead of a time window.
- Whether a consumed back should also re-run the page's own fullscreen request (the
  `YoutubeFragment#enterVideoFullScreen` path), so the page stays fullscreen with its video playing.

For the next session: ask for the Diagnostic log from one Back press with the comments open (the `BACK`,
`VIDEO` and `YT` lines around it). Do not treat a longer time window as the fix; find the echo or the
pause source.

## Offline mode, shared effects card, screen snap, Home auto music (latest round)

- **`util/NetworkState`** is the one source for "is the internet reachable" (default-network callback, INTERNET + VALIDATED, a change must hold 1.5 s):
  `isOnline()`, `addListener`, `isUnavailable(item)` (offline and not stored on the phone, via `OfflineFallback.isOffline`). It tells the user once
  (`network_lost_toast`, `network_restored`). Greyed rows: `MediaItemView#applyOffline` (tabs), `LibraryWidget.RowHolder#greyOut` (Home); both refresh from
  a listener and fade back. Taps on an unavailable row toast at once (`MediaLibFragment#playTapped`, `HomePlay`, the Home row click). `MusicPlayer.play(list)`
  drops every non-downloaded item from the queue while offline (from the tapped song on).
- **Stall wait** (`OfflineFallback.STALL_SECONDS`, Settings > Playback, 3 to 60 s, default 10): `stallMs()` replaced the YouTube engine's fixed 10 s, `startMs()`
  (3x) replaced its 30 s switch/ad wait and `YoutubeStartEngine`'s 45 s start timeout (which was the "tap waits 45 s offline" bug; offline it now fails at once).
- **`ui/view/NoNetworkView`**: the shared placeholder (rings, big crossed signal, three hints, Network settings / Try again). `attach(host, onRestored)` covers a
  FrameLayout host (YouTube tab, browser tab, Spotify import is wrapped in a frame for it); `compact` is the Home card kind, switched on by a widget returning
  true from `HomeWidgetView#needsNetwork` (YouTube suggestions, Comments, Search) and reloading in `onNetworkBack`. New network-only screens should use it.
- **What takes over by itself does not change the tab**: stored songs that go on for a stalled stream go through `MusicPlayer.playInstead`, which shows the Music tab
  only when the screen showed the video that is gone (`showsVideoPage`). So does `YtOffline.switchToDownloaded`. `play(a, items, idx)` always shows it: for what the user tapped. Test: `WatchOnTest`.
- **Audio effects are a panel, never a page**: every entry point ends in `SidePanels.effects`, which puts the full screen (`AudioEffectsView` for local engines, the
  YouTube equalizer view for YouTube and downloaded YouTube) in a `SidePanel` (docked beside fullscreen video, else a centred modal card). `AudioEffectsFragment` is deleted;
  `showFragment(audio_effects_fragment)` is intercepted in `MainActivityDelegate`. There is **no "Apply to" (track/folder)** any more: effects are one setting for all playback
  (`EffectsPrefs` writes the control prefs and drops leftover track/folder overrides of the current item, see home.md).
- **Screen snap** (`Action.SNAPSHOT`, `ui/view/VideoSnapshot`, log category `SNAPSHOT`): YouTube page via canvas (`YoutubeWebView#captureFrame`, JPEG 95 at the stream's
  size), local/downloaded video via `MediaMetadataRetriever` at the playing position, else `PixelCopy` of the video surface. Saved to Pictures/zrAuto (MediaStore on 10+,
  the app's Pictures folder before). In the FAB list, FAB long-press Screen group, All in One and key bindings. Never run on a device.
- **Home > "Switch to music when on Home"** (`HOME_AUTO_MUSIC`, off by default): `HomeFragment#enter` calls `MusicPlayer.switchToMusicQuietly` (YouTube video playing as
  video goes to music mode, lowest quality, `open()` suppressed for 3 s so the screen stays on Home).
- **Offline mode by hand** (`Action.OFFLINE_TOGGLE`, `NetworkState.setForcedOffline`, pref `OfflineFallback.FORCED`, kept across restarts): the same state as no connection, with no probes and
  no waiting; FAB list / FAB Screen group, All in One tile, key bindings and the Home "Offline mode" widget (`OfflineWidget`). `NoNetworkView` then says "Offline mode" and its button goes online.
  A stall (`NetworkState.markStalled`) is automatic offline mode: a second stall within 2 minutes, or a failed reachability probe, holds it for at least 30 s; one stall on a connection that answers only probes.
  `hintFailure` starts a probe after a real failure (never periodically).
- Not built, handed over for their own branches: the settings redesign (`docs/SETTINGS_REDESIGN_PLAN.md`, `docs/HANDOVER_SETTINGS_REDESIGN.md`) and the
  header / control panel that move beside the docked in-video panels (`docs/HANDOVER_VIDEO_PANEL_HEADER.md`).

## Downloads tab: grouping, Change download, Share

- **Group by** (title bar button, `DownloadsAddon.GROUP`: none / playlist or Favorites / quality / audio or video). `DownloadsFragment#groupsOf` makes the groups; each is a
  `VT_GROUP` header row (icon, name, count and size, a chevron) and its downloads under it; a tap folds it (`collapsed`, keys `mode|label`, kept while the app runs; the menu
  also has Collapse all / Expand all). `rebuild()` diffs the rows with `DiffUtil` (the list's `DefaultItemAnimator` has add/remove/move durations), so folding slides the rows
  in and out, and the chevron turns on a partial rebind (`Adapter#partial`). A row's key includes its group, since a video in two playlists is listed in both.
- **Playlist grouping reads the library** (`scanMembership`, one list after the other, only in that mode, again when `ItemContainer#changeCount` moves); until it has answered the
  list is shown ungrouped. Favorites first, then playlists in library order, then "Not in a playlist".
- **Change download** (`YtDownloadMenu#changeDownload`, entry `ytdl_change` next to Remove download in `YtDownloadMenu#addTo`, so every item menu has it: tabs, selections, Home
  widgets, Downloads): the `DownloadPicker` card with the current quality marked, then `YtDownloads#enqueue` with the new height, which drops the old file. Same quality = a message.
- **Share** is in the Downloads item menu (`ShareSheet.share`). Never run on a device.

## Open issues (handover list)

These are the open items to take up next, in a new session or on a new branch. Each is a prompt: the first line says what is wrong.
Items marked resolved were tested OK on the device; the numbers are kept so references stay stable.

1. **Next plays the downloaded copy and the queue collapses to one track** (rare now). Likely cause fixed: `MusicPlayer#indexOfSame`
   matched only by id, and a Favorites / playlist entry playing from its downloaded copy points at the file by then, so it was not
   found in its own list and the queue was made of that one song. It now also matches by `getOrigId()` and the YouTube video id, and
   logs `MUSIC item not found in its list: a queue of one` when it still falls back. If it happens again, read that line and the
   TRANSPORT / YTDL lines around the Next press.
2. **The YouTube page reports `ended` about 10 s into a song, right after the app paused it.** The log shows `YT paused (app asked)` and then
   `YT video ended` with no `stuck` tag, so it is the page's own `ended` (`YoutubeWebView#interceptEndedJs`), not the end check. A guard
   that ignored it was tried and reverted; find what fires the event instead.
3. ~~**The search widget and the keyboard**~~ **Resolved: tested OK on device** (`HomeHost#followKeyboard` lifts the page layer with the keyboard;
   `HOME keyboard lift` lines say what it computed).
4. ~~**Media card art looks blocky on One UI**~~ **Resolved: not seen any more on the device.**
5. ~~**A YouTube hand-over whose page never starts leaves the local engine muted with no error.**~~ Fixed (`watchHandOver`, see the smooth playback
   round at the end), tested off the device only.
6. **A micro-stutter at the start of a YouTube song** (play, tiny pause, play; also on the very first play after an app start). Not solved;
   the best lead so far, from the device log of Oct 28:
   - **Ruled out**: the app's own work (`STATE start load` small: main thread late at most ~20 ms, no blocking GC; the one bad case,
     66 ms / 3 GCs, was the first play right after an app start), seeks, pauses and waits after `playing` (none traced), the new-song
     fade (heard with it switched off, a test setting since removed; its trace shows even 10 ms steps), the start gate (never engaged, since removed),
     YouTube pausing the start (never happened), Web Audio (`fade=element`, not in the path).
   - **Seen with a stutter**: the song's clock 1 s after `playing` was 1.08 (ran ~80 ms ahead) for one stuttered song, but 1.00 for
     another ("iPod Touch") whose fade trace had one 28% step in a 16 ms tick, i.e. the clock jumped ~100 ms inside the first 0.5 s
     after a stall of about the same length (a pause, then a catch-up). Both point at the sound output in the first half second. Chromium's audio renderer drives the media clock; a jump forward like that is what it does when the sound
     output starts late (or under-runs) and it skips ahead to catch up, which is heard exactly as a tiny gap. So the likely cause is the
     WebView's audio output starting (each `loadVideoById` / new source makes a new audio renderer and output stream), not the app.
   - **To confirm**: `YT media start clock per 100 ms: 100 100 0 210 ...` (how far the clock moved in each 100 ms of the first
     1.5 s; `@N` marks a tick that came N ms late). Clean = 100s all along; a stall = a 0 or small number, a skip = a big one after it. A page
     that has just loaded is traced now too (15 s from the tracer's injection), so the first play after an app start shows up as well.
   - **Ideas not tried** (each a guess, keep them reversible): keep the page's audio output warm with a silent Web Audio context while
     music plays (if the WebView reuses the open output for the next renderer); compare the same skips in Chrome on m.youtube.com (if it
     stutters there too, it cannot be fixed from the app); check whether it happens more with Bluetooth output than the speaker.
   - **Being tried: the silent warm-up** (YouTube setting "Warm up the sound before a song starts", `YT_START_WARMUP`, on by default;
     `FermataFade` `cfg.warmup`, `WARM_S` 0.6 in `youtube_fade.js#startFade`): a new video plays its first 0.6 s of playback time at
     volume 0, then goes back to 0:00 (`v.currentTime = startAt`) and the usual fade-in runs from there. Only a video that starts at
     0:00 warms up: a stream YouTube reloads mid-song (quality change, stall) or a resume just fades in (`start warm-up skipped: began at`),
     since 0.6 s more silence there only lengthened a gap the listener already heard. Seeks were never heard to stutter, so the sound output's start-up hiccup happens while silent; the cost is a ~0.6 s later start.
     The effects path (Web Audio, `gainParam`) is held at 0 too (`silenceGain`, set directly: `ramp()` would clear the warm-up's own timer
     when the equalizer takes the element over mid-way), and its curve then starts from `START_LEVEL` as without a warm-up. Trace: `start warm-up: 0.6xs played silently, back to 0.00`.
     If it works, mark this item resolved; if the stutter moves to after the warm-up (see the `start clock` line), it is not the output's start.
     First device log (Oct 28): the hiccups now land inside the silent part (`start clock ... 143 5 ...`, `... 145 0 171 ...` before the
     seek's `-5xx`), and the clock after the seek runs evenly (sums to 1.50 in 1.5 s). Not covered: the first song after an app start, which
     the page starts before the fade script is injected (`pageLoaded`), so no `startFade` runs for it; its clock read `58 90 21 161 9 0 24 0 31`
     (~0.5 s of stalls). The warm-up's seek no longer reports `waiting` to the app (`__fermataWarmSeekAt`), which flashed the spinner and
     re-published the metadata and cover on every song.
     **A page loaded anew** (a YouTube song after a local one, the first song after an app start) is now covered: the fade script is
     also a document-start script (`YoutubeWebView#ensureEarlyFade`, `WebViewCompat.addDocumentStartJavaScript`, re-added when the
     warm-up setting changes), so it is in the page before its video autoplays; `pageLoaded` still injects it where that feature is missing.
     The first song of a freshly loaded page warms up for 1 s (`WARM_FIRST_S`): after a local track the output was still settling just
     after 0.6 s (`out=24ms` then `40ms` on the two `playing` lines, and a ~70 ms jump in the clock right after the jump back).
     A hidden page (the Music tab playing YouTube) used to skip `startFade` altogether (no warm-up, no fade); it now warms up too
     (`(page hidden)` on the trace line), its steps also driven from `timeupdate` in case the page's timers are held back, and the
     effects path's gain curves run whatever the page's visibility (they are sample-accurate in the audio renderer).
     **Only while the video is not watched** (`startFade`: `pageHidden()` or `cfg.audioOnly`, music mode, sent by `fadeConfigJs` and
     `YoutubeWebView#syncPlayMode` from `loadVideo` and `YoutubeMediaEngine#applyQuality`): the stutter was only ever heard there, and a
     watched video showed its first moment playing and jumping back. Hiding the picture was tried five ways and dropped (the `<video>`'s opacity,
     a black box in its container, the fullscreen cover held through the warm-up and lifted by page events, asked for again when a tapped video went
     fullscreen, a failsafe): in fullscreen the video is drawn outside the page, and the start still showed. **Do not try hiding the picture again.**
     A switch through YouTube's router ("page navigation") warms up for 1 s like a fresh page (`FermataFade.longWarm`, from `YoutubeWebView#loadVideo`).
     To take it out: the setting, or the `warm` lines in `startFade`, the pref, its two strings and the `warmup` in both `configure` calls.
   - Diagnostic lines to ask for: `YT media` (playing / waiting / seeking / `start fade:` / `start clock per 100 ms:`), `STATE start load`,
     `YT seek while starting`.
7. ~~**Back with YouTube comments open pauses the video**~~ **Resolved: tested OK on device.**
8. ~~**Rapid edit-mode toggling crashed on Android Auto**~~ **Resolved: tested OK on device.**
9. **A song sometimes does not continue to the next one** (fourteenth round). Needs TRANSPORT and YT lines around the end of the song.
10. ~~**Ambience audio focus on the car screen is unconfirmed**~~ **Resolved: tested OK on device.**
11. ~~**Never run on a device**~~ **Resolved: the items listed as never run on a device (Ambience, the glass blur and UI style, the power
    tracker, Share, YouTube comments and captions, the lyrics page, the welcome wizard's restore, the Home layout on the car screen, and the
    stack manager, timer picks and widget size on Android Auto) were tested OK by the user.**

## YouTube fullscreen on Android 17 (the page refuses a fullscreen the app asks for)

Since Android 17's WebView, `webkitRequestFullscreen()` / `requestFullscreen()` run by the app (`YoutubeWebView#requestFullScreen`, a
`javascript:` URL) is refused: `webkitfullscreenerror`, or the promise's `TypeError: not granted`, which is Chromium's *browser side*
saying no (it wants a real touch on the page; the renderer side lets the call through). Only the page's own fullscreen button worked, and
for a moment after leaving fullscreen (the rotation back allows one). That broke everything that goes fullscreen by itself: the Fullscreen
action, Play as video, the Music tab's Video / Home's Watch, picture-in-picture (which enters fullscreen on the way).
**Tried and useless, do not repeat**: asking later (once the video plays), showing the tab before loading the video, `requestFullscreen()`
before the webkit one, asking the player's own `<video>`, leaving a stale fullscreen element first.
**The workaround** (YouTube settings > "Fullscreen workaround (Android 17, experimental)", `YT_FULLSCREEN_TAP`, on by default): on a refusal
the page waits for one tap and tells the app (`JS_FULLSCREEN_TAP`), `YoutubeWebView#tapForFullScreen` dispatches one touch on the video, the
page asks again inside that tap's `touchend` and `click` and swallows the tap in the capture phase on `window` (YouTube's player never sees
it). After the first refusal in a process the tap comes first (`fullScreenNeedsTap`). A first version asked at `pointerup` only and called
`preventDefault()` on `touchstart`: refused. Log: `YT media fullscreen | trace=refused, waiting for a tap` then `entered with the tap` or
`refused with the tap too`. **Not confirmed on a device.** If it is refused with the tap too, what is left is a fullscreen made by the app
(the page's player stretched by CSS, the bars hidden by the app), a large change.
The Fullscreen action (`Action.FULLSCREEN_TOGGLE`) goes to the video of a song playing as music (`MusicPlayer#watchCurrent`, shared with
Play as music / video) and asks YouTube from any tab; Play as video of a song downloaded as sound only streams it (`MusicPlayer#prepareWatch`).

**Watched stays watched** (`MusicPlayer#goesOnAsVideo` / `streamIfWatching`): while a YouTube video is on screen (streamed, or a downloaded one with
its picture), a next/previous song downloaded as sound only is streamed too (`YtOffline#forceStream`), on the same page, so the fullscreen stays. It used to
give way to the file and open the Music tab. Asked in `MusicTrackItem#getMediaEngine` (Music queue), `MediaSessionCallback#handOverYoutube`
(Favorites, playlists) and `YoutubeMediaEngine#playing` (what the page goes on with by itself: YouTube's own next, autoplay, a video tapped there;
`PhoneToCarTest`). Then made music, it goes on from its file (`MusicPlayer#backToFile`). Still from the file as music: offline, the app out of sight, music mode, or tapped in the Music tab. Only one id is streamed
on purpose at a time, so the video being left may report `playing` once it is no longer the one: `YoutubeMediaEngine#playing` ignores that (`leaving`).
Log: `MUSIC goes on as video (streamed: the download is sound only)`. `WatchOnTest`. Not confirmed on a device.

## PLAY log: a song ending and what follows (`util/PlayLog`, category `PLAY`)

One trail for "a song ended, what played next", one `seq` per transition and `after=` ms since the end on every line:
`song ended` (how, engine, id, page `size`, `shown`, `front`, `music`, `ad`) -> `resolving next` -> `next resolved` -> `next started`, or
`stopped after the song` (`why=`) when nothing follows on purpose. `PlayLog.begin` is called by `YoutubeMediaEngine#beginEnd` (page `ended`,
`stuck:*`, an autonav jump) and `MediaSessionCallback#onEngineEnded` (local engines; a second report within 3 s joins the same seq). A transition
still open after 8 s writes the warning `next did not start`, and the YouTube engine adds `page state while waiting for the next song`
(player state, `ended-mode` replay screen, ad classes, video paused/ready, page size). `MediaSessionCallback#onEngineStarted` closes it.
Steps outside an open transition are ignored, so ordinary plays leave no PLAY lines. New playback steps go through `PlayLog.step/warn`, not new
wordings in TRANSPORT/YT. Not run on a device; this was added to find the cause of "natural end does not start the next song on phone and
Android Auto, never on the tablet" (suspected: page size or visibility). Ask for the PLAY lines around a stuck song.

**Oct 30 log (phone, Home tab, music mode): the song ended, the page paused itself at 0:00 (`YT paused by=PAGE`, position 0, then buffering), no
`ended` event and the in-page end check (`endCheck`, a timer re-armed by every pause/wait) reported nothing, so there was no next song and no PLAY line at all.**
`YoutubeMediaEngine#probePagePause` now looks at the page 1.2 s after any pause the page made by itself (at most every 3 s) and writes
`PLAY page paused by itself | page=ps|endScreen|ad|paused|t|len|nearEndAgo|sameVideo|hidden end=..`; when the page is paused and at its end
(player state 0, the replay screen, within 3 s of the length, or in the last seconds a moment ago and back at the start, never with an ad showing) it goes on as
`stuckAtEnd("page pause probe")`. Not run on a device. If a song still stops, the `PLAY page paused by itself` line says which condition the page was in.

**Second Oct 30 log:** the first fix worked (probe `end=true`, next song after ~6 s: 1.2 s probe wait plus the page's own switch, whose first try resumed the old video's saved position
and was paused as "during a switch" until the watchdog retried 5 s later; left alone on purpose, the warm-up seek and switch handling are delicate). A later song ended with the replay screen up but
the ad flag set (`page=1|1|1|1|0.0|190|2|1|0 end=false`), and the ad guard blocked the end. Now the "was in its last seconds a moment ago, same video, back near 0:00, paused" memory counts
with or without the ad flag (it is never recorded while an ad shows); the weaker signs still need no ad. The probe waits 0.5 s (was 1.2) and looks once more 1.5 s later when the song had just ended but
the page did not read as ended yet.

**Third Oct 30 log (a song seeked forward, then let end):** the page paused itself at the end, and by the 0.5 s probe it had already gone on by itself (`page=1|0|1|0|15.0|186|1|1|0`: playing, ad flag set,
clock 15 s, last seconds 1 s ago), so "paused near 0:00" did not hold and the song was not taken as ended. The just-ended memory (last 5 s seen within 20 s, same video) now also counts when
the clock is under 2 s, the ad flag is set, or the clock is within 3 s of the length, paused or not.

## Smooth playback round (December): fixes, gapless, loading ahead, Go to channel, tests off the device

Gapless playback and "Same volume for all songs" were tried on the phone by the user and work. The rest was checked with the tools at the end of the section.

**Fixes to what was there**
- Hidden page (Home or Music tab in front): the end of a song was cut about 1.5 s early in loudness and the next one jumped in at full volume, because
  the fades were left out there. They run now, driven by `timeupdate` as well (`youtube_fade.js`). After a stall the sound eases back in.
- A page `playing` that only repeats what is known (after a stall, a seek) no longer publishes the whole session again: `MediaSessionCallback#syncPosition`.
- A switch that hangs: after 2 s `YoutubeMediaEngine#nudgeSwitch` asks the page what became of it (`YT` lines) and plays a video that was loaded but left paused.
- The ad check searched the whole document on every change of the page. It runs at once only for changes inside the player, and at most 3 times
  a second (`calmJs`) for the rest, like the banner and autoplay observers. 200 changes of a long feed: 170 ms before, about 34 ms after. An ad is sought to its end once, not on every change.
- A damaged or missing file in the Music queue is skipped (`skipUnplayable`, at most 3 in a row, `ENGINE unplayable song skipped`); it used to stop the music.
- **Open issue 5, fixed**: a hand-over to YouTube whose page never starts. `watchHandOver` gives it `OfflineFallback.startMs()` (30 s by default), then the
  song that was faded out is heard again, the session says what is true and a top popup tells the user (`TRANSPORT hand-over never started`).

**Gapless playback** (`MediaLibPrefs.GAPLESS`, Settings > Playback, experimental, off): `MediaEngineBase` reports `onEngineNearEnd` from 45 s before the end;
`MediaSessionCallback#nextAhead/canJoin` decide each time whether the next item may be joined (both files on the phone, sound only, same engine, speed and effects,
nothing that ends or repeats after this one) and `ExoPlayerEngine#setNext` puts it in the same player's list. The change is `onEngineMovedOn`: no fade, no new player.
Streamed YouTube can't be gapless (the page has one player): the fades and the silent warm-up are left out between two songs in music mode, no more.

**Gapless, second round** (the user still heard a slight pause between different local songs). Three causes, each reproduced in `DifferentSongsTest`:
- Local files play with Android's own player as installed (`MediaPrefs.AUDIO_ENGINE` = `MEDIA_ENG_MP`), which can't join: the switch did nothing for them. With
  gapless on `MediaEngineManager#getAudioEngine` gives ExoPlayer instead (VLC, if chosen, stays, and is not joined). Always ask that method, not the pref, which engine a file gets.
- Another sample rate or channel count made ExoPlayer play the song out and open a new sound output. `JoinAudioProcessor` (first in the chain) keeps a run of joined
  songs in the format of its first one (at least 44.1 kHz, stereo) and converts only the songs that differ; equal ones pass sample for sample.
- Silence at the ends (encoder padding, mastering): below -60 dB, up to 2 s at the end and 1 s at the start are left out, only where two songs join. The player's clock
  does not know what was left out at the start, `ExoPlayerEngine#pos` adds it (lyrics would be late otherwise).
`StageAudioProcessor` keeps its filters going through a join and switches the YouTube equalizer per song there, so downloaded and local songs join too.
`ENGINE songs joined` and `ENGINE songs not joined | why=` say what happened to each pair. Next pressed by hand still fades, on purpose.

**Load the next song ahead** (`YoutubeAddon.YT_PRELOAD_NEXT`, YouTube settings, experimental, off): 15 s into a song the page's player is asked for the queue's next
video (`preloadVideoById`, internal to YouTube's player; "unsupported" is logged if it goes away). Also near the end of a downloaded song followed by a streamed one.

**Go to channel** (`ytdl/YtChannelMenu`, `spotify/YoutubeChannel`, `Action.GO_TO_CHANNEL`): in every single-item menu of a YouTube video, the queue rows (held), the
artist's name on the Music tab, the YouTube control panel menu, floating buttons and All in One. While a video plays in the page its channel is listed in the search panel
(`YoutubeSearchPanel#showChannel`), because the channel's own page would leave the watch page and end the video; otherwise that page opens. InnerTube `next` gives the
channel (oEmbed as the fallback), `browse` its videos. `YT go to channel` / `channel listed` / `channel page` lines say what was found.

**Previous starts the song over first** (`PlaybackControlPrefs.PREV_RESTARTS`, Settings > Playback control, on by default): decided in one place,
`MediaSessionCallback#onSkipToPrevious`, for the car, media buttons, the notification and every Previous button on screen (the Music tab, the Home card and
a YouTube video without a queue each had their own copy of it before). Past 3 s (`PREV_RESTART_MS`) it seeks to 0:00, playing or paused; else, or pressed again, the song before.
Not for live streams, nor while another song is on its way. With it on, Previous stays available on the first song of a list (`isPreviousAvailable`), since it
starts that one over; off, it is dimmed there as before. A swiped cover always goes to the song before (`skipToPreviousTrack`). `TRANSPORT previous: this song from the start`.
Car mode's own use of the key and key bindings still come first. Tested off the device only (`PreviousTest`).

**Tests off the device** (`tools/`, for a session with network access to dl.google.com; run `tools/setup.sh` once)
- `tools/gw compile`: the app and the web module in Java, seconds instead of a CI round.
- `tools/gw app-tests [--tests "*Gapless*"]`: the real media service, queue and ExoPlayer on the JVM (Robolectric) with a fake sound output (`Speaker`) that records every sample.
- `xvfb-run -a node tools/page-tests/test.js [part of a name]`: the app's own page scripts, taken out of the Java source, in Chromium on a stand-in for YouTube's player.
- `tools/pictures/banner.sh`: not a test, draws `docs/banner.webp` (the README's banner, laid out in `docs/banner.html`; `banner.sh banner` redraws only that). The app's real screens
  draw themselves on the JVM (`tools/app-tests/.../ui/Pictures`, with the phone and car ones beside it; skipped unless `SHOTS` is set), playing made-up songs with our own covers
  (`tools/pictures/covers.js`): never put real artwork or someone's playlists in there. Run it again when Home or the Music tab changes its looks. A stand-in activity needs the real one's
  `ActivityInfo` (hardware acceleration), or round corners and glass are gone; what glides needs several frames drawn.
- They cannot show: YouTube's real page, a phone's sound output (open issue 6), Android Auto, how anything looks.
- `tools/gw test` (the older unit tests): `SubtitlesTest.testScheduler` can wait for ever on a slow start, since it needs every 10 ms caption to be shown in time. Not caused by the app; run the others by name.
- `Rig` waits (in real time) for the metadata database, which opens on a worker: `run()` drives the app's clock far faster than real time, so a 10 s limit there is about 1 s.
  Outside a test class itself `System.nanoTime()` follows that clock too, so it cannot measure real time.

### Crossfade and "Same volume for all songs" (Settings > Playback)

- **Why a crossfade**: the Diagnostic log showed songs joined with next to nothing trimmed, and a gap was still heard: most songs die away.
  `CROSSFADE` (seconds, 2, only with gapless playback, 0 is off) mixes the last seconds of such a song with the first of the next, in
  `JoinAudioProcessor` (equal power). A song still loud in its last 50 ms (over about -32 dB) goes straight on, sample for sample: a live album.
- **ExoPlayer ends the audio chain twice between two songs**, the second time with nothing in between (`flush, end, flush`). Everything held for
  the next song has to survive that (`got`): at first the held end was dropped there, which was not a mix but a song cut off 2 s early, and a
  test that only looked for a pause did not see it. `CrossfadeTest.theEndIsHeardUnderTheNextStart` looks for a drop of the level instead.
- **The end is held back only once ExoPlayer has the next file open** (`ExoPlayerEngine#onTimelineChanged`, its window is no placeholder): with a
  broken or slow file those seconds would be missing. The queue is looked at from 45 s before the end (`NEAR_END_MS`) for this.
- **Same volume** (`NORMALIZE`, off by default): the reference is -14 LUFS, which YouTube's player levels to. Files: `Loudness` decodes each once in
  the background (`LoudnessMeter`, BS.1770, within 0.1 dB of ffmpeg's ebur128), remembers it, and `JoinAudioProcessor` applies one gain for the
  whole song (at most +6 dB, never over -1 dBFS); a song not measured yet starts at -5 dB and moves to its real gain in about a second.
  Longer than 15 minutes: twelve parts of 15 s. ExoPlayer is used for it instead of Android's player; VLC is not levelled, nor is sound with more than two channels.
- Streamed: YouTube turns loud videos down itself (`video.volume`) but never raises quiet ones. `levelSong` in `youtube_fade.js` reads the video's
  `loudnessDb`, corrects the volume if the player did not, and raises a quiet song (up to 6 dB) **only when the page's effects are on**, as an element's
  volume can't go over 1 and Web Audio only for this would bring back the choppy starts. Log: `level: loudness=.. want=.. boost=..`.
- Streamed songs can't be crossfaded: the page has one player.

### A joined song froze (December 26, from a tablet's log)

- **Seen**: `ENGINE no progress` some way into a song that had been joined (6.5 s, 64 s), never in one that started by itself; nothing
  helped but a new player. **Cause**: the silence `JoinAudioProcessor` leaves out at a song's start (up to 1 s) keeps ExoPlayer's clock that far behind what
  is really read. For a file, `DefaultLoadControl` reads on only with less than 1 s left, so with 998 ms left out (plus the decoder's own delay) that never came:
  the song ended where the first read (1 MB) ended. The held-back end (silence + crossfade) could keep the *next* file from being read the same way.
  `ExoPlayerEngine.JoinLoadControl` reads on with less than 20 s plus the crossfade left. `AfterTheJoinTest`.
- **The clock is also behind the sound after another speaker** (Jan 2027, tablet, 128 kbit/s m4a, no gapless): the Bluetooth speaker came and went, the 2 s written for
  it were lost each time, and the song went silent for about 3 s every 65.5 s (1 MB), then at its end: `ENGINE sound output ran empty | lastFedMs=5313`. So the 20 s above hold
  for every file (at most 48 MB, for videos), and after `ACTION_AUDIO_BECOMING_NOISY` (`soundOutputChanged`) the seek that Play
  makes is never one ExoPlayer ignores (next but one below), so the clock starts over. `AnotherSpeakerTest`.
- **A YouTube song on repeat began twice** (the look at the page half a second after its pause, `probePagePause`, found the song "just ended" and playing again at 0:00, and took
  it for one more end): a look is dropped once an end was told since (`endsSeen`). `PhoneToCarTest#onRepeatItBeginsOnce`.
- **ExoPlayer ignores a seek to the millisecond it is at**, so the watchdog's "seek in place" did nothing: `seekInPlace` goes a little off (and past what was left out).
- **Android 17 silences an app that plays off screen without a foreground service**, with no error, and refuses it the audio focus
  (developer.android.com/about/versions/17/changes/bg-audio). `FermataMediaService#goForeground`: kept through a pause another app causes
  (`isAwaitingFocus`, 30 min at most) and through a short "stopped" between two songs (`LEAVE_MS`), taken before the focus is asked for (`beforePlay`),
  and tried again when refused. `STATE not in the foreground: may be silenced`, `FOCUS audio focus refused`. `OtherAppsSoundTest`. Not seen on a device: found by reading.
- **`ENGINE sound check`** (local files, once a song and when something changes): the level that came `in` from the decoder and went `out` after the effects,
  gain, player and device volume, output, foreground. A silence shows there where it comes from. `volume was left down` / `effects let no sound through` put themselves right.
- Up next (fullscreen panel and the tab's search panel) shows each video's channel (`YoutubeAddon#channelOf`); unknown ones are asked for once (`lookUpChannels`, oEmbed).
- Not covered by the tests: decoding with the phone's own codecs (`Loudness#decode`); look for `loudness measured` / `loudness not measured`. A file
  that could not be measured plays as it is and is tried again after the app's next start.

### Two of the phone's screens at once (blank video from Home)

- Android can make a second `MainActivity` (opened from the installer or a file picker, then from the launcher). The app asked the one **made last**
  (`MusicPlayer.activity`, `MainActivityDelegate.phoneDelegate`, the session's assistant), which was hidden or gone, so `needsDirectStream()` said there was no window and
  a song on screen was played directly, sound only. "Video" then took it for a downloaded one and opened an empty video screen.
- Now the one **in front** counts: `onActivityResume` sets all three; `MainActivity.finish` only lets go of the service with the last one. Log: `STATE one more screen of the app`,
  `STATE another screen of the app is in front now`.
- "Video" of a song played directly goes to YouTube's page (`MusicPlayer#streamVideo`), also when it was started with the app closed. `TwoScreensTest` covers all of it.

### Started on the phone, then Android Auto connects (December 28, from a phone's log)

- **Seen**: "Switch to video" on the car's Home, and from then on nothing played: each Play was heard for half a second. The song was still in the *phone's* page, the car
  has a page of its own. `YoutubeMediaEngine#playing` silences the phone's page while the car is there (so it can't cut into the car's playback), also when that page
  was the session's player: any `playing` event after the car connected (a new quality, buffering, Play) stopped it, and Play asked the same page again.
- Now it goes on on the car's page from where it is (`YoutubeMediaEngine#moveToCar`): when its video is asked for (`MusicPlayer#videoToCar`), on Play, on Next
  (`getYoutubeEngine`), and when the page reports `playing` while the session plays. Connecting alone moves nothing: the song plays on where it is until then.
- A page already silenced (`yielded`), or one that starts by itself while the session is paused, stays silent as before. Log: `YT goes on on the car's page`.
- `PhoneToCarTest` (what the pages are asked for; not YouTube itself, nor a car).

### A video still on its way cut into a song (December 29, from a car's log)

- **Seen**: Next on a YouTube video, an ad came first (16 s), a downloaded song was tapped meanwhile and played; 11 s later the video came up in the hidden page
  and took the session: `YT playing .. goesOn=false` with no tap before it. A page that gave way is silenced when it plays by itself, unless a video is awaited
  (`expectingPageNav`, the pending id), and that one still was. `leavePageForLocal` drops both now, and `YoutubeStartEngine#yieldToLocal` does it for a start that has no page yet.
- The ad's end paused the page after more than `SWITCH_PAUSE_IGNORE_MS`, so the session said "paused" with the video still to come: `isAdPause` leaves it out while an ad
  shows (three times at most) and plays on if the page really stays paused.
- `PhoneToCarTest`. Log: `the video on its way is not wanted any more`, `paused in the ad before the video: play on`.

## The grey play sign in fullscreen, the black box under the player

- A video that goes fullscreen while it is being loaded again (`emptied`, `ready=0`: the quality for video being taken) has no picture yet, and the
  WebView then draws its default poster, a large grey play sign. `FermataChromeClient#getDefaultVideoPoster` gives one clear pixel: black instead.
- The black box over the page under the player was YouTube's ambient mode: a canvas with a blurred copy of the video, 1.5 x 2.5 its size.
  `YoutubeWebView#hideAmbientLight` hides it by name and by size (page test "YouTube's glow behind the video").

## Picture-in-picture's buttons

`PipButtons` (from both places that open the window: `YoutubeFragment#onUserLeaveHint`, `MainActivity#enterLocalVideoPip`). Android shows its own
previous, play and next from the media session only while the app gives none, so they are all given with "play in background"; it places them
itself and shows at most `getMaxNumPictureInPictureActions()`, usually 3: play in background, play, next (previous only with room for 4).
Play in background is `MusicPlayer#playCurrentAsMusic`, then `moveTaskToBack`, which closes a picture-in-picture window and leaves the activity
as it is. In that order: once stopped, the app can't change tabs any more. The window is black meanwhile, or the Music tab showed in it.
`PipButtonsTest`. As the window opens, YouTube's page pauses and plays on within a few ms; the session stayed "paused" (the position of that
pause was answered after the page's `playing`), so the window showed Play, and play in background went back to where it had opened:
`MediaSessionCallback#playedOnByPage`, `PhoneToCarTest#aPauseThePagePlaysOverIsNone`.
