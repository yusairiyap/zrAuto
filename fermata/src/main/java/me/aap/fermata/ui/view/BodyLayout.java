package me.aap.fermata.ui.view;

import static me.aap.fermata.R.id.subtitles_fragment;
import static me.aap.fermata.ui.activity.MainActivityPrefs.L_SPLIT_PERCENT;
import static me.aap.fermata.ui.activity.MainActivityPrefs.P_SPLIT_PERCENT;
import static me.aap.utils.async.Completed.completedVoid;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.constraintlayout.widget.Guideline;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import me.aap.fermata.R;
import me.aap.fermata.addon.music.MusicTrackItem;
import me.aap.fermata.media.engine.MediaEngine;
import me.aap.fermata.media.engine.SubtitleStreamInfo;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.pref.MediaPrefs;
import me.aap.fermata.media.service.FermataServiceUiBinder;
import android.support.v4.media.session.PlaybackStateCompat;

import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.activity.MainActivityListener;
import me.aap.fermata.ui.activity.ScrollBarsController;
import me.aap.fermata.ui.fragment.MainActivityFragment;
import me.aap.fermata.ui.fragment.SubtitlesFragment;
import me.aap.utils.app.App;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.async.Promise;
import me.aap.utils.function.DoubleSupplier;
import me.aap.utils.pref.PreferenceStore.Pref;
import me.aap.utils.ui.UiUtils;
import me.aap.utils.ui.fragment.ActivityFragment;

/**
 * @author Andrey Pavlenko
 */
