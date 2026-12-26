# Android Auto stretch, Simple mode, YouTube radio, New releases: research and plan

Status: **research done, nothing built** except the `HOST window shape` log line (`MainCarActivity#logWindowShape`). December 2026.
"Tested" below means a real call was made from the cloud session; nothing here has run in a car.

## 1. What Spotify does

- The redesign is in open beta since 11-12 December 2026, stable during 2027. Press coverage gives Android Auto 18.3+, Google Maps 26.41+ and
  Google app 17.82+ as the versions it needs.
- **Spotify does not draw that screen itself, as far as can be told.** Google names Spotify, YouTube Music, Amazon Music and others as building on
  the Car App Library *media templates*. The app hands over tabs, sections and pictures, and Android Auto draws them. That the photographed
  build is this template version is an inference: icon, four tabs, grid sections, one round button and a mini player are what the templates offer.
- So the stretch under the bar is Android Auto drawing its own template. Google's pages that could be read say nothing about how another app gets it.
- Library state: `androidx.car.app` 1.8.0 (stable, 16 December 2026) has `MediaPlaybackTemplate` and `SectionedItemTemplate` in a `TabTemplate`
  (car API 8); 1.9.0-alpha adds chips, banners, spotlight, condensed items and the mini player (API 9). We are on 1.7.0.

## 2. Stretching under the bar

Our window is a projected `CarActivity` (`aauto.aar`, 2019). Its size comes from Android Auto, and the SDK has no call for insets or for growing it.

| Way | Stretch | Cost |
|---|---|---|
| A. Keep our window, handle the bar's area | Only if Android Auto gives us that area | Small. All features stay |
| B. Media templates, as Spotify | Yes, Android Auto draws it | No own layout. Sideloading in doubt, and YouTube cannot start (below) |
| C. Navigation surface, as `MirrorServiceFS` | Probably (a surface with visible / stable area callbacks) | Takes the map's place. Only tap, scroll, fling, scale: no raw touch or long press |

- Two public issue reports (search excerpts only, the repositories were not read) say that with the redesign some unofficial apps are already drawn
  *under* the floating bar, a Fermata fork among them. Xtream Player answered with a black strip. So A may already be possible.
- Our own note in `glass-and-ui.md` says the window *met* the bar on the user's car. The two disagree, and only the car can settle it: read `HOST window shape`.
  - `window` as wide as `display`: we are already under the bar. Backgrounds stay full width, and the bars, buttons and text move in by the inset.
    `MainActivityDelegate` skips the insets on the car screen today (`!a.isCarActivity()`), so that is where it goes.
  - Same, but `bars`, `cutout`, `tappable`, `overlays` all 0: same work, with a width and side set by the user (slider, Left / Right / Off).
  - `window` narrower than `display`: compare with the screen. If the bar is outside our window, A is not possible and only B or C stretch.
    `display` may itself be a virtual display of our size, so a photo of the same moment is needed as well.

**Recommendation: A.** Do not build B or C for the stretch alone.

## 3. Simple mode

Why not the real templates (B):
- Google's testing page says the "Unknown sources" switch does not apply to Car App Library apps, which must come from a trusted store. Media templates can
  only go to Play's internal and closed tracks for now. Check: does the **Mirror (full screen)** icon, also a Car App Library service, show in the car?
- YouTube plays in the YouTube tab's WebView and `MusicPlayer.play` needs a `MainActivityDelegate`. A template service has neither.

So: the same layout drawn by us, a switch in Settings > Interface > Android Auto, car screen only, off by default.
- **Frame**: app icon, up to four tabs along the top (or the side), one scrolling page, a round search button, a mini player that opens Music.
- **Home**: a two-column grid of shortcuts (picture + name), then shelves of square covers that scroll sideways.
- **Recents**: needs a small play history store; there is none today. **Browse**: moods, charts, new videos. **Library**: playlists, favorites, downloads, folders.
- **Customising**, with what exists (`ReorderListFragment`, the `*_AA` prefs): which tabs and their order, which shelves and their order, pinned
  shortcuts, cover size, tabs on top or at the side, light / dark / cover colour.
- Car mode keys (`CarNav`) and big targets from the start. The full interface stays one tap away.

## 4. YouTube radio (tested, works without signing in)

`POST youtubei/v1/next`, the same key-less endpoint `YoutubeSearch#innerTube` calls:

