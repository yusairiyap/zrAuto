# CLAUDE.md

Guidance for Claude Code sessions (including cloud-hosted sessions at claude.ai) working in this repository.


## What this project is

zrAuto is an Android media player for Android Auto (and Android TV), forked from Andrey
Pavlenko's **Fermata Auto**. It's a Gradle multi-module Android project written mostly in
Java, with the app's core living in the `fermata` module and optional features split into
`modules/*`.

## Feature notes live in docs/notes/ (read the one you need, not all of them)

This file is loaded into every session, so it holds only what every task needs. The per-feature history (design, pitfalls, what was
tested on a device) is in `docs/notes/`. **Before changing an area, read its note** (`Read docs/notes/<file>`, or Grep it for a class name):

| Note | Covers |
|---|---|
| `home.md` | Home tab and its widgets (all rounds), Home search/comments/stack manager, start-up quiet, welcome wizard, clean-install blank screen |
| `glass-and-ui.md` | UI style (glass, real-time blur), hide cover, **Material 3 Expressive look** (Android Auto rim light), All in One, side panels, reorderable settings, item menus (`MenuGroup`), dragging in lists, mouse, keyboard and floating windows |
| `ambience-sleep-power.md` | Ambience, Sleep and Power usage addons, lyrics page, power saver |
| `youtube-playback.md` | Playback tests (`tools/`), gapless, Go to channel, YouTube engine and fullscreen, local-video pitfalls (SurfaceView etc.), captions/lyrics, comments, offline mode, downloads, PLAY log, **open issues list** |
| `share-transition-backup.md` | Share (Wi-Fi/hotspot, app sharing), Spotify import, transition screen, backup and restore |
| `media-screen-and-radio.md` | Android Auto's own media screen (`CarBrowser`), YouTube radio, New releases, Recently played, private listening, Last.fm |
| `review-1.0.md` | What the review before 1.0.0 found: done, still to do, for the user to decide |
| `new-tab-addon.md` | Step by step: adding a nav-bar tab (addon), bars collapsing on scroll |

**Keep this file small.** Do not append new feature write-ups or round-by-round notes here: add them to the matching note above (or a new
file there plus a row in this table). Only a rule that every session needs belongs in this file.

**Two gotchas worth knowing without opening the note:**
- A new tab whose root is scrollable must call `getActivityDelegate().insetScrollableContent(thatView)`, or its content renders flush under the toolbar
  (details in `new-tab-addon.md`).
- A new tab whose background reaches under the bars needs an `OverflowFrameLayout` root (see `home.md`, fifteenth round).
- Never change a view's visibility, or call `requestLayout()` again, from inside a layout callback (`onLayoutChange` fires on every layout): post it, and only touch views when the value really changes (details in `youtube-playback.md`, "Local video / playback pitfalls").

## Code and layout structure

```
zrAuto/
├── fermata/                  # Main app module
│   ├── build.gradle
│   ├── lib/auto/             # Vendored .aar/.jar deps (Android Auto, Xposed API)
│   └── src/
│       ├── main/java/me/aap/fermata/
│       │   ├── action/       # Key/input action handling (Action, Key, KeyEventHandler)
│       │   ├── addon/        # Pluggable add-ons (each modules/* addon hooks in here)
│       │   ├── media/        # Media library/session/metadata models
│       │   ├── provider/     # Content/media providers
│       │   ├── service/      # Background services (playback service, etc.)
│       │   ├── ui/
│       │   │   ├── activity/ # Activities
│       │   │   ├── fragment/ # Fragments (screens: browser, favorites, settings, ...)
│       │   │   └── view/     # Custom views/widgets
│       │   ├── util/         # Helpers
│       │   └── vfs/          # Virtual file system layer (local, network providers)
│       ├── main/res/         # Layouts, drawables, values (many locale value-* dirs)
│       ├── auto/             # Android Auto–specific source set (manifest, java, res, assets)
│       └── test/             # Unit tests
├── modules/                  # Optional feature add-ons, each its own Gradle module
│   ├── cast/                 # Chromecast support
│   ├── chat/                 # Chat/LLM-assistant UI (ChatListView, etc.)
│   ├── exoplayer/            # ExoPlayer playback engine
│   ├── felex/                # FelexAddon (flashcard/vocab-style feature)
│   ├── gdrive/                # Google Drive VFS provider (needs google-services.json)
│   ├── mlkit/                # ML Kit translation addon
│   ├── opusmt/                # OpusMT on-device translation
│   ├── poi/                  # POI/native-loader addon
│   ├── sftp/                 # SFTP VFS provider
│   ├── smb/                  # SMB/CIFS VFS provider
│   ├── tv/                   # Android TV specific UI (floating button mediator, etc.)
│   ├── vlc/                  # VLC playback engine
│   ├── web/                  # In-app browser addon (WebBrowserFragment)
│   └── whisper/              # Whisper speech-to-text (native/CMake build, slow in CI)
├── depends/utils/            # Git submodule: shared `me.aap` utils library (own Gradle module)
├── docker/                   # Dockerfile/entrypoint for containerized builds
├── res/                      # Root-level release resources (fermata.jks, build_jks.gradle)
├── build.sh                  # Local build script (produces APK/AAB into ./dist)
├── settings.gradle           # Wires up :fermata, :utils, and every modules/* as Gradle modules
├── gradle/libs.versions.toml # Version catalog (app version, AGP, NDK, AndroidX libs, etc.)
└── .github/workflows/        # build-apk.yml, build-abi.yml (reusable), release.yml
```

