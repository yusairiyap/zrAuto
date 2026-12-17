# Ambience, Sleep and Power usage addons, lyrics page

Moved verbatim out of CLAUDE.md so it is only read when a task touches this area.

## Lyrics page, Power usage and power saver, welcome wizard

- **Lyrics page** (Music tab): a tap on the lyrics over the cover (or the Lyrics chip held) opens `lyricsPage` in
  `MusicPlayerFragment`, an interactive `LyricsView` on a glass panel that fills `music_art_holder` (`setLyricsExpanded`).
  It is a view of the tab, not a card over the app: Back (`onBackPressed`), its close button, the chip turning lyrics off
  or a track without lyrics close it. While it is open the cover's own lyrics step aside (`updateLyrics` hides the
  overlay), so only one `LyricsView` follows the video. `LyricsCard` is now only for the other tabs. Never run on a device.
- **Power usage addon** (`addon/power/`, tab `ui/fragment/PowerUsageFragment`, built into `fermata` like Data usage):
  `PowerUsageTracker` reads `BATTERY_PROPERTY_CURRENT_NOW` (the *whole phone's* current; Android gives an app no per-app
  figure, so categories are "what the app was doing": video / music / idle, and Android Auto vs phone alone). Unit (µA or
  mA) and sign (charging positive or negative) are learned from the first readings, with Settings overrides
  (`UNITS`, `SIGN`); look for `POWER` lines in the Diagnostic log. It reads once a second only while a tab/overlay listens
  (`addListener`), else every 15-60 s and only while the app is open, playing or in a car; a handler message never wakes a
  sleeping phone. `PowerUsageStore` keeps µAh and ms per hour (2 months) and day (3 years). The Info Overlay item is the
  key `power` (`INFO_OVERLAY_SHOW_POWER`, with a car twin); the actions are `POWER_USAGE` and `POWER_SAVER` (end of the enum).
  `DataUsageChartView` takes a value formatter (`setValueFormatter`) so the Power tab reuses it for mAh.
- **Time left / to full** (`PowerUsageTracker#getEstimateMs`): from time-weighted averages, not the live reading: draining over
  ~10 min (`drawEma`), charging over ~1 min (`chargeEma`: a charger ramps up and tapers, a long average lagged far behind what
  the tablet was really doing); each starts afresh when the current's sign flips (|current| >= 30 mA, so noise near zero doesn't).
  The battery size is `POWER_CAPACITY` (Power settings > Power usage > Battery size, typed in; 0 = learned from
  `CHARGE_COUNTER`/level, which can be well off, e.g. 10061 for an 8400 mAh tablet); when set it drives both the estimate (by
  level) and the light/moderate/heavy load.
- The wizard's swipe fades the leaving page out within the first 60% of the drag and the arriving one in from 25%
  (`WelcomeWizard#morph`), so no ghost of the old page shows over the new one. Turning power saver on/off on the Power tab
  animates (`PowerUsageFragment#refreshSaver`: a delayed Fade+ChangeBounds transition on the fragment root, chips popping in).
- **Power saver** (`PowerSaver`): on by hand, below a battery level while unplugged, with Android Auto, or with Android's
  Battery Saver. It caps the phone window's brightness (and takes it to the minimum while a car is connected), holds
  60 Hz (`preferredRefreshRate`, which `MusicPlayerFragment#setLowRefreshRate` also respects) and pauses downloads it then
  resumes; turning it off while an automatic reason holds keeps it off until the reason passes (`suppressed`).
- **Welcome and setup wizard** (`ui/welcome/WelcomeWizard`, art in `WelcomeArtView`, drawn in code): an overlay on
  `R.id.main_activity` (elevation 24dp: above bars and menus, below the 26dp top cards so toasts show). Shown once on a
  fresh install (`firstInstallTime` ~ `lastUpdateTime`; an update only marks `WELCOME_DONE`), from
  `MainActivityDelegate#onActivityCreate`, and from Settings > Other. Phone screen only. Its key page uses the existing
  `KeyTester` hook; Back is routed through `WelcomeWizard.onBack()` in `MainActivityDelegate#onBackPressed`.
  Restore uses `SettingsFragment.importPrefs` (public static now) and marks the wizard done first, since a restored
  backup brings its own prefs back and the app restarts.

