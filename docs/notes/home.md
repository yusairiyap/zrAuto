# Home tab and widgets, start-up, welcome wizard

Moved verbatim out of CLAUDE.md so it is only read when a task touches this area.

## Home tab and its widgets

`ui/home/` + `ui/fragment/HomeFragment`. Home is **built into the nav bar** (name `"home"` in `NavBarMediator`, like
folders/favorites/playlists; not an addon) and is the start page: `MainActivityDelegate#defaultIntent` opens it when no
"open on start" tab is set and `HOME_OPEN_ON_START` is on (Settings > Home). The old "resume what played last" start is now
the media widget's **Continue** chip (`MainActivityDelegate#continueLastPlayed`). Action `OPEN_HOME` (end of the enum) is in
the FAB list, All in One and key bindings. Settings > Home (`SettingsFragment#addHomePrefs`) holds the page-wide settings;
what each widget shows is set on the widget (edit mode > its gear).

- **Pieces.** `HomeFragment` only passes its lifecycle to `HomeScreen`, which builds everything in code in the Music palette
  (`HomePalette`): `HomeBackgroundView` (picture or gradient), a `ScrollView` or `HorizontalScrollView` holding the
  `HomeGridLayout`, the greeting, the pinned edit chip bar (top right) and the status bar handling. `HomeScreen` is the
  `HomeHost` widgets talk to. No XML layouts on purpose.
- **Model** (`HomeModel`, JSON in `MainActivityPrefs.HOME_LAYOUT`, null = the default set): an *ordered list of cells*, each a
  stack of widgets of one size (w x h grid units). Only the order is stored; `HomeGridLayout` packs the cells first-fit along
  the scrolling direction, so one layout fits phone, tablet and car screen. Scrolling down = fixed columns, sideways = fixed
  rows (`HOME_ARRANGE`; by default sideways only in landscape under 600dp high). Widget type keys are saved: never rename one.
- **Edit mode** (chip top right, or a long press on any widget, or Settings > Home > Edit widgets): a hold of ~170 ms picks a
  widget up (a swipe still scrolls); the others glide aside (position FLIP animation in `onLayout`, sizes get a bounce);
  dropping on the middle of a cell of the *same size* stacks them (`canStack`); handles: remove (top left, with Undo), gear
  (top right) and resize (bottom right). All of it is in `HomeGridLayout`/`HomeCellView`; touches are caught in
  `HomeCellView#dispatchTouchEvent` *before* the children (so a button under the finger doesn't matter).
- **Stacks** (`HomeStackView`): swipe sideways to switch; dots show on swipe and fade after 1.8 s (always in edit/car mode);
  car mode gets prev/next buttons. Hidden stack members are `INVISIBLE`, which is also what deactivates them.
- **Options**: `HomeWidgetView#getOptions` (switch / choice / slider / button, `HomeOption`) after the common Look and Title.
  The panel is shown *inside the card* when it is 3x2 or bigger, else in a `HomeModal` card over the page (same rows,
  `HomeOptionsPanel`). Values live in the widget's JSON (`optInt/optBool/optString`, written with `setOpt`).
- **Look**: `STYLE_SOLID` (theme card), `STYLE_GLASS` (dark translucent), `STYLE_COLOUR` (the widget type's accent); "Same as
  Home" follows `HOME_CARD_STYLE`. Text/icon colours come from `color(ROLE_*)`; views made with `text()/icon()/iconButton()/
  chip()/header()` re-tint themselves when the look changes. Widgets that paint their whole card (media, ambience) override
  `ownBackground()` and stay white.
- **Chrome that hides**: exactly as the Music tab does it (see the fifteenth round): the tool bar goes GONE and the control panel and
  floating buttons are *suppressed* (`MainActivityDelegate#setOverlaysSuppressed`) at once, from `HomeFragment#switchingFrom`, before the switch
  commits, never faded. The background runs under the status bar through `BehindBarsLayers` (Android 15+) and the status bar takes the picture's top
  colour before that (`HomeScreen#systemBars`, restored with `MainActivityDelegate#matchStatusBarToBackground`).
- **Background**: `HomeBackground` copies the picked picture (system picker, no permission) to `files/home_bg.jpg`, shrunk to
  1600 px; `HOME_BG_VERSION` only says it changed. Blur is a small copy drawn large again (no RenderScript). Not in backups.
- **Car mode**: not on Home. `CarNav` leaves Next/Previous to the user's own key bindings while the Home tab is in front (`CarNav#isHome`,
  like fullscreen video: only an open modal, menu or panel over it is walked through, e.g. `HomeModal`, which is a modal scope). Home's cards are
  touched. Keep that in mind for new Home modals: mark them with `CarNav.markModalScope`. The stack's prev/next buttons stay on the car screen (touch).

### Smoothness rules (learned from the first tablet test)

- **Size before the first frame.** A widget that lays itself out by pixels overrides `onSized(wPx, hPx)` and reads
  `widthPx()/heightPx()`: it runs from the measure pass (EXACTLY specs only), so the first frame is already right. Never size
  from `onSizeChanged`/`getHeight()` in `onBind`; the Power gauge once drew small and then jumped (fixed that way).
- **Styles animate.** `HomeWidgetView#applyStyle(true)` cross-fades fill and text/icon tints (280 ms). Text/icon/progress views made with
  the base helpers re-tint themselves; a custom view recolours itself in `onStyleChanged`. Loading shows `spinner(dp)`.
- **Real blur** is `HomeBlur.blur(bitmap, strength)` (box blur on a small copy); a tiny copy stretched up shows as blocks. The
  media widget's wash and the background both use it. Pictures change through `MediaWidget.Fader` (two stacked images,
  cross-fade), texts through `swap`.
- **Own insets.** `HomeScreen` does not use `insetScrollableContent`: the title bar and the control panel are gone here, so
  there is nothing to follow. Top room is 0, bottom room is only a bottom nav pill (animated).
- **Entrance**: `HomeGridLayout#prepareEntrance` hides the widgets in `onShown` itself; `playEntrance` (one post later) brings them in.
  Doing both in the post showed the widgets for a frame first.
- **Edge fades** (`HomeFadeLayout`, wraps the scroller): content melts at the edges it can still scroll to (top/bottom, or left/right
  in sideways mode), clearing the part under a bottom nav pill, because Home opts out of the bars' own edge fade.
- **FABs are hidden** on Home (suppressed with the control panel, see above); the edit chip bar has a Settings chip
  that opens Settings > Home (`SettingsFragment.SHOW_HOME_SETTINGS`).
- `MeterBar` is a thin animated bar for widgets (Power breakdown, Data session limit).

### Second round (gestures, placeholders, now playing)

