package me.aap.fermata.ui.view;

import static android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
import static android.view.KeyEvent.KEYCODE_DPAD_CENTER;
import static android.view.KeyEvent.KEYCODE_DPAD_DOWN;
import static android.view.KeyEvent.KEYCODE_DPAD_LEFT;
import static android.view.KeyEvent.KEYCODE_DPAD_RIGHT;
import static android.view.KeyEvent.KEYCODE_DPAD_UP;
import static android.view.KeyEvent.KEYCODE_ENTER;
import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static androidx.core.text.HtmlCompat.FROM_HTML_MODE_LEGACY;
import static androidx.core.text.HtmlCompat.fromHtml;
import static me.aap.fermata.media.lib.MediaLib.PlayableItem;
import static me.aap.fermata.media.pref.MediaPrefs.SCALE_16_9;
import static me.aap.fermata.media.pref.MediaPrefs.SCALE_4_3;
import static me.aap.fermata.media.pref.MediaPrefs.SCALE_BEST;
import static me.aap.fermata.media.pref.MediaPrefs.SCALE_FILL;
import static me.aap.fermata.media.pref.MediaPrefs.SCALE_ORIGINAL;
import static me.aap.fermata.media.pref.MediaPrefs.SUB_SIZE;
import static me.aap.utils.async.Completed.completedNull;
import static me.aap.utils.ui.UiUtils.isVisible;
import static me.aap.utils.ui.UiUtils.toIntPx;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.PointerIcon;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.circularreveal.CircularRevealFrameLayout;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.media.engine.MediaEngine;
import me.aap.fermata.media.pref.MediaPrefs;
import me.aap.fermata.media.service.FermataServiceUiBinder;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.media.sub.SubGrid;
import me.aap.fermata.media.sub.Subtitles;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.activity.MainActivityListener;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.async.Promise;
import me.aap.utils.function.BiConsumer;
import me.aap.utils.log.Log;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.ui.view.NavBarView;

/**
 * @author Andrey Pavlenko
 */