Conventions worth knowing:
- Package root for first-party code is `me.aap.fermata` (app) and `me.aap.utils` (submodule).
- Each `modules/*` add-on generally mirrors the app's package layout (`me.aap.fermata.addon.<name>`
  or `me.aap.fermata.<layer>.<name>`) and is registered into the addon system under
  `fermata/.../addon/`.
- `settings.gradle` auto-discovers every directory under `modules/` as a Gradle module, and
  conditionally excludes `:gdrive` when Google Services aren't configured (`NO_GS=true`).
- `depends/utils` is a regular, fully-tracked directory in this repo (not a real git submodule
  despite the folder name/historical upstream layout — no `.gitmodules`, normal `100644` file
  mode) — it's fine to edit files under it directly and commit them like any other source file.
- Locale/translation resources live under `fermata/src/main/res/values-<locale>/` — don't hand-edit
  translated strings unless specifically asked; app strings normally originate in `values/strings.xml`.
- XML comments (`<!-- ... -->`) in any Android resource file (layouts, drawables, etc.) can't contain
  `--` *anywhere in the body*, not just at the delimiters — Android's resource compiler (AAPT2, via a
  strict `javax.xml.stream` parser) rejects it with `The string "--" is not permitted within comments.`
  and fails the whole `mergeResources`/`parseLocalResources` task. This is easy to trip on because it's
  valid in Java/JS comments and this codebase's own Javadoc-style comments use `--` constantly as a
  dash separator (e.g. "not a real git submodule -- no `.gitmodules`") — that habit doesn't carry over
  into XML. Use a plain comma, em dash character (—), or semicolon instead when writing comments inside
  `.xml` files. This has bitten more than one Claude Code session already; if a build fails with that
  exact "not permitted within comments" error, check the newest/edited XML file's comments first.
- This project builds with non-transitive R classes (the AGP default here — `gradle.properties` doesn't
  override `android.nonTransitiveRClass`), so a Java file can only use an *unqualified* `R.attr.foo` /
  `R.drawable.foo` for resources this app itself declares. A theme color role (`colorPrimary`,
  `colorControlActivated`, `colorError`, `colorOnSecondary`, `colorSurface`, `colorOutline`, ...) is
  declared by some androidx dependency (`androidx.appcompat.R.attr.*` or
  `com.google.android.material.R.attr.*`), not this app, and which of those two artifacts declares any
  given one isn't guessable from the attr's *name* — `colorPrimary` is `androidx.appcompat.R.attr`,
  `colorOnSecondary`/`colorOutline`/`colorSurface` are `com.google.android.material.R.attr`, but
  `colorControlActivated`/`colorError` are `androidx.appcompat.R.attr` too even though they read like
  Material3 roles. Getting this wrong compiles fine in the IDE (which usually resolves R more leniently)
  but fails `compileXxxJavaWithJavac` in CI with `cannot find symbol ... location: class attr` — this
  can't be verified without a real build in this cloud session (see below), so when resolving a theme
  attr from Java (e.g. via `MaterialColors.getColor(view, attr)`), prefer letting **XML** resolve it
  instead (a drawable/style referencing `?attr/colorError` — AAPT links that against the full merged
  resource table regardless of R-class transitivity) over guessing the attr's declaring artifact in
  Java; if Java-side resolution is unavoidable, grep this codebase for an existing
  `androidx.appcompat.R.attr.*` / `com.google.android.material.R.attr.*` reference to the exact same
  attr name first rather than assuming which one it lives in.
- **A new file under `fermata/src/main/res/` must not have the name of one in a `modules/*` add-on** (`git ls-files '*/<name>.xml'` first): two different
  `drawable/library.xml` compiled fine and only failed in CI, at `packageAutoReleaseBundle` ("Modules 'base' and 'felex' contain entry ... with different content").