- **A widget that reads drags itself** (lyrics scrubbing, a stack's swipe) must keep the page from taking them: override
  `HomeWidgetView#gestures()` (`GESTURE_H` / `GESTURE_V`). `HomeCellView#claimGestures` holds the scroller off from the touch down
  when the page scrolls that way, and lets go once the finger moves the other way (a stack with nowhere to go lets go too).
  Waiting for the widget's own intercept is too late: the scroller intercepts first. A seek bar only needs
  `requestDisallowInterceptTouchEvent` on its own DOWN. Lyrics is the Music tab's `LyricsView` (scrub, tap a line to seek).
- **Resizing** shows a dashed outline of the size the handle would give (`HomeGridLayout` draws it over the cells) and applies it on
  release; the handle itself follows the finger. The inline options panel hides the three handles while it is open.
- **Look in Settings** shows Custom when some widget has its own look (`HomeScreen.styleShown`); picking one sets every widget
  (`HomeScreen.setAllStyles`), through the live model when Home is up, else the stored layout.
- **Placeholders**: `HomeSkeleton` (grey rows with a sweeping light) stands in for lists while they load (Library widgets, YouTube
  suggestions, and the suggestions again whenever the playing song changes: `stale`). A spinner is only for strips.
- **Opening something inside a card**: `LibraryWidget#drill(title, source)` swaps the rows for another source under a back chip
  (the playlists widget opens a playlist's songs; a tap plays one). Not saved.
- **Now playing** (`ui/home/HomeArt`): the item shown is what plays, else where the music queue stopped (cover and title right after
  start, like the Music tab), else the last session item; Play then starts it as music without leaving Home
  (`MusicPlayer.playTrack/playAsMusic`). The play button shows a spinner while the session is busy or a skip was just asked for.
  The cover is a square (never cropped) that dissolves into the blurred wash on its open side. Shuffle and repeat sit around the
  play button when the width allows, else under the seek bar.
- **Background from the cover** (`HomeNowPlayingBg`, Settings > Home > Background): the blurred cover fades from song to song.
  The background itself fades in after the bars extension has been applied (`HomeScreen#fadeBackgroundIn`), not stretching.
- **YouTube suggestions** play through `MusicPlayer#playYoutubeQuietly`: swapped into the page that plays, or the page is loaded
  without showing its tab; the screen stays on Home.
- **Greeting** sits pinned top left when the page scrolls sideways.
- New widgets: Sleep timer (`TimerWidget`), Audio effects (`EffectsWidget`, the equalizer's bands as bars), Info overlay
  (`InfoOverlayWidget`, a switch per overlay item, the car's twin prefs on the car screen).

### Third round (effects, queue, glow, status bar)

- **The `home` drawable is shadowed**: `fermata/src/auto/res/drawable/home.xml` (the Android Auto home button, a small glyph in a 960
  viewport) overrides any `drawable/home.xml` in `main` in the Auto flavor, which is why the nav icon stayed small. The tab's icon is
  `drawable/home_page.xml`; never add a drawable with a name the `auto` source set already has.
- **Edit mode and resizing draw a glow** (`HomeUi.glow`: a few strokes, wide and faint to thin and bright), not a dashed line. It draws
  outside the cell, which works because the grid, the scroller and its parents do not clip children.
- **Lists inside a card scroll** (`LibraryWidget#listScroll`, a ScrollView with fading edges); such a widget returns `GESTURE_V` from
  `gestures()` only while its list is taller than the card. `focusRow` scrolls a row into view (the queue's playing song).
- **Effects** (`EffectsWidget`, `media/engine/EffectsControls`): switches for the equalizer, bass, virtualizer and a fourth (YouTube's
  reverb, the platform's loudness), the equalizer's bands as bars and a preset stepper. Source: always `MusicPlayer.effectsOf(cb)`,
  the effects that are *heard*: YouTube's (`getYoutubeEffects()`, prefs the page follows, so they work with nothing playing) for the page **and for
  a YouTube song ExoPlayer plays** (its `StageAudioProcessor` uses the same prefs), else the platform's (`Platform`). `MediaSessionCallback#setAudiEffects` leaves the platform's off for those YouTube songs, so nothing sounds twice. A new effect source implements
  `EffectsControls`.
- **Android's own effects are only as good as their prefs**: the `AudioEffects` objects are released and made anew between songs, so a change made only on
  them is gone with the next song (that was "bass boost goes back to 0"). `media/engine/EffectsPrefs` is the one place that stores them: `Platform` writes
  there at once and reads its state from there, `AudioEffectsView` saves 300 ms after each change. Never read "what is set" off an effect object that the user
  did not just change (a new one says off and 0), never `requireNonNull` one (no virtualizer from Android 15 on: saving threw and was swallowed), and an
  effect switched off keeps its strength. An open effects panel holds the effects (`MediaSessionCallback#holdAudioEffects`).
- **ExoPlayer says "session 0" right after it is made** (media3 gets its sound session in the background), and the effects are made before the first song is
  prepared: they were attached to no player at all. That is why bass boost was not heard with "Same volume for all songs" or gapless on (ExoPlayer plays the
  files then) and was with both off (Android's player). `ExoPlayerEngine` now asks for a session itself. Tests: `EffectsStayTest`, `AllEffectsStayTest`, `EffectsPanelTest`.
- **Live Hall for files is a reverb the player sends its sound to** (`PresetReverb`): Android wants it on session 0, unlike the others, and its strength is the
  player's send level, 0 while it is off. So whoever switches it on also sets the level (`AudioEffectsView#sendToReverb`). VLC has no such sending: its own session.
- **Info overlay widget** embeds the real `InfoOverlayView` and applies the prefs as the Music tab does (`applyInfoOverlayPrefs`);
  it scales down to fit the card. **Queue widget** is a `LibraryWidget` over `MusicQueue#getPlayOrder`.
- **Ambience look**: its own `autoStyle()` is Colour (the sky); Solid and Glass make it a plain card (`ownBackground()` follows the
  style). `hasLookOption()`/`autoStyleLabel()` are the hooks for a widget that has a default look of its own.
- **Background**: the Background card has Picture / Cover of what plays. Leaving fades the bars' extension with the tab
  (`fadeBackgroundOut`), the status bar colour glides (`glideStatusBar`), and the cover background is not remade when it is the same song.
- **Covers lose black bars** (`HomeArt.trimBars`) so a square cover inside a 16:9 picture fills the card.
- A stack (or any widget) holding the page off needs `claimGestures` to be *called*: it was written but not wired for a round.

### Fourth round (play from widgets, swipe zones, chips, sliders)

- **Tapping a song or playlist in a widget plays it as the tab does** (`ui/home/HomePlay`: `tapped` / `list`): music-tab
  playback (`MusicPlayer.play`, so the queue is rebuilt) when `tapPlaysAsMusic`, else the session's `playItem`. Favorites,
  Playlists and their drill-in use it; never call `playItem` straight from a widget.
- **The whole card swipes a stack** (`HomeStackView#onTouchEvent`): content that consumes nothing never made the stack a
  touch target (only the title did), so the stack takes DOWN itself and starts the drag on the first horizontal move; with no
  neighbour to go to it hands the touch back (`requestDisallowInterceptTouchEvent(false)`). Neighbours move 55% of the width and
  cross-dissolve (smoothstep), so no cut-off ghost of the next card shows.
- **Queue widget** listens to `MusicQueue.Listener` while active, so it follows the queue as it changes.
- **Info overlay widget** is the real `InfoOverlayView` in chip mode (`setChipStyle(fg, fill)`: no shaded bar, no dividers, every
  item its own rounded chip in a `ChipFlowLayout`, same items/order/icons as the settings); it scales down only when the wrapped
  chips are taller than the card.
- **Effects widget**: a row per effect (switch + strength slider; the equalizer's row has the preset chip), the bars below when
  all rows fit and 90dp is left; bars can be dragged to set a band. What is shown is decided from the card's pixel height
  (`arrange`, from `onSized`), never from cell counts. `EffectsControls` gained `hasLevel/level/setLevel/setBand`
  (platform: BassBoost/Virtualizer 0..1000, loudness 0..`LOUDNESS_MAX_MB`; YouTube: the strength prefs).
- **Ambience** follows Home's look like any widget (no own default); it only paints its sky when the look is Colour.
- **Home's root is opaque** (`palette.background`) from the first frame; the picture/gradient fades in over it. A transparent
  root let the window's dark colour show through the tab crossfade as a veil.

### Fifth round (lists, entrance, art on seek)

- **`LibraryWidget` is a `RecyclerView`** (GridLayoutManager: 1 or 2 columns), not a column of views: rows are bound for what is on screen
  only, so a queue of hundreds costs a few rows, and coming back to Home rebinds nothing. A refresh is a `DiffUtil` against the old rows
  (`Row#key()` = its item, else its title). `Row` has a `current` flag: the playing queue row is filled with the accent instead of
  carrying a marker. `subFill` now gets a *setter* (`Consumer<Consumer<CharSequence>>`) that ignores a row that was recycled meanwhile.
  The playing row is scrolled into view once per song (`lastFocusKey`), never while the finger is on the list.
- **Thumbnails** (`HomeImages#loadUri/loadItem`) use the library's resized icon copies (`getBitmap(uri, true, true)`: decoded once,
  saved on disk, shared with the tabs' `recent` LRU), not the full picture, and fade in when they arrive late. The full-size path is
  only for the now-playing cover (`HomeArt`).
- **`HomePlay` always plays as music** (queue replaced, the screen stays on Home) when the Music addon is on; only streams and the addon
  being off go to the player they belong to.
- **`chip()` had never set its label** (every chip made through `HomeWidgetView#chip` was blank: timer presets, Settings chip); fixed there.
- **Entrance**: Home has two layers under its content that reach under the bars, `base` (the plain gradient, never faded) and `bg`
  (the picture). Like the Music tab's layers, both are at full alpha from the first frame (holding `bg` back and fading it in after the
  tab showed was what made a bare gradient appear first and the picture dissolve in 0.5 s later); `bg` is only faded when leaving
  (`bgShown`) and when a *new* picture arrives (`HomeBackgroundView#setImage`). Any index passed to `root.addView(.., index)` counts both.
- **Now playing**: no corner spinner any more. Items are compared by
  id (`HomeArt#same`), the trimmed cover is memoised, and the card/background skip a cover they already show, so a seek or lyric
  scrub that makes the player hand out another object for the song does not fade the art out and in. If it still does, the
  Diagnostic log has `home media: new item` lines (MUSIC).

### Sixth round (Android Auto layout, open issue)

- **The car screen has its own widgets**: `MainActivityPrefs.HOME_LAYOUT_AA`, the same JSON as `HOME_LAYOUT`; `HomeModel(prefs, car)` picks
  the pref (and its default set, `DEFAULT_TYPES_AA`) from `a.isCarActivity()`, and nothing is shared between the two. It is edited on the car
  screen (edit mode works there too); Settings > Home (its Android Auto pill) has "Copy these widgets to Android Auto" and "Reset the Android Auto widgets".
- **Now playing**: the play button's spinner (busy, buffering, just skipped) is wanted and stays; the spinners that were *not* wanted
  were the card's corner one (gone) and the page-centre one (below). The seek bar also asks the *engine* for position and duration (`MediaWidget#pollEngine`): the session's state and the item's metadata
  lag or lack both for YouTube, which left the bar frozen and not answering touches (a touch needs a length). `tick()` removes its own
  callback first, so a duration arriving late doesn't double the polling chain.
- **No page-centre spinner on Home**: `MainActivityDelegate#setContentLoading` (used by `BodyLayout` while a started playback comes up, among others)
  shows the big spinner in the middle of the page; `onHome()` keeps it off there, both when it is asked for and when its delayed
  show fires (a song picked in the Queue card used to bring it up over the dashboard).
- **Edit chips on a phone**: Background and Settings keep only their icons under 520dp, or the done tick went off the screen's edge.
- The bare bars on entering Home that this round left open are solved, see the fifteenth round.

### Seventh round (stacks go round, greeting, top info overlay)

- **Stacks loop** (`HomeStackView`): `pos` is unbounded while dragging or animating and `wrap`/`mod` bring it back (after each settle too);
  a swipe or the car's prev/next past the last widget goes to the first (and back). The dots measure circular distance.
  They show on touch and fade after 1.8 s; only edit mode pins them (`syncControls` also re-arms the fade when edit mode ends, which used
  to leave them up for good, and car mode no longer pins them: its prev/next buttons stay).
- **Greeting by the hour** (`HomeScreen#greetingText`): morning from 5, afternoon 12, evening 17, night 21 (10:47 pm is night). Each of the four
  can be replaced in Settings > Home (`HOME_GREET_*`, empty = the built-in words).
- **Info overlay on the greeting's row** (`HOME_TOP_OVERLAY`, `HOME_TOP_OVERLAY_AA` for the car screen): `HomeScreen#topInfo`, the same
  `InfoOverlayView` in chip mode (`HomeInfo#apply` fills it from Settings > Info overlay, the widget uses it too), one row before the edit
  button, shrunk to the room the greeting leaves and hidden while editing. The Info overlay *widget* drops its title row below 130dp of
  height (the chips get the whole card and a tap on them opens the settings) and fits its chips to the card minus its padding.
- **Ambience alone**: with "Pause with playback" the ambience is held only when music that *was playing* pauses or stops
  (`AmbienceAddon#wasPlaying`); the session repeats "paused"/"stopped" while nothing plays, and each repeat used to hold an ambience that had
  just been started on its own into silence. Held/released is in the Diagnostic log (AMBIENCE).

### Eighth round (Home settings page, info overlay fit, lyrics scrub option)

- **Settings > Home is a page of its own** (`ui/fragment/HomeSettingsFragment`, id `home_settings_fragment`, a `ReorderListFragment` with no rows, like
  `PowerSettingsFragment`): what holds on every screen (open on start, animation, widget look, background, the greeting's words) is
  listed first with no group around it; under two pills (Phone / Android Auto) are each screen's own settings, with their `*_AA` twins:
  layout (`HOME_ARRANGE`, `HOME_COLUMNS`, `HOME_GAP`), header (`HOME_GREETING`, `HOME_TOP_OVERLAY`) and widgets (edit, copy, reset). `HomeScreen`
  picks the twin from `a.isCarActivity()`. The row helpers (`addValueSliderRow`, `addChoiceRow`, `addActionRow`) now live in
  `ReorderListFragment` for both pages. Settings has only a button for it; its Back goes to Home when it was opened from Home's chips.
- **Info overlay widget**: chips a little smaller than the Music tab's (`HomeInfo.apply(.., factor)`), smaller still under 130dp of card, and placed
  by hand (top-left pivot, pushed down to the middle) when scaled, so a two-line set of chips never overflows the card.
- **Lyrics widget** has a "Scrub and tap lines to seek" switch (`scrub`); off, the view is not interactive and the card claims no
  gestures, so the page scrolls over it.

### Ninth round (top overlay row, stack buttons, ambience in the car, cold start)

- **The top info overlay is one row that scrolls** (`HomeScreen#topScroll` around `topInfo`; `InfoOverlayView#setOneRow` / `ChipFlowLayout#setOneRow`):
  it used to be given a fixed width from one measurement, and a reading that grew a digit (-2509 mA) wrapped the last chip onto a second
  line. Now the scroller is as wide as the room the greeting leaves (or as the chips if narrower), re-fitted whenever the chips change
  size, and the end fades out when it scrolls.
- **The car's stack buttons fade with the dots** (`HomeStackView#fadeArrows`); a tap on a hidden one only brings the controls back.
- **Ambience asks for audio focus** (`AmbienceEngine#requestFocus`, transient "may duck", changes ignored) when it starts while the app's own
  player is not playing; with Android Auto connected, a stream from an app holding no focus was not played through the car (the card and
  notification said playing, nothing was heard; first thing after an app start). Not confirmed on a car: the Diagnostic log has
  `AMBIENCE audio focus result=` and `track playing state= device=` lines to read if it still stays silent.
- (The window-wide start-up veil that was here is gone, replaced by the Music tab's own quiet start; see the fifteenth round.)

### Tenth round (playing rows, item pickers, car header)

- **Favorites and the songs of an opened playlist mark the playing song** like the Queue: `LibraryWidget#watchesPlaying()` listens for
  `onPlayableChanged`, `playingIds(a)` is the session item, the queue entry's source and the favoritable item, and a row is current when
  its `getOrigId()` is in it; `focusRow` brings it into view once per song. `marksPlayingOnTop()` is for lists whose top-level rows are songs.
- **All in One and Pages pick their items** (`TileWidget#pickOption`, "Pick the items"): a card of chips like the ambience sounds picker, a
  tap shows or hides that tile (`opt "items"`; empty = the card's own default set, so a page added later still shows, "-" = none).
  `candidates()` lists what can be picked, `defaultPicked(key)` what shows before anything was picked (Pages: the bar's pages, and the old
  "settings"/"hidden" switches still count).
- **Tile cards size from their pixel height** (`TileWidget#applySize`, from `onSized`): the icon shrinks to fit and the names only show
  when they fit under it (Labels "Automatic"); a card two cells high on a wide car screen is short in pixels, which is what clipped the names.
- **Car screen, scrolling down**: the edit button and the info chips sit on the middle line of the greeting's two lines
  (`HomeScreen#alignHeader`, a translation, since the pinned bar and the greeting have different heights); both stay pinned when the page
  scrolls (only the greeting scrolls away).

### Eleventh round (title rows that give way, data strip, chip sizes)

- **Power and Data drop their title row (icon, name, arrow) when the card is too short in pixels**, like Fuel does in a strip: `PowerWidget#applyHeader`
  (a strip always; the meter under 174dp, the graph/breakdown under 160dp) and `DataUsageWidget#layoutFor` (a strip always; a ring card under ~152dp,
  the breakdown list under ~166dp). The figures then open the tab on a tap (`body.setOnClickListener`), and the ring/meter size and the session-line
  room are worked out with or without the 34dp row (`headerOn`). Decide such things from the measured height, never from the cell count.
- **Data usage strip (4x1)** shows the total and its "of 18 GB · 72%" on the left and, beside it, the Android Auto session (`home_data_car_session`:
  used of the limit, what is left, with the bar; "Starts when Android Auto connects" while no session runs) when the session limit is on and the
  option "session" is on; otherwise the four kinds as a small 2x2 grid (dot + name + figure).
- **Info overlay chips are all one height** (`InfoOverlayView#layoutChips`): the icon-only Downloaded chip was only as tall as its icon, shorter than
  the chips with text; every chip wrapper now has the height of one text line plus its padding and the icon-only one is as wide as it is tall.
  The cut chip at the row's right end in the earlier build was the row running under the edit button; the row is now fitted to the room the
  greeting and the button leave (see the ninth round).

### Twelfth round (chips that turn opaque, start-up wait, edge fades)

- **The top info chips** (`HomeScreen#updateTopInfoScroll`, fed by the page's scroll through `HomeGridLayout#setScroller(s, onScrolled)`: a scroller has ONE scroll listener, and the grid's own `setScroller` was silently replacing the one `HomeFadeLayout#follow` had set, so the chips never reacted until edit mode was toggled (which re-applies them)): staying
  pinned, their fill blends from the translucent chip colour to an opaque panel colour over the first 56dp of scrolling
  (`InfoOverlayView#setChipFill`, which only recolours the chips' drawables), so widgets passing under them don't show through. Settings > Home >
  Header has "Hide the info chips while scrolling down" (`HOME_TOP_OVERLAY_HIDE`, `_AA` twin): they then leave with the greeting, fading.
- **No `setHorizontalFadingEdgeEnabled` on the chips' scroller**: on the car screen the built-in fading edge drew hard dark boxes at the row's
  ends (the "weird cut"). The row sits in a `HomeFadeLayout` (a layer cleared with gradients, as the page's own edge fade, which draws right there).
- **An opened playlist's songs have no play button** (a tap on a row plays it); the playlists themselves keep theirs, back at the top they come back
  with the list's fade.

### Thirteenth round (icon-only media chip)

- **The media widget's chip (Watch / Fullscreen / Open Music) is icon only on the car screen and at low density** (`MediaWidget#setChip`: `host.isCar()` or
  density under 1.5, i.e. under 240 dpi): the words were as big as the card's title there. The name stays as the chip's content description. The wide card then leaves only ~48dp (not 132dp) beside the title for it (`chipIconOnly()` in `MediaWidget`).

### Fourteenth round (back to Home, chip fixes, open issue)

- **Car mode, long Previous at the top of a tab goes to Home** when Home is in the bar (`CarNav#back`, `homeIsThere`: in `NavBarMediator.getTabs` and not
  hidden), else to what's playing as before. Inside a folder or playlist it still goes up one level first.
- **One scroll listener** (`HomeGridLayout#setScroller(s, onScrolled)`): the page edge fade redraw and the chips' opaque/hide step now run from the same listener
  as the grid's on-screen check. Anything else that needs the page's scroll goes there too.
- **Rapid edit-mode toggling crashed on Android Auto** (cause not seen; no log yet). Found and fixed on the way: `InfoOverlayView#setChipStyle` threw away the chip
  wrappers when the fill differed (which the chips' scroll fill makes routine), leaving item views attached to the old wrappers, so the next `addView` threw
  "already has a parent"; it recolours them instead. The chip bar's delayed transition now ends a running one first, and the toggle is logged
  (`HOME edit mode on/off`). If it still crashes, the crash is in the Diagnostic log (`DiagnosticLog#installCrashHandler` writes it): read the stack there.
- **`ChipFlowLayout` makes every chip of a line as tall as the tallest** (the icon-only Downloaded chip stayed shorter than the others even with a minimum height).

### Fifteenth round (the late fill-in, found; light theme; centring; last played; edit button; downloaded badge)

- **The cause of the late fill-in under the status bar and navigation bar, and of the start-up flash (open for five rounds): Home's root was a
  plain `FrameLayout`.** The tab-switch crossfade (`ActivityDelegate#crossfadeFragmentViews`) and the start-up fade put the tab's root at alpha
  below 1; a view that reports overlapping rendering (every ViewGroup by default) is then drawn through an offscreen layer *the size of its own
  bounds*, which cut off the background layers (`base`, `bg`) wherever they reach past the root under the bars, for the whole fade, and popped
  them in at the end. The Music tab never had it because its root is `OverflowFrameLayout` (`hasOverlappingRendering()` false, the alpha is
  applied to each child). `HomeScreen`'s root is that class now. **Any new tab whose background reaches under the bars needs it too.**
- **Home hides its bars the way the Music tab does** (the other half of "the Music tab has no glitch"): in `HomeFragment#switchingFrom`, before the
  transaction commits, the tool bar goes GONE and `setOverlaysSuppressed(true)` takes the control panel and the floating buttons away, all at once.
  Fading them (what Home did: the tool bar 160 ms, the control panel with `setCovered`) resized the tab in the middle of its fade in: on the car
  screen the sideways grid has a row count from its *height*, so the whole grid re-packed when the tool bar finished going. `switchingTo` gives
  them back (not `leave()`: after the next tab, the Music tab, suppressed them there, giving them back again would undo it).
  `MainActivityDelegate#keepsOverlaysAway` (Music or Home) is what the picture-in-picture exit and `resyncOverlaysAfterSwitch` check.
- **Quiet start, as the Music tab's** (`HomeScreen#onViewCreated(quiet)`, `quiet` = restored, or the first fragment shown since the app started): the root
  stays at alpha 0 for `QUIET_MS` (500 ms), then fades in over 350 ms with the widgets' entrance. The window-wide veil of the earlier rounds
  (`veilStartup`, `liftStartupVeil`, `isStartupVeil`, and the tool bar mediator's check of it) is deleted: it faded the whole window, bars included,
  and never ran on the car screen at all.
- **The bars are veiled until the first tab is up** (`MainActivityDelegate#veilBars`, end of `init`): tool bar and nav bar at alpha 0 and the
  overlays suppressed, so no empty pills show while the permissions are checked; the first `showFragment` fades the two bars in
  (`unveilBars`, 500 ms later on Home/Music to match their quiet start, 200 ms on other tabs, 4 s fallback).
- **Light theme.** `HomeBackgroundView` dims and shades towards white (`veil`) and its plain gradient is barely tinted (`plainTop`); the
  greeting and the top chips use the theme's own text colours on a picture too, and the chips' opaque fill (a theme panel colour) now has
  matching text (white text on the light panel was the invisible "weird" chips). Cards: `HomeWidgetView#lightText/color/applyStyle` treat a light
  theme as light cards in every look (Glass = white glass with a hairline, Colour = a pale tint of the accent, theme text on both); a card that
  paints itself says `ownBackgroundDark()` (the Ambience sky stays dark; the media card is the Music tab's whitish wash in a light theme, with the
  theme's play button colours, seek bar and chip). Dark-theme looks are unchanged on purpose.
- **Centred between the screen's edge and the side pill** (`HomeScreen#measureSideExtras`, re-run by `onSidePreDraw` whenever the root or the pill moves; the
  first version centred on the whole window and left the cards cramped against the pill): body_layout pads every tab clear of a side navigation pill on that
  side only, and by more than the pill's visible width, which left a thin margin on one side and a wide strip on the other. Scrolling down, the side with the
  smaller margin gets the difference as extra grid/greeting/header padding (`extraLeft/extraRight`), so the margin from the screen's edge to the first card equals
  the gap from the last card to the pill (no side pill: centred in the window). The `HOME side room` lines in the Diagnostic log say what it worked out. Scrolling
  sideways keeps its padding, and `HomeGridLayout#setViewportWidth` centres a row that is shorter than the page (no scrolling); a longer one scrolls as before.
  Not verified on the car screen: if its left edge is still clipped there, look at what the window's real left edge is (the car may be letterboxing the display).
- **Edit button off** (`HOME_EDIT_BUTTON`, `_AA` twin, Settings > Home > Header): the chip bar is GONE while not editing; the greeting and the info chips
  take the room back (`applyHeaderRoom`). Edit mode stays a long press, Settings > Home > Edit widgets, and **Home's long-press menu in the navigation
  bar** ("Edit home screen layout", `NavBarMediator#contributeItemMenu`, `HomeScreen.startEditing`).
- **Last played song in the widgets right after the app starts**: `LibraryWidget#playingIds` also takes `HomeArt.displayItem` while nothing is loaded
  (the queue's saved track, or the resume item), so Favorites, an opened playlist and the Queue mark it and scroll to it. The Playlists widget opens the
  playlist that holds that song by itself, once per widget (`openHolding`; "Open the last played song's playlist" switch, backing out sticks).
- **Downloaded badge** at the end of a favorite / playlist / queue row whose song is on the phone (`LibraryWidget.RowHolder#updateBadge`): just the download icon
  inside the row's own `main` layout (so the playing row's fill runs under it), not a chip of its own; `YtDownloads.Listener` refreshes the rows on screen when a
  download finishes or goes.

### Sixteenth round (smooth bars, shared clipping, auto-rotate, grow, tile colours)

- **The tool bar is still seen fading when Home comes up** (`HomeFragment#fadeGhost`): it goes out of the layout at once (Home is laid out once, see the fifteenth round), but a
  picture of it is drawn in `main_activity`'s overlay and faded over 180 ms. Anything that must leave the layout at once and still look as if it faded can do the same.
- **Unclipping the containers for the status bar is shared** (`ui/view/BarsClipping`, used by `BehindBarsLayers` and the Music tab): both tabs unclip the same containers and
  overlap while one fades out and the other in; each used to keep its own copy of "how they were", so the second one to unclip saved the first one's unclipped state
  as the original and restored THAT, leaving the containers unclipped for good: every other tab's list then scrolled out behind the status bar with no top fade over
  it (the see-through status bar that came and went). One original per container, a count of users, restored when the last lets go (`BODY containers clipped again`
  in the Diagnostic log). **Never save and restore `clipChildren` / `clipToPadding` of the shared containers yourself.**
- **Stacks can turn by themselves** (`HOME_STACK_ROTATE`, seconds, 0 = off, Settings > Home; `HomeStackView#scheduleRotate`): after the interval a stack on screen goes to
  its next widget unless edit mode, a finger or a swipe is on it; a touch starts the wait over. At least 3 s (`HomeScreen#stackRotateSeconds`).
- **A resized card grows into its new size** (`HomeCellView#growOnNextSize`, started from `onSizeChanged`): it is already laid out at the new size and is drawn scaled
  down to the old one, settling over 320 ms with the pivot travelling from the top left to the centre; the others glide to their places as before. (An animated real size
  would relayout the widgets every frame.)
- **Tile colours in a light theme** (`TileWidget#hue`): deeper and darker (saturation 0.78, value 0.62) than the pastel used on dark cards; All in One and Pages use it.

- **A song's natural end that did not go on** (reported as "sometimes", more in a light theme; the light theme itself cannot reach playback, but a
  system theme that follows the clock recreates the activity at dusk and dawn, and `YoutubeFragment#onDestroyView` stops playback then by design): the move to
  the next track in `MediaSessionCallback#engineEnded` was a chain of futures with no failure handling, so a next track that could not be resolved or prepared
  (a connection that gave out in the car) vanished without a trace. Now it is logged (`TRANSPORT engine ended: ...`), tried again twice 2.5 s apart, then stopped
  cleanly. Not confirmed as the cause: next time, ask for the Diagnostic log's TRANSPORT and YT lines around the end of the song.

### Seventeenth round (toolbar room, row menus, stack swipe in edit mode, sideways centring)

- **Leaving Home keeps the tool bar's room** (`HomeFragment#switchingTo`): when the tab coming up has a tool bar, the bar goes INVISIBLE (not GONE) with alpha 0 before the
  switch commits, so that tab is laid out with the bar's room from its first frame; it used to appear a frame later and push the list down (the list "suddenly scrolled a
  bit" on coming back to Playlists/Favorites). `HomeToolBarMediator#disable` then fades it in under the next tab's own mediator.
- **A shorter crossfade into Home** (`ActivityFragment#getFadeInMillis`, 200 ms by default, 110 ms for Home; the outgoing tab fades in at most the same time, and the
  tool bar's picture too): Home is mostly background, so the old tab (and a toolbar picture) showed through it for the whole fade.
- **Sideways rows are centred between the screen's edge and the side pill too** (`HomeScreen#sidewaysCentre` -> `HomeGridLayout#setViewportWidth(w, centreX)`): a row shorter
  than the page sits so that the margin before the first card equals the gap after the last; a row that needs the room scrolls as before (lead 0).
- **Library rows can open the tab's long-press menu** (`LibraryWidget#supportsMenu`, Favorites and Playlists; option "Menu on long press", on by default): a long press on a row
  opens `MediaItemMenuHandler` for its item, and the row is marked `home_no_grab` so the card does not take that press for picking itself up and starting edit mode. In edit mode
  the cell takes every touch as before, so a hold still moves the card. Turn the option off to get the old long press (pick up, edit mode) back on those rows.
- **A stacked card swipes in edit mode** (`HomeCellView#onTouchEvent` feeds `HomeStackView#onTouchEvent`): the cell intercepts everything while editing, so the stack never saw a
  touch; a sideways swipe now turns the stack, and holding for `PICKUP_MS` still picks the card up (the stack gets CANCEL then).

### Eighteenth round (same menu on rows, fade through, smoother auto turn)

- **The row menu is the tab card's menu**: `MediaItemMenuHandler(menu, item, listItem=true)` (the Home widgets' third argument). The short menu a bare item gets (no view) lacked
  Play, Play as music/video, Add into queue, Search alternative videos, Refresh thumbnail and Preferred media engine, all of which were gated on `view != null`; they now
  check `listItem`. Play from Home goes through `HomePlay.tapped` (what a tap on that row does), not the session directly. Select only exists in the tabs (it needs their list).
- **Home fades in only after the old tab is gone** (`ActivityFragment#getFadeInDelayMillis`: 70 ms for Home, then 140 ms in): a plain crossfade left the old tab's grid and its tool bar
  showing through Home for a few frames (seen frame by frame in a screen recording). The old tab fades out in the delay, the tool bar's picture in the same 70 ms.
  `ViewPropertyAnimator` keeps its start delay between calls: the crossfade always sets it (0 for the tab fading out).
- **A stack turning by itself** (`HomeStackView#animateTo(index, auto=true)`): 620 ms with a fast-out-slow-in curve (it starts from rest, unlike a swipe settling), and the widgets are
  drawn from hardware layers while it moves (`layers`), so sliding and dissolving two heavy cards is a transform per frame, not a redraw.

### Nineteenth round (picture of the old tab, panel on Music to Home)

- **The "shadow" entering Home was two things, seen frame by frame in a screen recording**: the old tab's list jumped up the moment the tool bar left
  the layout (its content insets follow the bar), and the 70 ms fade-through of the previous round then dipped through the bare background before Home
  came in (the dip made the jump easier to see). Now `HomeFragment#ghostOf` (from `switchingFrom`, before `putBarsAway`) draws the tab being left into a
  bitmap (filled with the theme's `colorBackground` first, so it is opaque) in its parent's overlay, and fades that out over `GHOST_MS` (180 ms, the tool
  bar's picture too) while Home is simply there at alpha 1 (`getFadeInMillis()` 0, so `ActivityDelegate#crossfadeFragmentViews` skips the fade; the tab
  left is GONE at once). A picture is taken only when the tab is laid out and fully opaque, and never of the Music tab (a WebView/SurfaceView does not draw
  into a bitmap; Music to Home keeps the short 140 ms crossfade). Do not go back to fading the old tab's real view: it relayouts under the fade.
- **The tool bar's own picture is faster than the tab's** (`BAR_GHOST_MS` 90 ms, decelerating, against `GHOST_MS` 180 ms): the bar is a dark pill, and
  at the tab's pace it stayed over the bright Home for a moment as a black bar at the top left. The strip of the tab's own picture that the bar (and the
  status bar) sat over is bare dark background too, so `GhostDrawable` fades that top band on its own, faster alpha curve than the rest of the picture
  (what was still seen as a black bar from Favorites to Home after the bar's picture alone was sped up).
- **Music to Home showed the control panel**: Music's `onHiddenChanged` -> `setListening(false)` ran during the commit, after Home had suppressed the
  overlays, and gave them back. `MusicPlayerFragment#suppressOverlays` now keeps them suppressed while `MainActivityDelegate#activeKeepsOverlaysAway()`
  (Music or Home is the tab being shown; the active id is already the new one during a switch). Any tab that suppresses the overlays must go through the
  same check when it hides.

- **Play as video from a Home row's menu** (`HomePlay#asVideo`): the menu's Play as video used to fall through to the session's `playItem`, which
  started the item without bringing the video up. It now does what the tab's `playTapped(pi, false)` does (`getBody().playItem`, which enters fullscreen
  video; externally played items go through `playExternally`), even while music mode is on.

### Twentieth round (rows refresh after their menu, queue reordering)

- **A Home row's menu changes show in the lists at once** (`MediaItemMenuHandler#onClosed`, set by `LibraryWidget#showMenu`): the library sends no notice when a favorite is
  removed or a song is added to a playlist (the tab only reloaded its own fragment), so the cards stayed as they were. When the menu closes the widget fires
  `FRAGMENT_CONTENT_CHANGED`, which every `LibraryWidget` already answers with a forced refresh (an unchanged list does not blink, see the signature), and once more
  450 ms later for changes that finish in the background.
- **Rows move with a drag handle only** (`LibraryWidget#supportsReorder`/`reorderOn`/`onReordered`, option "Drag handle"; an `ItemTouchHelper` started from the handle, since a long
  press never drags any more). The Queue card (on by default), Favorites and an opened playlist's songs have it; rows move in the adapter on the way and the move is committed once on
  drop (`onReordered`, positions as fetched). Queue: `MusicQueue#move(from, to)` in play-order positions. Favorites: `Favorites#moveItem`, mapped back to library positions when
  "Latest first" reverses the list (`FavoritesWidget#libraryIndex`). An opened playlist: `Playlist#moveItem` through `PlaylistsWidget#songIndex`. `rowsEditable()` is false for a
  top-level list of playlists, so those have no handle or remove button. A refresh that arrives while a row is held is held back and run after the drop (`dragging`, `refreshAfterDrag`).
- **Remove button** (option "Remove button", left of the row; `LibraryWidget#supportsRemove`/`removeByDefault`/`onRemoved(position, row)`): the row leaves the card at once.
  Queue on by default (`MusicQueue#remove(position)`); Favorites and an opened playlist off by default (`removeItem`/`removeItems` on the library, the row passed in).
- **The Queue card's long press is its menu** (option "Menu on long press", on by default, `QueueWidget#showMenu`): Play next (`MusicPlayer#playNext`), Play as video
  (`HomePlay#asVideo`), Download (`YtDownloadMenu#addTo`), Share (`ShareSheet`), Remove from queue (`indexInPlayOrder`). The old long-press reorder is gone ("Reorder on long press"
  removed). Never run on a device.
- **Thumbnail quality** (Settings > Storage and cache, `BitmapCache.THUMB_QUALITY`): High = the largest YouTube picture (as before), Highest (experimental, `THUMB_QUALITY_HIGHEST`) = video frames. Home's card and background, the Music tab cover
  and notifications all follow it. With Highest, a YouTube album art is a picture of the video at its middle (`ytdl/YtFrames`, `YtStreamResolver#frames`): the tallest stream
  up to 2160 lines in VP9, AV1 or H.264, falling back to lower ones after up to three tries. It is kept as `ytframe://<id>/2160.jpg` in the image cache (the file keeps its
  size; memory gets a copy capped at 2160 on the long side, `capFrame`). Callers show the balanced maxresdefault.jpg first (`BitmapCache#getBalancedCover`) and swap in the frame
  when it arrives (`HomeArt#fetch`, `MusicPlayerFragment#loadArt`, `FRAME_KEY`); a frame already in memory is shown straight away. "Refresh thumbnail" drops the frame too.
  Only those callers ask for frames (`getVideoFrame`); lists, icons and the lock screen get the balanced picture from `getBitmap`. Captures run one at a time on their
  own thread (`frameQueue`/`frameExecutor`), never on the app pool, which has 5 threads (`FermataApplication#getMaxNumberOfThreads`): a slow capture on the pool starved
  every list and the Home blur. Only MP4 streams are read (AV1, H.264), since a 4K WebM stream failed in `setDataSource` on the device.
  The still is the most contrasty of three stills at 45/50/55% of the length (`YtFrames#score`, dark ones penalised). The swap from the balanced cover fades over
  `HomeArt.FRAME_FADE_MS` (1400 ms): frames are marked with `HomeArt#markFrame` and the card, background and Music tab look that up with `isFrame`.
  Logged under ART. Not run against live YouTube from the cloud session.
- **Channel names**: a playlist or Favorites row's artist line (the tab's subtitle in `PlayableItemBase`, and the widget's rows in `LibraryWidget#artistOf`) goes through
  `MusicTrackItem#cleanArtist`, so "Artist - Topic" shows as "Artist" as on the Music tab.

- **Rows picked up or removed must move in the adapter's own list** (`RowAdapter#adopt`): a refresh whose rows look the same as the ones shown (same signature) used to
  replace `rows` without handing the adapter the new list, so a drag or a remove moved rows in a list the adapter was not reading, and the rows were rebound from one
  that had not moved (a song seen twice, the other one gone from view). `render()` adopts the list on that path, and a drag start / a remove adopts it again.
- **Removed rows leave with an animation**: the list has a `DefaultItemAnimator` (add 200, remove 220, move 240 ms, no change animation: refreshes in place must not blink;
  none when Home's animation is off), so a removed queue song fades out and the rows under it slide up.
- **Every list answers every change at once** (`ItemContainer#addContentListener`, called from `setNewChildren`, i.e. any add or remove in Favorites, a playlist or the list of
  playlists, from a menu, a tab or the Music tab): the Favorites, Playlists and their opened lists re-read at once, not when the 15 s staleness ran out or the menu closed; and a list
  coming back on screen re-reads at once (`onActive` forces it). The Queue card listens to the queue instead (`QueueWidget#watch`, re-resolved on every read: the queue is made the
  first time something is queued, which a card already up never saw before) and to the playing song.

- **The now-playing card's Previous / Next are dimmed and dead on the queue's first / last song** (Repeat off), the Music tab's rule: `MediaWidget#syncState` calls
  `FermataServiceUiBinder.setSkipAvailable` from `MediaSessionCallback#isAtListStart/End`, and `onPrev` / `onNext` return early there. Nothing loaded (right after app start) keeps them working
  (they start the saved queue's neighbour).
- **A queued YouTube song's channel is looked up** (`MusicQueue#lookUpMissingChannels`, from `changed()` and `getPlayOrder()`, at most every 1.5 s and once per video per 5 minutes): a song queued
  from a list or a search was never played, so only `setInfo` while playing gave it a channel, and its row (the Music tab's queue and the Queue card) showed none until it played. The
  background thread asks the YouTube addon's cache first, then YouTube's oEmbed (`YoutubeSearch.lookUpById`) and calls `MusicTrackItem#setInfo`, which saves and tells the queue's listeners, so
  both lists fill in. Until then the Queue card shows "YouTube" like the Music tab.
  A track made from a Favorites / playlist entry takes what that entry already knows when it is queued (`MusicQueue#newTrack`: the item's loaded metadata, else the YouTube addon's stored
  `VideoInfo`, channel and length), and for a YouTube entry whose metadata is not loaded yet it reads it from the item and fills the channel in (`setInfo`), so the oEmbed look-up is only
  the last resort for songs that came from neither.

- **The Playlists card fills the playlists that hold the playing song** (`PlaylistsWidget#fetch`/`holders`: each playlist's children are read in turn, the cached ones at once, and every playlist
  containing the song (`playingIds`, also the last played song right after app start) is a `current` row, the accent fill the playing song's row has; the first one is scrolled into view, and the
  one-time "open the last played song's playlist" now uses it too). `marksPlayingOnTop()` is on, so a song change re-reads the list.
  **The search for the holders does not hold the card back** (`PlaylistsWidget#scanHolders`): the rows are drawn at once from the last known `holding` set, and the scan (one playlist after the
  other, hundreds of reads on a big library) runs behind, redraws only when its answer differs, and is not repeated for the same playing song and the same library change count. The first
  version waited for the scan before showing any row, which made the card slow to appear with 200+ playlists.
- **Long lists appear fast** (`LibraryWidget`): `ItemContainer#changeCount` counts every add/remove of Favorites and playlists; a card coming back on screen re-reads only when the count moved
  (`seenChanges`) or it has no rows, instead of every time. A card sitting in a stack (not active) reads its list 700 ms after it was bound (`prefetch`), so rows and pictures are there when it is
  swiped to; the skeleton placeholder still shows if the read is not done by then.

### Twenty-first round (car keys on widgets, pins, per-screen background, tablet settings)

- **Car keys on a Library card** (`LibraryWidget#takeCarKeys`, option "Control with car keys", on by default): on the car screen a touch on Favorites / Playlists / Queue
  gives the card the Next/Previous keys: its `listView` is marked as a *modal* `CarNav` scope (so Home's "keys stay the user's own" rule yields to it), the first row is outlined
  (`CarNav.selectFirst`), short keys walk the rows, long Next = `performClick` on the row (opens a playlist at the top level, plays inside it / in Queue / Favorites),
  long Previous = `carBack` (up out of an opened list, else `releaseCarKeys` -> `CarNav.release`, the keys return to the user's bindings). Only the row's main view is a stop
  (the play, remove and drag buttons are tagged `CarNav.skip`). After an open/back the outline goes to the first row of the new list (`carReselect`). Released in `onInactive`. Never run on a car.
  When the card plays something and "Show the queue when playing" turns its stack to the Queue (`LibraryWidget#queueOnPlay`), the Queue takes
  the keys with the outline on the playing song (`carToPlaying`). A touch on any other card gives the keys back (`HomeWidgetView#dispatchTouchEvent`,
  `setCarKeysHolder` / `dropCarKeys`).
- **Pinned playlists** (`HomePins`, pref `PINNED_PLAYLISTS`, the row menu's "Pin to top" / "Unpin" for a playlist opened from a Home card): `PlaylistsWidget#pinnedFirst` puts them first,
  newest pin on top; the list refresh (DiffUtil) moves the rows.
- **Hide downloaded icon** option on every Library card (`hideDownloaded`, bit 16 of `rowMode`).
- **The Home background is per screen**: `HomeBgPrefs` picks the phone's or the car screen's prefs (`HOME_BG_*` / `HOME_BG_*_AA`) and `HomeBackground` its picture file (`home_bg.jpg` /
  `home_bg_aa.jpg`). Each screen's arrangements remember their own dim/blur/zoom/quality/source (`HomeModel#rememberBackground`). The settings sit under each screen's Layout in Settings > Home.
- **Settings on a tablet** (window >= 720dp wide, not the car screen): `SettingsFragment` shows two panes. The left `navAdapter` stays on the root set (a tap on a category calls the right
  adapter), the right `adapter` holds the category and its pages; `pageShown` keeps the left highlight (`settings_nav_selected`) in step, Back never goes above a category (`twoPane`).
- **A fresh start is judged by the app's data**: `FermataApplication#attachBaseContext` writes `WELCOME_FRESH` when the preferences are empty (a fresh install, or the data cleared on an older
  install, which `firstInstallTime ~ lastUpdateTime` missed), and the start-up permission dialogs (one reads as a location permission) wait for the wizard (`WelcomeWizard#afterWizard`).
- **Back with the YouTube comments open** is guarded by an overlay-priority `OnBackInvokedCallback` (`YoutubeCommentsView#armBackGuard`): the WebView registers its own fullscreen-exit callback, newer than the
  activity's, so Back used to leave fullscreen (pausing the video) before the comments saw it.

### Twenty-second round (one settings look, the list beside every settings page, live previews, crash on first run)

- **One look for every settings row**: `PreferenceView#setRowStyler` (set to `ui/view/SettingsStyle#apply` in `MainActivityDelegate#init`) is called after each PreferenceSet row is bound
  and gives it the Home settings page's look (rounded tile, bold title, accent icon and tick). The option pages built in code (`ReorderListFragment`) draw the same tiles with the same colours
  (`SettingsStyle.Colors` is the palette they share). A new settings control should use those, not its own colours.
- **The list of categories beside every settings page on a wide window** (>= 720dp, not the car screen): `ui/view/SettingsSplit`, a view added to `BodyLayout` (below the tool bar, over the page
  container, which gets a left margin as wide as it) and shown while the fragment in front says `MainActivityFragment#isSettingsPage()` (Settings, `ReorderListFragment` pages, Captions/Lyrics, All in One,
  the key simulator, the diagnostic log). It stays while the pages change, slides in and out, and a divider on its right edge drags its width (`SETTINGS_NAV_DP`). What it lists is `SettingsNav`: `SettingsFragment`
  publishes the root's categories and the buttons at its root (`publishNav`); a page reached from a button keeps that button selected, a page inside a category its category. Settings itself shows only the
  chosen category on a wide window (`twoPane`: its root is never the page). Nothing is listed until Settings has been built once, so on a fresh start the list is missing from pages opened before it.
  A new settings page only needs `isSettingsPage()`; it must not add a left pane of its own.
- **Home settings previews** (`ui/home/HomeLayoutPreview`): a phone or the car's display drawn live from the prefs (arrangement, columns or rows, gap, greeting, info chips, edit button, the picture with dim, zoom
  and blur, and sample cards packed first-fit the way `HomeGridLayout` does, cut off at the scrolling edge). One big one tops each screen's part; the arrangement picker is four small ones
  (`HomeSettingsFragment#addArrangeCards`). It listens to the prefs itself while attached.
- **First-run crash**: the permission dialogs must come before anything that lists the library; deferring them until the wizard closed (the twenty-first round) left the app starting without storage access and it
  crashed on the first thing that left the wizard, and again at every start. They are asked first again, as ever. `DiagnosticLog#logCrash` also writes `Android/data/<app>/files/last_crash.txt`, which a file manager can reach
  when the app cannot start.
- **The wizard swipes over its picture too**: a touch nothing under it takes makes `PageHost` itself the target, and then the moves never go through `onInterceptTouchEvent`; `PageHost#onTouchEvent` starts the drag.

- **`SettingsSplit` outlives its activity in a static list** (`live`): when the theme changes the activity is recreated and the old body layout is still listed, and asking the destroyed activity's delegate
  (`MainActivityDelegate.get`) throws `ActivityDestroyedException`: the crash on a theme change and on opening Settings that followed. `entriesChanged` skips bodies that are not attached and catches the rest.
  A selected category keeps the tile's own transparency (`ColorUtils.blendARGB`, never `mix()` of two opaque colours: the tile fill is a see-through white or black and went solid) and always has a stroke of the same
  width, so it is not a different size. The list fades in and out and the pages' margin is set at once: animating the margin relaid out a whole page every frame.
- **Between Home and a settings page a plain crossfade** (`HomeFragment#switchingFrom`: no picture of the old page, no delayed fade).
- **`HomeLayoutPreview` moves**: the cards glide to their new places when a setting changes (`computeLayout` sets origin/target, `frame` interpolates), the picture of the arrangement in use scrolls gently along its way
  (`scrolls()`), and Freeflow leaves holes (`FREE_HOLES`) so the page shows empty room around the cards. It only runs frames while visible.

### Phone sizes (a cell is ~90dp there: 2x2 is ~185dp, 4x1 is 380x90dp)

- Size what is *inside* a card from its pixels, not from cell counts or fixed dp: the Data ring's words (`used`/`caption`) and the Power
  gauge's number follow the ring's diameter (a 19sp "12 GB" does not fit a 70dp ring), and what does not fit is left out (Power's
  one-line stats drop temperature, then time left; Data's caption becomes "of 18 GB" under ~105dp; its session line needs a card
  at least 220dp tall; Fuel's refuel chip and date need room, and a one-cell-high Fuel drops its title row, its figures opening the tab).
- A card 2 cells wide gets smaller pictures and play buttons in `LibraryWidget` rows (`widthPx() < 230dp`).
- **Data usage has a Show option** like Power: Automatic (ring, and the legend beside it when wide), Pie chart (ring only) or Breakdown
  (a line per kind with its share as a bar and the total on top; the bars go when the card is under 150dp of room).

### What gives way when a widget is small

- Decided by the room in dp, not by cells: a cell is a different size on each screen. The header's arrow goes under 196dp (`HomeWidgetView`), Ambience's timer
  chip under 230dp, Fuel's strip shows only the trip under 190dp, Data usage's legend loses its names, then its figures. A short wide media card drops shuffle and
  repeat for larger controls. Power usage's dial takes the whole card, with 10dp more kept free when it has a header.

### Adding a widget (the easy path)

1. Write `ui/home/widget/FooWidget extends HomeWidgetView` (constructor `(HomeHost, HomeWidgetType)`). Build views in
   `onCreate(FrameLayout content)`, fill them in `onBind()`, listen to data only between `onActive()` and `onInactive()`,
   adapt to the size in `onResized`/`isCompact()`/`isLarge()`/`getCellsW()`/`getCellsH()` (and the height in
   `onSizeChanged` for "how many rows fit"), list settings in `getOptions()`, run app actions with `host.run(Action)`,
   open tabs with `open(id)`. For a grid of round icons extend `TileWidget` (implement `tabId()` and `fill()`); for a list of
   library rows extend `LibraryWidget` (implement `fetch()`).
2. Register it in `widget/HomeWidgets` (key, name, description, icon, accent, min/default/max size, optional `available`).
3. Add `home_w_<key>` and `home_w_<key>_d` (and any texts) to `values/home.xml`. Nothing else: the add list, options panel,
   look, stacking, resizing, saving and car mode come with the base class. If it needs an addon, show `note(...)` when off.

Never run on a device from the cloud session. The **live video** is *not* drawn inside the media widget: the YouTube WebView
lives in its own tab and moving or resizing it restarts the player, so the large media widget shows the video's poster
picture, a VIDEO badge and a fullscreen chip (or a Watch chip in music mode) that go to the real player.

## Blank screen on a clean install (solved)

Symptom (phone, app data cleared or a fresh install): bars but no content, no welcome wizard. A temporary start log written to
Downloads showed the first-tab callback throwing a `NullPointerException` inside `HomeScreen.<init>`: `NavBarMediator#getLayout`
called `Arrays.asList(null)`, because `NAV_BAR_*` string-array prefs (`Pref.sa(..., null)`) are null until saved, and the Pages
widget (`PagesWidget#fill` -> `NavBarMediator.getTabs`) is in Home's default set. The exception escaped into a future's completion
handler, so nothing was shown and nothing crashed visibly. Fixed by treating a null saved layout as empty; confirmed on the device,
and the start log is gone. The lesson: a string-array pref read can be null; never pass it to `Arrays.asList`. And a failure inside a
future's completion handler is silent: if a start path shows nothing, look for an exception swallowed there first (the temporary
fix for that was a log written to a file a file manager can reach, e.g. via MediaStore Downloads).

## Captions box, preview position, data banner colour

- **Captions background fits the text** (`CAPTION_BOX_FIT`, default on, Settings > Captions > Background): the box is as wide as
  the longest line (`CaptionsOverlayView#textW`) instead of the whole text area (84% of the picture); the text itself stays centred
  where it was (`textLeft`), only the box changes.
- **The preview on Captions / Lyrics settings rises with the tool bar** (`TextStyleFragment#previewSync`): it sits under the tool bar
  while it shows and slides up to just under the status bar by `ScrollBarsController#getToolBarHidden()`; at once when the tool bar is
  gone. The list's own padding still never follows the bars.
- **Data warning / limit banner colour**: `DataUsageAlerts` built the banner inside a `TopPopup.holder` (a swipe layout around the card)
  and tinted the holder, which has no background, so the card stayed white under white text. The tint goes on the holder's child.

## Wizard first, restore keeps Home, restore page in the wizard

- **The wizard comes up at once on a fresh start** (`MainActivityDelegate#onActivityCreate` calls `WelcomeWizard.maybeShow` in the
  permission callback, no 1.2 s wait; `show(a, instant=true)` puts it at full alpha from its first frame; retries are 150 ms apart). Home is
  still built behind it, so nothing about the first tab changes, it just is never seen first.
- **A restore must not be overwritten by Home**: `HomeModel` keeps its own copy of the layout JSON (widgets, sizes, per-widget options, each
  arrangement's background) and `HomeScreen#onDestroyView`/`onHidden` save it, which wrote the old layout back over the restored one while the
  app closed. `SettingsFragment#importStream` calls `HomeModel.freeze(true)` before it writes the backup's prefs (and `false` if that fails), and
  `HomeModel#save` does nothing while frozen. Any other model that caches a pref's value and writes it back on stop needs the same treatment.
- **Restore from the wizard** (`WelcomeWizard#restoreBackup` -> `SettingsFragment.importPrefs(a, onRestored)`): instead of the plain
  "restored, the app closes" message the wizard goes to a page of its own (`restoredPage`, shown alone: `restored` makes `active()` return only
  it) saying the app has to restart; its button calls `Utils.restartApp` (starts the launch intent with NEW_TASK|CLEAR_TASK, then ends the
  process 300 ms later). Not run on a device. Back does nothing there. The file-picker route (no system picker) keeps the old message and exit.

## Home: comments, search, stack manager, timer picks, widget scale

- **YouTube comments widget** (`ui/home/widget/CommentsWidget`): the top (or Newest) comments of the playing video, from `YtComments`.
  `YtComments.firstPage(videoId, newest)` is the one first-page path: the comments card's Newest is the same request (load, then the
  `sortNew` token). The header or a row opens `YoutubeCommentsView.showForCurrent`. Options: "Which comments", "Profile pictures".
- **YouTube search widget** (`ui/home/widget/SearchWidget`): typed text gets `YoutubeSearch.suggest` chips, an empty field gets the past
  searches (`MusicPlayer.youtubeSearchHistory`, which follows "Remember searches"; a long press removes one). Enter, the button or a chip
  calls `MusicPlayer.searchYoutube` -> `YoutubeFragment.searchFor`: the tab fades in, `startSearch(false)` opens the panel the way the search
  button does, and the query runs `YoutubeSearchPanel.SLIDE_MS` later. The layout follows the card's width in dp (`ICON_BELOW_DP`,
  `CHIPS_IN_STRIP_DP`) and height (`chipRoom`): one unit high = input plus one row of chips; two rows fit = wrapped, else one scrolling row.
  On the car screen the field is not focusable; a tap opens the panel. **Keyboard**: the page glides up with it (`HomeHost#followKeyboard`, see
  "Start-up quiet, playback calm, search from Home" and item 3 of the list below).
- **Widget size and space** (per screen, Settings > Home): `HOME_SCALE` (40-150%) and `HOME_PADDING` (-1 = automatic, else dp, both sides, centred).
  `HomeGridLayout#setScale` and `onMeasure`: the card size is `base * scale` and the lanes (columns, or rows sideways) are as many as fit at
  that size (`lanes`, capped by `MAX_LANES`); `colLead` centres the leftover when scrolling down. Freeflow scales its places
  (`placeFree`/`dropFree` store positions at scale 1). `HomeLayoutPreview` mirrors the same rule. `arrange()` clamps spans to `lanes`.
- **Sleep timer picks** (`TimerWidget`): option "Pick the items" (a chip card): the lengths shown, or "Recommended" (`RECOMMENDED`),
  which ranks lengths by how often each was started (`uses`, counted per widget). `minutesToShow` thins the pool to the slots that fit.
- **Stack manager** (`ui/home/HomeStackManager`): card menu > "Manage stack" (below "Take out of the stack"). A `RecyclerView` in a
  `HomeModal`: `ItemTouchHelper` drag by the handle (lifted, rows move; `HomeModel#moveInStack` keeps the top item on top), the minus removes
  one with Undo (`HomeModel#remove`/`restore`), and "Add a widget to this stack" opens `HomePickers.showAdd` (the Home add picker), then the
  window reopens. Each change calls `HomeGridLayout#stackEdited` (sync, changed, save).
- **Library back navigation** (`LibraryWidget#backOut`): the rows and the back chip change only while the list is hidden; the chip collapses
  without an animation (`showBack(on, false)`), so the list does not slide as it fades back in.
- **Diagnostics**: the comments loader no longer logs (the old COMMENTS/YTCOMMENTS lines were removed). The keyboard lift logs `HOME keyboard lift`.
- **Device status**: tested on the tablet and working: the comments widget, the search widget (keyboard lift included), the timer chips,
  widget size and space around widgets. Not run on a device yet: the stack manager and the add picker, the UI style on the car screen.

## Start-up quiet, playback calm, search from Home

- **Home's widgets read the library only after the start** (`HomeHost#isSettled` / `whenSettled`, `HomeScreen#settleAfter`): the
  start counts as over when Home has faded in, 150 ms later and once the main thread is idle (`STATE home settled`); then the waiting
  widgets read one at a time, 70 ms apart. Until then `LibraryWidget#refresh` only shows its skeleton (`awaitingStart`), and the
  Comments and YouTube suggestions widgets hold their network reads. The rows replace the skeleton with a short fade. Process-wide:
  once settled, Home made again later reads at once. A new widget that reads lists or the network at bind should do the same.
  While it waits, `LibraryWidget#prepare` has the list made on a worker already, so the rows are there when the wait is over.
- **Lists are never made on the main thread** (`ItemContainer#listChildren` moves itself to a worker). Making the song items of a playlist reads each one's
  title and length; Home used to do that for *every* playlist, only to find the one holding the playing song, and each title was a search through the whole
  stored list of titles, parsed again each time. With 5,000 known videos the JVM test had one main-thread step of 22 s; now about 0.3 s, which is views being made.
  So: `getChildren()`/`getUnsortedChildren()` may not be done when they return (use `.main().onSuccess`, never `peek()` right after); for a count or "is this
  song in it" ask `Playlist#countItems`/`containsAny`, which read what is stored and make nothing; `YoutubeAddon` keeps titles and infos in maps
  (`titles()`, `videoInfo()`), written only by `cacheVideoTitles`/`cacheVideoInfo`, which skip the write when nothing is new.
- **Opening something in a card is one fade** (`LibraryWidget#drill`, `showRowsAgain`): the list and the back chip are put out of sight and come in together once the
  rows are there; placeholders only after `PLACEHOLDER_WAIT_MS` (350 ms); a picture that arrives while its list is fading in has no fade of its own
  (`HomeImages#fadingIn`). There was an `AutoTransition` for the chip: it runs its steps one after the other, so the chip faded in 300 ms after the rows (two
  fades), and it hid a list that was empty as it began, rows included (the playlist opened at the start was blank). `StartTest#fades` counts them.
- `MetadataRetriever` opens its database on its own queue, `FermataApplication#readAhead` starts reading the preference files the first screen needs.
- **A closed screen must not stay in memory** (a theme change or the car connecting makes a new one). Three things held it: the default crash handler, `ArtAccent`'s
  owner and its two listeners in `MainActivityDelegate`. Anything registered in a static goes out in `onActivityDestroy`.
- `tools/app-tests` `ui/StartTest` starts the app with 20 lists of 250 songs and checks all of this (`START_PROFILE=1` prints where the main thread's time went).
  Its times are a computer's, only good for comparing. From a phone: `STATE home settled` / `home lists asked for` have `sinceStartMs` and `mainLateMax`.
- **`util/PlaybackCalm`** (fed by `MediaSessionCallback#setPlaybackState`): steady = the song has played 3 s without a buffering
  or skipping state. Background work that only makes things nicer waits for it on its own thread (`awaitSteady`, never on the main
  thread): the video-frame capture (`BitmapCache#readOrCaptureFrame`, its thread at background priority), captions (the next song's
  fully, the playing song's at most 2.5 s; `CaptionsHub`'s thread at background priority) and the queue's channel look-ups.
- **Home waits 1.5 s into a song before reacting to it** (`PlaybackCalm#afterStart`, `START_QUIET_MS`; 0 takes it out): the media card's
  cover, the "cover of what plays" background and the lists marking the playing song (Library widgets, Queue). The title and artist change
  at once. That decode/blur/cross-fade burst landed on the song's first moment, the only place the stutter is heard and only on screens that
  react to a new song (never fullscreen video). The current song's captions wait until it is steady too (3.5 s at most). Every song start
  writes `STATE start load: main late max=..ms over50=.. gc=+.. blocking=+.. (..ms)`: how late a 100 ms main-thread tick came at worst
  and the garbage collections in its first 3 s. A stutter with big numbers there is the app's own work; with small ones, the page.
- **A cover missing on Home's card while the Music tab had it** (videos with no maxresdefault.jpg, the 480x270 ones): the session, Home and
  the Music tab downloaded the same picture into the same file at once, and the one that found YouTube's grey placeholder deleted the file
  while another still read it; that one failed with no fallback. `BitmapCache#loadHttpBitmap` now shares a download under way
  (`httpLoads`), and a maxresdefault.jpg that does not decode falls back to hqdefault.jpg. Home logs `ART no cover for Home` if it still gets none.
- **Seeks while a song starts are traced**: the page's `YT media seeking t=` (where it went) and `YT seek while starting` with the two
  callers when the app asks for it; a start that took long is traced for 5 s after its `playing`.
- **The new-song fade-in's evenness is traced** (`YT media start fade: N steps, longest gap ..ms, biggest step ..%`). A switch to start
  songs at full volume was tried and removed: the stutter stayed with it off, and a full-volume start makes the clipped first moment heard.
- **Home's media card asks the player for its position every 3 s**, not every 500 ms tick (for YouTube each ask is a script in the
  playing page); in between it counts on from the last answer, and asks again after a seek or a play/pause change.
- **Its title ends in an ellipsis** unless the card's "Scroll a long title" option (`marquee`) is on: a scrolling title redraws every
  frame at Home's high refresh rate. The eye (hide cover) button takes the same fill as the Watch / Fullscreen chip in `applyLook`.
- **A search from Home never lands in fullscreen** (`YoutubeFragment#searchPendingUntil`, `holdsFullScreen`): a freshly made YouTube tab
  restores the last video, and its playable change put the page in fullscreen over the panel. While the panel is open, or for up to 4 s
  until it opens, `onPlayableChanged` and `enterVideoFullScreen` do not go fullscreen (`YT fullscreen held`); a freshly made tab also
  waits 350 ms more before the panel slides down, so the WebView's set-up and the slide don't stutter together.

### Second round (after the first device test)

- **The keyboard lift works every time**: a field that kept the focus after the keyboard was closed with Back gets no focus change on
  the next tap, so `SearchWidget`'s click calls `followKeyboard` too.
- **Only the first rows fade in over the placeholders** (`LibraryWidget#render`, `fromSkeleton`; never while drilled in or backing out),
  so opening and going back keep their own fades. `util/TouchState` (fed by `MainActivity#dispatchTouchEvent`) says a finger is down (or
  lifted under 350 ms ago): the start's queued reads wait (`HomeScreen#runNextSettled`) and `HomeSkeleton` stops redrawing its shimmer.
- **The media card**: the artist line goes through `MusicTrackItem#cleanArtist` (no " - Topic"); a wide card with under 300dp beside the
  cover (`TIGHT_DP`, the phone's 4x2) starts its words and controls at 30% of the width over the cover's fading side and shows the chip
  as its icon only (`narrowChip`), so the title, the controls (shuffle and repeat beside them) and the seek bar fit.
- **Share zrAuto** is also in the main menu, above About (`NavBarMediator`, `R.id.nav_share_app`; not on the car screen).
- **A song downloaded as sound only can still be watched** (`MusicTrackItem#isAudioOnlyDownload`): the Music tab's Video button, the
  Watch chip and Play as video stream it from YouTube at the usual quality from where it is (`MusicPlayer#switchToVideo` ->
  `YtOffline.forceStream` + `startTrack(.., watch)`); Play as music goes back to the file from the video's position
  (`playCurrentAsMusic`, `YtOffline#isForcedStream`, `clearForcedStream`).

### YouTube start-up (the stutter at a song's start)

A "start gate" script (`youtube_startgate.js`, setting "Wait for a song to buffer before it starts") was tried and **removed**: in every
device log it never held a song (`open at once`, 14 to 28 s already buffered; YouTube starts a queued video inside `loadVideoById`, not
through the element's `play()`), and its two safety nets (undoing a pause YouTube makes in the first 1.5 s, nudging a start that says
`playing` but does not move) never fired. If "Window too small to play video" or a song held at 0:00 after `playing` comes back, those are
the two cases it handled; `YoutubeMediaEngine#paused` still retries a page pause right after a start (`YT page paused right after play`).
The stutter turned out to be the sound output starting up; see open issue 6 (the silent warm-up).
- **Forced streams are respected by the YouTube engine**: `YoutubeMediaEngine#playing` sends a downloaded video to its file only when
  `YtOffline.useLocal` says so (a sound-only download watched streamed changed quality and was sent back to the file, then refused:
  "Not downloaded, and there is no connection"); a stall of a forced stream clears it and plays the file. Watching a sound-only download
  turns music mode off before the page sets the video up, so it gets the usual quality, not 144p.
- The `YT media` trace writes `loadstart`, `emptied`, `play`, `pause`, `seeking` and progress gaps over 400 ms in the first seconds of a song.
- **Music mode reaches the page while a file plays** (`YoutubeHooks#applyQuality(a, eng)`): with a downloaded file as the player,
  the page's engine still gets the new quality policy, so a sound-only download watched streamed gets the preferred quality, not
  music mode's 144p. Back to music from it: the file starts at the video's position first, music mode follows 1 s later
  (switched while the page still played, its quality reload handed the song to the file from 0:00).
- **Captions are not asked for over and over** (`CaptionsHub#failedAt`): a video whose captions could not be had is not asked
  again for 5 minutes (the buttons' `isDimmed` asked on every redraw and a failure was never kept, so the same four requests went
  out every ~1.5 s); an app YouTube asks to sign in is left out for 30 minutes (`YtCaptions#signInUntil`). **The YouTube page is
  asked first** (`YtCaptions#fromPage` -> `MusicPlayer.youtubePageCaptions` -> `YoutubeHooks#pageCaptions`): when the page has that
  video, its player response's caption tracks are read and the json3 fetched inside the page with its cookies
  (`YoutubeWebView#pageCaptionsStartJs` / `pageCaptionsResultJs`, polled 4x/s for up to 6 s). `CAPTIONS PAGE` lines say what it got;
  if they say `empty track`, YouTube wants its proof-of-origin token on the request too (not done).
- **A stale "the app paused it"** (`YoutubeMediaEngine#appRequestedPause`) is cleared when the page pauses while another engine owns
  the session (the pause that silenced it) and when a switch starts: left set, a pause the page made during a song switch after
  coming back to the app counted as the app's, `isSwitchPause` let it through and the session paused (silence until play was pressed).
- **The keyboard lift ends where the animation left the keyboard** (`ImeFollower#onEnd`, `lastIme`), not on the window insets, which can
  still report the keyboard right at the end of a Back-swipe hide (the flicker).

## Rows with buttons, the light on what was tapped, cards found empty

- **`RowArrows`** (`ui/home`) holds a row that scrolls sideways (the covers of `SongsWidget`, the search card's chips) with a small round button
  over each end that has more; a tap glides 80% of the card's width on. Use it for any new sideways row. In a single row of covers it sits at the
  middle of the covers (`setLift`).
- **Stacks**: the two buttons beside the dots are for the phone too now, up with the dots after a touch and `INVISIBLE` once faded there (they
  would take the taps meant for the card). A touch that stopped a turn half way lets it go on (it used to stay between two cards).
- **`TileGlow` on the rows of `LibraryWidget`** (Queue, Playlists, Favorites): the tapped row's cover has the running light until it is heard
  (`pending`, forgotten after 12 s), then the frame. Compared by `idOf`: a queue entry's id is its place, `getSourceId` the song.
- **A card seen empty now and then** (its list has rows, none on screen): not reproduced. What is known to do it: a widget made active in the
  middle of a layout (`onVisibilityAggregated` from a stack's `onSizeChanged`), so views it shows are placed without being measured; it is posted
  then. `HomeWidgetView#checkBlank` looks 700 ms after a card comes on screen or its list changes, lays it out anew, and logs
  `W/HOME card found empty, laid out again` with the sizes: ask for that line if it is ever seen again.
- **The Playlists card empty, and no such line** (found by reading, reproduced in `BackAndCardsTest#aPlaylistOpenedWhileGoingBackShows`): `backOut` sets
  `backing` until its fade ends, and a playlist opened within those 120 ms cancelled the fade, so `backing` stayed on and rows that were read were never
  drawn. It happened by itself: gone back from a playlist, the card opened the one of the playing song again (`openLast`). `drill` ends `backing`
  now, going back stops `openLast` for that card, and `LibraryWidget#fillEmpty` (from `checkBlank`) draws rows that were read and are not on the
  card, with `W/HOME card without its rows, drawn again`.
- **The Pages card empty** (the user's picture, build a6957c8; not reproduced as it happened): `TileWidget` makes its icons again each time it comes on
  screen, and they waited for a layout from above, which is lost when a view on the way has an unanswered request of its own. `TileFlow#placeNow` places
  them at once now. `checkBlank` only looked at lists; `TileWidget#fillEmpty` looks at icons (`card found without its tiles, laid out again`, or
  `card has nothing to show` when there are none to make).

**The now-playing card's cover beside the words** (`MediaWidget`, wide card): it is all but gone (about 10%) where the words start and ends 28dp later
(`COVER_PAST_DP`, `FadeImageView#setFade(side, words)`); it used to run far under them, and a cover with a track list made the name unreadable. The view is
cut to that width, so the middle of the cover shows. `PhonePicturesTest.wordyCoverLight` / `wordyCoverDark` draw it.