## Ambience addon (tab, sounds, Music tab weather)

- **Addon** `addon/ambience/AmbienceAddon` (built into `fermata`, order 9, `hasSettings`), tab `ui/fragment/AmbienceFragment`,
  all of it built in code in the Music palette (no XML layout). Actions `AMBIENCE` (open the tab) and `AMBIENCE_TOGGLE`
  (the last mix on/off, the rain when none; `AmbienceEngine#toggleAll`) are in the FAB list, the All in One card, key bindings
  and the FAB long-press Tools group; both toast `ambience_addon_off` when the addon is off.
- **Sounds are synthesized, not shipped** (`AmbienceSynth`: rain, thunder, fireplace, wind, ocean, stream, night crickets,
  forest birds, droplets; one `Voice` per `AmbienceEffect`), so there is nothing to download and a loop never repeats. `AmbienceEngine`
  mixes the switched-on voices on one thread into a streaming `AudioTrack` (44.1 kHz stereo, `USAGE_MEDIA`, **no audio
  focus**, so it simply mixes under local files, the Music tab and the YouTube page). The thread only lives while some
  fade is audible. Each effect's gain moves a block at a time towards 1 or 0 over `AMBIENCE_FADE_SEC` (smoothstep), the
  intensity (`AmbienceEffect#intensity`, 5 to 100) and master volume are smoothed too, and the mix is soft-clipped, so
  nothing starts or stops abruptly. Which effects are on is deliberately **not saved across app starts**; intensity, volume,
  length and the last mix are. The synth gains were tuned by rendering each voice offline (rms ~0.1 to 0.2 at full
  intensity, no NaNs); retune them the same way if a voice is changed.
- **Length** (`AMBIENCE_LENGTH_MIN`, 0 = no limit) is a timer from the moment the first effect goes on; at the end everything
  fades out. "Pause with playback" (`AMBIENCE_FOLLOW`, off by default) holds the ambience while the media session is
  paused/stopped (`setHeld`); switching a sound on clears the hold. Headphones unplugged (`ACTION_AUDIO_BECOMING_NOISY`)
  fades it out too (`AMBIENCE_NOISY`).
- **Weather** is `ui/view/AmbienceScene` (rain streaks, lightning with a bolt, clouds, embers and flames, gusts, waves,
  ripples, stars with fireflies and a moon, birds), driven by `AmbienceEngine#getVisual` so it fades with the sound; thunder
  calls `flash` on the scene when the strike happens (the rumble follows 0.1 to 2.4 s later, like real thunder). It is shown by
  `AmbienceBackdropView` (inserted under `music_content` by `MusicPlayerFragment#onViewCreated`), `AmbienceHeroView` and
  every `AmbienceCardView`. `AmbienceScene.Clock` runs it at 30 fps and stops by itself when nothing is audible; views also
  stop when not visible (`onVisibilityAggregated`), when the power saver is on, and per surface when "Animate the Music tab"
  (`AMBIENCE_ANIM_MUSIC`) / "Animate this tab" (`AMBIENCE_ANIM_TAB`) is off. Nothing is allocated while drawing, except the
  hero's sky gradient.
- **Foreground service** `AmbienceService` (media playback, notification with names and Stop all) is started by
  `AmbienceEngine#kick` and stopped when the audio thread ends, so the sound survives the screen off. Starting it from the
  background can be refused on Android 12+; that is only logged, the sound carries on while the process lives.
- **Held = silent and the timer waits too** (`pausedLeft`): with "Pause with playback" the timer is frozen while the playback
  is paused, not run out in silence. The switch is in the tab (under the length chips) and in the addon settings.
- **Frame loops must run while a sound is on, not only while it is audible**: the audio thread takes a moment to start, and
  a loop that saw nothing audible stopped itself and only woke when another sound changed (`isPlaying`/`isAnyPlaying`). The
  picture also leads the sound (`visualCurve`, full at half the fade). The settings chip is `ToolBarChip` like Data usage's.
