package me.aap.fermata.addon.web.yt;

import static me.aap.fermata.addon.web.FermataWebClient.isYoutubeUri;
import static me.aap.utils.async.Completed.completed;
import static me.aap.utils.async.Completed.completedVoid;
import static me.aap.utils.ui.activity.ActivityListener.FRAGMENT_CONTENT_CHANGED;

import android.app.PictureInPictureParams;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Rational;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.Keep;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.core.app.PictureInPictureModeChangedInfo;
import androidx.core.util.Consumer;
import androidx.fragment.app.FragmentActivity;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import me.aap.fermata.BuildConfig;
import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.addon.music.MusicTrackItem;
import me.aap.fermata.addon.web.FermataChromeClient;
import me.aap.fermata.addon.web.FermataWebView;
import me.aap.fermata.addon.web.R;
import me.aap.fermata.addon.web.WebBrowserAddon;
import me.aap.fermata.addon.web.WebBrowserFragment;
import me.aap.fermata.media.lib.DefaultMediaLib;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.service.FermataServiceUiBinder;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.view.ControlPanelView;
import me.aap.fermata.ytbrowse.YtBrowse;
import me.aap.fermata.ytdl.YtDownloadMenu;
import me.aap.fermata.ytdl.YtDownloads;
import me.aap.fermata.ui.view.VideoView;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.log.Log;
import me.aap.utils.ui.UiUtils;
import me.aap.utils.ui.fragment.ActivityFragment;
import me.aap.utils.ui.menu.OverlayMenu;
import me.aap.utils.ui.menu.OverlayMenuItem;
import me.aap.utils.ui.view.ToolBarView;

/**
 * @author Andrey Pavlenko
 */
@Keep
@SuppressWarnings("unused")
public class YoutubeFragment extends WebBrowserFragment implements FermataServiceUiBinder.Listener {
	static final String DEFAULT_URL = "https://m.youtube.com";
	private static final Set<String> DEFAULT_URLS = new HashSet<>(Arrays.asList(DEFAULT_URL, DEFAULT_URL + '/'));
	private static final String YT_VIDEO_VIEW_TAG = "yt_video_view_overlay";
	/**
	 * How far apart a page-side pause and the start of a host interruption may be and still be
	 * treated as the same event. Needed in both directions: the page can stop playing the moment the
	 * projected screen is taken away, before the app is told anything, and the app can equally be
	 * told first and the page's own "pause" event arrive a beat later.
	 */
	private static final long HOST_INTERRUPTION_PAUSE_GRACE_MS = 4000L;
	/**
	 * How long after regaining the screen to run each recovery check, cumulatively. The first is
	 * delayed because coming back also kicks off a fullscreen exit+enter rebuild (see {@link
	 * WebBrowserFragment#rebuildFullscreenVideoIfActive()}), which resizes the WebView, and YouTube's
	 * player reacts to a resize by restarting -- issuing play() into the middle of that is exactly
	 * what {@code YoutubeMediaEngine#paused()}'s retry guard exists to paper over. The later ones
	 * exist because a single check was never enough: that rebuild's own budget runs to 6s (see {@code
	 * WebBrowserFragment#FULLSCREEN_RECOVERY_TIMEOUT_MS}), and captured traces show the page settling
	 * well after the one 1.5s check had already run and concluded there was nothing to do.
	 */
	private static final long[] HOST_INTERRUPTION_CHECK_DELAYS_MS =
			{1500L, 2000L, 3000L, 4000L, 5000L, 5000L};
	/**
	 * How many times one recovery will ask the page to start playing again before it stops nudging
	 * and just watches. Spread over the first few checks above, leaving the rest of the window purely
	 * observational: a captured trace has the page taking eight seconds to honour a play() after a
	 * two-and-a-half-minute background, so the useful thing after a few attempts is patience, not
	 * more attempts.
	 */
	private static final int MAX_PAGE_RESTARTS = 3;
	/** Below this, a restored position isn't worth the seek (and risks fighting the page over a
	 * video that legitimately just started). */
	private static final long MIN_POSITION_TO_RESTORE_MS = 10000L;
	/** A page-side position under this counts as "the element was reset", not as real progress. */
	private static final long RESET_POSITION_MS = 3000L;
	private boolean playOnResume;
	private boolean hostInterrupted;
	private long hostInterruptionStartedAt;
	private long hostResumeOperation;
	/**
	 * What the page's own {@code <video>} element was playing, and how far into it, when the
	 * interruption began -- captured because an Android Auto display takeover can leave YouTube's
	 * player having torn down and rebuilt that element, in which case what comes back is a fresh one
	 * sitting at 0. Simply telling it to play from there would silently restart the video from the
	 * beginning (which is what a manual pause/play does today). Best effort: if the snapshot doesn't
	 * come back before the screen goes, nothing is restored and the recovery just plays from wherever
	 * the page is, exactly as before.
	 */
	private long interruptedPositionMs;
	@Nullable
	private String interruptedVideoId;
	/** Bumped once per interruption START, so a snapshot that only comes back after the screen is
	 * already back is still accepted (unlike {@link #hostResumeOperation}, which also moves on the
	 * way out and would discard exactly the answer the recovery needs). */
	private long hostInterruptionCount;
	/** Restarts spent by the recovery currently running -- see {@link #MAX_PAGE_RESTARTS}. */
	private int pageRestarts;
	/** See {@link YoutubeSearchPanel}. Created on first use, lives inside this fragment's view. */
	@Nullable
	private YoutubeSearchPanel searchPanel;
	/** onPause() let playback carry on because the app went into picture-in-picture -- see onStop(). */
	private boolean pipPlayback;
	/** Whether the search panel is (or is sliding) open, as opposed to sliding closed. */
	private boolean panelOpen;
	/** See {@link #onTouchDownOutsideTextField}. */
	private boolean closePanelAfterTap;
	/** See {@link #freezeVideoForPip}. */
	@Nullable
	private PipFreeze pipFreeze;
	@Nullable
	private Consumer<PictureInPictureModeChangedInfo> pipListener;
	private static boolean inPip;
	/** See {@link #getWebView()}. */
	@Nullable
	private YoutubeWebView webView;
	/** The app's own YouTube screens over the page, null while the page itself is what's shown. */
	@Nullable
	private YoutubeNativeView nativeView;
	/** They're only up for a channel, with the native YouTube setting off (or its web version asked for). */
	private boolean nativeOverlay;
	/** The web version was asked for: the native screens stay away until they're asked for again. */
	private boolean webShown;
	/** A video was picked on a channel opened over the page: it may go fullscreen over it. */
	private boolean overlayPicked;
	/** See {@link #showKeepingMusicMode}. */
	private boolean keepMusicMode;
	/** The page shows nothing but its player under the native screens, until one of them says where it goes. */
	private static final float[] PLAYER_ONLY = {0f, 0f, 1f, 1f};
	private static final long[] PIP_RESUME_CHECK_DELAYS_MS = {800L, 2000L, 4000L};
	private long pipResumeOperation;

	@Override
	public int getFragmentId() {
		return me.aap.fermata.R.id.youtube_fragment;
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
		return inflater.inflate(R.layout.youtube, container, false);
	}

	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
		YoutubeAddon addon = AddonManager.get().getAddon(YoutubeAddon.class);
		if (addon == null) return;

		String url;
		boolean pause;
		boolean quiet;

		if (state != null) {
			url = state.getString("url", DEFAULT_URL);
			pause = state.getBoolean("pause", false);
			quiet = !state.containsKey("pause") || pause;
		} else {
			url = DEFAULT_URL;
			pause = false;
			quiet = false;
		}

