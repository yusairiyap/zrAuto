package me.aap.fermata.addon.web.yt;

import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_AD_ENDED;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_AUDIO_TRACE;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_AD_SHOWING;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_CONTENT_PLAYING;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_ERR;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_EVENT;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_SKIP_PREV_NEXT;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_USER_PICKED_VIDEO;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_VIDEO_ENDED;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_VIDEO_ENDING;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_VIDEO_FOUND;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_VIDEO_LONG_PRESS;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_VIDEO_QUEUE;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_VIDEO_PAUSED;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_VIDEO_PLAYING;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_VIDEO_QUALITIES;
import static me.aap.fermata.addon.web.yt.YoutubeJsInterface.JS_VIDEO_WAITING;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;
import androidx.webkit.ScriptHandler;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import me.aap.fermata.media.engine.stage.SoundStage;
import me.aap.fermata.BuildConfig;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.addon.web.FermataChromeClient;
import me.aap.fermata.addon.web.FermataJsInterface;
import me.aap.fermata.addon.web.FermataWebClient;
import me.aap.fermata.addon.web.FermataWebView;
import me.aap.fermata.addon.web.WebBrowserAddon;
import me.aap.fermata.addon.web.WebToolBarMediator;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.async.Promise;
import me.aap.utils.log.Log;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.text.TextUtils;
import me.aap.utils.ui.fragment.ActivityFragment;
import me.aap.utils.ui.view.ToolBarView;

/**
 * @author Andrey Pavlenko
 */
public class YoutubeWebView extends FermataWebView implements me.aap.fermata.ui.view.RightClick.Target {
	// Setting the player's quality through its API can also be stored by YouTube as the viewer's own
	// preferred quality (localStorage 'yt-player-quality'), which would then stick after music mode
	// (lowest quality) ends. So the viewer's value is saved (under our own key, which survives page
	// loads and app restarts) before going lowest, and put back when leaving music mode;
	// fermataRestoreUserQ() returns the quality level to go back to, or null if nothing was saved.
	private static final String USER_QUALITY_JS =
			"function fermataSaveUserQ() {\n" +
					"  try {\n" +
					"    if (localStorage.getItem('fermataUserQ') === null)\n" +
					"      localStorage.setItem('fermataUserQ', JSON.stringify({v: localStorage.getItem('yt-player-quality')}));\n" +
					"  } catch (e) {}\n" +
					"}\n" +
					"function fermataRestoreUserQ() {\n" +
					"  var level = 'auto';\n" +
					"  try {\n" +
					"    var s = localStorage.getItem('fermataUserQ');\n" +
					"    if (s === null) return null;\n" +
					"    localStorage.removeItem('fermataUserQ');\n" +
					"    var raw = JSON.parse(s).v;\n" +
					"    if (raw === null) localStorage.removeItem('yt-player-quality');\n" +
					"    else localStorage.setItem('yt-player-quality', raw);\n" +
					"    var q = JSON.parse(JSON.parse(raw).data).quality;\n" +
					"    level = {144: 'tiny', 240: 'small', 360: 'medium', 480: 'large', 720: 'hd720',\n" +
					"      1080: 'hd1080', 1440: 'hd1440', 2160: 'hd2160', 4320: 'highres'}[q] || 'auto';\n" +
					"  } catch (e) {}\n" +
					"  return level;\n" +
					"}\n" +
					"function fermataSetQ(level) {\n" +
					"  var p = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');\n" +
					"  try { if (p && p.setPlaybackQualityRange) p.setPlaybackQualityRange(level, level); } catch (e) {}\n" +
					"}\n";

	private static final String CLEAR_HIGHEST_VIDEO_QUALITY_JS =
			"function clearFermataQ() {\n" +
					"  if (!window.__fermataQ) return;\n" +
					"  if (window.__fermataQ.timeout) clearTimeout(window.__fermataQ.timeout);\n" +
					"  if (window.__fermataQ.player && window.__fermataQ.handler) {\n" +
					"    try { window.__fermataQ.player.removeEventListener('onStateChange', window.__fermataQ.handler); } catch(e) {}\n" +
					"  }\n" +
					"  window.__fermataQ = null;\n" +
					"}\n";
	/**
	 * How long {@link #navigateToVideoJs} waits for YouTube's own router (or the browser) to act on
	 * the injected link click before falling back to swapping the video inside the existing player.
	 * Long enough that a router that merely takes a moment isn't raced into a double navigation,
	 * short enough to stay under the transition cover that is up over all of this anyway (see
	 * {@code YoutubeVideoView#showTransitionOverlay}).
	 */
	private static final int NAVIGATION_FALLBACK_MS = 1000;
	/** See navigateToVideoJs(): more time for a navigation the router has visibly started. */
	private static final int NAVIGATION_STARTED_WAIT_MS = 8000;
	/** See navigateToVideoJs(): a second look before forcing, when no navigation was seen. */
	private static final int NAVIGATION_RECHECK_MS = 2000;
	/**
	 * How long an explicit next/prev/queue switch lets the current video's audio fade out (see
	 * {@code youtube_fade.js}) before actually navigating -- see {@link #afterAudioFadeOut}. 150 ms
	 * was tried and felt too abrupt.
	 */
	static final int SWITCH_FADE_OUT_MS = 300;
	/** Shared lookup of the element every playback helper below acts on. */
	private static final String JS_FIND_VIDEO = "var v = document.querySelector('video');\n";
	private YoutubeJsInterface js;
	/** See {@link #afterAudioFadeOut}. */
	@Nullable
	private Runnable pendingSwitch;
	private int switchGeneration;

	public YoutubeWebView(Context context) {
		super(context);
		paintUnrenderedAreaBlack();
	}

	public YoutubeWebView(Context context, AttributeSet attrs) {
		super(context, attrs);
		paintUnrenderedAreaBlack();
	}

	public YoutubeWebView(Context context, AttributeSet attrs, int defStyle) {
		super(context, attrs, defStyle);
		paintUnrenderedAreaBlack();
	}

	/**
	 * A WebView paints white wherever the page hasn't rendered yet, and that white is what shows
	 * through the fullscreen enter/exit crossfade (see {@code FermataChromeClient#crossfade}) and
	 * every moment a new watch page is still loading -- the "white flash" between videos. YouTube's
	 * own page is dark here anyway (see the Dark mode preference, default auto), so there is nothing
	 * to lose by making the gap dissolve through black instead.
	 */
	private void paintUnrenderedAreaBlack() {
		setBackgroundColor(Color.BLACK);
	}

	@Override
	protected FermataJsInterface createJsInterface() {
		MainActivityDelegate a = MainActivityDelegate.get(getContext());
		return js = new YoutubeJsInterface(this, new YoutubeMediaEngine(this, a));
	}

	/** The media engine driving this page, or null before the page's JS interface is set up. */
	@Nullable
	YoutubeMediaEngine getEngine() {
		return (js != null) ? js.getEngine() : null;
	}

	@Override
	public YoutubeAddon getAddon() {
		return (YoutubeAddon) super.getAddon();
	}

	// The sound stage (width, differential surround, 3D position) is app-wide, not the YouTube
	// addon's own setting: pushed to the page's equalizer script whenever it changes.
	private final SoundStage.Listener soundStageListener = p -> post(this::configureEqualizer);

	@Override
	protected void onAttachedToWindow() {
		super.onAttachedToWindow();
		SoundStage.get().addListener(soundStageListener);
		ensureEarlyFade();
	}

	@Override
	protected void onDetachedFromWindow() {
		SoundStage.get().removeListener(soundStageListener);
		super.onDetachedFromWindow();
	}

	@Override
	public void onPreferenceChanged(PreferenceStore store, List<PreferenceStore.Pref<?>> prefs) {
		super.onPreferenceChanged(store, prefs);

		// While playing as music (the Music tab) the quality stays at its lowest regardless.
		if (getAddon().preferredQualityChanged(prefs) && !MusicPlayer.isYoutubeAudioMode()) {
			String q = getAddon().preferredQuality();
			if (q != null) applyQualityPolicy(q);
			else clearQualityPolicy();
		}

		if (YoutubeSponsorBlock.isPreferenceChanged(prefs)) injectSponsorBlock();
		if (getAddon().eqPrefsChanged(prefs)) configureEqualizer();
		if (getAddon().skipAdChanged(prefs)) attachAdObserver();
		if (getAddon().warmupChanged(prefs)) configureWarmup();
	}

	@Override
	public void init(WebBrowserAddon addon, FermataWebClient webClient, FermataChromeClient chromeClient) {
		super.init(addon, webClient, chromeClient);
		// Before any page loads, a restored one included.
		ensureEarlyFade();
		WatchReports.watchServiceWorker();
	}

	@Override
	public void loadUrl(@NonNull String url) {
		Log.d("Loading URL: " + url);
		ensureEarlyFade();
		super.loadUrl(url);
	}

	// The fade script (with its warm-up) as a document-start script: a page that is loaded anew (a YouTube song after a
	// local one, the first song after the app starts) plays its video before pageLoaded() injects anything, so that song
	// had no warm-up and no fade, and stuttered. pageLoaded() still injects it for WebViews without the feature; the
	// script guards against running twice in a page.
	private static final Set<String> FADE_ORIGINS = new HashSet<>(Arrays.asList(
			"https://m.youtube.com", "https://www.youtube.com", "https://youtube.com"));
	@Nullable
	private ScriptHandler earlyFade;
	private boolean earlyFadeWarmup;

	private void ensureEarlyFade() {
		if (getAddon() == null) return; // not set up yet: init() comes first for every page load
		boolean warmup = getAddon().startWarmup();
		if ((earlyFade != null) && (earlyFadeWarmup == warmup)) return;
		if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return;
		String script = YoutubeFadeScript.getScript(getContext());
		if (script.isEmpty()) return;
		try {
			if (earlyFade != null) earlyFade.remove();
			earlyFade = WebViewCompat.addDocumentStartJavaScript(this, script + '\n' + fadeConfigJs(), FADE_ORIGINS);
			earlyFadeWarmup = warmup;
		} catch (RuntimeException ex) {
			Log.e(ex, "Failed to add the fade script at document start");
			earlyFade = null;
		}
	}

	private String fadeConfigJs() {
		return "if (window.FermataFade) window.FermataFade.configure({endingEvent: " + JS_VIDEO_ENDING +
				", warmup: " + getAddon().startWarmup() + ", " + playModeJs() + "});";
	}

	/** What may change from one song to the next: how it is played, and the app's playback settings the page has a part in. */
	private String playModeJs() {
		return "audioOnly: " + MusicPlayer.isYoutubeAudioMode() + ", gapless: " + isGapless() + ", normalize: " + isNormalized();
	}

	/** Settings > Playback > "Same volume for all songs": the page's part of it is in youtube_fade.js (levelSong). */
	private boolean isNormalized() {
		return MainActivityDelegate.get(getContext()).getLib().getPrefs().getNormalizePref();
	}

	/** Settings > Playback > "Gapless playback": one song runs into the next, with no fade between them (youtube_fade.js). */
	private boolean isGapless() {
		return MainActivityDelegate.get(getContext()).getLib().getPrefs().getGaplessPref();
	}

	/** Music mode on or off (the page warms a new song up only while its video is not watched), or another song: see youtube_fade.js. */
	void syncPlayMode() {
		evaluateJavascript("if (window.FermataFade) window.FermataFade.configure({" + playModeJs() + "});", null);
	}

	@Override
	public void goBack() {
		MediaSessionCallback cb = MainActivityDelegate.get(getContext()).getMediaSessionCallback();
		if (cb.getEngine() instanceof YoutubeMediaEngine) cb.onStop();
		super.goBack();
	}

	@Override
	protected void pageLoaded(String uri) {
		injectFade();
		injectScrollWatch();
		pinPageBars();
		attachListeners();
		injectSponsorBlock();
		injectEqualizer();
		hideAppPromoBanners();
		attachAdObserver();
		disableAutoplay();
		disableVideoPreviews();
		addFocusHighlight();
		injectThemeBackground();
		interceptVideoLongPress();
		interceptQueueMenu();
		currentCookieManager().flush();
		refreshAddressBarTitle();
	}

	/**
	 * YouTube's ambient mode paints a blurred copy of the video on a canvas larger than the video, meant to glow behind it.
	 * On the page in the WebView it lay over what is under the player as a black box. Hidden by its name where it has one we
	 * know, and by what it is: a canvas that reaches well past the video on every side it can. Looked for again as YouTube
	 * makes it anew with each video.
	 */
	private void hideAmbientLight() {
		evaluateJavascript("""
				(function() {
				  if (window.__zrAmbient || !document.head) return;
				  var s = document.createElement('style');
				  s.textContent = '[class*=cinematic i]:not(:has(video,a,button)),[id*=cinematic i]:not(:has(video,a,button)){display:none!important}';
				  document.head.appendChild(s);
				  function look() {
				    if (window.__fermataPageHidden ? window.__fermataPageHidden() : document.hidden) return;
				    var v = document.querySelector('video'), l = document.getElementsByTagName('canvas');
				    if (!v) return;
				    var r = v.getBoundingClientRect();
				    if (!r.width || !r.height) return;
				    // That light was also what was behind the video: without it the page scrolled past beside a square one. Black, as the
				    // bars of a video are, on what holds the video and is as high as it is.
				    if (location.pathname === '/watch') {
				      for (var p = v.parentElement; p && (p !== document.body); p = p.parentElement) {
				        var b = p.getBoundingClientRect();
				        if (b.height > r.height * 1.1) break;
				        if ((b.width > r.width) && (b.height >= r.height * 0.9)) p.style.setProperty('background-color', '#000', 'important');
				      }
				    }
				    for (var i = 0; i < l.length; i++) {
				      var c = l[i].getBoundingClientRect();
				      if ((l[i].style.display !== 'none') && (c.width > r.width * 1.2) && (c.height > r.height * 1.2) &&
				          (c.top < r.bottom) && (c.bottom > r.bottom)) l[i].style.setProperty('display', 'none', 'important');
				    }
				  }
				  window.__zrAmbient = look;
				  look();
				  document.addEventListener('playing', function() { look(); setTimeout(look, 600); setTimeout(look, 2500); }, true);
				  setInterval(look, 2000);
				})()""", null);
	}