- **Twelve sounds** (a full row of four on the tablet grid): rain, rainy window (`Window`: indoor hush and drops ringing the
  pane), thunder, fireplace, wind, ocean, stream, leaf droplets (`Drips`: drops from wet leaves, each landing on a leaf (soft pat, a mid band of
  noise + a short "tok") or in a puddle (a plip, a sine gliding up), mixed by the Landing slider, with showers when a gust shakes
  the canopy, a faint hush and a small `Reverb`, a Freeverb-style 4 combs + 2 allpasses), underwater (`Bubbles`: low gliding bubbles, rushes,
  a swirling hum, muffled, small room), night, birds, and cozy café (`Cafe`, **no voices on purpose**: synthesized murmur never
  sounded human; it is room hum, china clinks, a spoon, dishes, a cup put down, the espresso machine and the shop bell in a small
  reverb). A new sound needs an `AmbienceEffect` (with its option strings), a `Voice` in `AmbienceSynth#create`, a scene branch
  in `AmbienceScene` and strings/icon. Voices that are meant to sound like a real thing are the weak spot of synthesis (droplets,
  underwater, café): check pitch (spectral centroid) and tail length in the offline render, not just level.
- **Per-sound character slider** (`AmbienceEffect#option`, pref `AMBIENCE_OPT_<KEY>`, 0 to 100, 50 = as designed, passed to
  `Voice#render` as `opt` and smoothed like the intensity): rain surface, thunder distance, fire crackle, wind tone, wave pace,
  stream flow, echo, depth, cricket pitch, bird chorus, café activity, window drizzle/downpour. It lives on the card's second page
  (`AmbienceCardView`: the tune button flips front/tune with a scale+fade, so the grid never reflows; Reset =
  `AmbienceEngine#resetEffect`). Keep every voice at its old sound when `opt` = 0.5, and re-run the offline render
  (rms, peaks, NaNs at opt 0, 0.5 and 1) after touching one.
- **Recorded loops (bundled)**: some sounds (so far leaf droplets = `drops`, and underwater = `bubbles`) can be played from real
  CC0 recordings instead of the synthesized voice. They ship in `fermata/src/main/assets/ambience/` (`<key>.ogg` = Opus in Ogg,
  ~340 KB for a 60 s stereo loop, plus `manifest.json` with the credits), so there is no download, hosting or network; the
  `.ogg` name keeps them stored uncompressed. The files are made by hand: download the CC0 sounds listed in
  `tools/ambience/sounds.json` from Freesound (the download needs a login; check CC0 on each page), put them in a folder and run
  `python3 tools/ambience/build_sounds.py DOWNLOAD_DIR fermata/src/main/assets/ambience` (needs ffmpeg with libopus, numpy): it
  finds each by its Freesound id, bakes a seamless loop (equal-power crossfade of the tail into the head; a short source loops on
  itself first), matches the loudness to the synth voices, layers several sources and writes the manifest. Sources that are not
  downloaded yet are skipped. In the app `AmbienceSamples` reads the manifest, and decodes a recording with MediaCodec into PCM in
  memory (~11 MB a minute of stereo) when it is first wanted, handing it to `AmbienceSample` (a `Voice`: looped playback with
  interpolation, random start, a warm/bright tilt as its slider). The card's tune page shows Synth / Recorded for sounds the
  manifest lists (`AMBIENCE_SRC_<KEY>`, default Synth); the engine plays the synth until the recording is loaded and then
  crossfades (`Layer#mix`); the decoded PCM is released again 5 s + the fade time after the sound is switched off
  (`scheduleSampleRelease`), so only sounds that are on hold memory. A loop is as long as its longest source allows (up to
  60 s: a 10 s brook is a 10 s loop), loudness is matched with a soft limiter (`tanh`) that squashes only the peaks. The recording has its own slider pref (`AMBIENCE_TONE_<KEY>`), so Echo/Landing/Depth never change
  meaning. (An earlier design downloaded them from a release, built by a workflow with a Freesound API key; dropped as too
  much machinery for ~1 MB.)
