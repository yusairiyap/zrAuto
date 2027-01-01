# UI style (glass), Material 3 Expressive look, All in One, side panels, reorderable settings

Moved verbatim out of CLAUDE.md so it is only read when a task touches this area.

## All in One card and car mode on web pages

- **All in One** (`ui/view/AllInOneMenu`, settings page `ui/fragment/AllInOneFragment`, Settings >
  Interface > All in One, and Interface > Android Auto > All in One for the car screen's own set via
  the `*_AA` twins in `MainActivityPrefs.fabAA`): one card of tiles for any `Action`, opened by the
  `ALL_IN_ONE` action (a key binding or a floating button), hosted on `R.id.main_activity` so it shows
  over tabs and fullscreen video alike. Items are stored by `Action` *name* (`AIO_ITEMS`), not ordinal.
  The Music tab's More is the same class (`showMusic`) with its own four tiles unless `AIO_MUSIC_MORE`
  is on. Its timer page is the only sleep timer UI: the fullscreen control panel's Timer and its
  countdown pill open it too (`showTimer`); there's no Hours/Minutes overlay menu any more. The
  settings page is the card itself, edited in place: a grid of the card's own tiles
  (`AllInOneMenu.tileView`, so the two can't drift apart) on the card's fill (drawn by an item
  decoration), hold to drag, tap to replace, a ✕ badge to remove, and an "Add action" cell last.
  Its drag fixes (auto-scroll only in the outer half of the list's padding and only along the drag,
  `onMoved` correcting for the top padding) are what made dragging work at all; keep them. The
  card has three pages (tiles, sleep timer, Quality); the `QUALITY` action opens it on the Quality
  page (`showQuality`), whose squares come from `MediaEngine#getVideoQualityOptions` (only the
  YouTube engine implements it, via the player API's levels, falling back to the page's own menu). The
  Quality tile and a Quality floating button show the quality in use as their icon (`QualityIcon`,
  text such as "720p" or "Auto", refreshed from the player at most every 2 s), or the plain icon
  while it's unknown.
- **Car mode wrap-around**: `CarNav.wrapAround(root)` makes Next on a scope's last item go to its
  first; only the All in One card uses it.
- **Car mode on web pages** (`CarNav.findWebPage`, `action/WebNav`): on the YouTube or browser tab
  with no panel open and not fullscreen, previous/next move an outline over the page's links and
  buttons (a script in the page, run on every press; on YouTube the first press picks the first
  suggested video), long next clicks, long previous is Back. No double-press actions on purpose:
  drivers press repeatedly to move along. An open YouTube search / Up next panel is a normal CarNav scope
  and is found first, so the page logic never sees those keys.

## Reorderable settings pages, Alternative video picker, menu fade

- **Navigation tabs and Info overlay settings** are pages of draggable rows (`ui/fragment/ReorderListFragment`:
  handle, icon, name + state, switch, "more" menu; subclasses `NavTabsFragment`, `InfoOverlayFragment`), not
  PreferenceSet lists. The base class carries the All in One drag fixes (auto-scroll only along the drag and
  only in the outer half of the list padding; `onMoved` correcting for the top padding): keep them, dragging
  otherwise scrolls the page. The overlay's item order is `INFO_OVERLAY_ORDER` (keys in
  `InfoOverlayView.ITEM_KEYS`, applied by `InfoOverlayView#setOrder`).
- **Search alternative videos** is `ui/view/YoutubeAlternativesPicker`, a modal card like `PlaylistPicker`
  (the old fragment is gone). The current video is always row 0. From an item's menu a tap replaces, the play
  button previews; from the `YOUTUBE_ALTERNATIVES` action (FAB / All in One / key) a tap plays and the check
  button sets. Car mode never replaces (tap = play; long next taps, long previous goes back to now playing).
- **What it searches by**: the song's Spotify title when it has one (`SpotifyOriginals`, see `share-transition-backup.md`), shown on a card
  over the box with length, artists and album and the album's cover fading into it (`FadedArt`), and ordered by `YoutubeSearch#searchTrack`; else the video's own title. The box takes any
  words (`search`): YouTube's predictions are the chips while typing, else "Spotify title" / "Video title", the one in use lit. On the car
  screen the box is `createEditText`'s, so the car's own keyboard comes up. If the original is found late (`findOriginal`), the search is
  only started again when no video is shown yet and nothing was typed: rows never move under a finger that is about to replace a video.
- **Its shape**: one column, or with less than 480dp of height and at least 540dp of width (car, phone on its side) the controls on the left and the
  videos on the right (`wide`). The keyboard doesn't resize the window: `onLayoutChanged` moves the card to the top and shortens it.
  `AlternativesTest` checks each screen size, and draws them with `SHOTS` set.