	/**
	 * Paints YouTube's page background (and its sticky header, chip bar and bottom bar) in the
	 * app's own background colour, so the page blends into the screen around it -- the floating
	 * tool bar, the status bar and the top fade are all that colour -- rather than YouTube's own
	 * near-black or white slab. Only while the page's own light/dark matches the app theme's: a
	 * dark page (Force dark, or YouTube's own dark mode) under a light app theme keeps its colours,
	 * as its text is light. Re-checked whenever YouTube flips its dark mode attribute. The video
	 * player itself is never touched.
	 */
	private void injectThemeBackground() {
		hideAmbientLight();
		TypedArray ta = getContext().obtainStyledAttributes(
				new int[]{android.R.attr.colorBackground});
		int bg = ta.getColor(0, 0);
		ta.recycle();
		if ((bg >>> 24) == 0) return;
		boolean appDark = ColorUtils.calculateLuminance(bg | 0xFF000000) < 0.5;
		String hex = String.format("#%06X", bg & 0xFFFFFF);
		// One line, no quotes or backslashes: it goes into a single-quoted JavaScript string below.
		String css = ("html{--yt-spec-base-background:__BG__ !important;" +
				"--yt-spec-general-background-a:__BG__ !important;" +
				"--yt-spec-general-background-b:__BG__ !important;" +
				"--yt-spec-brand-background-solid:__BG__ !important;" +
				"--yt-spec-brand-background-primary:__BG__ !important;" +
				"--yt-spec-menu-background:__BG__ !important}" +
				"html,body,ytm-app,#app,.page-container,ytm-browse,ytm-search," +
				"ytm-mobile-topbar-renderer,.mobile-topbar-header,header.mobile-topbar-header," +
				"ytm-feed-filter-chip-bar-renderer,.feed-filter-chip-bar,.chip-bar," +
				"ytm-pivot-bar-renderer,.pivot-bar-renderer,ytm-rich-grid-renderer," +
				"ytm-item-section-renderer,ytm-section-list-renderer" +
				"{background-color:__BG__ !important}").replace("__BG__", hex);
		evaluateJavascript("""
				(function() {
				  var CSS = '__CSS__', APP_DARK = __DARK__, DARKENED = __DARKENED__;
				  function lum(c) {
				    c = (c || '').trim();
				    var h = c.match(/^#([0-9a-f]{3}|[0-9a-f]{6})$/i);
				    if (h) {
				      var x = h[1];
				      if (x.length === 3) x = x[0] + x[0] + x[1] + x[1] + x[2] + x[2];
				      c = 'rgb(' + parseInt(x.substr(0, 2), 16) + ',' + parseInt(x.substr(2, 2), 16) +
				          ',' + parseInt(x.substr(4, 2), 16) + ')';
				    }
				    var m = c.match(/[0-9.]+/g);
				    if (!m || (m.length < 3) || ((m.length > 3) && (+m[3] === 0))) return -1;
				    return (0.299 * m[0] + 0.587 * m[1] + 0.114 * m[2]) / 255;
				  }
				  // How light the page is by its own colours (ours switched off meanwhile): YouTube's
				  // base background variable first, then the first painted background up the tree,
				  // then its dark mode markers, then the colour scheme the WebView reports.
				  function pageLum() {
				    var root = document.documentElement;
				    var l = lum(getComputedStyle(root).getPropertyValue('--yt-spec-base-background'));
				    if (l >= 0) return l;
				    var els = [document.querySelector('ytm-app'), document.querySelector('#app'),
				        document.querySelector('ytm-mobile-topbar-renderer'), document.body, root];
				    for (var i = 0; i < els.length; i++) {
				      if (!els[i]) continue;
				      l = lum(getComputedStyle(els[i]).backgroundColor);
				      if (l >= 0) return l;
				    }
				    if (root.hasAttribute('dark') || root.hasAttribute('darker-dark-theme')) return 0;
				    return (window.matchMedia && matchMedia('(prefers-color-scheme: dark)').matches) ? 0 : 1;
				  }
				  function apply() {
				    if (!document.head || !document.body) return;
				    var s = document.getElementById('zr-theme-bg');
				    if (!s) {
				      s = document.createElement('style');
				      s.id = 'zr-theme-bg';
				      document.head.appendChild(s);
				    }
				    s.textContent = CSS;
				    s.disabled = true; // Measure the page's own colours, without ours
				    var l = pageLum();
				    // The WebView darkens the page itself: drawn dark whatever its CSS says.
				    if (DARKENED) l = 0;
				    s.disabled = APP_DARK ? (l >= 0.5) : (l < 0.5);
				  }
				  apply();
				  if (!window.__zrThemeObs) {
				    window.__zrThemeObs = new MutationObserver(apply);
				    window.__zrThemeObs.observe(document.documentElement,
				        {attributes: true, attributeFilter: ['dark', 'darker-dark-theme']});
				    // YouTube moves between pages without a page load (and can restyle late): again
				    // after each in-page navigation, and once the first render has settled.
				    window.addEventListener('state-navigateend', apply);
				    window.addEventListener('yt-navigate-finish', apply);
				    setTimeout(apply, 1500);
				  }
				})()""".replace("__CSS__", css).replace("__DARK__", appDark ? "true" : "false")
						.replace("__DARKENED__", isPageDarkened() ? "true" : "false"),
				null);
	}

	/**
	 * Shows the current video's title in the address bar instead of the raw URL (falls back to
	 * "YouTube" while no title is available yet, e.g. right after navigating home). Uses
	 * {@code document.title} rather than {@link #getTitle()}, which can lag behind on YouTube's
	 * single-page-app navigation between videos.
	 */
	void refreshAddressBarTitle() {
		getVideoTitle().onSuccess(t -> {
			// Without the channel's name in front, when it's known -- see YoutubeAddon.
			String id = YoutubeVideoItem.extractVideoId(getUrl());
			showTitleInAddressBar((id != null) ? getAddon().titleWithoutChannel(id, t) : t);
		});
	}

	/**
	 * Same as {@link #refreshAddressBarTitle()} but for a title the caller already has, rather than
	 * one read back out of the page. Called from {@link YoutubeMediaEngine#playing} with the title
	 * the player itself reported: YouTube's single-page-app navigation between videos (the app's own
	 * queue-driven next/prev, Repeat One, and YouTube's own autonav alike) never triggers a page
	 * load, so {@link #pageLoaded(String)} -- the only other thing that refreshes this -- simply
	 * never fires for those, leaving the toolbar showing whichever video's title happened to be up
	 * when the page was last actually loaded.
	 */
	void showTitleInAddressBar(@Nullable String title) {
		MainActivityDelegate.getActivityDelegate(getContext()).onSuccess(a -> {
			ActivityFragment f = a.getActiveFragment();
			if (f == null) return;
			if (!(f.getToolBarMediator() instanceof WebToolBarMediator wm)) return;
			String display = TextUtils.isNullOrBlank(title)
					? getContext().getString(me.aap.fermata.R.string.youtube) : title;
			wm.setAddress(a.getToolBar(), display);
		});
	}

	/** {@link #evaluateJavascript} returns string results JSON-encoded (quoted, with escapes). */
	private static String unquoteJsResult(String s) {
		if ((s == null) || (s.length() < 2) || !s.startsWith("\"") || !s.endsWith("\"")) return s;
		return s.substring(1, s.length() - 1).replace("\\\"", "\"").replace("\\\\", "\\");
	}

	protected void submitForm() {
		if (!me.aap.fermata.BuildConfig.AUTO) return;
		loadUrl("javascript:\n" +
				"var e = new KeyboardEvent('keydown',\n" +
				"{ code: 'Enter', key: 'Enter', keyCode: 13, view: window, bubbles: true });\n" +
				"document.activeElement.dispatchEvent(e);\n" +
				"e = new KeyboardEvent('keyup',\n" +
				"{ code: 'Enter', key: 'Enter', keyCode: 13, view: window, bubbles: true });\n" +
				"document.activeElement.dispatchEvent(e);");
	}

	private void attachListeners() {
		String debug = BuildConfig.D ? JS_EVENT + "(" + JS_VIDEO_FOUND + ", null);\n" : "";
		String scale = getAddon().getScale().prefName();
		loadUrl("javascript:\n" +
				// The WebView's own reported document URL (what YoutubeMediaEngine#playing() used to
				// derive the current video id from) lags behind player.loadVideoById()'s SPA-internal video
				// swap -- YouTube updates the address bar via the History API only once it's fetched the
				// new video's metadata, well after the <video> element itself has already switched sources
				// and fired 'playing'. Reading the id straight from the player object instead (what it's
				// actually playing, right now) is instantaneous, so the id is prefixed onto every
				// JS_VIDEO_PLAYING payload here instead. See YoutubeMediaEngine#playing()'s parsing of it.
				"function fermataCurrentVideoId() {\n" +
				"  try {\n" +
				"    var p = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');\n" +
				"    var d = p && p.getVideoData ? p.getVideoData() : null;\n" +
				"    return (d && d.video_id) ? d.video_id : '';\n" +
				"  } catch (e) { return ''; }\n" +
				"}\n" +
				// See interceptLinkClicksJs() below for what sets __fermataLastLinkClickTime. A video
				// change that follows a real link tap within this window is the user browsing to a
				// different video on purpose -- as opposed to YouTube's own autonav, which never involves a
				// click at all -- see YoutubeMediaEngine#playing()'s use of this flag.
				// The video id a watch/shorts URL points to, or '' -- see fermataUserPicked() below.
				"function fermataVideoIdFromUrl(u) {\n" +
				"  try {\n" +
				"    var url = new URL(u, location.href);\n" +
				"    if (url.pathname === '/watch') return url.searchParams.get('v') || '';\n" +
				"    var m = url.pathname.match(/^\\/(shorts|live)\\/([A-Za-z0-9_-]+)/);\n" +
				"    return m ? m[2] : '';\n" +
				"  } catch (e) { return ''; }\n" +
				"}\n" +
				// Tells the app, right away, which video the user just tapped. The 4s in-page window of
				// fermataRecentLinkClick() is too short for a tap that is followed by an ad or a slow
				// load, and it doesn't survive a full document load at all -- in both cases the new
				// video used to be mistaken for YouTube's own autonav and replaced with the next
				// Favorites/Playlist item. See YoutubeMediaEngine#userPickedVideo().
				"function fermataUserPicked(u) {\n" +
				"  var id = fermataVideoIdFromUrl(u);\n" +
				"  if (id) " + JS_EVENT + "(" + JS_USER_PICKED_VIDEO + ", id);\n" +
				"}\n" +
				"function fermataRecentLinkClick() {\n" +
				"  return (Date.now() - (window.__fermataLastLinkClickTime || 0)) < 4000;\n" +
				"}\n" +
				// Same reasoning as fermataCurrentVideoId() above, for the title: document.title (what
				// refreshAddressBarTitle()/YoutubeMediaEngine's metadata used to be built from) only
				// catches up with an SPA-internal video swap once YouTube has fetched the new video's
				// metadata and updated the document -- long after 'playing' fires -- so reading it at
				// that moment yields the PREVIOUS video's title, which is then never corrected (nothing
				// re-reads it afterwards). The player object knows the real title immediately.
				// URI-encoded so a title containing '|' can't corrupt the payload's field separators --
				// encodeURIComponent escapes it as %7C. See YoutubeMediaEngine#playing()'s parsing.
				"function fermataCurrentVideoTitle() {\n" +
				"  try {\n" +
				"    var p = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');\n" +
				"    var d = p && p.getVideoData ? p.getVideoData() : null;\n" +
				"    return (d && d.title) ? encodeURIComponent(d.title) : '';\n" +
				"  } catch (e) { return ''; }\n" +
				"}\n" +
				// The channel name, the same way -- the Music tab shows it as the artist.
				"function fermataCurrentVideoAuthor() {\n" +
				"  try {\n" +
				"    var p = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');\n" +
				"    var d = p && p.getVideoData ? p.getVideoData() : null;\n" +
				"    return (d && d.author) ? encodeURIComponent(d.author) : '';\n" +
				"  } catch (e) { return ''; }\n" +
				"}\n" +
				// The page always reads as visible to YouTube's own scripts: with the tab switched away
				// (the WebView hidden) its player otherwise adapts to "in the background" about 30s in
				// -- reloading the stream, heard as a pause and resume. The real state stays available
				// to our own scripts (youtube_fade.js) as __fermataPageHidden().
				"(function() {\n" +
				"  if (window.__fermataPageHidden) return;\n" +
				"  try {\n" +
				"    var hd = Object.getOwnPropertyDescriptor(Document.prototype, 'hidden');\n" +
				"    var real = (hd && hd.get) ? hd.get.bind(document) : function() { return false; };\n" +
				"    window.__fermataPageHidden = real;\n" +
				"    Object.defineProperty(document, 'hidden', { configurable: true, get: function() { return false; } });\n" +
				"    Object.defineProperty(document, 'webkitHidden', { configurable: true, get: function() { return false; } });\n" +
				"    Object.defineProperty(document, 'visibilityState', { configurable: true, get: function() { return 'visible'; } });\n" +
				"    Object.defineProperty(document, 'webkitVisibilityState', { configurable: true, get: function() { return 'visible'; } });\n" +
				"    var stop = function(e) { e.stopImmediatePropagation(); };\n" +
				"    window.addEventListener('visibilitychange', stop, true);\n" +
				"    window.addEventListener('webkitvisibilitychange', stop, true);\n" +
				"    document.addEventListener('visibilitychange', stop, true);\n" +
				"    document.addEventListener('webkitvisibilitychange', stop, true);\n" +
				"  } catch (e) {}\n" +
				"})();\n" +
				"function attachVideoListeners(v) {\n" +
				"  if (!(window.__fermataAdShowing && window.__fermataAdSkipEnabled)) v.muted = false;\n" +
				"  if (v.getAttribute('FermataAttached') === 'true') return;\n" +
				"  v.setAttribute('FermataAttached', 'true');\n" +
				"  v.style.objectFit = '" + scale + "';\n" + debug +
				"  if ((v.currentTime > 0) && !v.paused && !v.ended) {\n" +
				"    if (typeof fermataAdCheck === 'function') fermataAdCheck();\n" +
				"    if (!window.__fermataAdShowing) " + JS_EVENT + "(" + JS_CONTENT_PLAYING + ", null);\n" +
				"    " + JS_EVENT + "(" + JS_VIDEO_PLAYING + ", fermataCurrentVideoId() + '|' + " +
				"(fermataRecentLinkClick() ? '1' : '0') + '|' + fermataCurrentVideoTitle() + '|' + " +
				"fermataCurrentVideoAuthor() + '|' + v.currentSrc);\n" +
				"  }\n" +
				"  v.addEventListener('playing', function(e) {\n" +
				"    if (typeof fermataAdCheck === 'function') fermataAdCheck();\n" +
				"    if (!window.__fermataAdShowing) " + JS_EVENT + "(" + JS_CONTENT_PLAYING + ", null);\n" +
				"    " + JS_EVENT + "(" + JS_VIDEO_PLAYING + ", fermataCurrentVideoId() + '|' + " +
				"(fermataRecentLinkClick() ? '1' : '0') + '|' + fermataCurrentVideoTitle() + '|' + " +
				"fermataCurrentVideoAuthor() + '|' + v.currentSrc);\n" +
				"  });\n" +
				// Stuck at the very end with no 'ended' to follow: the last piece of the stream never
				// came (seen with the screen off). The element waits for it, and either YouTube's player
				// pauses it once its own clock says the video is over, or it just keeps waiting until the
				// stall gives up and plays a download instead. Left alone the song stops there (Repeat One
				// and the queue never hear of the end) and play only buffers on forever. So when a pause
				// or a wait for data comes in the last seconds and no 'ended' (or progress) follows within
				// 2 s, the app is told the video ended after all -- see YoutubeMediaEngine#stuckAtEnd().
				// YouTube's player can also end the video by itself: it puts it back to 0:00 under its
				// replay button (player state 0, ENDED) with no 'ended' at all, so a song in the
				// background just stopped there and play then only buffered. Whatever the position, that
				// state with the element not playing is the end too.
				"  var endCheck = function() {\n" +
				"    var t = v.currentTime, src = v.currentSrc, left = v.duration - t;\n" +
				"    if (v.ended || window.__fermataAdShowing) return;\n" +
				"    var nearEnd = isFinite(left) && (left <= 5);\n" +
				"    var gen = v.__fermataEndGen = (v.__fermataEndGen || 0) + 1;\n" +
				"    setTimeout(function() {\n" +
				"      if ((gen !== v.__fermataEndGen) || v.ended || (!v.paused && (v.readyState >= 3))) return;\n" +
				"      if (window.__fermataAdShowing) { " + JS_EVENT + "(" + JS_AUDIO_TRACE + ", 'end check: an ad is showing'); return; }\n" +
				"      var ps = -1, endScreen = false;\n" +
				"      try {\n" +
				"        var p = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');\n" +
				"        if (p && (typeof p.getPlayerState === 'function')) ps = p.getPlayerState();\n" +
				// YouTube's replay screen, whatever state the player API reports.
				"        endScreen = !!(p && p.classList && p.classList.contains('ended-mode'));\n" +
				"      } catch (x) {}\n" +
				"      if ((ps === 0) || endScreen) { " + JS_EVENT + "(" + JS_VIDEO_ENDED + ", 'stuck:state' + (endScreen ? ' end screen' : '')); return; }\n" +
				// Why it stays put: in the Diagnostic log (YT media), for a song that stopped where it should not have.
				"      " + JS_EVENT + "(" + JS_AUDIO_TRACE + ", 'end check: not the end, ps=' + ps + ' t=' + v.currentTime.toFixed(1) + '/' +\n" +
				"        (isFinite(v.duration) ? v.duration.toFixed(0) : '?') + ' paused=' + v.paused + ' ready=' + v.readyState +\n" +
				"        ' lastSecondsAgo=' + (v.__fermataNearEndAt ? Math.round((Date.now() - v.__fermataNearEndAt) / 1000) + 's' : 'never') +\n" +
				"        ' sameVideo=' + (fermataCurrentVideoId() === v.__fermataNearEndId));\n" +
				// Put back to the start by YouTube's player in other states too (the end screen, a video it cued up): the
				// song was in its last seconds a moment ago and now sits near 0:00, not playing.
				"      if (!nearEnd) {\n" +
				// The same video (not a new song the app loaded, which has another id and is not paused at the start), or one
				// YouTube cued up by itself (state 5).
				"        var same = fermataCurrentVideoId() === v.__fermataNearEndId;\n" +
				"        if ((Date.now() - (v.__fermataNearEndAt || 0) < 10000) && (v.currentTime < 2) && (same || (ps === 5))) " +
				JS_EVENT + "(" + JS_VIDEO_ENDED + ", 'stuck:reset ps=' + ps);\n" +
				"        return;\n" +
				"      }\n" +
				"      if ((v.currentSrc !== src) || (Math.abs(v.currentTime - t) > 0.5)) return;\n" +
				"      if (v.duration - v.currentTime <= 1.5) " + JS_EVENT + "(" + JS_VIDEO_ENDED + ", 'stuck:time');\n" +
				"    }, 2000);\n" +
				"  };\n" +
				// When the song was last seen in its last 5 s (see endCheck: a pause right after, back at 0:00, is its end).
				// Never an ad's last seconds (Oct 29: a 6 s ad ended, the song started at 0:00 and was taken for its end):
				// not while an ad shows (the app's flag or the player's own ad classes), nor for anything under 30 s.
				"  v.addEventListener('timeupdate', function() {\n" +
				"    var l = v.duration - v.currentTime;\n" +
				"    var mp = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');\n" +
				"    var ad = window.__fermataAdShowing || (mp && mp.classList && (mp.classList.contains('ad-showing') ||" +
				" mp.classList.contains('ad-interrupting')));\n" +
				"    if (!ad && (v.duration >= 30) && isFinite(l) && (l >= 0) && (l <= 5) && !v.paused) {\n" +
				"      v.__fermataNearEndAt = Date.now();\n" +
				"      v.__fermataNearEndId = fermataCurrentVideoId();\n" +
				"    }\n" +
				"  });\n" +
				"  v.addEventListener('pause', function(e) {\n" +
				"    " + JS_EVENT + "(" + JS_VIDEO_PAUSED + ", v.currentSrc);\n" +
				"    endCheck();\n" +
				"  });\n" +
				// Buffering: stalled for data. Resolved by the next 'playing' -- see
				// YoutubeMediaEngine#waiting(), which tells a long stall (the network) apart.
				"  v.addEventListener('waiting', function(e) {\n" +
				// The sound warm-up's own seek back to the start (youtube_fade.js) is not buffering: reporting it made the app
				// show the spinner and publish the song's metadata and cover again on every song.
				"    if (Date.now() - (v.__fermataWarmSeekAt || 0) < 1500) return;\n" +
				"    " + JS_EVENT + "(" + JS_VIDEO_WAITING +
				", (window.__fermataPageHidden && window.__fermataPageHidden()) ? 'hidden' : 'shown');\n" +
				"    endCheck();\n" +
				"  });\n" +
				// Deliberately NOT a plain v.addEventListener('ended', ...) here -- see the
				// document-level capture-phase listener below, which replaces it.
				"}\n" +
				"function findVideo() {\n" +
				"  var video = document.querySelectorAll('video');" +
				"  video.forEach(attachVideoListeners);\n" +
				"   setTimeout(findVideo, 1000);\n" +
				"}\n" +
				"findVideo();\n" +
				traceMediaJs() +
				interceptEndedJs() +
				interceptNativeSkipButtonsJs() +
				interceptLinkClicksJs() +
				interceptUserNavigationJs() +
				hideFullscreenControlsJs());
	}