- **Real, not Recorded** (UI word). Settings: the tab's controls card has a Synth / Real row for every sound at once
  (`AmbienceEngine#setAllRecorded`, mixed shows as "Mixed"); each card's tune page can still differ. The synth <-> real
  crossfade is slow (`SOURCE_FADE_SEC` 3 s, equal-power). Loops are encoded as the loop repeated plus 0.25 s each side
  and the manifest holds `frames`/`margin`; `AmbienceSamples#loopWindow` plays only that middle window, so Opus
  pre-skip/padding (which Android does not trim) can no longer make a tick at the loop point. A source marked
  `"seamless": true` in `sounds.json` (already a loop, e.g. the stream, waterfall) is not crossfaded again.
- **Real-only sounds** (`AmbienceEffect#realOnly`: umbrella rain, rainy street with passing cars, waterfall, train ride)
  have no synth voice (`AmbienceSynth.Silent`) and are hidden (`AmbienceEngine#isAvailable`) until their `.ogg` is in
  assets. `sounds.json` lists `alternatives` per sound; `build_sounds.py` falls back to the first one downloaded.
  Timer lengths now start 5, 10, 15 min.
- **None of this has run on a device yet** (no emulator in the cloud session). If sound is silent, choppy or the weather
  looks wrong, look for `AMBIENCE` lines in the Diagnostic log first.

## Sleep addon (tab, recording, score, settings)

Built into `fermata` like Ambience (order 10, `hasSettings`), package `addon/sleep`; the plan and the reasons are in `docs/SLEEP_ADDON_PLAN.md`.
**Never run on a device or compiled in the cloud session; read the `SLEEP` lines of the Diagnostic log first.**

- **Recording** (`SleepTracker`, foreground `SleepService`, partial wake lock): "Start sleep" on the tab, the `SLEEP_TOGGLE` action or a floating button
  begins a session. The accelerometer is summed per 30 s epoch (`SleepNight.EPOCH_SEC`; differences under a dead zone are ignored; 0..255), and with the
  microphone allowed (Settings > Sleep > Move + sound) one half second a epoch is measured for loudness only: **no audio is ever stored**.
  The night is saved to `sleep_nights.txt` (`SleepStore`, JSON lines, 3 years) and a draft every 5 minutes; a night whose app was killed is finished at the
  next start (`recoverDraft`). Under 20 minutes is not a night. Settings are `SleepPrefs` (the same preference store as the Power settings). The movement scale
  and thresholds (`MOVE_SCALE`, `THRESHOLD` in `SleepAnalyzer`) are first guesses that need real nights to tune.
- **Battery cost of a night**: every epoch the session reads the battery current (`PowerUsageTracker#readNowMa`, with the unit and sign the Power tab learned) and the level;
  a night keeps the average draw while not charging, the level at start and end and how many readings were taken while charging (`SleepNight#percentPerHour` is -1 when it
  was mostly on a charger). The night card shows it, the insights average it over nights, and a tip suggests a charger or a lighter mode above 1.5 %/h. The Power tab's own
  history does not count the night: it only samples while the app is open, playing or in a car.
- **A tablet on a stand** (`MODE_STAND`, Settings > Sleep > Recording > On a stand): nothing moves with the sleeper, so the accelerometer is not used; the room's sound per epoch
  stands in for movement (`SleepTracker#standActivity`: how far it is above the median of the last ten epochs, times 3, stored as the movement; so a steady loud sound such as the ambience or music reads as nothing, and a change the app itself makes to the ambience mix is held back for four epochs), and the night is marked `stand`. It is rougher than a phone on the bed and
  needs the microphone allowed (without it the night is times only plus the screen). **The screen being on counts as awake** in every mode (`SCREEN_AWAKE`, default on): an `ACTION_SCREEN_ON`
  receiver and `isInteractive()` set the epoch's awake flag, which the analysis honours even with no sensor data. First guesses, not tuned on a device.