public class VideoView extends FrameLayout
		implements SurfaceHolder.Callback, View.OnLayoutChangeListener, PreferenceStore.Listener,
		MainActivityListener, BiConsumer<SubGrid.Position, Subtitles.Text>, RightClick.Target {
	private final Set<PreferenceStore.Pref<?>> prefChange = new HashSet<>(
			Arrays.asList(MediaPrefs.VIDEO_SCALE, MediaPrefs.AUDIO_DELAY, MediaPrefs.AUDIO_DELAY_AA,
					MediaPrefs.SUB_DELAY));
	private SubDrawer subDrawer;
	private FutureSupplier<?> createSurface = new Promise<>();
	private View dimOverlay;
	@Nullable
	private InfoOverlayView infoOverlay;
	@Nullable
	private NativeFullscreen nativeFullscreen;
	/** Latest known on-screen visibility of the fullscreen video control panel, pushed by
	 * {@code ControlPanelView} -- see {@link #setControlPanelVisible}. Assumed visible until told
	 * otherwise so the overlay isn't wrongly hidden before the first real update arrives. */
	private boolean controlPanelVisible = true;
	/** The YouTube-like title/center buttons/double tap feedback over the picture. */
	private final VideoControlsOverlay controls;
	/** Whether the Info Overlay is moved to the top right, out of the shown title's way. */
	private boolean infoAtRight;
	/** The Info Overlay's own place (MainActivityPrefs.CLOCK_POS_*). */
	private int infoPos = MainActivityPrefs.CLOCK_POS_NONE;
	private static final long INFO_FADE_MS = 150L;

	public VideoView(Context context) {
		this(context, null);
	}

	public VideoView(Context context, AttributeSet attrs) {
		super(context, attrs);
		init(context);
		// YouTube's captions in the user's style, over the picture and under the controls.
		addView(new CaptionsOverlayView(context), new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
		// Over everything init() put in (the picture, the black fades, the dim, YouTube's cover).
		// The picture is shrunk by a transform while a panel is docked; what is drawn over it (title, buttons, Info overlay) is
		// drawn at full size and reaches beyond this view's own bounds in that scale, so it must not be clipped to them.
		setClipChildren(false);
		controls = new VideoControlsOverlay(context, !hasBufferingSpinner());
		addView(controls, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
		getActivity().onSuccess(a -> {
			a.addBroadcastListener(this);
			a.getLib().getPrefs().addBroadcastListener(this);
			// Each VideoView instance (including a YoutubeVideoView, which YoutubeFragment creates as
			// a separate instance from BodyLayout's own fixed one) manages its own Info Overlay and
			// reacts to preference changes directly, rather than relying on a single centralized
			// update -- otherwise a VideoView instance that isn't "the" one a centralized handler knows
			// about never picks up a change until it's recreated (e.g. on app restart).
			a.getPrefs().addBroadcastListener(this);
			refreshInfoOverlay();
		});
	}

	protected void init(Context context) {
		setBackgroundColor(Color.BLACK);
		addView(newVideoSurfaceView(), 0);
		addView(newSubtitleSurfaceView(), 1);

		fadeOverlay = new View(context);
		fadeOverlay.setLayoutParams(new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
		fadeOverlay.setBackgroundColor(Color.BLACK);
		fadeOverlay.setVisibility(GONE);
		fadeOverlay.setClickable(false);
		fadeOverlay.setFocusable(false);
		addView(fadeOverlay);

		addDimOverlay(context);

		addOnLayoutChangeListener(this);
		setLayoutParams(new CircularRevealFrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
		setFocusable(true);
	}

	/**
	 * Adds the night-driving dim overlay as the last child and returns it. Subclasses that
	 * override {@link #init(Context)} without calling {@code super.init(context)} (e.g.
	 * {@code YoutubeVideoView}, which builds its own child structure) must call this themselves to
	 * support {@link #setDimOverlay}.
	 */
	/**
	 * The picture's surfaces follow the pane: hidden with it, made again when it shows. A SurfaceView
	 * reacts only to its own visibility, not its parent's: left visible in a hidden pane, its surface
	 * lived on, lost its place on screen, and was not always put back when the pane came back (frames
	 * drawn into it, the pane up, only its black showing). Hidden with the pane, it is made anew each
	 * time, the way a first start always worked.
	 */
	public void setSurfacesShown(boolean shown) {
		int vis = shown ? VISIBLE : GONE;
		for (int i = 0, n = getChildCount(); i < n; i++) {
			View c = getChildAt(i);
			if ((c instanceof SurfaceView) && (c.getVisibility() != vis)) c.setVisibility(vis);
		}
	}

	private SurfaceView newVideoSurfaceView() {
		SurfaceView v = new SurfaceView(getContext());
		FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT);
		lp.gravity = Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL;
		v.setLayoutParams(lp);
		v.getHolder().addCallback(this);
		return v;
	}

	private SurfaceView newSubtitleSurfaceView() {
		SurfaceView v = new SurfaceView(getContext());
		FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT);
		lp.gravity = Gravity.FILL;
		v.setLayoutParams(lp);
		v.setZOrderMediaOverlay(true);
		v.setZOrderOnTop(true);
		v.getHolder().setFormat(PixelFormat.TRANSLUCENT);
		v.getHolder().addCallback(this);
		return v;
	}

	/**
	 * Throws the picture's two SurfaceViews away and puts new ones in their place, so that the video
	 * comes up on surfaces made just now: what a first start always has, and what a return to video
	 * (from music, from the background) did not, its old surface reused and staying black although
	 * frames were drawn into it. Wait for {@link #onSurfaceCreated} before giving them to a player.
	 * A no-op for subclasses that build other children (YoutubeVideoView).
	 */
	public void recreateSurfaces() {
		if (!(getChildAt(0) instanceof SurfaceView old) || !(getChildAt(1) instanceof SurfaceView oldSub)) {
			return;
		}
		DiagnosticLog.d(LogCat.BODY, "video surfaces made anew");
		old.getHolder().removeCallback(this);
		oldSub.getHolder().removeCallback(this);
		if (createSurface.isDone()) createSurface = new Promise<>();
		// The player lets go of the old one before it goes.
		getActivity().onSuccess(a -> a.getMediaSessionCallback().removeVideoView(this));
		int vis = old.getVisibility();
		SurfaceView v = newVideoSurfaceView();
		SurfaceView s = newSubtitleSurfaceView();
		v.setVisibility(vis);
		s.setVisibility(vis);
		removeViewAt(1);
		removeViewAt(0);
		addView(v, 0);
		addView(s, 1);
	}

	/** Whether {@code h} belongs to one of the surfaces in place now (not a discarded one). */
	private boolean isCurrent(SurfaceHolder h) {
		return (h == getVideoSurface().getHolder()) || (h == getSubtitleSurface().getHolder());
	}

	// Black over the picture, faded out when the video comes up (see fadeInFromBlack()).
	@Nullable
	private View fadeOverlay;

	/**
	 * The picture fades in from black: a black view over it fading out. The pane itself can't be
	 * faded (alpha on it): the picture is a SurfaceView, a separate layer that does not reliably
	 * follow its parent's alpha and could stay invisible after such a fade (a black video area with
	 * the sound playing). An ordinary view over it fades like any other. A no-op for subclasses that
	 * build their own children (YoutubeVideoView: its WebView fades with the pane as usual).
	 */
	public void fadeInFromBlack(long durationMs) {
		View o = fadeOverlay;
		if (o == null) return;
		o.animate().cancel();
		o.setAlpha(1f);
		o.setVisibility(VISIBLE);
		o.animate().alpha(0f).setDuration(durationMs).withEndAction(() -> o.setVisibility(GONE)).start();
		// Whatever happens to the animation, the black does not stay.
		o.postDelayed(() -> {
			if (o.getAlpha() > 0f) {
				o.animate().cancel();
				o.setVisibility(GONE);
			}
		}, durationMs + 500);
	}

	/**
	 * The last moments of a local video fade to black (see MediaEngineBase's end watch), as
	 * YouTube's do: the same black view as {@link #fadeInFromBlack}, from wherever it is. Lifted by
	 * the next picture's first frame ({@link #liftBlack}), or after a while should none come.
	 */
	public void fadeToBlack(long durationMs) {
		View o = fadeOverlay;
		if (o == null) return;
		o.animate().cancel();
		if (o.getVisibility() != VISIBLE) o.setAlpha(0f);
		o.setVisibility(VISIBLE);
		o.animate().alpha(1f).setDuration(durationMs).start();
		int gen = ++blackGen;
		o.postDelayed(() -> {
			if (gen == blackGen) liftBlack(FADE_IN_FAILSAFE_MS);
		}, durationMs + 5000);
	}

	/** Takes the black of {@link #fadeToBlack} away, from wherever it is; a no-op when it is not up. */
	public void liftBlack(long durationMs) {
		View o = fadeOverlay;
		if ((o == null) || (o.getVisibility() != VISIBLE)) return;
		blackGen++;
		o.animate().cancel();
		o.animate().alpha(0f).setDuration(durationMs).withEndAction(() -> o.setVisibility(GONE)).start();
	}

	// Identifies the latest fadeToBlack(), so that the failsafe of an earlier one is dropped.
	private int blackGen;
	private static final long FADE_IN_FAILSAFE_MS = 300;

	protected View addDimOverlay(Context context) {
		dimOverlay = new View(context);
		dimOverlay.setLayoutParams(new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
		dimOverlay.setVisibility(GONE);
		dimOverlay.setClickable(false);
		dimOverlay.setFocusable(false);
		addView(dimOverlay);
		return dimOverlay;
	}

	/**
	 * Shows/hides the night-driving dim overlay. {@code opacityPercent} is 0-100,
	 * {@code rgbColor} is an opaque RGB color whose alpha channel is ignored.
	 * <p>
	 * {@code dimOverlay} is {@code null} for subclasses (e.g. {@code YoutubeVideoView}) that
	 * override {@link #init(Context)} without calling {@code super.init(context)} to build their
	 * own child structure -- those act as plain fullscreen containers, not real playback surfaces,
	 * so this is a no-op for them rather than a crash.
	 */
	public void setDimOverlay(boolean show, int opacityPercent, int rgbColor) {
		if (dimOverlay == null) return;
		if (show) {
			int alpha = Math.round(opacityPercent * 255 / 100f);
			dimOverlay.setBackgroundColor((alpha << 24) | (rgbColor & 0x00FFFFFF));
		}
		dimOverlay.setVisibility(show ? VISIBLE : GONE);
	}

	/**
	 * A video source that has its own native fullscreen playback, separate from the app's own
	 * video mode -- e.g. a WebView-hosted YouTube player, whose fullscreen is the browser's custom
	 * view rather than anything this module controls.
	 */
	public interface NativeFullscreen {
		boolean isNativeFullscreen();

		void setNativeFullscreen(boolean fullscreen);
	}

	/**
	 * Lets such a source (wired up by {@code modules/web}) register itself here, so that both
	 * {@link me.aap.fermata.action.Action#FULLSCREEN_TOGGLE} and
	 * {@link me.aap.fermata.ui.activity.MainActivityDelegate#exitVideoMode()} can defer to it
	 * instead of driving the app's own video mode. This base module can't reference the feature
	 * module directly, so the feature module reaches in and sets this -- same inversion as
	 * {@link #addDimOverlay}.
	 */
	public void setNativeFullscreen(@Nullable NativeFullscreen fs) {
		nativeFullscreen = fs;
	}

	/**
	 * {@code true} only for a web-embedded video source (YouTube) that manages its own fullscreen
	 * chrome via {@link #setNativeFullscreen}; {@code false} for local playback (ExoPlayer/VLC/
	 * MediaPlayer), which has no such handler registered.
	 */
	public boolean hasNativeFullscreen() {
		return nativeFullscreen != null;
	}

	/** Returns {@code true} if a registered native fullscreen handled the toggle. */
	/** Whether a WebView-hosted player (YouTube) is showing its video in its own fullscreen. */
	public boolean isInNativeFullscreen() {
		NativeFullscreen fs = nativeFullscreen;
		return (fs != null) && fs.isNativeFullscreen();
	}

	public boolean toggleNativeFullscreen() {
		NativeFullscreen fs = nativeFullscreen;
		if (fs == null) return false;
		fs.setNativeFullscreen(!fs.isNativeFullscreen());
		return true;
	}

	/** Returns {@code true} only if a native fullscreen really was active and has now been left. */
	public boolean exitNativeFullscreen() {
		NativeFullscreen fs = nativeFullscreen;
		if ((fs == null) || !fs.isNativeFullscreen()) return false;
		fs.setNativeFullscreen(false);
		return true;
	}

	@Override
	protected void onConfigurationChanged(Configuration newConfig) {
		super.onConfigurationChanged(newConfig);
		if (subDrawer == null) return;
		var a = getActivity().peek();
		if (a != null) a.post(this::drawSubtitles);
	}

	public SurfaceView getVideoSurface() {
		return (SurfaceView) getChildAt(0);
	}

	@Nullable
	public SurfaceView getSubtitleSurface() {
		return (SurfaceView) getChildAt(1);
	}


	/** Re-reads the Info Overlay prefs and applies them to this view's overlay panel. */
	public void refreshInfoOverlay() {
		getActivity().onSuccess(a -> {
			MainActivityPrefs p = a.getPrefs();
			setInfoOverlay(p.getClockPosPref(a), p.getInfoOverlayShowClockPref(a),
					p.getInfoOverlayShowClockIconPref(a), p.getInfoOverlayShowBatteryPctPref(a),
					p.getInfoOverlayShowBatteryIconPref(a), p.getInfoOverlayShowBatteryTempPref(a),
					p.getInfoOverlayShowTempIconPref(a), p.getInfoOverlayShowDistancePref(a),
					p.getInfoOverlayShowDistanceIconPref(a),
					p.getInfoOverlayOnlyWhenControlPanelVisiblePref(a), p.getInfoOverlaySizePref(a));
		});
	}

	public void setInfoOverlay(int pos, boolean showClock, boolean showClockIcon,
														 boolean showBatteryPct, boolean showBatteryIcon, boolean showBatteryTemp,
														 boolean showTempIcon, boolean showDistance, boolean showDistanceIcon,
														 boolean onlyWhenControlPanelVisible, float size) {
		MainActivityPrefs mp = MainActivityPrefs.get();
		MainActivityDelegate ad = getActivity().peek();
		boolean dataUsage = mp.getInfoOverlayShowDataUsagePref(ad);
		boolean dataRemaining = mp.getInfoOverlayShowDataRemainingPref(ad);
		boolean downloaded = mp.getInfoOverlayShowDownloadedPref(ad);
		boolean dataSession = mp.getInfoOverlayShowDataSessionPref(ad);
		boolean power = mp.getInfoOverlayShowPowerPref(ad);
		boolean show = (pos != MainActivityPrefs.CLOCK_POS_NONE) &&
				(showClock || showBatteryPct || showBatteryTemp || showDistance || dataUsage ||
						dataRemaining || downloaded || dataSession || power);

		if (!show) {
			if (infoOverlay != null) {
				infoOverlay.setItems(false, false, false, false, false, false, false, false);
				infoOverlay.setDataItems(false, false, false);
				infoOverlay.setSessionItem(false, true, false);
				infoOverlay.setPowerItem(false, true);
				infoOverlay.setDownloadedItem(false);
			}
			return;
		}

		if (infoOverlay == null) {
			infoOverlay = new InfoOverlayView(getContext());
			infoOverlay.setControlPanelVisible(controlPanelVisible);
			Context ctx = getContext();
			int m = toIntPx(ctx, 10);
			FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
			lp.setMargins(m, m, m, m);
			addView(infoOverlay, lp);
			infoOverlay.setHiddenListener(() -> {
				if (infoResetWhenHidden && !infoAtRight) setInfoTranslation(infoOverlay, splitShiftX());
			});
			// Keeps it at the top right while the title is shown, however its width or place changes.
			infoOverlay.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
				if (splitShare > 0f) refreshInfoSplit();
				if ((l == ol) && (r == or)) return;
				boolean right = controls.isTitleShown() && isInTitleWay((InfoOverlayView) v);
				if (right != infoAtRight) {
					moveInfoOverlay(right, true);
				} else {
					if (infoAtRight) setInfoTranslation((InfoOverlayView) v, infoRightShift(v));
					updateTitleInset();
				}
			});
		}

		int gravity = Gravity.TOP;
		switch (pos) {
			case MainActivityPrefs.CLOCK_POS_LEFT -> gravity |= Gravity.START;
			case MainActivityPrefs.CLOCK_POS_RIGHT -> gravity |= Gravity.END;
			case MainActivityPrefs.CLOCK_POS_CENTER -> gravity |= Gravity.CENTER;
		}

		infoPos = pos;
		FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) infoOverlay.getLayoutParams();
		lp.gravity = gravity;
		infoOverlay.setLayoutParams(lp);
		infoOverlay.setSize(size);
		infoOverlay.setOnlyWhenControlPanelVisible(onlyWhenControlPanelVisible);
		infoOverlay.setOrder(mp.getInfoOverlayOrderPref(ad));
		infoOverlay.setItems(showClock, showClockIcon, showBatteryPct, showBatteryIcon, showBatteryTemp,
				showTempIcon, showDistance, showDistanceIcon);
		infoOverlay.setDataItems(dataUsage, dataRemaining, mp.getInfoOverlayShowDataIconPref(ad));
		infoOverlay.setSessionItem(dataSession, mp.getInfoOverlayDataSessionBarPref(ad),
				mp.getInfoOverlayDataSessionLeftPref(ad));
		infoOverlay.setPowerItem(power, mp.getInfoOverlayShowPowerIconPref(ad));
		infoOverlay.setDownloadedItem(downloaded);
	}

	/**
	 * Called by {@code ControlPanelView} whenever its own on-screen visibility flips, so the Info
	 * Overlay's "only show while control panel is visible" option can react immediately rather than
	 * waiting for the next unrelated overlay refresh.
	 */
	public void setControlPanelVisible(boolean controlPanelVisible) {
		if (this.controlPanelVisible == controlPanelVisible) return;
		this.controlPanelVisible = controlPanelVisible;
		if (infoOverlay != null) infoOverlay.setControlPanelVisible(controlPanelVisible);
	}

	/** Whether this view shows a loading circle of its own while the video buffers (YouTube's). */
	protected boolean hasBufferingSpinner() {
		return false;
	}

	public VideoControlsOverlay getControls() {
		return controls;
	}

	/** How much of the width is given to the side panel (the comments), 0 .. 0.8; 0 for none. */
	private float splitShare;
	private boolean parentClipSaved;
	private boolean parentClipWas = true;
	/** The black behind the shrunk picture, under this view in its parent (only while split). */
	@Nullable
	private View splitBackdrop;

	/**
	 * Fits the picture, with everything drawn on it (captions, controls), into the left
	 * {@code 1 - share} of the screen, the rest being left to a panel docked on the right (the
	 * comments beside the video). It is a transform, not a resize: the view keeps its size, so a
	 * YouTube player in it isn't restarted by it (a resize does that), and the surfaces of local video
	 * keep theirs. The picture stays centred vertically, with black above and below it.
	 */
	public void setSplitShare(float share) {
		share = Math.max(0f, Math.min(0.8f, share));
		if (share == splitShare) return;
		splitShare = share;
		controls.setSplit(share, getWidth());
		refreshInfoSplit();
		MainActivityDelegate ad = getActivity().peek();
		if (ad != null) {
			ad.getControlPanel().setDockShare(share);
			ad.getFabDock().setShare(share);
		}
		// A view's drawing is clipped to its own bounds when its parent clips children: the title and the Info overlay are drawn
		// at the screen's top, outside this (shrunk) view's bounds, so the parent must not.
		if (getParent() instanceof ViewGroup pg) {
			if (share > 0f) {
				if (!parentClipSaved) {
					parentClipSaved = true;
					parentClipWas = pg.getClipChildren();
				}
				pg.setClipChildren(false);
			} else if (parentClipSaved) {
				parentClipSaved = false;
				pg.setClipChildren(parentClipWas);
			}
		}
		if (share > 0f) {
			ensureSplitBackdrop();
			float s = 1f - share;
			setPivotX(0f);
			setPivotY(getHeight() / 2f);
			setScaleX(s);
			setScaleY(s);
		} else {
			setScaleX(1f);
			setScaleY(1f);
			// Back to the default pivot, the centre.
			setPivotX(getWidth() / 2f);
			setPivotY(getHeight() / 2f);
			removeSplitBackdrop();
		}
	}

	public float getSplitShare() {
		return splitShare;
	}

	@Override
	protected void onSizeChanged(int w, int h, int oldw, int oldh) {
		super.onSizeChanged(w, h, oldw, oldh);
		setPivotY(h / 2f);
		setPivotX((splitShare > 0f) ? 0f : (w / 2f));
		if (splitShare > 0f) controls.setSplit(splitShare, w);
		refreshInfoSplit();
	}

	/**
	 * The Info Overlay keeps its size beside a docked panel, like the title: it cancels the picture's shrink on itself (same
	 * pivot as the picture, scale 1/(1-share)) and sits at the end of the room the panel leaves instead of at the screen's.
	 * {@code infoShift} is the shift on screen from where it is laid out; the translation is that over the shrink.
	 */
	private float infoShift;

	/** How far the overlay's own place moves on screen so that it keeps to the free part of the width. */
	private float splitShiftX() {
		if (splitShare <= 0f) return 0f;
		float cut = getWidth() * splitShare;
		return switch (infoPos) {
			case MainActivityPrefs.CLOCK_POS_RIGHT -> -cut;
			case MainActivityPrefs.CLOCK_POS_CENTER -> -cut / 2f;
			default -> 0f;
		};
	}

	private void applyInfoShift(InfoOverlayView io, float shift) {
		infoShift = shift;
		io.setTranslationX(shift / Math.max(0.2f, 1f - splitShare));
	}

	private void refreshInfoSplit() {
		InfoOverlayView io = infoOverlay;
		if (io == null) return;
		if (splitShare > 0f) {
			float k = 1f / (1f - splitShare);
			// The picture's pivot (left edge, middle of the height) in the overlay's own coordinates.
			io.setPivotX(-io.getLeft());
			io.setPivotY(getHeight() / 2f - io.getTop());
			io.setScaleX(k);
			io.setScaleY(k);
		} else {
			io.setScaleX(1f);
			io.setScaleY(1f);
		}
		if (!io.isOnlyWhenControlPanelVisible() || infoAtRight || io.isShown() || (splitShare > 0f)) {
			applyInfoShift(io, infoAtRight ? infoRightShift(io) : splitShiftX());
		}
	}

	private void ensureSplitBackdrop() {
		if ((splitBackdrop != null) || !(getParent() instanceof ViewGroup p)) return;
		View b = new View(getContext());
		b.setBackgroundColor(Color.BLACK);
		b.setClickable(false);
		b.setFocusable(false);
		b.setElevation(getElevation());
		ViewGroup.LayoutParams lp;
		if (p instanceof androidx.constraintlayout.widget.ConstraintLayout) {
			var c = new androidx.constraintlayout.widget.ConstraintLayout.LayoutParams(0, 0);
			c.topToTop = c.bottomToBottom = c.startToStart = c.endToEnd =
					androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID;
			lp = c;
		} else {
			lp = new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT);
		}
		// Right under this view: whatever else is behind the picture stays hidden.
		p.addView(b, Math.max(0, p.indexOfChild(this)), lp);
		splitBackdrop = b;
	}

	private void removeSplitBackdrop() {
		View b = splitBackdrop;
		splitBackdrop = null;
		if ((b != null) && (b.getParent() instanceof ViewGroup p)) p.removeView(b);
	}

	/**
	 * Shows/hides the middle buttons and the title over the picture (see {@link
	 * VideoControlsOverlay}). While the title is up, the Info Overlay glides over to the top right if
	 * it's in the title's way (see {@link #isInTitleWay}), and back to its own place once the title
	 * goes.
	 */
	public void showControls(boolean center, boolean title, boolean animate) {
		controls.setShown(center, title, animate);
		InfoOverlayView io = infoOverlay;
		moveInfoOverlay(title && (io != null) && isInTitleWay(io), animate);
	}

	/**
	 * Whether the Info Overlay, in its own place, is where the title goes: always at the top left
	 * (the title starts there), never at the top right (already where it would go; the title is cut
	 * short before it instead), and at the top center only when the title is long enough to run into it.
	 */
	private boolean isInTitleWay(InfoOverlayView io) {
		if (infoPos == MainActivityPrefs.CLOCK_POS_LEFT) return true;
		if (infoPos != MainActivityPrefs.CLOCK_POS_CENTER) return false;
		if (!io.isLaidOut() || (io.getWidth() == 0)) return false;
		return controls.getTitleTextEnd() + toIntPx(getContext(), 12) > io.getLeft() + splitShiftX();
	}

	private void moveInfoOverlay(boolean right, boolean animate) {
		boolean changed = infoAtRight != right;
		infoAtRight = right;
		InfoOverlayView io = infoOverlay;
		if (io == null) return;
		float to = right ? infoRightShift(io) : splitShiftX();

		if (io.isOnlyWhenControlPanelVisible()) {
			// It fades in and out with the panel: no gliding. Shown, it's already where it goes; back
			// to its own place only once it's out of sight (see the hidden listener), not under the eye.
			if (right || !io.isShown()) setInfoTranslation(io, to);
			else infoResetWhenHidden = true;
			updateTitleInset();
			return;
		}

		if (!animate || !io.isLaidOut()) {
			setInfoTranslation(io, to);
		} else if (changed || (infoShift != to)) {
			// No gliding across the screen: it fades out, changes place while unseen, and fades back in.
			int gen = ++infoMoveGen;
			io.animate().cancel();
			io.animate().alpha(0f).setDuration(INFO_FADE_MS).withEndAction(() -> {
				if (gen != infoMoveGen) return;
				applyInfoShift(io, infoAtRight ? infoRightShift(io) : splitShiftX());
				io.animate().alpha(1f).setDuration(INFO_FADE_MS).start();
			}).start();
		}
		updateTitleInset();
	}

	/** Identifies the latest fade-move of the Info Overlay: an earlier one's end does nothing. */
	private int infoMoveGen;
	/** Set while the Info Overlay waits to be out of sight to go back to its own place. */
	private boolean infoResetWhenHidden;

	private void setInfoTranslation(InfoOverlayView io, float x) {
		infoMoveGen++;
		infoResetWhenHidden = false;
		// A fade-move cut short leaves no half-faded overlay. Not when it fades with the panel: that
		// fade (the overlay's own) is left alone.
		if (!io.isOnlyWhenControlPanelVisible()) {
			io.animate().cancel();
			io.setAlpha(1f);
		}
		applyInfoShift(io, x);
	}

	/** How far the Info Overlay goes from its own place to the top right corner. */
	private float infoRightShift(View io) {
		if (!io.isLaidOut() || (getWidth() == 0)) return 0f;
		FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) io.getLayoutParams();
		// The room the docked panel leaves, when there is one.
		float room = getWidth() * (1f - splitShare);
		return (room - lp.rightMargin - io.getWidth()) - io.getLeft();
	}

	private void updateTitleInset() {
		InfoOverlayView io = infoOverlay;
		int inset = 0;
		// Only while it's on the right (moved there, or its own place): at the center it's only
		// left there for a title too short to reach it.
		if ((io != null) && (io.getVisibility() == VISIBLE) && (io.getWidth() > 0) &&
				(infoAtRight || (infoPos == MainActivityPrefs.CLOCK_POS_RIGHT))) {
			FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) io.getLayoutParams();
			inset = io.getWidth() + lp.leftMargin + lp.rightMargin;
		}
		controls.setTitleEndInset(inset);
	}

	public void showVideo() {
		createSurface.onSuccess(v -> {
			MainActivityDelegate a = getActivity().peek();
			if (a == null) return;
			MediaSessionCallback cb = a.getMediaSessionCallback();
			MediaEngine eng = cb.getEngine();
			if (eng != null) setSurfaceSize(eng);
		});
	}

	public void prepareSubDrawer(boolean dbl) {
		MainActivityDelegate a = getActivity().peek();
		if (a == null) return;
		var src = a.getMediaSessionCallback().getCurrentItem();
		var ps = (src != null) ? src.getPrefs() : a.getLib().getPrefs();
		var scale = ps.getFloatPref(SUB_SIZE);
		if (dbl) {
			if (subDrawer instanceof DoubleSubDrawer && subDrawer.textScale == scale) return;
			subDrawer = new DoubleSubDrawer(scale);
		} else {
			if (subDrawer instanceof GridDrawer && subDrawer.textScale == scale) return;
			subDrawer = new GridDrawer(scale);
		}
	}

	public void releaseSubDrawer() {
		subDrawer = null;
	}

	@Override
	public void accept(SubGrid.Position position, @Nullable Subtitles.Text text) {
		if (subDrawer == null) return;
		if (!subDrawer.setText(position, text)) return;
		drawSubtitles();
	}

	public void clearVideoSurface() {
		createSurface.onSuccess(v -> {
			SurfaceView sv = getVideoSurface();
			if (sv == null) return;
			var h = sv.getHolder();
			var c = h.lockCanvas();
			try {
				c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
			} catch (Exception err) {
				Log.e(err);
			} finally {
				h.unlockCanvasAndPost(c);
			}

			h.removeCallback(this);
			h.setFormat(PixelFormat.TRANSPARENT);
			h.setFormat(PixelFormat.OPAQUE);
			h.addCallback(this);
		});
	}

	public void clearSubtitleSurface() {
		createSurface.onSuccess(v -> {
			SurfaceView sv = getSubtitleSurface();
			if (sv == null) return;
			var h = sv.getHolder();
			var c = h.lockCanvas();
			try {
				c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
			} catch (Exception err) {
				Log.e(err);
			} finally {
				h.unlockCanvasAndPost(c);
			}
		});
	}

	private void drawSubtitles() {
		createSurface.onSuccess(v -> {
			SurfaceView sv = getSubtitleSurface();
			if (sv == null) return;
			var h = sv.getHolder();
			var c = h.lockCanvas();
			var cs = c.save();
			try {
				subDrawer.clr(c);
				subDrawer.draw(c);
			} catch (Exception err) {
				Log.e(err);
			} finally {
				c.restoreToCount(cs);
				h.unlockCanvasAndPost(c);
			}
		});
	}

	public void setSurfaceSize(MediaEngine eng) {
		if (eng.setSurfaceSize(this)) return;

		PlayableItem item = eng.getSource();
		if (item == null) return;

		SurfaceView surface = getVideoSurface();
		ViewGroup.LayoutParams lp = surface.getLayoutParams();

		float videoWidth = eng.getVideoWidth();
		float videoHeight = eng.getVideoHeight();
		float videoRatio = videoWidth / videoHeight;

		float screenWidth = getWidth();
		float screenHeight = getHeight();

		int width;
		int height;
		int scale = item.getPrefs().getVideoScalePref();
		// In a picture-in-picture window the picture just fits it (its ratio is the video's), whatever
		// scale the item uses on a full screen.
		MainActivityDelegate ad = getActivity().peek();
		if ((ad != null) && ad.isInPictureInPicture()) scale = SCALE_BEST;

		switch (scale) {
			case SCALE_4_3:
			case SCALE_16_9:
				videoRatio = (scale == SCALE_16_9) ? 16f / 9f : 4f / 3f;
			default:
			case SCALE_BEST:
				float screenRatio = screenWidth / screenHeight;

				if (videoRatio > screenRatio) {
					width = (int) screenWidth;
					height = (int) (screenWidth / videoRatio);
				} else {
					width = (int) (screenHeight * videoRatio);
					height = (int) screenHeight;
				}

				break;
			case SCALE_FILL:
				if (videoWidth > videoHeight) {
					width = (int) screenWidth;
					height = (int) (screenWidth / videoRatio);
				} else {
					width = (int) (screenHeight * videoRatio);
					height = (int) screenHeight;
				}

				break;
			case SCALE_ORIGINAL:
				width = (int) videoWidth;
				height = (int) videoHeight;
				break;
		}

		if ((lp.width != width) || (lp.height != height)) {
			lp.width = width;
			lp.height = height;
			surface.setLayoutParams(lp);
		}
	}

	@Override
	public void onLayoutChange(View v, int left, int top, int right, int bottom, int oldLeft,
														 int oldTop, int oldRight, int oldBottom) {
		FermataApplication.get().getHandler().post(() -> createSurface.onSuccess(s -> {
			MainActivityDelegate a = getActivity().peek();
			if (a == null) return;
			MediaEngine eng = a.getMediaServiceBinder().getCurrentEngine();
			if (eng == null) return;

			PlayableItem i = eng.getSource();
			if ((i != null) && i.isVideo()) setSurfaceSize(eng);
		}));
	}

	@Override
	public void surfaceCreated(@NonNull SurfaceHolder holder) {
		if (!isCurrent(holder)) return;
		DiagnosticLog.d(LogCat.BODY, "video surface created", "valid=" + getVideoSurface().getHolder().getSurface().isValid());
		if (!getVideoSurface().getHolder().getSurface().isValid()) return;
		SurfaceView s = getSubtitleSurface();
		if ((s != null) && !s.getHolder().getSurface().isValid()) return;
		getActivity().onSuccess(
				a -> a.getMediaSessionCallback().addVideoView(this, a.isCarActivityNotMirror() ? 0 : 1));
		if (createSurface instanceof Promise<?> p) {
			createSurface = completedNull();
			p.complete(null);
		}
	}

	@Override
	public void surfaceDestroyed(@NonNull SurfaceHolder holder) {
		if (!isCurrent(holder)) return;
		DiagnosticLog.d(LogCat.BODY, "video surface destroyed");
		// A wait already pending (see onSurfaceCreated) is kept, not dropped with a new promise.
		if (createSurface.isDone()) createSurface = new Promise<>();
		getActivity().onSuccess(a -> a.getMediaSessionCallback().removeVideoView(this));
	}

	public boolean isSurfaceCreated() {
		return createSurface.isDone();
	}

	public void onSurfaceCreated(Runnable run) {
		createSurface.onSuccess(v -> run.run());
	}

	@Override
	public void surfaceChanged(@NonNull SurfaceHolder holder, int format, int width, int height) {
	}

	@SuppressLint("ClickableViewAccessibility")
	@Override
	public boolean onTouchEvent(@NonNull MotionEvent e) {
		MainActivityDelegate a = getActivity().peek();
		return (a != null) && a.interceptTouchEvent(e, this::onTouch);
	}

	@Override
	public boolean onKeyDown(int keyCode, KeyEvent event) {
		MainActivityDelegate a;
		FermataServiceUiBinder b;
		ControlPanelView p;

		switch (keyCode) {
			case KEYCODE_ENTER, KEYCODE_DPAD_CENTER -> {
				if ((a = getActivity().peek()) == null) break;
				return a.getControlPanel().onTouch(this);
			}
			case KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT -> {
				if ((a = getActivity().peek()) == null) break;
				p = a.getControlPanel();
				if (!p.isVideoSeekMode() && !a.getBody().isVideoMode()) {
					View v = focusSearch(this, (keyCode == KEYCODE_DPAD_LEFT) ? FOCUS_LEFT : FOCUS_RIGHT);
					if (v != null) {
						v.requestFocus();
						return true;
					} else {
						break;
					}
				}
				b = a.getMediaServiceBinder();
				b.onRwFfButtonClick(keyCode == KEYCODE_DPAD_RIGHT);
				a.getControlPanel().onVideoSeek();
				return true;
			}
			case KEYCODE_DPAD_UP -> {
				if ((a = getActivity().peek()) == null) break;
				b = a.getMediaServiceBinder();
				b.onRwFfButtonLongClick(true);
				a.getControlPanel().onVideoSeek();
				return true;
			}
			case KEYCODE_DPAD_DOWN -> {
				if ((a = getActivity().peek()) == null) break;
				p = a.getControlPanel();
				if (!p.isVideoSeekMode() && isVisible(p)) {
					View v = p.focusSearch();
					if (v != null) {
						v.requestFocus();
						return true;
					} else {
						break;
					}
				}
				b = a.getMediaServiceBinder();
				b.onRwFfButtonLongClick(false);
				a.getControlPanel().onVideoSeek();
				return true;
			}
		}

		return super.onKeyUp(keyCode, event);
	}

	/** Always the arrow: YouTube's page has its player hide it in fullscreen, where it is this app's controls that are used. */
	@Override
	public PointerIcon onResolvePointerIcon(MotionEvent e, int pointerIndex) {
		return PointerIcon.getSystemIcon(getContext(), PointerIcon.TYPE_ARROW);
	}

	/** A video has nothing to hold: the player's own menu, while there is one. */
	@Override
	public boolean onRightClick(float x, float y) {
		MainActivityDelegate a = getActivity().peek();
		if (a != null) a.getControlPanel().showMenu();
		return true;
	}

	private boolean onTouch(@NonNull MotionEvent e) {
		MainActivityDelegate a = getActivity().peek();
		if (a == null) return false;
		a.getControlPanel().onVideoViewTouch(this, e);
		return true;
	}

	@Override
	public void onPreferenceChanged(PreferenceStore store, List<PreferenceStore.Pref<?>> prefs) {
		if (!Collections.disjoint(MainActivityPrefs.infoOverlayPrefs(), prefs)) refreshInfoOverlay();

		if (createSurface.isDone() && !Collections.disjoint(prefChange, prefs)) {
			MainActivityDelegate a = getActivity().peek();
			if (a == null) return;
			MediaEngine eng = a.getMediaSessionCallback().getEngine();
			if (eng == null) return;
			PlayableItem i = eng.getSource();
			if ((i == null) || !i.isVideo()) return;

			if (prefs.contains(MediaPrefs.VIDEO_SCALE)) {
				setSurfaceSize(eng);
			} else if (prefs.contains(MediaPrefs.AUDIO_DELAY) ||
					prefs.contains(MediaPrefs.AUDIO_DELAY_AA)) {
				eng.setAudioDelay(
						i.getPrefs().getAudioDelayPref(prefs.contains(MediaPrefs.AUDIO_DELAY_AA)));
			} else if (prefs.contains(MediaPrefs.SUB_DELAY)) {
				eng.setSubtitleDelay(i.getPrefs().getSubDelayPref());
			}
		}
	}

	@Override
	public void onActivityEvent(MainActivityDelegate a, long e) {
		if (handleActivityDestroyEvent(a, e)) {
			a.getMediaSessionCallback().removeVideoView(this);
			a.getLib().getPrefs().removeBroadcastListener(this);
			a.getPrefs().removeBroadcastListener(this);
		}
	}

	@Override
	public View focusSearch(View focused, int direction) {
		if ((focused != null) && controls.isButton(focused)) {
			View v = controls.focusSearchButtons(focused, direction);
			if (v != null) return v;
			if (direction == FOCUS_DOWN) {
				MainActivityDelegate a = getActivity().peek();
				if ((a != null) && isVisible(a.getControlPanel())) {
					v = a.getControlPanel().focusSearch();
					if (v != null) return v;
				}
			}
		}
		// Fullscreen: nothing else to move the focus to.
		return focused;
	}

	private FutureSupplier<MainActivityDelegate> getActivity() {
		return MainActivityDelegate.getActivityDelegate(getContext());
	}

	private static abstract class SubDrawer {
		final float textScale;
		final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

		SubDrawer(float textScale) {
			this.textScale = textScale;
			bgPaint.setColor(Color.BLACK);
			bgPaint.setAlpha(180);
		}

		abstract boolean setText(SubGrid.Position position, @Nullable Subtitles.Text text);

		abstract void draw(Canvas canvas);

		void clr(Canvas canvas) {
			canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
		}

		float textSize(int canvasHeight, int canvasWidth) {
			var s = textScale * canvasWidth / 25f;
			return canvasHeight > canvasWidth ? s * canvasHeight / canvasWidth : s;
		}

		static TextPaint paint(Paint.Align align) {
			TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
			paint.setColor(Color.WHITE);
			paint.setTypeface(Typeface.DEFAULT);
			paint.setElegantTextHeight(true);
			paint.setTextAlign(align);
			return paint;
		}

		static CharSequence text(String text) {
			var idx = text.indexOf('<');
			if ((idx == -1) || (text.indexOf('>', idx) == -1)) return text;
			return fromHtml(text, FROM_HTML_MODE_LEGACY);
		}

		static StaticLayout layout(CharSequence text, TextPaint paint, int width) {
			return StaticLayout.Builder.obtain(text, 0, text.length(), paint, width).setMaxLines(10)
					.setEllipsize(TextUtils.TruncateAt.END).setIncludePad(true).build();
		}

		void draw(Canvas canvas, StaticLayout sl) {
			float pad = 20f;
			float w = 0f;
			for (int i = 0, n = sl.getLineCount(); i < n; i++) {
				w = Math.max(w, sl.getLineWidth(i));
			}
			w = w / 2f + pad;
			canvas.translate(0, -pad);
			canvas.drawRoundRect(-w, -pad, w, sl.getHeight() + pad, pad, pad, bgPaint);
			sl.draw(canvas);
		}
	}

	private static final class GridDrawer extends SubDrawer {
		private final String[] grid = new String[9];
		private final TextPaint[] paint = new TextPaint[3];
		private final float[] yoff = new float[]{1f, 0.5f, 0.f};


		private GridDrawer(float textScale) {
			super(textScale);
			for (int i = 0; i < 3; i++) {
				paint[i] =
						paint(i == 0 ? Paint.Align.LEFT : i == 1 ? Paint.Align.CENTER : Paint.Align.RIGHT);
			}
		}

		@Override
		public boolean setText(SubGrid.Position position, @Nullable Subtitles.Text text) {
			var t = (text == null) ? null : text.getText();
			int idx = position.ordinal();
			if (Objects.equals(grid[idx], t)) return false;
			grid[idx] = t;
			return true;
		}

		@Override
		public void draw(Canvas canvas) {
			var ch = canvas.getHeight();
			var cw = canvas.getWidth();
			var ts = textSize(ch, cw);
			var x = new int[]{0, cw / 2, cw};
			var y = new int[]{ch, ch / 2, 0};

			for (int i = 0, g = 0; i < 3; i++, g += 3) {
				var l = grid[g] != null;
				var c = grid[g + 1] != null;
				var r = grid[g + 2] != null;
				int[] w = new int[3];

				if (c) {
					if (l) {
						if (r) {
							w[0] = w[1] = w[2] = cw / 3;
						} else {
							w[0] = w[1] = cw / 3;
						}
					} else if (r) {
						w[1] = w[2] = cw / 3;
					} else {
						w[1] = cw;
					}
				} else if (l) {
					if (r) w[0] = w[2] = cw / 2;
					else w[0] = cw;
				} else if (r) {
					w[2] = cw;
				} else {
					continue;
				}

				for (int j = 0; j < 3; j++) {
					if (w[j] == 0) continue;
					var t = text(grid[g + j]);
					paint[j].setTextSize(ts);
					var sl = layout(t, paint[j], w[j]);
					canvas.save();
					canvas.translate(x[j], y[i] - sl.getHeight() * yoff[i]);
					draw(canvas, sl);
					canvas.restore();
				}
			}
		}
	}

	private static final class DoubleSubDrawer extends SubDrawer {
		private final TextPaint paint;
		private boolean center;
		private String text;
		private String translation;

		DoubleSubDrawer(float textScale) {
			super(textScale);
			paint = paint(Paint.Align.CENTER);
		}

		@Override
		boolean setText(SubGrid.Position position, @Nullable Subtitles.Text text) {
			if (position == SubGrid.Position.BOTTOM_LEFT) {
				var t = (text == null) ? null : text.getText();
				if (!center && Objects.equals(this.text, t)) return false;
				center = false;
				this.text = t;
			} else if (position == SubGrid.Position.BOTTOM_RIGHT) {
				var t = (text == null) ? null : text.getText();
				if (!center && Objects.equals(translation, t)) return false;
				center = false;
				translation = t;
			} else {
				center = true;
				var t = (text == null) ? null : text.getText();
				var trans = (text == null) ? null : text.getTranslation();
				var c = position != SubGrid.Position.BOTTOM_CENTER;
				if (center == c && Objects.equals(this.text, t) && Objects.equals(translation, trans))
					return false;
				center = c;
				this.text = t;
				translation = trans;
			}
			return true;
		}

		@Override
		void draw(Canvas canvas) {
			CharSequence sub;
			int start;
			int end;

			if (text != null) {
				if (translation != null) {
					var t = text(text).toString();
					sub = t + '\n' + text(translation);
					start = t.length() + 1;
					end = sub.length();
				} else {
					sub = text(text).toString();
					start = end = 0;
				}
			} else if (translation != null) {
				sub = text(translation).toString();
				start = 0;
				end = sub.length();
			} else {
				return;
			}

			if (start != end) {
				var st = new SpannableString(sub);
				st.setSpan(new ForegroundColorSpan(Color.RED), start, end, SPAN_EXCLUSIVE_EXCLUSIVE);
				sub = st;
			}

			var ch = canvas.getHeight();
			var cw = canvas.getWidth();
			var x = cw / 2f;

			if (center) {
				float size = (ch > cw) ? cw / 10f : ch / 5f;
				for (; ; ) {
					paint.setTextSize(size);
					var sl = layout(sub, paint, cw);
					var sh = sl.getHeight();
					if (sh < ch) {
						canvas.translate(x, (ch - sl.getHeight()) / 2f);
						draw(canvas, sl);
						break;
					} else {
						size *= 0.9f;
					}
				}
			} else {
				paint.setTextSize(textSize(ch, cw));
				var sl = layout(sub, paint, cw);
				canvas.translate(x, ch - sl.getHeight());
				draw(canvas, sl);
			}
		}
	}
}
