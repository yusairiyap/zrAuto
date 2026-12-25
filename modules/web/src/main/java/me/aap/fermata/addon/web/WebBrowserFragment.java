package me.aap.fermata.addon.web;

import static android.os.Build.*;
import static me.aap.fermata.addon.web.FermataWebClient.isYoutubeUri;
import static me.aap.fermata.util.Utils.dynCtx;

import android.content.Context;
import android.content.res.Resources;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.FrameLayout;

import androidx.annotation.Keep;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.res.ResourcesCompat;
import androidx.fragment.app.FragmentActivity;
import androidx.webkit.WebViewCompat;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import me.aap.fermata.BuildConfig;
import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.addon.web.yt.YoutubeFragment;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.activity.MainActivityListener;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.activity.VoiceCommand;
import me.aap.fermata.ui.fragment.MainActivityFragment;
import me.aap.fermata.ui.view.VideoView;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.utils.function.BooleanConsumer;
import me.aap.utils.function.Supplier;
import me.aap.utils.log.Log;
import me.aap.utils.pref.BasicPreferenceStore;
import me.aap.utils.pref.PreferenceSet;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.ui.UiUtils;
import me.aap.utils.ui.menu.MenuGroup;
import me.aap.utils.ui.menu.OverlayMenu;
import me.aap.utils.ui.menu.OverlayMenuItem;
import me.aap.utils.ui.view.ToolBarView;

/**
 * @author Andrey Pavlenko
 */