- **Add to playlist on each row** opens `PlaylistPicker` over the card (added later, same elevation), so Back closes that first; a dialog on top
  (a new playlist's name) goes before both. The video is added without the Spotify original: it is another version. `TopPopup` is above both (36dp).
- **Floating button settings** are `FabSettingsFragment` (rows for FAB2 to FAB6; dragging swaps each slot's
  shown/action prefs; the pill, draggable and size options sit above, via `ReorderListFragment#addSwitchRow` /
  `addSliderRow`). Sliders there use the control panel's own `appSeekBarStyle` (`newSeekBar`); switches built in
  code use `SwitchStyle` (opaque pill + disc, accent when on, dimmed when off), XML ones the `switch_*_tint`
  colors and `AppTheme.MaterialSwitch`.
- **Alternative video, from an item's menu**: a preview (▶, or a tap where nothing can be replaced) morphs the
  card into one line of controls at the top (`morphTo`: previous / next / Use / Search more / close) and plays
  it; Search more morphs back. From the action, a tap plays and closes. Tapping the current video when it is
  downloaded plays it from YouTube (`YtOffline.forceStream`, cleared by a tap in Downloads).
- **Menus and dialogs fade out** because `OverlayMenuView#hide` keeps the content on screen until the fade
  ends (`fadingOut`); it used to remove the content first, which made every close look like a hard cut and
  killed the dialog closing animation in `DialogStyle`.
- **Quality icon for local files**: `QualityIcon#localLabel` (the download's chosen height, else the picture
  size via `labelForSize`) when the engine has no quality options.

## Hide cover, UI style (glass)

- **Hide cover** (`ui/view/CoverHide`, action `COVER_HIDE` at the end of the enum: FAB list, the FAB long-press Screen group,
  All in One, key bindings; pref `COVER_HIDDEN`): covers are shown as their colours only, a 6 px copy box blurred and stretched
  (`CoverHide.veil`, the last one cached; `applyToThumb` for list rows, uncached). The Music tab's cover, its background, the
  swipe peek card and the queue rows follow (`MusicPlayerFragment#applyCoverHide`), with a small eye chip in the cover's top
  right corner (a tap shows the covers again). Home's media card (`MediaWidget#setArt`) and the "cover of what plays"
  background (`HomeNowPlayingBg`, which then ignores the blur setting) follow too.
- **UI style** (`ui/view/Glass`, page `ui/fragment/GlassSettingsFragment`, Settings > Interface > UI style; prefs `GLASS_*`):
  Normal (unchanged), Frosted, Clear, Acrylic; picking one writes its preset into blur / tint / saturation / grain / rim,
  which can then be tuned; "Bars" and "Home cards" say where it goes. Previews are `GlassStylePreview` (a phone drawn in
  code, like `HomeLayoutPreview`; the big one scrolls rows under the bars and uses the real blur).
- **How the real-time blur works (Android 12+ only, no library)**: `BodyLayout#draw` records itself into a RenderNode
  (`GlassLens.recordAndDraw`, the BlurView 3 `BlurTarget` idea: the screen draws that node, so nothing is drawn twice) while
  the bars are glass; each glass surface (`ToolBarPill`'s drawable, `FloatingBarsView#drawPill`) draws it through a
  `GlassLens`: a RenderNode the size of the surface plus a margin, holding the content node moved into place, with a blur
  (+ saturation) `RenderEffect`, clipped to the pill. Only the surface's area is blurred, on the GPU. `BodyLayout#syncGlass`
  (its pre-draw) invalidates the bars each frame that happens anyway, so they follow scrolling without asking for frames.
  Home's Glass cards blur Home's own background layers instead (`HomeBackgroundView#draw` records each, `HomeScreen
  #drawGlassBehind31`; a card can never blur the tab, which contains itself: a RenderNode cycle), redrawn from their own
  pre-draw (`HomeWidgetView#glassSync`). A WebView must not be drawn twice in a frame, so on the YouTube / browser tabs the
  bars get the tint only (`Glass.hasWebView`, checked twice a second). Below Android 12 glass is the tint, grain and rim
  without blur (RenderScript is deprecated and slow). With glass on the bars the bottom fade is off and the top fade only
  covers the status bar. **None of this has run on a device yet**: `BODY glass source on/off` is in the Diagnostic log.

### Second round (redraw only on change, menus, quality, glide)

- **Never invalidate a glass surface before every frame.** An `invalidate()` from a pre-draw listener schedules the
  next frame whenever the traversal didn't relayout, so the first version redrew (and blurred) 60 times a second on an
  idle screen (~400 mA). Surfaces are registered (`Glass.register`, done by `GlassLens.behindBars`) and drawn again only
  from `BodyLayout#onDescendantInvalidated` (something in the tab changed), `BodyLayout#draw`, and `Glass.syncSurfaces`
  (the surface moved). What draws only inside itself is marked with `Glass.drawsInside` (Home's cards, a player's wave and time):
  a change in it only has the surfaces drawn again whose *bar* it is under (`Glass.contentChanged`, by the rects given to
  `Glass.register`). Go by the bar, never by the view that draws it: `FloatingBarsView` is as big as the screen, so an `invalidate()` of
  it draws the whole screen again. The wave on Home's player card did that ten times a second, ~1100 mA on a tablet where the Music
  tab drew ~600 (`HomeDrawsTest`). With the Diagnostic log on, `DrawMeter` writes a `POWER screen drawing` line every 15 s: frames,
  layouts, processor and graphics time per second, and which views asked for them. Home's glass cards: `HomeWidgetView#glassSync` only when the card moved,
  `HomeBackgroundView#setOnRedraw` when the background changed.
- **Quality** (`GLASS_QUALITY`): the lens renders at 1, 1/2 or 1/4 size (`Glass.renderScale`, 1/4 with the power saver)
  as its own compositing layer and is stretched back up.
- **Glide**: `Glass.look()` interpolates from the old look to the new for `ANIM_MS` after any `GLASS_*` change (NORMAL counts
  as tint 95%, no blur), driving `invalidateSurfaces` and `Glass.addAnimListener` listeners each frame.
- **Web tabs**: `BodyLayout#syncGlass` treats the YouTube / browser fragment ids as web at once (and for 600 ms after
  leaving), not after the throttled WebView search: drawing a WebView in a lens even for a few frames flickered.
  Blur over a page or fullscreen video is not possible (functor / SurfaceView / the page's fullscreen top layer is the
  `<video>` element itself, so not even CSS `backdrop-filter` in the page could sit over it); those get `Glass.surface`
  (tint, grain, rim).
- **Menus** (`ui/view/MenuStyle`, `OverlayMenuView.setStyler` hook in `depends/utils`): every menu's card (`MenuStyle.panel`,
  glass with `GLASS_MENUS`), a left-aligned header, roomy rows with a rounded focus/selected outline for car keys. The context
  menu opens at the finger (`recordTouch` from `BodyLayout#dispatchTouchEvent`, within 1.5 s; a submenu keeps the place),
  centred on the car screen and for dialogs. Dialogs (`DialogStyle`) and the cards (playlist picker, All in One, lyrics,
  download, share, alternatives, comments) use `MenuStyle.panel` too.
- Settings rows take `SettingsStyle.Colors#tile` (`Glass.tile`: sheen + hairline rim) while the style is glass; bound rows
  only change when the page is built again.
- **Hide cover button**: `MusicAddon.COVER_CHIP` (Music addon settings) and Home's player card option `eye`; the card lays out
  without its cover while hidden (`MediaWidget#layoutHidden`, `relayout` with an AutoTransition) and re-checks in `onActive`.

### Third round (the native crash, tiles and knobs that glide, Playlists card)

- **A lens must never blur the content that holds it**: the Music tab's More card and the All in One settings preview are
  inside `body_layout`, and drawing the body's RenderNode inside them is a RenderNode cycle that kills the render thread
  natively (no Java exception, nothing in the Diagnostic log: "it crashed, nothing logged"). `GlassLens#inside` refuses that;
  such a surface gets the tint only.
- Settings tiles (`Glass.tile(normalFill, ...)`, a GradientDrawable that re-colours itself by `Glass.amount()`: flat glass fill +
  hairline, no gradient) and seek bar knobs (`Glass.knob(SeekBar)`: disc in Normal, a bead with a rim and the accent core in
  glass) blend while the style glides; `BodyLayout#glide` redraws the whole window each frame of the glide.
- Home cards restyle when the glide ends (`HomeWidgetView#glassAnim`, and a check in `draw`): restyling mid-glide left them
  clear (transparent) after going back to Normal. The top info chips take the glass cards' tint and a rim (`setChipStroke`).
- Menu rows get the focus outline only on the car screen; the eye buttons toggle without a top popup (`CoverHide.toggle(a, false)`).
- **Playlists card**: which playlist is open, and whether the last played song's one was opened, are kept per widget id for the
  life of the app (`PlaylistsWidget#OPEN`, `OPENED_LAST`): a card made again used to show every playlist with no back chip.

### Fourth round onwards (More card, chips, tiles, rim light, seek bars, menus, web pages)

- **Music tab's More card** opens on `R.id.main_activity` (not the tab's root) while glass is on menus (`AllInOneMenu#showMusic`),
  so it can blur the tab; the anchor still places it over the chip; `MusicPlayerFragment#onHiddenChanged` closes it with the tab.