- **Analysis** (`SleepAnalyzer`, pure): sleep/wake from smoothed movement (or from "I'm awake" taps), onset = first 5 minutes asleep, awakenings = 1.5 minutes awake,
  stages **estimated** from a 90 minute cycle shaped by stillness (always labelled so; leave it replaceable for imported data later). Score 0..100 =
  duration, regular times, time to fall asleep and interruptions, weighted by the settings. The stored night has only raw epochs, so a better analysis
  re-scores old nights.
- **Tab** (`ui/fragment/SleepFragment`, built in code, Music palette): session card, night card (`SleepScoreView`: ring + four bars, prev/next night),
  stages (`SleepHypnogramView`, drag to read), last 7/30 nights as bars (`SleepBarsView`: how long, or when), insights (`SleepInsights`). Charts draw in
  when `SLEEP_ANIMATE` is on. **Ambience link**: the session can start the last mix with a length (`AmbienceEngine#resumeLast/setLengthMinutes`), notes which
  sounds played (`SleepNight#mix`), and the insights compare nights with and without sounds (only with 7+ nights and 3+ of each) and name the sound that
  goes with the best ones.
- **Settings** (`SleepSettingsFragment`, a `ReorderListFragment` with no rows like Power settings): a live `SleepScoreView` of a made-up night
  (`SleepAnalyzer#sample`) that moves as the goal and the weights change.
- **Home widget** (`ui/home/widget/SleepWidget`, key `sleep`, only with the addon on): last night's score and length, the last week as little bars (from 3 cells
  wide), a bar against the goal while a session runs, and a Start / Stop button (`Action.SLEEP_TOGGLE`); the header opens the tab.
- **Bedtime reminder** (`SleepReminder`, `SleepReminderReceiver`, Settings > Sleep > Reminder, off by default): one inexact `RTC_WAKEUP` alarm for the usual bedtime less the
  lead, set again from each run, at boot and whenever the bedtime or the reminder settings change; it posts a notification with a Start sleep button (nothing while a session
  runs). Needs notifications allowed; the alarm is only set while the addon is on.
- **Recording by itself** (`SleepPrefs.AUTO`, on by default; `SleepReminder#scheduleAuto/auto`): an inexact alarm at the usual bedtime, then every 10 minutes for 2 hours until the screen is
  off, starts a session (`SleepTracker#startAuto`); one session per bedtime (`LAST_AUTO`, also set by a manual start). A session the app started ends by itself when the screen is switched
  on in the morning (after 3 h, between wake time less 90 min and 5 h after it). A foreground notification always says so.
