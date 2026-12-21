package me.aap.fermata.addon.web.yt;

import android.annotation.SuppressLint;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.Nullable;

import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.addon.web.FermataChromeClient;
import me.aap.fermata.addon.web.FermataWebView;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.view.BodyLayout;
import me.aap.fermata.ui.view.VideoView;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.utils.async.FutureSupplier;

import static android.support.v4.media.session.PlaybackStateCompat.STATE_PAUSED;
import static android.support.v4.media.session.PlaybackStateCompat.STATE_PLAYING;
import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static me.aap.utils.async.Completed.completedVoid;

/**
 * @author Andrey Pavlenko
 */
public class YoutubeChromeClient extends FermataChromeClient {

	/** Going fullscreen puts the video over everything: the search/Up next panel goes away. */
	@Override
	public void onShowCustomView(View view, CustomViewCallback callback) {
		if (isAppFullScreen()) {
			// The page's own fullscreen came after all, too late: the app's is already up.
			callback.onCustomViewHidden();
			return;
		}
		layoutChanging();
		super.onShowCustomView(view, callback);
		YoutubeFragment.closeSearchPanel(getWebView());
	}

	@Override
	public void onHideCustomView() {
		layoutChanging();
		super.onHideCustomView();
	}

	private static final long APP_FULLSCREEN_FADE_MS = 250L;
	/** The page's WebView while the app shows it fullscreen itself, null otherwise. */
	@Nullable
	private PageHolder pageHolder;

	/** Fullscreen made by the app (see {@link #enterAppFullScreen}), not by the page. */
	boolean isAppFullScreen() {
		return pageHolder != null;
	}

	/**
	 * Fullscreen without the browser's: YouTube's player is stretched over its page ({@code youtube_fill.js}), and the WebView
	 * itself moves into the fullscreen container, where the page's fullscreen view would have gone. From there on it is
	 * the same as that one: the same controls, gestures, covers and way out. Chromium only lets a page go fullscreen from a
	 * user's touch on it, which since Android 17 leaves out everything the app starts by itself.
	 */
	void enterAppFullScreen() {
		if (isFullScreen() || !(getWebView() instanceof YoutubeWebView web)) return;
		// First the player over the page, so what moves over is already only the picture.
		web.setFullFill(true, () -> {
			if (isFullScreen()) {
				if (!isAppFullScreen()) web.setFullFill(false, null);
				return;
			}
			// Left again (another tab, music mode) while the page was at it.
			if (!isFullScreenRequested() || MusicPlayer.isYoutubeAudioMode() || !web.isAttachedToWindow()) {
				web.setFullFill(false, null);
				return;
			}
			DiagnosticLog.log(LogCat.YT, "app fullscreen entered");
			onShowCustomView(new PageHolder(web), () -> web.setFullFill(false, null));
		});
	}

	/** Holds the page's WebView in the fullscreen container, and remembers where it came from. */
	private final class PageHolder extends ViewGroup {
		private final FermataWebView web;
		@Nullable
		private ViewGroup from;
		private int index;
		private ViewGroup.LayoutParams lp;

		PageHolder(FermataWebView web) {
			super(web.getContext());
			this.web = web;
		}

		void take() {
			from = (web.getParent() instanceof ViewGroup p) ? p : null;
			lp = web.getLayoutParams();
			web.animate().cancel();
			web.setAlpha(1f);
			web.setVisibility(VISIBLE);
			// Slid up with the tool bar, see MainActivityDelegate#slideWebViews.
			web.setTranslationY(0f);
			if (from != null) {
				index = from.indexOfChild(web);
				from.removeView(web);
			}
			// Plain params, not margins: those are the room for the tool bar, which the app would put back here.
			addView(web, new ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT));
		}

		void giveBack() {
			if (web.getParent() != this) return;
			removeView(web);
			// Its size may be one frozen for picture-in-picture (YoutubeFragment#freezeVideoForPip), over by now.
			lp.width = lp.height = MATCH_PARENT;
			if (from != null) from.addView(web, Math.min(index, from.getChildCount()), lp);
		}