	/**
	 * YouTube's own "ended" handling (whatever picks and loads its own "up next" video once
	 * playback finishes) is wired to the SAME native {@code <video>} "ended" event the app listens
	 * for (see {@code attachVideoListeners()} above) -- and since that native handling is attached
	 * directly on the element (well before the app's own JS gets a chance to run), a plain
	 * {@code v.addEventListener('ended', ...)} here would always lose that race: YouTube's own
	 * transition is already underway by the time the app's JS-to-Java bridge round-trip gets a
	 * chance to act on Repeat One/queue-driven next (see {@code YoutubeMediaEngine#ended()}), so
	 * whatever plays next ends up being whatever YouTube's own pick was, not what the app decided.
	 * <p>
	 * The capture phase runs before the target/bubble phase regardless of listener registration
	 * order -- {@code document}-level, capture=true always sees the event first -- so intercepting
	 * it here and calling {@code stopImmediatePropagation()} prevents YouTube's own handling (and
	 * the plain listener above) from ever running at all, leaving the app's own {@code JS_VIDEO_ENDED}
	 * bridge call as the only thing that reacts to a video actually ending. Added once per page
	 * (idempotent guard) rather than per-video, since {@code document} itself doesn't get recreated
	 * between videos the way the player/video element does.
	 */
	/**
	 * For the Diagnostic log: what the page's video element does in the 8 seconds after the app
	 * switches the video (see {@link #loadVideo}), when a stutter would be heard: its events with the
	 * time and volume, the playback time jumping back (a start heard twice) and gaps in its progress
	 * with no 'waiting' (a stall). Silent the rest of the time.
	 */
	private static String traceMediaJs() {
		return "if (!window.__fermataTracer) {\n" +
				"  window.__fermataTracer = true;\n" +
				// A page that has just loaded (the first song after the app starts, a song started on the page) is traced too,
				// not only a switch in the player: its first start is where a stutter was heard after an app start.
				"  window.__fermataTraceUntil = Math.max(window.__fermataTraceUntil || 0, Date.now() + 15000);\n" +
				"  var trLastT = -1, trLastWall = 0, trPlayT = -1, trPlayWall = 0, trStatsGen = 0;\n" +
				"  var trace = function(msg) {\n" +
				"    if (Date.now() < (window.__fermataTraceUntil || 0)) " + JS_EVENT + "(" + JS_AUDIO_TRACE +
				", msg);\n" +
				"  };\n" +
				// For the other scripts (youtube_fade.js: how evenly a new song's fade-in ran).
				"  window.__fermataTrace = trace;\n" +
				"  ['playing', 'waiting', 'stalled', 'loadstart', 'emptied', 'seeking', 'pause', 'play'].forEach(function(n) {\n" +
				"    document.addEventListener(n, function(e) {\n" +
				"      var v = e.target;\n" +
				"      if (!v || (v.tagName !== 'VIDEO')) return;\n" +
				"      if ((n === 'seeking') || (n === 'loadstart') || (n === 'emptied')) { trLastT = -1; trPlayT = -1; }\n" +
				"      var fade = '';\n" +
				"      if (n === 'playing') {\n" +
				"        trPlayT = v.currentTime; trPlayWall = Date.now();\n" +
				// The song's clock in its first 1.5 s, one line: how far it moved in each 100 ms of wall time. A clean start reads
				// 100s all along; a stall reads 0 (or a small number) and the catch-up after it a big one (a skip). The fade's own
				// trace (biggest step) and the clock 1 s in only showed that something happened, not when.
				"        (function(pv) { var last = pv.currentTime, lw = performance.now(), n = 0, out = [];\n" +
				"          var iv = setInterval(function() {\n" +
				"            var now = performance.now(), t = pv.currentTime;\n" +
				"            out.push(Math.round((t - last) * 1000) + (Math.abs(now - lw - 100) > 30 ? '@' + Math.round(now - lw) : ''));\n" +
				"            last = t; lw = now;\n" +
				"            if ((++n >= 15) || pv.paused) { clearInterval(iv); trace('start clock per 100 ms: ' + out.join(' ') +" +
				" ' (t=' + t.toFixed(2) + ')'); }\n" +
				"          }, 100); })(v);\n" +
				// A start that took long (seconds of buffering) is still traced for its first seconds of sound.
				"        if (Date.now() < (window.__fermataTraceUntil || 0)) window.__fermataTraceUntil = " +
				"Math.max(window.__fermataTraceUntil, Date.now() + 5000);\n" +
				"        try {\n" +
				"          var eq = window.FermataEqualizer, g = eq && eq.fadeParam && eq.fadeParam(v);\n" +
				"          fade = ' fade=' + (g ? 'gain' : 'element');\n" +
				// The effects path: its output buffers, and whether the output ran dry (an underrun is
				// heard as a crackle or a gap) in the first 2.5 s, which the times above can't show.
				"          if (g && eq.audioInfo) {\n" +
				"            fade += ' ' + eq.audioInfo(v);\n" +
				"            var s0 = eq.playoutStats ? eq.playoutStats() : null, gen = ++trStatsGen;\n" +
				"            if (!s0) fade += ' underruns=n/a';\n" +
				"            else setTimeout(function() {\n" +
				"              var s1 = eq.playoutStats();\n" +
				"              if (s1 && (gen === trStatsGen)) trace('output in the first 2.5 s: underruns=' + " +
				"(s1.n - s0.n) + ' missing=' + (s1.d - s0.d).toFixed(3) + ' played=' + (s1.t - s0.t).toFixed(3));\n" +
				"            }, 2500);\n" +
				"          }\n" +
				"        } catch (x) {}\n" +
				"      }\n" +
				// A seek is written too, with where it went: one at a song's start is heard as a stutter.
				"      trace(n + ' t=' + v.currentTime.toFixed(2) + ' vol=' + v.volume.toFixed(2) + " +
				"' ready=' + v.readyState + fade);\n" +
				"    }, true);\n" +
				"  });\n" +
				"  document.addEventListener('timeupdate', function(e) {\n" +
				"    var v = e.target;\n" +
				"    if (!v || (v.tagName !== 'VIDEO') || v.paused) return;\n" +
				"    var now = Date.now(), t = v.currentTime;\n" +
				"    if ((trLastT >= 0) && (t < trLastT - 0.25)) trace('time back ' + trLastT.toFixed(2) + ' -> ' + t.toFixed(2));\n" +
				"    if ((trLastT >= 0) && trLastWall && (now - trLastWall > 400)) trace('no progress for ' + " +
				"(now - trLastWall) + 'ms at t=' + t.toFixed(2));\n" +

				"    trLastT = t;\n" +
				"    trLastWall = now;\n" +
				"  }, true);\n" +
				"}\n";
	}

	private String interceptEndedJs() {
		return "if (!window.__fermataEndedInterceptor) {\n" +
				"  window.__fermataEndedInterceptor = true;\n" +
				"  document.addEventListener('ended', function(e) {\n" +
				"    if (e.target && (e.target.tagName === 'VIDEO')) {\n" +
				"      e.stopImmediatePropagation();\n" +
				// A real 'ended': the stuck-at-the-end check (endCheck in attachListeners()) stands down.
				"      e.target.__fermataEndGen = (e.target.__fermataEndGen || 0) + 1;\n" +
				// Ended well before the song's length (YouTube's player still knows it when the stream was cut short, seen
				// signed out: "ended" ~30 s into a 3 min song): reported as early, so the app resumes it there (endedEarly).
				"      var ev = e.target, et = ev.currentTime, ed = ev.duration, pd = 0;\n" +
				"      try { var ep = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');\n" +
				"        if (ep && ep.getDuration) pd = ep.getDuration(); } catch (x) {}\n" +
				"      var len = (pd > 0) ? pd : ed;\n" +
				"      var ead = ep && ep.classList && (ep.classList.contains('ad-showing') || ep.classList.contains('ad-interrupting'));\n" +
				"      var early = !window.__fermataAdShowing && !ead && isFinite(len) && (len > 30) && (et < len - 10);\n" +
				"      " + JS_EVENT + "(" + JS_VIDEO_ENDED + ", early ? ('early:' + et.toFixed(1) + '/' + len.toFixed(1)) : null);\n" +
				"    }\n" +
				"  }, true);\n" +
				"}\n";
	}

	/**
	 * Same capture-phase-wins-the-race trick as {@link #interceptEndedJs()}, for a different
	 * problem: a direct tap on YouTube's own on-screen prev/next button (the desktop-style HTML5
	 * player's {@code .ytp-next-button}/{@code .ytp-prev-button}, and the mobile overlay's {@code
	 * button.player-middle-controls-prev-next-button} pair that {@link #prevNextByClick} also
	 * targets) never reaches the app's Java layer at all -- it's YouTube's own click handler, on
	 * YouTube's own button, driving YouTube's own page-internal navigation, with no app involvement
	 * to fix on the Java side no matter what {@code YoutubeMediaEngine} does. Intercepting the click
	 * in the capture phase and routing it to {@code JS_SKIP_PREV_NEXT} instead (see {@code
	 * YoutubeMediaEngine#skipRequested}) makes a tap on YouTube's own buttons behave exactly like a
	 * tap on the app's own control panel next/prev buttons -- both end up going through the app's
	 * queue-aware Favorites/Playlist navigation instead of YouTube's own pick.
	 */
	private String interceptNativeSkipButtonsJs() {
		return "if (!window.__fermataSkipInterceptor) {\n" +
				"  window.__fermataSkipInterceptor = true;\n" +
				"  document.addEventListener('click', function(e) {\n" +
				"    if (window.__fermataSyntheticClick) {\n" +
				"      window.__fermataSyntheticClick = false;\n" +
				"      return;\n" +
				"    }\n" +
				"    var t = (e.target && e.target.closest) ? e.target.closest(" +
				"'.ytp-next-button, .ytp-prev-button, " +
				"button.player-middle-controls-prev-next-button') : null;\n" +
				"    if (!t) return;\n" +
				"    var next;\n" +
				"    if (t.classList.contains('ytp-next-button')) next = true;\n" +
				"    else if (t.classList.contains('ytp-prev-button')) next = false;\n" +
				"    else {\n" +
				"      var buttons = document.querySelectorAll(" +
				"'button.player-middle-controls-prev-next-button');\n" +
				"      next = Array.prototype.indexOf.call(buttons, t) === 1;\n" +
				"    }\n" +
				"    e.stopImmediatePropagation();\n" +
				"    e.preventDefault();\n" +
				"    " + JS_EVENT + "(" + JS_SKIP_PREV_NEXT + ", next ? '1' : '0');\n" +
				"  }, true);\n" +
				"}\n";
	}

	/**
	 * Records the time of the last click on a link ({@code <a>}, or something inside one -- every
	 * "tap another video" gesture on a YouTube page, thumbnail/title/related-video-card alike, is a
	 * link to another watch page; player controls like play/pause, seek and volume are not) so
	 * {@code attachVideoListeners()}'s {@code JS_VIDEO_PLAYING} payload can tell
	 * {@link me.aap.fermata.addon.web.yt.YoutubeMediaEngine#playing} whether a video change was a
	 * real user tap rather than YouTube's own autonav. Passive -- doesn't touch propagation/default
	 * at all -- so it can't interfere with {@link #interceptNativeSkipButtonsJs()} or anything else
	 * that also listens for the same click.
	 */
	private String interceptLinkClicksJs() {
		return "if (!window.__fermataClickTracker) {\n" +
				"  window.__fermataClickTracker = true;\n" +
				"  document.addEventListener('click', function(e) {\n" +
				// The app's own queue-driven navigation clicks a link it injected itself (see
				// navigateToVideoJs()) -- recording that as a user tap would make
				// YoutubeMediaEngine#playing() mistake the app's own queue move for the user
				// deliberately picking a different video and drop the queue on the spot.
				"    if (window.__fermataSuppressLinkClick) return;\n" +
				"    var a = (e.target && e.target.closest) ? e.target.closest('a') : null;\n" +
				"    if (a) {\n" +
				"      window.__fermataLastLinkClickTime = Date.now();\n" +
				"      if (a.href) fermataUserPicked(a.href);\n" +
				"    }\n" +
				"  }, true);\n" +
				"}\n";
	}

	/**
	 * Belt-and-braces companion to {@link #interceptLinkClicksJs()}: that listener only recognizes
	 * a tap on a real {@code <a>} element (or something inside one), which is how the watch page's
	 * classic related-video sidebar list navigates -- but not how YouTube's newer non-anchor video
	 * tiles do (e.g. the "lockup" grid renderers used on the home feed and search-results pages,
	 * reached via {@link #loadUrl}-driven navigation from this app's own "home"/search toolbar
	 * buttons rather than a tap within the page): those drive navigation entirely through their own
	 * click handler and the History API, with no {@code <a>} anywhere in the DOM, so a tap there
	 * never sets {@code __fermataLastLinkClickTime} and {@code YoutubeMediaEngine#playing()}'s
	 * "unexpected transition" handling ends up mistaking the tapped video for YouTube's own autonav,
	 * pulling a still-active Favorites/Playlist queue's own next item back in instead of what was
	 * actually tapped.
	 * <p>
	 * The standard Navigation API's {@code userInitiated} flag sidesteps guessing at YouTube's
	 * ever-changing tile markup entirely: it's true for any navigation the browser itself attributes
	 * to a real user gesture (a click anywhere, a form submit, back/forward), false for anything
	 * programmatic such as YouTube's own autonav -- exactly the distinction {@code
	 * fermataRecentLinkClick()} needs, from the browser instead of inferred from a selector.
	 * Feature-detected and purely additive: on a WebView build without the Navigation API this is a
	 * no-op and the click listener above is all there is.
	 */
	private String interceptUserNavigationJs() {
		return "if (!window.__fermataNavInterceptor && window.navigation && " +
				"typeof navigation.addEventListener === 'function') {\n" +
				"  window.__fermataNavInterceptor = true;\n" +
				"  navigation.addEventListener('navigate', function(e) {\n" +
				// Same exclusion as interceptLinkClicksJs() above -- see there.
				"    if (window.__fermataSuppressLinkClick) return;\n" +
				"    if (e.userInitiated) {\n" +
				"      window.__fermataLastLinkClickTime = Date.now();\n" +
				"      if (e.destination && e.destination.url) fermataUserPicked(e.destination.url);\n" +
				"    }\n" +
				"  });\n" +
				"}\n";
	}