public class BodyLayout extends SplitLayout
		implements SwipeRefreshLayout.OnRefreshListener, SwipeRefreshLayout.OnChildScrollUpCallback,
		MainActivityListener, FermataServiceUiBinder.Listener, MediaSessionCallback.Listener {
	private static final long FADE_MS = 300L;
	private Mode mode;
	private FutureSupplier<?> startingPlayback = completedVoid();
	/** The list of settings categories beside a settings page on a wide window. */
	private final SettingsSplit settingsSplit = new SettingsSplit(this);

	public BodyLayout(@NonNull Context ctx, @Nullable AttributeSet attrs) {
		super(ctx, attrs);

		SwipeRefreshLayout srl = getSwipeRefresh();
		srl.setId(R.id.swiperefresh);
		srl.setOnRefreshListener(this);
		srl.setOnChildScrollUpCallback(this);
		setMode(Mode.FRAME);

		MainActivityDelegate.getActivityDelegate(ctx).onSuccess(a -> {
			FermataServiceUiBinder b = a.getMediaServiceBinder();
			b.addBroadcastListener(this);
			a.addBroadcastListener(this, FRAGMENT_CHANGED | ACTIVITY_DESTROY);
			b.getMediaSessionCallback().addBroadcastListener(this);
			onPlayableChanged(null, b.getCurrentItem());
		});
	}

	private final Paint topFadePaint = new Paint();
	private final float topFadeLen = UiUtils.toPx(getContext(), 20);
	// How far past the top edge the fade still reaches while the tool bar is scrolled away.
	private final float topFadeEdge = UiUtils.toPx(getContext(), 12);
	private int topFadeBg = Color.BLACK;
	private boolean topFadeBgResolved;
	// What the fade was last drawn for: the tool bar's bottom edge and how much of it is showing.
	private float topFadeEnd = -1f;
	private float topFadeAlpha;
	// computeTopFade()'s results.
	private float fadeEnd;
	private float fadeAlpha;

	/**
	 * Redraws the top fade whenever the tool bar moves or fades (its show/hide animation), since
	 * nothing else invalidates this layout then. Checked before every frame, cheaply.
	 */
	private final ViewTreeObserver.OnPreDrawListener topFadeSync = () -> {
		syncRefreshOffset();
		syncGlass();
		float end = -1f;
		float alpha = 0f;
		if (computeTopFade()) {
			end = fadeEnd;
			alpha = fadeAlpha;
		}
		logTopFade(end > 0f);
		if ((end != topFadeEnd) || (alpha != topFadeAlpha)) {
			topFadeEnd = end;
			topFadeAlpha = alpha;
			invalidate();
		}
		return true;
	};

	private final int[] refreshLoc1 = new int[2];
	private final int[] refreshLoc2 = new int[2];
	private int refreshOffsetFor = Integer.MIN_VALUE;

	/**
	 * The pull-to-refresh spinner comes down from under the floating tool bar pill, not from the
	 * top of the screen behind it. Only re-set once the tool bar is settled (not mid show/hide).
	 */
	private void syncRefreshOffset() {
		MainActivityDelegate a = MainActivityDelegate.getActivityDelegate(getContext()).peek();
		SwipeRefreshLayout srl = getSwipeRefresh();
		if ((a == null) || (srl == null) || srl.isRefreshing()) return;
		View tb = a.getToolBar();
		if ((tb == null) || (tb.getVisibility() != VISIBLE) || (tb.getHeight() == 0) ||
				(tb.getAlpha() < 1f) || (tb.getTranslationY() != 0f) || !srl.isAttachedToWindow()) {
			return;
		}
		srl.getLocationOnScreen(refreshLoc1);
		tb.getLocationOnScreen(refreshLoc2);
		int bottom = refreshLoc2[1] + tb.getHeight() - refreshLoc1[1];
		if (bottom == refreshOffsetFor) return;
		refreshOffsetFor = bottom;
		int circle = srl.getProgressCircleDiameter();
		srl.setProgressViewOffset(false, bottom - circle,
				bottom + Math.round(UiUtils.toPx(getContext(), 24)));
	}

	@Override
	protected void onAttachedToWindow() {
		super.onAttachedToWindow();
		getViewTreeObserver().addOnPreDrawListener(topFadeSync);
		Glass.addAnimListener(glide);
	}

	/** The UI style gliding to a new look: everything drawn again each frame (tiles and knobs blend by it). */
	private final Runnable glide = () -> Glass.invalidateTree(getRootView());

	@Override
	protected void onWindowVisibilityChanged(int visibility) {
		super.onWindowVisibilityChanged(visibility);
		if (visibility != VISIBLE) Glass.windowGone(this);
	}

	@Override
	protected void onDetachedFromWindow() {
		getViewTreeObserver().removeOnPreDrawListener(topFadeSync);
		Glass.removeAnimListener(glide);
		super.onDetachedFromWindow();
	}

	@Override
	protected void dispatchDraw(@NonNull Canvas canvas) {
		super.dispatchDraw(canvas);
		drawTopFade(canvas);
	}

	// ---- Glass (see ui/view/Glass) ----

	/** The content as last drawn, for the glass bars to blur (a RenderNode; Android 12+ only). */
	@Nullable
	private Object glassNode;
	private boolean glassActive;
	private boolean glassWeb;
	private long glassWebCheckAt;
	private float glassStatus;
	private long glassStatusAt;

	/**
	 * With glass on the bars, this layout draws itself through a RenderNode of its own, which the bars
	 * then draw again blurred (GlassLens): the same display list, so nothing is drawn twice here.
	 */
	@Override
	public void draw(@NonNull Canvas canvas) {
		if (glassActive && Glass.realBlur() && canvas.isHardwareAccelerated()) {
			drawGlassSource(canvas);
			Glass.invalidateSurfaces();
		} else {
			super.draw(canvas);
		}
	}

	@androidx.annotation.RequiresApi(android.os.Build.VERSION_CODES.S)
	private void drawGlassSource(Canvas canvas) {
		if (glassNode == null) glassNode = new android.graphics.RenderNode("glassSource");
		GlassLens.recordAndDraw(canvas, (android.graphics.RenderNode) glassNode, getWidth(), getHeight(), super::draw);
	}

	/**
	 * The recorded content, while the bars are glass and it can be blurred (Android 12+, no web page on
	 * screen); null otherwise, and the bars then draw only the tint.
	 */
	@androidx.annotation.RequiresApi(android.os.Build.VERSION_CODES.S)
	@Nullable
	public android.graphics.RenderNode getGlassSource() {
		if (!glassActive || !(glassNode instanceof android.graphics.RenderNode n) || !n.hasDisplayList()) return null;
		return n;
	}

	/**
	 * Before every frame: whether the bars blur this layout's content, and if so, the bars are drawn
	 * again with the content as it is now (invalidated here, before the frame's drawing, so no extra
	 * frame is asked for: only frames that happen anyway redraw them).
	 */
	private void syncGlass() {
		// Only in the tab mode (FRAME): never over fullscreen video (a SurfaceView or a web page, neither of which the recording
		// can show), and never with a WebView in the tab: drawing a WebView a second time flickered or crashed (see PageBlur).
		boolean want = Glass.realBlur() && Glass.wantsSource() && (getMode() == Mode.FRAME);
		MainActivityDelegate a = MainActivityDelegate.getActivityDelegate(getContext()).peek();
		ActivityFragment f = (a != null) ? a.getActiveFragment() : null;
		int id = (f != null) ? f.getFragmentId() : 0;
		// Over a web page the bars, menus and cards are solid, unless the page blurs itself under them.
		if (a != null) {
			Glass.setOverWebPage(this, (getMode() == Mode.FRAME) && !a.isVideoMode() &&
					((id == R.id.youtube_fragment) || (id == R.id.web_browser_fragment)));
		}
		if (want) {
			long now = SystemClock.uptimeMillis();
			// A WebView must not be drawn twice in a frame (it flickers): the web tabs are known at once,
			// before their first frame, and stay "web" while they fade out after a switch; any other
			// WebView is looked for twice a second.
			if ((id == R.id.youtube_fragment) || (id == R.id.web_browser_fragment)) {
				glassWebUntil = now + 600;
			} else if (now >= glassWebCheckAt) {
				glassWebCheckAt = now + 500;
				glassWeb = (f != null) && Glass.hasWebView(f.getView());
			}
			want = !glassWeb && (now >= glassWebUntil);
		}
		if (want != glassActive) {
			glassActive = want;
			invalidate();
			Glass.invalidateSurfaces();
		}
		// Only what moved is drawn again here; content changes come through onDescendantInvalidated.
		if (Glass.wantsSource()) Glass.syncSurfaces();
	}

	private long glassWebUntil;

	/**
	 * Something in the tab asked to be drawn again: the glass surfaces showing it blurred are drawn
	 * again too (in the same frame; nothing changed, nothing is redrawn). Not for a small thing that isn't
	 * under them, see {@link Glass#contentChanged}.
	 */
	@Override
	public void onDescendantInvalidated(@NonNull View child, @NonNull View target) {
		super.onDescendantInvalidated(child, target);
		if (glassActive) Glass.contentChanged(target);
	}

	/** {@link #statusBarInside()}, asked again at most once a second (window insets cost). */
	private float glassStatusInside() {
		long now = SystemClock.uptimeMillis();
		if (now >= glassStatusAt) {
			glassStatusAt = now + 1000;
			glassStatus = statusBarInside();
		}
		return glassStatus;
	}

	/**
	 * The One UI style top: content scrolling up under the floating tool bar pill fades into the
	 * background toward the top edge, down to a little past the pill, instead of showing at full
	 * strength in the gaps around it. Drawn over this layout's children but under the tool bar
	 * (which is above this layout), so the pill itself stays untouched. The mirror of the fade at
	 * the bottom, see FloatingBarsView#drawFade.
	 * <p>
	 * Never over video (fullscreen, or sharing the screen with a tab), a tab with its own
	 * background under the bars (see MainActivityFragment#drawsTopFade), or a web page: the
	 * YouTube tab and the browser start right below the pill (see
	 * MainActivityDelegate#insetWebViewTop), so a fade reaching past it would tint the page's own
	 * top bar. Follows the tool bar's own alpha, so it goes and comes back with the bars.
	 */
	private void drawTopFade(Canvas canvas) {
		if ((topFadeEnd <= 0f) || (topFadeAlpha <= 0f)) return;
		if (!topFadeBgResolved) {
			TypedArray ta = getContext().obtainStyledAttributes(
					new int[]{android.R.attr.colorBackground});
			topFadeBg = ta.getColor(0, Color.BLACK);
			ta.recycle();
			topFadeBgResolved = true;
		}
		int rgb = topFadeBg & 0x00FFFFFF;
		float a = topFadeAlpha;
		int[] colors = {rgb | (Math.round(0xEB * a) << 24), rgb | (Math.round(0xA6 * a) << 24),
				rgb};
		float end = topFadeEnd;
		float[] stops = {0f, Math.max(0f, Math.min(1f, (end - topFadeLen) / end)), 1f};
		topFadePaint.setShader(new LinearGradient(0, 0, 0, end, colors, stops,
				Shader.TileMode.CLAMP));
		canvas.drawRect(0, 0, getWidth(), end, topFadePaint);
	}

	private final int[] statusLoc = new int[2];
	// The last reason logged for the top fade being off, null while it's on: see logTopFade().
	@Nullable
	private String topFadeOffReason = "";

	/**
	 * Logs (to the Diagnostic log, when it's on) each time the top fade goes off or comes back,
	 * with why -- it was seen staying off on every tab until the app restarted.
	 */
	private void logTopFade(boolean on) {
		// Before a frame, every frame: nothing at all built unless the log is on.
		if (!DiagnosticLog.isEnabled()) return;
		String why = on ? null : whyNoTopFade();
		// The kind of reason, not its numbers (a bar's alpha or position while it fades or slides).
		String kind = (why == null) ? null : why.replaceAll("[0-9.]+", "#");
		if (java.util.Objects.equals(kind, topFadeOffReason)) return;
		topFadeOffReason = kind;
		DiagnosticLog.d(LogCat.BODY, "top fade", "state=" + ((why == null) ? "on" : "off"), "why=" + why);
	}

	private String whyNoTopFade() {
		if (getMode() != Mode.FRAME) return "mode " + getMode();
		MainActivityDelegate a = MainActivityDelegate.getActivityDelegate(getContext()).peek();
		if (a == null) return "no activity";
		if (a.isVideoMode()) return "video mode";
		if (a.isTopInsetWebViewShown()) return "web page shown";
		ActivityFragment f = a.getActiveFragment();
		if (!(f instanceof MainActivityFragment mf) || !mf.drawsTopFade()) return "tab " + f;
		View tb = a.getToolBar();
		if (tb == null) return "no tool bar";
		return "tool bar vis=" + tb.getVisibility() + " h=" + tb.getHeight() + " alpha=" +
				tb.getAlpha() + " y=" + tb.getY();
	}

	/** How far the status bar reaches down into this layout, 0 if it ends above it. */
	private float statusBarInside() {
		WindowInsetsCompat wi = ViewCompat.getRootWindowInsets(this);
		if (wi == null) return 0f;
		int top = wi.getInsets(WindowInsetsCompat.Type.statusBars()).top;
		getLocationInWindow(statusLoc);
		return Math.max(0, top - statusLoc[1]);
	}

	/** Into fadeEnd/fadeAlpha: where the fade ends in this view, and how strong; false for none. */
	private boolean computeTopFade() {
		if (getMode() != Mode.FRAME) return false;
		MainActivityDelegate a = MainActivityDelegate.getActivityDelegate(getContext()).peek();
		if ((a == null) || a.isVideoMode() || a.isTopInsetWebViewShown()) return false;
		if (!(a.getActiveFragment() instanceof MainActivityFragment f) || !f.drawsTopFade()) {
			return false;
		}
		View tb = a.getToolBar();
		if ((tb == null) || (tb.getVisibility() != VISIBLE) || (tb.getHeight() == 0)) return false;
		// Its plain alpha only: going with the bars when they're hidden (fullscreen), but not with the
		// fade of their sliding away while the content scrolls (ScrollBarsController, through the
		// transition alpha), which keeps a fade at the top edge, as One UI does.
		float alpha = tb.getAlpha();
		if (alpha <= 0f) return false;
		// Both are children of the same parent (main_activity). Where the tool bar sits when not
		// scrolled away; as it goes, the fade narrows down to a strip along the top edge.
		ScrollBarsController sb = a.getScrollBars();
		float slid = (sb != null) ? sb.getToolBarDy() : 0f;
		float hidden = (sb != null) ? sb.getToolBarHidden() : 0f;
		float rest = (tb.getY() - slid + tb.getHeight()) - getTop() + topFadeLen;
		// Down past the status bar too, where the content runs on behind it (edge to edge).
		// (Only worked out while it's away: asking for the window's insets every frame costs.)
		float end = rest;
		if (Glass.onBars()) {
			// Glass bars show the content through them: the fade only keeps the status bar readable.
			end = glassStatusInside() + topFadeLen;
		} else if (hidden > 0f) {
			end += (statusBarInside() + topFadeLen + topFadeEdge - rest) * hidden;
		}
		if (end <= 0f) return false;
		fadeEnd = end;
		fadeAlpha = Math.min(1f, alpha);
		return true;
	}

	@Override
	protected int getLayout(boolean portrait) {
		return portrait ? R.layout.body_layout : R.layout.body_layout_land;
	}

	@Override
	protected Pref<DoubleSupplier> getSplitPercentPref(boolean portrait) {
		return portrait ? P_SPLIT_PERCENT : L_SPLIT_PERCENT;
	}

	public Mode getMode() {
		return mode;
	}

	@Override
	public boolean dispatchTouchEvent(MotionEvent e) {
		// Only watched, never taken: which content the finger scrolls, see ScrollBarsController.
		MainActivityDelegate a = MainActivityDelegate.getActivityDelegate(getContext()).peek();
		ScrollBarsController sb = (a != null) ? a.getScrollBars() : null;
		if (sb != null) sb.onBodyTouch(this, e);
		return super.dispatchTouchEvent(e);
	}

	public boolean isFrameMode() {
		return getMode() == Mode.FRAME;
	}

	public boolean isVideoMode() {
		return getMode() == Mode.VIDEO;
	}

	public void setMode(Mode mode) {
		// The Music tab has no video mode: the fullscreen pane over it is a blank page with the video's
		// control panel on it. Whatever asks for it, the tab stays as it is.
		if ((mode == Mode.VIDEO) && isMusicTabActive()) {
			DiagnosticLog.w(LogCat.BODY, "video mode refused over the Music tab");
			mode = Mode.FRAME;
		}
		Mode oldMode = this.mode;
		if (oldMode != mode) {
			MainActivityDelegate act = MainActivityDelegate.getActivityDelegate(getContext()).peek();
			ActivityFragment shown = (act == null) ? null : act.getActiveFragment();
			DiagnosticLog.log(LogCat.BODY, "mode changed", "from=" + oldMode, "to=" + mode, "fragment=" + ((shown == null) ? null : shown.getClass().getSimpleName()));
		}
		this.mode = mode;
		Guideline gl = getGuideline();
		ConstraintLayout.LayoutParams lp = (ConstraintLayout.LayoutParams) gl.getLayoutParams();
		MainActivityDelegate a = getActivity();
		VideoView vv = getVideoView();
		boolean animate = (oldMode != mode) && isAttachedToWindow() && (getWidth() > 0);

		getSplitLine().setVisibility(GONE);
		getSplitHandle().setVisibility(GONE);

		switch (mode) {
			case FRAME -> {
				lp.guidePercent = isPortrait() ? 0f : 1f;
				// Only push this to the delegate when BodyLayout's own video mode is actually
				// changing -- e.g. FRAGMENT_CHANGED re-enters this with FRAME on every tab switch
				// where the active fragment isn't a MediaLibFragment (including the YouTube tab
				// itself), and BodyLayout was typically already in FRAME mode the whole time since
				// a WebView-hosted player never uses this generic VideoView. Calling
				// setVideoMode(false, vv) unconditionally there would clobber
				// getActiveVideoView() back to this unused generic VideoView, stomping on
				// whichever real VideoView (e.g. YouTube's) was legitimately active.
				if (oldMode != Mode.FRAME) a.setVideoMode(false, vv);
			}
			case VIDEO -> {
				lp.guidePercent = isPortrait() ? 1f : 0f;
				vv.showVideo();
				a.setVideoMode(true, vv);
				App.get().getHandler().post(vv::requestFocus);
				// Whatever the surface's own events did or did not do, the picture is handed to the
				// player once the screen has settled.
				postDelayed(() -> {
					if (isVideoMode()) a.getMediaSessionCallback().reattachVideoView();
				}, 500);
			}
		}

		gl.setLayoutParams(lp);

		// Only one of the video pane and the list shows: the other fades out as it fades in. Re-entered
		// with the mode it is already in (a tab change, a rotation), the panes are only put right --
		// never while the fade is still on its way, which that would cut short.
		if (animate) {
			showPane(mode, true);
		} else if (SystemClock.uptimeMillis() >= paneFadeEnd) {
			showPane(mode, false);
		}
	}

	private boolean isMusicTabActive() {
		MainActivityDelegate a = MainActivityDelegate.getActivityDelegate(getContext()).peek();
		ActivityFragment f = (a == null) ? null : a.getActiveFragment();
		return (f != null) && (f.getFragmentId() == R.id.music_addon);
	}

	// Identifies the latest fade of the panes, so that what an earlier one still has to do is dropped.
	private int paneFadeGen;
	// When that fade is over.
	private long paneFadeEnd;

	/**
	 * Shows the pane of {@code m} (the video, or the list) and hides the other one, fading when
	 * {@code animate}. Whatever the panes were left in by an earlier, interrupted fade -- hidden,
	 * half transparent -- is dealt with first: cancelling a view animation runs its end action, which
	 * for the fade-out of the other pane means hiding it, so that has to happen before this shows
	 * anything (hiding a pane that is meant to be showing left the screen blank, or a transparent
	 * black video pane over the list).
	 */
	private void showPane(Mode m, boolean animate) {
		View in = (m == Mode.VIDEO) ? getVideoView() : getSwipeRefresh();
		View out = (m == Mode.VIDEO) ? getSwipeRefresh() : getVideoView();
		int gen = ++paneFadeGen;
		in.animate().cancel();
		out.animate().cancel();

		boolean inShown = (in.getVisibility() == VISIBLE) && (in.getAlpha() >= 1f);
		// The video pane is not faded with its own alpha: its picture is a SurfaceView, whose surface
		// does not reliably follow its parent's alpha. Faded in from 0, an already existing surface
		// could keep the alpha of the fade's start: the pane at 1, the picture invisible, only the
		// pane's black background showing (sound playing, controls fine). It is up at once and its
		// picture fades in from black instead (VideoView#fadeInFromBlack), the list fading out.
		boolean video = (m == Mode.VIDEO);
		// A pane that is still on its way out comes back from where it is, not from nothing.
		if ((in.getVisibility() != VISIBLE) && !video) in.setAlpha(0f);
		if (in instanceof VideoView v) v.setSurfacesShown(true);
		in.setVisibility(VISIBLE);
		paneFadeEnd = animate ? (SystemClock.uptimeMillis() + FADE_MS) : 0L;

		if (video) {
			in.setAlpha(1f);
			if (animate && !inShown && (in instanceof VideoView vv)) vv.fadeInFromBlack(FADE_MS);
		} else if (animate && !inShown) {
			in.animate().alpha(1f).setDuration(FADE_MS).start();
		} else {
			in.setAlpha(1f);
		}

		if (animate && (out.getVisibility() == VISIBLE)) {
			out.animate().alpha(0f).setDuration(FADE_MS).withEndAction(() -> hidePane(out, gen)).start();
			// Should the end action be lost to a cancelled animation, the pane is still taken away.
			out.postDelayed(() -> hidePane(out, gen), FADE_MS + 100);
		} else {
			hidePane(out, gen);
		}
	}

	private void hidePane(View pane, int gen) {
		if (gen != paneFadeGen) return;
		// See VideoView#setSurfacesShown: the picture's surfaces go with the pane.
		if (pane instanceof VideoView v) v.setSurfacesShown(false);
		pane.setVisibility(GONE);
		pane.setAlpha(1f);
	}

	public VideoView getVideoView() {
		return findViewById(R.id.video_view);
	}


	private SwipeRefreshLayout getSwipeRefresh() {
		return findViewById(R.id.swiperefresh);
	}

	@Override
	protected void onConfigurationChanged(Configuration newConfig) {
		super.onConfigurationChanged(newConfig);
		setMode(getMode());
		post(() -> {
			try {
				if (isAttachedToWindow()) settingsSplit.sync(getActivity());
			} catch (RuntimeException ex) {
				// The activity is going (recreated by the new configuration): nothing to sync.
			}
		});
	}

	@Override
	public void onActivityEvent(MainActivityDelegate a, long e) {
		if (handleActivityDestroyEvent(a, e)) {
			FermataServiceUiBinder b = a.getMediaServiceBinder();
			b.removeBroadcastListener(this);
			b.getMediaSessionCallback().removeBroadcastListener(this);
		} else if (e == FRAGMENT_CHANGED) {
			// A new tab starts with the bars in full, wherever the last one had scrolled them.
			ScrollBarsController sb = a.getScrollBars();
			if (sb != null) sb.reset(false);
			// Fullscreen video carries on over a tab that plays video itself (the one it was started
			// from, Downloads); any other tab is in front of a video that plays on behind it.
			if (isVideoMode() && (a.getActiveFragment() instanceof MainActivityFragment f) &&
					f.isVideoModeSupported()) {
				return;
			}
			setMode(Mode.FRAME);
		}
		if (e == FRAGMENT_CHANGED) settingsSplit.sync(a);
	}

	public void playItem(MediaLib.PlayableItem i) {
		startingPlayback.cancel();
		MainActivityDelegate a = getActivity();

		if (i.isVideo() && !i.isExternal() && !getVideoView().isSurfaceCreated() &&
				!a.getMediaSessionCallback().hasCustomEngineProvider()) {
			setMode(BodyLayout.Mode.VIDEO);
			getVideoView().onSurfaceCreated(() -> playItem(i));
			return;
		}

		FermataServiceUiBinder b = a.getMediaServiceBinder();
		MediaLib.PlayableItem cur = b.getCurrentItem();
		startingPlayback = new Promise<Void>().thenRun(() -> startingPlayback = completedVoid());
		a.setContentLoading(startingPlayback);
		b.playItem(i);
		MediaEngine eng = b.getCurrentEngine();
		if (i.equals(cur) && (eng != null) && eng.isVideoModeRequired())
			setMode(BodyLayout.Mode.VIDEO);
	}

	/**
	 * Plays a downloaded YouTube video (an external item, whose own player is the YouTube tab's
	 * page) from its file, fullscreen, from wherever it was started -- the way a local video
	 * plays: the picture's surface first, then the engine. Leaving fullscreen returns to the
	 * screen it was started from.
	 */
	public void playLocalVideo(MediaLib.PlayableItem i) {
		startingPlayback.cancel();
		MainActivityDelegate a = getActivity();
		// Fullscreen first, and once: the engine is given the picture's surface only if it is there
		// when the engine is created, and changing the mode again and again while it is still
		// moving leaves the two panes half-way (the info overlay stretched, no picture).
		if (!isVideoMode()) {
			// Through black into the picture, as YouTube's video comes.
			a.fadeToBlackForLocalVideo();
			setMode(Mode.VIDEO);
		}
		Runnable play = () -> a.getMediaServiceBinder().playItem(i);
		if (!getVideoView().isSurfaceCreated() && !a.getMediaSessionCallback().hasCustomEngineProvider()) {
			getVideoView().onSurfaceCreated(play);
		} else {
			play.run();
		}
	}

	@Override
	public void onPlayableChanged(MediaLib.PlayableItem oldItem, MediaLib.PlayableItem newItem) {
		startingPlayback.cancel();
		MainActivityDelegate a = getActivity();
		if (!(a.getActiveFragment() instanceof MainActivityFragment f)) return;
		if (f instanceof SubtitlesFragment) a.goToCurrent();
		MediaEngine eng = a.getMediaServiceBinder().getCurrentEngine();

		if ((newItem == null) || !newItem.isVideo() || (eng == null) ||
				(eng.getId() == MediaPrefs.MEDIA_ENG_YT)) {
			// Whatever tab is showing: a track without a picture must never find the fullscreen video
			// pane still up (black, over the Music tab) from the video before it.
			setMode(Mode.FRAME);
		} else if (!f.isVideoModeSupported()) {
			// The video plays on behind a tab that does not show it.
			return;
		} else {
			if (!eng.isVideoModeRequired()) setMode(Mode.FRAME);
			else if (isFrameMode()) setMode(Mode.VIDEO);
			else getVideoView().showVideo();
		}

		// A black that covered the switch from one file to the next (never YouTube's: its own video
		// lifts that).
		if ((eng != null) && (newItem != null) && (eng.getId() != MediaPrefs.MEDIA_ENG_YT)) {
			a.liftLocalVideoCover(false);
		}

		if ((eng != null) && (newItem != null) && !newItem.isVideo() && (getMode() == Mode.FRAME)) {
			eng.selectSubtitleStream();
		}
	}

	@Override
	public void onPlaybackStateChanged(MediaSessionCallback cb, PlaybackStateCompat state) {
		MainActivityDelegate a = getActivity();
		// The black over the start of a downloaded video goes once it plays.
		if (state.getState() == PlaybackStateCompat.STATE_PLAYING) {
			a.liftLocalVideoCover(true);
			// Playing: the loading circle of the start (shown over whatever tab is up) has done its job.
			startingPlayback.cancel();
		}
		// Over a list the fullscreen button comes and goes with whether a video plays.
		if (!isVideoMode()) a.updateExtraFabsVisibility();
	}

	@Override
	public void onSubtitleStreamChanged(MediaSessionCallback cb, @Nullable SubtitleStreamInfo info) {
		if (getMode() != Mode.FRAME) return;
		var i = cb.getCurrentItem();
		if ((i == null) || i.isVideo()) return;
		var a = getActivity();
		var f = a.getActiveFragment();
		// A Music tab track (a downloaded video played as music, say) that has a subtitle stream
		// is still shown by the Music tab: its own screen, never the Subtitles tab, which with
		// nothing to show is the blank page with the control panel in front.
		if ((info != null) && ((i instanceof MusicTrackItem) || isMusicTabActive())) {
			DiagnosticLog.log(LogCat.BODY, "subtitle stream on a Music tab track: Subtitles tab not shown");
			return;
		}
		if (info == null) {
			if (f instanceof SubtitlesFragment) a.goToCurrent();
		} else if (f instanceof SubtitlesFragment) {
			((SubtitlesFragment) f).restart();
		} else {
			a.showFragment(subtitles_fragment);
		}
	}

	@Override
	public void onPlaybackError(String message) {
		// The black that covered the way to a video that is not coming.
		getActivity().liftVideoSwitchFade();
		onPlaybackStopped();
		Toast.makeText(getContext(), message, Toast.LENGTH_LONG).show();
	}

	@Override
	public void onPlaybackStopped() {
		startingPlayback.cancel();
		var a = getActivity();
		// Nothing plays any more (an error, the end of the list, a stop): the fullscreen video would
		// only be a black screen with the control panel on it.
		a.liftLocalVideoCover(true);
		if (isVideoMode()) setMode(Mode.FRAME);
		if (a.getActiveFragment() instanceof SubtitlesFragment) a.goToCurrent();
	}

	@Override
	public void onRefresh() {
		ActivityFragment f = getActivity().getActiveFragment();
		if (f != null) f.onRefresh(getSwipeRefresh()::setRefreshing);
	}

	@Override
	public boolean canChildScrollUp(@NonNull SwipeRefreshLayout parent, @Nullable View child) {
		MainActivityDelegate a = getActivity();
		if (a.isMenuActive()) return true;
		ActivityFragment f = a.getActiveFragment();
		return (f != null) && f.canScrollUp();
	}

	public enum Mode {
		FRAME, VIDEO
	}
}
