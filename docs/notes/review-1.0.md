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
- [ ] `RadioPlayer.loadArt`: tell the listeners once, not per cover. `NewReleases`: an empty look counts as looked.
- [x] `SearchSettingsFragment#focusInput`: not while hidden. `ItemContainer`: `counter` counted twice in `ifFail`.
- [ ] `SettingsFragment`: refresh the tiles on going back. `Action.get()` may be null.
- [ ] `YtDownloads`: room for the joined file is checked first; `loaded = true` last.

## The user decides (noticeable)

- Restore: restart also when the message is closed without OK (now the restore is applied days later, over what was added since).
- Server passwords and the chat key in backups.
- Mood covers on mobile data. Music going on by itself when the connection is back.
- Play after Stop starts the last library file instead of the last YouTube / Music queue song (`play()`, `RESUME_EXT_*`).
- Up next with a downloaded first entry: Next makes a queue of one (open issue 1); keeping the queue means streaming it, or playing the file and going on (`handOverYoutube`).
- A radio still loading replaces what was started meanwhile (`RadioPlayer.start`); a song that ends by itself meanwhile must not cancel it.
