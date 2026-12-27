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

## Open

- [ ] A radio still loading replaces what was started meanwhile (`RadioPlayer.start`); a song that ends by itself meanwhile must not cancel it.
- [ ] Music going on by itself when the connection is back (it waits, paused, for Play now).
