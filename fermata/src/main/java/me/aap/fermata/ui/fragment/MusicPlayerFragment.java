package me.aap.fermata.ui.fragment;

import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ALBUM;
import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ALBUM_ART;
import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ALBUM_ARTIST;
import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI;
import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ARTIST;
import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON_URI;
import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE;
import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_DURATION;
import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_TITLE;
import static android.support.v4.media.session.PlaybackStateCompat.REPEAT_MODE_ALL;
import static android.support.v4.media.session.PlaybackStateCompat.REPEAT_MODE_NONE;
import static android.support.v4.media.session.PlaybackStateCompat.REPEAT_MODE_ONE;
import static android.support.v4.media.session.PlaybackStateCompat.SHUFFLE_MODE_ALL;
import static android.support.v4.media.session.PlaybackStateCompat.SHUFFLE_MODE_NONE;

import android.transition.ChangeBounds;
import android.transition.TransitionManager;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.TransitionDrawable;
import android.os.Build.VERSION;
import android.os.Build.VERSION_CODES;
import android.os.Bundle;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.PlaybackStateCompat;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.view.ViewTreeObserver;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.view.ContextThemeWrapper;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;


import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.media.engine.BitmapCache;
import me.aap.fermata.R;
import me.aap.fermata.addon.music.MusicAddon;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.addon.music.MusicQueue;
import me.aap.fermata.addon.music.MusicTrackItem;
import me.aap.fermata.media.engine.BufferingIndicator;
import me.aap.fermata.media.engine.MediaEngine;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.lib.MediaLib.BrowsableItem;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.pref.BrowsableItemPrefs;
import me.aap.fermata.media.pref.MediaPrefs;
import me.aap.fermata.media.service.FermataServiceUiBinder;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.view.BarsClipping;
import me.aap.fermata.ui.view.CoverHide;
import me.aap.fermata.ui.view.EffectsUi;
import me.aap.fermata.ui.view.LyricsCard;
import me.aap.fermata.ui.view.LyricsView;
import me.aap.fermata.ui.view.InfoOverlayView;
import me.aap.fermata.ui.view.ToolBarPill;
import me.aap.fermata.ui.view.LoadingDimView;
import me.aap.fermata.ui.view.AllInOneMenu;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.fermata.ytdl.YtDownloads;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.text.TextUtils;
import me.aap.utils.ui.UiUtils;
import me.aap.utils.ui.fragment.ActivityFragment;
import me.aap.utils.ui.view.NavBarView;
import me.aap.utils.ui.view.ToolBarView;

/**
 * The Music tab: a full-screen, audio-only player in the style of Spotify's / Android Auto's
 * now-playing screens -- the cover on a card over a blurred copy of itself, track info, seek bar,
 * shuffle / previous / play-pause / next / repeat (off, whole queue, current song), and quick
 * access to the queue, the audio effects and the video (for a YouTube or local video track).
 * <p>
 * Shows whatever is playing, music queue or not, so it doubles as a big now-playing screen; the
 * regular control panel is hidden while it's showing, since everything it offers is here too.
 * <p>
 * Kept deliberately cheap to run: nothing animates while idle, the progress only ticks while the
 * tab is actually visible and playing, and the background blur is computed once per cover from a
 * tiny downscaled copy, never per frame.
 */