- **Guide and help**: `ui/view/SleepGuide` is a five page card over the app (its pictures are drawn in `Art`, looping) shown on the first visit (`GUIDE_DONE`) and from the "?" in the session
  card and Settings > Sleep > Help; Back closes it (`MainActivityDelegate#onBackPressed`). **Presets**: Settings > Sleep > The score picks the weights (Balanced 40/25/15/20, Long sleep,
  Routine, Unbroken); the four sliders are under "Set the four parts yourself". `ReorderListFragment#createStickyTop` floats a card over the page (the Sleep settings' live preview).
- **The tab is split** like Power and Data usage (`SleepFragment#updateSplit`: session, Ambience card and night on the left, charts and tips on the right, from 720dp or landscape); the settings
  chip is the title bar's when wide and the tab's own when narrow (`ToolBarChip.update`), never both.
- **Actions** `SLEEP` and `SLEEP_TOGGLE` are at the end of the enum (FAB list and Tools group, All in One, key bindings). Not done: Health Connect import.

## Sleep and Diagnostic log: second round

- **One night, however many sessions** (`SleepNight#sameNight/merge`, `SleepStore#mergeNeighbours`): a session that starts less than 2 h
  (`MERGE_GAP_MS`) after the previous one ended is joined to it, on save and on load (so already stored pairs are joined at the next start);
  the gap counts as awake (`FLAG_AWAKE` epochs), battery figures are weighted, mixes united. A short session (under 20 min) that
  joins the last night is NOT kept (a 2 s misclick joined to the night made a long "awake" tail; `SleepNight#trimTrailingAwake` now also cuts such a tail, awake epochs past 5 min at the end, when nights load). Log: `SLEEP sessions joined into one night`.
- **Hypnogram tooltip** is the accent with its own contrasting text (`SettingsStyle.Colors#onAccent`); the tile fill is see-through
  and was forced opaque, which made bubble and text near-equal in some themes. Custom views must not use `tileFill | 0xFF000000`.
- **Battery per epoch** (`SleepNight#power`: 0 unknown, 1..250 = current drawn in 10 mA steps, 255 charging; flags `FLAG_SCREEN`,
  `FLAG_AMBIENCE` beside `FLAG_AWAKE`, always test bits) is kept per night, but there is no chart for it on the Sleep tab: the night's cost is the
  Power usage tab's "Where it went" row **Recording a night** (`PowerUsageStore.CAT_SLEEP`, `CATS` is 4; files written with 3 are read and remapped in
  `load`). `SleepTracker#bookPower` books every epoch into that store (also with the screen off, when the Power tab's own sampling is asleep), and
  `PowerUsageTracker` books nothing while a session runs, so nothing is counted twice.
- **Ambience card holds the length and the timer switch**: "Fade the sounds out after" as a - 30 min + stepper in five minute steps (`AMBIENCE_MIN`, same pref as before, 0 = until stopped) and "Stop what plays too"
  (`STOP_PLAYBACK`), no longer in Settings; there is no Wind down chip. Starting a session sets the app's sleep timer to that length (`SleepPrefs.STOP_PLAYBACK`, on by default) and a session's
  Stop takes back a timer it set. Needs the UI delegate (`MainActivityDelegate.getUiDelegate()`); with none the timer is skipped and logged.
- **The guide's pages follow the finger** (`SleepGuide#swipe/follow/finish`): words and picture slide and fade with the drag, a quarter of the width or a fling turns the page; no wording about charging anywhere (not recommended).
- **Ready card** says when recording starts by itself (`SleepReminder#nextAutoStart`).
- **Diagnostic log filters live in the floating panel** (`DiagnosticLogFragment#buildFilters`): a quick row with one toggle per group
  (Levels, Time, Categories, View). `fitQuick` (post-layout, only when the width changes, never inside a layout callback) lets the groups show
  their full form in priority order while the width holds: levels as inline chips, then a name beside each icon; the rest stay icons whose tap opens a row
  under the quick row (`animateRow`: height + alpha 220 ms, the list's spacer follows once at the end). Chip rows scroll sideways inside
  `HomeFadeLayout` (edge fade, no built-in fading edge). The Time group (not on the car screen: it uses real dialogs) is presets plus From / To
  pickers (`fromMs/toMs`, statics like the other filters); lines without a date are dropped while a time limit is on. A toggle is filled when its filter changes the lines.
- **The screen remembers its view** (`DiagnosticLogFragment#loadView/saveView`, shared prefs `diagnostic_log_view`, saved in `onPause`): level, hidden categories, Newest first, Live and Classic survive an app restart; the search text and the time range do not. On a window under 600dp wide the four action buttons are icons in one line (`addIconButton`).
- **Content padding under the tool bar after Home** (`MainActivityDelegate#computeContentInsets`): the bar's room is its resting place, so the whole `translationY` of the bar is taken off (not only the scroll slide), and `HomeFragment#switchingTo` asks `refreshContentInsets` again 120/400/900 ms later; Sleep, Power usage and Data usage sometimes stayed flush under the bar when entered from Home otherwise.
- **Classic view keeps its selection**: a live refresh does not redraw the block while something is selected or a finger is down (`classicText`, `TouchState.isBusy`), and the same text is not set again. Live is now remembered across starts, which made the selection vanish every second.
- **A new category on `PowerUsageStore` must be added to every per-category array**: `PowerWidget#CAT_NAMES/CAT_COLORS` still had three entries when `CATS` became 4, which crashed Home (the start page) at launch, so the app would not start.
- **Log retention**: 1000 entries in memory (`MAX_ENTRIES`); `zrauto-diagnostics.log` mirrors them and is rewritten to the newest 500 once past
  ~250 KB; no age limit; Clear deletes both; the file is reloaded when recording is switched on.