	/**
	 * In fullscreen the app draws its own YouTube-like controls over the video (title, previous /
	 * play-pause / next, double tap seek; see {@code VideoControlsOverlay}), which also keeps taps
	 * away from the page. The page's own player controls still show up by themselves now and then
	 * (at the start, on pause), under the app's: hidden while the page is fullscreen, mobile and
	 * desktop player alike. Captions are left alone. Outside fullscreen the page is as it was.
	 */
	private String hideFullscreenControlsJs() {
		return """
				(function() {
				  if (document.getElementById('__fermataFsControlsCss')) return;
				  var hidden = ['#player-control-overlay', '.player-controls-background',
				    '.player-controls-top', '.player-controls-middle', '.player-controls-bottom',
				    'ytm-custom-control', '[class*="fullscreen-action-menu"]',
				    '[class*="fullscreen-watch-next"]', '[class*="fullscreen-engagement"]',
				    '.ytp-chrome-top', '.ytp-chrome-bottom', '.ytp-gradient-top', '.ytp-gradient-bottom',
				    '.ytp-large-play-button', '.ytp-pause-overlay', '.ytp-doubletap-ui-legacy',
				    '.ytp-fullscreen-grid', '.ytp-ce-element'];
				  var st = document.createElement('style');
				  st.id = '__fermataFsControlsCss';
				  st.textContent = hidden.map(function(s) { return ':fullscreen ' + s; }).join(', ') +
				    ' { display: none !important; }';
				  (document.head || document.documentElement).appendChild(st);
				})();
				""";
	}

	/**
	 * Long-pressing a video (a thumbnail, a title, a related-video card) opens the app's own
	 * Play now / Play next / Add to Up next menu instead of the WebView's link preview -- the one way
	 * to queue a video straight off the page (see {@code YoutubeFragment#onVideoLongPressed}).
	 * Chromium turns a long press into a {@code contextmenu} event; cancelling it suppresses the
	 * browser's own handling. Anything that isn't a link to a video is left alone.
	 */
	private void interceptVideoLongPress() {
		evaluateJavascript("""
				(function() {
				  if (window.__fermataLongPress) return;
				  window.__fermataLongPress = true;
				  function videoId(u) {
				    try {
				      var url = new URL(u, location.href);
				      if (url.pathname === '/watch') return url.searchParams.get('v') || '';
				      var m = url.pathname.match(/^\\/(shorts|live)\\/([A-Za-z0-9_-]+)/);
				      return m ? m[2] : '';
				    } catch (e) { return ''; }
				  }
				  function title(a) {
				    try {
				      var t = a.getAttribute('aria-label') || a.getAttribute('title') || '';
				      if (!t) {
				        var c = a.closest('ytm-video-with-context-renderer, ytm-compact-video-renderer, ' +
				          'ytm-media-item, ytm-rich-item-renderer, ytm-video-card-renderer, ' +
				          'ytm-playlist-panel-video-renderer') || a;
				        var h = c.querySelector('h3, h4, .media-item-headline, .compact-media-item-headline');
				        t = h ? h.textContent : '';
				      }
				      return t.replace(/\\s+/g, ' ').trim();
				    } catch (e) { return ''; }
				  }
				  document.addEventListener('contextmenu', function(e) {
				    var a = (e.target && e.target.closest) ? e.target.closest('a[href]') : null;
				    var id = a ? videoId(a.href) : '';
				    if (!id) return;
				    e.preventDefault();
				    e.stopPropagation();
				    %s(%d, id + '|' + encodeURIComponent(title(a)));
				  }, true);
				})();
				""".formatted(JS_EVENT, JS_VIDEO_LONG_PRESS), null);
	}

	/**
	 * YouTube's own "Play next in queue"/"Add to queue" (the ⋮ menu of a video on the page) fills a
	 * queue that lives only inside the page: it played next, but the app -- and so the Music tab's
	 * queue -- never knew about it. Those two items are taken over instead: the video the menu was
	 * opened for goes into the app's queue (see {@code YoutubeMediaEngine#videoQueueRequested}),
	 * and the page's own is left alone. Which video that is comes from the tile whose ⋮ button was
	 * tapped last, or the page's own video for the watch page's menu.
	 */
	private void interceptQueueMenu() {
		evaluateJavascript("""
				(function() {
				  if (window.__fermataQueueMenu) return;
				  window.__fermataQueueMenu = true;
				  var menuVideo = null;
				  var ITEMS = 'ytm-menu-service-item-renderer, ytm-menu-navigation-item-renderer, ' +
				    'ytm-menu-item, [role=menuitem], .menu-item, yt-list-item-view-model, ' +
				    'ytm-bottom-sheet-renderer button, .bottom-sheet-media-menu-item';
				  var TILES = 'ytm-video-with-context-renderer, ytm-compact-video-renderer, ytm-media-item, ' +
				    'ytm-rich-item-renderer, ytm-video-card-renderer, ytm-playlist-panel-video-renderer, ' +
				    'ytm-reel-item-renderer, ytm-shorts-lockup-view-model, ytm-compact-radio-renderer, ' +
				    'ytm-playlist-video-renderer';
				  function videoId(u) {
				    try {
				      var url = new URL(u, location.href);
				      if (url.pathname === '/watch') return url.searchParams.get('v') || '';
				      var m = url.pathname.match(/^\\/(shorts|live)\\/([A-Za-z0-9_-]+)/);
				      return m ? m[2] : '';
				    } catch (e) { return ''; }
				  }
				  function tileVideo(tile) {
				    var links = tile.querySelectorAll('a[href]');
				    for (var i = 0; i < links.length; i++) {
				      var id = videoId(links[i].href);
				      if (!id) continue;
				      var h = tile.querySelector('h3, h4, .media-item-headline, .compact-media-item-headline');
				      var t = h ? h.textContent : (links[i].getAttribute('aria-label') || '');
				      return { id: id, title: t.replace(/\\s+/g, ' ').trim() };
				    }
				    return null;
				  }
				  // Which video a menu is about to open for: the tile of the ⋮ button just tapped.
				  document.addEventListener('click', function(e) {
				    var t = e.target;
				    if (!t || !t.closest || t.closest(ITEMS)) return; // Inside the menu itself.
				    var btn = t.closest('ytm-menu-renderer button, ytm-menu button, ' +
				      'button[aria-haspopup], button[aria-label*="menu" i], button[aria-label*="More" i]');
				    if (!btn) return;
				    var tile = btn.closest(TILES);
				    var v = tile ? tileVideo(tile) : null;
				    if (!v) {
				      var id = videoId(location.href);
				      v = id ? { id: id, title: document.title.replace(/ - YouTube$/, '') } : null;
				    }
				    menuVideo = v;
				  }, true);
				  function dismissMenu() {
				    var o = document.querySelector('.bottom-sheet-overlay, .c3-overlay, ' +
				      'tp-yt-iron-overlay-backdrop, ytm-bottom-sheet-renderer .overlay');
				    if (o) o.click();
				    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', keyCode: 27, bubbles: true }));
				  }
				  // On the click itself (a touch that only scrolls the menu never becomes one), in the
				  // capture phase, before the page's own handler can queue it in its page-only queue.
				  function onItem(e) {
				    var t = e.target;
				    if (!t || !t.closest || !menuVideo) return;
				    var item = t.closest(ITEMS);
				    if (!item) return;
				    var text = (item.textContent || '').toLowerCase();
				    if (text.indexOf('queue') < 0) return;
				    e.preventDefault();
				    e.stopPropagation();
				    e.stopImmediatePropagation();
				    var v = menuVideo;
				    menuVideo = null;
				    var how = (text.indexOf('next') >= 0) ? 'next' : 'end';
				    %s(%d, how + '|' + v.id + '|' + encodeURIComponent(v.title || ''));
				    dismissMenu();
				  }
				  document.addEventListener('click', onItem, true);
				})();
				""".formatted(JS_EVENT, JS_VIDEO_QUEUE), null);
	}

	private void injectSponsorBlock() {
		String script = YoutubeSponsorBlock.getScript(getContext(), getAddon().getPreferenceStore());
		if (!script.isEmpty()) evaluateJavascript(script, result -> configureSponsorBlock());
		else configureSponsorBlock();
	}

	private void configureSponsorBlock() {
		evaluateJavascript("if (window.FermataSponsorBlock) window.FermataSponsorBlock.configure(" +
				YoutubeSponsorBlock.getConfigJson(getAddon().getPreferenceStore()) + ");", null);
	}

	private void configureWarmup() {
		ensureEarlyFade();
		evaluateJavascript("if (window.FermataFade) window.FermataFade.configure({warmup: " + getAddon().startWarmup() + "});", null);
	}

	/**
	 * Starts fetching the caption track of {@code videoId} inside the page (see YoutubeAddon's MusicHooks#pageCaptions):
	 * from the player's own response, so only for the video it has. Evaluates to "started", "busy" (already fetching or
	 * fetched), "other" (not the page's video) or "none" (no usable track).
	 */
	static String pageCaptionsStartJs(String videoId, String lang, boolean allowGenerated) {
		return """
				(function(id, lang, auto, trans) {
				  var key = '__fermataCap_' + id;
				  var cur = window[key];
				  if (cur && (cur.state !== 'error')) return 'busy';
				  var p = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');
				  var pr = null;
				  try { pr = (p && p.getPlayerResponse) ? p.getPlayerResponse() : null; } catch (e) {}
				  if (!pr || !pr.videoDetails || (pr.videoDetails.videoId !== id)) {
				    var init = window.ytInitialPlayerResponse;
				    pr = (init && init.videoDetails && (init.videoDetails.videoId === id)) ? init : null;
				  }
				  if (!pr) return 'other';
				  var tr = (((pr.captions || {}).playerCaptionsTracklistRenderer || {}).captionTracks) || [];
				  if (!tr.length) return 'none';
				  var lc = function(t) { return (t.languageCode || '').toLowerCase(); };
				  var man = function(t) { return t.kind !== 'asr'; };
				  var pick = function(f) { for (var i = 0; i < tr.length; i++) if (f(tr[i])) return tr[i]; return null; };
				  var inLang = function(t) { return lc(t).indexOf(lang) === 0; };
				  var t = pick(function(t) { return man(t) && inLang(t); });
				  if (!t && auto) t = pick(inLang);
				  var tlang = '';
				  if (!t && trans) {
				    var src = pick(man) || (auto ? tr[0] : null);
				    if (src && src.isTranslatable) { t = src; tlang = '&tlang=' + encodeURIComponent(lang); }
				  }
				  if (!t) t = pick(function(t) { return man(t) && (lc(t).indexOf('en') === 0); });
				  if (!t && auto) t = pick(function(t) { return lc(t).indexOf('en') === 0; });
				  if (!t) t = pick(man);
				  if (!t && auto) t = tr[0];
				  if (!t || !t.baseUrl) return 'none';
				  var url = t.baseUrl.replace(/[&?]fmt=[^&]*/g, '') + tlang + '&fmt=json3';
				  window[key] = {state: 'loading'};
				  fetch(url, {credentials: 'include'}).then(function(r) { return r.text(); }).then(function(tx) {
				    window[key] = {state: 'done', body: tx, lang: tlang ? lang : (t.languageCode || ''), asr: (t.kind === 'asr') ? '1' : '0'};
				  }).catch(function(e) { window[key] = {state: 'error', error: String(e)}; });
				  return 'started';
				})(%s, %s, %s, %s)""".formatted(org.json.JSONObject.quote(videoId), org.json.JSONObject.quote(lang),
				allowGenerated ? "true" : "false",
				me.aap.fermata.ui.activity.MainActivityPrefs.get().getBooleanPref(
						me.aap.fermata.ui.activity.MainActivityPrefs.CAPTIONS_TRANSLATE_MISSING) ? "true" : "false");
	}

	/** What {@link #pageCaptionsStartJs} came to: the state object (taken once it is done), or null. */
	static String pageCaptionsResultJs(String videoId) {
		return """
				(function(id) {
				  var key = '__fermataCap_' + id;
				  var v = window[key];
				  if (!v) return null;
				  if (v.state !== 'loading') delete window[key];
				  return v;
				})(%s)""".formatted(org.json.JSONObject.quote(videoId));
	}

	private void injectFade() {
		String script = YoutubeFadeScript.getScript(getContext());
		if (script.isEmpty()) return;
		evaluateJavascript(script, result -> evaluateJavascript(fadeConfigJs(), null));
	}

	private void injectEqualizer() {
		String script = YoutubeEqualizerScript.getScript(getContext());
		if (!script.isEmpty()) evaluateJavascript(script, result -> configureEqualizer());
	}

	void configureEqualizer() {
		evaluateJavascript("if (window.FermataEqualizer) window.FermataEqualizer.configure(" +
				YoutubeEqualizerScript.getConfigJson(getAddon()) + ");", null);
	}

	/**
	 * Keeps YouTube's own top bar and bottom bar where they are instead of sliding them away as the
	 * page scrolls: the app's own bars already make way for the page (see ScrollBarsController), and
	 * both sets sliding at once read as the bars animating twice.
	 */
	private void pinPageBars() {
		evaluateJavascript("""
				(function() {
				  if (document.getElementById('fermata-pin-bars')) return;
				  var s = document.createElement('style');
				  s.id = 'fermata-pin-bars';
				  s.textContent = 'ytm-mobile-topbar-renderer,ytm-mobile-topbar-renderer header,' +
				    '.mobile-topbar-header,header.mobile-topbar-header,ytm-pivot-bar-renderer,' +
				    '.pivot-bar-renderer{transform:none !important;transition:none !important}';
				  (document.head || document.documentElement).appendChild(s);
				})();
				""", null);
	}

	/**
	 * A function that runs {@code fn} soon after it is called, at most about 3 times a second: for observers of the whole page,
	 * which are called hundreds of times while YouTube builds a page or starts a video (just when the sound must not stutter) and
	 * look the whole document over each time.
	 */
	private static String calmJs(String fn) {
		return "(function() { var due = 0; return function() {\n" +
				"    if (due) return;\n" +
				"    due = setTimeout(function() { due = 0; " + fn + "(); }, 300);\n" +
				"  }; })()";
	}

	/**
	 * Hides YouTube's app promos, and answers its "Video paused. Continue watching?" prompt
	 * ({@code ytm-you-there-renderer}). That prompt used to be only hidden: YouTube paused the video
	 * under it (in the background, after a while with no touch on the page; a pause the app then
	 * mistook for a window too small) and nobody could see the question. Its button is pressed now,
	 * which plays on, and {@code _lact} (the page's "last activity" clock that decides when to ask)
	 * is kept fresh so it is asked less. Each prompt is logged (YT media you-there).
	 */
	private void hideAppPromoBanners() {
		loadUrl("javascript:\n" +
				"function fermataHideBanners() {\n" +
				"  ['ytm-mealbar-promo-renderer', 'ytm-app-promo-renderer', 'ytm-you-there-renderer']" +
				".forEach(function(t) {\n" +
				"    document.querySelectorAll(t).forEach(function(el) { el.style.display = 'none'; });\n" +
				"  });\n" +
				"  document.querySelectorAll('ytm-you-there-renderer').forEach(function(el) {\n" +
				"    if (el.__fermataAnswered) return;\n" +
				"    var b = el.querySelector('button');\n" +
				"    if (!b) return;\n" +
				"    el.__fermataAnswered = true;\n" +
				"    var v = document.querySelector('video');\n" +
				"    " + JS_EVENT + "(" + JS_AUDIO_TRACE + ", 'you-there prompt answered: ' + " +
				"(el.textContent || '').replace(/\\s+/g, ' ').trim().substring(0, 60) + " +
				"(v ? ' paused=' + v.paused + ' t=' + v.currentTime.toFixed(1) : ''));\n" +
				"    b.click();\n" +
				"  });\n" +
				"}\n" +
				"fermataHideBanners();\n" +
				"if (!window.__fermataBannerObserver) {\n" +
				"  window.__fermataBannerObserver = new MutationObserver(" + calmJs("fermataHideBanners") + ");\n" +
				"  window.__fermataBannerObserver.observe(document.body, {childList: true, subtree: true});\n" +
				"}\n" +
				"if (!window.__fermataLact) {\n" +
				"  window.__fermataLact = setInterval(function() {\n" +
				"    if (typeof window._lact === 'number') window._lact = Date.now();\n" +
				"  }, 60000);\n" +
				"}");
	}