| Client | Body | Result | Compressed |
|---|---|---|---|
| `WEB_REMIX` (YouTube Music) | `videoId`, `playlistId: "RDAMVM"+id`, `params: "wAEB"` | 50 songs | ~31 KB |
| `WEB` (YouTube) | `videoId`, `playlistId: "RD"+id` | 25 videos (its Mix) | ~78 KB |

- Both start with the chosen video. The Music list had clean titles; the YouTube Mix had more remixes and re-uploads. A non-music video still gave 19 on the Music one.
- Read every `playlistPanelVideoRenderer`: `videoId`, `title`, `longBylineText` (the artist is the text before the first " • "), `lengthText`.
- More: send `nextRadioContinuationData.continuation` (or `nextContinuationData`) back. 49 came, **34 of them repeats**, so drop ids already queued.
- Not personal: it is the station for that song, not for the user's account.

Build:
1. `spotify/YoutubeRadio.of(videoId)`: Music first, the YouTube Mix if it is empty or fails. `innerTube` needs the client as a parameter
   (name, version, origin); the address can stay `www.youtube.com` (tested, same 50 songs).
2. `ytdl/YtRadioMenu.addTo(...)` next to `YtChannelMenu`, "Start radio" in `MediaItemMenuHandler`, `YoutubeVideoActions`, `QueueWidget`, `DownloadsFragment`,
   `YoutubeMediaEngine`'s menu. `Action.START_RADIO` at the END of the enum for keys, floating buttons, All in One.
3. Music mode: `MusicPlayer.play(a, items, 0)`; when the song already plays it carries on and only the queue changes. Watching: fill Up next (it has a maximum).
4. The queue's name (`MusicQueue#origin`) becomes "<song> radio". Fetch more with about 5 songs left, while online and the queue is still that radio.
5. Local files: search the title first (`YoutubeSearch.searchTrack`), then as above. Offline: `TopToast`, queue untouched.

## 5. New releases for you

YouTube's public list (`browse` with `FEmusic_new_releases`) answers without an account, but it is not personal: the test gave a mix of
unrelated regional videos. "For you" has to come from what the app knows:

1. **Whose**: count the artists of favorites, playlists, downloads and (once it exists) play history, newer counting more. Take the top 20 to 30. Followed
   channels can be added by hand.
2. **Channel**: `YoutubeChannel.ofVideo` gives the id. It is cached in memory only; keep it on disk, a video never changes channel.
3. **Latest videos**: the channel's own feed, `https://www.youtube.com/feeds/videos.xml?playlist_id=UULF` + the channel id without its `UC`
   (tested: ~7 KB, 15 videos, exact dates, and none of the Shorts that `channel_id=UC...` lists first). `UULF` is unofficial and there are reports of
   feed outages (404), so fall back to `YoutubeChannel#videos` (tested: 30 videos, ~44 KB, only "4 weeks ago", which `parseLockup` drops today).
4. **Filter**: newer than 30 days; no live streams, lyric or reaction videos (length and title words, like `YoutubeSearch.UNWANTED`); two per artist at most.
5. **When**: once a day, on Wi-Fi by default, two or three at a time, never while a song is starting. 30 feeds are ~0.2 MB a day (~1.3 MB if all fall back).
6. **Where**: a Home widget (`LibraryWidget` subclass), the first shelf in Simple mode, "Play all" into the queue. A notification later, if wanted.

A signed-in alternative (the YouTube tab's own cookies reading the subscriptions page) would be truly personal, but it breaks with every
page change and puts the user's account behind automated calls. Not recommended to start with.

## 6. Order

1. Radio: small, tested, useful at once.
2. Read the log from the car, then the stretch.
3. New releases, with the play history store.
4. Simple mode, which shows all of the above.

These endpoints are not an official API and can change without notice; every call needs a quiet fallback.

## Sources

- https://developer.android.com/training/cars/apps/media , https://developer.android.com/jetpack/androidx/releases/car-app ,
  https://developer.android.com/training/cars/testing , https://developer.android.com/reference/androidx/car/app/SurfaceCallback (read)
- https://android-developers.googleblog.com/2026/05/android-for-cars-unifying-platforms-premium-experiences.html ,
  https://9to5google.com/2026/12/11/google-starts-rolling-out-major-android-auto-redesign-gallery/ ,
  https://9to5google.com/2026/12/12/google-opens-android-auto-beta-to-everyone-as-redesign-rolls-out/ ,
  https://www.androidauthority.com/android-auto-redesign-toolbar-breaks-xtream-player-3746128/ , https://ytmusicapi.readthedocs.io/en/stable/faq.html
  (search excerpts only)