- **Home's info chips** blur the background like the glass cards: `InfoOverlayView#setChipBackdrop` (each chip is a `ChipWrap`
  drawing the backdrop under its fill), redrawn on background change, the row's scroll and the hide-while-scrolling slide.
- **Tiles** (`Glass.tile`): the picked state glides (`Glass.setPicked`, reused per row in `SettingsSplit`). Settings cards keep the
  Normal look unless `GLASS_TILES` (Where > Settings cards) is on (`Tile` blends by `tileAmount()`).
- **Rim light per part**: `GLASS_RIM` is the style's rim, `GLASS_RIM_TOOLBAR/NAV/FAB/MENUS/HOME/VIDEO/TILES` say where it shows
  (Settings > UI style > "Where the rim light shows", an expandable group; settings cards off by default). Draw a surface with
  `look.rimFor(Glass.RIM_*)`; `Glass.rim(part)` glides when a part is switched.
- **Seek bars in glass**: `Glass.knob` gives a see-through bead (no coloured core; later thumb tints are taken, every `StepSeekBar`
  uses it) and wraps the track's progress layer in `RoundFill` (a pill ending round under the bead; the clipped bar in Normal).
- **Context menu rows on the phone** are the settings rows' size (15sp, 22dp icons, `MenuStyle#styleItem`), not scaled by the
  interface's text/icon size; the car screen keeps its own sizing.