- **Confirmations go in the top popup, not a toast.** A short "it's done" message (added to favorites,
  download started, quality set, sleep timer set) uses `ui/view/TopToast.show(icon, text)`, the card
  that drops in at the top of the app (it falls back to a plain toast only when no UI is up). Don't use
  `UiUtils.showToast` / `Toast.makeText` for these in new code; a toast looks out of place, and on the
  car screen it's easy to miss. Older code still has some toasts (about 40 calls), so convert them when
  you're already working in that spot.
- **Menus use the same row size everywhere** (`MenuStyle#styleItem`: 15sp text, 22dp icons, whatever the screen). The menu's own
  size is scaled by the interface's text and icon size, which made Android Auto's context menus far bigger than the phone's; only
  the least row height differs on the car screen (48dp against 44dp).
- **Asking before something destructive** (reset, clear, delete): `UiUtils.showQuestion(ctx, title,
  message, icon).onSuccess(v -> ...)`, the app's own dialog view (works on the car screen, where
  Android Auto allows no real dialog windows).

## This app cannot be built in this (cloud) session

Claude Code sessions hosted at claude.ai run in an ephemeral container **without the Android SDK,
NDK, or emulator**, and generally without network access to Google's Maven/SDK manager. This means:

- Do **not** attempt `./gradlew`, `./build.sh`, or any Android build/test task here — it will fail
  or hang on missing `ANDROID_SDK_ROOT`, missing NDK, or network-restricted dependency downloads.
- Do **not** try to install the Android SDK or download it in this container to "make it work" —
  it's not a supported path for this environment.
- **Exception, at the user's request: `tools/`.** Where dl.google.com is reachable, `tools/setup.sh` installs just the SDK for
  `tools/gw compile` (Java only), `tools/gw app-tests` (playback on the JVM) and `tools/page-tests` (the YouTube page scripts in
  Chromium). Run them after a change to playback; what each covers is at the end of `docs/notes/youtube-playback.md`.
- Verify changes by **reading the code carefully** (types, imports, resource references, XML/Java
  syntax) instead of compiling. Cross-check callers/usages with Grep before assuming a change is safe.
- The **real build/verification happens in GitHub Actions** after you push (see below) — that's the
  first point a change actually gets compiled, so treat CI as your test loop for anything you can't
  verify by inspection alone.
- If a task genuinely requires a local build to verify (e.g. suspected native/CMake issue), say so
  explicitly rather than claiming the build passed.

## After committing: check GitHub Actions, and fix failures

This repo builds on every push via `.github/workflows/build-apk.yml` (which fans out to
`build-abi.yml` for arm64, and armv7 only on `master`). After you push a commit or branch:

