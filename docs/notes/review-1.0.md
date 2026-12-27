# Review before 1.0.0 (December 27): what was found, what is done

Six read-only reviews of the whole branch. Read from the code, not reproduced on a device. Tick here as items are done.

## Done

- [x] The picture provider only hands out pictures, Felex's only dictionaries (`FermataContentProviderTest`).
- [x] Restoring files does not overwrite ones that are here; a downloaded item's id is checked before it becomes a file name.
- [x] Private Mode: a radio started is not remembered. Clearing Recently played also drops the place of what is paused, and the moods' covers.
- [x] A list still loading in the car does not take over what was tapped after it (`CarBrowser#playGen`).

## To do, not noticeable but for the bug being gone

- [x] `MediaSessionCallback#play`: the flags to go on after a call are cleared only after the focus was given.
- [x] Focus refused for a new song: the session stays "connecting" and Play is dead. Publish it as paused.
- [x] No connection and no window: keep the song and its place (`askedPos`), so Play goes on from there.
- [ ] A song that ends offline with nothing downloaded after it leaves the session "playing": pause.
- [x] `YtOffline.forceStream` runs out after 15 minutes while the video is still watched: renew it.
- [x] `FermataMediaService#goForeground`: `startForegroundService` belongs in the inner try, or the retry is never set.
- [x] `nextSpeed` while paused starts a MediaPlayer.
- [x] `Glass.setOverWebPage` is static but called by the phone's and the car's window: both redraw without end when only one is on a web page.
- [x] `MusicQueue#lookUpMissingChannels`: one thread at a time.
- [ ] The same: answers kept in the video store, saves grouped.
- [x] `ExpressiveSlider`: `isStill` asked when drawing, not once.
- [ ] `HomeImages`: limit by size. `YoutubeAddon.cacheVideoInfo`: copy only on a change.
- [ ] `NewReleases`: an empty look counts as looked.
- [x] `SearchSettingsFragment#focusInput`: not while hidden. `ItemContainer`: `counter` counted twice in `ifFail`.
- [ ] `SettingsFragment`: refresh the tiles on going back. `Action.get()` may be null.
- [ ] `YtDownloads`: room for the joined file is checked first; `loaded = true` last.

## Decided by the user, done (December 27)

- [x] Play after Stop goes on with the last YouTube / Music queue song (`play()`, `RESUME_EXT_*`; `CarBrowserTest.playAfterAStopGoesOnWithTheQueue`).
- [x] Up next with a downloaded first entry (open issue 1): as music it joins the queue behind the song playing, over a video it is streamed
  (`MusicPlayer.playUpNext`). Not covered by a test, nor seen on a device yet.
- [x] A restore restarts the app by itself after 4 s (`BackupFlow.RESTART_MS`), however its message is closed.
- [x] Server passwords and the chat key stay out of backups (`BackupPart.SECRET_KEY`); adding a server again replaces it with its new password.
- [x] Mood covers only where data is free, unless "Mood covers on mobile data" is on (`DiscoverPrefs.COVERS_MOBILE`); the listeners are told every 10 s.
- [x] No connection, with "Play downloaded when the connection stalls" (`OfflineFallback.ON_STALL`) on or off (`NoConnectionTest`):
  - A song ends and the next one is not downloaded: on, the downloaded ones follow, now also with no window of the app
    (`MusicPlayer.playOfflineWithoutWindow`); off, or with nothing downloaded, paused (`MediaSessionCallback.waitForConnection`) instead of "playing" in
    silence. Play goes on with the next one if there is a connection, else plays the same song again.
  - A stream that cannot start with no window: the same setting decides, at once if the app knows it is offline, else after the stall wait
    (`goOnStored`); off, it waits paused.
  - The next one is not looked for on the network when the app is offline (`prepareNext`): that was 6 to 10 s of silence.
  - A station or a voice search says "needs a connection" on the car's screen (`lookUpFailed`, which keeps a paused song on the card).
- [x] A station still loading gives way to what the user starts, pauses or stops meanwhile (`RadioPlayer.dropStart`), not to the list going on by itself
  (`movingOn`) nor to a pause YouTube's page reports (`MediaSessionCallback.pausedByPage`).
- [x] Memory and speed: station covers kept by size (20 MB, were up to 40), what is known of videos copied only for something new, channels looked up for
  the queue saved in groups, play history and stations read ahead at the start, the ambient light script rests while its page is hidden.
- [x] A song stuck on YouTube's page although it is on the phone (log of 2a8b807): `MusicPlayer.play` found "the same song" on the page and left it
  there (`continueAsMusic`), so "Playing the downloaded copy" and every Play after it changed nothing. Downloaded: now `playTrack`, from the file.
  A page that loses the video mid-song (paused by itself, `readyState` 0, player state -1) goes to the file after 3 s, where it was
  (`YoutubeMediaEngine.lostCheck`), instead of at the user's Play plus the stall wait. Not downloaded: as before.
- [x] The page scrolled past beside a square video: the ambient light that `hideAmbientLight` hides was also the pane's background. Black now.
- [x] Long texts: pictures with a few words (`ui/view/Hints`: Share with nobody found, battery tips, the sleep score), about 35 others shortened.
  On a phone the Diagnostic log's filters are icons beside its search box (`oneRow`).
- [x] Android Auto's search with no window of the app (log of 44e8ded): the tapped result is found, refused streams are given up on quickly, a clear
  message at the end (`media-screen-and-radio.md`, "No window of the app"). The Playlists card left empty (`home.md`).

## Open

- [ ] A song after an advert starts late (log of a6957c8: 9 to 25 s, five times): the ad check seeks the ad to its end (`attachAdObserver`), the page
  pauses there and the song comes that much later; once it never came. With "Try to skip advertising" off the ad plays instead. For the user to decide.
- [ ] Videos made for children do not play with only Android Auto's own screen open. YouTube's page without a window (a WebView kept by the service)
  might do it; not tried.
- [ ] Music going on by itself when the connection is back (it waits, paused, for Play now).
- [ ] Recently played looks up all its library songs before one plays: slow with a network share out of reach (`CarBrowser.itemsOf(RECENT)`).
- [ ] Search results that open Captions, Lyrics, Car mode or the Key tester do not scroll to the row (`SettingsJump.take/pageShown/back`).
- [ ] Automatic backups of two installs in one folder prune each other's (`BackupManager.prune`: an id per install in the name).
- [ ] Android's own backup has `spotify_auth.xml` (`data_extraction_rules.xml`, `backup_descriptor.xml`).
- [ ] The car's lists have no limit by size, only by count (300): long names in other scripts may be too much for one message.