public class MusicPlayerFragment extends MainActivityFragment implements
		MediaSessionCallback.Listener, FermataServiceUiBinder.Listener, MusicQueue.Listener,
		PreferenceStore.Listener {
	private static final long PROGRESS_INTERVAL = 500;
	private static final long FADE_MS = 350;

	private final Runnable progressTask = this::updateProgress;
	private ViewGroup content;
	private ImageView bg;
	// The background layers extended past the tab's edges, see extendBackground().
	@Nullable
	private View[] behind;
	private final int[] extLoc = new int[2];
	private final int[] barExt = new int[2];
	// The containers unclipped for the status bar, and how they were, see unclipForStatusBar().
	@Nullable
	private ViewGroup[] clipViews;
	private final int[] extLoc2 = new int[2];
	private ImageView art;
	private LoadingDimView loading;
	private View playLoading;
	private TextView message;
	private TextView title;
	private TextView artist;
	private TextView position;
	private TextView duration;
	private SeekBar seek;
	private ImageButton shuffle;
	private ImageButton playPause;
	private ImageButton repeat;
	private TextView videoButton;
	private TextView moreButton;
	private TextView effectsButton;
	private TextView favoriteChip;
	private TextView playlistChip;
	private TextView timerChip;
	private TextView lyricsChip;
	/** The lyrics over the cover (a dark veil and the lines), null before the view exists. */
	@Nullable
	private FrameLayout lyricsOverlay;
	@Nullable
	private LyricsView lyricsView;
	/**
	 * The lyrics page: the same lines, big and scrollable, filling the whole cover area of this tab
	 * (a tap on the lyrics over the cover opens it, its close button or Back closes it). Null before
	 * the view exists.
	 */
	@Nullable
	private FrameLayout lyricsPage;
	private boolean lyricsExpanded;
	// Held Lyrics chip while the lines are still loading: the page opens as soon as they are there.
	private boolean lyricsExpandWhenReady;
	/** Follows whether what plays has captions, while this tab is showing: the chip and the veil. */
	private final me.aap.fermata.ytcaptions.CaptionsHub.Listener captionsListener =
			new me.aap.fermata.ytcaptions.CaptionsHub.Listener() {
				@Override
				public void onCaptionsState(me.aap.fermata.ytcaptions.CaptionsHub hub) {
					updateLyrics(true);
					if (lyricsExpandWhenReady &&
							(hub.getState() == me.aap.fermata.ytcaptions.CaptionsHub.State.READY)) {
						lyricsExpandWhenReady = false;
						setLyricsExpanded(true, true);
					} else if (lyricsExpanded && lyricsUnavailable()) {
						// The next track has no lyrics to scroll through: back to its cover.
						setLyricsExpanded(false, true);
					}
				}
			};
	private final PreferenceStore.Listener lyricsPrefs = (store, prefs) -> {
		if (prefs.contains(MainActivityPrefs.LYRICS_ON)) {
			if (lyricsExpanded && !store.getBooleanPref(MainActivityPrefs.LYRICS_ON)) {
				setLyricsExpanded(false, true);
			}
			updateLyrics(true);
		}
		if (prefs.contains(MainActivityPrefs.LYRICS_VEIL)) applyLyricsVeil();
	};
	private final Runnable timerChipTask = this::updateTimerChip;
	private View queuePanel;
	private View queueDismiss;
	private TextView queueCount;
	private TextView queueEmpty;
	private RecyclerView queueList;
	private QueueAdapter adapter;
	private ItemTouchHelper touchHelper;
	@Nullable
	private MusicQueue queue;
	@Nullable
	private InfoOverlayView infoOverlay;
	// The context this tab's views are inflated with: the app theme plus the tab's own palette, dark
	// or light to match it (see onCreateView()).
	private Context palette;
	@Nullable
	private PlayableItem shownItem;
	// What was shown before it, and since when: a switch of track passes through states in which the
	// engine still reports the old one, which must not bring its cover back for a moment.
	private PlayableItem previousShown;
	private long shownAt;
	@Nullable
	private Object shownArt;
	// The cover currently shown, kept so the background can be re-blurred when the Background
	// blur setting changes, without reloading it.
	@Nullable
	private Bitmap artBitmap;
	/** Whether the cover on screen is the hidden one (CoverHide). */
	private boolean artHidden;
	@Nullable
	private ImageView coverChip;
	/** The card behind the cover showing the next / previous song's cover while it is swiped. */
	@Nullable
	private View peekCard;
	@Nullable
	private ImageView peekImg;
	/** The neighbours' covers, loaded for {@link #peekFor}; null while not (yet) known. */
	@Nullable
	private Bitmap peekPrev;
	@Nullable
	private Bitmap peekNext;
	@Nullable
	private PlayableItem peekFor;
	/** Which side the peek card shows now: 1 next, -1 previous, 0 none. */
	private int peekSide;
	private boolean listening;
	private boolean progressRunning;
	private boolean seeking;

	@Override
	public int getFragmentId() {
		return R.id.music_addon;
	}

	@NonNull
	@Override
	public CharSequence getTitle() {
		return getString(R.string.music_title);
	}

	@Override
	public boolean canScrollUp() {
		// Nothing here to pull-to-refresh, and it would fight the seek bar and the queue list.
		return true;
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
													 @Nullable Bundle savedInstanceState) {
		Context ctx = inflater.getContext();
		palette = new ContextThemeWrapper(ctx,
				isLightTheme(ctx) ? R.style.MusicPalette_Light : R.style.MusicPalette_Dark);
		return inflater.cloneInContext(palette)
				.inflate(R.layout.music_player_fragment, container, false);
	}

	/** Whether the app's current theme is a light one, going by its background's lightness. */
	public static boolean isLightTheme(Context ctx) {
		TypedValue tv = new TypedValue();
		if (!ctx.getTheme().resolveAttribute(android.R.attr.colorBackground, tv, true)) return false;
		int color;
		if ((tv.type >= TypedValue.TYPE_FIRST_COLOR_INT) &&
				(tv.type <= TypedValue.TYPE_LAST_COLOR_INT)) {
			color = tv.data;
		} else if (tv.resourceId != 0) {
			color = ContextCompat.getColor(ctx, tv.resourceId);
		} else {
			return false;
		}
		return ColorUtils.calculateLuminance(color) > 0.5;
	}

	/** A color of this tab's own palette (see MusicPalette in music.xml). */
	private int paletteColor(int attr) {
		TypedValue tv = new TypedValue();
		palette.getTheme().resolveAttribute(attr, tv, true);
		return tv.data;
	}

	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		MainActivityDelegate a = getActivityDelegate();
		if ((savedInstanceState != null) || a.isInitialFragmentShow()) {
			// The first moments are a burst of layout (bars, insets, cover loading) that showed as
			// the tab jumping about: stay invisible while it settles, then fade in once, calmly.
			quietUntil = android.os.SystemClock.uptimeMillis() + 1300;
			view.setAlpha(0f);
			// Not once the tab has been left: its own fade out is not to be cut short.
			view.postDelayed(() -> {
				if (isAdded() && !isHidden()) view.animate().alpha(1f).setDuration(350).start();
			}, 800);
		}
		content = view.findViewById(R.id.music_content);
		// The ambience weather (rain, lightning, embers...) sits between the cover's backdrop and the
		// tab's content; it draws only while a sound is on.
		if (me.aap.fermata.addon.ambience.AmbienceAddon.isEnabled() &&
				(content.getParent() instanceof android.view.ViewGroup root)) {
			root.addView(new me.aap.fermata.ui.view.AmbienceBackdropView(requireContext()),
					root.indexOfChild(content), new android.widget.FrameLayout.LayoutParams(
							android.view.ViewGroup.LayoutParams.MATCH_PARENT,
							android.view.ViewGroup.LayoutParams.MATCH_PARENT));
		}
		bg = view.findViewById(R.id.music_bg);
		behind = new View[]{view.findViewById(R.id.music_backdrop), bg,
				view.findViewById(R.id.music_scrim)};
		art = view.findViewById(R.id.music_art);
		peekCard = view.findViewById(R.id.music_art_peek);
		peekImg = view.findViewById(R.id.music_art_peek_img);
		loading = view.findViewById(R.id.music_loading);

		title = view.findViewById(R.id.music_track_title);
		// A long title scrolls a few times (marqueeRepeatLimit), not forever: while it scrolls the
		// whole screen is drawn again every frame, a steady battery drain. A tap scrolls it again.
		title.setMarqueeRepeatLimit(TITLE_SCROLLS);
		title.setOnClickListener(v -> {
			v.setSelected(false);
			v.setSelected(true);
			onTitleScrollStarted();
		});
		// While it scrolls, the title alone needs no more than 60 fps: on Android 15+ it tells the
		// system so, and the screen needn't run at its top rate (120/144 Hz) for it.
		if (VERSION.SDK_INT >= VERSION_CODES.VANILLA_ICE_CREAM) {
			title.setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_NORMAL);
		}
		artist = view.findViewById(R.id.music_track_artist);
		// The channel's name is the way to the channel, as on YouTube.
		artist.setOnClickListener(v -> {
			String id = me.aap.fermata.ytdl.YtDownloads.videoIdOf(currentTrack());
			if (id != null) me.aap.fermata.ytdl.YtChannelMenu.openCurrent(getActivityDelegate());
		});
		position = view.findViewById(R.id.music_position);
		me.aap.fermata.ui.view.Glass.drawsInside(position);
		duration = view.findViewById(R.id.music_duration);
		seek = view.findViewById(R.id.music_seek);
		shuffle = view.findViewById(R.id.music_shuffle);
		playPause = view.findViewById(R.id.music_play_pause);
		playLoading = view.findViewById(R.id.music_play_loading);
		playLoadingShown = false; // A new view: the spinner starts hidden.
		message = view.findViewById(R.id.music_message);
		repeat = view.findViewById(R.id.music_repeat);
		videoButton = view.findViewById(R.id.music_video_button);
		me.aap.fermata.util.NetworkState.addListener(netListener);
		moreButton = view.findViewById(R.id.music_more_button);
		effectsButton = view.findViewById(R.id.music_effects_button);
		effectsButton.setOnClickListener(v -> onEffects());
		favoriteChip = view.findViewById(R.id.music_favorite_button);
		favoriteChip.setOnClickListener(v -> {
			onFavoriteTap();
			v.postDelayed(this::refreshFavoriteChip, 400);
		});
		playlistChip = view.findViewById(R.id.music_playlist_button);
		playlistChip.setOnClickListener(v -> onPlaylistTap());
		timerChip = view.findViewById(R.id.music_timer_button);
		timerChip.setOnClickListener(v -> onMore(true));
		lyricsChip = view.findViewById(R.id.music_lyrics_button);
		lyricsChip.setOnClickListener(v -> {
			boolean on = !a.getPrefs().getBooleanPref(MainActivityPrefs.LYRICS_ON);
			// Nothing to show: said so, and the switch stays as it was (the chip looks disabled).
			if (on && lyricsUnavailable()) {
				showMessage(getString(R.string.lyrics_unavailable));
				return;
			}
			a.getPrefs().applyBooleanPref(MainActivityPrefs.LYRICS_ON, on);
		});
		// Held: the lyrics page, filling the cover area (once the lines are there).
		lyricsChip.setOnLongClickListener(v -> {
			if (lyricsUnavailable()) {
				showMessage(getString(R.string.lyrics_unavailable));
				return true;
			}
			if (!a.getPrefs().getBooleanPref(MainActivityPrefs.LYRICS_ON)) {
				a.getPrefs().applyBooleanPref(MainActivityPrefs.LYRICS_ON, true);
			}
			if (me.aap.fermata.ytcaptions.CaptionsHub.lyrics().getState() ==
					me.aap.fermata.ytcaptions.CaptionsHub.State.READY) {
				setLyricsExpanded(true, true);
			} else {
				lyricsExpandWhenReady = true;
			}
			return true;
		});
		addLyricsOverlay(a, view.findViewById(R.id.music_art_card));
		addLyricsPage(a, view.findViewById(R.id.music_art_holder));
		// Effects sits on the row itself when there's room for it, else only behind the more button.
		// Decided after the row's layout, not inside it: a chip shown or hidden from within the row's
		// own layout pass asked for a layout the row never got (it still counted as being laid out),
		// and the row stayed with the old places (a hole where a hidden chip was, the more button
		// pushed off the end) until something else happened to lay it out again.
		view.findViewById(R.id.music_actions).addOnLayoutChangeListener(
				(v, l, t, r, b, ol, ot, or, ob) -> v.post(() -> {
					if (isAdded()) updateEffectsChip((ViewGroup) v, false);
				}));
		videoButtonText = 0; // A new view: the chip starts hidden.
		queuePanel = view.findViewById(R.id.music_queue_panel);
		queueDismiss = view.findViewById(R.id.music_queue_dismiss);
		queueDismiss.setOnClickListener(v -> showQueue(false));
		queueCount = view.findViewById(R.id.music_queue_count);
		queueEmpty = view.findViewById(R.id.music_queue_empty);
		queueList = view.findViewById(R.id.music_queue_list);
		// Car mode: the steering wheel moves through the queue, long previous closes it; never onto
		// Clear, a long press there would empty the queue.
		me.aap.fermata.action.CarNav.markScope(queuePanel, () -> showQueue(false));
		me.aap.fermata.action.CarNav.skip(view.findViewById(R.id.music_queue_clear));
		me.aap.fermata.action.CarNav.skip(view.findViewById(R.id.music_queue_save));
		queue = MusicPlayer.getQueue(a);

		// Like every other tab: tool_bar/nav_bar are drawn over the fragment, so the content has to
		// reserve room for them itself. Not through MainActivityDelegate#insetScrollableContent, which
		// only reacts to layout events and has repeatedly been left with a stale inset here (this tab
		// hides the control panel, and is laid out across tab switches and fullscreen video exits):
		// checked before every frame instead, and any change animated, see syncInsets().
		content.getViewTreeObserver().addOnPreDrawListener(insetSync);
		content.addOnLayoutChangeListener(
				(v, l, t, r, b, ol, ot, or, ob) -> v.post(this::layoutQueuePanel));

		playPause.setOnClickListener(v -> onPlayPause());
		addPressEffect(playPause);
		addPressEffect(view.findViewById(R.id.music_prev));
		addPressEffect(view.findViewById(R.id.music_next));
		playShape = new me.aap.fermata.ui.view.Expressive.PlayShape(playPause, me.aap.fermata.ui.home.HomeUi.attr(playPause.getContext(), R.attr.musicPlayFill), 0x40000000, playPause.getLayoutParams().height);
		me.aap.fermata.ui.view.ExpressiveSlider.media(seek, () -> showsPlaying, false);
		enableArtSwipe(view.findViewById(R.id.music_art_card));
		enableQueueDrag(view.findViewById(R.id.music_queue_grip));
		enableQueueDrag(view.findViewById(R.id.music_queue_header));
		view.findViewById(R.id.music_prev).setOnClickListener(v -> onPrev());
		view.findViewById(R.id.music_next).setOnClickListener(v -> onNext());
		shuffle.setOnClickListener(v -> onShuffle());
		repeat.setOnClickListener(v -> onRepeat());
		view.findViewById(R.id.music_queue_button).setOnClickListener(v -> toggleQueue());
		moreButton.setOnClickListener(v -> onMore(false));
		updateTimerChip();
		videoButton.setOnClickListener(v -> onVideo());
		view.findViewById(R.id.music_queue_close).setOnClickListener(v -> showQueue(false));
		view.findViewById(R.id.music_queue_save).setOnClickListener(v -> {
			if (queue != null) me.aap.fermata.addon.music.QueueSave.saveAsPlaylist(a, queue);
		});
		view.findViewById(R.id.music_queue_clear).setOnClickListener(v -> {
			if (queue != null) queue.clear();
		});
		seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
			@Override
			public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
				if (fromUser) position.setText(time(progress));
			}

			@Override
			public void onStartTrackingTouch(SeekBar sb) {
				seeking = true;
			}

			@Override
			public void onStopTrackingTouch(SeekBar sb) {
				seeking = false;
				MediaSessionCallback cb = getActivityDelegate().getMediaSessionCallback();
				if (cb.getCurrentItem() != null) cb.onSeekTo(sb.getProgress() * 1000L);
			}
		});

		adapter = new QueueAdapter();
		queueList.setLayoutManager(new LinearLayoutManager(requireContext()));
		queueList.setAdapter(adapter);
		touchHelper = new ItemTouchHelper(new QueueTouchCallback());
		touchHelper.attachToRecyclerView(queueList);

		// In landscape (Android Auto) the overlay sits in the title bar instead, see
		// MusicToolBarMediator.
		FrameLayout infoHolder = view.findViewById(R.id.music_info_holder);
		if (isLandscape()) infoHolder.setVisibility(View.GONE);
		else addInfoOverlay(infoHolder);
		updateZoom();
	}

	/**
	 * The same clock/battery/temperature/distance overlay as fullscreen video, with the same items
	 * and size (clock, battery and temperature when nothing is picked in its settings).
	 */
	private void addInfoOverlay(FrameLayout holder) {
		InfoOverlayView o = new InfoOverlayView(requireContext());
		FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
				ViewGroup.LayoutParams.WRAP_CONTENT,
				(isLandscape() ? Gravity.END : Gravity.CENTER_HORIZONTAL) | Gravity.TOP);
		holder.addView(o, lp);
		infoOverlay = o;
		applyInfoOverlayPrefs();
	}

	@Override
	public ToolBarView.Mediator getToolBarMediator() {
		// Portrait with the nav bar at the bottom (a phone): the tool bar would only hold the tab's
		// title -- the Info Overlay sits above the cover there -- so none at all, more room instead.
		if ((getContext() != null) && !isLandscape()) {
			NavBarView nb = getActivityDelegate().getNavBar();
			if ((nb != null) && nb.isBottom()) return ToolBarView.Mediator.Invisible.instance;
		}
		return MusicToolBarMediator.instance;
	}

	/**
	 * The title bar: back button and title as usual, plus, in landscape (Android Auto), the Info
	 * Overlay at its right end, where there's room for it, rather than above the controls.
	 */
	private static final class MusicToolBarMediator implements ToolBarView.Mediator.BackTitle {
		static final MusicToolBarMediator instance = new MusicToolBarMediator();

		@Override
		public void enable(ToolBarView tb, ActivityFragment f) {
			ToolBarView.Mediator.BackTitle.super.enable(tb, f);
			// The blurred cover shows through the tool bar's pill here, frosted-glass style.
			ToolBarPill.setTranslucent(tb, true);
			if (!(f instanceof MusicPlayerFragment mf) || (mf.getView() == null) || !mf.isLandscape()) {
				return;
			}
			InfoOverlayView o = new InfoOverlayView(tb.getContext());
			// The tool bar's pill is its backdrop already: no shade of its own on top of that.
			o.setShaded(false);
			addView(tb, o, R.id.music_toolbar_info);
			ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) o.getLayoutParams();
			lp.setMarginEnd(UiUtils.toIntPx(tb.getContext(), 16));
			o.setLayoutParams(lp);
			mf.infoOverlay = o;
			mf.applyInfoOverlayPrefs();
		}

		@Override
		public void disable(ToolBarView tb) {
			ToolBarPill.setTranslucent(tb, false);
			ToolBarView.Mediator.BackTitle.super.disable(tb);
		}
	}

	/**
	 * The Info Overlay settings, as for fullscreen video: shown unless its position is None or no
	 * item is on, with the same items, icons and size. Its position is this tab's own, though, and
	 * "only while the control panel shows" doesn't apply (this tab has no control panel).
	 */
	private void applyInfoOverlayPrefs() {
		InfoOverlayView o = infoOverlay;
		if (o == null) return;
		MainActivityDelegate ad = getActivityDelegate();
		MainActivityPrefs p = ad.getPrefs();
		boolean clock = p.getInfoOverlayShowClockPref(ad);
		boolean battery = p.getInfoOverlayShowBatteryPctPref(ad);
		boolean temp = p.getInfoOverlayShowBatteryTempPref(ad);
		boolean distance = p.getInfoOverlayShowDistancePref(ad);
		boolean dataUsage = p.getInfoOverlayShowDataUsagePref(ad);
		boolean dataRemaining = p.getInfoOverlayShowDataRemainingPref(ad);
		boolean downloaded = p.getInfoOverlayShowDownloadedPref(ad);
		boolean dataSession = p.getInfoOverlayShowDataSessionPref(ad);
		boolean power = p.getInfoOverlayShowPowerPref(ad);
		boolean show = (p.getClockPosPref(ad) != MainActivityPrefs.CLOCK_POS_NONE) &&
				(clock || battery || temp || distance || dataUsage || dataRemaining || downloaded ||
						dataSession || power);
		// Its holder in portrait (so its padding goes too), the overlay itself in the title bar.
		View parent = (View) o.getParent();
		View target = ((parent != null) && (parent.getId() == R.id.music_info_holder)) ? parent : o;
		target.setVisibility(show ? View.VISIBLE : View.GONE);
		if (!show) return;
		o.setSize(p.getInfoOverlaySizePref(ad));
		o.setOrder(p.getInfoOverlayOrderPref(ad));
		o.setItems(clock, p.getInfoOverlayShowClockIconPref(ad), battery,
				p.getInfoOverlayShowBatteryIconPref(ad), temp, p.getInfoOverlayShowTempIconPref(ad), distance,
				p.getInfoOverlayShowDistanceIconPref(ad));
		o.setDataItems(dataUsage, dataRemaining, p.getInfoOverlayShowDataIconPref(ad));
		o.setSessionItem(dataSession, p.getInfoOverlayDataSessionBarPref(ad),
				p.getInfoOverlayDataSessionLeftPref(ad));
		o.setPowerItem(power, p.getInfoOverlayShowPowerIconPref(ad));
		o.setDownloadedItem(downloaded);
	}

	@Override
	public void onResume() {
		super.onResume();
		updateActive();
	}

	// Both run before the fragment transaction that shows/hides this tab commits: hiding the control
	// panel here (not only once this tab is already showing) means the tab is laid out once, at its
	// final size, instead of first with the panel and then again without it.
	@Override
	public void switchingFrom(@Nullable ActivityFragment from) {
		super.switchingFrom(from);
		MainActivityDelegate a = null;
		if (getContext() != null) a = getActivityDelegate();
		else if ((from instanceof MainActivityFragment m) && (m.getContext() != null))
			a = m.getActivityDelegate();
		if (a != null) suppressOverlays(a, true);
	}

	@Override
	public void switchingTo(@NonNull ActivityFragment to) {
		super.switchingTo(to);
		if (getContext() == null) return;
		suppressOverlays(getActivityDelegate(), false);
	}

	/**
	 * This tab has its own controls and loading indicator: no control panel, floating buttons or
	 * content loading indicator over it.
	 */
	private static void suppressOverlays(MainActivityDelegate a, boolean suppress) {
		// Hiding this tab (setListening(false), from onHiddenChanged during the commit) runs after the tab coming up
		// had its say: giving the panel back then, with Home coming up, showed it over Home.
		a.setOverlaysSuppressed(suppress || a.activeKeepsOverlaysAway());
	}

	@Override
	public void onPause() {
		super.onPause();
		stopProgress();
	}

	@Override
	public void onHiddenChanged(boolean hidden) {
		super.onHiddenChanged(hidden);
		updateActive();
		// The More card can sit over the whole window (glass on menus): it goes with the tab.
		if (hidden) AllInOneMenu.dismissOpen();
	}

	@Override
	public void onDestroyView() {
		if (title != null) title.removeCallbacks(titleScrollEnded);
		setLowRefreshRate(false);
		restoreClipping();
		setListening(false);
		stopProgress();
		if (content != null) content.getViewTreeObserver().removeOnPreDrawListener(insetSync);
		getActivityDelegate().getPrefs().removeBroadcastListener(lyricsPrefs);
		me.aap.fermata.util.NetworkState.removeListener(netListener);
		lyricsOverlay = null;
		lyricsView = null;
		lyricsPage = null;
		lyricsExpanded = false;
		lyricsExpandWhenReady = false;
		if (insetAnim != null) insetAnim.cancel();
		insetAnim = null;
		insetsSet = false;
		super.onDestroyView();
	}

	private void updateActive() {
		boolean visible = !isHidden() && (getView() != null);
		setListening(visible);
		if (!visible) {
			if (title != null) title.removeCallbacks(titleScrollEnded);
			setLowRefreshRate(false);
		} else {
			// Back on this tab: TextView starts a long title's scrolling over again (another few
			// passes), so the 60 Hz request, dropped when the tab hid, has to come back with it.
			onTitleScrollStarted();
		}
		if (visible) {
			// Also on every resume (e.g. Android Auto giving the screen back), not only when this tab
			// is switched to: something may have shown them meanwhile.
			suppressOverlays(getActivityDelegate(), true);
			refresh();
			// The background settings may have changed in Settings while this tab was hidden.
			updateBackground(false);
			updateZoom();
			if (isResumed()) startProgress();
		} else {
			stopProgress();
			showQueue(false);
		}
	}

	/** A stall mid-playback: the play button turns into the spinner too, see updatePlayState(). */
	private final Runnable bufferingListener = () -> {
		if ((getView() != null) && (playPause != null)) {
			updatePlayState(getActivityDelegate().getMediaSessionCallback().getPlaybackState());
		}
	};

	private void setListening(boolean on) {
		if (listening == on) return;
		listening = on;
		MainActivityDelegate a = getActivityDelegate();
		suppressOverlays(a, on);

		if (on) {
			BufferingIndicator.addListener(bufferingListener);
			a.getMediaSessionCallback().addBroadcastListener(this);
			a.getMediaServiceBinder().addBroadcastListener(this);
			if (queue != null) queue.addListener(this);
			settings().addBroadcastListener(this);
			a.getPrefs().addBroadcastListener(this);
			// The Info Overlay settings may have changed while this tab was away, and Hide cover too.
			applyInfoOverlayPrefs();
			applyCoverHide();
			me.aap.fermata.ytcaptions.CaptionsHub.lyrics().acquire(a, captionsListener);
		} else {
			me.aap.fermata.ytcaptions.CaptionsHub.lyrics().release(captionsListener);
			BufferingIndicator.removeListener(bufferingListener);
			a.getMediaSessionCallback().removeBroadcastListener(this);
			a.getMediaServiceBinder().removeBroadcastListener(this);
			if (queue != null) queue.removeListener(this);
			settings().removeBroadcastListener(this);
			a.getPrefs().removeBroadcastListener(this);
		}
	}

	// ---------------------------------------------------------------------------------------------
	// State
	// ---------------------------------------------------------------------------------------------

	/** What to show: the playing queue track, else what's playing, else where the queue stopped. */
	@Nullable
	private PlayableItem getDisplayItem() {
		MusicTrackItem track = currentTrack();
		if (track != null) return track;
		PlayableItem cur = getActivityDelegate().getMediaSessionCallback().getCurrentItem();
		if (cur != null) return cur;
		if (queue == null) return null;
		// Nothing current for a moment while one engine hands over to the next (a YouTube track
		// starting in the YouTube player passes through STOPPED with no item): the queue track shown
		// stays, rather than the queue's saved one, which still names the track before it (its cover
		// flashed up in between).
		PlayableItem shown = shownItem;
		int st = getActivityDelegate().getMediaSessionCallback().getPlaybackState().getState();
		if ((shown instanceof MusicTrackItem s) && (st == PlaybackStateCompat.STATE_STOPPED) &&
				(queue.indexInPlayOrder(s) >= 0)) {
			return s;
		}
		MusicTrackItem t = queue.getSavedCurrent();
		return (t != null) ? t : queue.getTrack(0);
	}

	private void refresh() {
		if (getView() == null) return;
		MediaSessionCallback cb = getActivityDelegate().getMediaSessionCallback();
		displayItem(getDisplayItem(), false);
		// Also when the item is the same: music/video mode may have changed while this tab was away
		// (e.g. its Video button, then back here).
		updateVideoButton(shownItem);
		updatePlayState(cb.getPlaybackState());
		updateModes();
		adapter.reload();
	}

	/** Whether playback is between one track and the next (the engine may still report the old one). */
	private boolean isSwitching() {
		int st = getActivityDelegate().getMediaSessionCallback().getPlaybackState().getState();
		return (st == PlaybackStateCompat.STATE_CONNECTING) || (st == PlaybackStateCompat.STATE_BUFFERING) ||
				(st == PlaybackStateCompat.STATE_SKIPPING_TO_NEXT) ||
				(st == PlaybackStateCompat.STATE_SKIPPING_TO_PREVIOUS);
	}

	private void displayItem(@Nullable PlayableItem i, boolean force) {
		if (!force && (i == shownItem) && (i != null)) return;
		long now = android.os.SystemClock.uptimeMillis();
		if (!force && (i != null) && (i == previousShown) && (now - shownAt < 1500) && isSwitching()) return;
		if (shownItem != i) {
			previousShown = shownItem;
			shownAt = now;
		}
		shownItem = i;
		updateVideoButton(i);

		if (i == null) {
			title.setText(R.string.music_nothing_playing);
			artist.setText(queueIsEmpty() ? getString(R.string.music_queue_empty) : "");
			artist.setSingleLine(!queueIsEmpty());
			setArt(null, null);
			seek.setMax(0);
			seek.setProgress(0);
			position.setText(time(0));
			duration.setText(time(0));
			return;
		}

		artist.setSingleLine(true);
		setTitle(i.getName());
		title.setSelected(true); // Starts the marquee for long titles.
		artist.setText("");
		if (i instanceof MusicTrackItem t) {
			String a = t.getArtistName();
			if (a != null) artist.setText(a);
		}

		i.getMediaData().main().onSuccess(md -> {
			if (shownItem != i) return;
			String t = md.getString(METADATA_KEY_TITLE);
			if ((t == null) || t.isEmpty()) t = md.getString(METADATA_KEY_DISPLAY_TITLE);
			if ((t != null) && !t.isEmpty()) setTitle(t);
			artist.setText(artistOf(i, md));
			long dur = md.getLong(METADATA_KEY_DURATION);
			if (dur > 0) setDuration(dur);
			loadArt(i, md);
			loadPeeks(i);
		});
	}

	private String artistOf(PlayableItem i, MediaMetadataCompat md) {
		String a = md.getString(METADATA_KEY_ARTIST);
		if ((a == null) || a.isEmpty()) a = md.getString(METADATA_KEY_ALBUM_ARTIST);
		if ((a == null) || a.isEmpty()) a = md.getString(METADATA_KEY_ALBUM);
		if ((a != null) && !a.isEmpty()) return a;
		if (isYoutube(i)) return "YouTube";
		// A library item's folder/playlist name; an internal placeholder parent (a player's own
		// root, e.g. YouTube's) has no name worth showing.
		BrowsableItem p = i.getParent();
		return p.isExternal() ? "" : p.getName();
	}

	private void loadArt(PlayableItem i, MediaMetadataCompat md) {
		String uri = (i instanceof MusicTrackItem t) ? t.getArtUri() : null;
		if (uri == null) {
			Bitmap bm = md.getBitmap(METADATA_KEY_ALBUM_ART);
			if (bm != null) {
				setArt(bm, bm);
				return;
			}
			uri = md.getString(METADATA_KEY_ALBUM_ART_URI);
			if (uri == null) uri = md.getString(METADATA_KEY_DISPLAY_ICON_URI);
		}

		if (uri == null) {
			i.getIconUri().main().onSuccess(u -> {
				if (shownItem != i) return;
				if (u == null) setArt(null, null);
				else loadArt(i, u.toString());
			});
		} else {
			loadArt(i, uri);
		}
	}

	/** Marks the shown key of a YouTube cover that is its video's frame (the balanced picture has the plain address). */
	private static final String FRAME_KEY = "#frame";

	private void loadArt(PlayableItem i, String uri) {
		String frameKey = uri + FRAME_KEY;
		// Also the frame: a balanced picture never comes back over the frame of the same cover.
		if (uri.equals(shownArt) || frameKey.equals(shownArt)) return;
		BitmapCache cache = FermataApplication.get().getBitmapCache();
		boolean frames = BitmapCache.wantsVideoFrame(uri);
		if (frames) {
			// A frame taken earlier this session is shown straight away: no balanced picture to flash first.
			Bitmap taken = cache.getCachedVideoFrame(uri);
			if (taken != null) {
				me.aap.fermata.ui.home.HomeArt.markFrame(taken);
				setArt(taken, frameKey);
				return;
			}
		}
		AtomicBoolean framed = new AtomicBoolean();
		if (frames) {
			cache.getVideoFrame(uri, () -> shownItem == i).main().onSuccess(f -> {
				if ((f == null) || (shownItem != i)) return;
				framed.set(true);
				me.aap.fermata.ui.home.HomeArt.markFrame(f);
				setArt(f, frameKey);
			});
		}
		(frames ? cache.getBalancedCover(requireContext(), uri) : getActivityDelegate().getLib().getBitmap(uri))
				.main().onCompletion((bm, err) -> {
			// The frame came first: the balanced picture is not shown over it.
			if ((shownItem != i) || framed.get()) return;
			String vid = (bm == null) ? YtDownloads.thumbnailVideoId(uri) : null;
			if (vid != null) {
				// No connection: a downloaded video's saved cover, or a picture out of its file.
				me.aap.utils.app.App.get().getExecutor().submitTask(() -> YtDownloads.get().localArt(vid))
						.main().onCompletion((fr, e2) -> {
							if (shownItem != i) return;
							setArt((fr != null) ? fr : null, uri);
						});
				return;
			}
			setArt(isYoutube(i) ? cropLetterbox(bm) : bm, uri);
		});
	}

	private void setArt(@Nullable Bitmap bm, @Nullable Object key) {
		if ((key != null) && key.equals(shownArt)) return;
		shownArt = key;
		artBitmap = bm;

		if (bm == null) {
			// Through the palette: the placeholder is drawn in its colors.
			fade(art, ContextCompat.getDrawable(palette, R.drawable.music_art_placeholder));
			fade(bg, null);
			updateCoverChip();
			return;
		}

		artHidden = CoverHide.isOn();
		// The video's frame replacing the balanced cover grows in slowly (see HomeArt.FRAME_FADE_MS).
		fade(art, new BitmapDrawable(getResources(), artHidden ? CoverHide.veil(bm) : bm),
				me.aap.fermata.ui.home.HomeArt.isFrame(bm) ? me.aap.fermata.ui.home.HomeArt.FRAME_FADE_MS : FADE_MS);
		updateBackground(true);
		updateCoverChip();
	}

	/**
	 * "Hide cover" turned on or off (CoverHide): the cover, the background behind it and the queue's
	 * pictures follow, crossfading; the eye chip on the cover says it is on.
	 */
	private void applyCoverHide() {
		boolean on = CoverHide.isOn();
		updateCoverChip();
		if (on == artHidden) return;
		artHidden = on;
		Bitmap bm = artBitmap;
		if (bm != null) {
			crossfade(art, new BitmapDrawable(getResources(), on ? CoverHide.veil(bm) : bm));
			updateBackground(true);
		}
		if (peekImg != null) {
			Bitmap p = (peekSide < 0) ? peekPrev : (peekSide > 0) ? peekNext : null;
			if (p != null) peekImg.setImageBitmap(CoverHide.apply(p));
		}
		if (adapter != null) adapter.notifyDataSetChanged();
	}

	/**
	 * The small eye chip in the cover's top right corner (Music addon settings: "Hide cover button"):
	 * an eye while covers show, a struck-out eye while they are hidden; a tap switches. Made on first use,
	 * only touched when its state changes.
	 */
	private void updateCoverChip() {
		boolean hidden = CoverHide.isOn();
		boolean on = settings().getBooleanPref(MusicAddon.COVER_CHIP);
		if (coverChip == null) {
			if (!on || (getView() == null)) return;
			ViewGroup card = getView().findViewById(R.id.music_art_card);
			if (card == null) return;
			ImageView c = new ImageView(requireContext());
			int p = Math.round(6 * getResources().getDisplayMetrics().density);
			c.setPadding(p, p, p, p);
			c.setImageResource(R.drawable.cover_hidden);
			c.setImageTintList(android.content.res.ColorStateList.valueOf(0xFFFFFFFF));
			android.graphics.drawable.GradientDrawable pill = new android.graphics.drawable.GradientDrawable();
			pill.setShape(android.graphics.drawable.GradientDrawable.OVAL);
			pill.setColor(0x66000000);
			c.setBackground(pill);
			c.setContentDescription(getString(R.string.action_cover_hide));
			c.setOnClickListener(v -> CoverHide.toggle(getActivityDelegate(), false));
			int s = Math.round(30 * getResources().getDisplayMetrics().density);
			int m = Math.round(10 * getResources().getDisplayMetrics().density);
			FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(s, s, Gravity.TOP | Gravity.END);
			lp.setMargins(m, m, m, m);
			card.addView(c, lp);
			c.setVisibility(View.GONE);
			coverChip = c;
		}
		int icon = hidden ? R.drawable.cover_hidden : R.drawable.visibility;
		if (!Integer.valueOf(icon).equals(coverChip.getTag())) {
			coverChip.setTag(icon);
			coverChip.setImageResource(icon);
			coverChip.setContentDescription(getString(hidden ? R.string.cover_hidden_chip : R.string.cover_shown_chip));
			if (coverChip.getVisibility() == View.VISIBLE) {
				// A little pop as it switches.
				coverChip.animate().cancel();
				coverChip.setScaleX(0.75f);
				coverChip.setScaleY(0.75f);
				coverChip.animate().scaleX(1f).scaleY(1f).setDuration(200)
						.setInterpolator(new OvershootInterpolator(1.6f)).start();
			}
		}
		boolean shown = coverChip.getVisibility() == View.VISIBLE;
		if (shown == on) return;
		coverChip.animate().cancel();
		if (on) {
			coverChip.setVisibility(View.VISIBLE);
			coverChip.setAlpha(0f);
			coverChip.setScaleX(0.6f);
			coverChip.setScaleY(0.6f);
			coverChip.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220)
					.setInterpolator(new OvershootInterpolator(1.4f)).start();
		} else {
			coverChip.animate().alpha(0f).scaleX(0.6f).scaleY(0.6f).setDuration(160)
					.withEndAction(() -> coverChip.setVisibility(View.GONE)).start();
		}
	}

	private static PreferenceStore settings() {
		return FermataApplication.get().getPreferenceStore();
	}

	/** Re-renders the background from the current cover with the Background blur setting. */
	private void updateBackground(boolean fade) {
		Bitmap bm = artBitmap;
		if ((bm == null) || (bg == null)) return;
		// Covers hidden: the background is the cover's colours only too, whatever the blur setting.
		Bitmap blurred = CoverHide.isOn() ? CoverHide.veil(bm) : blur(bm, settings().getIntPref(MusicAddon.BG_BLUR));
		Drawable d = (blurred != null) ? new BitmapDrawable(getResources(), blurred) : null;
		if (fade) fade(bg, d);
		else bg.setImageDrawable(d);
	}

	/** Background zoom: just a view scale around the centre, the image isn't re-rendered. */
	private void updateZoom() {
		if (bg == null) return;
		float z = Math.max(100, Math.min(300, settings().getIntPref(MusicAddon.BG_ZOOM))) / 100f;
		bg.setScaleX(z);
		bg.setScaleY(z);
	}

	@Override
	public void onPreferenceChanged(PreferenceStore store, List<PreferenceStore.Pref<?>> prefs) {
		if (getView() == null) return;
		if (!Collections.disjoint(MainActivityPrefs.infoOverlayPrefs(), prefs)) {
			applyInfoOverlayPrefs();
			return;
		}
		if (prefs.contains(MainActivityPrefs.COVER_HIDDEN)) applyCoverHide();
		if (prefs.contains(MusicAddon.COVER_CHIP)) updateCoverChip();
		if (prefs.contains(MusicAddon.BG_BLUR)) updateBackground(false);
		if (prefs.contains(MusicAddon.BG_ZOOM)) updateZoom();
	}

	private boolean isYoutube(PlayableItem i) {
		if (i instanceof MusicTrackItem t) return t.getVideoId() != null;
		// The YouTube player's own item for what it's playing (not played as music).
		MediaEngine eng = getActivityDelegate().getMediaSessionCallback().getEngine();
		return (eng != null) && (eng.getId() == MediaPrefs.MEDIA_ENG_YT) && (i == eng.getSource());
	}

	/**
	 * YouTube's fallback thumbnail (hqdefault.jpg, used when a video has no maxresdefault.jpg) is a
	 * 4:3 canvas with the 16:9 frame letterboxed inside it: cut the black bars off, so the cover
	 * card doesn't show them. The control panel's art does the same (ControlPanelView).
	 */
	@Nullable
	public static Bitmap cropLetterbox(@Nullable Bitmap bm) {
		if (bm == null) return null;
		int w = bm.getWidth();
		int h = bm.getHeight();
		if ((w <= 0) || (w * 3 != h * 4)) return bm;
		int ch = w * 9 / 16;
		try {
			return Bitmap.createBitmap(bm, 0, (h - ch) / 2, w, ch);
		} catch (Throwable ex) {
			return bm;
		}
	}

	/**
	 * See crossfade(), except right after the app started on this tab (see quiet()): there the
	 * picture just appears, instead of fading in while everything else is still settling.
	 */
	private void fade(ImageView v, @Nullable Drawable to) {
		fade(v, to, FADE_MS);
	}

	private void fade(ImageView v, @Nullable Drawable to, long ms) {
		if (quiet()) v.setImageDrawable(to);
		else crossfade(v, to, ms);
	}

	/**
	 * Set while the app has just started on this tab (launched straight into it, or restored):
	 * the first couple of seconds are a burst of layout and loading, and animating each of those
	 * (insets gliding, cover and spinner fading) only made the start look janky. Switching to the
	 * tab later keeps all of its animations.
	 */
	private long quietUntil;

	private boolean quiet() {
		return android.os.SystemClock.uptimeMillis() < quietUntil;
	}

	private static void crossfade(ImageView v, @Nullable Drawable to) {
		crossfade(v, to, FADE_MS);
	}

	private static void crossfade(ImageView v, @Nullable Drawable to, long ms) {
		Drawable from = v.getDrawable();
		if (from instanceof TransitionDrawable td) from = td.getDrawable(td.getNumberOfLayers() - 1);
		if (from == null) from = new android.graphics.drawable.ColorDrawable(0);
		if (to == null) to = new android.graphics.drawable.ColorDrawable(0);
		TransitionDrawable t = new TransitionDrawable(new Drawable[]{from, to});
		t.setCrossFadeEnabled(true);
		v.setImageDrawable(t);
		t.startTransition((int) ms);
	}

	/**
	 * A heavily blurred copy of the cover for the background: downscaled to a few dozen pixels
	 * first, so the blur itself costs next to nothing, then stretched back up by the GPU's own
	 * bilinear filtering -- which is exactly the soft, colour-wash look wanted here.
	 */
	@Nullable
	private static Bitmap blur(Bitmap src, int strength) {
		try {
			// 0 = the cover itself, unblurred.
			if (strength <= 0) return src;
			if (src.getConfig() == Bitmap.Config.HARDWARE) src = src.copy(Bitmap.Config.ARGB_8888, false);
			if ((src == null) || (src.getWidth() <= 0) || (src.getHeight() <= 0)) return null;
			float f = Math.min(100, strength) / 100f;
			// Stronger blur = a smaller working copy (256px wide at the lightest, 16px at the
			// heaviest) plus a wider box: both cheaper and softer as the setting goes up.
			int w = Math.max(8, Math.round(256f * (float) Math.pow(16f / 256f, f)));
			int h = Math.max(1, Math.round(w * (float) src.getHeight() / src.getWidth()));
			int r = 1 + Math.round(2 * f);
			Bitmap small = Bitmap.createScaledBitmap(src, w, h, true);
			int[] px = new int[w * h];
			small.getPixels(px, 0, w, 0, 0, w, h);
			int[] tmp = new int[px.length];
			for (int pass = 0; pass < 3; pass++) {
				boxBlur(px, tmp, w, h, r, true);
				boxBlur(tmp, px, w, h, r, false);
			}
			return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
		} catch (Throwable ex) {
			return null;
		}
	}

	private static void boxBlur(int[] in, int[] out, int w, int h, int r, boolean horizontal) {
		int len = horizontal ? w : h;
		int lines = horizontal ? h : w;

		for (int line = 0; line < lines; line++) {
			for (int i = 0; i < len; i++) {
				int rs = 0, gs = 0, bs = 0, n = 0;
				for (int k = -r; k <= r; k++) {
					int j = Math.min(len - 1, Math.max(0, i + k));
					int c = horizontal ? in[line * w + j] : in[j * w + line];
					rs += (c >> 16) & 0xFF;
					gs += (c >> 8) & 0xFF;
					bs += c & 0xFF;
					n++;
				}
				int idx = horizontal ? (line * w + i) : (i * w + line);
				out[idx] = 0xFF000000 | ((rs / n) << 16) | ((gs / n) << 8) | (bs / n);
			}
		}
	}

	/** The queue track playing now, if any -- see {@link MusicPlayer#getCurrentTrack}. */
	@Nullable
	private MusicTrackItem currentTrack() {
		return MusicPlayer.getCurrentTrack(getActivityDelegate().getMediaSessionCallback());
	}

	/** Whether what's playing is playing as music: a queue track, with YouTube in music mode. */
	private boolean playingAsMusic() {
		MusicTrackItem t = currentTrack();
		if (t != null) {
			if (t.getVideoId() == null) return true;
			// A downloaded video's file: music unless its picture is showing.
			return t.isDownloaded() ? !t.isVideo() : MusicPlayer.isYoutubeAudioMode();
		}
		// YouTube in music mode momentarily not reporting its queue track (e.g. switching to the next
		// one): still music, never a video to "play as music".
		return isYoutubeEngine() && MusicPlayer.isYoutubeAudioMode();
	}

	private boolean isYoutubeEngine() {
		MediaEngine eng = getActivityDelegate().getMediaSessionCallback().getEngine();
		return (eng != null) && (eng.getId() == MediaPrefs.MEDIA_ENG_YT);
	}

	/** What Shuffle/Repeat apply to: the playing queue track, else whatever else is playing. */
	@Nullable
	private PlayableItem modeItem() {
		MusicTrackItem t = currentTrack();
		return (t != null) ? t : getActivityDelegate().getMediaSessionCallback().getCurrentItem();
	}

	/** The queue track shown while nothing plays (where the queue left off), if it has a video. */
	@Nullable
	private MusicTrackItem idleVideoTrack() {
		if (getActivityDelegate().getMediaSessionCallback().getCurrentItem() != null) return null;
		return ((shownItem instanceof MusicTrackItem t) && (t.hasVideo() || t.isAudioOnlyDownload())) ? t : null;
	}

	/** The Video chip follows the connection: hidden for a sound-only download while offline, back with it. */
	private final me.aap.fermata.util.NetworkState.Listener netListener = online -> updateVideoButton(shownItem);

	private void updateVideoButton(@Nullable PlayableItem i) {
		// Left as it is while a track loads (e.g. skipping to the next one): what's playing is in
		// flux until then, and it would only flicker.
		if (isLoading() && (videoButton.getVisibility() == View.VISIBLE)) return;
		MusicTrackItem t = currentTrack();

		// Offline, a sound-only download has no picture to show: no Video chip then.
		MusicTrackItem idleT = idleVideoTrack();
		if (((playingAsMusic() && ((t == null) || t.hasVideo() || t.isAudioOnlyDownload())) && MusicPlayer.canWatchNow(t)) ||
				((idleT != null) && MusicPlayer.canWatchNow(idleT))) {
			setVideoButton(R.string.video, R.drawable.video);
		} else if ((i != null) && isPlayingVideo() && !isYoutubeEngine()) {
			// A local video plays on in the background: "Video" brings its picture back, here as
			// everywhere else in this tab.
			setVideoButton(R.string.video, R.drawable.video);
		} else if ((i != null) && isPlayingVideo()) {
			// A YouTube video is playing: offer to drop the picture.
			setVideoButton(R.string.play_as_music, R.drawable.music);
		} else {
			setVideoButton(0, 0);
		}
	}

	private boolean isLoading() {
		PlaybackStateCompat st = getActivityDelegate().getMediaSessionCallback().getPlaybackState();
		return (st != null) && isBusy(st.getState());
	}

	private static boolean isBusy(int st) {
		return (st == PlaybackStateCompat.STATE_CONNECTING) ||
				(st == PlaybackStateCompat.STATE_BUFFERING) ||
				(st == PlaybackStateCompat.STATE_SKIPPING_TO_NEXT) ||
				(st == PlaybackStateCompat.STATE_SKIPPING_TO_PREVIOUS) ||
				(st == PlaybackStateCompat.STATE_SKIPPING_TO_QUEUE_ITEM);
	}

	// The Shuffle state the queue list was last shown for, see updateModes().
	@Nullable
	private Boolean shownShuffle;
	// What the Video / Play as music chip currently shows (its text), 0 when hidden.
	private int videoButtonText;

	/**
	 * Shows the Video / Play as music chip with this text and icon, or hides it ({@code text} 0),
	 * animated: it fades in and out, and switching between the two crossfades its content while the
	 * chips row (animateLayoutChanges) slides the others over to its new width.
	 */
	private void setVideoButton(@StringRes int text, @DrawableRes int icon) {
		if (text == videoButtonText) return;
		int was = videoButtonText;
		videoButtonText = text;
		TextView b = videoButton;
		b.animate().cancel();

		if (text == 0) {
			// Fades out, then the others slide into its room.
			if (b.getVisibility() != View.VISIBLE) return;
			b.animate().alpha(0f).setDuration(150).setInterpolator(new DecelerateInterpolator())
					.withEndAction(() -> {
						beginActionsTransition();
						b.setVisibility(View.GONE);
						resetChip(b);
						refitChips();
					}).start();
			return;
		}

		Runnable apply = () -> {
			b.setText(text);
			b.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
		};

		if ((was == 0) || (b.getVisibility() != View.VISIBLE)) {
			// The others slide over to make room, and it fades in there.
			beginActionsTransition();
			apply.run();
			resetChip(b);
			b.setAlpha(0f);
			b.setVisibility(View.VISIBLE);
			refitChips();
			b.animate().alpha(1f).setDuration(220).setInterpolator(new DecelerateInterpolator()).start();
			return;
		}

		b.animate().alpha(0f).scaleX(0.9f).scaleY(0.9f).setDuration(120)
				.setInterpolator(new DecelerateInterpolator()).withEndAction(() -> {
					// The new text's width: the other chips slide over to it.
					beginActionsTransition();
					apply.run();
					refitChips();
					b.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220)
							.setInterpolator(new OvershootInterpolator(1.5f)).start();
				}).start();
	}

	/**
	 * Animates whatever changes on the chips row next (the Video / Play as music chip coming, going
	 * or changing width, and the chips that make or take room for it): the chip fades, the others
	 * slide over. Started from where everything is on screen now, so a change in the middle of one
	 * (a track change right after another) carries on smoothly, where the row's own layout
	 * animation (animateLayoutChanges) left chips stuck part way with a gap between them.
	 */
	/**
	 * Re-decides which optional chips fit right away, inside the transition just begun, so the row
	 * moves once, smoothly, to where it ends up: decided only after the next layout, it first
	 * overflowed with the new Video chip, then jumped again a frame later.
	 */
	private void refitChips() {
		ViewGroup row = actionsRow();
		if ((row != null) && (row.getWidth() > 0)) updateEffectsChip(row, true);
	}

	@Nullable
	private ViewGroup actionsRow() {
		View root = getView();
		return (root == null) ? null : root.findViewById(R.id.music_actions);
	}

	private void beginActionsTransition() {
		ViewGroup row = actionsRow();
		if ((row == null) || !row.isLaidOut() || !row.isAttachedToWindow()) return;
		// Positions only. No fades from here: a fade on a chip shown or hidden from a layout pass
		// (updateEffectsChip) could be cut off and leave the chip laid out but invisible, a gap in
		// the row pushing the more button off its end. The Video chip fades on its own (setVideoButton).
		ChangeBounds t = new ChangeBounds();
		t.setDuration(220);
		t.setInterpolator(new DecelerateInterpolator());
		TransitionManager.beginDelayedTransition(row, t);
	}

	/** When a chip's fade-in started (see fadeInChip), kept in the chip's tag. */
	private static final int FADE_TAG = R.id.music_actions;
	private static final long CHIP_FADE_MS = 220L;

	private static void fadeInChip(View c) {
		c.setTag(FADE_TAG, android.os.SystemClock.uptimeMillis());
		c.setAlpha(0f);
		c.animate().alpha(1f).setDuration(CHIP_FADE_MS).setInterpolator(new DecelerateInterpolator())
				.start();
	}

	/** A chip as it should look when shown: no fade or press left half done on it. */
	private static void resetChip(View c) {
		// Except while its own fade-in runs.
		if ((c.getTag(FADE_TAG) instanceof Long t) &&
				(android.os.SystemClock.uptimeMillis() - t < CHIP_FADE_MS + 100)) {
			return;
		}
		c.setAlpha(1f);
		c.setScaleX(1f);
		c.setScaleY(1f);
		if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) c.setTransitionAlpha(1f);
	}

	private boolean isPlayingVideo() {
		MediaEngine eng = getActivityDelegate().getMediaSessionCallback().getEngine();
		PlayableItem src = (eng == null) ? null : eng.getSource();
		return (src != null) && src.isVideo();
	}

	private me.aap.fermata.ui.view.Expressive.PlayShape playShape;
	private boolean showsPlaying;

	private void updatePlayState(@Nullable PlaybackStateCompat state) {
		int st = (state == null) ? PlaybackStateCompat.STATE_NONE : state.getState();
		boolean playing = (st == PlaybackStateCompat.STATE_PLAYING);
		playPause.setImageResource(playing ? R.drawable.music_pause : R.drawable.play);
		playShape.setPlaying(playing, true);
		if (showsPlaying != playing) {
			showsPlaying = playing;
			seek.invalidate();
		}
		// Also while playing but stalled for data (the session stays "playing" through that).
		boolean busy = isBusy(st) || (playing && BufferingIndicator.isBuffering());
		loading.setLoading(busy);
		setPlayLoading(busy);

		if (playing) {
			if (isResumed() && !isHidden()) startProgress();
		} else if (state != null) {
			if (!seeking && (st == PlaybackStateCompat.STATE_PAUSED)) {
				int sec = (int) (state.getPosition() / 1000);
				seek.setProgress(sec);
				setText(position, time(sec));
			}
		}
	}

	/**
	 * Keeps the content clear of tool_bar and nav_bar, which are drawn over it: checked before every
	 * frame (cheap, and never misses a change the way layout events can), and any change after the
	 * first is animated rather than jumping.
	 */
	private final ViewTreeObserver.OnPreDrawListener insetSync = () -> {
		extendBackground();
		syncInsets();
		return true;
	};
	private final int[] insets = new int[2];
	private final int[] sideInsets = new int[2];
	@Nullable
	private ValueAnimator insetAnim;
	private boolean insetsSet;
	private int insetTop;
	private int insetBottom;
	private int insetLeft;
	private int insetRight;

	/** The blurred cover runs on behind a side nav bar's floating pill; see extendBackground(). */
	@Override
	public boolean drawsBehindSideNavBar() {
		return true;
	}

	/** A player screen laid out around the bars (see syncInsets()), not a list under them. */
	@Override
	public boolean collapsesBarsOnScroll() {
		return false;
	}

	/**
	 * With a left/right nav bar, body_layout pads every tab clear of the floating pill -- this one
	 * included, so switching tabs never resizes anything (which would visibly stretch the tabs
	 * being crossfaded). Only the background layers (backdrop colour, blurred cover, scrim) reach
	 * out past this tab's own edges to body_layout's, under the pill; the tab-switch crossfade then
	 * fades them in over there along with the rest of the tab. body_layout and the containers
	 * between it and this tab don't clip them (see MainActivityDelegate#enableFloatingBars).
	 */
	private void extendBackground() {
		View[] layers = behind;
		View root = getView();
		if ((layers == null) || (root == null) || !root.isAttachedToWindow()) return;
		View body = getActivityDelegate().getBody();
		int left = 0;
		int right = 0;

		if ((body != null) && body.isAttachedToWindow()) {
			root.getLocationOnScreen(extLoc);
			body.getLocationOnScreen(extLoc2);
			left = Math.max(0, extLoc[0] - extLoc2[0]);
			right = Math.max(0, (extLoc2[0] + body.getWidth()) - (extLoc[0] + root.getWidth()));
		}

		barExtensions(root, barExt);
		int top = barExt[0];
		int bottom = barExt[1];

		for (View v : layers) {
			if ((v == null) || !(v.getLayoutParams() instanceof ViewGroup.MarginLayoutParams lp)) continue;
			if ((lp.leftMargin == -left) && (lp.rightMargin == -right) && (lp.topMargin == -top)
					&& (lp.bottomMargin == -bottom)) {
				continue;
			}
			lp.leftMargin = -left;
			lp.rightMargin = -right;
			lp.topMargin = -top;
			lp.bottomMargin = -bottom;
			lp.setMarginStart(-left);
			lp.setMarginEnd(-right);
			v.setLayoutParams(lp);
		}
	}

	/**
	 * How far the background reaches past this tab's top and bottom edges, into {@code out[0]} and
	 * {@code out[1]}: under the transparent status bar and the system navigation area, so the
	 * blurred cover and its gradient run on behind the clock and icons and the gesture bar instead
	 * of stopping at plain strips. Only from Android 15, where the window is already drawn edge to
	 * edge (see MainActivityDelegate#init); before that the system owns the bars and nothing can
	 * show there. Zero on the car screen. Every other tab leaves both in the app's own background
	 * colour (MainActivityDelegate#matchStatusBarToBackground), so leaving this tab restores it.
	 */
	private void barExtensions(View root, int[] out) {
		out[0] = 0;
		out[1] = 0;
		if (VERSION.SDK_INT < VERSION_CODES.VANILLA_ICE_CREAM) return;
		MainActivityDelegate a = getActivityDelegate();
		if (a.isCarActivity()) return;
		root.getLocationInWindow(extLoc);
		int top = Math.max(0, extLoc[1]);
		int bottom = Math.max(0, root.getRootView().getHeight() - (extLoc[1] + root.getHeight()));
		// Only while this tab is on screen: with the containers unclipped, every other tab's content
		// would scroll out behind the bars too, which those tabs keep opaque.
		if (((top == 0) && (bottom == 0)) || !root.isShown()) restoreClipping();
		else unclipForStatusBar(root);
		out[0] = top;
		out[1] = bottom;
	}

	/**
	 * The bar's area is main_activity's own top padding: every container between it and this tab
	 * has to let the background draw out into it. A view's own drawing is clipped to its bounds by
	 * its parent's clipChildren, so that includes main_activity itself (which clips body_layout).
	 * The previous settings are kept, for restoreClipping().
	 */
	private void unclipForStatusBar(View root) {
		if (clipViews != null) return;
		clipViews = BarsClipping.acquire(root);
	}

	/** Puts the containers' clipping back, see BarsClipping. */
	private void restoreClipping() {
		ViewGroup[] views = clipViews;
		if (views == null) return;
		clipViews = null;
		BarsClipping.release(views);
	}

	private void syncInsets() {
		View c = content;
		if ((c == null) || !c.isShown()) return;
		MainActivityDelegate a = getActivityDelegate();
		if (!a.computeContentInsets(c, insets) || !a.computeSideInsets(c, sideInsets)) return;
		int top = insets[0];
		// Landscape (Android Auto, a tablet on its side): the cover and the controls sit side by
		// side, each centred on its column's height -- which is the room below the title bar (and
		// above whatever bottom bar there is), so the gap under the title bar and the gap at the
		// bottom are equal. (Reserving some of the title bar's height at the bottom too, to centre
		// on the whole screen, left the pair visibly high on the car's screen.)
		int bottom = insets[1];
		int left = sideInsets[0];
		int right = sideInsets[1];
		if (insetsSet && (top == insetTop) && (bottom == insetBottom) && (left == insetLeft)
				&& (right == insetRight)) {
			return;
		}
		insetTop = top;
		insetBottom = bottom;
		insetLeft = left;
		insetRight = right;
		if (insetAnim != null) insetAnim.cancel();

		if (!insetsSet || quiet()) {
			insetsSet = true;
			c.setPadding(left, top, right, bottom);
			return;
		}

		int fromTop = c.getPaddingTop();
		int fromBottom = c.getPaddingBottom();
		int fromLeft = c.getPaddingLeft();
		int fromRight = c.getPaddingRight();
		ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
		anim.setDuration(250);
		anim.setInterpolator(new DecelerateInterpolator());
		anim.addUpdateListener(v -> {
			float f = (float) v.getAnimatedValue();
			c.setPadding(Math.round(fromLeft + (left - fromLeft) * f),
					Math.round(fromTop + (top - fromTop) * f),
					Math.round(fromRight + (right - fromRight) * f),
					Math.round(fromBottom + (bottom - fromBottom) * f));
		});
		anim.start();
		insetAnim = anim;
	}

	/**
	 * A short message over the cover, instead of a toast: a toast only shows on the phone's own
	 * screen, never on Android Auto's.
	 */
	private void showMessage(CharSequence text) {
		TextView m = message;
		if (m == null) return;
		m.removeCallbacks(hideMessage);
		m.animate().cancel();
		m.setText(text);
		if (m.getVisibility() != View.VISIBLE) {
			m.setAlpha(0f);
			m.setVisibility(View.VISIBLE);
		}
		m.animate().alpha(1f).setDuration(150).start();
		m.postDelayed(hideMessage, 2500);
	}

	private final Runnable hideMessage = () -> {
		TextView m = message;
		if (m != null) m.animate().alpha(0f).setDuration(250)
				.withEndAction(() -> m.setVisibility(View.GONE)).start();
	};

	@Nullable
	private ValueAnimator playIconAnim;
	private boolean playLoadingShown;

	/**
	 * While loading or buffering, a spinner takes the place of the play/pause icon: the two
	 * crossfade (the spinner growing in a little), over the same time as the cover's own
	 * crossfade when the track changes, so both read as one smooth change.
	 */
	private void setPlayLoading(boolean busy) {
		if (busy == playLoadingShown) return;
		playLoadingShown = busy;
		playLoading.animate().cancel();
		if (playIconAnim != null) playIconAnim.cancel();
		if (quiet()) {
			playPause.setImageAlpha(busy ? 0 : 255);
			playLoading.setAlpha(1f);
			playLoading.setScaleX(1f);
			playLoading.setScaleY(1f);
			playLoading.setVisibility(busy ? View.VISIBLE : View.GONE);
			return;
		}

		int from = playPause.getImageAlpha();
		ValueAnimator ia = ValueAnimator.ofInt(from, busy ? 0 : 255);
		ia.setDuration(FADE_MS);
		ia.setInterpolator(new DecelerateInterpolator());
		ia.addUpdateListener(v -> playPause.setImageAlpha((int) v.getAnimatedValue()));
		ia.start();
		playIconAnim = ia;

		if (busy) {
			if (playLoading.getVisibility() != View.VISIBLE) {
				playLoading.setAlpha(0f);
				playLoading.setScaleX(0.6f);
				playLoading.setScaleY(0.6f);
				playLoading.setVisibility(View.VISIBLE);
			}
			playLoading.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(FADE_MS)
					.setInterpolator(new DecelerateInterpolator()).start();
		} else {
			playLoading.animate().alpha(0f).scaleX(0.6f).scaleY(0.6f).setDuration(FADE_MS)
					.setInterpolator(new DecelerateInterpolator())
					.withEndAction(() -> playLoading.setVisibility(View.GONE)).start();
		}
	}

	/** A button that shrinks a little while held, and springs back when let go. */
	@SuppressLint("ClickableViewAccessibility")
	private static void addPressEffect(View button) {
		button.setOnTouchListener((v, e) -> {
			switch (e.getActionMasked()) {
				case MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.88f).scaleY(0.88f).setDuration(120)
						.setInterpolator(new DecelerateInterpolator()).start();
				case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f)
						.setDuration(280).setInterpolator(new OvershootInterpolator(3f)).start();
			}
			return false; // Not consumed: the click still happens.
		});
	}

	/**
	 * Swiping the cover left or right skips to the next or previous track: the card follows the
	 * finger (tilting and fading a little), and once let go past a third of its width, or flung,
	 * it flies off that side while the track changes, then the card slides back in from the other
	 * side, where the new cover crossfades in as soon as it's loaded. A short drag springs back.
	 */
	@SuppressLint("ClickableViewAccessibility")
	private void enableArtSwipe(View card) {
		ViewConfiguration vc = ViewConfiguration.get(requireContext());
		int slop = vc.getScaledTouchSlop();
		int fling = vc.getScaledMinimumFlingVelocity() * 6;

		card.setOnTouchListener(new View.OnTouchListener() {
			private float startX;
			private float startY;
			private boolean dragging;
			// A vertical drag over the lyrics scrubs through them, see LyricsView#beginBrowse.
			private boolean scrubbing;
			private float scrubBaseY;
			@Nullable
			private VelocityTracker velocity;

			@Override
			public boolean onTouch(View v, MotionEvent e) {
				switch (e.getActionMasked()) {
					case MotionEvent.ACTION_DOWN -> {
						startX = e.getRawX();
						startY = e.getRawY();
						dragging = false;
						if (velocity != null) velocity.recycle();
						velocity = VelocityTracker.obtain();
						velocity.addMovement(e);
						return true;
					}
					case MotionEvent.ACTION_MOVE -> {
						if (velocity != null) velocity.addMovement(e);
						float dx = e.getRawX() - startX;
						float dy = e.getRawY() - startY;
						LyricsView lv = lyricsView;
						if (!dragging && !scrubbing && (lv != null) && lyricsShowing() && lv.canBrowse() &&
								(Math.abs(dy) > slop) && (Math.abs(dy) > Math.abs(dx))) {
							scrubbing = true;
							scrubBaseY = e.getRawY();
							ViewGroup p = (ViewGroup) v.getParent();
							if (p != null) p.requestDisallowInterceptTouchEvent(true);
							lv.beginBrowse();
						}
						if (scrubbing) {
							if (lv != null) lv.browseBy(e.getRawY() - scrubBaseY);
							return true;
						}
						if (!dragging) {
							if ((Math.abs(dx) < slop) || (Math.abs(dx) < Math.abs(dy))) return true;
							dragging = true;
							v.animate().cancel();
							ViewGroup p = (ViewGroup) v.getParent();
							if (p != null) p.requestDisallowInterceptTouchEvent(true);
						}
						// Toward a song that isn't there (first / last of the list, Repeat off): the cover
						// only gives a little, like the end of a list, and springs back on release.
						boolean can = canSwipeTrack(dx < 0);
						dragArt(v, can ? dx : dx * 0.2f);
						showPeek(v, can ? ((dx < 0) ? 1 : -1) : 0);
						return true;
					}
					case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
						if (scrubbing) {
							scrubbing = false;
							float vy = 0;
							if (velocity != null) {
								velocity.addMovement(e);
								velocity.computeCurrentVelocity(1000);
								vy = velocity.getYVelocity();
								velocity.recycle();
								velocity = null;
							}
							boolean cancelled = e.getActionMasked() == MotionEvent.ACTION_CANCEL;
							if (lyricsView != null) lyricsView.endBrowse(cancelled ? 0f : vy);
							return true;
						}
						float speed = 0;
						if (velocity != null) {
							velocity.addMovement(e);
							velocity.computeCurrentVelocity(1000);
							speed = velocity.getXVelocity();
							velocity.recycle();
							velocity = null;
						}
						boolean cancel = e.getActionMasked() == MotionEvent.ACTION_CANCEL;
						if (!dragging) {
							// A tap on the cover while lyrics are on it opens them in their own card.
							if (!cancel && (Math.hypot(e.getRawX() - startX, e.getRawY() - startY) < slop)) {
								onArtTap();
							}
							return true;
						}
						dragging = false;
						float dx = v.getTranslationX();
						boolean flung = (Math.abs(speed) > fling) && (Math.signum(speed) == Math.signum(dx));
						if (!cancel && ((Math.abs(dx) > v.getWidth() / 3f) || flung) && canSwipeTrack(dx < 0)) {
							swipeTrack(v, dx < 0);
						} else {
							v.animate().translationX(0f).rotation(0f).alpha(1f).setDuration(220)
									.setInterpolator(new OvershootInterpolator(1.2f))
									.setUpdateListener(a -> updatePeek(v)).withEndAction(() -> showPeek(v, 0))
									.start();
						}
						return true;
					}
				}
				return false;
			}
		});
	}

	private void dragArt(View v, float dx) {
		float w = Math.max(1, v.getWidth());
		float f = Math.min(1f, Math.abs(dx) / w);
		v.setTranslationX(dx);
		v.setRotation(8f * dx / w);
		v.setAlpha(1f - 0.35f * f);
		updatePeek(v);
	}

	/**
	 * Card stack: while the cover is dragged, the next (dragging left) or previous song's cover waits
	 * behind it, a little smaller and dimmer, and comes forward as the cover moves away. {@code side}
	 * 1 for next, -1 for previous, 0 hides it. Only the Music queue's neighbours are known; for
	 * anything else the card behind shows the placeholder.
	 */
	private void showPeek(View v, int side) {
		View card = peekCard;
		ImageView img = peekImg;
		if ((card == null) || (img == null)) return;
		if (side == 0) {
			peekSide = 0;
			card.animate().cancel();
			card.setVisibility(View.INVISIBLE);
			card.setAlpha(0f);
			return;
		}
		if (side != peekSide) {
			peekSide = side;
			if (peekFor != shownItem) loadPeeks(shownItem);
			Bitmap bm = (side > 0) ? peekNext : peekPrev;
			if (bm != null) img.setImageBitmap(bm);
			else img.setImageDrawable(ContextCompat.getDrawable(palette, R.drawable.music_art_placeholder));
			card.setVisibility(View.VISIBLE);
		}
		updatePeek(v);
	}

	/** Follows the cover's offset: 92% and half see-through at rest, full size once it is off. */
	private void updatePeek(View v) {
		View card = peekCard;
		if ((card == null) || (peekSide == 0)) return;
		float w = Math.max(1, v.getWidth());
		float f = Math.min(1f, Math.abs(v.getTranslationX()) / w);
		float scale = 0.92f + 0.08f * f;
		card.setScaleX(scale);
		card.setScaleY(scale);
		card.setAlpha(0.55f + 0.45f * f);
	}

	/**
	 * Loads the covers of the songs before and after {@code i} in the Music queue's play order, so a
	 * swipe shows them at once. Covers come from the same cache as the queue list (YouTube thumbnails
	 * the list has shown already), so this rarely costs any data.
	 */
	private void loadPeeks(@Nullable PlayableItem i) {
		peekFor = i;
		peekPrev = peekNext = null;
		if (!(i instanceof MusicTrackItem t) || (queue == null)) return;
		List<MusicTrackItem> order = queue.getPlayOrder();
		int n = order.size();
		int idx = order.indexOf(t);
		if ((idx < 0) || (n < 2)) return;
		MusicTrackItem prev = order.get(Math.floorMod(idx - 1, n));
		MusicTrackItem next = order.get(Math.floorMod(idx + 1, n));
		peekArt(prev).main().onSuccess(bm -> {
			if (peekFor != i) return;
			peekPrev = bm;
			if ((peekSide < 0) && (bm != null) && (peekImg != null)) peekImg.setImageBitmap(CoverHide.apply(bm));
		});
		peekArt(next).main().onSuccess(bm -> {
			if (peekFor != i) return;
			peekNext = bm;
			if ((peekSide > 0) && (bm != null) && (peekImg != null)) peekImg.setImageBitmap(CoverHide.apply(bm));
		});
	}

	private FutureSupplier<Bitmap> peekArt(MusicTrackItem t) {
		MediaLib lib = getActivityDelegate().getLib();
		boolean yt = isYoutube(t);
		String u = t.getArtUri();
		FutureSupplier<Bitmap> f = (u != null) ? lib.getBitmap(u) : t.getIconUri().main()
				.then(uri -> (uri == null) ? me.aap.utils.async.Completed.<Bitmap>completedNull() : lib.getBitmap(uri.toString()));
		return f.map(bm -> yt ? cropLetterbox(bm) : bm);
	}

	/**
	 * Whether a swipe can skip to the next ({@code next}) or previous song: something plays, and it isn't
	 * the last / first of its list with Repeat off (see MediaSessionCallback#isAtListEdge).
	 */
	private boolean canSwipeTrack(boolean next) {
		MediaSessionCallback cb = getActivityDelegate().getMediaSessionCallback();
		if (cb.getCurrentItem() == null) return false;
		return next ? !cb.isAtListEnd() : !cb.isAtListStart();
	}

	private void swipeTrack(View v, boolean next) {
		float w = Math.max(v.getWidth(), 1);
		float out = next ? -w * 1.2f : w * 1.2f;
		v.animate().translationX(out).rotation(next ? -12f : 12f).alpha(0f).setDuration(170)
				.setInterpolator(new DecelerateInterpolator())
				.setUpdateListener(a -> updatePeek(v)).withEndAction(() -> {
					if (getView() == null) return;
					MediaSessionCallback cb = getActivityDelegate().getMediaSessionCallback();
					Bitmap peek = next ? peekNext : peekPrev;
					// Straight to the other track: unlike the Previous button, a swipe back never just
					// restarts the current one.
					if (next) cb.onSkipToNext();
					else cb.skipToPreviousTrack();
					if (peekSide != 0) {
						// The card behind becomes the cover: the cover takes its picture and place at
						// once, the real one crossfades in when loaded (setArt).
						if (peek != null) {
							art.setImageDrawable(new BitmapDrawable(getResources(), CoverHide.apply(peek)));
							shownArt = null;
						}
						v.setTranslationX(0f);
						v.setRotation(0f);
						v.setAlpha(1f);
						showPeek(v, 0);
						return;
					}
					v.setTranslationX(-out * 0.6f);
					v.setRotation(next ? 6f : -6f);
					v.animate().translationX(0f).rotation(0f).alpha(1f).setDuration(320)
							.setInterpolator(new OvershootInterpolator(0.9f)).setUpdateListener(null).start();
				}).start();
	}

	/** Previous / Next dimmed on the queue's first / last song with Repeat off (see MediaSessionCallback#isAtListEdge). */
	private void updateSkipButtons() {
		View v = getView();
		if (v == null) return;
		MediaSessionCallback cb = getActivityDelegate().getMediaSessionCallback();
		View prev = v.findViewById(R.id.music_prev);
		View next = v.findViewById(R.id.music_next);
		if (prev != null) FermataServiceUiBinder.setSkipAvailable(prev, cb.isPreviousAvailable());
		if (next != null) FermataServiceUiBinder.setSkipAvailable(next, !cb.isAtListEnd());
	}

	private void updateModes() {
		updateSkipButtons();
		BrowsableItemPrefs p = getModePrefs();
		PlayableItem i = modeItem();
		int accent = ContextCompat.getColor(requireContext(), R.color.music_accent);
		int dim = paletteColor(R.attr.musicIconSecondary);

		if (p == null) {
			shuffle.setImageTintList(ColorStateList.valueOf(dim));
			repeat.setImageResource(R.drawable.repeat);
			repeat.setImageTintList(ColorStateList.valueOf(dim));
			return;
		}

		boolean shuffleOn = p.getShufflePref();
		shuffle.setImageResource(shuffleOn ? R.drawable.shuffle_filled : R.drawable.shuffle);
		shuffle.setImageTintList(ColorStateList.valueOf(shuffleOn ? accent : dim));
		// The queue is listed in play order: shuffled or not, whoever turned it (this tab, Android
		// Auto, the notification), it's shown the way it'll now play.
		if ((shownShuffle != null) && (shownShuffle != shuffleOn)) {
			adapter.reload();
			scrollToCurrent();
		}
		shownShuffle = shuffleOn;

		boolean one = (i != null) && i.getId().equals(p.getRepeatItemPref());
		boolean all = p.getRepeatPref();
		repeat.setImageResource(one ? R.drawable.repeat_one :
				(all ? R.drawable.repeat_filled : R.drawable.repeat));
		repeat.setImageTintList(ColorStateList.valueOf((one || all) ? accent : dim));
		repeat.setContentDescription(getString(one ? R.string.music_repeat_one :
				(all ? R.string.music_repeat_all : R.string.music_repeat_off)));
	}

	/** Shuffle/Repeat live on the playing item's container -- the music queue, or its folder. */
	@Nullable
	private BrowsableItemPrefs getModePrefs() {
		PlayableItem i = modeItem();
		if (i != null) return i.getParent().getPrefs();
		return (queue != null) ? queue.getPrefs() : null;
	}

	private void setDuration(long ms) {
		int sec = (int) (ms / 1000);
		if (seek.getMax() != sec) seek.setMax(sec);
		setText(duration, time(sec));
	}

	// Setting a TextView's text, even the same text, restarts the title's marquee (its own, or via
	// the relayout); these only touch it when the text actually changes.
	private void setTitle(CharSequence text) {
		if (android.text.TextUtils.equals(title.getText(), text)) return;
		title.setText(text);
		onTitleScrollStarted(); // A new text scrolls again from the start, if it's too long.
	}

	/** How many times a long title scrolls before it stops (tap it to scroll again). */
	private static final int TITLE_SCROLLS = 3;
	// TextView's own marquee timing: a pause before each pass, then this speed.
	private static final long MARQUEE_PAUSE_MS = 1200;
	private static final float MARQUEE_DP_PER_SECOND = 30;
	private final Runnable titleScrollEnded = () -> setLowRefreshRate(false);
	private boolean lowRefreshRate;

	/**
	 * The title (maybe) starts scrolling: for as long as it does, the window asks for 60 Hz, so the
	 * screen doesn't run at its top rate for a line of moving text (any moving thing keeps it there).
	 * Back to no preference when the scrolling is over, or this tab hides, so the screen can drop
	 * lower than 60 Hz again once nothing moves.
	 */
	private void onTitleScrollStarted() {
		TextView t = title;
		if (t == null) return;
		t.removeCallbacks(titleScrollEnded);
		// After the layout, which the new text may need, so the widths are right.
		t.post(() -> {
			long ms = titleScrollMs();
			if (ms <= 0) {
				setLowRefreshRate(false);
				return;
			}
			setLowRefreshRate(true);
			t.postDelayed(titleScrollEnded, ms);
		});
	}

	/** How long the title scrolls, 0 if it fits (no scrolling at all). */
	private long titleScrollMs() {
		TextView t = title;
		if ((t == null) || (getView() == null) || isHidden() || !t.isSelected() || (t.getLayout() == null)) {
			return 0;
		}
		int textWidth = t.getWidth() - t.getCompoundPaddingLeft() - t.getCompoundPaddingRight();
		float lineWidth = t.getLayout().getLineWidth(0);
		if ((textWidth <= 0) || (lineWidth <= textWidth)) return 0;
		// Each pass scrolls the text and the gap after it (a third of the width) out of view.
		float px = lineWidth + textWidth / 3f;
		float pxPerSec = MARQUEE_DP_PER_SECOND * getResources().getDisplayMetrics().density;
		long pass = MARQUEE_PAUSE_MS + (long) (px * 1000 / pxPerSec);
		return TITLE_SCROLLS * pass + 500;
	}

	private void setLowRefreshRate(boolean low) {
		if (low == lowRefreshRate) return;
		android.app.Activity act = getActivity();
		if (low && ((act == null) || getActivityDelegate().isCarActivity())) return;
		lowRefreshRate = low;
		if (act == null) return;
		android.view.Window w = act.getWindow();
		android.view.WindowManager.LayoutParams lp = w.getAttributes();
		// Back to the system's choice, or the 60 Hz that power saver holds the phone's screen to.
		lp.preferredRefreshRate = low ? 60f : me.aap.fermata.addon.power.PowerSaver.get().preferredRefreshRate();
		w.setAttributes(lp);
	}

	private static void setText(TextView v, CharSequence text) {
		if (!android.text.TextUtils.equals(v.getText(), text)) v.setText(text);
	}

	private void startProgress() {
		if (progressRunning) return;
		progressRunning = true;
		updateProgress();
	}

	private void stopProgress() {
		progressRunning = false;
		if (seek != null) seek.removeCallbacks(progressTask);
	}

	private void updateProgress() {
		if (!progressRunning || (getView() == null)) return;
		MediaSessionCallback cb = getActivityDelegate().getMediaSessionCallback();
		MediaEngine eng = cb.getEngine();

		if ((eng == null) || (eng.getSource() == null) || !cb.isPlaying()) {
			progressRunning = false;
			return;
		}

		// The app in the background: nothing to draw, the position isn't asked for (a script run in
		// YouTube's page every time). Looked at again shortly, so it's right as soon as it's back.
		if (seek.getWindowVisibility() != View.VISIBLE) {
			seek.postDelayed(progressTask, 1000);
			return;
		}

		FutureSupplier<Long> pos = eng.getPosition();
		eng.getDuration().and(pos).main().onSuccess(h -> {
			if (getView() == null) return;
			if (h.value1 > 0) setDuration(h.value1);
			if (!seeking) {
				int sec = (int) (h.value2 / 1000);
				seek.setProgress(sec);
				setText(position, time(sec));
			}
		});
		seek.postDelayed(progressTask, PROGRESS_INTERVAL);
	}

	private static String time(int seconds) {
		StringBuilder sb = new StringBuilder(8);
		TextUtils.timeToString(sb, Math.max(0, seconds));
		return sb.toString();
	}

	private boolean queueIsEmpty() {
		return (queue == null) || queue.isEmpty();
	}

	// ---------------------------------------------------------------------------------------------
	// Actions
	// ---------------------------------------------------------------------------------------------

	private void onPlayPause() {
		MainActivityDelegate a = getActivityDelegate();
		MediaSessionCallback cb = a.getMediaSessionCallback();

		if (cb.getCurrentItem() != null) {
			if (cb.isPlaying()) cb.onPause();
			else cb.onPlay();
			return;
		}

		// What was playing when the app last ran, if it wasn't a queue track (a local video, say):
		// play that, as music, from where it was left -- rather than nothing at all.
		PlayableItem last = cb.getResumeItem();
		if ((last != null) && !(last instanceof MusicTrackItem) && !last.isExternal()) {
			MusicPlayer.playAsMusic(a, last, cb.getResumePosition());
			return;
		}

		if (queueIsEmpty()) {
			showQueue(true);
			return;
		}

		MusicTrackItem t = queue.getSavedCurrent();
		if (t != null) {
			MusicPlayer.playTrack(a, t, queue.getSavedPosition());
		} else {
			t = queue.getTrack(0);
			if (t != null) MusicPlayer.playTrack(a, t, 0);
		}
	}

	private void onPrev() {
		MediaSessionCallback cb = getActivityDelegate().getMediaSessionCallback();
		MediaEngine eng = cb.getEngine();
		if ((eng == null) || (eng.getSource() == null)) {
			skipFromSavedQueue(false);
			return;
		}
		// Back to the start of the song first, unless it's only just begun or the setting is off.
		cb.onSkipToPrevious();
	}

	private void onNext() {
		MediaSessionCallback cb = getActivityDelegate().getMediaSessionCallback();
		if (cb.getCurrentItem() != null) cb.onSkipToNext();
		else skipFromSavedQueue(true);
	}

	/**
	 * Next/previous right after the app started: nothing is loaded in a player yet, only the queue's
	 * saved track is shown, so the session has nothing to skip from. Starts the neighbouring track in
	 * the queue's play order instead (wrapping around), like play does for the saved one.
	 */
	private void skipFromSavedQueue(boolean next) {
		if (queueIsEmpty()) return;
		List<MusicTrackItem> order = queue.getPlayOrder();
		int n = order.size();
		if (n == 0) return;
		MusicTrackItem cur = queue.getSavedCurrent();
		int idx = (cur == null) ? -1 : order.indexOf(cur);
		int target = (idx < 0) ? (next ? 0 : n - 1) : Math.floorMod(idx + (next ? 1 : -1), n);
		DiagnosticLog.log(LogCat.MUSIC, "skip from saved queue", "next=" + next, "from=" + cur, "to=" + order.get(target));
		MusicPlayer.playTrack(getActivityDelegate(), order.get(target), 0);
	}

	private void onShuffle() {
		MediaSessionCallback cb = getActivityDelegate().getMediaSessionCallback();
		BrowsableItemPrefs p = getModePrefs();
		if (p == null) return;
		boolean enable = !p.getShufflePref();
		// Through the session when it's the session's own item, so its shuffle state follows;
		// a YouTube queue track isn't (the session's item is the YouTube player's own).
		PlayableItem i = modeItem();
		if ((i != null) && (i == cb.getCurrentItem())) {
			cb.onSetShuffleMode(enable ? SHUFFLE_MODE_ALL : SHUFFLE_MODE_NONE);
		} else {
			p.setShufflePref(enable);
		}
		updateModes();
	}

	/** Cycles off, repeat the whole queue/folder, repeat the current song. */
	private void onRepeat() {
		MediaSessionCallback cb = getActivityDelegate().getMediaSessionCallback();
		PlayableItem i = modeItem();
		BrowsableItemPrefs p = getModePrefs();
		if (p == null) return;
		boolean one = (i != null) && i.getId().equals(p.getRepeatItemPref());
		boolean all = p.getRepeatPref();
		int mode;

		if (one) mode = REPEAT_MODE_NONE;
		else if (all) mode = (i != null) ? REPEAT_MODE_ONE : REPEAT_MODE_NONE;
		else mode = REPEAT_MODE_ALL;

		if ((i != null) && (i == cb.getCurrentItem())) {
			cb.onSetRepeatMode(mode);
		} else {
			p.setRepeatItemPref(((i != null) && (mode == REPEAT_MODE_ONE)) ? i.getId() : null);
			p.setRepeatPref(mode == REPEAT_MODE_ALL);
		}

		updateModes();
		showMessage(getString((mode == REPEAT_MODE_ONE) ? R.string.music_repeat_one :
				(mode == REPEAT_MODE_ALL) ? R.string.music_repeat_all : R.string.music_repeat_off));
	}

	@Override
	public boolean onBackPressed() {
		if (lyricsExpanded) {
			setLyricsExpanded(false, true);
			return true;
		}
		return AllInOneMenu.dismissOpen() || super.onBackPressed();
	}

	/**
	 * Puts Effects, Favorite, Playlist and Timer on the row of chips, in that order, as many as the
	 * row has the width for next to the chips that are always there (Queue, Video / Play as music,
	 * the more button) -- a wide screen, a tablet or the car shows them all, a narrow phone none.
	 * What doesn't fit is reached through the more button as before. Re-decided on every layout, so a
	 * long timer countdown or the Video chip appearing makes room again.
	 */
	private void updateEffectsChip(ViewGroup row, boolean animate) {
		TextView[] optional = {effectsButton, favoriteChip, playlistChip, timerChip, lyricsChip};
		if ((effectsButton == null) || (timerChip == null) || (lyricsChip == null) ||
				(row.getWidth() <= 0)) return;
		float density = getResources().getDisplayMetrics().density;
		int avail = row.getWidth() - row.getPaddingLeft() - row.getPaddingRight() -
				Math.round(24 * density);
		int used = 0;
		for (int i = 0; i < row.getChildCount(); i++) {
			View c = row.getChildAt(i);
			if (isOptionalChip(c, optional) || (c == moreButton) || (c.getVisibility() == View.GONE)) {
				continue;
			}
			// Worked out from the text, not measured: right even before the row is laid out again,
			// so a Video chip just shown or renamed is counted at its new width in the same frame.
			used += (c instanceof TextView t) ? chipWidth(t) : outerWidth(c);
		}
		// The widths the chips would have, worked out from their text and icon: measuring the views
		// themselves from here would leave them with sizes the row never asked for.
		int[] need = new int[optional.length];
		int all = 0;
		for (int i = 0; i < optional.length; i++) {
			need[i] = chipWidth(optional[i]);
			all += need[i];
		}

		// Everything fits without the more button: no need for it. Otherwise as many as fit beside it.
		boolean allFit = used + all <= avail;
		if (!allFit) used += chipWidth(moreButton);
		boolean[] show = new boolean[optional.length];
		for (int i = 0; i < optional.length; i++) {
			show[i] = allFit || (used + need[i] <= avail);
			if (show[i] && !allFit) used += need[i];
		}

		boolean changed = false;
		for (int i = 0; i < optional.length; i++) {
			int vis = show[i] ? View.VISIBLE : View.GONE;
			if (optional[i].getVisibility() != vis) {
				optional[i].setVisibility(vis);
				changed = true;
				// Back on the row along with a Video chip change: it fades in where it lands.
				if (show[i] && animate) fadeInChip(optional[i]);
			}
			// Never left see-through by an animation cut short: a shown chip is a seen chip.
			if (show[i]) resetChip(optional[i]);
		}
		int moreVis = allFit ? View.GONE : View.VISIBLE;
		if (moreButton.getVisibility() != moreVis) {
			moreButton.setVisibility(moreVis);
			changed = true;
		}
		if (!allFit) resetChip(moreButton);
		// The row itself is laid out again for it, whatever else is pending.
		if (changed) row.requestLayout();
		refreshFavoriteChip();
	}


	/** What a chip's width is (or would be): its text, icon, padding and margins. */
	private static int chipWidth(TextView t) {
		int w = Math.round(t.getPaint().measureText(t.getText().toString())) + t.getPaddingStart() +
				t.getPaddingEnd();
		Drawable[] d = t.getCompoundDrawablesRelative();
		if (d[0] != null) {
			w += d[0].getIntrinsicWidth();
			if (t.getText().length() > 0) w += t.getCompoundDrawablePadding();
		}
		ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) t.getLayoutParams();
		return w + lp.leftMargin + lp.rightMargin;
	}

	private static int outerWidth(View c) {
		ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) c.getLayoutParams();
		return c.getMeasuredWidth() + lp.leftMargin + lp.rightMargin;
	}

	private static boolean isOptionalChip(View c, TextView[] optional) {
		for (TextView t : optional) {
			if (t == c) return true;
		}
		return false;
	}

	/** The Favorite chip's heart: filled when what's playing already is a favorite. */
	private void refreshFavoriteChip() {
		if ((favoriteChip == null) || (favoriteChip.getVisibility() != View.VISIBLE)) return;
		boolean fav = me.aap.fermata.action.Action.isCurrentFavorite(getActivityDelegate());
		// Only on a change: setting the icon lays the chip out again, and this runs after every layout
		// of the chips row (see updateEffectsChip()), so setting it every time relaid the row out every
		// frame, nonstop while this tab showed, playing or not (a big battery drain).
		Boolean was = (Boolean) favoriteChip.getTag(R.id.music_favorite_button);
		if ((was != null) && (was == fav)) return;
		favoriteChip.setTag(R.id.music_favorite_button, fav);
		favoriteChip.setCompoundDrawablesRelativeWithIntrinsicBounds(
				fav ? R.drawable.favorite_filled : R.drawable.favorite, 0, 0, 0);
	}

	private void onFavoriteTap() {
		MainActivityDelegate a = getActivityDelegate();
		// Nothing playing: said over the cover, like the Effects tile does.
		if (me.aap.fermata.action.Action.getFavoritableItem(a) == null) {
			showMessage(getString(R.string.favorites_nothing_playing));
		} else {
			me.aap.fermata.action.Action.toggleCurrentFavorite(a);
		}
	}

	// ---------------------------------------------------------------------------------------------
	// Lyrics

	/**
	 * The lyrics over the cover: a dark veil so the lines read on any picture, and the lines on it.
	 * It takes no touches itself (the cover's swipe and tap see them), and is only there while the
	 * Lyrics chip is on. Under the cover's loading dim and message.
	 */
	private void addLyricsOverlay(MainActivityDelegate a, ViewGroup artCard) {
		FrameLayout overlay = new FrameLayout(requireContext());
		LyricsView lv = new LyricsView(requireContext(), a, 0xFFFFFFFF, 0xFFFFFFFF, true);
		lv.setInteractive(false);
		lv.setShowStatus(false);
		lyricsView = lv;
		overlay.addView(lv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.MATCH_PARENT));
		overlay.setVisibility(View.GONE);
		overlay.setAlpha(0f);
		artCard.addView(overlay, 1, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.MATCH_PARENT));
		lyricsOverlay = overlay;
		a.getPrefs().addBroadcastListener(lyricsPrefs);
		applyLyricsVeil();
		updateLyrics(false);
	}

	/**
	 * The lyrics page: the lines at full size on a dark glass panel over the blurred cover, filling
	 * the whole cover area. Hidden until a tap on the lyrics over the cover (or the Lyrics chip held)
	 * opens it, see {@link #setLyricsExpanded}. Lines are tapped to jump to, a vertical drag scrubs.
	 */
	private void addLyricsPage(MainActivityDelegate a, ViewGroup holder) {
		Context ctx = requireContext();
		float dp = ctx.getResources().getDisplayMetrics().density;
		FrameLayout page = new FrameLayout(ctx);
		page.setClickable(true);
		page.setElevation(24 * dp);
		page.setVisibility(View.GONE);
		page.setAlpha(0f);

		LyricsView lv = new LyricsView(ctx, a, 0xFFFFFFFF, 0xFFFFFFFF, true);
		lv.setLineListener(i -> me.aap.fermata.ytcaptions.CaptionsHub.lyrics().seekTo(i));
		// A failed load is tried again with a tap.
		lv.setOnClickListener(v -> {
			if (me.aap.fermata.ytcaptions.CaptionsHub.lyrics().getState() ==
					me.aap.fermata.ytcaptions.CaptionsHub.State.FAILED) {
				me.aap.fermata.ytcaptions.CaptionsHub.lyrics().invalidate();
			}
		});
		FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.MATCH_PARENT);
		llp.topMargin = Math.round(56 * dp);
		page.addView(lv, llp);

		android.widget.LinearLayout header = new android.widget.LinearLayout(ctx);
		header.setOrientation(android.widget.LinearLayout.HORIZONTAL);
		header.setGravity(Gravity.CENTER_VERTICAL);
		header.setPadding(Math.round(18 * dp), Math.round(6 * dp), Math.round(8 * dp), 0);
		ImageView icon = new ImageView(ctx);
		icon.setImageResource(R.drawable.lyrics);
		icon.setImageTintList(ColorStateList.valueOf(0xE6FFFFFF));
		header.addView(icon, new android.widget.LinearLayout.LayoutParams(Math.round(22 * dp),
				Math.round(22 * dp)));
		android.widget.LinearLayout names = new android.widget.LinearLayout(ctx);
		names.setOrientation(android.widget.LinearLayout.VERTICAL);
		TextView name = new TextView(ctx);
		name.setText(R.string.lyrics);
		name.setTextColor(0xFFFFFFFF);
		name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
		name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
		names.addView(name);
		TextView hint = new TextView(ctx);
		hint.setText(R.string.lyrics_page_hint);
		hint.setTextColor(0x99FFFFFF);
		hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
		hint.setSingleLine(true);
		names.addView(hint);
		android.widget.LinearLayout.LayoutParams nlp = new android.widget.LinearLayout.LayoutParams(0,
				ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
		nlp.setMarginStart(Math.round(10 * dp));
		header.addView(names, nlp);
		hint.setText(me.aap.fermata.ui.view.CaptionLang.current(ctx));
		ImageView langBtn = new ImageView(ctx);
		langBtn.setImageResource(R.drawable.captions);
		langBtn.setImageTintList(ColorStateList.valueOf(0xFFFFFFFF));
		langBtn.setScaleType(ImageView.ScaleType.CENTER);
		langBtn.setBackground(new android.graphics.drawable.RippleDrawable(
				ColorStateList.valueOf(0x55FFFFFF), null, null));
		langBtn.setClickable(true);
		langBtn.setFocusable(true);
		langBtn.setContentDescription(getString(R.string.captions_language_button));
		langBtn.setOnClickListener(v -> me.aap.fermata.ui.view.CaptionLang.showMenu(a,
				() -> hint.postDelayed(() -> hint.setText(me.aap.fermata.ui.view.CaptionLang.current(ctx)), 1500)));
		header.addView(langBtn, new android.widget.LinearLayout.LayoutParams(Math.round(40 * dp),
				Math.round(40 * dp)));
		ImageView close = new ImageView(ctx);
		close.setImageResource(R.drawable.close_small);
		close.setImageTintList(ColorStateList.valueOf(0xFFFFFFFF));
		close.setScaleType(ImageView.ScaleType.CENTER);
		android.graphics.drawable.GradientDrawable closeBg = new android.graphics.drawable.GradientDrawable();
		closeBg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
		closeBg.setColor(0x33FFFFFF);
		close.setBackground(new android.graphics.drawable.RippleDrawable(
				ColorStateList.valueOf(0x55FFFFFF), closeBg, null));
		close.setClickable(true);
		close.setFocusable(true);
		close.setContentDescription(getString(R.string.lyrics_page_close));
		close.setOnClickListener(v -> setLyricsExpanded(false, true));
		header.addView(close, new android.widget.LinearLayout.LayoutParams(Math.round(40 * dp),
				Math.round(40 * dp)));
		page.addView(header, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
				Math.round(52 * dp)));

		androidx.constraintlayout.widget.ConstraintLayout.LayoutParams lp =
				new androidx.constraintlayout.widget.ConstraintLayout.LayoutParams(0, 0);
		lp.topToTop = lp.bottomToBottom = lp.startToStart = lp.endToEnd =
				androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID;
		holder.addView(page, lp);
		lyricsPage = page;
		applyLyricsVeil();
	}

	/**
	 * Opens or closes the lyrics page over the cover: it fades and rises in while the cover fades
	 * out behind it, and the same the other way round. The cover's own lyrics step aside while the
	 * page is open (see {@link #updateLyrics}).
	 */
	private void setLyricsExpanded(boolean expand, boolean animate) {
		FrameLayout p = lyricsPage;
		View root = getView();
		if ((p == null) || (root == null) || (expand == lyricsExpanded)) return;
		if (expand && (me.aap.fermata.ytcaptions.CaptionsHub.lyrics().getState() !=
				me.aap.fermata.ytcaptions.CaptionsHub.State.READY)) {
			return;
		}
		lyricsExpanded = expand;
		lyricsExpandWhenReady = false;
		View card = root.findViewById(R.id.music_art_card);
		float dp = getResources().getDisplayMetrics().density;
		p.animate().cancel();
		if (card != null) card.animate().cancel();

		if (expand) {
			p.setVisibility(View.VISIBLE);
			if (animate) {
				p.setAlpha(0f);
				p.setScaleX(0.94f);
				p.setScaleY(0.94f);
				p.setTranslationY(16 * dp);
				p.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(320)
						.setInterpolator(new DecelerateInterpolator(1.6f)).start();
				if (card != null) card.animate().alpha(0f).setDuration(220).start();
			} else {
				p.setAlpha(1f);
				p.setScaleX(1f);
				p.setScaleY(1f);
				p.setTranslationY(0f);
				if (card != null) card.setAlpha(0f);
			}
			updateLyrics(false);
			return;
		}

		updateLyrics(animate);
		if (animate) {
			p.animate().alpha(0f).scaleX(0.96f).scaleY(0.96f).translationY(10 * dp).setDuration(220)
					.setInterpolator(new DecelerateInterpolator()).withEndAction(() -> {
						if (!lyricsExpanded) p.setVisibility(View.GONE);
					}).start();
			if (card != null) card.animate().alpha(1f).setDuration(280).start();
		} else {
			p.setAlpha(0f);
			p.setVisibility(View.GONE);
			if (card != null) card.setAlpha(1f);
		}
	}

	/** How dark the veil under the lyrics is (Settings > Lyrics). */
	private void applyLyricsVeil() {
		int pct = Math.max(0, Math.min(90,
				getActivityDelegate().getPrefs().getIntPref(MainActivityPrefs.LYRICS_VEIL)));
		FrameLayout o = lyricsOverlay;
		if (o != null) o.setBackgroundColor(Math.round(255 * pct / 100f) << 24);
		FrameLayout p = lyricsPage;
		if (p != null) {
			// The page has no cover under it to read against, but the blurred backdrop: never less
			// than a clear veil, whatever the setting for the cover is.
			android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
			bg.setColor(Math.round(255 * Math.max(pct, 45) / 100f) << 24);
			bg.setCornerRadius(20 * getResources().getDisplayMetrics().density);
			p.setBackground(bg);
		}
	}

	/** Shows or hides the lyrics over the cover as the chip says, and the chip with it. */
	private void updateLyrics(boolean animate) {
		FrameLayout o = lyricsOverlay;
		if ((o == null) || (lyricsChip == null)) return;
		// No captions for what plays (or not a YouTube video): no veil and no text over the cover, and
		// the chip looks disabled, as the All in One tile and the floating button do.
		boolean unavailable = lyricsUnavailable();
		boolean want = getActivityDelegate().getPrefs().getBooleanPref(MainActivityPrefs.LYRICS_ON);
		boolean on = want && !unavailable;
		// The cover shows the lyrics only once there are lines: not while they load, and not for a
		// track without (no message, no veil), so a track change never flashes either.
		var hubState = me.aap.fermata.ytcaptions.CaptionsHub.lyrics().getState();
		boolean ready = hubState == me.aap.fermata.ytcaptions.CaptionsHub.State.READY;
		// Dimmed until the captions are there: the chip never lights up and then dims.
		lyricsChip.setAlpha(((hubState == me.aap.fermata.ytcaptions.CaptionsHub.State.READY) ||
				(hubState == me.aap.fermata.ytcaptions.CaptionsHub.State.FAILED)) ? 1f : 0.4f);
		int color = on ? EffectsUi.accent(palette) : paletteColor(R.attr.musicTextPrimary);
		lyricsChip.setTextColor(color);
		lyricsChip.setCompoundDrawableTintList(ColorStateList.valueOf(
				on ? color : paletteColor(R.attr.musicIconPrimary)));
		o.animate().cancel();
		if (lyricsExpanded) {
			// The page covers the cover: its own lines step aside, so only one view follows the video.
			o.setAlpha(0f);
			o.setVisibility(View.GONE);
		} else if (want && ready) {
			if (o.getVisibility() != View.VISIBLE) o.setAlpha(0f);
			o.setVisibility(View.VISIBLE);
			if (animate) o.animate().alpha(1f).setDuration(260).start();
			else o.setAlpha(1f);
		} else if (want && animate && (o.getVisibility() == View.VISIBLE) && !unavailable) {
			// Waiting for the next track's lines: gone at once, the old ones aren't its.
			o.setAlpha(0f);
			o.setVisibility(View.GONE);
		} else if (!want && animate && (o.getVisibility() == View.VISIBLE)) {
			o.animate().alpha(0f).setDuration(200).withEndAction(() -> o.setVisibility(View.GONE)).start();
		} else {
			o.setAlpha(0f);
			o.setVisibility(View.GONE);
		}
	}

	private boolean lyricsUnavailable() {
		var st = me.aap.fermata.ytcaptions.CaptionsHub.lyrics().getState();
		return (st == me.aap.fermata.ytcaptions.CaptionsHub.State.IDLE) ||
				(st == me.aap.fermata.ytcaptions.CaptionsHub.State.NONE);
	}

	private boolean lyricsShowing() {
		return (lyricsOverlay != null) && (lyricsOverlay.getVisibility() == View.VISIBLE);
	}

	/**
	 * A tap on the cover (not a swipe): with lyrics on it, they open as a scrolling page in this tab
	 * (not in a card over everything, as elsewhere in the app).
	 */
	private void onArtTap() {
		if (lyricsShowing()) setLyricsExpanded(true, true);
	}

	private void onPlaylistTap() {
		MainActivityDelegate a = getActivityDelegate();
		PlayableItem pi = me.aap.fermata.action.Action.getFavoritableItem(a);
		if (pi == null) showMessage(getString(R.string.playlist_nothing_playing));
		else a.showAddToPlaylistDialog(Collections.singletonList(pi));
	}

	/**
	 * The chip's card: Effects, the sleep timer, Favorites and Playlist, or the All in One actions
	 * when it's set to follow them (Settings > Interface > All in One).
	 */
	private void onMore(boolean timer) {
		AllInOneMenu.showMusic(getActivityDelegate(), palette, (ViewGroup) requireView(), content,
				moreButton, timer, action -> {
					if (action == me.aap.fermata.action.Action.AUDIO_EFFECTS) onEffects();
					else if (action == me.aap.fermata.action.Action.FAVORITE_ADD) onFavoriteTap();
					else if (action == me.aap.fermata.action.Action.PLAYLIST_ADD) onPlaylistTap();
					else return false;
					return true;
				});
	}

	/**
	 * The more chip doubles as the sleep timer's indicator: it turns accent-colored and counts down
	 * while a timer runs (ticking once a second only for as long as one does).
	 */
	private void updateTimerChip() {
		if ((getView() == null) || (moreButton == null)) return;
		moreButton.removeCallbacks(timerChipTask);
		MediaSessionCallback cb = getActivityDelegate().getMediaSessionCallback();
		String label = "";
		int t = cb.getPlaybackTimer();

		if (cb.isPlaybackTimerWaitingForTrackEnd()) {
			label = getString(R.string.music_timer_waiting_short);
		} else if (t > 0) {
			label = time(t);
		}

		boolean active = !label.isEmpty();
		int color = active ? EffectsUi.accent(palette) :
				paletteColor(R.attr.musicIconPrimary);
		// Only on a change: it lays the button out again even when it's the same.
		int pad = active ? Math.round(6 * getResources().getDisplayMetrics().density) : 0;
		if (moreButton.getCompoundDrawablePadding() != pad) moreButton.setCompoundDrawablePadding(pad);
		fixCountdownWidth(moreButton, active ? label : null);
		setText(moreButton, label);
		moreButton.setTextColor(color);
		moreButton.setCompoundDrawableTintList(ColorStateList.valueOf(color));
		// The Timer chip, when it's out on the row, carries the countdown (the more button is gone then).
		if (timerChip != null) {
			CharSequence txt = active ? label : getString(R.string.music_timer_short);
			fixCountdownWidth(timerChip, active ? label : null);
			if (!txt.toString().contentEquals(timerChip.getText())) timerChip.setText(txt);
			timerChip.setTextColor(active ? color : paletteColor(R.attr.musicTextPrimary));
			timerChip.setCompoundDrawableTintList(ColorStateList.valueOf(color));
		}
		if (active) moreButton.postDelayed(timerChipTask, 1000);
	}

	/**
	 * While a chip counts down, its width stays fixed (sized for the widest digits), so the new text
	 * every second only redraws it: as wrap_content, each second laid the whole controls block out
	 * again, which restarted the scrolling title every second. Back to wrap_content with no countdown.
	 */
	private static void fixCountdownWidth(TextView t, @Nullable String label) {
		ViewGroup.LayoutParams lp = t.getLayoutParams();
		int w = ViewGroup.LayoutParams.WRAP_CONTENT;

		if (label != null) {
			android.text.TextPaint p = t.getPaint();
			char widest = '0';
			float max = 0;
			for (char c = '0'; c <= '9'; c++) {
				float cw = p.measureText(String.valueOf(c));
				if (cw > max) {
					max = cw;
					widest = c;
				}
			}
			w = (int) Math.ceil(p.measureText(label.replaceAll("[0-9]", String.valueOf(widest)))) +
					t.getCompoundPaddingStart() + t.getCompoundPaddingEnd();
		}

		if (lp.width == w) return;
		lp.width = w;
		t.setLayoutParams(lp);
	}

	@Override
	public void onPlaybackTimerChanged(MediaSessionCallback cb) {
		if (moreButton != null) moreButton.post(this::updateTimerChip);
	}

	private void onEffects() {
		me.aap.fermata.ui.view.SidePanels.effects(getActivityDelegate());
	}

	private void onVideo() {
		MainActivityDelegate a = getActivityDelegate();
		MusicTrackItem idle = idleVideoTrack();
		if (idle != null) MusicPlayer.watch(a, idle);
		else if (playingAsMusic() && MusicPlayer.watchBlocked(currentTrack())) return;
		else if (playingAsMusic()) {
			// Into the video through black, the same fade as leaving fullscreen.
			a.getPlaybackDelegate().fadeToBlackForVideo();
			MusicPlayer.switchToVideo(a);
		}
		else if (isPlayingVideo() && !isYoutubeEngine()) {
			MusicPlayer.showCurrentVideo(a);
		}
		else if (a.getMediaSessionCallback().getCurrentItem() != null) {
			MusicPlayer.playCurrentAsMusic(a);
		}
	}

	// ---------------------------------------------------------------------------------------------
	// Queue panel
	// ---------------------------------------------------------------------------------------------

	private void toggleQueue() {
		showQueue(queuePanel.getVisibility() != View.VISIBLE);
	}

	private void showQueue(boolean show) {
		if (queuePanel == null) return;
		boolean visible = queuePanel.getVisibility() == View.VISIBLE;
		if (show == visible) return;
		queuePanel.animate().cancel();
		showQueueDismiss(show);

		if (show) {
			adapter.reload();
			layoutQueuePanel();
			queuePanel.setVisibility(View.VISIBLE);
			queuePanel.setAlpha(0f);
			queuePanel.setTranslationY(queuePanel.getHeight() / 3f);
			queuePanel.animate().alpha(1f).translationY(0f).setDuration(250)
					.setInterpolator(new DecelerateInterpolator()).start();
			scrollToCurrent();
		} else {
			queuePanel.animate().alpha(0f).translationY(queuePanel.getHeight() / 3f).setDuration(200)
					.setInterpolator(new DecelerateInterpolator())
					.withEndAction(() -> queuePanel.setVisibility(View.GONE)).start();
		}
	}

	/** The layer behind the open queue panel: dims the player a little, and a tap on it closes. */
	private void showQueueDismiss(boolean show) {
		View v = queueDismiss;
		if (v == null) return;
		v.animate().cancel();

		if (show) {
			v.setAlpha(0f);
			v.setVisibility(View.VISIBLE);
			v.animate().alpha(1f).setDuration(250).start();
		} else {
			v.animate().alpha(0f).setDuration(200).withEndAction(() -> v.setVisibility(View.GONE))
					.start();
		}
	}

	private boolean isLandscape() {
		return getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
	}

	/** Portrait: a sheet over the bottom ~70%; landscape: a panel over the left side. */
	/**
	 * Dragging {@code handle} down moves the queue panel the way it closes: let go past a third of
	 * the way, or flung, and it closes; otherwise it springs back.
	 */
	@SuppressLint("ClickableViewAccessibility")
	private void enableQueueDrag(View handle) {
		ViewConfiguration vc = ViewConfiguration.get(requireContext());
		int slop = vc.getScaledTouchSlop();
		int fling = vc.getScaledMinimumFlingVelocity() * 4;

		handle.setOnTouchListener(new View.OnTouchListener() {
			private float start;
			private boolean dragging;
			@Nullable
			private VelocityTracker velocity;

			@Override
			public boolean onTouch(View v, MotionEvent e) {
				float p = e.getRawY();

				switch (e.getActionMasked()) {
					case MotionEvent.ACTION_DOWN -> {
						start = p;
						dragging = false;
						velocity = VelocityTracker.obtain();
						velocity.addMovement(e);
						queuePanel.animate().cancel();
						return true;
					}
					case MotionEvent.ACTION_MOVE -> {
						if (velocity != null) velocity.addMovement(e);
						// Only ever towards closing.
						float off = Math.max(0, p - start);
						if (!dragging && (off < slop)) return true;
						dragging = true;
						float size = queuePanel.getHeight();
						queuePanel.setTranslationY(off);
						if (size > 0) queuePanel.setAlpha(1f - 0.5f * off / size);
						return true;
					}
					case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
						float speed = 0;
						if (velocity != null) {
							velocity.addMovement(e);
							velocity.computeCurrentVelocity(1000);
							speed = velocity.getYVelocity();
							velocity.recycle();
							velocity = null;
						}
						if (!dragging) return false;
						dragging = false;
						float size = queuePanel.getHeight();
						float off = queuePanel.getTranslationY();
						if ((off > size / 3f) || (speed > fling)) closeQueueFromDrag(size);
						else queuePanel.animate().translationY(0f).alpha(1f).setDuration(200)
								.setInterpolator(new DecelerateInterpolator()).start();
						return true;
					}
				}
				return false;
			}
		});
	}

	/** Finishes a drag-to-close: the panel carries on down out of the screen. */
	private void closeQueueFromDrag(float size) {
		showQueueDismiss(false);
		queuePanel.animate().translationY(size).alpha(0f).setDuration(180)
				.setInterpolator(new DecelerateInterpolator()).withEndAction(() -> {
					queuePanel.setVisibility(View.GONE);
					queuePanel.setTranslationY(0f);
					queuePanel.setAlpha(1f);
				}).start();
	}

	private void layoutQueuePanel() {
		if ((queuePanel == null) || (content == null)) return;
		View root = getView();
		if (root == null) return;
		FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) queuePanel.getLayoutParams();
		int top = content.getPaddingTop();
		int bottom = content.getPaddingBottom();
		int avail = root.getHeight() - top - bottom;
		int margin = UiUtils.toIntPx(requireContext(), 8);
		int w, h, gravity, mt, mb;

		if (isLandscape()) {
			w = Math.round(root.getWidth() * 0.55f);
			h = ViewGroup.LayoutParams.MATCH_PARENT;
			gravity = Gravity.START | Gravity.TOP;
			mt = top + margin;
			mb = bottom + margin;
		} else {
			w = ViewGroup.LayoutParams.MATCH_PARENT;
			h = Math.max(0, Math.round(avail * 0.72f));
			gravity = Gravity.BOTTOM;
			mt = 0;
			mb = bottom + margin;
		}

		if ((lp.width == w) && (lp.height == h) && (lp.gravity == gravity) && (lp.topMargin == mt) &&
				(lp.bottomMargin == mb)) {
			return;
		}

		lp.width = w;
		lp.height = h;
		lp.gravity = gravity;
		lp.topMargin = mt;
		lp.bottomMargin = mb;
		queuePanel.setLayoutParams(lp);
	}

	private void scrollToCurrent() {
		MusicTrackItem cur = currentTrack();
		if ((queue == null) || (cur == null)) return;
		int idx = queue.indexInPlayOrder(cur);
		if (idx >= 0) queueList.scrollToPosition(idx);
	}

	private void updateQueueHeader(int count) {
		queueCount.setText(getResources().getQuantityString(R.plurals.music_queue_size, count, count));
		queueEmpty.setVisibility((count == 0) ? View.VISIBLE : View.GONE);
	}

	// ---------------------------------------------------------------------------------------------
	// Listeners
	// ---------------------------------------------------------------------------------------------

	@Override
	public void onPlaybackStateChanged(MediaSessionCallback cb, PlaybackStateCompat state) {
		if (getView() == null) return;
		PlayableItem cur = getDisplayItem();
		if ((cur != null) && (cur != shownItem)) {
			displayItem(cur, false);
			adapter.notifyDataSetChanged();
		}
		updatePlayState(state);
		updateModes();
		updateVideoButton(shownItem);
	}

	@Override
	public void onPlayableChanged(PlayableItem oldItem, PlayableItem newItem) {
		if (getView() == null) return;
		// The lyrics (and the chip) follow the new track at once.
		me.aap.fermata.ytcaptions.CaptionsHub.lyrics().poke();
		displayItem(getDisplayItem(), false);
		adapter.notifyDataSetChanged();
		updateModes();
	}

	@Override
	public void onPlaybackError(String message) {
		if ((getView() != null) && (message != null) && !message.isEmpty()) showMessage(message);
	}

	@Override
	public void onDurationChanged(PlayableItem i) {
		if ((getView() != null) && (i == shownItem)) i.getDuration().main().onSuccess(d -> {
			if ((d != null) && (d > 0)) setDuration(d);
		});
	}

	@Override
	public void onQueueChanged(MusicQueue q) {
		if (getView() == null) return;
		adapter.reload();
		updateSkipButtons();
		if (getActivityDelegate().getMediaSessionCallback().getCurrentItem() == null)
			displayItem(getDisplayItem(), true);
	}

	// ---------------------------------------------------------------------------------------------
	// Queue list
	// ---------------------------------------------------------------------------------------------

	private final class QueueAdapter extends RecyclerView.Adapter<QueueHolder> {
		private final List<MusicTrackItem> tracks = new ArrayList<>();

		@SuppressLint("NotifyDataSetChanged")
		void reload() {
			tracks.clear();
			if (queue != null) tracks.addAll(queue.getPlayOrder());
			notifyDataSetChanged();
			updateQueueHeader(tracks.size());
		}

		void moved(int from, int to) {
			tracks.add(to, tracks.remove(from));
			notifyItemMoved(from, to);
		}

		@NonNull
		@Override
		public QueueHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
			View v = LayoutInflater.from(parent.getContext())
					.inflate(R.layout.music_queue_item, parent, false);
			return new QueueHolder(v);
		}

		@Override
		public void onBindViewHolder(@NonNull QueueHolder h, int position) {
			h.bind(tracks.get(position));
		}

		@Override
		public int getItemCount() {
			return tracks.size();
		}
	}

	private final class QueueHolder extends RecyclerView.ViewHolder {
		final ImageView art;
		final ImageView playing;
		final TextView title;
		final TextView subtitle;
		@Nullable
		MusicTrackItem track;

		@SuppressLint("ClickableViewAccessibility")
		QueueHolder(View v) {
			super(v);
			art = v.findViewById(R.id.music_row_art);
			playing = v.findViewById(R.id.music_row_playing);
			title = v.findViewById(R.id.music_row_title);
			subtitle = v.findViewById(R.id.music_row_subtitle);
			v.setOnClickListener(x -> {
				MusicTrackItem t = track;
				if (t != null) MusicPlayer.playTrack(getActivityDelegate(), t, 0);
			});
			// Its menu, the same as on Home's queue card.
			v.setOnLongClickListener(x -> {
				MusicTrackItem t = track;
				if (t == null) return false;
				me.aap.fermata.ui.home.widget.QueueWidget.showMenu(getActivityDelegate(), t);
				return true;
			});
			v.findViewById(R.id.music_row_drag).setOnTouchListener((x, e) -> {
				if (e.getActionMasked() == MotionEvent.ACTION_DOWN) touchHelper.startDrag(this);
				return false;
			});
		}

		void bind(MusicTrackItem t) {
			track = t;
			boolean current = t.equals(currentTrack());
			title.setText(t.getName());
			title.setTextColor(current ?
					ContextCompat.getColor(requireContext(), R.color.music_accent) :
					paletteColor(R.attr.musicTextPrimary));
			String a = t.getArtistName();
			subtitle.setText((a != null) ? a : ((t.getVideoId() != null) ? "YouTube" : ""));
			playing.setVisibility(current ? View.VISIBLE : View.GONE);
			art.setImageResource(R.drawable.music_art_placeholder);

			MediaLib lib = getActivityDelegate().getLib();
			String uri = t.getArtUri();

			if (uri != null) {
				lib.getBitmap(uri, true, true).main().onSuccess(bm -> {
					if ((track == t) && (bm != null)) art.setImageBitmap(CoverHide.applyToThumb(cropLetterbox(bm)));
				});
			} else {
				t.getMediaData().main().onSuccess(md -> {
					if (track != t) return;
					Bitmap bm = md.getBitmap(METADATA_KEY_ALBUM_ART);
					if (bm != null) {
						art.setImageBitmap(CoverHide.applyToThumb(bm));
						return;
					}
					String u = md.getString(METADATA_KEY_ALBUM_ART_URI);
					if (u == null) return;
					lib.getBitmap(u, true, true).main().onSuccess(b -> {
						if ((track == t) && (b != null)) art.setImageBitmap(CoverHide.applyToThumb(b));
					});
					if (subtitle.getText().length() == 0) {
						String ar = md.getString(METADATA_KEY_ARTIST);
						if (ar != null) subtitle.setText(ar);
					}
				});
			}
		}
	}

	private final class QueueTouchCallback extends ItemTouchHelper.SimpleCallback {
		private int dragFrom = -1;
		private int dragTo = -1;

		QueueTouchCallback() {
			super(ItemTouchHelper.UP | ItemTouchHelper.DOWN,
					ItemTouchHelper.START | ItemTouchHelper.END);
		}

		@Override
		public boolean isLongPressDragEnabled() {
			// Dragging starts from the handle only -- a long press is too easy to trigger by accident
			// while scrolling in a moving car.
			return false;
		}

		@Override
		public boolean onMove(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder from,
													@NonNull RecyclerView.ViewHolder to) {
			int f = from.getAdapterPosition();
			int t = to.getAdapterPosition();
			if ((f == RecyclerView.NO_POSITION) || (t == RecyclerView.NO_POSITION)) return false;
			if (dragFrom == -1) dragFrom = f;
			dragTo = t;
			adapter.moved(f, t);
			return true;
		}

		@Override
		public void clearView(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder h) {
			super.clearView(rv, h);
			int f = dragFrom;
			int t = dragTo;
			dragFrom = dragTo = -1;
			// Committed once the drag ends, not on every intermediate step.
			if ((f != -1) && (t != -1) && (f != t) && (queue != null)) {
				queue.removeListener(MusicPlayerFragment.this);
				queue.move(f, t);
				queue.addListener(MusicPlayerFragment.this);
			}
		}

		@Override
		public void onSwiped(@NonNull RecyclerView.ViewHolder h, int direction) {
			int pos = h.getAdapterPosition();
			if ((pos == RecyclerView.NO_POSITION) || (queue == null)) return;
			queue.remove(pos);
		}
	}
}