		@Override
		protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
			super.onMeasure(widthMeasureSpec, heightMeasureSpec);
			int w = MeasureSpec.makeMeasureSpec(getMeasuredWidth(), MeasureSpec.EXACTLY);
			int h = MeasureSpec.makeMeasureSpec(getMeasuredHeight(), MeasureSpec.EXACTLY);
			for (int i = 0, n = getChildCount(); i < n; i++) getChildAt(i).measure(w, h);
		}

		@Override
		protected void onLayout(boolean changed, int l, int t, int r, int b) {
			for (int i = 0, n = getChildCount(); i < n; i++) getChildAt(i).layout(0, 0, r - l, b - t);
		}

		/** The touches are the app's gestures, never the page's. */
		@Override
		public boolean onInterceptTouchEvent(MotionEvent ev) {
			return true;
		}

		@SuppressLint("ClickableViewAccessibility")
		@Override
		public boolean onTouchEvent(MotionEvent event) {
			YoutubeChromeClient.this.onTouchEvent(this, event);
			return true;
		}
	}

	/** The player is about to be resized: a pause it makes while settling is not the user's. */
	private void layoutChanging() {
		if ((getWebView() instanceof YoutubeWebView w) && (w.getEngine() != null)) {
			w.getEngine().layoutChanging();
		}
	}

	/**
	 * How long after the black transition cover comes down a deferred fullscreen exit waits before
	 * actually happening. The cover normally comes down the moment the new video reports itself
	 * playing, and the app's own re-entry into fullscreen follows a beat later (see {@code
	 * YoutubeFragment#onPlayableChanged}) -- without this grace the exit would land in that gap and
	 * produce exactly the flash of page layout the deferral exists to prevent.
	 */
	private static final long DEFERRED_EXIT_GRACE_MS = 1000L;
	/**
	 * Backstop: however the cover's own lifecycle goes, a deferred exit never waits longer than this
	 * before completing. Without it, a cover that is somehow never taken down (its host view detached
	 * mid-transition, say) would leave the app showing a blank fullscreen container with no way back.
	 */
	private static final long DEFERRED_EXIT_TIMEOUT_MS = 10000L;
	/** The custom view a deferred exit still owes a {@code removeCustomView()}, or null when no exit
	 * is deferred. See {@link #exitFullScreenUi}. */
	@Nullable
	private View deferredExitView;
	@Nullable
	private MainActivityDelegate deferredExitActivity;
	private final Runnable finishDeferredExitTask = this::finishDeferredExit;

	public YoutubeChromeClient(FermataWebView web, VideoView videoView) {
		super(web, videoView);
		videoView.setNativeFullscreen(new VideoView.NativeFullscreen() {
			@Override
			public boolean isNativeFullscreen() {
				// Also while the exit waits behind the transition cover: Back or a tab change then
				// still has the page's fullscreen to leave.
				return isFullScreen() || isFullScreenExitDeferred();
			}

			@Override
			public void setNativeFullscreen(boolean fullscreen) {
				if (fullscreen) enterFullScreen();
				else if (isFullScreenExitDeferred()) finishDeferredExit();
				else exitFullScreen();
			}
		});
	}

	@Override
	public VideoView getFullScreenView() {
		return (VideoView) super.getFullScreenView();
	}

	protected void addCustomView(View view) {
		VideoView vv = getFullScreenView();
		((ViewGroup) vv.getChildAt(0)).addView(view, new ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT));
	}

	protected void removeCustomView(View view) {
		VideoView vv = getFullScreenView();
		((ViewGroup) vv.getChildAt(0)).removeView(view);
	}

	protected void setFullScreen(MainActivityDelegate a, boolean fullScreen) {
		// A downloaded video that has taken over owns the video mode by now: this page leaving
		// fullscreen (however late its exit comes) must not switch the mode off under that video.
		if (!fullScreen) {
			BodyLayout b = a.getBody();
			if ((b != null) && b.isVideoMode()) return;
		}
		a.setVideoMode(fullScreen, getFullScreenView());
	}

	// Set while the page gives way to a downloaded video's file, see leaveForLocal().
	private boolean leavingForLocal;

	/**
	 * The page gives way to a downloaded video: its fullscreen goes at once, never held back behind
	 * the transition cover. Held back, the exit came up to ten seconds later, after the file's
	 * video was already on screen, and took the fullscreen down under it.
	 */
	public void leaveForLocal() {
		if (deferredExitView != null) {
			finishDeferredExit();
		} else if (isFullScreen()) {
			leavingForLocal = true;
			try {
				onHideCustomView();
			} finally {
				leavingForLocal = false;
			}
		}
	}

	/**
	 * Leaving fullscreen while a deliberate video switch is covering the screen (see {@code
	 * YoutubeVideoView#showTransitionOverlay}) is not something the user should see happen: the page
	 * drops out of fullscreen on its own whenever the player is rebuilt -- which a real navigation to
	 * the next video does -- and the default exit would fade the watch page back in underneath the
	 * cover and then fade it straight back out again when the new video re-enters. That is the
	 * "brief page layout visible between videos" flash. So while the cover is up, don't perform the
	 * exit at all: hold the cover exactly where it is and hand it to whatever comes next.
	 * <p>
	 * Nothing about the fullscreen state itself is deferred -- {@link #isFullScreen()} goes false
	 * immediately, as it always did -- only the visual swap. {@link #isFullScreenExitDeferred()} is
	 * how the rest of the addon tells this in-between state apart from being plainly out of
	 * fullscreen.
	 */
	@Override
	protected void exitFullScreenUi(MainActivityDelegate a, View removed) {
		VideoView v = getFullScreenView();
		if (removed instanceof PageHolder h) {
			// The page goes back to its place at once, under the container, which fades out empty (black) over it. Never held
			// back behind the transition cover: this fullscreen isn't the page's, so no switch of video ends it.
			pageHolder = null;
			h.giveBack();
			removeCustomView(h);
			v.animate().cancel();
			v.animate().alpha(0f).setDuration(APP_FULLSCREEN_FADE_MS).withEndAction(() -> v.setVisibility(View.GONE)).start();
			setFullScreen(a, false);
			return;
		}
		if (!leavingForLocal && (v instanceof YoutubeVideoView yv) && yv.isTransitionCoverShowing()) {
			// A previous deferral being superseded still owes its own view a detach -- do it now,
			// under the cover, rather than leaving it stacked behind the next one.
			if (deferredExitView != null) removeCustomView(deferredExitView);
			deferredExitView = removed;
			deferredExitActivity = a;
			yv.setTransitionCoverHiddenListener(
					() -> v.postDelayed(finishDeferredExitTask, DEFERRED_EXIT_GRACE_MS));
			v.removeCallbacks(finishDeferredExitTask);
			v.postDelayed(finishDeferredExitTask, DEFERRED_EXIT_TIMEOUT_MS);
			return;
		}
		super.exitFullScreenUi(a, removed);
	}

	/**
	 * The other half of {@link #exitFullScreenUi}'s deferral: the new video is going fullscreen and
	 * the cover is still the thing on screen, so the container it is drawn on is already visible at
	 * full opacity. Re-running the normal crossfade from here would set the page visible again on its
	 * way out -- revealing, for a frame or two, exactly what the cover is there to hide -- so just
	 * swap the custom view underneath it instead.
	 */
	@Override
	protected void enterFullScreenUi(MainActivityDelegate a, View view) {
		View stale = deferredExitView;
		if (view instanceof PageHolder h) {
			if (stale != null) {
				clearDeferredExit();
				removeCustomView(stale);
			}
			pageHolder = h;
			h.take();
			addCustomView(h);
			VideoView v = getFullScreenView();
			v.animate().cancel();
			v.setAlpha(1f);
			v.setVisibility(View.VISIBLE);
			setFullScreen(a, true);
			return;
		}
		if (stale == null) {
			super.enterFullScreenUi(a, view);
			return;
		}
		clearDeferredExit();
		removeCustomView(stale);
		addCustomView(view);
		ViewGroup fs = getFullScreenView();
		fs.animate().cancel();
		fs.setAlpha(1f);
		fs.setVisibility(View.VISIBLE);
		FermataWebView web = getWebView();
		web.animate().cancel();
		web.setVisibility(View.GONE);
		// videoMode never went false (the exit's own setFullScreen() was deferred along with it), so
		// this is a no-op beyond re-claiming the active video view -- which is the point: no control
		// panel / nav bar flicker across the switch either.
		setFullScreen(a, true);
	}

	/** True between a fullscreen exit being deferred behind the transition cover and it either
	 * completing or being superseded by a re-entry. See {@link #exitFullScreenUi}. */
	public boolean isFullScreenExitDeferred() {
		return deferredExitView != null;
	}

	private void finishDeferredExit() {
		View removed = deferredExitView;
		MainActivityDelegate a = deferredExitActivity;
		clearDeferredExit();
		// Re-entry won the race after all (or something else already put us back in fullscreen) --
		// the exit this was holding is simply moot now.
		if ((removed == null) || (a == null) || isFullScreen()) return;
		super.exitFullScreenUi(a, removed);
	}

	private void clearDeferredExit() {
		deferredExitView = null;
		deferredExitActivity = null;
		VideoView v = getFullScreenView();
		v.removeCallbacks(finishDeferredExitTask);
		if (v instanceof YoutubeVideoView yv) yv.setTransitionCoverHiddenListener(null);
	}

	/**
	 * Never while playing as music (the Music tab), whoever asks: that includes the Android Auto
	 * focus recovery, which re-enters fullscreen directly (see
	 * WebBrowserFragment#rebuildFullscreenVideoIfActive) and would otherwise bring video mode, and
	 * the control panel with it, back over the Music tab.
	 */
	@Override
	public FutureSupplier<Void> enterFullScreen() {
		if (MusicPlayer.isYoutubeAudioMode()) return completedVoid();
		return super.enterFullScreen();
	}

	@Override
	public boolean canEnterFullScreen() {
		MainActivityDelegate a = MainActivityDelegate.get(getWebView().getContext());
		MediaSessionCallback cb = a.getMediaSessionCallback();
		if (!((cb.getEngine() instanceof YoutubeMediaEngine))) return false;
		// Playing as music (the Music tab): no fullscreen video.
		if (MusicPlayer.isYoutubeAudioMode()) return false;
		int st = cb.getPlaybackState().getState();
		return (st == STATE_PLAYING) || (st == STATE_PAUSED);
	}

	protected boolean onTouchEvent(View v, MotionEvent event) {
		return isFullScreen() && getFullScreenView().onTouchEvent(event);
	}
}