		// Without a connection the page would only show its error; the shared placeholder covers it and reloads it on return.
		if (view instanceof ViewGroup g) {
			me.aap.fermata.ui.view.NoNetworkView.attach(g, () -> {
				YoutubeWebView w = getWebView();
				MainActivityDelegate d = MainActivityDelegate.getActivityDelegate(view.getContext()).peek();
				if ((w != null) && (d != null) && !d.getMediaSessionCallback().isPlaying()) w.reload();
			});
		}
		MainActivityDelegate.getActivityDelegate(view.getContext()).onSuccess(a -> {
			YoutubeWebView webView = a.findViewById(R.id.ytWebView);
			initWebView(webView, addon, view);
			registerListeners(a);
			// Restored after the app was killed, with YouTube not playing back then (another engine had
			// the session, or it was paused): the reloaded video must not start by itself.
			if (quiet && !DEFAULT_URL.equals(url)) {
				YoutubeMediaEngine eng = webView.getEngine();
				if (eng != null) eng.quietRestoredPage();
			}
			webView.loadUrl(DEFAULT_URL);
			if (!DEFAULT_URL.equals(url)) a.post(() -> webView.loadUrl(url));
			updateNativeView();
			if (pause) {
				a.postDelayed(() -> {
					MediaSessionCallback cb = a.getMediaSessionCallback();
					if (cb.getEngine() instanceof YoutubeMediaEngine) cb.onPause();
				}, 3000L);
			}
		});
	}

	@Override
	public void onSaveInstanceState(@NonNull Bundle state) {
		super.onSaveInstanceState(state);
		String url = getUrl();
		if (url != null) state.putString("url", url);
		MainActivityDelegate a = MainActivityDelegate.getActivityDelegate(getContext()).peek();
		if (a == null) return;

		MediaSessionCallback cb = a.getMediaSessionCallback();
		if (cb.getEngine() instanceof YoutubeMediaEngine) state.putBoolean("pause", !cb.isPlaying());
	}

	// recoverFullscreenVideo() previously overrode WebBrowserFragment's plain "just re-enter
	// fullscreen" recovery with a page reload (plus a reseek and forced pause). That traded one bug
	// for another: it dropped playback on every routine Android Auto backgrounding, not just the
	// display-takeover freeze it was meant to catch, and even a more selective, health-probe-gated
	// version of it was found on-device to leave the WebView's fullscreen tracking stuck -- the
	// page's own document.fullscreenElement doesn't reliably clear from an app-initiated exit (see
	// FermataWebView#exitPageFullScreen(), now called from every force-exit site instead) -- which
	// blocked automatic recovery AND a manual re-tap of the fullscreen button alike, recoverable only
	// by restarting the app. No longer overridden: the base implementation (re-enter fullscreen on
	// the existing, already-loaded <video> element, no reload, no forced pause) is what runs here now.

	@Override
	public void onDestroyView() {
		MainActivityDelegate a = MainActivityDelegate.get(requireContext());
		// The WebView (and the YoutubeMediaEngine built around it) is about to be torn down along
		// with this view -- same situation as applyPrivateModeProfile() swapping the WebView below,
		// and the same fix applies: stop first, or the media session keeps pointing at an engine
		// tied to a dead WebView (e.g. after a theme switch recreates the Activity) until a new
		// video happens to start playing. Without this, the control panel/video menu built from
		// that stale engine stays showing and its actions (e.g. "Audio effects") can end up running
		// against an already-destroyed Activity.
		MediaSessionCallback cb = a.getMediaSessionCallback();
		if (cb.getEngine() instanceof YoutubeMediaEngine) cb.onStop();
		// The app's own fullscreen has the page's WebView in the overlay removed below: back here first.
		YoutubeWebView w = getWebView();
		if ((w != null) && (w.getWebChromeClient() instanceof YoutubeChromeClient c) && c.isAppFullScreen()) {
			c.exitFullScreen();
		}
		webView = null;
		unregisterListeners(a);
		onPipModeChanged(false);
		removeVideoViewOverlay(a);
		if (panelOpen) coverControlPanel(false);
		searchPanel = null;
		panelOpen = false;
		if (nativeView != null) nativeView.closeAll();
		nativeView = null;
		super.onDestroyView();
	}

	@Override
	protected FermataWebView createWebView(Context ctx) {
		YoutubeWebView v = new YoutubeWebView(ctx);
		v.setId(R.id.ytWebView);
		return v;
	}

	@Override
	protected void initWebView(FermataWebView webView, WebBrowserAddon addon, View root) {
		applyProfile(webView);
		YoutubeWebView yt = (YoutubeWebView) webView;
		this.webView = yt;
		MainActivityDelegate a = MainActivityDelegate.get(root.getContext());
		VideoView videoView = getOrCreateVideoViewOverlay(a);
		YoutubeWebClient webClient = new YoutubeWebClient();
		YoutubeChromeClient chromeClient = new YoutubeChromeClient(yt, videoView);
		yt.init(addon, webClient, chromeClient);
		YoutubeNativeView n = nativeView;
		if (n == null) return;
		// Private Mode switched: a new page, and nothing of the other account's stays on screen.
		if (!nativeOverlay) yt.setInlineFill(PLAYER_ONLY);
		n.post(() -> {
			if (nativeView != n) return;
			if (nativeOverlay) closeNativeView();
			else n.accountChanged();
		});
	}

	@Override
	protected void applyPrivateModeProfile() {
		// Swapping the WebView drops whatever JS interface/media engine was tied to the old
		// instance -- stop playback first so the media session doesn't keep pointing at it.
		MediaSessionCallback cb = MainActivityDelegate.get(requireContext()).getMediaSessionCallback();
		if (cb.getEngine() instanceof YoutubeMediaEngine) cb.onStop();

		// Also drop out of fullscreen first -- the video-view overlay outlives the WebView swap
		// (it's reused via getOrCreateVideoViewOverlay()), so leaving it up would keep showing the
		// old instance's last frame over a WebView that no longer has any content backing it.
		FermataWebView v = getWebView();
		if (v != null) {
			FermataChromeClient chrome = v.getWebChromeClient();
			if ((chrome != null) && chrome.isFullScreen()) chrome.exitFullScreen();
		}

		super.applyPrivateModeProfile();
	}

	@Override
	protected String urlToLoadAfterProfileSwitch(FermataWebView old, WebBrowserAddon addon) {
		// A Private Mode switch should always land on a clean homepage, even mid-video (including
		// fullscreen playback) -- reloading the same video would undercut the fresh,
		// no-recommendations session Private Mode is supposed to start.
		return DEFAULT_URL;
	}

	// YouTube's fullscreen custom view used to live nested inside this fragment's own layout, so
	// showing the app's control panel (which shrinks the fragment's container to make room for it)
	// also shrank the video, letterboxing it. Host the video as a full-window overlay directly on
	// the activity's root instead, so it keeps its own size regardless of the control panel/bars.
	private VideoView getOrCreateVideoViewOverlay(MainActivityDelegate a) {
		ConstraintLayout root = a.findViewById(me.aap.fermata.R.id.main_activity);
		View existing = root.findViewWithTag(YT_VIDEO_VIEW_TAG);
		if (existing instanceof VideoView) return (VideoView) existing;

		YoutubeVideoView v = new YoutubeVideoView(root.getContext(), null);
		v.setTag(YT_VIDEO_VIEW_TAG);
		v.setVisibility(View.GONE);
		// Whatever this overlay is crossfading over/under -- the page on the way into fullscreen, the
		// next video's player on the way between videos -- there is a moment where nothing has been
		// drawn into it yet, and an unpainted view shows whatever is behind it. Black is the only
		// backdrop that reads as a deliberate dissolve rather than a flash.
		v.setBackgroundColor(Color.BLACK);
		// Below control_panel/floating_button/menus (elevation 10dp) so they still show over the
		// video, but above the rest of the app chrome (toolbar/nav bar/body, elevation 0).
		v.setElevation(UiUtils.toPx(root.getContext(), 5));

		ConstraintLayout.LayoutParams lp = new ConstraintLayout.LayoutParams(0, 0);
		lp.topToTop = ConstraintLayout.LayoutParams.PARENT_ID;
		lp.bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID;
		lp.startToStart = ConstraintLayout.LayoutParams.PARENT_ID;
		lp.endToEnd = ConstraintLayout.LayoutParams.PARENT_ID;
		root.addView(v, lp);
		return v;
	}

	private void removeVideoViewOverlay(MainActivityDelegate a) {
		if (a == null) return;
		ConstraintLayout root = a.findViewById(me.aap.fermata.R.id.main_activity);
		if (root == null) return;
		View v = root.findViewWithTag(YT_VIDEO_VIEW_TAG);
		if (v == null) return;
		// Drop the chrome client hook with the view, or the fullscreen action would keep poking a
		// dead WebView instead of falling back to the app's own fullscreen once we're gone.
		if (v instanceof VideoView vv) vv.setNativeFullscreen(null);
		root.removeView(v);
	}

	@Override
	protected void registerListeners(MainActivityDelegate a) {
		super.registerListeners(a);
		a.getMediaServiceBinder().addBroadcastListener(this);
	}

	protected void unregisterListeners(MainActivityDelegate a) {
		super.unregisterListeners(a);
		a.getMediaServiceBinder().removeBroadcastListener(this);
	}

	/**
	 * An Android Auto host interruption (a reversing/360 camera overlay, the car's own system taking
	 * the projected screen) leaves YouTube playback stopped and nothing to ever start it again: the
	 * page stops the {@code <video>} element on its own -- the app's media session never issues a
	 * pause, and {@code YoutubeMediaEngine} deliberately holds no audio focus, so none of the usual
	 * "resume when the interruption is over" machinery is even in play -- and the resulting DOM
	 * "pause" event reaches {@code YoutubeMediaEngine#paused()}, which faithfully mirrors it into the
	 * media session. Recovery for that (and for anything else that briefly takes the screen and
	 * leaves the page paused) starts here: remember that this interruption began, and whether
	 * playback was live going into it.
	 * <p>
	 * Only arms; nothing is resumed until {@link #onHostInterruptionEnded()}, and only then if the
	 * pause really was the page's own (never a pause the user or the car's transport controls asked
	 * for -- see {@code YoutubeMediaEngine#getLastExternalPauseTime()}).
	 */
	@Override
	public void onHostInterruptionStarted() {
		if (!BuildConfig.AUTO || hostInterrupted) return;
		Context ctx = getContext();
		if (ctx == null) return;
		MainActivityDelegate a = MainActivityDelegate.getActivityDelegate(ctx).peek();
		if (a == null) return;
		long now = SystemClock.elapsedRealtime();
		if (!wasYoutubePlaying(a, now)) {
			DiagnosticLog.log(LogCat.INTERRUPT, "started, nothing to recover (YouTube not playing)");
			return;
		}
		DiagnosticLog.log(LogCat.INTERRUPT, "started, armed for resume");
		hostInterrupted = true;
		hostInterruptionStartedAt = now;
		// Cancels any resume still pending from a previous interruption -- see
		// reconcileAfterHostInterruption().
		hostResumeOperation++;
		snapshotPlaybackPosition(a);
	}

	/** See {@link #interruptedPositionMs}. */
	private void snapshotPlaybackPosition(MainActivityDelegate a) {
		interruptedPositionMs = 0;
		interruptedVideoId = null;
		long n = ++hostInterruptionCount;
		if (!(a.getMediaSessionCallback().getEngine() instanceof YoutubeMediaEngine eng)) return;
		eng.getPageState().onSuccess(st -> {
			// Only a newer interruption invalidates this -- the answer routinely arrives after the
			// screen is already back, which is precisely when it gets used.
			if ((n != hostInterruptionCount) || !st.hasVideo) return;
			interruptedPositionMs = st.positionMs;
			interruptedVideoId = st.videoId;
		});
	}

	@Override
	public void onHostInterruptionEnded() {
		if (!BuildConfig.AUTO || !hostInterrupted) return;
		DiagnosticLog.log(LogCat.INTERRUPT, "ended, resume check scheduled");
		hostInterrupted = false;
		long startedAt = hostInterruptionStartedAt;
		hostInterruptionStartedAt = 0;
		long op = ++hostResumeOperation;
		pageRestarts = 0;
		scheduleHostInterruptionCheck(op, startedAt, 0);
	}

	private void scheduleHostInterruptionCheck(long op, long startedAt, int attempt) {
		Context ctx = getContext();
		if (ctx == null) return;
		MainActivityDelegate.getActivityDelegate(ctx)
				.onSuccess(a -> a.postDelayed(() -> reconcileAfterHostInterruption(a, op, startedAt, attempt),
						HOST_INTERRUPTION_CHECK_DELAYS_MS[attempt]));
	}

	/**
	 * Puts playback back the way the interruption found it -- and, crucially, decides that against
	 * what the PAGE is actually doing rather than against what the media session believes.
	 * <p>
	 * The session's belief is not evidence here. A display takeover can leave YouTube's player having
	 * torn down and rebuilt its {@code <video>} element, and a freshly built element is simply paused
	 * at 0 -- it never fired a "pause" event, because as far as the DOM is concerned nothing paused;
	 * the thing that was playing stopped existing. Nothing else in this addon reports page state
	 * unprompted either ({@code YoutubeWebView#attachListeners()} only announces an element it finds
	 * already playing), so the session sails on saying PLAYING while the screen sits frozen -- the
	 * exact reported symptom, control panel showing playback that isn't happening, and previously
	 * unrecoverable because this method's first act was to believe it and return ("resume not needed:
	 * already playing"). Asking the page closes that hole by construction.
	 * <p>
	 * Runs up to {@code HOST_INTERRUPTION_CHECK_DELAYS_MS.length} times and stops as soon as the page
	 * confirms it is playing. Every outcome is verified, the resume included: asking for playback and
	 * assuming it happened is the same mistake as asking the session -- a trace has an
	 * interruption-triggered resume followed by thirty seconds of nothing, the page simply never
	 * having started, with no further check to notice. If the last check still finds them
	 * disagreeing, the session is corrected to PAUSED instead -- worst case the user taps play once,
	 * on controls that are at least telling the truth.
	 */
	private void reconcileAfterHostInterruption(MainActivityDelegate a, long op, long startedAt,
																							int attempt) {
		if ((op != hostResumeOperation) || isHidden() || (getView() == null)) {
			DiagnosticLog.log(LogCat.INTERRUPT, "resume skipped: superseded or fragment gone");
			return;
		}
		FermataServiceUiBinder b = a.getMediaServiceBinder();
		if (!YoutubeMediaEngine.isYoutubeItem(b.getCurrentItem())) {
			DiagnosticLog.log(LogCat.INTERRUPT, "resume skipped: current item is not YouTube");
			return;
		}
		MediaSessionCallback cb = a.getMediaSessionCallback();
		if (!(cb.getEngine() instanceof YoutubeMediaEngine eng)) {
			DiagnosticLog.log(LogCat.INTERRUPT, "resume skipped: engine is not YoutubeMediaEngine");
			return;
		}
		// The last pass never restarts anything -- it only decides. Restarting and then, in the same
		// pass, concluding from the same (necessarily pre-restart) reading that the restart failed
		// would have it immediately pause what it just asked to play.
		boolean verdictPass = attempt >= HOST_INTERRUPTION_CHECK_DELAYS_MS.length - 1;

		eng.getPageState().onCompletion((st, err) -> {
			if (op != hostResumeOperation) return;
			if (err != null) Log.d(err, "Failed to read the YouTube page's playback state");
			// A missing answer (the JS bridge didn't come back, or there is no <video> element yet
			// mid-rebuild) is "don't know", never "it's fine" -- it just means try again.
			boolean known = (err == null) && (st != null) && st.hasVideo;
			boolean pageStalled = known && st.paused && !st.ended;

			// The page is running: whatever this recovery was for, it is over. The session follows off
			// the page's own "playing" event if it hasn't already.
			if (known && !st.paused) {
				DiagnosticLog.log(LogCat.INTERRUPT, "settled: page is playing");
				return;
			}

			if (pageStalled && !verdictPass && (pageRestarts < MAX_PAGE_RESTARTS)) {
				long restore = positionToRestore(st);
				if (b.isPlaying()) {
					pageRestarts++;
					DiagnosticLog.logAndToast(LogCat.INTERRUPT, "page stalled while session says PLAYING", "id=" + st.videoId, "pos=" + st.positionMs, "restorePos=" + restore);
					eng.resumePageAfterInterruption(restore);
				} else {
					long pausedAt = eng.getLastExternalPauseTime();
					// 0 means the last pause was the app's own -- the user (or the car's transport
					// controls) asked for it, so it stays. Anything older than the interruption is some
					// earlier pause the user has been sitting on, not something this interruption
					// caused. Either way there is nothing here to recover, now or on a later pass.
					if ((pausedAt == 0) || (pausedAt < startedAt - HOST_INTERRUPTION_PAUSE_GRACE_MS)) {
						DiagnosticLog.log(LogCat.INTERRUPT, "resume skipped: pause was not this interruption's", "pausedAt=" + pausedAt, "startedAt=" + startedAt);
						return;
					}
					pageRestarts++;
					Log.i("Resuming YouTube playback paused by a host interruption");
					DiagnosticLog.logAndToast(LogCat.INTERRUPT, "resuming playback", "restorePos=" + restore);
					// The page first and the session second, both. cb.onPlay() alone was what this
					// used to do, and it reaches the page only as a bare play() on whatever element
					// querySelector finds -- which after a long background is routinely one the player
					// has already abandoned, so nothing actually started (see resumeAt()). Doing the
					// page's half through the player object, and seeking before playing so a reset
					// element doesn't audibly restart from zero, is what makes the resume stick;
					// cb.onPlay() is still needed for the session's own state, and its own redundant
					// play() is a no-op by then.
					eng.resumePageAfterInterruption(restore);
					cb.onPlay();
				}
			}

			if (!verdictPass) {
				scheduleHostInterruptionCheck(op, startedAt, attempt + 1);
				return;
			}
			// Only on a definite reading -- an unanswered probe is not grounds for overriding
			// anything.
			if (b.isPlaying() && pageStalled) {
				// Out of attempts with the two still disagreeing. Leaving the session claiming PLAYING
				// is the worst of the available outcomes: the controls lie, and the play button (which
				// is showing as pause) does nothing useful. Say PAUSED, which is at least true and
				// which makes a single tap on play work.
				DiagnosticLog.logAndToast(LogCat.INTERRUPT, "giving up, marking playback paused");
				cb.onPause();
			}
		});
	}

	/**
	 * Where {@link #reconcileAfterHostInterruption} should resume from, or a negative value for
	 * "wherever the page already is". Only overrides the page when the page has clearly lost its
	 * place: same video as before the interruption, the element sitting at (or near) zero, and a
	 * pre-interruption position actually worth going back to.
	 */
	private long positionToRestore(YoutubeWebView.PageState st) {
		if ((interruptedVideoId == null) || !interruptedVideoId.equals(st.videoId)) return -1;
		if (interruptedPositionMs < MIN_POSITION_TO_RESTORE_MS) return -1;
		if (st.positionMs >= RESET_POSITION_MS) return -1;
		return interruptedPositionMs;
	}

	/**
	 * Whether YouTube playback is live right now, or was until a page-side pause moments ago --
	 * covering the case where the page already stopped before the app was told the screen was gone.
	 */
	private boolean wasYoutubePlaying(MainActivityDelegate a, long now) {
		FermataServiceUiBinder b = a.getMediaServiceBinder();
		if (!YoutubeMediaEngine.isYoutubeItem(b.getCurrentItem())) return false;
		if (b.isPlaying()) return true;
		if (!(a.getMediaSessionCallback().getEngine() instanceof YoutubeMediaEngine eng)) return false;
		long pausedAt = eng.getLastExternalPauseTime();
		return (pausedAt != 0) && ((now - pausedAt) < HOST_INTERRUPTION_PAUSE_GRACE_MS);
	}

	/**
	 * Leaving the app (home, recents) while a YouTube video is playing: keep it going on screen in
	 * picture-in-picture, as the fullscreen video, instead of pausing it (see {@link #onPause()}).
	 * Phone only -- the car screen has no such thing, and on Android Auto playback already carries
	 * on in the background. Playing as music (the Music tab) has nothing to show, so no window.
	 */
	@Override
	public void onUserLeaveHint() {
		Context ctx = getContext();
		FragmentActivity act = getActivity();
		if ((ctx == null) || (act == null) || isHidden() || MusicPlayer.isYoutubeAudioMode()) return;
		MainActivityDelegate a = MainActivityDelegate.getActivityDelegate(ctx).peek();
		if ((a == null) || a.isCarActivity()) return;
		FermataServiceUiBinder b = a.getMediaServiceBinder();
		if (!YoutubeMediaEngine.isYoutubeItem(b.getCurrentItem()) || !b.isPlaying()) return;

		hideSearchPanel();
		FermataWebView v = getWebView();
		FermataChromeClient chrome = (v != null) ? v.getWebChromeClient() : null;
		if ((chrome != null) && !chrome.isFullScreen() && !DEFAULT_URLS.contains(getUrl())) {
			chrome.enterFullScreen();
		}

		// Before the window shrinks -- see freezeVideoForPip().
		freezeVideoForPip(a);
		if (pipListener == null) {
			pipListener = info -> onPipModeChanged(info.isInPictureInPictureMode());
			act.addOnPictureInPictureModeChangedListener(pipListener);
		}

		boolean entered = false;
		try {
			PictureInPictureParams.Builder pb = new PictureInPictureParams.Builder()
					.setAspectRatio(new Rational(16, 9));
			Rect hint = pipSourceRect(a);
			if (hint != null) pb.setSourceRectHint(hint);
			entered = act.enterPictureInPictureMode(pb.build());
			DiagnosticLog.log(LogCat.YT, "picture-in-picture", "entered=" + entered);
		} catch (Exception ex) {
			// Turned off for this app in the system settings, or not supported on this device.
			Log.d(ex, "Picture-in-picture is not available");
		}
		if (!entered) onPipModeChanged(false);
	}

	/**
	 * Going into picture-in-picture can still leave the page paused on its own: entering fullscreen
	 * on the way (a resize YouTube's player answers by restarting) lands at the same moment the
	 * window shrinks. The user never asked for that pause, so for a few seconds after entering, a
	 * page-side pause is undone -- a pause from the PiP window's own button (or any other transport
	 * control) is the app's, and left alone.
	 */
	private void resumeIfPausedByPip(MainActivityDelegate a, long op) {
		if (!inPip || (op != pipResumeOperation)) return;
		MediaSessionCallback cb = a.getMediaSessionCallback();
		if (!(cb.getEngine() instanceof YoutubeMediaEngine eng)) return;
		eng.getPageState().onSuccess(st -> {
			if (!inPip || (op != pipResumeOperation) || (st == null) || !st.hasVideo) return;
			if (!st.paused || st.ended) return;
			boolean pageOwnPause = cb.isPlaying() || (eng.getLastExternalPauseTime() != 0);
			if (!pageOwnPause) return;
			DiagnosticLog.log(LogCat.YT, "PiP: page paused on its own, resuming");
			eng.resumePageAfterInterruption(-1);
			if (!cb.isPlaying()) cb.onPlay();
		});
	}

	/** Whether the app is showing a YouTube video in picture-in-picture right now. */
	static boolean isInPictureInPicture() {
		return inPip;
	}

	private void onPipModeChanged(boolean pip) {
		inPip = pip;
		if (pip) {
			if (pipFreeze != null) pipFreeze.applyScale();
			long op = ++pipResumeOperation;
			for (long delay : PIP_RESUME_CHECK_DELAYS_MS) {
				MainActivityDelegate.getActivityDelegate(requireContext())
						.onSuccess(a -> a.postDelayed(() -> resumeIfPausedByPip(a, op), delay));
			}
			return;
		}
		pipResumeOperation++;
		unfreezeVideoAfterPip();
		FragmentActivity act = getActivity();
		if ((act != null) && (pipListener != null)) {
			act.removeOnPictureInPictureModeChangedListener(pipListener);
		}
		pipListener = null;
	}

	/**
	 * The 16:9 area of the screen the video fills now, for the system's animation into the PiP
	 * window -- so it grows out of the picture instead of cross-fading from the whole app.
	 */
	@Nullable
	private static Rect pipSourceRect(MainActivityDelegate a) {
		View root = a.findViewById(me.aap.fermata.R.id.main_activity);
		Rect r = new Rect();
		if ((root == null) || !root.getGlobalVisibleRect(r) || r.isEmpty()) return null;
		int w = r.width();
		int h = r.height();
		if (w * 9 > h * 16) w = h * 16 / 9;
		else h = w * 9 / 16;
		int left = r.left + (r.width() - w) / 2;
		int top = r.top + (r.height() - h) / 2;
		return new Rect(left, top, left + w, top + h);
	}

	/**
	 * Keeps the video at the size it has now, and just scales its picture down into the PiP window.
	 * <p>
	 * YouTube's player pauses itself once it's laid out smaller than its minimum player size (200px
	 * in CSS pixels), which a PiP window almost always is -- that was the "window too small" pause:
	 * the page stopped the moment the window shrank, and only resumed after the window was dragged
	 * bigger. A layout at the original size and a view-level scale is invisible to the page: it
	 * keeps laying out (and playing) exactly as before, only drawn smaller.
	 * <p>
	 * The video overlay is also lifted above every piece of app chrome (control panel, floating
	 * buttons, info overlay), so the PiP window shows only the video.
	 */
	private void freezeVideoForPip(MainActivityDelegate a) {
		if (pipFreeze != null) return;
		ConstraintLayout root = a.findViewById(me.aap.fermata.R.id.main_activity);
		if ((root == null) || (root.getWidth() == 0) || (root.getHeight() == 0)) return;
		PipFreeze f = new PipFreeze(root, root.findViewWithTag(YT_VIDEO_VIEW_TAG),
				// Part of the overlay already in the app's own fullscreen: scaled with it.
				isAppFullScreen() ? null : getWebView());
		f.freeze(UiUtils.toPx(root.getContext(), 50));
		pipFreeze = f;
	}

	private boolean isAppFullScreen() {
		YoutubeWebView w = getWebView();
		return (w != null) && (w.getWebChromeClient() instanceof YoutubeChromeClient c) && c.isAppFullScreen();
	}

	private void unfreezeVideoAfterPip() {
		PipFreeze f = pipFreeze;
		pipFreeze = null;
		if (f != null) f.unfreeze();
	}

	/** See {@link #freezeVideoForPip}. */
	private static final class PipFreeze {
		final ConstraintLayout root;
		@Nullable
		final View overlay;
		@Nullable
		final View web;
		final int width;
		final int height;
		final View.OnLayoutChangeListener scaler;
		int overlayLpWidth;
		int overlayLpHeight;
		float overlayElevation;
		int webLpWidth;
		int webLpHeight;
		int webWidth;
		int webHeight;

		PipFreeze(ConstraintLayout root, @Nullable View overlay, @Nullable View web) {
			this.root = root;
			this.overlay = overlay;
			this.web = web;
			width = root.getWidth();
			height = root.getHeight();
			scaler = (v, l, t, r, b, ol, ot, or, ob) -> applyScale();
		}

		void freeze(float elevation) {
			if (overlay != null) {
				ViewGroup.LayoutParams lp = overlay.getLayoutParams();
				overlayLpWidth = lp.width;
				overlayLpHeight = lp.height;
				lp.width = width;
				lp.height = height;
				overlay.setLayoutParams(lp);
				overlayElevation = overlay.getElevation();
				overlay.setElevation(elevation);
				// Still constrained to all four parent edges, so it stays centred when the window
				// shrinks under it -- scaling around its own centre keeps the picture filling the window.
				overlay.setPivotX(width / 2f);
				overlay.setPivotY(height / 2f);
			}
			if ((web != null) && (web.getWidth() > 0) && (web.getHeight() > 0)) {
				ViewGroup.LayoutParams lp = web.getLayoutParams();
				webLpWidth = lp.width;
				webLpHeight = lp.height;
				webWidth = web.getWidth();
				webHeight = web.getHeight();
				lp.width = webWidth;
				lp.height = webHeight;
				web.setLayoutParams(lp);
				web.setPivotX(0);
				web.setPivotY(0);
			}
			root.addOnLayoutChangeListener(scaler);
		}

		void applyScale() {
			int w = root.getWidth();
			int h = root.getHeight();
			if ((w == 0) || (h == 0)) return;
			if (overlay != null) {
				// The picture is a 16:9 band in the middle of the frozen overlay (a short strip of it on
				// a portrait phone, with black above and below): scale that band to fill the window,
				// the window clips the rest. Scaling the whole overlay to fit instead left the
				// portrait picture tiny in the middle of the landscape window.
				float bandW = Math.min(width, height * 16f / 9f);
				float bandH = bandW * 9f / 16f;
				float s = Math.min(w / bandW, h / bandH);
				overlay.setScaleX(s);
				overlay.setScaleY(s);
			}
			if ((web != null) && (webWidth > 0) && (web.getParent() instanceof View p) &&
					(p.getWidth() > 0)) {
				float s = Math.min(1f, Math.min(p.getWidth() / (float) webWidth,
						p.getHeight() / (float) webHeight));
				web.setScaleX(s);
				web.setScaleY(s);
			}
		}

		void unfreeze() {
			root.removeOnLayoutChangeListener(scaler);
			if (overlay != null) {
				ViewGroup.LayoutParams lp = overlay.getLayoutParams();
				lp.width = overlayLpWidth;
				lp.height = overlayLpHeight;
				overlay.setLayoutParams(lp);
				overlay.setElevation(overlayElevation);
				overlay.setScaleX(1f);
				overlay.setScaleY(1f);
			}
			if ((web != null) && (webWidth > 0)) {
				ViewGroup.LayoutParams lp = web.getLayoutParams();
				lp.width = webLpWidth;
				lp.height = webLpHeight;
				web.setLayoutParams(lp);
				web.setScaleX(1f);
				web.setScaleY(1f);
			}
		}
	}

	@Override
	public void onStop() {
		super.onStop();
		// The picture-in-picture window was closed: the user is done watching, so stop here the way
		// leaving the app always has (on Android Auto builds playback always carries on instead).
		if (!pipPlayback) return;
		pipPlayback = false;
		onPipModeChanged(false);
		if (BuildConfig.AUTO) return;
		MainActivityDelegate.getActivityDelegate(getContext()).onSuccess(a -> {
			FermataServiceUiBinder b = a.getMediaServiceBinder();
			if (YoutubeMediaEngine.isYoutubeItem(b.getCurrentItem()) && b.isPlaying()) {
				b.getMediaSessionCallback().onPause();
			}
		});
	}

	@Override
	public void onPause() {
		FragmentActivity act = getActivity();
		if ((act != null) && act.isInPictureInPictureMode()) {
			// Still on screen, in its own window -- see onUserLeaveHint().
			pipPlayback = true;
			playOnResume = false;
		} else if (!BuildConfig.AUTO) {
			MainActivityDelegate.getActivityDelegate(getContext()).onSuccess(a -> {
				FermataServiceUiBinder b = a.getMediaServiceBinder();
				if (YoutubeMediaEngine.isYoutubeItem(b.getCurrentItem()) && b.isPlaying()) {
					b.getMediaSessionCallback().onPause();
					playOnResume = true;
				} else {
					playOnResume = false;
				}
			});
		}
		super.onPause();
	}

	@Override
	public void onResume() {
		super.onResume();
		pipPlayback = false;
		if (BuildConfig.AUTO || !playOnResume) return;
		playOnResume = false;
		MainActivityDelegate.getActivityDelegate(getContext()).onSuccess(a -> {
			FermataServiceUiBinder b = a.getMediaServiceBinder();
			if (YoutubeMediaEngine.isYoutubeItem(b.getCurrentItem())) {
				b.getMediaSessionCallback().onPlay();
			}
		});
	}

	public void loadUrl(String url) {
		FermataWebView v = getWebView();
		if (v == null) return;
		YoutubeNativeView n = nativeView;
		if (n != null) {
			String id = YoutubeVideoItem.extractVideoId(url);
			if (id != null) {
				// From Favorites, a playlist, a link: its page comes up with it, unless it only plays as music.
				if (isNativeInline() && !isHidden() && !MusicPlayer.isYoutubeAudioMode()) n.openWatch(id, null, true);
			} else if (!DEFAULT_URLS.contains(url)) {
				Uri u = Uri.parse(url);
				String q = u.isHierarchical() ? u.getQueryParameter("search_query") : null;
				if ((q != null) && !q.isEmpty() && !nativeOverlay) {
					n.search(q);
					return;
				}
				// Signing in, a pasted link: only the page can show it.
				webShown |= !nativeOverlay;
				closeNativeView();
			}
		}
		v.loadUrl(url);
	}

	// ---------------------------------------------------------------------------------------------
	// The native YouTube screens, see YoutubeNativeView

	/** Puts the native screens up, or takes them down, as the setting says. */
	private void updateNativeView() {
		YoutubeAddon addon = (YoutubeAddon) getAddon();
		if ((addon == null) || (getView() == null)) return;
		boolean want = addon.isNativeUi() && !webShown;
		if (want && ((nativeView == null) || nativeOverlay)) {
			closeNativeView();
			YoutubeNativeView n = createNativeView();
			if (n == null) return;
			nativeOverlay = false;
			YoutubeWebView w = getWebView();
			if (w != null) w.setInlineFill(PLAYER_ONLY);
			n.home();
		} else if (!want && (nativeView != null) && !nativeOverlay) {
			closeNativeView();
		}
	}

	@Nullable
	private YoutubeNativeView createNativeView() {
		if (!(getView() instanceof ViewGroup root)) return null;
		YoutubeNativeView n = new YoutubeNativeView(root.getContext(), this, MainActivityDelegate.get(root.getContext()));
		root.addView(n, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.MATCH_PARENT));
		return nativeView = n;
	}

	private void closeNativeView() {
		YoutubeNativeView n = nativeView;
		if (n == null) return;
		nativeView = null;
		nativeOverlay = false;
		n.closeAll();
		if (n.getParent() instanceof ViewGroup p) p.removeView(n);
		YoutubeWebView w = getWebView();
		if (w != null) w.setInlineFill(null);
		nativeScreenChanged();
	}

	/** Videos play on their own page, with the details and suggestions, rather than straight in fullscreen. */
	private boolean isNativeInline() {
		if ((nativeView == null) || nativeOverlay) return false;
		YoutubeAddon addon = (YoutubeAddon) getAddon();
		Context ctx = getContext();
		return (addon != null) && (ctx != null) && !addon.isNativeFullscreen() &&
				!MainActivityDelegate.get(ctx).isCarActivity();
	}

	/** The toolbar's back button and the bars follow the screen now on top. */
	void nativeScreenChanged() {
		Context ctx = getContext();
		if (ctx == null) return;
		MainActivityDelegate a = MainActivityDelegate.get(ctx);
		if (a.getActiveFragment() != this) return;
		// The picture is under a hole that stays where it is: the bars stay too.
		if (!collapsesBarsOnScroll() && (a.getScrollBars() != null)) a.getScrollBars().reset(true);
		YoutubeToolBarMediator.getInstance().setButtonsVisibility(a.getToolBar(), canGoBackInBrowser(),
				canGoForwardInBrowser());
	}

	@Override
	public boolean collapsesBarsOnScroll() {
		return ((nativeView == null) || !nativeView.isWatchShown()) && super.collapsesBarsOnScroll();
	}

	/** The toolbar's YouTube home button. */
	void showYoutubeHome() {
		YoutubeAddon addon = (YoutubeAddon) getAddon();
		hideSearchPanel();
		if ((addon != null) && addon.isNativeUi()) {
			webShown = false;
			updateNativeView();
			if (nativeView != null) nativeView.home();
			return;
		}
		closeNativeView();
		loadUrl(DEFAULT_URL);
	}

	/** The website instead of the native screens, at {@code url} or where it is, until they're asked for again. */
	void showWebVersion(@Nullable String url) {
		webShown |= !nativeOverlay;
		closeNativeView();
		if (url != null) loadUrl(url);
	}

	/** Shows this tab without ending music mode, which showing it otherwise does: only a list is looked at. */
	void showKeepingMusicMode(MainActivityDelegate a) {
		keepMusicMode = true;
		try {
			a.showFragment(getFragmentId());
		} finally {
			keepMusicMode = false;
		}
	}

	/** See {@link MusicPlayer.YoutubeHooks#openChannel}. */
	void openChannel(@Nullable String channelId, @Nullable String videoId, @Nullable String name) {
		YoutubeWebView w = getWebView();
		if ((w != null) && (w.getWebChromeClient() != null) && w.getWebChromeClient().isFullScreen()) {
			w.getWebChromeClient().exitFullScreen();
		}
		hideSearchPanel();
		overlayPicked = false;
		YoutubeNativeView n = nativeView;
		if (n == null) {
			n = createNativeView();
			if (n == null) return;
			nativeOverlay = true;
		}
		if (channelId != null) n.openChannel(channelId, name);
		else if (videoId != null) n.openChannelOf(videoId, name);
	}

	/** A video picked on a native screen. */
	void playFromNative(String videoId, @Nullable String title) {
		Context ctx = getContext();
		if (ctx == null) return;
		boolean car = MainActivityDelegate.get(ctx).isPlaybackOnCar();
		boolean same = !car && videoId.equals(getPlayingVideoId()) && !MusicPlayer.isYoutubeAudioMode();
		overlayPicked = true;
		if (!same) playVideoNow(videoId, title);
		if (car) return;
		if (isNativeInline() && (nativeView != null)) nativeView.openWatch(videoId, title, !same);
		else if (same) enterVideoFullScreen();
	}

	/** The video the page plays, or has paused; null when it isn't what the app is playing. */
	@Nullable
	String getPlayingVideoId() {
		YoutubeWebView w = getWebView();
		YoutubeMediaEngine eng = (w == null) ? null : w.getEngine();
		return ((eng != null) && eng.isActive()) ? getCurrentVideoId() : null;
	}

	/** Whether the page has {@code videoId} on screen; {@code playing}: and it's running. */
	boolean isPageVideoReady(String videoId, boolean playing) {
		Context ctx = getContext();
		return (ctx != null) && videoId.equals(getPlayingVideoId()) &&
				(!playing || MainActivityDelegate.get(ctx).getMediaSessionCallback().isPlaying());
	}

	/** The title of {@code videoId} if it was seen before. */
	@Nullable
	String getKnownTitle(String videoId) {
		YoutubeAddon addon = (YoutubeAddon) getAddon();
		if (addon == null) return null;
		String t = addon.getDisplayTitle(videoId);
		return videoId.equals(t) ? null : t;
	}

	@Override
	public void onRefresh(me.aap.utils.function.BooleanConsumer refreshing) {
		if (nativeView != null) nativeView.refresh(refreshing);
		else super.onRefresh(refreshing);
	}

	@Override
	public boolean menuItemSelected(OverlayMenuItem item) {
		if ((nativeView != null) && (item.getItemId() == me.aap.fermata.R.id.refresh)) {
			nativeView.refresh(b -> {
			});
			return true;
		}
		return super.menuItemSelected(item);
	}

	/**
	 * Shown by the user: whatever plays here is being watched, so music mode ends and the video
	 * gets its usual quality back.
	 */
	@Override
	public void switchingFrom(@Nullable ActivityFragment currentFragment) {
		super.switchingFrom(currentFragment);
		if (!keepMusicMode) MusicPlayer.setYoutubeAudioMode(false);
	}

	/** Shows what this tab's page is playing as fullscreen video (the Music tab's "Video"). */
	void enterVideoFullScreen() {
		if (isHidden() || MusicPlayer.isYoutubeAudioMode()) return;
		if (holdsFullScreen()) {
			DiagnosticLog.log(LogCat.YT, "fullscreen held: search panel open");
			return;
		}
		FermataWebView v = getWebView();
		FermataChromeClient chrome = (v != null) ? v.getWebChromeClient() : null;
		if ((chrome != null) && !DEFAULT_URLS.contains(getUrl())) chrome.enterFullScreen();
	}

	@Override
	public void onPlayableChanged(MediaLib.PlayableItem oldItem, MediaLib.PlayableItem newItem) {
		if (searchPanel != null) searchPanel.reloadList();
		if (isHidden()) return;

		if (YoutubeMediaEngine.isYoutubeItem(newItem)) {
			// Playing as music: no fullscreen video.
			if (MusicPlayer.isYoutubeAudioMode()) return;
			FermataWebView v = getWebView();
			MainActivityDelegate a = MainActivityDelegate.get(getContext());
			if (v == null) return;

			FermataChromeClient chrome = v.getWebChromeClient();
			if (chrome == null) return;
			if (holdsFullScreen()) {
				DiagnosticLog.log(LogCat.YT, "fullscreen held: search panel open");
				return;
			}

			// Native YouTube: the video's own page follows, and fullscreen is up to the user.
			if (nativeView != null) nativeView.playableChanged();
			if (isNativeInline() && !chrome.isFullScreen()) return;
			if (!DEFAULT_URLS.contains(getUrl())) chrome.enterFullScreen();
		} else if (YoutubeMediaEngine.isYoutubeItem(oldItem)) {
			FermataWebView v = getWebView();
			if (v == null) return;
			FermataChromeClient chrome = v.getWebChromeClient();
			if (chrome != null) chrome.exitFullScreen();
		}
	}

	@Override
	public ToolBarView.Mediator getToolBarMediator() {
		return YoutubeToolBarMediator.getInstance();
	}

	@Override
	public boolean isRootPage() {
		if (isSearchPanelShown()) return false;
		if (nativeView == null) return super.isRootPage();
		return !nativeOverlay && !nativeView.canGoBack() && !isFullScreen();
	}

	@Override
	public boolean onBackPressed() {
		// Before anything else: the base implementation's next step is WebView#goBack(), which
		// YoutubeWebView#goBack() turns into a full playback stop -- exactly what the panel exists
		// to avoid.
		// The system back closes a search the same way as the toolbar's back and the X.
		if (closeSearchOrPanel()) return true;
		// Never on to the page's own back while the native screens are up: it stops what plays.
		if ((nativeView != null) && !isFullScreen()) return backInNativeView();
		return super.onBackPressed();
	}

	private boolean isFullScreen() {
		FermataWebView v = getWebView();
		FermataChromeClient chrome = (v != null) ? v.getWebChromeClient() : null;
		return (chrome != null) && chrome.isFullScreen();
	}

	private boolean backInNativeView() {
		if ((nativeView == null) || nativeView.back()) return nativeView != null;
		if (!nativeOverlay) return false;
		closeNativeView();
		return true;
	}

	boolean isSearchPanelShown() {
		return panelOpen && (searchPanel != null);
	}

	/** The panel is open with its search part -- not just Up next on its own. */
	boolean isSearchPartShown() {
		return isSearchPanelShown() && (searchPanel.getPart() != YoutubeSearchPanel.PART_QUEUE);
	}

	/** Search and Up next open on their own (Settings > YouTube search & Up next). */
	static boolean isSeparatePanels() {
		return MainActivityPrefs.get().getBooleanPref(MainActivityPrefs.YT_SEPARATE_PANELS);
	}

	/**
	 * Shows the search/Up next panel over the page. The page underneath is left completely alone --
	 * not navigated, hidden or paused -- so whatever is playing keeps playing. See
	 * {@link YoutubeSearchPanel}.
	 */
	@Nullable
	YoutubeSearchPanel showSearchPanel() {
		return showSearchPanel(true);
	}

	/**
	 * @param forSearch what it's opened for: searching (the field, the search button) or the queue
	 *                  (the Up next button) -- which part shows when they're set to open separately
	 */
	@Nullable
	YoutubeSearchPanel showSearchPanel(boolean forSearch) {
		if (searchPanel == null) {
			View root = getView();
			YoutubeAddon addon = (YoutubeAddon) getAddon();
			if (!(root instanceof ViewGroup g) || (addon == null)) return null;
			searchPanel = new YoutubeSearchPanel(root.getContext(), this, addon);
			g.addView(searchPanel, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
					ViewGroup.LayoutParams.MATCH_PARENT));
		}
		searchPanel.bringToFront();
		int oldPart = searchPanel.getPart();
		searchPanel.setPart(panelPart(forSearch));
		if (!panelOpen) {
			panelOpen = true;
			searchPanel.slideIn();
			coverControlPanel(true);
			onSearchPanelToggled();
		} else if (oldPart != searchPanel.getPart()) {
			// Switched between search and Up next: the toolbar follows.
			onSearchPanelToggled();
		}
		searchPanel.refresh();
		return searchPanel;
	}

	void hideSearchPanel() {
		if (!panelOpen || (searchPanel == null)) return;
		panelOpen = false;
		searchPanel.slideOut(null);
		coverControlPanel(false);
		onSearchPanelToggled();
	}

	/** Search and Up next together, unless set to open on their own (Settings > Up next). */
	private static int panelPart(boolean forSearch) {
		if (!isSeparatePanels()) return YoutubeSearchPanel.PART_BOTH;
		return forSearch ? YoutubeSearchPanel.PART_SEARCH : YoutubeSearchPanel.PART_QUEUE;
	}

	/**
	 * The control panel slides out of the way while the panel is open: the rows run down to the
	 * bottom of the screen, and the transport buttons only covered the last of them.
	 */
	private void coverControlPanel(boolean cover) {
		Context ctx = getContext();
		if (ctx == null) return;
		ControlPanelView cp = MainActivityDelegate.get(ctx).getControlPanel();
		if (cp != null) cp.setCovered(cover);
	}

	/** What's being typed into the toolbar's search field, for YouTube's predictions. */
	void onSearchTyping(String text) {
		if (searchPanel != null) searchPanel.setTyping(text);
	}

	/**
	 * The results header's "Search in page" chip: YouTube's own results page, in the page itself --
	 * for what the panel doesn't show (channels, playlists, filters). Unlike the panel, this does
	 * navigate the page, so whatever plays there stops.
	 */
	void searchInPage(String query) {
		hideSearchPanel();
		loadUrl(getSearchUrl() + Uri.encode(query));
	}

	/** The toolbar's clear button is only there while the panel (or a search being typed) is. */
	private void onSearchPanelToggled() {
		Context ctx = getContext();
		if (ctx == null) return;
		MainActivityDelegate a = MainActivityDelegate.get(ctx);
		if (a.getActiveFragment() == this) {
			YoutubeToolBarMediator m = YoutubeToolBarMediator.getInstance();
			m.refreshClearButton(a.getToolBar(), this);
			// The back button closes the panel while it's open (see goBackInBrowser), so it shows
			// then even with no page to go back to.
			m.setButtonsVisibility(a.getToolBar(), canGoBackInBrowser(), canGoForwardInBrowser());
		}
	}

	/**
	 * The toolbar's back button: while searching, the same as the X (the text, keyboard and the
	 * toolbar's search look go too, not only the panel); with just Up next open, closes that; else
	 * back in the page.
	 */
	@Override
	protected void goBackInBrowser() {
		if (closeSearchOrPanel()) return;
		if (nativeView != null) backInNativeView();
		else super.goBackInBrowser();
	}

	private boolean closeSearchOrPanel() {
		Context ctx = getContext();
		YoutubeToolBarMediator m = YoutubeToolBarMediator.getInstance();
		if ((ctx != null) && m.isSearching(this)) {
			MainActivityDelegate a = MainActivityDelegate.get(ctx);
			if (a.getActiveFragment() == this) {
				m.closeSearch(a.getToolBar(), this);
				return true;
			}
		}
		if (!isSearchPanelShown()) return false;
		hideSearchPanel();
		return true;
	}

	@Override
	protected boolean canGoBackInBrowser() {
		if (isSearchPanelShown()) return true;
		return (nativeView != null) ? (nativeOverlay || nativeView.canGoBack()) : super.canGoBackInBrowser();
	}

	@Override
	protected boolean canGoForwardInBrowser() {
		return (nativeView == null) && super.canGoForwardInBrowser();
	}

	/** The toolbar's clear button: drops the search text and the results, keeps Up next. */
	void clearSearch() {
		if (searchPanel != null) searchPanel.clearSearch();
	}

	/**
	 * Plays an entry of the Favorites/Playlist preview in the Up next list -- as if picked from that
	 * list, so the list carries on from there.
	 */
	void playFromList(MediaLib.PlayableItem pi) {
		hideSearchPanel();
		YoutubeFragment car = carPlayer(true);
		if (car != null) {
			car.playFromList(pi);
			notifyPlayingOnCar(pi.getName());
			return;
		}
		MainActivityDelegate a = MainActivityDelegate.get(requireContext());
		if (pi instanceof MusicTrackItem t) {
			// The Music tab's queue: played the way that tab plays it (as music, from its queue).
			MusicPlayer.playTrack(a, t, 0);
		} else if (MusicPlayer.isMusicModeActive(a)) {
			// Listening as music: a Favorites/Playlist entry picked here carries on as music too.
			MusicPlayer.play(a, pi, false);
		} else if (pi instanceof MediaLib.ExternallyPlayableItem ext) {
			ext.loadInFragment(this, ext);
		} else {
			MainActivityDelegate.get(requireContext()).getMediaSessionCallback().playItem(pi, 0);
		}
	}

	/**
	 * The car's YouTube tab while Android Auto is connected and this is the phone's -- everything
	 * played or queued here goes there instead, as if done in the car: one player, one session (see
	 * MainActivityDelegate#getPlaybackDelegate()). Null when this tab is the one that plays.
	 *
	 * @param show whether to bring the car's YouTube tab up (to play), or just have it ready (to queue)
	 */
	@Nullable
	private YoutubeFragment carPlayer(boolean show) {
		Context ctx = getContext();
		if (ctx == null) return null;
		MainActivityDelegate a = MainActivityDelegate.get(ctx);
		if (!a.isPlaybackOnCar()) return null;
		MainActivityDelegate car = a.getPlaybackDelegate();
		int id = me.aap.fermata.R.id.youtube_fragment;
		ActivityFragment f = show ? car.showFragment(id) : car.getFragment(id);
		if (f == null) f = car.preloadFragment(id);
		return ((f instanceof YoutubeFragment yt) && (yt != this)) ? yt : null;
	}

	private void notifyPlayingOnCar(String name) {
		Context ctx = getContext();
		if (ctx != null) UiUtils.showToast(ctx, me.aap.fermata.R.string.playing_on_car, name);
	}

	/** The Up next button: closes the panel, or brings up the queue (from search on its own). */
	void toggleSearchPanel() {
		if (isSearchPanelShown() && (searchPanel.getPart() != YoutubeSearchPanel.PART_SEARCH)) {
			hideSearchPanel();
		} else {
			showSearchPanel(false);
		}
	}

	/** Searches YouTube natively, in the panel -- the page and its playback are left untouched. */
	void search(String query) {
		if ((nativeView != null) && !nativeOverlay) {
			// Videos, channels and playlists on a screen of their own; the panel is for typing it.
			hideSearchPanel();
			YoutubeAddon addon = (YoutubeAddon) getAddon();
			if (addon != null) addon.addSearchHistory(query);
			nativeView.search(query);
			return;
		}
		YoutubeSearchPanel p = showSearchPanel();
		if (p != null) p.search(query);
		// The field shows the search now on screen rather than the video's title.
		onSearchPanelToggled();
	}

	/** Car mode's long previous in the search / Up next panel: closes it, video fullscreen. */
	void closePanelToFullscreen() {
		hideSearchPanel();
		Context ctx = getContext();
		if (ctx == null) return;
		me.aap.fermata.ui.view.VideoView vv = MainActivityDelegate.get(ctx).getActiveVideoView();
		if ((vv != null) && !vv.isInNativeFullscreen()) vv.toggleNativeFullscreen();
	}

	/** See {@link YoutubeChromeClient#onShowCustomView}. */
	static void closeSearchPanel(FermataWebView web) {
		MainActivityDelegate.getActivityDelegate(web.getContext()).onSuccess(a -> {
			if (a.getFragment(me.aap.fermata.R.id.youtube_fragment) instanceof YoutubeFragment f) {
				f.hideSearchPanel();
			}
		});
	}

	/** Leaving the tab closes the panel -- it's not what the user comes back to. */
	@Override
	public void onHiddenChanged(boolean hidden) {
		super.onHiddenChanged(hidden);
		if (hidden) hideSearchPanel();
		else updateNativeView(); // The setting may have changed meanwhile.
	}

	/**
	 * A tap outside the search field closed the keyboard (see MainActivity#dispatchTouchEvent): if it
	 * also landed outside the panel -- a floating button, the nav bar, another toolbar button -- the
	 * user has moved on from searching, so the panel closes too. Decided from where the panel was
	 * when the finger went down, so a tap that opens the panel doesn't immediately close it.
	 */
	@Override
	public void onTouchDownOutsideTextField(float x, float y) {
		closePanelAfterTap = isSearchPanelShown() && (searchPanel != null) &&
				!isInside(searchPanel, x, y);
	}

	@Override
	public void onTapOutsideTextField() {
		if (closePanelAfterTap) {
			closePanelAfterTap = false;
			hideSearchPanel();
		}
	}

	private static boolean isInside(View v, float x, float y) {
		android.graphics.Rect r = new android.graphics.Rect();
		return v.getGlobalVisibleRect(r) && r.contains((int) x, (int) y);
	}

	/** A past search's chip in the panel: runs it again, closing the keyboard if it was up. */
	void searchFromHistory(String query) {
		Context ctx = getContext();
		if (ctx == null) return;
		MainActivityDelegate a = MainActivityDelegate.get(ctx);
		View field = a.getToolBar().findViewById(R.id.browser_addr);
		if (field != null) {
			android.view.inputmethod.InputMethodManager imm =
					ctx.getSystemService(android.view.inputmethod.InputMethodManager.class);
			if (imm != null) imm.hideSoftInputFromWindow(field.getWindowToken(), 0);
			field.clearFocus();
		}
		search(query);
	}

	/** The last search, to prefill the toolbar's search field with, or null. */
	@Nullable
	String getLastSearchQuery() {
		return (searchPanel != null) ? searchPanel.getQuery() : null;
	}

	/**
	 * From the control panel's menu, which is also reachable over fullscreen video and from other
	 * tabs: brings this tab up, drops out of fullscreen (the page keeps playing inline), opens the
	 * panel and puts the cursor in the toolbar's search field.
	 */
	void startSearch() {
		startSearch(true);
	}

	/** @param keyboard false to leave the keyboard down: the past searches' chips are there instead */
	void startSearch(boolean keyboard) {
		FermataWebView v = getWebView();
		FermataChromeClient chrome = (v != null) ? v.getWebChromeClient() : null;
		if ((chrome != null) && chrome.isFullScreen()) chrome.exitFullScreen();
		// The search button (toolbar or FAB) starts a new search: the previous results and query go,
		// and the field starts empty rather than holding the last query or a stale title.
		clearSearch();
		showSearchPanel();
		// The open panel holds fullscreen off from here (and a result tapped in it may go fullscreen).
		searchPendingUntil = 0;
		MainActivityDelegate a = MainActivityDelegate.get(requireContext());
		a.post(() -> YoutubeToolBarMediator.getInstance().focusSearchField(a, keyboard));
	}

	/**
	 * A search asked for from elsewhere (Home's search widget): the YouTube tab comes up with the results in its search panel,
	 * dropping out of fullscreen as the search button does. The page keeps playing inline.
	 */
	/** How long a search asked for from elsewhere keeps the page out of fullscreen while the tab comes up. */
	private static final long SEARCH_HOLD_MS = 4000;
	/** The extra wait before the panel opens on a tab that was only just made (see searchFor). */
	private static final long FRESH_TAB_DELAY_MS = 350;
	/** Until then (uptime) the page is not put in fullscreen by itself: a search is on its way to the panel. */
	long searchPendingUntil;

	/** Whether the search panel is open or about to be: no automatic fullscreen over it. */
	private boolean holdsFullScreen() {
		return isSearchPanelShown() || (nativeOverlay && (nativeView != null) && !overlayPicked) || (android.os.SystemClock.uptimeMillis() < searchPendingUntil);
	}

	static void searchFor(Context ctx, String query) {
		MainActivityDelegate.getActivityDelegate(ctx).onSuccess(a -> {
			// The first time, the tab (and its WebView) is made now: that takes a moment, so the panel waits a little
			// longer before it slides down, or both animations stutter.
			boolean fresh = !(a.getFragment(me.aap.fermata.R.id.youtube_fragment) instanceof YoutubeFragment);
			if (!(a.showFragment(me.aap.fermata.R.id.youtube_fragment) instanceof YoutubeFragment f)) return;
			// Until the panel is down, nothing may put the page in fullscreen over it: a freshly made tab restores the
			// last video, and its playable change used to bring the fullscreen video up instead of the results.
			f.searchPendingUntil = android.os.SystemClock.uptimeMillis() + SEARCH_HOLD_MS;
			// As the search button does it: once the tab has faded in, the panel opens (leaving fullscreen, so a video
			// playing as music or fullscreen is not what stays on screen), and the query runs only when the panel has
			// slid down, not while it moves.
			a.postDelayed(() -> {
				f.startSearch(false);
				a.postDelayed(() -> f.search(query), YoutubeSearchPanel.SLIDE_MS);
			}, f.getFadeInDelayMillis() + f.getFadeInMillis() + (fresh ? FRESH_TAB_DELAY_MS : 0));
		});
	}

	/** See {@link #startSearch()}; {@code upNextOnly} just shows the panel. */
	static void openSearch(Context ctx, boolean upNextOnly) {
		// From a steering wheel key in car mode: no keyboard while driving, the chips are picked with
		// the same keys.
		boolean keyboard = !(me.aap.fermata.action.CarNav.isEnabled() &&
				me.aap.fermata.action.KeyEventHandler.isPerformingKeyAction());
		MainActivityDelegate.getActivityDelegate(ctx).onSuccess(a -> {
			if (!(a.showFragment(me.aap.fermata.R.id.youtube_fragment) instanceof YoutubeFragment f))
				return;
			if (upNextOnly) {
				FermataWebView v = f.getWebView();
				FermataChromeClient chrome = (v != null) ? v.getWebChromeClient() : null;
				if ((chrome != null) && chrome.isFullScreen()) chrome.exitFullScreen();
				f.showSearchPanel(false);
			} else {
				f.startSearch(keyboard);
			}
		});
	}

	/**
	 * Plays {@code videoId} now, like tapping it on the page: leaves any Favorites/Playlist queue
	 * behind (Up next stays).
	 */
	void playVideoNow(String videoId, @Nullable String title) {
		YoutubeFragment car = carPlayer(true);
		if (car != null) {
			hideSearchPanel();
			car.playVideoNow(videoId, title);
			notifyPlayingOnCar((title != null) ? title : videoId);
			return;
		}
		YoutubeAddon addon = (YoutubeAddon) getAddon();
		YoutubeWebView v = getWebView();
		if ((addon == null) || (v == null)) return;
		if ((title != null) && !title.isEmpty()) addon.cacheVideoTitle(videoId, title);
		hideSearchPanel();
		YoutubeMediaEngine eng = v.getEngine();

		if (eng != null) {
			eng.playNow(videoId);
		} else {
			MusicPlayer.setYoutubeAudioMode(false);
			addon.setQueueItem(null);
			addon.setPendingVideoId(videoId);
			v.loadVideo(videoId);
		}
	}

	/**
	 * Adds {@code videoId} to Up next -- at the front ({@code first}, "Play next") or the end. With
	 * no YouTube video playing there is nothing for it to wait for, so it just plays now.
	 */
	void queueVideo(String videoId, @Nullable String title, boolean first) {
		// Into the car's queue while Android Auto is connected: the one that's playing.
		YoutubeFragment car = carPlayer(false);
		if (car != null) {
			car.queueVideo(videoId, title, first);
			return;
		}
		YoutubeAddon addon = (YoutubeAddon) getAddon();
		YoutubeWebView v = getWebView();
		if ((addon == null) || (v == null)) return;
		YoutubeMediaEngine eng = v.getEngine();
		MainActivityDelegate a = MainActivityDelegate.get(requireContext());

		// Playing from the Music tab's queue -- as music (YouTube or a local file alike), or a queue
		// track switched to video and watched here: the music queue is what plays next, and what
		// that tab shows -- queue there rather than in a separate Up next the Music tab knows nothing
		// about (it played next, but never showed in the tab's queue). Checked first: a local track
		// playing leaves this tab's own player idle, which below would mean "nothing playing, play
		// it now" and cut it off.
		boolean fromQueue = MusicPlayer.getCurrentTrack(a.getMediaSessionCallback()) != null;
		if (MusicPlayer.isYoutubeAudioMode() || MusicPlayer.isMusicModeActive(a) || fromQueue) {
			if ((title != null) && !title.isEmpty()) addon.cacheVideoTitle(videoId, title);
			if ((a.getLib() instanceof DefaultMediaLib lib) && MusicPlayer.queueAfterCurrent(a,
					new YoutubeVideoItem(videoId, addon.getRootItem(lib)), first)) {
				DiagnosticLog.log(LogCat.YT, "queued into the music queue", "id=" + videoId, "next=" + first, "fromQueue=" + fromQueue);
				String name = ((title != null) && !title.isEmpty()) ? title : addon.getDisplayTitle(videoId);
				me.aap.fermata.ui.view.TopToast.show(me.aap.fermata.R.drawable.up_next, first ? me.aap.fermata.R.string.youtube_added_play_next :
						me.aap.fermata.R.string.youtube_added_up_next, name);
				return;
			}
		}

		if ((eng == null) || !eng.isActive()) {
			DiagnosticLog.log(LogCat.YT, "queue request: nothing playing, playing now", "id=" + videoId);
			playVideoNow(videoId, title);
			return;
		}

		DiagnosticLog.log(LogCat.YT, "queued into Up next", "id=" + videoId, "next=" + first, "audioMode=" + MusicPlayer.isYoutubeAudioMode());
		if (!addon.addUpNext(videoId, title, first)) {
			me.aap.fermata.ui.view.TopToast.show(me.aap.fermata.R.drawable.up_next, me.aap.fermata.R.string.youtube_up_next_full,
					addon.getUpNextMax());
			return;
		}
		String name = ((title != null) && !title.isEmpty()) ? title : addon.getDisplayTitle(videoId);
		me.aap.fermata.ui.view.TopToast.show(me.aap.fermata.R.drawable.up_next, first ? me.aap.fermata.R.string.youtube_added_play_next :
				me.aap.fermata.R.string.youtube_added_up_next, name);
	}

	/** Play now / Play next / Add to Up next, for a video long-pressed on the page or in the panel. */
	void showVideoActions(String videoId, @Nullable String title) {
		showVideoActions(videoId, title, null, null);
	}

	/** @param channelId the channel it's from, when known: "Go to channel" then doesn't have to ask */
	void showVideoActions(String videoId, @Nullable String title, @Nullable String channelId,
												@Nullable String channel) {
		Context ctx = getContext();
		if (ctx == null) return;
		MainActivityDelegate.get(ctx).getContextMenu().show(b -> {
			if ((title != null) && !title.isEmpty()) b.setTitle(title);
			b.addItem(me.aap.fermata.R.id.youtube_play_now, me.aap.fermata.R.drawable.play,
					me.aap.fermata.R.string.youtube_play_now).setHandler(i -> {
				playVideoNow(videoId, title);
				return true;
			});
			b.addItem(me.aap.fermata.R.id.youtube_play_next, me.aap.fermata.R.drawable.up_next,
					me.aap.fermata.R.string.youtube_play_next).setHandler(i -> {
				queueVideo(videoId, title, true);
				return true;
			});
			b.addItem(me.aap.fermata.R.id.youtube_add_to_up_next, me.aap.fermata.R.drawable.up_next,
					me.aap.fermata.R.string.youtube_add_to_up_next).setHandler(i -> {
				queueVideo(videoId, title, false);
				return true;
			});
			// Add to favorites / playlist and the downloads, same as in the lists.
			YoutubeVideoActions.addTo(MainActivityDelegate.get(ctx), b, videoId, title, channelId, channel);
		});
	}

	/** See {@code YoutubeWebView#interceptQueueMenu()}. */
	static void onVideoQueueRequested(YoutubeWebView web, String videoId, @Nullable String title,
																		boolean next) {
		MainActivityDelegate.getActivityDelegate(web.getContext()).onSuccess(a -> {
			if (a.getFragment(me.aap.fermata.R.id.youtube_fragment) instanceof YoutubeFragment f) {
				f.queueVideo(videoId, title, next);
			}
		});
	}

	/** See {@code YoutubeWebView#interceptVideoLongPress()}. */
	static void onVideoLongPressed(YoutubeWebView web, String videoId, @Nullable String title) {
		MainActivityDelegate.getActivityDelegate(web.getContext()).onSuccess(a -> {
			if (a.getActiveFragment() instanceof YoutubeFragment f) f.showVideoActions(videoId, title);
		});
	}

	@Override
	public boolean canScrollUp() {
		// Never pull-to-refresh from the search panel: that reloads the page, stopping playback.
		if (isSearchPanelShown()) return true;
		if (nativeView != null) return isFullScreen() || nativeView.canScrollUp();
		FermataWebView v = getWebView();
		if (v == null) return false;
		FermataChromeClient chrome = v.getWebChromeClient();
		// Only from the true top: not while whatever the finger is on scrolls inside the page (the
		// comments panel), which leaves the WebView's own scroll position at its top.
		return (chrome != null) && (chrome.isFullScreen() || v.isPageScrolled());
	}

	@Nullable
	protected WebBrowserAddon getAddon() {
		return AddonManager.get().getAddon(YoutubeAddon.class);
	}

	@Nullable
	protected YoutubeWebView getWebView() {
		View v = getView();
		YoutubeWebView w = (v != null) ? v.findViewById(R.id.ytWebView) : null;
		// Not in this view while the app shows the page itself fullscreen (YoutubeChromeClient#enterAppFullScreen).
		return ((w == null) && (v != null)) ? webView : w;
	}

	protected boolean isDesktopVersionSupported() {
		return false;
	}

	@Nullable
	String getCurrentVideoId() {
		FermataWebView v = getWebView();
		if (v == null) return null;
		String url = v.getUrl();
		if ((url == null) || !isYoutubeUri(Uri.parse(url))) return null;
		return YoutubeVideoItem.extractVideoId(url);
	}

	@Override
	public void contributeToNavBarMenu(OverlayMenu.Builder b) {
		super.contributeToNavBarMenu(b);

		MainActivityDelegate a = MainActivityDelegate.get(requireContext());
		DefaultMediaLib lib = (DefaultMediaLib) a.getLib();
		MediaLib.Favorites favorites = lib.getFavorites();
		YoutubeVideoItem current = getCurrentVideoItem(lib);

		boolean isFav = (current != null) && current.isFavoriteItem();
		b.addItem(me.aap.fermata.R.id.favorites,
				isFav ? me.aap.fermata.R.drawable.favorite_filled : me.aap.fermata.R.drawable.favorite,
				me.aap.fermata.R.string.favorites)
				.setFutureSubmenu(sb -> favoritesMenu(sb, favorites, current));

		b.addItem(me.aap.fermata.R.id.playlists, me.aap.fermata.R.drawable.playlist,
				me.aap.fermata.R.string.playlists)
				.setFutureSubmenu(sb -> playlistsMenu(sb, lib, current));

		YoutubeAddon yta = (YoutubeAddon) getAddon();
		if (yta != null) {
			b.addItem(R.id.yt_native_ui, me.aap.fermata.R.drawable.youtube, R.string.yt_native_ui)
					.setChecked(yta.isNativeUi()).setHandler(i -> {
				yta.setNativeUi(!yta.isNativeUi());
				webShown = false;
				updateNativeView();
				return true;
			});
			if (yta.isNativeUi()) {
				b.addItem(R.id.yt_native_web, me.aap.fermata.R.drawable.web,
						webShown ? R.string.yt_native_back : R.string.yt_native_open_web).setHandler(i -> {
					if (webShown) showYoutubeHome();
					else showWebVersion(null);
					return true;
				});
			}
		}

		// Signing in: in a window over the app (the account is the one this tab then uses), or in the tab itself.
		boolean priv = me.aap.fermata.ui.activity.MainActivityPrefs.get().isPrivateModeEnabled();
		b.addItem(me.aap.fermata.R.id.youtube_sign_in, me.aap.fermata.R.drawable.account,
				me.aap.fermata.R.string.youtube_sign_in).setSubmenu(sb -> {
			if (!priv) {
				sb.addItem(me.aap.fermata.R.id.youtube_sign_in_window, me.aap.fermata.R.drawable.account,
						me.aap.fermata.R.string.youtube_sign_in_window).setHandler(i -> {
					signInInWindow();
					return true;
				});
			}
			sb.addItem(me.aap.fermata.R.id.youtube_sign_in_tab, me.aap.fermata.R.drawable.youtube,
					me.aap.fermata.R.string.youtube_sign_in_tab).setHandler(i -> {
				loadUrl(SIGN_IN_URL);
				return true;
			});
		});
	}

	private static final String SIGN_IN_URL = "https://accounts.google.com/ServiceLogin?service=youtube&hl=en&continue="
			+ Uri.encode("https://m.youtube.com/?app=m");

	/** The sign-in page in a card over the app; it closes by itself once YouTube is back, and the tab reloads. */
	void signInInWindow() {
		Context ctx = getContext();
		if (ctx == null) return;
		YoutubeWebView w = getWebView();
		String ua = (w != null) ? w.getSettings().getUserAgentString() : null;
		me.aap.fermata.ui.view.WebLoginCard.show(MainActivityDelegate.get(ctx),
				ctx.getString(me.aap.fermata.R.string.youtube_sign_in_title), me.aap.fermata.R.drawable.account,
				SIGN_IN_URL, "youtube.com", ua, () -> {
					YtBrowse.clearCache();
					YoutubeWebView v = getWebView();
					if (v != null) v.reload();
					if ((nativeView != null) && !nativeOverlay) nativeView.accountChanged();
				});
	}

	void showFavoritesMenu() {
		MainActivityDelegate a = MainActivityDelegate.get(requireContext());
		DefaultMediaLib lib = (DefaultMediaLib) a.getLib();
		MediaLib.Favorites favorites = lib.getFavorites();
		YoutubeVideoItem current = getCurrentVideoItem(lib);
		a.getToolBarMenu().showFuture(sb -> favoritesMenu(sb, favorites, current));
	}

	/**
	 * A single tap on the toolbar's favorites button now toggles the current video directly
	 * instead of opening favoritesMenu() (whose top item did the exact same toggle, just one menu
	 * open away) -- browsing to other favorited videos, the rest of that menu, is still reachable
	 * via long-press on the same button (see YoutubeToolBarMediator).
	 */
	void toggleCurrentVideoFavorite() {
		MainActivityDelegate a = MainActivityDelegate.get(requireContext());
		DefaultMediaLib lib = (DefaultMediaLib) a.getLib();
		YoutubeVideoItem current = getCurrentVideoItem(lib);
		if (current == null) return;

		MediaLib.Favorites favorites = lib.getFavorites();
		if (current.isFavoriteItem()) favorites.removeItem(current);
		else favorites.addItem(current);
		notifyFavoritesChanged();
	}

	void showPlaylistsMenu() {
		MainActivityDelegate a = MainActivityDelegate.get(requireContext());
		DefaultMediaLib lib = (DefaultMediaLib) a.getLib();
		YoutubeVideoItem current = getCurrentVideoItem(lib);
		a.getToolBarMenu().showFuture(sb -> playlistsMenu(sb, lib, current));
	}

	@Nullable
	private YoutubeVideoItem getCurrentVideoItem(DefaultMediaLib lib) {
		String videoId = getCurrentVideoId();
		if (videoId == null) return null;

		YoutubeAddon addon = (YoutubeAddon) getAddon();
		FermataWebView v = getWebView();
		if ((addon == null) || (v == null)) return null;

		// Don't overwrite a title the player itself reported (cached by YoutubeMediaEngine#playing()
		// for whatever is actually playing) with the WebView's document title, which lags YouTube's
		// single-page-app navigation and carries its " - YouTube" suffix. Only fill in a gap.
		if (videoId.equals(addon.getVideoTitle(videoId))) {
			String title = v.getTitle();
			addon.cacheVideoTitle(videoId, ((title == null) || title.isEmpty()) ? videoId : title);
		}
		return new YoutubeVideoItem(videoId, addon.getRootItem(lib));
	}

	/** The toolbar's Download button: asks what to download the video on screen as. */
	void downloadCurrentVideo() {
		String id = getCurrentVideoId();
		MainActivityDelegate a = MainActivityDelegate.get(requireContext());
		if (id == null) return;
		if (YtDownloads.get().isDownloaded(id)) {
			// Already on the phone: the Downloads tab.
			a.showFragment(me.aap.fermata.R.id.downloads_addon);
			return;
		}
		if (YtDownloads.get().isActive(id)) {
			me.aap.fermata.ui.view.TopToast.show(me.aap.fermata.R.drawable.download, me.aap.fermata.R.string.ytdl_nothing_queued);
			return;
		}
		FermataWebView v = getWebView();
		String title = (v != null) ? v.getTitle() : null;
		YoutubeAddon addon = (YoutubeAddon) getAddon();
		if ((addon != null) && ((title == null) || title.isEmpty() || title.equals(id))) {
			title = addon.getVideoTitle(id);
		}
		if ((addon != null) && (title != null)) addon.cacheVideoTitle(id, title);
		YtDownloadMenu.pickAndDownload(a, id, title);
	}

	boolean isCurrentVideoDownloaded() {
		return YtDownloads.get().isDownloaded(getCurrentVideoId());
	}

	/** Whether the video currently on screen is already a favorite -- see YoutubeToolBarMediator,
	 * which uses this to pick the toolbar favorites button's filled-vs-outline icon. */
	boolean isCurrentVideoFavorite() {
		MainActivityDelegate a = MainActivityDelegate.get(requireContext());
		DefaultMediaLib lib = (DefaultMediaLib) a.getLib();
		YoutubeVideoItem current = getCurrentVideoItem(lib);
		return (current != null) && current.isFavoriteItem();
	}

	/** Lets YoutubeToolBarMediator (and anything else reacting to FRAGMENT_CONTENT_CHANGED, e.g.
	 * a rebuilt nav-bar menu) pick up an add/remove that happened outside of a page navigation --
	 * see YoutubeToolBarMediator#onActivityEvent(). */
	private void notifyFavoritesChanged() {
		MainActivityDelegate.get(requireContext()).fireBroadcastEvent(FRAGMENT_CONTENT_CHANGED);
	}

	private FutureSupplier<Void> favoritesMenu(OverlayMenu.Builder b, MediaLib.Favorites favorites,
																							@Nullable YoutubeVideoItem current) {
		if (current != null) {
			if (current.isFavoriteItem()) {
				b.addItem(me.aap.fermata.R.id.favorites_remove, me.aap.fermata.R.drawable.favorite_filled,
						me.aap.fermata.R.string.favorites_remove).setHandler(i -> {
					favorites.removeItem(current);
					notifyFavoritesChanged();
					return true;
				});
			} else {
				b.addItem(me.aap.fermata.R.id.favorites_add, me.aap.fermata.R.drawable.favorite,
						me.aap.fermata.R.string.favorites_add).setHandler(i -> {
					favorites.addItem(current);
					notifyFavoritesChanged();
					return true;
				});
			}
		}

		return favorites.getUnsortedChildren().main().then(list -> {
			int i = 0;
			for (MediaLib.Item it : list) {
				if (it instanceof MediaLib.ExternallyPlayableItem) {
					b.addItem(UiUtils.getArrayItemId(i++), it.getName()).setData(it)
							.setHandler(item -> favoriteItemSelected(item, favorites));
				}
			}
			return completedVoid();
		});
	}

	private boolean favoriteItemSelected(OverlayMenuItem item, MediaLib.Favorites favorites) {
		MediaLib.Item it = item.getData();
		if (item.isLongClick()) {
			item.getMenu().show(sb -> sb.addItem(me.aap.fermata.R.id.favorites_remove,
					me.aap.fermata.R.string.favorites_remove).setHandler(i -> {
				favorites.removeItem((MediaLib.PlayableItem) it);
				return true;
			}));
		} else if (it instanceof MediaLib.ExternallyPlayableItem ext) {
			ext.loadInFragment(this, ext);
		}
		return true;
	}

	private FutureSupplier<Void> playlistsMenu(OverlayMenu.Builder b, DefaultMediaLib lib,
																							@Nullable YoutubeVideoItem current) {
		if (current != null) {
			List<MediaLib.PlayableItem> selection = Collections.singletonList(current);
			MainActivityDelegate.get(requireContext()).addPlaylistMenu(b, completed(selection));
		}

		MediaLib.Playlists playlists = lib.getPlaylists();
		return playlists.getUnsortedChildren().main().then(list -> {
			int i = 0;
			for (MediaLib.Item it : list) {
				if (it instanceof MediaLib.Playlist pl) {
					b.addItem(UiUtils.getArrayItemId(i++), it.getName())
							.setFutureSubmenu(sb -> playlistItemsMenu(sb, pl));
				}
			}
			return completedVoid();
		});
	}

	private FutureSupplier<Void> playlistItemsMenu(OverlayMenu.Builder b, MediaLib.Playlist playlist) {
		return playlist.getUnsortedChildren().main().then(list -> {
			for (int i = 0; i < list.size(); i++) {
				MediaLib.Item it = list.get(i);
				if (it instanceof MediaLib.ExternallyPlayableItem) {
					int idx = i;
					b.addItem(UiUtils.getArrayItemId(i), it.getName()).setData(it)
							.setHandler(item -> playlistItemSelected(item, playlist, idx));
				}
			}
			return completedVoid();
		});
	}

	private boolean playlistItemSelected(OverlayMenuItem item, MediaLib.Playlist playlist, int idx) {
		MediaLib.Item it = item.getData();
		if (item.isLongClick()) {
			item.getMenu().show(sb -> sb.addItem(me.aap.fermata.R.id.playlist_remove_item,
					me.aap.fermata.R.string.playlist_remove_item).setHandler(i -> {
				playlist.removeItem(idx);
				return true;
			}));
		} else if (it instanceof MediaLib.ExternallyPlayableItem ext) {
			ext.loadInFragment(this, ext);
		}
		return true;
	}

	@Override
	protected String getSearchUrl() {
		return "https://www.youtube.com/results?search_query=";
	}
}
