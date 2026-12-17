# Step by step: adding a nav-bar tab (addon), bars collapse on scroll

Moved verbatim out of CLAUDE.md so it is only read when a task touches this area.

## Adding a new nav-bar tab (addon)

The easiest way to add a whole new top-level tab (like Fuel Log) is to register it as a
`FermataFragmentAddon`, built directly into the `fermata` module (like `TranslateAddon`/
`SubGenAddon` in `fermata/.../addon/`) rather than as its own Gradle module under `modules/`,
unless it needs a heavy/optional dependency that would benefit from on-demand delivery.

1. Add an entry to the root `build.gradle`'s `addons = [...]` list: `name` (also the module-name
   key), `icon` (a drawable name under `fermata/src/main/res/drawable/`), `class` (fully-qualified
   addon class), optionally `order` (lower sorts earlier in the nav bar — the built-in `menu` item
   is always added last regardless, so any real order value already sorts above it) and
   `hasSettings: true` if you want it to appear.
2. Add `R.string.addon_name_<name>` to `fermata/src/main/res/values/strings.xml` and an
   `<item name="<name>_addon" type="id" />` to `fermata/src/main/res/values/ids.xml` — the class
   is instantiated by reflection off `BuildConfig.ADDONS` (generated from that `build.gradle` list),
   so it needs `@Keep` and a public no-arg constructor.
3. Implement `FermataFragmentAddon`: `getAddonId()` returns the id from step 2, `createFragment()`
   returns your fragment. `hasSettings: true` automatically gets it a Settings > Addons > `<name>` >
   Enable toggle (see `SettingsFragment.AddonPrefsBuilder`) with no extra code needed — override
   `stop()` only if the addon needs to release something (e.g. a location listener) when disabled.
4. Your fragment should extend `MainActivityFragment` (or `MediaLibFragment` if it's browsing the
   media library), override `getFragmentId()` (same id) and `getTitle()`.

**The one step that's bitten this exact scenario more than once (Audio Effects, then Fuel Log):**
this app deliberately draws `tool_bar`/`control_panel`/a bottom `nav_bar` as translucent overlays
*on top of* fragment content (so a list can scroll all the way underneath them edge-to-edge) —
there is no layout-level fix that makes a new fragment's content start "below" the toolbar, because
nothing is structurally wrong; every scrollable screen is expected to explicitly reserve the right
padding itself. If your fragment's root view is scrollable (a `RecyclerView` or `ScrollView`), call
`getActivityDelegate().insetScrollableContent(thatView)` (typically right after inflating/creating
it) — see `MainActivityDelegate.insetScrollableContent` and existing callers
(`MediaItemListView`, `AudioEffectsView`, `SettingsFragment`) for the exact pattern. Skipping this
renders the content flush under the toolbar title instead of below it — a purely visual bug that's
easy to mistake for a ConstraintLayout/measurement issue (it isn't) and easy to burn a whole session
chasing the wrong theory for, as has happened before. If you add a dialog via
`me.aap.utils.ui.UiUtils#queryPrefs` instead, it's already inset-safe (wired through
`ActivityDelegate.insetScrollableContent`, a no-op default in `depends/utils` that
`MainActivityDelegate` overrides) — no extra step needed there.

**Bars collapse on scroll** (Settings > Interface > "Hide bars while scrolling", `SCROLL_HIDE_BARS`,
and `SCROLL_HIDE_BARS_AA` for the car screen, both on by default; off leaves the bars and web page
layout exactly as before). `ScrollBarsController` (owned by `MainActivityDelegate`, fed by
`BodyLayout#dispatchTouchEvent`) hides the bars one step at a time as tab content scrolls down:
`control_panel` (tucked behind a bottom nav bar, clipped at its top edge), then a bottom `nav_bar`,
then `tool_bar`; scrolling up brings them back in reverse (all shown at the top), and the floating
buttons stay just above whatever still shows. Something else resetting a FAB's translation must
reset it to `scrollBars.getFabDy(fab)`, not 0 (see `resetFabPosition`). The bars fade as they slide
through their *transition* alpha (Android 10+), which nothing else animates on them; the top and
bottom edge fades (`BodyLayout#computeTopFade`, `FloatingBarsView`) read only the plain alpha, so they
stay on screen (narrowed to a strip) while the bars are scrolled away. List padding never follows
the bars (`computeContentInsets` uses their resting place, minus `getPanelDy`/`getNavDy`), like
Material's hide-on-scroll bars: changing it relays the list and shifts its rows under the finger
(tried per frame, at the end of each step, and once scrolling stopped; all felt bad). Instead,
reaching the end of a list brings the bars back over the room left for them.
When either edge fade goes off, the reason is written to the Diagnostic log ("top fade off: ..."). It only translates the bars, never resizes anything (the YouTube
WebView restarts its player on a resize): a web page is laid out as tall as its parent with a
negative bottom margin matching its top one (`insetWebViewTop`) and slides up into the tool bar's
room (`slideWebViews`). It works for any `RecyclerView`,
`ScrollView`, `ListView` or `WebView` under the finger with no per-tab code; a tab laid out around
the bars instead (Music, Car mode) opts out with `MainActivityFragment#collapsesBarsOnScroll`. Don't
animate the bars' translation elsewhere without calling `scrollBars.reset(false)` first, the
way `setBarsHidden`/`setVideoMode` do.