@Keep
@SuppressWarnings("unused")
public class WebBrowserFragment extends MainActivityFragment
		implements OverlayMenu.SelectionHandler, MainActivityListener {
	private boolean fullScreenOnResume;
	// onResume()'s recoverFullscreenVideo() and rebuildFullscreenVideoIfActive() (fed by
	// MainCarActivity.onWindowFocusChanged()) are two independent signals that can both fire for
	// the very same Android Auto focus interruption -- their relative order/timing under that
	// closed-source car SDK is undocumented (see MainCarActivity.onWindowFocusChanged()'s doc
	// comment). Without this pair of guards, a second, fully redundant exit+enter fullscreen cycle
	// landing while the first is still resolving (its own JS-side polling can legitimately take up
	// to 5s, see YoutubeWebView#requestFullScreen()) or just after it finished is exactly the kind
	// of WebChromeClient contract violation that has previously left the page's own fullscreen
	// tracking permanently stuck until an app restart (see FermataWebView#exitPageFullScreen()).
	private boolean fullScreenRecoveryInFlight;
	private boolean fullScreenRecoveryEverCompleted;
	private long lastFullScreenRecoveryCompletedAt;
	private static final long FULLSCREEN_RECOVERY_GRACE_MS = 1000;
	// chrome.enterFullScreen()'s returned promise only resolves via onShowCustomView() -- if the
	// page-side video element search it depends on (YoutubeWebView#requestFullScreen()) gives up
	// after its own ~5s budget without ever finding one, that promise is simply left pending
	// forever (see the JS_ERR case in FermataJsInterface#handleEvent(), which only logs). Without
	// this backstop, that pre-existing gap would now also leave fullScreenRecoveryInFlight stuck true
	// forever, permanently locking out all future recovery -- worse than the bug being fixed here.
	private static final long FULLSCREEN_RECOVERY_TIMEOUT_MS = 6000;
	@Nullable
	private PreferenceStore.Listener privateModeListener;
	// applyPrivateModeProfile() destroys and recreates the WebView synchronously on the main thread
	// (see its own doc comment) -- fine when the user is actually looking at this fragment and
	// expects a brief overlay, but this fragment (and YoutubeFragment, which shares this class)
	// stays resident and keeps its listener registered even while hidden behind another fragment
	// (e.g. Settings), so without this guard, tapping "Clear browsing data now" there would run
	// that same expensive WebView churn invisibly in the background -- and if more than one
	// WebBrowserFragment/YoutubeFragment instance is resident at once, more than one at the same
	// time -- with no user-facing overlay to explain the resulting jank/ANR risk. Deferring it to
	// onHiddenChanged(false) means it only ever runs while this fragment is the one actually shown.
	private boolean profileSwitchPending;
	// The browser's tabs and home page, see BrowserTabs. Null in YoutubeFragment, which is a single
	// page of its own, and until the activity delegate is there.
	@Nullable
	private BrowserTabs tabs;

	@Override
	public int getFragmentId() {
		return me.aap.fermata.R.id.web_browser_fragment;
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
													 @Nullable Bundle savedInstanceState) {
		dynCtx(requireContext());
		return inflater.inflate(R.layout.browser, container, false);
	}

	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
		WebBrowserAddon addon = getAddon();
		if (addon == null) return;

		Context ctx = view.getContext();
		FermataWebView webView = view.findViewById(R.id.browserWebView);
		initWebView(webView, addon, view);
		if (view instanceof ViewGroup g) {
			// The shared "no network" placeholder over the pages; the page loads again when the connection is back.
			me.aap.fermata.ui.view.NoNetworkView.attach(g, () -> {
				FermataWebView w = view.findViewById(R.id.browserWebView);
				if (w != null) w.reload();
			});
		}
		MainActivityDelegate.getActivityDelegate(ctx).onSuccess(a -> {
			FrameLayout root = view.findViewById(R.id.browserRoot);
			FrameLayout host = view.findViewById(R.id.browserTabHost);
			tabs = new BrowserTabs(this, addon, a, root, host, webView);
			// By default a new browser opens on our home page; the page set in Settings replaces it.
			String home = addon.getHomeUrl();
			if (home != null) webView.loadUrl(home);
			registerListeners(a);
		});
	}

	@Override
	public void onDestroyView() {
		MainActivityDelegate.getActivityDelegate(requireContext()).onSuccess(this::unregisterListeners);
		if (tabs != null) {
			tabs.release();
			tabs = null;
		}
		super.onDestroyView();
	}

	/** A WebView for another tab: set up exactly like the first one. */
	FermataWebView createTabWebView(Context ctx) {
		FermataWebView v = createWebView(ctx);
		WebBrowserAddon addon = getAddon();
		View root = getView();
		if ((addon != null) && (root != null)) initWebView(v, addon, root);
		return v;
	}

	/** The toolbar's Home button. */
	void goHome() {
		if (tabs != null) tabs.goHome();
	}

	/** The toolbar's Back button: back in the page, or up to the home page. */
	protected void goBackInBrowser() {
		if (tabs != null) {
			tabs.goBack();
			return;
		}
		FermataWebView v = getWebView();
		if (v != null) v.goBack();
	}

	protected boolean canGoBackInBrowser() {
		if (tabs != null) return tabs.canGoBack();
		FermataWebView v = getWebView();
		return (v != null) && v.canGoBack();
	}

	protected boolean canGoForwardInBrowser() {
		if (tabs != null) return tabs.canGoForward();
		FermataWebView v = getWebView();
		return (v != null) && v.canGoForward();
	}

	/** The home page runs its background on behind the floating nav pill, like the Music tab. */
	@Override
	public boolean drawsBehindSideNavBar() {
		return (tabs != null) && tabs.isHomeShown();
	}

	/** Creates a fresh WebView instance carrying the same id as the one declared in this
	 * fragment's layout, so it's found transparently by every existing {@code findViewById}
	 * lookup once swapped in by {@link #applyPrivateModeProfile()}. */
	protected FermataWebView createWebView(Context ctx) {
		FermataWebView v = new FermataWebView(ctx);
		v.setId(R.id.browserWebView);
		return v;
	}

	/** Binds {@code webView} to the profile matching the current Private Mode state (a no-op on
	 * WebView releases without multi-profile support) and wires up its client/chrome-client --
	 * shared between the initial creation in {@link #onViewCreated} and a later profile switch. */
	protected void initWebView(FermataWebView webView, WebBrowserAddon addon, View root) {
		applyProfile(webView);
		ViewGroup fullScreenView = root.findViewById(R.id.browserFullScreenView);
		FermataWebClient webClient = new FermataWebClient();
		FermataChromeClient chromeClient = new FermataChromeClient(webView, fullScreenView);
		webView.init(addon, webClient, chromeClient);
	}

	protected static void applyProfile(FermataWebView webView) {
		if (PrivateProfile.isSupported()) {
			WebViewCompat.setProfile(webView, PrivateProfile.currentName(MainActivityPrefs.get()));
		}
	}

	/**
	 * Recreates the WebView bound to whichever profile (Default or Private) matches the current
	 * Private Mode state, if it isn't already -- {@code WebViewCompat.setProfile()} only takes
	 * effect before a WebView is first used, so switching means swapping in a fresh instance
	 * rather than reconfiguring the live one. A brief overlay covers the swap so the reload that
	 * follows isn't a jarring blank flash. A no-op on WebView releases without multi-profile
	 * support (see {@link PrivateProfile}) -- those fall back to {@link WebBrowserAddon}'s simpler
	 * clear-only behavior on the single shared profile, which never needs a WebView swap.
	 */
	protected void applyPrivateModeProfile() {
		if (!PrivateProfile.isSupported()) return;

		View root = getView();
		FermataWebView old = getWebView();
		WebBrowserAddon addon = getAddon();
		if ((root == null) || (old == null) || (addon == null)) return;
		if (!(old.getParent() instanceof ViewGroup parent)) return;

		MainActivityPrefs mp = MainActivityPrefs.get();
		if (PrivateProfile.matchesCurrentProfile(old, mp)) return;

		BrowserTabs t = tabs;
		if (t != null) {
			// Every tab's page lives on the profile that's being left: all of them are swapped.
			List<FermataWebView> olds = t.getWebViews();
			List<String> urls = new ArrayList<>(olds.size());
			for (FermataWebView w : olds) urls.add(w.getUrl());
			Context tctx = root.getContext();

			MainActivityDelegate.getActivityDelegate(tctx).onSuccess(a -> {
				ProfileSwitchOverlay overlay = ProfileSwitchOverlay.show(parent);
				List<FermataWebView> fresh = new ArrayList<>(olds.size());
				for (int i = 0; i < olds.size(); i++) {
					FermataWebView w = olds.get(i);
					int index = parent.indexOfChild(w);
					ViewGroup.LayoutParams lp = w.getLayoutParams();
					w.stopLoading();
					parent.removeView(w);
					w.destroy();
					FermataWebView f = createWebView(tctx);
					initWebView(f, addon, root);
					parent.addView(f, index, lp);
					fresh.add(f);
				}
				t.replaceWebViews(fresh);
				for (int i = 0; i < fresh.size(); i++) {
					String u = urls.get(i);
					if (u != null) fresh.get(i).loadUrl(u);
				}
				overlay.watch(a);
			});
			return;
		}

		String url = urlToLoadAfterProfileSwitch(old, addon);
		int index = parent.indexOfChild(old);
		ViewGroup.LayoutParams lp = old.getLayoutParams();
		Context ctx = root.getContext();

		MainActivityDelegate.getActivityDelegate(ctx).onSuccess(a -> {
			ProfileSwitchOverlay overlay = ProfileSwitchOverlay.show(parent);
			old.stopLoading();
			parent.removeView(old);
			old.destroy();

			FermataWebView fresh = createWebView(ctx);
			initWebView(fresh, addon, root);
			parent.addView(fresh, index, lp);
			fresh.loadUrl(url);
			overlay.watch(a);
		});
	}

	/** The URL the freshly profile-switched WebView should load -- by default, whatever page was
	 * open before the switch (falling back to the last-known URL), so a plain Browser-tab toggle
	 * just continues where you were, now on the new profile. */
	protected String urlToLoadAfterProfileSwitch(FermataWebView old, WebBrowserAddon addon) {
		String url = old.getUrl();
		return (url != null) ? url : addon.getLastUrl();
	}

	@Override
	public void onRefresh(BooleanConsumer refreshing) {
		FermataWebView v = getWebView();
		if (v != null) {
			FermataWebClient c = v.getWebViewClient();
			if (c != null) {
				c.loading = refreshing;
				v.reload();
			}
		}
	}

	@Override
	public void onPause() {
		super.onPause();
		if (!BuildConfig.AUTO) return;
		// Paused into picture-in-picture (see YoutubeFragment#onUserLeaveHint()): still on screen,
		// nothing is being interrupted, and dropping out of fullscreen would shrink the video to the
		// page's inline player inside an already tiny window.
		FragmentActivity act = getActivity();
		if ((act != null) && act.isInPictureInPictureMode()) {
			fullScreenOnResume = false;
			return;
		}
		onHostInterruptionStarted();
		FermataWebView v = getWebView();
		if (v == null) return;
		FermataChromeClient chrome = v.getWebChromeClient();
		if (chrome != null) {
			if (chrome.isFullScreen()) {
				DiagnosticLog.log(LogCat.VIDEO, "force-exit on pause");
				chrome.exitFullScreen();
				v.exitPageFullScreen(() -> {});
				fullScreenOnResume = true;
			} else {
				fullScreenOnResume = false;
			}
		}
	}

	/**
	 * The app is (or may be) losing the projected screen -- either the normal Fragment lifecycle
	 * saying so, or {@code MainCarActivity.onWindowFocusChanged(false)}, which is the ONLY signal an
	 * Android Auto display takeover (a reversing/360 camera, the car's own system briefly taking the
	 * screen) gives at all. Paired with {@link #onHostInterruptionEnded()}. Both are no-ops here --
	 * only {@code YoutubeFragment} currently has anything to recover -- and both can fire
	 * spuriously, repeatedly, or without their counterpart ever arriving, so an override must stay
	 * safe under all of that.
	 */
	public void onHostInterruptionStarted() {
	}

	/** Counterpart of {@link #onHostInterruptionStarted()} -- the app has the screen back. */
	public void onHostInterruptionEnded() {
	}

	@Override
	public void onResume() {
		super.onResume();
		if (BuildConfig.AUTO) onHostInterruptionEnded();
		if (!BuildConfig.AUTO || !fullScreenOnResume) return;
		FermataWebView v = getWebView();
		if (v == null) return;
		// Calling here onResume makes the video to not get freezed
		// when you switch to another app and go back to Fermata
		v.onResume();
		if (beginFullScreenRecovery()) recoverFullscreenVideo();
	}

	/**
	 * Best-effort recovery for an Android Auto display takeover (e.g. a car's camera overlay
	 * briefly taking the screen) that doesn't route through normal Activity/Fragment
	 * onPause()/onResume() -- see {@code MainCarActivity.onWindowFocusChanged}. Unlike
	 * onPause()/onResume() above, this fires only on the "we're back" signal and does the full
	 * exit+enter fullscreen rebuild in one shot, so it's a no-op if that signal never fires -- no
	 * risk of leaving the user stuck out of fullscreen from a routine, harmless focus blip.
	 * <p>
	 * Deliberately calls {@code enterFullScreen()} directly here rather than going through the
	 * overridable {@link #recoverFullscreenVideo()} hook: {@code onWindowFocusChanged}'s exact
	 * semantics under this car SDK aren't documented, and it stays armed for as long as a video
	 * sits paused -- confirmed on-device that routing it into {@code YoutubeFragment}'s
	 * reload-based recovery broke ordinary pause/resume under Android Auto (a stray focus event
	 * during a pause could silently reload the page). Keep this trigger doing only the safe,
	 * reversible thing it was originally built for. {@link #beginFullScreenRecovery()} still guards
	 * it against overlapping with {@link #onResume()}'s own recovery for the same interruption --
	 * see that method's doc comment.
	 */
	public void rebuildFullscreenVideoIfActive() {
		if (!BuildConfig.AUTO) return;
		FermataWebView v = getWebView();
		if (v == null) return;
		FermataChromeClient chrome = v.getWebChromeClient();
		if ((chrome == null) || !chrome.isFullScreen()) return;
		if (!beginFullScreenRecovery()) {
			DiagnosticLog.log(LogCat.VIDEO, "rebuild skipped (another recovery owns this cycle)");
			return;
		}
		// Worth tracing loudly: this tears the page out of fullscreen and puts it back, and YouTube's
		// player restarting around that resize is a candidate cause of the pause being investigated.
		DiagnosticLog.log(LogCat.VIDEO, "rebuild started (exit + re-enter)");
		v.onResume();
		chrome.exitFullScreen();
		MainActivityDelegate.getActivityDelegate(getContext()).onFailure(err -> endFullScreenRecovery())
				.onSuccess(a -> {
					// Safety net -- see FULLSCREEN_RECOVERY_TIMEOUT_MS's doc comment. A no-op if the
					// completion callback below already released the claim by the time this fires.
					a.postDelayed(this::endFullScreenRecovery, FULLSCREEN_RECOVERY_TIMEOUT_MS);
					a.post(() ->
							// Re-clear the page's own fullscreen state immediately before re-entering (not
							// just once, back at the exit above) and wait for confirmation -- see
							// FermataWebView#exitPageFullScreen() for why relying on the earlier exit alone
							// isn't enough to avoid a race.
							v.exitPageFullScreen(() -> chrome.enterFullScreen()
									.onCompletion((r, err) -> endFullScreenRecovery())));
				});
	}

	/**
	 * Re-enters fullscreen after one of the two recovery paths above tore it down -- just
	 * re-entering fullscreen on the existing page/video element, not currently overridden by any
	 * subclass (a YouTube-specific reload+reseek+resume recovery was tried here previously; it was
	 * dropped after being found, on-device, to leave the WebView's fullscreen tracking stuck -- see
	 * {@code FermataWebView#exitPageFullScreen()}). Always called behind
	 * {@link #beginFullScreenRecovery()}; ends with {@link #endFullScreenRecovery()} once the
	 * re-entry actually resolves.
	 */
	protected void recoverFullscreenVideo() {
		MainActivityDelegate.getActivityDelegate(getContext()).onFailure(err -> endFullScreenRecovery())
				.onSuccess(a -> {
					// Safety net -- see FULLSCREEN_RECOVERY_TIMEOUT_MS's doc comment. A no-op if the
					// completion callback below already released the claim by the time this fires.
					a.postDelayed(this::endFullScreenRecovery, FULLSCREEN_RECOVERY_TIMEOUT_MS);
					a.post(() -> {
						FermataWebView v = getWebView();
						if (v == null) {
							endFullScreenRecovery();
							return;
						}
						FermataChromeClient chrome = v.getWebChromeClient();
						if (chrome == null) {
							endFullScreenRecovery();
							return;
						}
						// See FermataWebView#exitPageFullScreen(): re-clear the page's own fullscreen state
						// right before asking it to re-enter, rather than relying on the earlier
						// onPause()-time exit having already taken effect -- a backgrounded WebView can
						// suspend/queue injected JS, so that exit and this enter could otherwise race in
						// either order.
						v.exitPageFullScreen(() -> chrome.enterFullScreen()
								.onCompletion((r, err) -> endFullScreenRecovery()));
					});
				});
	}

	/**
	 * Claims the right to run one fullscreen exit+enter recovery cycle -- returns {@code false}
	 * (do nothing) if one is either still in flight or finished too recently, so
	 * {@link #onResume()} and {@link #rebuildFullscreenVideoIfActive()} can't both run a full cycle
	 * for the same underlying interruption. "In flight" alone isn't enough: the two triggers aren't
	 * reliably ordered against each other under this car SDK, so a short grace period after
	 * completion also covers the case where the second trigger's delivery is merely delayed just
	 * past the first cycle's finish rather than genuinely concurrent with it.
	 */
	private boolean beginFullScreenRecovery() {
		if (fullScreenRecoveryInFlight) return false;
		if (fullScreenRecoveryEverCompleted &&
				(SystemClock.elapsedRealtime() - lastFullScreenRecoveryCompletedAt <
						FULLSCREEN_RECOVERY_GRACE_MS)) {
			return false;
		}
		fullScreenRecoveryInFlight = true;
		return true;
	}

	/** Releases the claim taken by {@link #beginFullScreenRecovery()}, win or lose. */
	private void endFullScreenRecovery() {
		DiagnosticLog.log(LogCat.VIDEO, "recovery cycle finished");
		fullScreenRecoveryInFlight = false;
		fullScreenRecoveryEverCompleted = true;
		lastFullScreenRecoveryCompletedAt = SystemClock.elapsedRealtime();
	}

	protected void registerListeners(MainActivityDelegate a) {
		a.addBroadcastListener(this, MainActivityListener.ACTIVITY_DESTROY);
		MainActivityPrefs.get().addBroadcastListener(privateModeListener = (store, prefs) -> {
			// WebBrowserAddon (a separate listener on the same prefs) only bumps this once the
			// relevant profile's cookies/site data have actually finished clearing -- switching the
			// WebView's profile any earlier would race that and could still load with stale data.
			if (!prefs.contains(MainActivityPrefs.PRIVATE_MODE_DATA_CLEARED_STAMP)) return;
			if (isHidden()) {
				// See profileSwitchPending's doc comment -- defer the actual (expensive) swap until
				// this fragment is shown again instead of running it now, in the background, behind
				// whatever fragment (e.g. Settings) the user is actually looking at.
				profileSwitchPending = true;
			} else {
				applyPrivateModeProfile();
			}
		});
	}

	@Override
	public void onHiddenChanged(boolean hidden) {
		super.onHiddenChanged(hidden);
		// The tab strip grows out of the tool bar each time the tab comes on screen.
		if (tabs != null) tabs.playEnter();
		if (hidden) return;

		if (profileSwitchPending) {
			profileSwitchPending = false;
			applyPrivateModeProfile();
		}

		// Reclaim MainActivityDelegate#getActiveVideoView() for this fragment's own video on the
		// way back in. Switching tabs only ever hide()/show()s fragments (see
		// ActivityDelegate#showFragment() -- nothing is destroyed or recreated), so if some other
		// tab's own video claimed it while this one was hidden -- or nothing re-claimed it at all,
		// e.g. after the Android Auto display-takeover recovery in
		// MainActivityDelegate#onActivityWindowFocusChanged -- returning to this tab left it stale
		// with nothing to naturally refresh it, since MainActivityDelegate#setVideoMode() is
		// otherwise only called on an actual fullscreen enter/exit. The fullscreen FAB
		// (Action#FULLSCREEN_TOGGLE) resolves purely through getActiveVideoView(), so a stale
		// reference there means it silently operates on the wrong view (or falls through to the
		// unrelated generic fullscreen-pref toggle) instead of this tab's actual video. A plain
		// (non-VideoView) browser fullscreen container -- see browser.xml's browserFullScreenView,
		// a bare FrameLayout -- has nothing to reclaim here.
		FermataWebView v = getWebView();
		FermataChromeClient chrome = (v != null) ? v.getWebChromeClient() : null;
		ViewGroup fsView = (chrome != null) ? chrome.getFullScreenView() : null;
		Log.d("onHiddenChanged(false): reclaiming active video view, v=", v, ", chrome=", chrome,
				", fullScreenView=", fsView);
		if (fsView instanceof VideoView vv) {
			MainActivityDelegate.get(requireContext()).setVideoMode(chrome.isFullScreen(), vv);
		}
	}

	protected void unregisterListeners(MainActivityDelegate a) {
		FermataWebView v = getWebView();
		WebBrowserAddon addon = getAddon();
		a.removeBroadcastListener(this);
		if (privateModeListener != null) {
			MainActivityPrefs.get().removeBroadcastListener(privateModeListener);
			privateModeListener = null;
		}
		if ((addon != null) && (v != null)) addon.getPreferenceStore().removeBroadcastListener(v);
	}

	@Override
	public void onActivityEvent(MainActivityDelegate a, long e) {
		if (e == ACTIVITY_DESTROY) unregisterListeners(a);
	}

	@Override
	public void setInput(Object input) {
		loadUrl(input.toString());
	}

	public void loadUrl(String url) {
		if (Uri.parse(url).getScheme() == null) {
			// Something like "example.com" is an address, anything else is a search.
			url = looksLikeAddress(url) ? "https://" + url : getSearchUrl() + url;
		}

		FermataWebView v = getWebView();

		if (v != null) {
			if (!(this instanceof YoutubeFragment) && isYoutubeUri(Uri.parse(url)) &&
					AddonManager.get().hasAddon(me.aap.fermata.R.id.youtube_fragment)) {
				String u = url;
				MainActivityDelegate.getActivityDelegate(requireContext()).onSuccess(a -> {
					if (a.showFragment(me.aap.fermata.R.id.youtube_fragment) instanceof YoutubeFragment f)
						f.loadUrl(u);
				});
			} else if (tabs != null) {
				tabs.navigate(url);
			} else {
				v.loadUrl(url);
			}
		} else {
			WebBrowserAddon addon = AddonManager.get().getAddon(WebBrowserAddon.class);
			if (addon != null) addon.setLastUrl(url);
		}
	}

	/** A single word with a dot and no spaces: "example.com" -- a web address, not a search. */
	private static boolean looksLikeAddress(String s) {
		String t = s.trim();
		return (t.indexOf(' ') == -1) && (t.indexOf('.') > 0) && !t.endsWith(".") &&
				!t.startsWith(".");
	}

	@Nullable
	public String getUrl() {
		if ((tabs != null) && tabs.isHomeShown()) return null;
		WebView v = getWebView();
		return (v == null) ? null : v.getUrl();
	}

	@Override
	public boolean isRootPage() {
		FermataWebView v = getWebView();
		if ((v == null) || (v.getWebChromeClient() == null)) return true;
		if (tabs != null) return !v.getWebChromeClient().isFullScreen() && !tabs.canGoBack();
		return !v.getWebChromeClient().isFullScreen() && !v.canGoBack();
	}

	@Override
	public boolean onBackPressed() {
		FermataWebView v = getWebView();
		if (v == null) return false;
		FermataChromeClient chrome = v.getWebChromeClient();

		if ((chrome != null) && chrome.isFullScreen()) {
			chrome.exitFullScreen();
			return true;
		}

		if (tabs != null) return tabs.goBack();

		if (v.canGoBack()) {
			v.goBack();
			return true;
		}

		return false;
	}

	@Override
	public ToolBarView.Mediator getToolBarMediator() {
		return WebToolBarMediator.getInstance();
	}

	@Nullable
	protected WebBrowserAddon getAddon() {
		return AddonManager.get().getAddon(WebBrowserAddon.class);
	}

	@Nullable
	protected FermataWebView getWebView() {
		View v = getView();
		return (v != null) ? v.findViewById(R.id.browserWebView) : null;
	}

	@Override
	public void contributeToNavBarMenu(OverlayMenu.Builder b) {
		WebBrowserAddon a = getAddon();
		FermataWebView v = getWebView();
		if ((a == null) || (v == null)) return;

		Context ctx = dynCtx(requireContext());
		Resources res = ctx.getResources();
		Resources.Theme theme = ctx.getTheme();
		b.addItem(me.aap.fermata.R.id.refresh,
				ResourcesCompat.getDrawable(res, me.aap.fermata.R.drawable.refresh, theme),
				res.getString(me.aap.fermata.R.string.refresh)).setHandler(this);

		FermataChromeClient chrome = v.getWebChromeClient();
		if (chrome == null) {
			// Nothing to fill the screen with.
		} else if (!chrome.isFullScreen()) {
			if (chrome.canEnterFullScreen()) {
				b.addItem(R.id.fullscreen,
						ResourcesCompat.getDrawable(res, R.drawable.fullscreen, theme),
						res.getString(R.string.full_screen)).setHandler(this);
			}
		} else {
			b.addItem(R.id.fullscreen_exit,
					ResourcesCompat.getDrawable(res, R.drawable.fullscreen_exit, theme),
					res.getString(R.string.full_screen_exit)).setHandler(this);
		}

		b.addItem(me.aap.fermata.R.id.bookmarks,
				ResourcesCompat.getDrawable(res, me.aap.fermata.R.drawable.bookmark_filled, theme),
				res.getText(me.aap.fermata.R.string.bookmarks)).setSubmenu(this::bookmarksMenu);

		contributeLibrary(b);
		MenuGroup.add(b, me.aap.fermata.R.id.menu_options, me.aap.fermata.R.drawable.web,
				me.aap.fermata.R.string.menu_options, this, g -> {
			me.aap.fermata.ui.activity.MainActivityPrefs mp =
					me.aap.fermata.ui.activity.MainActivityPrefs.get();
			g.addItem(me.aap.fermata.R.id.private_mode,
							ResourcesCompat.getDrawable(res, me.aap.fermata.R.drawable.private_mode, theme),
							res.getString(me.aap.fermata.R.string.private_mode))
					.setChecked(mp.isPrivateModeEnabled()).setHandler(this);

			if (isDesktopVersionSupported()) {
				g.addItem(R.id.desktop_version,
								ResourcesCompat.getDrawable(res, R.drawable.desktop, theme),
								res.getString(R.string.desktop_version)).setChecked(a.isDesktopVersion())
						.setHandler(this);
			}
			contributeOptions(g);
		});
	}

	/** Entries of the main menu between the page's own and Options. */
	protected void contributeLibrary(OverlayMenu.Builder b) {
	}

	/** More entries of the main menu's Options. */
	protected void contributeOptions(OverlayMenu.Builder b) {
	}

	protected boolean isDesktopVersionSupported() {
		return true;
	}

	@Override
	public boolean menuItemSelected(OverlayMenuItem item) {
		FermataWebView v = getWebView();
		if (v == null) return false;

		int id = item.getItemId();

		if (id == me.aap.fermata.R.id.refresh) {
			v.reload();
			return true;
		} else if (id == me.aap.fermata.R.id.private_mode) {
			me.aap.fermata.ui.activity.MainActivityPrefs mp =
					me.aap.fermata.ui.activity.MainActivityPrefs.get();
			mp.setPrivateModeEnabled(!mp.isPrivateModeEnabled());
			return true;
		} else if (id == R.id.desktop_version) {
			WebBrowserAddon addon = getAddon();
			if (addon != null) addon.setDesktopVersion(!addon.isDesktopVersion());
			return true;
		} else if (id == R.id.fullscreen || id == R.id.fullscreen_exit) {
			FermataChromeClient chrome = v.getWebChromeClient();
			if (chrome == null) return false;
			if (id == R.id.fullscreen) chrome.enterFullScreen();
			else chrome.exitFullScreen();
			return true;
		}

		return false;
	}

	public void bookmarksMenu(OverlayMenu.Builder b) {
		WebBrowserAddon a = getAddon();
		if (a == null) return;

		b.addItem(me.aap.fermata.R.id.bookmark_create, me.aap.fermata.R.string.create_bookmark)
				.setSubmenu(this::createBookmark);
		int i = 0;

		for (Map.Entry<String, String> e : a.getBookmarks().entrySet()) {
			b.addItem(UiUtils.getArrayItemId(i++), e.getValue()).setData(e.getKey())
					.setHandler(this::bookmarkSelected);
		}
	}

	private void createBookmark(OverlayMenu.Builder b) {
		FermataWebView v = getWebView();
		if (v == null) return;
		PreferenceStore store = new BasicPreferenceStore();
		PreferenceStore.Pref<Supplier<String>> name = PreferenceStore.Pref.s("name", v.getTitle());
		PreferenceStore.Pref<Supplier<String>> url = PreferenceStore.Pref.s("url", v.getUrl());

		PreferenceSet set = new PreferenceSet();
		set.addStringPref(o -> {
			o.store = store;
			o.pref = name;
			o.title = me.aap.fermata.R.string.bookmark_name;
		});
		set.addStringPref(o -> {
			o.store = store;
			o.pref = url;
			o.title = R.string.url;
		});

		set.addToMenu(b, true);
		b.setCloseHandlerHandler(m -> {
			WebBrowserAddon a = getAddon();
			if (a == null) return;
			String u = store.getStringPref(url);
			a.addBookmark(store.getStringPref(name), u);
			// The card of a bookmark made from the page it's showing gets that page's picture.
			if (tabs != null) {
				tabs.captureForBookmark(u);
				tabs.reloadHome();
			}
		});
	}

	private boolean bookmarkSelected(OverlayMenuItem item) {
		if (item.isLongClick()) {
			String url = item.getData();
			item.getMenu().show(b ->
					b.addItem(me.aap.fermata.R.id.bookmark_remove, me.aap.fermata.R.string.remove_bookmark)
							.setHandler(i -> {
								WebBrowserAddon a = getAddon();
								if (a != null) a.removeBookmark(url);
								BrowserBookmarks.deleteThumbnail(url);
								if (tabs != null) tabs.reloadHome();
								return true;
							})
			);
		} else {
			loadUrl(item.getData());
		}

		return true;
	}

	@Override
	public boolean isVoiceCommandsSupported() {
		return true;
	}

	@Override
	public void voiceCommand(VoiceCommand cmd) {
		String q = cmd.getQuery();

		if (cmd.isOpen()) {
			WebBrowserAddon a = getAddon();
			if (a != null) {
				for (Map.Entry<String, String> e : a.getBookmarks().entrySet()) {
					if (q.equalsIgnoreCase(e.getValue())) {
						loadUrl(e.getKey());
						return;
					}
				}
			}
		}

		try {
			var encoded =
					(VERSION.SDK_INT >= VERSION_CODES.TIRAMISU) ? URLEncoder.encode(q,
							StandardCharsets.UTF_8) :
							URLEncoder.encode(q, "UTF-8");
			var u = getSearchUrl() + encoded;
			loadUrl(u);
		} catch (UnsupportedEncodingException ex) {
			Log.e(ex, "Failed to encode query ", q);
		}
	}

	protected String getSearchUrl() {
		return "https://www.google.com/search?q=";
	}
}