1. Look up the workflow run for your branch/commit (`mcp__github__actions_list` with
   `method: list_workflow_runs`, filtered by branch, or `mcp__github__list_commits` to confirm the
   pushed SHA) — owner/repo is `yusairiyap/zrauto` (this session's scope).
2. Builds take several minutes (whisper's native CMake step alone is ~5-7 min per the comment in
   `build-abi.yml`), so it won't be done immediately. Use `ScheduleWakeup` to check back periodically
   (a few minutes apart) instead of polling in a tight loop or sleeping inline.
3. If the run **fails**: pull the failing job's logs with `mcp__github__get_job_logs`
   (`failed_only: true` for the run, or a specific `job_id`), diagnose the root cause from the log
   output, fix it in code, commit, push, and re-check the new run. Don't guess blindly — read the
   actual error (compile error, resource conflict, lint/test failure, etc.).
4. If the run **succeeds**, you're done — report that CI is green.
5. Never bypass a failure by disabling the check, skipping a module, or force-pushing over history to
   "reset" CI — fix the underlying cause.

## Long/exhausting bug investigations: ask for adb logs

**Note: the user currently has no adb access.** Their only window into a running app is the in-app
**Diagnostic log** (`fermata/.../util/DiagnosticLog.java`, shared from the app). So when you need
runtime evidence, add `DiagnosticLog` lines for exactly what you need, push, and ask the user to
reproduce and paste the Diagnostic log (its Copy button exports what the filters leave, under a header with the
build's version); don't hand them adb commands. The adb examples below only apply if that changes.

**Every log line has one format, and every new call must follow it** (details in the `DiagnosticLog` class comment):

```
MM-dd HH:mm:ss.SSS L/CATEGORY message | key=value key=value
10-28 14:03:22.123 I/YT playing | id=dQw4w9WgXcQ title="Never Gonna Give You Up"
```

- `DiagnosticLog.log(LogCat.X, "message", "k=" + v, ...)` is information; `.d` debug (noisy detail), `.w` warning
  (went wrong, handled or retried), `.e` error (did not work). A `Throwable` as a detail becomes `error=Class: message`.
- The **category is a `LogCat` constant**, never a literal; add a constant (and its line in the `LogCat` table) rather than
  inventing one at a call site. The Diagnostic log screen lists the categories that have lines, to filter by.
- The **message is a short, fixed phrase** with no data in it (no ids, positions, names): the same event always has the same
  message, so it can be searched and counted. Everything that varies goes in a `key=value` detail (camelCase key; a value with
  spaces is quoted for you). A detail that is not `key=value` is kept as `note=...`, but do not rely on that.
- The page's free-text traces (`YoutubeJsInterface`, `JS_AUDIO_TRACE`) are logged as `YT media <head>` with `trace=<rest>`.
- Because the line format changed, the old shapes quoted in this file (`YT media ...`, `STATE start load: main late max=..`) now
  read as the same words in this format: `STATE start load | mainLateMax=..ms over50=.. gc=.. blockingGc=.. blockingMs=..`.

**The screen** (`ui/fragment/DiagnosticLogFragment`, opened by Settings > Diagnostics, which is now just a button to it, or by the
main menu item below Share zrAuto app when its "Show the log in the main menu" switch (`DEBUG_LOG_MENU`, off by default) is on): the
header card shows the running version (`DiagnosticLog#appVersion`, also the first lines of an export), the three diagnostics switches
(recording, events on screen, main menu item; they live here, not in Settings) and how many entries the filters leave; then Copy / Share / Refresh / Clear, a search box (not on the car screen), a minimum level, the
categories as chips (tap hides or shows, hold shows only that one), Newest first and Live. Filters live in statics of the
fragment, so they survive reopening it but not an app restart. Rows are cards with a level-coloured bar, the time, a
category-coloured pill, the message and the details with their keys in the accent; tap spreads a long one. **Classic** shows the filtered lines
as one block of selectable plain text (as the screen used to). **Select** (or holding a line) picks lines (tap to pick or drop, Back leaves
the mode); a bar over the list copies or shares just the picked lines (`DiagnosticLog#export`, header included), oldest first.

This session cannot run the app, attach a debugger, or capture logcat — there's no device/emulator
and no adb here. If an investigation is dragging on (a bug can't be root-caused from reading code
alone, a crash report is missing detail, or you're going back and forth on hypotheses without a way
to confirm one), **stop guessing and give the user a concrete `adb` command to run on their own
machine/device**, then continue once they paste back the output. Examples:

- Full logcat while reproducing, filtered to this app's tag/package:
  ```sh
  adb logcat -c && adb logcat | grep -i fermata
  ```
  (or `adb logcat --pid=$(adb shell pidof -s me.aap.fermata)` once the app is running, adjusting the
  package id if a build-flavor/suffix like `APP_ID_SFX` is in play)
- Crash-only output:
  ```sh
  adb logcat *:E AndroidRuntime:E
  ```
- Save a full log to a file for pasting/attaching:
  ```sh
  adb logcat -d > fermata_log.txt
  ```

Tailor the filter/tag to what's actually being investigated (e.g. a specific addon's log tag, or
`*:F` for fatal-only) rather than always using the generic examples above. Ask for the log **before**
proposing further speculative fixes once a couple of code-reading passes haven't settled the cause.

## Pull request descriptions

The PR template is `.github/pull_request_template.md` (sections: Description, Type of change, Changes made,
How to test, Checklist, Related issues, Screenshots; modelled on the gitmore.io PR template guide). The
**Description** is broken down by feature or area with a short heading each, as in the Ambience PR.

- Describe the **branch as a whole, in its end state**: what the reviewer gets compared with `master`.
  Do **not** list every bug fix made along the way, especially fixes to something this same branch
  introduced (a compile error in new code, an overflow in a new function, a tweak after the user's feedback
  on an earlier iteration). To a reviewer those never existed; they only see the finished feature. Mention a
  fix only when it changes something that already exists on `master`.
- Keep it current: **whenever you push to a branch that has a PR, rewrite the PR description to match the
  branch now** (`mcp__github__update_pull_request`), so it is right before anyone asks for a review. When the
  user has no PR yet, keep the finished description ready (in your reply, or as soon as the PR exists) so it
  is never written after the fact. Never create a PR unprompted, but once one exists, keep it updated without
  being asked.
- Follow the template's headings; delete a section only if it truly does not apply. Say plainly what was not
  run (this cloud session cannot run the app) rather than ticking "verified on a device".

## When in doubt, ask

This is someone's personal Android project (not a work codebase) with real users on the release
channel. If a task is ambiguous, touches release signing/keystore config (`res/fermata.jks`,
`res/build_jks.gradle`, CI secrets), changes what ships in `master`/tagged releases, or could affect
translated strings across many locales, **ask the user before proceeding** rather than guessing.