	/**
	 * Watches for YouTube's own {@code .ad-showing} marker class and reacts to it entirely
	 * client-side (mute + seek-to-end, in the same synchronous MutationObserver callback), instead
	 * of the previous approach of reacting to it inside {@code YoutubeMediaEngine#playing()} --
	 * that only ran once a native "playing" DOM event had already round-tripped through the JS
	 * bridge to Java and back as a new {@code loadUrl()} call, which was long enough for a beat of
	 * ad audio to be audible before the skip took effect. Fires {@link
	 * me.aap.fermata.addon.web.yt.YoutubeJsInterface#JS_AD_SHOWING}/{@code JS_AD_ENDED} purely so
	 * the app can show/hide a loading overlay over the skip; the mute/seek itself never waits on Java.
	 * <p>
	 * Always (re)attaches -- the observer itself is idempotent ({@code window.__fermataAdObserver}
	 * guard) and the actual mute/skip action is separately gated by {@code
	 * window.__fermataAdSkipEnabled}, refreshed on every call -- so this doubles as the live handler
	 * for the "Try to skip advertising" preference changing while already on the page (see {@link
	 * #onPreferenceChanged}), matching {@link #injectSponsorBlock()}'s reconfigure-in-place pattern.
	 */
	private void attachAdObserver() {
		// Logged only in debug builds -- see BuildConfig.D use elsewhere in this file -- since
		// FermataChromeClient#onConsoleMessage() forwards every page console.log to logcat
		// unconditionally, and this fires on every ad boundary. Diagnostic aid for confirming
		// whether AD_SELECTOR below is still matching what the current YouTube page actually uses,
		// without needing a full rebuild to add print statements.
		String debugLog = BuildConfig.D ?
				"  console.log('Fermata ad state changed: showing=' + showing + ', bodyClass=' + " +
						"document.body.className);\n" : "";
		loadUrl("javascript:\n" +
				// Not just '.ad-showing': YouTube's ad markup/class names have shifted before and
				// aren't a documented API, so checking a few known variants (rather than just the one
				// this was originally written against) hedges a little against silently detecting
				// nothing on a page version where that particular class no longer applies. The
				// wildcard attribute selector catches any element under YouTube's own "ytp-ad-*"
				// naming convention for ad-related player UI (skip button, ad text/countdown, etc.),
				// which is more likely to survive markup changes than any single exact class name.
				"var AD_SELECTOR = '.ad-showing, .ad-interrupting, .ytp-ad-player-overlay, " +
				"[class*=\"ytp-ad-\"]';\n" +
				// The wildcard above is broad enough that a false match (some ad-related node the
				// page keeps in the DOM, just hidden, even outside an actual ad) would be far worse
				// than a false miss -- it would mute every video permanently instead of just failing
				// to skip one ad -- so require an actual match to be genuinely rendered, not merely
				// present in the DOM.
				"function fermataIsVisible(el) {\n" +
				"  return !!(el.offsetWidth || el.offsetHeight || el.getClientRects().length);\n" +
				"}\n" +
				"function fermataAdCheck() {\n" +
				"  var showing = Array.prototype.some.call(" +
				"document.querySelectorAll(AD_SELECTOR), fermataIsVisible);\n" +
				"  var changed = showing !== window.__fermataAdShowing;\n" +
				"  window.__fermataAdShowing = showing;\n" +
				"  if (changed) {\n" + debugLog +
				"  }\n" +
				"  if (!window.__fermataAdSkipEnabled) return;\n" +
				// querySelectorAll (not just the first video element) in case the ad and the real
				// content are ever two separate <video> elements rather than one reused element.
				"  var videos = document.querySelectorAll('video');\n" +
				"  if (showing) {\n" +
				// Re-applied on every check while still showing, not just on the false->true
				// transition -- a multi-ad pod (2-3 ads back to back) can keep this marker present
				// continuously across all of them, so only reacting to the transition would mute/skip
				// the first ad and then silently let the rest of the pod play through untouched. The
				// per-video __fermataAdActive flag makes sure the original (pre-ad) muted state is
				// captured once per pod, not overwritten by our own mute on every repeat check.
				"    videos.forEach(function(v) {\n" +
				"      if (!v.__fermataAdActive) {\n" +
				"        v.__fermataAdMuted = !v.muted;\n" +
				"        v.__fermataAdActive = true;\n" +
				"      }\n" +
				"      v.muted = true;\n" +
				// Once per ad: this runs on every change of the page, and each seek changes the page again. (A live ad's length is
				// infinite, and seeking there throws.)
				"      if (isFinite(v.duration) && (v.duration > 0) && (v.currentTime < v.duration - 0.1)) v.currentTime = v.duration;\n" +
				"    });\n" +
				"    if (changed) " + JS_EVENT + "(" + JS_AD_SHOWING + ", null);\n" +
				"  } else {\n" +
				"    videos.forEach(function(v) {\n" +
				"      if (v.__fermataAdActive) {\n" +
				"        if (v.__fermataAdMuted) v.muted = false;\n" +
				"        v.__fermataAdMuted = false;\n" +
				"        v.__fermataAdActive = false;\n" +
				"      }\n" +
				"    });\n" +
				"    if (changed) " + JS_EVENT + "(" + JS_AD_ENDED + ", null);\n" +
				"  }\n" +
				"}\n" +
				"window.__fermataAdSkipEnabled = " + getAddon().skipAd() + ";\n" +
				"if (!window.__fermataAdObserver) {\n" +
				"  window.__fermataAdShowing = false;\n" +
				// At once for a change of the player, where an ad shows itself (it must be muted before it is heard); soon for the
				// rest of the page, whose every change (a feed filling in, a scroll) would have the whole document searched.
				"  var calmAdCheck = " + calmJs("fermataAdCheck") + ";\n" +
				"  window.__fermataAdObserver = new MutationObserver(function(l) {\n" +
				"    for (var i = 0; i < l.length; i++) {\n" +
				"      if (l[i].target.closest('#movie_player, .html5-video-player')) { fermataAdCheck(); return; }\n" +
				"    }\n" +
				"    calmAdCheck();\n" +
				"  });\n" +
				"  window.__fermataAdObserver.observe(document.body, " +
				"{childList: true, subtree: true, attributes: true, attributeFilter: ['class']});\n" +
				"  fermataAdCheck();\n" +
				"}");
	}

	/**
	 * YouTube's own "Autoplay" toggle (the countdown-to-next-video overlay near the end of playback)
	 * races the app's own {@code <video>} "ended" listener (see {@code attachListeners()}, whose
	 * JS_VIDEO_ENDED ultimately drives {@code YoutubeMediaEngine#ended()} -- Repeat One and
	 * queue-driven next/prev both act there) -- and reliably wins it: YouTube's transition to
	 * whatever video it auto-picked is already underway (its own listener on the same element,
	 * attached long before ours) by the time our JS-to-Java bridge round-trip gets a chance to
	 * react, so the app's own decision arrives too late to matter and the video that actually plays
	 * next is whatever YouTube's autoplay chose, not what the app asked for. Turning Autoplay off
	 * removes YouTube's side of that race entirely, leaving the app's own end-of-video handling as
	 * the only thing that acts once a video actually ends.
	 * <p>
	 * Re-applied on every DOM mutation (MutationObserver, idempotent guard, same pattern as {@link
	 * #hideAppPromoBanners()}/{@link #attachAdObserver()}) rather than once per page load -- the
	 * player (and this toggle) is rebuilt on every video transition, not just full navigations, so a
	 * one-shot check right after the page loads could miss a toggle that resets itself to "on" once
	 * the player for the *next* video spins up.
	 * <p>
	 * {@code .ytp-autonav-toggle-button} is YouTube's own HTML5 player control (the same
	 * {@code #movie_player}/{@code .html5-video-player} embed {@link #next()}/{@link
	 * #applyQualityPolicy(String)} already target elsewhere in this class, used across both the mobile
	 * and desktop-style watch pages) -- if a future YouTube markup change moves or renames it, this
	 * becomes a silent no-op rather than a crash, same as the ad-selector fallback in {@link
	 * #attachAdObserver()}; the debug log below is there to confirm whether it's still matching.
	 */
	private void disableAutoplay() {
		String debugLog = BuildConfig.D ?
				"  else if (btn) console.log('Fermata: Autoplay toggle found, checked=' + " +
						"btn.getAttribute('aria-checked'));\n" +
						"  else console.log('Fermata: Autoplay toggle not found');\n" : "";
		loadUrl("javascript:\n" +
				"function fermataDisableAutoplay() {\n" +
				"  var btn = document.querySelector('.ytp-autonav-toggle-button');\n" +
				"  if (btn && btn.getAttribute('aria-checked') === 'true') btn.click();\n" + debugLog +
				"}\n" +
				"fermataDisableAutoplay();\n" +
				"if (!window.__fermataAutoplayObserver) {\n" +
				"  window.__fermataAutoplayObserver = new MutationObserver(" + calmJs("fermataDisableAutoplay") + ");\n" +
				"  window.__fermataAutoplayObserver.observe(document.body, " +
				"{childList: true, subtree: true, attributes: true, attributeFilter: ['aria-checked']});\n" +
				"}");
	}

	/**
	 * Independent of (and more reliable than) the "Video previews" toggle in YouTube's own General
	 * settings (Home/Search feed rows silently autoplaying a muted preview clip as you scroll):
	 * that account-level preference doesn't survive being turned off (it isn't tied to this device
	 * or session, and toggling it back off after it re-enables itself is a known YouTube-side
	 * annoyance, not something this app's settings can reach). A feed preview video is also what was
	 * behind unwanted jumps straight into fullscreen playback -- {@link #requestFullScreen()} and
	 * the fullscreen-entry FAB both locate the "current" video with a bare
	 * {@code document.querySelector('video')}, which happily returns a feed preview's element if one
	 * happens to be playing, so killing every preview before that lookup ever runs removes the
	 * ambiguity rather than trying to special-case it there.
	 * <p>
	 * Real playback only ever happens on the watch/shorts pages, so anything under {@code <video>}
	 * found anywhere else is necessarily a feed preview: paused, muted and hidden immediately rather
	 * than matched against a preview-specific selector, since YouTube's own preview container
	 * class/element names are unstable across app versions (same reasoning as {@link
	 * #disableAutoplay()}'s comment on {@code .ytp-autonav-toggle-button}). Re-applied via
	 * MutationObserver (idempotent guard, same pattern as {@link #disableAutoplay()}) since feed
	 * rows mount/unmount their preview elements continuously while scrolling, not just once per page
	 * load.
	 */
	private void disableVideoPreviews() {
		loadUrl("javascript:\n" +
				"function fermataKillPreviewVideo(v) {\n" +
				"  var p = location.pathname;\n" +
				"  if (p.indexOf('/watch') === 0 || p.indexOf('/shorts') === 0) return;\n" +
				"  try {\n" +
				"    v.pause();\n" +
				"    v.muted = true;\n" +
				"    v.removeAttribute('autoplay');\n" +
				"    v.removeAttribute('src');\n" +
				"    v.style.display = 'none';\n" +
				"  } catch (e) {}\n" +
				"}\n" +
				// A live list, which costs nothing to look at when nothing changed in it (this runs on every change of the page).
				"var fermataVideos = document.getElementsByTagName('video');\n" +
				"function fermataScanForPreviewVideos() {\n" +
				"  for (var i = 0; i < fermataVideos.length; i++) fermataKillPreviewVideo(fermataVideos[i]);\n" +
				"}\n" +
				"fermataScanForPreviewVideos();\n" +
				"if (!window.__fermataPreviewObserver) {\n" +
				"  window.__fermataPreviewObserver = new MutationObserver(fermataScanForPreviewVideos);\n" +
				"  window.__fermataPreviewObserver.observe(document.body, " +
				"{childList: true, subtree: true});\n" +
				"}");
	}

	protected boolean requestFullScreen() {
		// document.querySelector('video') can come back null for a beat right after a refocus (the
		// same player DOM churn confirmed during the window-resize investigation -- YouTube can tear
		// down and recreate the <video> element on its own). A null v here used to throw
		// (`'webkitRequestFullscreen' in v` on null) and silently abort, with no fallback: this
		// method always returns true, so FermataChromeClient#enterFullScreen() never falls back to
		// its bare-FrameLayout custom view either. The result: onShowCustomView() never fires,
		// isFullScreen() stays false, and the fullscreen FAB/toggle looks like it does nothing, with
		// nothing to retry until the page is reloaded. Poll briefly for the element instead of
		// giving up on the first miss.
		//
		// 25 attempts * 200ms = up to 5s, not the original 5 * 200ms = 1s: a plain refocus blip is
		// quick, but returning to this tab after a while on a completely different one (e.g. the
		// app's own Playlists tab) can leave the page doing considerably more catching up -- WebView
		// rendering isn't paused while merely hidden (no explicit onPause()/pauseTimers() call), but
		// Chromium can still defer/throttle a hidden page's own work, so whatever churn the original
		// 1s budget was sized for a brief blip of can plausibly take noticeably longer here.
		// Android 17's WebView: a fullscreen the app asks for by itself is refused by the browser side ("not granted": it
		// wants a real touch on the page; only the page's own fullscreen button still worked). With the workaround on
		// (YoutubeAddon#fullscreenTap), a refusal makes the page wait for one tap and tell the app (JS_FULLSCREEN_TAP ->
		// tapForFullScreen), which gives it one on the video: the page asks again inside that tap's touchend and click, and
		// swallows the tap (capture phase on window), so YouTube's player never sees it. Once a refusal was seen
		// (fullScreenNeedsTap) the tap comes first, without the failed try. Refusals and the outcome are traced
		// (YT "media fullscreen").
		boolean tap = getAddon().fullscreenTap();
		loadUrl("javascript:(function() {\n" +
				"  var canTap = " + tap + ", tapFirst = " + (tap && fullScreenNeedsTap) + ";\n" +
				"  function trace(m) { try { " + JS_EVENT + "(" + JS_AUDIO_TRACE + ", 'fullscreen: ' + m); } catch (e) {} }\n" +
				"  function fsEl() { return document.fullscreenElement || document.webkitFullscreenElement; }\n" +
				"  function ask(v) {\n" +
				"    if ('webkitRequestFullscreen' in v) v.webkitRequestFullscreen();\n" +
				"    else if ('requestFullscreen' in v) v.requestFullscreen();\n" +
				"    else " + JS_EVENT + "(" + JS_ERR + ", 'Method requestFullscreen not found in ' + v);\n" +
				"  }\n" +
				"  function waitForTap(v) {\n" +
				"    window.__fermataFsTap = {until: Date.now() + 2000, asked: 0};\n" +
				"    var r = v.getBoundingClientRect(), w = window.innerWidth || 1, h = window.innerHeight || 1;\n" +
				"    var x = Math.min(0.95, Math.max(0.05, (r.left + r.width / 2) / w));\n" +
				"    var y = Math.min(0.95, Math.max(0.05, (r.top + r.height / 2) / h));\n" +
				"    " + JS_EVENT + "(" + YoutubeJsInterface.JS_FULLSCREEN_TAP + ", x.toFixed(3) + ',' + y.toFixed(3));\n" +
				"  }\n" +
				"  if (!window.__fermataFsHooks) {\n" +
				"    window.__fermataFsHooks = true;\n" +
				"    var onTouch = function(e) {\n" +
				"      var t = window.__fermataFsTap;\n" +
				"      if (!t) return;\n" +
				"      if (Date.now() > t.until) { window.__fermataFsTap = null; return; }\n" +
				"      e.stopImmediatePropagation();\n" +
				"      if ((e.type === 'click') && e.cancelable) e.preventDefault();\n" +
				"      if ((e.type === 'touchend') || (e.type === 'click')) {\n" +
				"        var v = document.querySelector('video');\n" +
				"        if (v && !fsEl()) { t.asked++; ask(v); }\n" +
				// The tap is over with its click (or shortly after its touchend, should no click follow).
				"        t.until = Math.min(t.until, Date.now() + ((e.type === 'click') ? 100 : 500));\n" +
				"      }\n" +
				"    };\n" +
				"    ['pointerdown', 'pointerup', 'touchstart', 'touchend', 'mousedown', 'mouseup', 'click'].forEach(function(n) {\n" +
				"      window.addEventListener(n, onTouch, {capture: true, passive: false});\n" +
				"    });\n" +
				"    ['fullscreenchange', 'webkitfullscreenchange'].forEach(function(n) { document.addEventListener(n, function() {\n" +
				"      var t = window.__fermataFsTap;\n" +
				"      if (fsEl() && t && t.asked) trace('entered with the tap');\n" +
				"    }); });\n" +
				"    ['fullscreenerror', 'webkitfullscreenerror'].forEach(function(n) { document.addEventListener(n, function() {\n" +
				"      var f = window.__fermataFsRefused;\n" +
				"      if (f) f();\n" +
				"    }); });\n" +
				"  }\n" +
				"  function tryFullscreen(attempt) {\n" +
				"    var v = document.querySelector('video');\n" +
				"    if (v != null) {\n" +
				"      window.__fermataFsRefused = function() {\n" +
				"        var t = window.__fermataFsTap;\n" +
				"        if (t && (Date.now() > t.until + 1000)) t = window.__fermataFsTap = null;\n" +
				"        if (t && t.asked) { if (t.asked === 1) trace('refused with the tap too'); return; }\n" +
				"        if (t) return;\n" +
				"        trace('refused' + (canTap ? ', waiting for a tap' : ''));\n" +
				"        if (canTap) waitForTap(v);\n" +
				"      };\n" +
				"      if (tapFirst) waitForTap(v);\n" +
				"      else ask(v);\n" +
				"    } else if (attempt < 25) {\n" +
				"      setTimeout(function() { tryFullscreen(attempt + 1); }, 200);\n" +
				"    } else {\n" +
				"      " + JS_EVENT + "(" + JS_ERR + ", 'No video element found for requestFullscreen');\n" +
				"    }\n" +
				"  }\n" +
				"  tryFullscreen(0);\n" +
				"})();");
		return true;
	}