- **Web pages (experimental `GLASS_WEB`, "Blur over web pages")**: our surfaces cannot read a WebView. Drawing the tab with a WebView
  in it a second time flickered without end; recording a frame around the page, or around fullscreen YouTube's picture, crashed the
  app natively (nothing logged) or showed nothing; PixelCopy of the window holds the glass itself, and of fullscreen YouTube found no
  video surface (Chrome draws it in its own view). **Do not try those again.** What works: the page blurs itself (`ui/view/PageBlur`):
  a surface reports its window rect, radius, alpha, blur and saturation (`PageBlur.cover`, keyed by its lens slot, from
  `GlassLens#behindBars` when the tab is not recorded), and a script keeps matching boxes in the page (`#__zrauto_glass`, position fixed,
  no touches) with `backdrop-filter: blur() saturate()`. Boxes fade in and out (kept by id, CSS opacity transition) and take the view
  alpha of their surface (sampled every 100 ms while up); sent at most once a frame when changed and every 2 s anyway (page reloads).
  A pill that stops drawing takes its box with it (`Glass.notDrawn(slot)`, where `FloatingBarsView#drawPill`, `FabPillView#onDraw` and
  `ToolBarPill` return early). `cover` returns whether the page supports backdrop-filter.
- **Top popups and Home's own surfaces**: `TopPopup#styleCard` gives the top toast, `TopConfirm` and `ShareReceiveCard` the menu card
  (`MenuStyle.panel`, glass with `GLASS_MENUS`, no shadow then); `HomeModal` (widget settings, Background) uses it too, it is on
  `main_activity`. What is drawn inside Home (the edit button and chip bar, a widget's inline settings panel) cannot blur the tab that holds it,
  so `ui/home/HomeGlassFill` blurs Home's background layers like the glass cards (with `GLASS_HOME`), redrawn when it moves.
- **Now playing card has a Look**: its first choice is "Cover" (`MediaWidget.STYLE_COVER`, returned by `autoStyle()`, so "Same as Home" and
  `setAllStyles` keep the blurred cover as the card, as before); Solid, Glass and Colour make it an ordinary card of that look with the wash
  hidden and the cover dissolving into the fill or the glass (`applyLook`, `scrimFor` only darkens under words that lie over the cover).
- **`ModalProgressPopup`** (the Spotify sync / import progress) is a modal card like the playlist picker: `MenuStyle.panel`, Music palette
  colours, an accent disc with the icon, a close button (cancels while running), pills in the settings tile colours, rising into place.
- **Menus open at the finger anywhere**: `MenuStyle.recordTouch` is fed from `MainActivity#dispatchTouchEvent` (not only the tab), and a menu
  tagged `R.id.menu_at_finger` (the nav bar's, `NavBarMediator#createOverlayMenu`) is placed like the context menu.
- **Fullscreen video is never blurred** (YouTube or local): `BodyLayout` does not record in FRAME mode and `behindBars` returns false in
  video mode, so every surface there (control panel, floating buttons, menus, dialogs, the video buttons via `Glass.surface`) draws the
  **frosted look**: `Glass#paintOver(.., blurred=false)` = at least 45% tint plus grain, so the video reads as behind frosted glass. The
  same look covers web pages without the experimental switch, and everything below Android 12.

## Side panels, caption languages, album-art accent, Home reveal (latest round)

- **Side panels** (`ui/view/SidePanel`, bodies in `ui/view/SidePanels`): the audio effects (`AUDIO_EFFECTS`) and the captions settings (`CAPTIONS_SETTINGS`,
  last in the `Action` enum; FAB list, All in One, key bindings) open as the comments' kind of column over fullscreen video (docked on the car screen and
  landscape tablets with `COMMENTS_SPLIT`, else a centred card), sharing the comments' width and the video's `setSplitShare` transform. One panel at a time; it
  closes the comments and vice versa; Back (overlay-priority callback), leaving fullscreen and PiP close it. Switches: `SIDE_PANEL_EFFECTS`, `SIDE_PANEL_CAPTIONS`
  (off, or not in fullscreen video, opens the old full page). Rows are focusable/clickable and the panel is a `CarNav` modal scope. **Not done:** YouTube search and
  Up next stay in `YoutubeSearchPanel` inside the YouTube fragment's view; docking them needs that panel re-hosted. Never run on a device.
- **Caption/lyrics language.** Lyrics ARE the YouTube captions of the song. Wrong-language bug: `YtCaptions#choose` and the page script
  (`YoutubeWebView#pageCaptionsStartJs`) took *any* manual track (e.g. Arabic) before a generated one in the wanted language; now wanted manual, wanted generated,
  YouTube's translation of a track into the wanted language (`&tlang=`, `CAPTIONS_TRANSLATE_MISSING`), English, any. `ytcaptions/Romanizer` (Hangul by Revised
  Romanization, kana by Hepburn; kanji untouched) adds a Latin line (`CAPTIONS_ROMAJI`), `CAPTIONS_TRANSLATION` adds a translated line (`YtCaptions#withExtras`,
  cues then hold `\n`). `ui/view/CaptionLang` is the on-the-fly menu (language, Latin letters, translation) used by the lyrics page, `LyricsCard`, the lyrics widget
  and the captions panel, and `current()` is the line saying what is shown. Changing any of these calls `CaptionsHub#invalidate`.