	/** A fullscreen request was refused in this process: the tap comes first from then on (see requestFullScreen()). */
	private static boolean fullScreenNeedsTap;
	private long lastFullScreenTap;

	/**
	 * The page waits for a tap to ask for fullscreen again (see requestFullScreen()): one touch on the video
	 * ({@code data} = "x,y", fractions of the page), which the page swallows. Not while the page is off screen or already
	 * fullscreen, and at most one a second: the page is then told to stop waiting, or it would swallow the user's own touch.
	 */
	void tapForFullScreen(@Nullable String data) {
		fullScreenNeedsTap = true;
		long now = android.os.SystemClock.uptimeMillis();
		FermataChromeClient chrome = getWebChromeClient();
		if (((now - lastFullScreenTap) < 1000) || !isShown() || (getWidth() == 0) || (getHeight() == 0) ||
				((chrome != null) && chrome.isFullScreen())) {
			evaluateJavascript("window.__fermataFsTap = null;", null);
			return;
		}
		lastFullScreenTap = now;
		float fx = 0.5f, fy = 0.5f;
		try {
			String[] xy = (data == null) ? new String[0] : data.split(",");
			if (xy.length == 2) {
				fx = Float.parseFloat(xy[0]);
				fy = Float.parseFloat(xy[1]);
			}
		} catch (NumberFormatException ignore) {
		}
		float x = fx * getWidth();
		float y = fy * getHeight();
		touch(android.view.MotionEvent.ACTION_DOWN, now, now, x, y);
		postDelayed(() -> touch(android.view.MotionEvent.ACTION_UP, now, android.os.SystemClock.uptimeMillis(), x, y), 40);
	}

	@Nullable
	private Runnable rightPress;

	/** A finger held on the page, for the mouse's right button: a thumbnail's menu comes as it does for a real one. */
	@Override
	public boolean onRightClick(float x, float y) {
		if (rightPress != null) {
			removeCallbacks(rightPress);
			rightPress.run();
		}
		long now = android.os.SystemClock.uptimeMillis();
		touch(android.view.MotionEvent.ACTION_DOWN, now, now, x, y);
		rightPress = () -> {
			rightPress = null;
			touch(android.view.MotionEvent.ACTION_CANCEL, now, android.os.SystemClock.uptimeMillis(), x, y);
		};
		postDelayed(rightPress, android.view.ViewConfiguration.getLongPressTimeout() + 250L);
		return true;
	}

	/** The menu of the thumbnail the keyboard is on. */
	@Override
	public boolean onMenuKey() {
		evaluateJavascript("""
				(function() {
				  var e = document.activeElement;
				  if (e && (e !== document.body)) {
				    e.dispatchEvent(new MouseEvent('contextmenu', {bubbles: true, cancelable: true}));
				  }
				})();
				""", null);
		return true;
	}

	private void touch(int action, long downTime, long time, float x, float y) {
		android.view.MotionEvent e = android.view.MotionEvent.obtain(downTime, time, action, x, y, 0);
		e.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
		dispatchTouchEvent(e);
		e.recycle();
	}

	@Override
	protected void exitPageFullScreen(Runnable onDone) {
		// See FermataWebView#exitPageFullScreen(): make sure document.fullscreenElement actually
		// clears when the app force-exits fullscreen, or a later requestFullscreen() call above --
		// automatic or a manual re-tap -- silently no-ops since the page still thinks it's fullscreen.
		// evaluateJavascript() (not loadUrl("javascript:...")) so onDone only runs once this has
		// actually executed, not just been queued -- the whole point of taking a callback here.
		evaluateJavascript("(function() {\n" +
				"  var fs = document.fullscreenElement || document.webkitFullscreenElement;\n" +
				"  if (!fs) return;\n" +
				"  if (document.exitFullscreen) document.exitFullscreen().catch(function() {});\n" +
				"  else if (document.webkitExitFullscreen) document.webkitExitFullscreen();\n" +
				"})();", result -> onDone.run());
	}

	void play() {
		loadUrl("javascript:(function() {\n" +
				"  " + JS_FIND_VIDEO +
				"  if (v == null) { console.error('Fermata play(): no video element found'); return; }\n" +
				// Stopped at the very end (see endCheck in attachListeners()): playing on from
				// there only waits for data that never comes, until the stall gives up. Start it again.
				"  if (!v.ended && isFinite(v.duration) && (v.duration - v.currentTime <= 1.5)) v.currentTime = 0;\n" +
				// Or ended by YouTube's player itself (its replay button showing): only its own API starts
				// it again; the element's play() there just waits.
				"  try {\n" +
				"    var yp = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');\n" +
				"    if (yp && (typeof yp.getPlayerState === 'function') && (yp.getPlayerState() === 0) &&\n" +
				"        (typeof yp.playVideo === 'function')) {\n" +
				"      if (typeof yp.seekTo === 'function') yp.seekTo(0, true);\n" +
				"      if (window.FermataFade) window.FermataFade.prepareToPlay(v);\n" +
				"      yp.playVideo();\n" +
				"      return;\n" +
				"    }\n" +
				"  } catch (x) {}\n" +
				"  if (window.FermataFade) window.FermataFade.prepareToPlay(v);\n" +
				"  var p = v.play();\n" +
				"  if (p && p.catch) p.catch(function(e) { console.error('Fermata play() rejected: ' + e); });\n" +
				"})();");
	}

	/** Fades the audio out first (see {@code youtube_fade.js}), then pauses. */
	void pause() {
		loadUrl("javascript:(function() {\n" +
				"  " + JS_FIND_VIDEO +
				"  if (v == null) return;\n" +
				"  if (window.FermataFade) window.FermataFade.pause(v, false); else v.pause();\n" +
				"})();");
	}

	/**
	 * The page's own media session (what the system's media card shows next to the app's) forgets
	 * its video: the page is only paused while a downloaded file plays, and its last video would
	 * otherwise stay on the card in place of what plays.
	 */
	void clearMediaSession() {
		loadUrl("javascript:(function() {\n" +
				"  try {\n" +
				"    if (navigator.mediaSession) {\n" +
				"      navigator.mediaSession.metadata = null;\n" +
				"      navigator.mediaSession.playbackState = 'none';\n" +
				"    }\n" +
				"  } catch (e) {}\n" +
				"})();");
	}

	/** Same as {@link #pause()}, rewinding to the start once the fade-out finishes. */
	void stop() {
		loadUrl("javascript:(function() {\n" +
				"  " + JS_FIND_VIDEO +
				"  if (v == null) return;\n" +
				"  if (window.FermataFade) window.FermataFade.pause(v, true);\n" +
				"  else { v.currentTime = 0; v.pause(); }\n" +
				"})();");
	}

	/**
	 * Seeks to 0 and resumes playback in one JS call, for Repeat One (see {@code
	 * YoutubeMediaEngine#ended()}) -- a separate {@link #setPosition}/{@link #play()} pair would
	 * still work, but round-trips through two separate {@code loadUrl()} evaluations with no
	 * ordering guarantee between them, where this is a single atomic script.
	 */
	void replay() {
		loadUrl("javascript:(function() {\n" +
				"  " + JS_FIND_VIDEO +
				"  if (v == null) { console.error('Fermata replay(): no video element found'); return; }\n" +
				"  v.currentTime = 0;\n" +
				"  if (window.FermataFade) window.FermataFade.prepareToPlay(v);\n" +
				"  var p = v.play();\n" +
				"  if (p && p.catch) p.catch(function(e) { console.error('Fermata replay() rejected: ' + e); });\n" +
				"})();");
	}

	/**
	 * Runs {@code switchVideo} once the current video's audio has faded out, so an explicit
	 * next/prev/queue switch doesn't cut the sound off mid-word. There is only one player, so the
	 * closest thing to a crossfade is fade-out, switch, then the new video fading itself in (see
	 * {@code youtube_fade.js}'s 'playing' handling). Runs it straight away when there is nothing
	 * audible to fade -- already paused/ended (a natural end-of-video advance, whose last seconds
	 * already faded out on their own), or the fade script isn't on this page.
	 */
	/** Drops a video switch still waiting on its fade (a local file took over meanwhile). */
	void cancelPendingSwitch() {
		switchGeneration++;
		if (pendingSwitch != null) removeCallbacks(pendingSwitch);
		pendingSwitch = null;
	}

	/** Brings the sound back up after a fade-out that was not followed by a pause or a switch. */
	void fadeBackIn() {
		loadUrl("javascript:(function() {\n" +
				"  " + JS_FIND_VIDEO +
				"  if (v != null && window.FermataFade) window.FermataFade.fadeIn(v);\n" +
				"})();");
	}

	void afterAudioFadeOut(Runnable switchVideo) {
		afterAudioFadeOut(SWITCH_FADE_OUT_MS, switchVideo);
	}

	/** As {@link #afterAudioFadeOut(Runnable)}, with the fade taking {@code ms}. */
	void afterAudioFadeOut(int ms, Runnable switchVideo) {
		// A newer switch (rapid repeated skips) supersedes one still waiting on its fade -- only the
		// last requested video should actually be navigated to.
		int gen = ++switchGeneration;
		if (pendingSwitch != null) removeCallbacks(pendingSwitch);
		pendingSwitch = null;
		evaluateJavascript("(function() {\n" +
				"  " + JS_FIND_VIDEO +
				"  return !!(window.FermataFade && v && window.FermataFade.fadeOut(v, " +
				ms + "));\n" +
				"})();", result -> {
			if (gen != switchGeneration) return;
			if ("true".equals(result)) {
				pendingSwitch = () -> {
					pendingSwitch = null;
					switchVideo.run();
				};
				postDelayed(pendingSwitch, ms);
			} else {
				switchVideo.run();
			}
		});
	}

	void prev() {
		prevNext(false);
	}

	/**
	 * The player's own previous video, through its API only: {@code done} gets whether it was asked.
	 * No fallback to clicking the page's button, which takes the page out of fullscreen first and,
	 * on a video opened on its own (no previous one), clicked nothing and left the skip hanging.
	 */
	void previousInPlayer(java.util.function.Consumer<Boolean> done) {
		evaluateJavascript("""
				(function() {
				  var p = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');
				  var fn = p ? p.previousVideo : null;
				  if (typeof fn !== 'function') return false;
				  fn.call(p);
				  return true;
				})();
				""", result -> done.accept("true".equals(result)));
	}

	void next() {
		prevNext(true);
	}

	/**
	 * Switches to a specific video by id -- used for queue-driven (Favorites/Playlist) next/prev,
	 * where (unlike {@link #next()}/{@link #prev()}) the app already knows exactly which video comes
	 * next and just needs the page to show it.
	 * <p>
	 * This used to go straight to the player's own {@code loadVideoById()}, which swaps the media
	 * inside the existing player and nothing else: the document URL, the page title, the
	 * recommendations list -- the whole visible page -- stayed on whichever video was last reached by
	 * a real navigation. That left the user looking at one video's page while a different one played,
	 * and it broke several things that quite reasonably read the page's URL as "what is playing":
	 * {@code YoutubeFragment#getCurrentVideoId()} (so the toolbar's favorites/playlist buttons, and
	 * "add to playlist", all acted on the stale video), and a manual page refresh, which reloaded the
	 * stale video and so looked to {@code YoutubeMediaEngine#playing()} exactly like YouTube's own
	 * autonav jumping somewhere unrequested -- whereupon it "corrected" it by advancing the queue,
	 * which is the reported "refresh just plays the next playlist item instead of what I picked".
	 * <p>
	 * So navigate the page for real instead, through YouTube's own single-page router (a click on an
	 * injected anchor, the same thing tapping a video tile does), which updates the whole page
	 * without a document reload and keeps fullscreen. {@link #navigateToVideoJs} falls back on its
	 * own to the old in-player swap, and then to a full document load, so the video always ends up
	 * playing even where the router doesn't take the click.
	 */
	void loadVideo(String videoId) {
		loadVideo(videoId, false);
	}

	/**
	 * @param fromStart start the video at 0:00 rather than wherever YouTube itself would resume it.
	 *                  YouTube remembers how far the signed-in account got into every video and
	 *                  resumes there, which for a queue skip back to a song that was just listened
	 *                  to the end meant starting in its last seconds: it ended again almost at once
	 *                  and the queue jumped forward, heard as a stutter. Used for queue navigation
	 *                  only (see YoutubeMediaEngine#prepare); a video the user picks keeps
	 *                  YouTube's own resume behaviour.
	 */
	void loadVideo(String videoId, boolean fromStart) {
		// Playing as music (the page isn't looked at): the player swaps the video itself, see
		// navigateToVideoJs().
		boolean inPlayer = MusicPlayer.isYoutubeAudioMode();
		syncPlayMode();
		evaluateJavascript(navigateToVideoJs(videoId, fromStart, inPlayer), result -> {
			me.aap.fermata.util.DiagnosticLog.log(me.aap.fermata.util.LogCat.YT, "video switch", "id=" + videoId,
					"how=" + ("\"swap\"".equals(result) ? "in the player" : "true".equals(result) ? "page navigation" :
							"\"reload\"".equals(result) ? "page load (effects off, leaving Web Audio)" :
									"page load"));
			if ("\"swap\"".equals(result)) return;
			// A router navigation: the next song's sound output settles later, so it warms up longer (youtube_fade.js
			// longWarm). Runs before the new video's loadstart, which comes a few hundred ms after the navigation.
			if ("true".equals(result)) {
				evaluateJavascript("if (window.FermataFade && window.FermataFade.longWarm) window.FermataFade.longWarm();", null);
				return;
			}
			// Only reached if the script itself couldn't run at all (no document body yet, an
			// exception) -- a plain page load is the last resort either way.
			loadUrl(YoutubeVideoItem.watchUrl(videoId) + (fromStart ? "&t=0s" : ""));
		});
	}

	/**
	 * The cheap half of {@link #loadVideo}: swap the media inside the existing player and rewrite the
	 * document URL to match, with no page navigation at all. Used where the page is already on the
	 * right watch page and only the player has drifted -- {@code YoutubeMediaEngine#playing()}'s
	 * correction of a video id that isn't the one the app asked for, and Repeat One's re-arm -- both
	 * of which can fire repeatedly in a short burst and must stay cheap; routing those through a real
	 * navigation instead would turn a race the app is already losing into a series of page loads.
	 */
	void switchVideoInPlayer(String videoId) {
		switchVideoInPlayer(videoId, false);
	}

	/**
	 * YouTube setting "Load the next song ahead" (experimental): the player fetches the queue's next video while this one
	 * plays, into its own cache, which {@code loadVideoById()} takes it from when the time comes. The method belongs to
	 * YouTube's page player (its documented iframe API has none), so it may go away: nothing happens then.
	 * {@code done} gets "asked", "playing" (that video is on already), "ad" (not now) or "unsupported".
	 */
	void preloadVideo(String videoId, java.util.function.Consumer<String> done) {
		evaluateJavascript(preloadVideoJs(videoId), r -> done.accept(unquoteJsResult(r)));
	}

	private static String preloadVideoJs(String videoId) {
		return """
				(function(id) {
				  try {
				    var p = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');
				    if (!p || (typeof p.preloadVideoById !== 'function')) return 'unsupported';
				    if (window.__fermataAdShowing) return 'ad';
				    var d = p.getVideoData ? p.getVideoData() : null;
				    if (d && (d.video_id === id)) return 'playing';
				    p.preloadVideoById(id, 0);
				    return 'asked';
				  } catch (e) { return 'error ' + e; }
				})('%s');
				""".formatted(videoId);
	}

	/**
	 * What became of a switch to {@code videoId} (see YoutubeMediaEngine#nudgeSwitch): "ad", "playing", "loading" (on its way),
	 * "resumed" (the player had the video but sat paused: told to play) or "other" (still on another video).
	 */
	private static String nudgeSwitchJs(String videoId) {
		return """
				(function(id) {
				  try {
				    var p = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');
				    var v = document.querySelector('video');
				    if (!p || !v) return 'loading';
				    if (window.__fermataAdShowing || p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting')) return 'ad';
				    var d = p.getVideoData ? p.getVideoData() : null;
				    if (!d || (d.video_id !== id)) return 'other';
				    if (!v.paused) return (v.readyState >= 3) ? 'playing' : 'loading';
				    if (window.FermataFade) window.FermataFade.prepareToPlay(v);
				    if (typeof p.playVideo === 'function') p.playVideo();
				    else v.play().catch(function() {});
				    return 'resumed';
				  } catch (e) { return 'error ' + e; }
				})('%s');
				""".formatted(videoId);
	}

	/** See {@link #nudgeSwitchJs}. */
	void nudgeSwitch(String videoId, java.util.function.Consumer<String> done) {
		evaluateJavascript(nudgeSwitchJs(videoId), r -> done.accept(unquoteJsResult(r)));
	}

	/** As {@link #switchVideoInPlayer(String)}; {@code fromStart}: at 0:00, see {@link #loadVideo}. */
	void switchVideoInPlayer(String videoId, boolean fromStart) {
		evaluateJavascript("""
				(function() {
				  window.__fermataTraceUntil = Date.now() + 8000;
				  var p = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');
				  var fn = p ? p.loadVideoById : null;
				  if (typeof fn !== 'function') return false;
				  if (%2$b) fn.call(p, '%1$s', 0);
				  else fn.call(p, '%1$s');
				  try { history.replaceState(history.state, '', '/watch?v=%1$s'); } catch (e) {}
				  return true;
				})();
				""".formatted(videoId, fromStart), result -> {
			if (!"true".equals(result)) {
				loadUrl(YoutubeVideoItem.watchUrl(videoId) + (fromStart ? "&t=0s" : ""));
			}
		});
	}

	/**
	 * Drives YouTube's own single-page router to a watch page, exactly the way tapping one of its
	 * video tiles does -- by clicking a link. An injected {@code <a href="/watch?v=...">} is used
	 * rather than poking at YouTube's internal navigation objects (whose names change release to
	 * release): a same-origin anchor click is the one thing its router has always handled, and if a
	 * given page build doesn't handle it, the browser just performs the navigation itself, which is
	 * the correct destination anyway -- only heavier.
	 * <p>
	 * {@code __fermataSuppressLinkClick} keeps the app's own click out of its own user-tap detectors
	 * (see {@link #interceptLinkClicksJs()}/{@link #interceptUserNavigationJs()}), and
	 * {@code __fermataSyntheticClick} does the same for the prev/next button interceptor -- without
	 * them this navigation would read back as "the user deliberately picked another video" and
	 * {@code YoutubeMediaEngine#playing()} would drop the very queue that asked for it.
	 * <p>
	 * The deferred check is the safety net: if the URL hasn't become this video's within
	 * {@code NAVIGATION_FALLBACK_MS} the click was swallowed (neither router nor browser acted on
	 * it), so fall back to the in-player swap -- the pre-existing behaviour -- and finally to a
	 * plain document load. A full browser navigation replaces this document outright, taking the
	 * pending timer with it, so it can never double-navigate on the path that did work.
	 */
	private static String navigateToVideoJs(String videoId, boolean fromStart, boolean inPlayer) {
		return """
				(function() {
				  window.__fermataTraceUntil = Date.now() + 8000;
				  var id = '%1$s';
				  var url = '/watch?v=' + id;
				  var fromStart = %3$b;
				  var navUrl = fromStart ? url + '&t=0s' : url;
				  function onTarget() {
				    try { return new URLSearchParams(location.search).get('v') === id; }
				    catch (e) { return location.search.indexOf('v=' + id) >= 0; }
				  }
				  if (onTarget()) return true;
				  // Playing as music, or the page hidden behind another tab or the app in the background:
				  // the player swaps the video itself, at once. The router's navigation is left out: with
				  // the page hidden YouTube defers part of it (its rendering waits for the page to be
				  // shown), and that late part loaded the video again, from 0:00 (the &t=0s) or wherever,
				  // heard as the song restarting when the app came back to the front, or as the start of a
				  // song repeating a moment after it began. Nobody is looking at the page in these cases;
				  // its address is still put right, so the favorites button, a refresh and the like act on
				  // what plays.
				  var hidden = false;
				  try { hidden = !!(window.__fermataPageHidden && window.__fermataPageHidden()); } catch (e) {}
				  // Effects were on earlier and are all off now: the video element's sound still goes
				  // through Web Audio (choppy at a new video's start) until the document is new, so this
				  // video is loaded as a page, once. Not in fullscreen, which a page load would leave.
				  try {
				    var eq = window.FermataEqualizer, ev = document.querySelector('video');
				    if (eq && eq.routedButIdle && eq.routedButIdle(ev) && !document.fullscreenElement) return 'reload';
				  } catch (e) {}
				  if (%6$b || hidden) {
				    var sp = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');
				    if (sp && (typeof sp.loadVideoById === 'function')) {
				      // Music: the lowest quality set before the song loads, so it is fetched at that
				      // quality from the start; switched once it played, the player loaded it again
				      // (play, pause, play at the start of a song, never seen in fullscreen video).
				      if (%6$b) {
				        try { if (typeof sp.setPlaybackQualityRange === 'function') sp.setPlaybackQualityRange('tiny', 'tiny'); } catch (e) {}
				      }
				      if (fromStart) sp.loadVideoById(id, 0);
				      else sp.loadVideoById(id);
				      try { history.replaceState(history.state, '', url); } catch (e) {}
				      return 'swap';
				    }
				  }
				  // Whether YouTube's router took the click: on a slow connection it can take well
				  // over a second to get to the new URL. Forcing loadVideoById() meanwhile started the
				  // video, then the router's own navigation landed and loaded it again from the start --
				  // heard as a track playing for a while and then restarting.
				  var navStarted = false;
				  function onNav() { navStarted = true; }
				  var navEvents = ['yt-navigate-start', 'yt-navigate', 'state-navigatestart'];
				  navEvents.forEach(function(n) { window.addEventListener(n, onNav, true); });
				  function stopListening() {
				    navEvents.forEach(function(n) { window.removeEventListener(n, onNav, true); });
				  }
				  function playerOnTarget() {
				    try {
				      var p = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');
				      var d = (p && p.getVideoData) ? p.getVideoData() : null;
				      return !!d && (d.video_id === id);
				    } catch (e) { return false; }
				  }
				  try {
				    var a = document.createElement('a');
				    a.href = navUrl;
				    a.style.display = 'none';
				    document.body.appendChild(a);
				    window.__fermataSuppressLinkClick = true;
				    window.__fermataSyntheticClick = true;
				    a.click();
				    setTimeout(function() {
				      try { a.remove(); } catch (e) {}
				      window.__fermataSuppressLinkClick = false;
				      window.__fermataSyntheticClick = false;
				      window.__fermataLastLinkClickTime = 0;
				    }, 0);
				  } catch (e) { return false; }
				  function force() {
				    stopListening();
				    if (onTarget() || playerOnTarget()) return;
				    var p = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');
				    if (p && (typeof p.loadVideoById === 'function')) {
				      if (fromStart) p.loadVideoById(id, 0);
				      else p.loadVideoById(id);
				      try { history.replaceState(history.state, '', url); } catch (e) {}
				    } else {
				      location.assign(navUrl);
				    }
				  }
				  setTimeout(function() {
				    if (onTarget() || playerOnTarget()) { stopListening(); return; }
				    // The router is on its way (or may be, on a slow network): give it longer before
				    // concluding the click was swallowed.
				    setTimeout(force, navStarted ? %4$d : %5$d);
				  }, %2$d);
				  return true;
				})();
				""".formatted(videoId, NAVIGATION_FALLBACK_MS, fromStart, NAVIGATION_STARTED_WAIT_MS,
				NAVIGATION_RECHECK_MS, inPlayer);
	}

	private void prevNext(boolean next) {
		FermataChromeClient chrome = getWebChromeClient();
		if (chrome == null) return;

		// Try the page's own player API first -- it drives the SPA video swap without touching the
		// DOM controls overlay at all, so fullscreen (the app's custom view, entirely separate from
		// this WebView's own visibility) never has to be exited and re-entered around it. Read back
		// whether the call actually happened (method present and callable) via evaluateJavascript's
		// result callback, falling back to the older click-based approach -- which does need to exit
		// fullscreen first, see prevNextByClick() -- if the API isn't available on this page build.
		evaluateJavascript("""
				(function() {
				  var p = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');
				  var fn = p ? p.%s : null;
				  if (typeof fn !== 'function') return false;
				  fn.call(p);
				  return true;
				})();
				""".formatted(next ? "nextVideo" : "previousVideo"),
				result -> {
					if (!"true".equals(result)) prevNextByClick(chrome, next);
				});
	}

	private void prevNextByClick(FermataChromeClient chrome, boolean next) {
		chrome.exitFullScreen().thenRun(() -> evaluateJavascript("""
				function prevNextVideo() {
				  const buttons = document.querySelectorAll('button.player-middle-controls-prev-next-button');
				  console.log('Prev/Next buttons:', buttons);
				  // Marks this as the app's own click, not a user tap -- see interceptNativeSkipButtonsJs(),
				  // which would otherwise catch this synthetic click too and redirect it right back into
				  // this same next()/prev() call, looping forever.
				  if (buttons) { window.__fermataSyntheticClick = true; buttons[%d].click(); }
				}
				setTimeout(prevNextVideo, 600);
				""".formatted(next ? 1 : 0), null));
	}

	/** The video's length; 0 while it is not known, or an advert plays (whose length is not the video's). */
	FutureSupplier<Long> getDuration() {
		return getMilliseconds("(function(){var v = document.querySelector('video'), p = document.querySelector('#movie_player') || " +
				"document.querySelector('.html5-video-player'), c = p && p.classList;" +
				"if (window.__fermataAdShowing || (c && (c.contains('ad-showing') || c.contains('ad-interrupting')))) return 0;" +
				"return (v && isFinite(v.duration)) ? v.duration : 0})();");
	}

	FutureSupplier<Long> getPosition() {
		return getMilliseconds("(function(){var v = document.querySelector('video'); return (v != null) ? v.currentTime : 0})();");
	}

	/**
	 * The player's available quality levels, read straight from its API -- works the same in and out
	 * of fullscreen, where the page's own settings menu (see {@link #getVideoQualities()}) can't be
	 * opened and so only "Auto" could be offered. Completes with "level;*level;...;auto" (the one
	 * playing now marked with '*'), or null if the API isn't there, e.g. before the player is ready.
	 */
	FutureSupplier<String> getPlayerQualities() {
		Promise<String> p = new Promise<>();
		evaluateJavascript("""
				(function() {
				  try {
				    var pl = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');
				    if (!pl || typeof pl.getAvailableQualityLevels !== 'function') return null;
				    var levels = pl.getAvailableQualityLevels();
				    if (!levels || levels.length === 0) return null;
				    var fixed = window.__fermataUserQ || null;
				    var cur = fixed ? fixed : (window.__fermataQ ? pl.getPlaybackQuality() : 'auto');
				    var out = [];
				    for (var i = 0; i < levels.length; i++) out.push((levels[i] === cur ? '*' : '') + levels[i]);
				    if (levels.indexOf('auto') < 0) out.push((cur === 'auto' ? '*' : '') + 'auto');
				    return out.join(';');
				  } catch (e) { return null; }
				})();
				""", v -> {
			if ((v == null) || v.equals("null") || (v.length() < 2)) p.complete(null);
			else p.complete(v.substring(1, v.length() - 1)); // Strip the JSON string quotes
		});
		return p;
	}

	/**
	 * Switches the player to the given API quality level ("auto" hands it back to YouTube), picked
	 * from {@link #getPlayerQualities()}. Replaces any preferred-quality policy for this page, so
	 * the next state change doesn't switch it straight back.
	 */
	void setPlayerQuality(String level) {
		loadUrl("javascript:\n" +
				"(function() {\n" +
				CLEAR_HIGHEST_VIDEO_QUALITY_JS + USER_QUALITY_JS +
				"  clearFermataQ();\n" +
				"  var level = '" + level.replaceAll("[^a-z0-9]", "") + "';\n" +
				"  window.__fermataUserQ = (level === 'auto') ? null : level;\n" +
				"  fermataSetQ(level);\n" +
				"})();");
	}

	FutureSupplier<String> getVideoQualities() {
		Promise<String> p = js.getResultPromise();
		loadUrl("javascript:\n" +
				"function retryGetVideoQualities(attempt, openMenu) {\n" +
				"  if (attempt < 10) setTimeout(getVideoQualities, 100, attempt + 1, openMenu);\n" +
				"  else " + JS_EVENT + '(' + JS_VIDEO_QUALITIES + ", null);\n" +
				"  return null;\n" +
				"}\n" +
				"function getVideoQualities(attempt, openMenu) {\n" +
				"  if (openMenu) {\n" +
				"    var b = document.querySelector('.player-settings-icon');\n" +
				"    if (b == null) return retryGetVideoQualities(attempt, true);\n" +
				"    b.click();\n" +
				"  }\n" +
				"  var settings = document.querySelector('.player-quality-settings');\n" +
				"  if (settings == null) return retryGetVideoQualities(attempt, false);\n" +
				"  var select = settings.querySelector('.select');\n" +
				"  if (select == null) return retryGetVideoQualities(attempt, false);\n" +
				"  var options = select.querySelectorAll('.option');\n" +
				"  var result = '';\n" +
				"  for (let i = 0; i < options.length; i++) {\n" +
				"    if (i != 0) result += ';';\n" +
				"    if (i == select.selectedIndex) result += '*';\n" +
				"    result += options[i].innerText;\n" +
				"  }\n" +
				"  " + JS_EVENT + '(' + JS_VIDEO_QUALITIES + ", result);\n" +
				"  setTimeout(()=> {settings.parentNode.parentNode.querySelector('" +
				".c3-material-button-button').click();}, 100);\n" +
				"  return result;\n" +
				"}\n" +
				"getVideoQualities(0, true);");
		return p;
	}