- **Follow the album art** (`ui/view/ArtAccent`, `ART_ACCENT`, Settings > Interface > UI style): themes cannot change at runtime, so places that draw a theme colour call
  `ArtAccent.map(color)`, which turns only a blue (hue 185-270) into the cover's dominant hue, keeping lightness/alpha; it glides 900 ms between songs. Hooked so far: `EffectsUi.accent`
  (settings tiles, panels), `ToolBarPill`, `FloatingBarsView` pill, `StepSeekBar`/`ControlPanelSeekView` tints. Not hooked: XML-tinted icons/chips, status/nav bar window colours.
- **Home**: `LibraryWidget` hands its adapter 24 rows and then 24 more every 120 ms while the page is idle (`revealLimit`, `revealStep`); drag/remove/playing-row scrolling reveal what they need first.
  Short (one cell high) Sleep/Timer/Power cards keep a second line and draw a faint `BackdropView` / live graph behind the words.
- Removing a playlist from its menu asks first (`playlist_remove_confirm`); Android Auto menus use the phone's sizes (`MenuStyle`).
- **Album art colour, how it really works** (later rounds): `EffectsUi.accent` returns the theme's *own* blue (never mapped), so every view keeps a blue "original" the colouring can map from.
  `ArtAccent.recolor` (run right after each layout, before the frame is drawn, and every ~40 ms while the colour glides; rows of a `RecyclerView` as they attach) maps text colours, image/compound/progress/switch/check box tints,
  `GradientDrawable`/`ColorDrawable`/state-list fills (foregrounds too), card strokes and bar ripples, each from the original kept in a view tag (`art_orig_*` ids). `amount` glides 0..1 so on/off is smooth.
  Custom paints call `ArtAccent.map` at draw time (`Glass.Tile`, `StagePadView`, the car's `CarNav` ring, welcome art). Never `setColor(EffectsUi.accent(..))` on a one-off drawable expecting it to follow without the walk.
  Listeners that outlive an activity must remove themselves when it throws (a theme change recreates it).
- **In video panel** settings (Video settings): comments, audio effects, captions and YouTube search/Up next beside fullscreen video, each with its own switch and width (down to 8%); all drag by the strip inside the card's left edge.
  `modules/web/.../YoutubePanel` is search + Up next as a `SidePanel.Body` (cards with icon chips; narrow widths show pictures only; car: keyboard on open unless opened by a steering key, then the first chip / queue item is outlined).
  It reuses the addon's search, history, Up next and `playFromList`, and the Favorites/Playlists search (`YT_SEARCH_LIBRARY`); the tab's own `YoutubeSearchPanel` is unchanged and still used outside fullscreen video.

## Material 3 Expressive look (Android Auto rim light, rounded window, lit bars)

- **Switch**: Settings > Layout > Car screen > "Match Android Auto's bars" (called "Material 3 Expressive" until the whole app had that look; `AA_GOOGLE_STYLE`, on by default, car screen only; `AutoLook.on(..)` is false
  on the phone whatever the pref says). `ui/view/AutoLook` holds everything: `sync(delegate)` (from `MainActivityDelegate#init` and the pref
  listener) adds/removes the `Frame` view (the rim light round the window, elevation 20dp, takes no touches) and turns the rounded clip of
  `main_activity` (`CLIP_RADIUS_DP`, an outline provider with `clipToOutline`) on or off.
- **Bars**: `FloatingBarsView#drawPill` (nav bar, control panel) and `ToolBarPill` (tool bar) call `AutoLook.paintPill`: a dark panel with a slight lift at
  the top, a faint bloom and a hairline edge lit diagonally (bright top left and bottom right), no drop shadow. The glass
  UI style wins when it is on the bars, for the paint but not for the shape: `AutoLook#barRadius` gives the corner either way. A side nav bar has fully
  round ends, as Android Auto's own bar has, and so has its selected tab (`FermataNavBarView`); a flat bar stops at `PILL_RADIUS_DP`.
- **The window's corner**: Android Auto rounds our window itself where it meets its bar, about 23dp in a photo of the user's car. The window is opaque
  black behind our own cut, so **our cut must be the smaller one** (`CLIP_RADIUS_DP`, 20): at 26 a thin black line showed round the corner between the
  two. The rim light runs at `WINDOW_RADIUS_DP` (24). The same black is why the window is not inset from the screen's edges (tried, taken back).
- **A shadow, never a line** (the user, after seeing both in the car): Android Auto's bar is about 7% darker than the page and has a soft shadow, no border. `GREY` goes into
  the bars (over glass too: `paintOver`, after `Glass.paintBar`, whose own rim is left out here), and `FloatingBarsView` draws the shadow of all of them, the tool bar's as well,
  which was cut off at the tool bar's bounds. `AutoLook#shadow` clips the bar out and keeps what casts it 1.5px inside: on the clip's soft edge it showed as a thin black line.
  The window's edge has the same shadow falling inwards (`edge`). `CarPicturesTest.side` draws it as in the user's car (light, nav bar on the right).
- **Reaching under Android Auto's floating bar** is not possible for our window (its display ends at the bar, see `media-screen-and-radio.md`).
  `HOST window shape` (`MainCarActivity#logWindowShape`) says what Android Auto really gives us.

### Expressive shapes and controls (second round, over the glass)

- `Expressive`: the play button's shape (round square while playing), springs on press, joined rows (large outer corners, small inner ones). New buttons and
  rows take it from there, not their own numbers. `ExpressiveSlider`: thick track, upright handle, a wave on the played part; every slider uses it.
  `SwitchStyle`: the switch with a tick.
- **The control panel is one line** on a phone (`ControlPanelView`, `LINE_*`): it scales itself to the width, and a row with no room (`isTight`) drops
  rewind, fast forward and the total. `MainActivityPrefs#shortScreen` makes the bars smaller on a low screen (car, phone held sideways);
  `MainActivityDelegate#fitBars` follows a change of height.
- **The panel's size setting** is a factor on the size that fits (`phoneScale`), not a size cut to the line's room: on a phone the line is full at 1x, so every
  larger size used to do nothing. Too large for one line it becomes two; a wide or car screen's row does the same (`ROW_LEAST`).
- **A settings row with a slider or a text box** has it under the icon and the name, the value at the end of the name's line (`SettingsStyle#under`).
  `FitTest#rowsDoNotRunIntoEachOther` opens every page and fails when two parts of a row overlap or a text touches the switch.
- **Long menus** stay a card: at most 68% of a tall screen, scrolled inside, the content fading at the edges (`OverlayMenuView#setFitted`, not for dialogs).
  They keep 12dp off the control panel and a bottom nav bar (`MenuStyle#covered`), and only lie over them on a screen too low for that.
- **A page that wants the whole screen** (the transition screen's editor): `keepsOverlaysAway` + `MainActivityDelegate#setNavBarAway`; the tool bar stays.
- A tab left while it was still coming in stayed visible behind the next pages: `ActivityDelegate#putAwayHidden`.
- An animation that posts itself again must ask `isShown()`, not `getVisibility()`: `HomeLayoutPreview` ran on behind a hidden page.
- **One head for every row built in code**: `SettingsLook#head` (coloured picture, name, (i)); `ReorderListFragment#head` and the pages with rows of their own
  (Captions, Lyrics, Car mode, All in One, Diagnostic log) all call it, on a `Glass.tile` and with `Expressive.join`. Never build a title and subtitle by hand.
  `SHOTS=<dir> [PAGES=captions,lyrics] tools/gw app-tests --tests "*ExpressiveShotsTest.pages"` (or `pagesCar`) draws those pages.
- **What is on, under each settings heading**: `SettingsSummary` (one line per category). A new category needs its line there.
- On a screen under 480dp wide the tool bar's Search is only its icon (`SettingsSearchChip`).
- **Looking at every size**: `SHOTS=<dir> tools/gw app-tests --tests "*ExpressiveShotsTest.<normal|glass|small|tablet|wide|car>"`, one at a time (the start is once
  per process).

## Settings descriptions: one short line

A setting's description (`*_sub`, and the `*_hint` on top of a page) says what it does in one short, plain line, about 70 characters, two sentences at
most. No how-it-works, no exceptions a user would never meet: those belong in these notes. What stays, whatever the length: that data is deleted, what is or
isn't stored or shared, what else has to be on for it to work, and when to turn it off again.

## Item menus: short, the rest in child menus (`MenuGroup`)

- A menu keeps what is used often (play, queue, favorite, download, share, pin); the rest is in child menus: **Playlist** (add, move, remove), **YouTube**
  (channel, alternatives, thumbnail), **Downloads**, **Edit** (rename, thumbnail, remove), **Sync**, **Options** (repeat, bookmark, video, subtitles, playback, engine),
  **N selected** / **All songs** for bulk actions, and **More** in the main menu. The audio control panel's repeat/shuffle/speed/timer are under Playback, as the video one's.
- `MenuGroup.add(b, id, icon, title, handler, g -> ...)` collects the entries first: none, no child menu; one, straight into the menu (so a video with only
  "Download" has no Downloads menu). Add a new entry to a group rather than to the top. Views (`setView`, `inflate`) can't go in a group.
- **A song in the queue** (`QueueWidget#showMenu`, Home's card and the Music tab): favorites, Add to playlist, radio, download, share and the YouTube group as in a
  playlist, beside Play next, Play as video and Remove from queue. What saves the song takes the library's item (`songOf`), never the `MusicTrackItem`, which is gone with the queue.
  No Options group: bookmarks, subtitles and engine are settings of the library's item and mean nothing for a queue entry.
- **Select** is in the menu of a song in a list and of a playlist in the Playlists tab: selecting starts with that one ticked (`PlaylistsFragment#addSelect`); not offered while selecting.
- A child menu's title is a back row (`MenuStyle#styleBack`). A menu's close handler now also runs when it is closed from one of its child menus
  (`OverlayMenuView#hide`): before, the card's outline stayed and a Home list was not drawn again.
- Shorter labels were changed in `values/strings.xml` only; the ids and the translations are as they were. `playback_settings` keeps its long title: Settings finds
  its pages by title, and "Playback" is a category there.

## Dragging in the library lists (Playlists, Favorites, Folders)

- `MovableRecyclerViewAdapter#getItemTouchCallback` has the drag fixes of the All in One and settings pages too (auto-scroll, `onMoved`), and swaps two items as soon as the
  middle of the dragged one is over the other (the default wants it past the far edge, for which a grid has no room).
  Never compare card sizes exactly: the columns of a grid differ by a pixel when the width does not divide evenly (it did on the test phone, not on a real one). Each drag
  is logged (`UI list drag ended`: from, to, moves, refused, sizes, layoutPending).
- **An item that follows the finger and always goes back, with `moves=0 refused=0`: a layout is always pending.** `ItemTouchHelper` skips every swap while the list's
  `isLayoutRequested()`. Something asks for a layout after each layout: it was `ArtAccent` (the album art colour) giving the check boxes of Select a new tint list every
  time, for which `MaterialCheckBox` makes its button anew. Anything run from a global layout listener must change a view only when the value really changes; the loop
  also draws every frame for nothing. Tests with the default settings never saw it: turn the options on that the user has on.
- `ItemTouchHelper` hears a long press **before** the item's own `onLongClick`, so `startDrag()` there is a no-op: `startDragOnLongPress` asks `dragged`, else the menu opens over the drag.
- Pinned playlists stay on top; moving one among them rewrites the order of the pins (`HomePins#reorder`), and a move over the line is refused with a popup.
- `tools/app-tests` has `ui/PlaylistDragTest` (a finger on the real screen, list and grid), `ui/PlaylistOrderTest` and `ui/MenusTest` (prints every menu); `ScreenTest` opens the real main screen on the JVM.

## The app's icon

One mark for all of it: "zr" over a play sign of frosted glass, blue to teal (#0A5BF0, #0A9BE0, #05CDC4). `tools/pictures/icon.py` holds the
shape and writes `launcher_fg` and `launcher_bg` (adaptive icon, also Android Auto's `media_service`), `launcher_mono` (themed icons), `zr_mark` (status bar, one
colour), `fermata_bg` (the gradient elsewhere) and `docs/logo.svg`; `tools/pictures/banner.sh banner` then draws the README's banner and Android TV's
(`drawable-nodpi/banner.png`) from the logo. Change the script, not the files.

## Solid bars over web pages, the back gesture

- **With "Blur over web pages" off, bars, menus and cards are solid over the YouTube tab and the browser** (they were see-through with the page sharp
  behind them): `Glass.setOverWebPage`, told before each frame by `BodyLayout#syncGlass`, glides `solid()`; draw what is over the tab with
  `Glass.paintBar` (not `paintOver`), a plain fill through `Glass.solidAlpha`. Fullscreen video keeps the frosted look.
- With it on, the blur boxes were drawn above their bars when the page was scrolled inside its window: they follow `visualViewport.offsetTop` now.
- **`PredictiveBack`**: the card, menu or page that Back would close follows the finger (Android 14+), through the activity's `OnBackPressedCallback`.
  Cards are found by what they all are: a clickable, full size `FrameLayout` without an id on `main_activity`. Not for tabs, web pages, video or the
  welcome pages. It moves scale and translation only, with its own animator: the pages' fades use the view's `animate()`, and one would cancel the other.

## Mouse, keyboard and floating windows

- **Coordinates**: `MainActivity#dispatchTouchEvent` compares a touch with `getGlobalVisibleRect`, which is in the *window's* coordinates: use `getX()/getY()` there, never the raw ones
  (the screen's). In a floating window (freeform, DeX) the two differ by where the window is: a tap on a menu counted as one beside it, closed it, and nothing was clicked. Raw positions are
  fine against `getLocationOnScreen` and for distances.
- **A mouse's button comes twice**: as a touch, and as `ACTION_BUTTON_PRESS/RELEASE` through `dispatchGenericMotionEvent`, which is what a web view clicks by and which falls through a menu, a card or
  a button nobody handles it in. `MainActivity` lets it pass only when the touch went down on the page itself (`RightClick.isPage`).
- **Right click** (`ui/view/RightClick`, also a pen's button): found from the window down in that same place, the innermost view first, and it runs the view's long click at once, so a list, a widget
  or a button needs nothing of its own. The gesture (and the `ACTION_BUTTON_PRESS` that a web page listens to) goes no further. What holds a press by itself is a `RightClick.Target`:
  `HomeCellView` (arranging Home, then the widget's options), `VideoView` (the player's menu), `YoutubeWebView` (a finger held on the page for the long press time, so a thumbnail's menu comes the
  way it always has). Other web pages and text fields get the click itself. A right click beside an open menu closes it and opens the next one.
- **Keyboard** (`action/Shortcuts`, listed by `ShortcutsCard`: F1, or Settings > Key bindings > Keyboard and mouse): looked at in `MainActivity#dispatchKeyEvent`, before the view with the focus,
  since a web page keeps every key. Single letters do nothing while typing (`onCheckIsTextEditor`, which a web view answers too) or on a page of the Browser tab. Keys with a binding (`Key`) are not
  touched, but for the menu key of a real keyboard with something selected. A new shortcut also goes in the card.
- **Focus** (`ui/view/FocusRing`): an accent outline over everything around what Tab and the arrows are on, until the next touch or click; not in the car, which has its own.
- **Mouse over fullscreen video**: moving it (`ControlPanelView#onMouseMove`, more than 3 dp, since a still mouse is reported too) brings up what a tap does and keeps it up. `VideoView` always answers
  with the arrow: YouTube's page sets an empty pointer for its player in fullscreen, and the innermost view's pointer wins otherwise.
- **Wheel**: the volume only over a video and on the Music tab.
- Tests: `DesktopTest` (`tools/app-tests`), with a window moved off the screen's corner. **Not seen on a device, nor with a real mouse or DeX.**