	void setVideoQuality(int idx) {
		loadUrl("javascript:\n" +
				"function retrySetVideoQuality(idx, attempt, openMenu) {\n" +
				"  if (attempt < 10) setTimeout(setVideoQuality, 100, idx, attempt + 1, openMenu);\n" +
				"  return false;\n" +
				"}\n" +
				"function setVideoQuality(idx, attempt, openMenu) {\n" +
				"  if (openMenu) {\n" +
				"    var b = document.querySelector('.player-settings-icon');\n" +
				"    if (b == null) return retrySetVideoQuality(idx, attempt, true);\n" +
				"    b.click();\n" +
				"  }\n" +
				"  var settings = document.querySelector('.player-quality-settings');\n" +
				"  if (settings == null) return retrySetVideoQuality(idx, attempt, false);\n" +
				"  var select = settings.querySelector('.select');\n" +
				"  if (select == null) return retrySetVideoQuality(idx, attempt, false);\n" +
				"  var options = select.querySelectorAll('.option');\n" +
				"  var evt = document.createEvent(\"HTMLEvents\");\n" +
				"  evt.initEvent(\"change\", true, true);\n" +
				"  select.selectedIndex = idx;\n" +
				"  options[idx].selected = true;\n" +
				"  select.dispatchEvent(evt);\n" +
				"  setTimeout(()=> {settings.parentNode.parentNode.querySelector('" +
				".c3-material-button-button').click();}, 100);\n" +
				"  return true;\n" +
				"}\n" +
				"setVideoQuality(" + idx + ", 0, true);");
	}

	/**
	 * Keeps the player at the {@code target} quality, re-applied on every player state change until
	 * cleared: "highest", "lowest" (playing as music, where only the sound matters) or a player API
	 * level name such as "hd720" -- the closest available level at or below it, else the lowest.
	 */
	void applyQualityPolicy(String target) {
		applyQualityPolicy(target, true);
	}

	/**
	 * @param now switch a video that is playing right away (the user switching between music and
	 *            video). Otherwise a playing video keeps its quality and only a video being set up or
	 *            buffering is switched: a playing one is loaded again by the player for it (heard as
	 *            the next song starting, stopping and fading in a second time).
	 */
	void applyQualityPolicy(String target, boolean now) {
		boolean lowest = "lowest".equals(target);
		loadUrl("javascript:\n" +
				"(function() {\n" +
				CLEAR_HIGHEST_VIDEO_QUALITY_JS + USER_QUALITY_JS +
				"  clearFermataQ();\n" +
				"  window.__fermataUserQ = null;\n" +
				// Music mode: YouTube's own stored preference says 144p too (the viewer's was saved just
				// before, and comes back with fermataRestoreUserQ()), so each next song is fetched at
				// that quality from its first segment instead of switching down once it has started.
				(lowest ? "  fermataSaveUserQ();\n" +
						"  try {\n" +
						"    var qNow = Date.now();\n" +
						"    localStorage.setItem('yt-player-quality', JSON.stringify({data: JSON.stringify(" +
						"{quality: 144, previousQuality: 144}), expiration: qNow + 2592000000, creation: qNow}));\n" +
						"  } catch (e) {}\n" : "  fermataRestoreUserQ();\n") +
				"  var state = window.__fermataQ = { player: null, handler: null, timeout: null, attempts: 0 };\n" +
				"  function getPlayer() {\n" +
				"    return document.querySelector('#movie_player') || document.querySelector('.html5-video-player');\n" +
				"  }\n" +
				"  var target = '" + target.replaceAll("[^a-z0-9]", "") + "';\n" +
				"  var order = ['highres', 'hd2880', 'hd2160', 'hd1440', 'hd1080', 'hd720', 'large', 'medium', 'small', 'tiny'];\n" +
				"  function pick(levels) {\n" +
				// Levels come highest first, 'auto' last.
				"    var real = levels.filter(function(l) { return l !== 'auto'; });\n" +
				"    if (real.length === 0) return null;\n" +
				"    if (target === 'highest') return real[0];\n" +
				"    if (target === 'lowest') return real[real.length - 1];\n" +
				"    var max = order.indexOf(target);\n" +
				"    for (var i = 0; i < real.length; i++) {\n" +
				"      if (order.indexOf(real[i]) >= max) return real[i];\n" +
				"    }\n" +
				"    return real[real.length - 1];\n" +
				"  }\n" +
				"  function qlog(m) { try { " + JS_EVENT + "(" + JS_AUDIO_TRACE + ", 'quality ' + m); } catch (e) {} }\n" +
				"  function applyTarget(p, s) {\n" +
				"    if (!p || typeof p.getAvailableQualityLevels !== 'function') return false;\n" +
				"    var levels = p.getAvailableQualityLevels();\n" +
				"    if (!levels || levels.length === 0) return false;\n" +
				"    var best = pick(levels);\n" +
				"    if (!best) return false;\n" +
				"    var cur = p.getPlaybackQuality ? p.getPlaybackQuality() : '?';\n" +
				"    if (cur === best) return true;\n" +
				// A song already under way (buffering its start): a switch now makes the player load it
				// again, heard as play, pause, play. Music mode only; it is kept as it is.
				"    var v = document.querySelector('video');\n" +
				"    if ((target === 'lowest') && (s === 3) && v && (v.currentTime < 5)) {\n" +
				"      qlog('kept ' + cur + ' at the start (not ' + best + ')');\n" +
				"      return true;\n" +
				"    }\n" +
				"    qlog(cur + ' -> ' + best + ' state=' + s + ' t=' + (v ? v.currentTime.toFixed(1) : '?'));\n" +
				"    if (typeof p.setPlaybackQualityRange === 'function') p.setPlaybackQualityRange(best, best);\n" +
				"    else if (typeof p.setPlaybackQuality === 'function') p.setPlaybackQuality(best);\n" +
				"    else return false;\n" +
				"    return true;\n" +
				"  }\n" +
				"  function install() {\n" +
				"    var p = getPlayer();\n" +
				"    if (!p || typeof p.addEventListener !== 'function') {\n" +
				"      if (++state.attempts < 50) state.timeout = setTimeout(install, 200);\n" +
				"      return;\n" +
				"    }\n" +
				"    state.player = p;\n" +
				// Also as a new video is set up (-1 unstarted, 5 cued), before its first segment is
				// fetched: switched only once it was buffering or playing, the next song's opening was
				// fetched again at the new quality, heard as its first moment playing twice.
				"    state.handler = function(s) {\n" +
				"      if ((s === 3) || (s === -1) || (s === 5)) applyTarget(getPlayer() || p, s);\n" +
				"    };\n" +
				"    p.addEventListener('onStateChange', state.handler);\n" +
				"    var playing = false;\n" +
				"    try { playing = (typeof p.getPlayerState === 'function') && (p.getPlayerState() === 1); } catch (e) {}\n" +
				"    if (" + now + ") applyTarget(p);\n" +
				"    else if (!playing) applyTarget(p, 3);\n" +
				"  }\n" +
				"  install();\n" +
				"})();");
	}

	/**
	 * Stops {@link #applyQualityPolicy} and hands the quality choice back to the viewer: their own
	 * saved preference if music mode had replaced it, else YouTube's automatic choice.
	 */
	/** Stops {@link #applyQualityPolicy} without touching the quality itself. */
	void stopQualityPolicy() {
		loadUrl("javascript:\n" +
				"(function() {\n" +
				CLEAR_HIGHEST_VIDEO_QUALITY_JS +
				"  clearFermataQ();\n" +
				"})();");
	}

	void clearQualityPolicy() {
		loadUrl("javascript:\n" +
				"(function() {\n" +
				CLEAR_HIGHEST_VIDEO_QUALITY_JS + USER_QUALITY_JS +
				"  clearFermataQ();\n" +
				"  window.__fermataUserQ = null;\n" +
				"  fermataSetQ(fermataRestoreUserQ() || 'auto');\n" +
				"})();");
	}

	/**
	 * Puts the viewer's own quality back if music mode left it replaced -- e.g. the app was closed
	 * while playing as music -- and does nothing otherwise.
	 */
	void restoreUserQuality() {
		loadUrl("javascript:\n" +
				"(function() {\n" +
				USER_QUALITY_JS +
				"  var level = fermataRestoreUserQ();\n" +
				"  if (level) fermataSetQ(level);\n" +
				"})();");
	}

	private FutureSupplier<Long> getMilliseconds(String js) {
		Promise<Long> p = new Promise<>();
		evaluateJavascript(
				js, v -> {
					try {
						p.complete((long) (Double.parseDouble(v) * 1000));
					} catch (NumberFormatException ex) {
						Log.d(ex);
						p.complete(0L);
					}
				});
		return p;
	}

	void setPosition(long position) {
		double pos = position / 1000f;
		loadUrl("javascript:var v = document.querySelector('video'); if (v != null) v.currentTime = " +
				pos + ";");
	}

	FutureSupplier<Float> getSpeed() {
		Promise<Float> p = new Promise<>();
		evaluateJavascript(
				"(function(){var v = document.querySelector('video'); return (v != null) ? v" +
						".playbackRate" +
						" " +
						": 0})();",
				v -> {
					try {
						p.complete(Float.parseFloat(v));
					} catch (NumberFormatException ex) {
						Log.d(ex);
						p.complete(1f);
					}
				});
		return p;
	}

	void setSpeed(float speed) {
		loadUrl("javascript:var v = document.querySelector('video'); if (v != null) v.playbackRate =" +
				" " +
				speed + ";");
	}

	/**
	 * The page document's own title, already unquoted (see {@link #unquoteJsResult(String)}).
	 * Only a fallback these days -- it lags YouTube's single-page-app navigation between videos and
	 * carries YouTube's own " - YouTube" suffix; the player's own title, reported alongside every
	 * "playing" event, is what actually names the current video (see {@code
	 * YoutubeWebView#attachListeners()}'s {@code fermataCurrentVideoTitle()} and {@code
	 * YoutubeMediaEngine#playing}).
	 */
	FutureSupplier<String> getVideoTitle() {
		Promise<String> p = new Promise<>();
		evaluateJavascript("document.title", r -> p.complete(unquoteJsResult(r)));
		return p;
	}

	/**
	 * What the page's {@code <video>} element is actually doing right now -- the only trustworthy
	 * answer to "is this thing playing", as opposed to what the media session last published.
	 * See {@link #getPageState()}.
	 */
	static final class PageState {
		/** False when the page has no {@code <video>} element at all right now (mid-navigation, or
		 * a page shape that simply doesn't have one) -- every other field is meaningless then. */
		final boolean hasVideo;
		final boolean paused;
		final boolean ended;
		final long positionMs;
		/** The id the player reports for whatever it currently holds, or {@code null}. */
		@Nullable
		final String videoId;

		private PageState(boolean hasVideo, boolean paused, boolean ended, long positionMs,
											@Nullable String videoId) {
			this.hasVideo = hasVideo;
			this.paused = paused;
			this.ended = ended;
			this.positionMs = positionMs;
			this.videoId = videoId;
		}

		@NonNull
		@Override
		public String toString() {
			return "PageState[hasVideo=" + hasVideo + ", paused=" + paused + ", ended=" + ended +
					", positionMs=" + positionMs + ", videoId=" + videoId + ']';
		}

		private static final PageState NONE = new PageState(false, true, false, 0, null);

		/** Parses the {@code hasVideo|paused|ended|positionMs|videoId} payload built below. */
		static PageState parse(@Nullable String s) {
			if (s == null) return NONE;
			String[] p = s.split("\\|", 5);
			if ((p.length < 5) || !"1".equals(p[0])) return NONE;
			long pos;
			try {
				pos = Long.parseLong(p[3]);
			} catch (NumberFormatException ex) {
				pos = 0;
			}
			return new PageState(true, "1".equals(p[1]), "1".equals(p[2]), pos,
					p[4].isEmpty() ? null : p[4]);
		}
	}

	/**
	 * Reads the page's real playback state. Deliberately self-contained (it re-derives the player id
	 * inline instead of calling the {@code fermataCurrentVideoId()} helper {@code attachListeners()}
	 * installs) so it still answers on a page where that injection hasn't run yet -- which, after a
	 * reload or an Android Auto display takeover, is exactly when it is most needed.
	 */
	FutureSupplier<PageState> getPageState() {
		Promise<PageState> p = new Promise<>();
		evaluateJavascript("""
				(function() {
				  var v = document.querySelector('video');
				  if (v == null) return '0|1|0|0|';
				  var id = '';
				  try {
				    var pl = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');
				    var d = (pl && pl.getVideoData) ? pl.getVideoData() : null;
				    if (d && d.video_id) id = d.video_id;
				  } catch (e) {}
				  return '1|' + (v.paused ? '1' : '0') + '|' + (v.ended ? '1' : '0') + '|' +
				      Math.round((v.currentTime || 0) * 1000) + '|' + id;
				})();
				""", r -> p.complete(PageState.parse(unquoteJsResult(r))));
		return p;
	}

	/**
	 * Resumes the page's video, optionally seeking first -- one atomic script rather than a
	 * {@link #setPosition}/{@link #play()} pair, which round-trips through two independent
	 * evaluations with no ordering guarantee between them. {@code positionMs < 0} means "play from
	 * wherever it is".
	 * <p>
	 * Unlike {@link #play()}, this drives YouTube's own player object first and only then falls back
	 * to the raw {@code <video>} element. That matters specifically here: this is the recovery path
	 * after a display takeover, where the element {@code querySelector('video')} finds may be one the
	 * player has already abandoned and rebuilt around -- calling {@code play()} on it does nothing at
	 * all, which is exactly what a captured trace shows (an engine start() followed by half a minute
	 * of silence). {@code playVideo()} is what YouTube's own play button calls, and it acts on
	 * whichever element the player currently considers live. Both are issued: {@code play()} on an
	 * element the player already started is a harmless no-op.
	 */
	void resumeAt(long positionMs) {
		String seek = (positionMs < 0) ? "" :
				"  try {\n" +
						"    if (p && (typeof p.seekTo === 'function')) p.seekTo(" + (positionMs / 1000d) +
						", true);\n" +
						"    else if (v != null) v.currentTime = " + (positionMs / 1000d) + ";\n" +
						"  } catch (e) {}\n";
		loadUrl("javascript:(function() {\n" +
				"  var p = document.querySelector('#movie_player') || document.querySelector('.html5-video-player');\n" +
				"  var v = document.querySelector('video');\n" +
				seek +
				"  if (window.FermataFade && (v != null)) window.FermataFade.prepareToPlay(v);\n" +
				"  try { if (p && (typeof p.playVideo === 'function')) p.playVideo(); } catch (e) {}\n" +
				"  if (v == null) { console.error('Fermata resumeAt(): no video element found'); return; }\n" +
				"  var r = v.play();\n" +
				"  if (r && r.catch) r.catch(function(e) { console.error('Fermata resumeAt() rejected: ' + e); });\n" +
				"})();");
	}

	void setScale(YoutubeAddon.VideoScale scale) {
		getAddon().setScale(scale);
		String p = scale.prefName();
		loadUrl("javascript:" +
				"document.querySelectorAll('video')" +
				".forEach(v=> v.style.objectFit = '" + p + "');");
	}

	/**
	 * The picture the page's {@code <video>} shows now, drawn on a canvas at the video's own size and handed back as a
	 * JPEG (quality 95). {@code done} runs on the main thread with null when there is no picture or the page refuses.
	 */
	public void captureFrame(java.util.function.Consumer<byte[]> done) {
		String js = "(function(){try{var v=document.querySelector('video');if(!v||!v.videoWidth||v.readyState<2)return '';"
				+ "var c=document.createElement('canvas');c.width=v.videoWidth;c.height=v.videoHeight;"
				+ "c.getContext('2d').drawImage(v,0,0,c.width,c.height);return c.toDataURL('image/jpeg',0.95);}"
				+ "catch(e){return 'ERR:'+e;}})()";
		evaluateJavascript(js, r -> {
			if ((r == null) || (r.length() < 40)) {
				me.aap.fermata.util.DiagnosticLog.w(me.aap.fermata.util.LogCat.YT, "snapshot: no picture", "result=" + r);
				done.accept(null);
				return;
			}
			// The long data URL is decoded off the main thread.
			new Thread(() -> {
				byte[] jpeg = null;
				try {
					String d = r.replace("\\/", "/");
					int comma = d.indexOf(',');
					jpeg = android.util.Base64.decode(d.substring(comma + 1).replace("\"", ""), android.util.Base64.DEFAULT);
				} catch (Exception ex) {
					me.aap.fermata.util.DiagnosticLog.w(me.aap.fermata.util.LogCat.YT, "snapshot: bad picture data", ex);
				}
				byte[] out = jpeg;
				post(() -> done.accept(out));
			}, "yt-snapshot").start();
		});
	}
}
