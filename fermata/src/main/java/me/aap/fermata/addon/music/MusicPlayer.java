package me.aap.fermata.addon.music;

import static me.aap.utils.async.Completed.completed;

import android.content.Context;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import me.aap.fermata.R;
import me.aap.fermata.media.engine.MediaEngine;
import me.aap.fermata.media.lib.MediaLib.BrowsableItem;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.pref.MediaPrefs;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.view.BodyLayout;
import me.aap.fermata.ui.view.VideoView;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.fermata.ytdl.YtDownloads;
import me.aap.fermata.ytdl.YtOffline;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.ui.UiUtils;
import me.aap.fermata.ui.fragment.MainActivityFragment;
import me.aap.utils.ui.fragment.ActivityFragment;

/**
 * Entry points into the Music tab: "Play as music" / "Add into music queue" from the library's
 * context menus, "Play as music" for whatever is playing right now (the FAB action and the video
 * control panel's Audio menu), and the switch from music back to video.
 * <p>
 * YouTube tracks play in the YouTube tab's own player, just with its video held at the lowest
 * quality while playing as music ({@link #setYoutubeAudioMode}); switching between video and
 * music there is only a quality change and a tab change, so the sound never stops. A local file
 * keeps playing on the very same engine, which just stops decoding video (see
 * {@link MediaSessionCallback#switchItem}).
 */
public final class MusicPlayer {
	private static final String TAG = "MUSIC";
	@Nullable
	private static YoutubeHooks youtube;
	private static boolean youtubeAudioMode;
	@Nullable
	private static String pendingVideoId;
	private static long pendingVideoPos;
	// See watch(): the YouTube track about to start is to be watched, not listened to.
	private static boolean watchRequested;
	// A downloaded video's picture is being watched (fullscreen), the queue carrying on through it:
	// set by "Video" and by playing downloads as videos, dropped by anything that starts a track as
	// music. Not the YouTube player's music mode ({@link #youtubeAudioMode}), which it leaves alone.
	private static volatile boolean watchingLocal;
	// How startTrack() asked for its track to be shown, for that track only: applied to the flags
	// above when that track's engine is chosen, dropped when any other track's is, so it never
	// outlives a start that did not happen (e.g. superseded by a library item).
	@Nullable
	private static volatile StartRequest startRequest;
	private static WeakReference<MainActivityDelegate> activity = new WeakReference<>(null);

	private MusicPlayer() {
	}

	/**
	 * What the Music tab needs from the YouTube addon (which the {@code fermata} module can't
	 * reference directly), registered by the addon itself.
	 */
	public interface YoutubeHooks {
		/**
		 * Starts {@code t}'s video in the YouTube tab's player (from {@link #takeVideoStartPosition}),
		 * with {@code t} as that player's queue item. False if it can't.
		 */
		boolean play(MainActivityDelegate a, MusicTrackItem t);

		/**
		 * Shows the YouTube tab with what it's playing as fullscreen video (showing the tab ends
		 * music mode, so the video gets its usual quality back).
		 */
		void showVideo(MainActivityDelegate a);

		/** What the page of {@code a} was asked to play, and may still be loading, isn't wanted any more. */
		default void giveWay(MainActivityDelegate a) {
		}

		/**
		 * Whether {@code eng} is the YouTube page of the phone while the car's screen is where things play: started there
		 * before Android Auto connected.
		 */
		default boolean isLeftOnPhone(@Nullable MediaEngine eng) {
			return false;
		}

		/** What such a page plays goes on on the car's, from where it is; false if {@code eng} isn't one. */
		default boolean moveToCar(@Nullable MediaEngine eng) {
			return false;
		}

		/** Shows the YouTube player's effects screen (its in-page equalizer); false if it can't. */
		boolean showEffects(MainActivityDelegate a);

		/** The YouTube page's effects screen as a view (for a panel), or null when there is none. */
		@Nullable
		default android.view.View createEffectsView(MainActivityDelegate a) {
			return null;
		}

		/** Whether {@code videoId} is the first of Up next. */
		default boolean isUpNext(String videoId) {
			return false;
		}

		/** It plays elsewhere: off Up next. */
		default void takeUpNext(String videoId) {
		}

		/** Makes {@code item} the YouTube player's queue item without touching what's playing. */
		void setQueueItem(PlayableItem item);

		/**
		 * Applies {@link #isYoutubeAudioMode()} to {@code eng}'s video quality, if {@code eng} is the
		 * YouTube player: the lowest while playing as music, the usual one otherwise.
		 */
		/**
		 * Music mode changed: the YouTube page's quality follows. {@code eng} is the engine playing; when it is not the
		 * page's (a downloaded file plays), the page is set for the video it loads next.
		 */
		void applyQuality(MainActivityDelegate a, @Nullable MediaEngine eng);

		/**
		 * The caption track of {@code videoId} from the YouTube page, when that is the video it has: {body (json3),
		 * language, "1" if generated}, or null. Blocks for a few seconds at most; never call it on the main thread.
		 */
		@Nullable
		default String[] pageCaptions(MainActivityDelegate a, String videoId, String lang, boolean allowGenerated) {
			return null;
		}

		/**
		 * Shows the YouTube tab's search / Up next panel over whatever is playing, without
		 * interrupting it -- {@code upNextOnly} just opens the panel, otherwise the search field gets
		 * the cursor too.
		 */
		void openSearch(MainActivityDelegate a, boolean upNextOnly);

		/**
		 * Adds the YouTube videos among {@code items} to the end of the YouTube player's Up next, if
		 * a YouTube video is what's playing. The number added, or -1 if no YouTube video is playing.
		 */
		int addToVideoQueue(MainActivityDelegate a, List<? extends PlayableItem> items);

		/**
		 * Plays {@code videoId} in the YouTube player that is playing now, in place (the way its search
		 * panel plays a result): fullscreen stays, the picture changes over. False if no YouTube video
		 * is playing, so there is nothing to switch.
		 */
		boolean playVideoInPlace(MainActivityDelegate a, String videoId, @Nullable String title);

		/**
		 * The picture the YouTube page shows now, as a JPEG at the video's own resolution; {@code done} gets null when
		 * there is none (no video, or the page refuses to hand it over). Called on the main thread.
		 */
		default void captureFrame(MainActivityDelegate a, java.util.function.Consumer<byte[]> done) {
			done.accept(null);
		}

		/**
		 * Plays {@code videoId} without leaving the screen it is asked from: swapped in the page that is
		 * playing, or loaded into the YouTube page without showing its tab (as music or as video the way
		 * the player is set). False if it can't.
		 */
		boolean playVideoQuietly(MainActivityDelegate a, String videoId, @Nullable String title);

		/**
		 * Plays the YouTube video {@code videoId} that another app sent to zrAuto (a link), as a tap on it
		 * would: the YouTube tab comes up with it fullscreen. False if it can't.
		 */
		boolean openLink(MainActivityDelegate a, String videoId);

		/** YouTube's own equalizer and effects, which its page plays through; their settings stay when nothing plays. */
		@Nullable
		me.aap.fermata.media.engine.EffectsControls effects();

		/** The past searches the YouTube search panel shows as chips, most recent first (none when turned off). */
		default List<String> searchHistory() {
			return new ArrayList<>();
		}

		/** Gets {@code videoId} ready in the YouTube page's player, if the setting is on and the page is there; what plays is not touched. */
		default void preload(MainActivityDelegate a, String videoId) {
		}

		/** Shows the channel of {@code videoId} in the YouTube tab, without stopping a video playing there. */
		default void openChannel(MainActivityDelegate a, String videoId) {
		}

		/**
		 * The radio of a video being watched: its songs replace Up next, and {@code videos}' first one plays unless it does
		 * already. How many went into Up next, -1 if no YouTube video is playing.
		 */
		default int watchRadio(MainActivityDelegate a, List<me.aap.fermata.spotify.SpotifyImportModel.Video> videos) {
			return -1;
		}

		/** Adds a radio's next songs to the end of Up next: how many fitted. */
		default int addRadioUpNext(List<me.aap.fermata.spotify.SpotifyImportModel.Video> videos) {
			return 0;
		}

		/** Forgets one past search (a long press on its chip). */
		default void removeSearchHistory(String query) {
		}

		/** Opens the YouTube tab with {@code query} searched in its search panel, over whatever is playing. */
		default void searchInPanel(MainActivityDelegate a, String query) {
		}
	}

	// ---- Without the app's screens: Android Auto's media screen, the radio ----

	/**
	 * Whether a streamed YouTube song has to be played by the app's own player: no window of the app is there, or it is out of
	 * sight and never had YouTube's page, which can't be added to it now.
	 */
	static boolean needsDirectStream() {
		if (youtube == null) return false;
		MainActivityDelegate a = playbackActivity();
		if (a == null) return true;
		return (a.getFragment(R.id.youtube_fragment) == null) && a.getSupportFragmentManager().isStateSaved();
	}

	/** {@code t} is about to play directly: as music, whatever was watched before. */
	static void startingDirect(MusicTrackItem t) {
		applyStartRequest(t);
		watchRequested = false;
		watchingLocal = false;
		setYoutubeAudioMode(true);
	}

	/** Whether a YouTube video is on screen and playing as a video (not as music, nor in the background). */
	public static boolean isWatchingYoutube(MediaSessionCallback cb) {
		MediaEngine eng = cb.getEngine();
		if ((eng == null) || (eng.getId() != MediaPrefs.MEDIA_ENG_YT) || youtubeAudioMode) return false;
		return isOnVideoScreen(playbackActivity());
	}

	private static boolean isOnVideoScreen(@Nullable MainActivityDelegate a) {
		if (a == null) return false;
		if (a.isVideoMode()) return true;
		ActivityFragment f = a.getActiveFragment();
		return (f != null) && (f.getFragmentId() == R.id.youtube_fragment);
	}

	/** Whether {@code videoId} is what plays (or is paused) now. */
	public static boolean isCurrentVideo(MediaSessionCallback cb, String videoId) {
		MediaEngine eng = cb.getEngine();
		if ((eng == null) || (eng instanceof YoutubeStartEngine)) return false;
		MusicTrackItem t = getCurrentTrack(cb);
		return videoId.equals((t != null) ? t.getVideoId() : YtDownloads.videoIdOf(eng.getFavoritableItem()));
	}

	/**
	 * Replaces the queue with {@code items} and plays it as music from {@code idx}, from anywhere: the app's window may be out
	 * of sight, or there may be none. The Music tab only comes up over a video on screen, which would be in the way. False if
	 * the Music addon is off.
	 */
	public static boolean playList(MediaSessionCallback cb, List<? extends PlayableItem> items, int idx) {
		return playList(cb, items, idx, 0);
	}

	/** The same, that song from {@code pos}; one that plays already just plays on. */
	public static boolean playList(MediaSessionCallback cb, List<? extends PlayableItem> items, int idx, long pos) {
		MusicAddon addon = MusicAddon.get();
		if ((addon == null) || items.isEmpty()) return false;
		MainActivityDelegate a = playbackActivity();
		boolean wasPlaying = cb.isPlaying();
		if (a != null) {
			boolean show = isOnVideoScreen(a) && !a.getSupportFragmentManager().isStateSaved();
			play(a, items, idx, show, pos);
		} else {
			markStarted();
			Start s = playable(items, idx);
			if (s == null) return true;
			MusicQueue q = addon.getQueue(cb.getMediaLib());
			MusicTrackItem t = q.replace(s.items, s.idx).get(s.idx);
			MediaEngine eng = cb.getEngine();
			PlayableItem cur = (eng == null) ? null : eng.getSource();
			if ((cur instanceof MusicTrackItem ct) && isSameMedia(eng, cur, t)) {
				t.takeStream(ct);
				if (!cb.switchItem(t)) startWithoutWindow(cb, t, s.pos(items, idx, pos));
			} else {
				startWithoutWindow(cb, t, s.pos(items, idx, pos));
			}
		}
		// The song that was paused was asked for again: it plays on.
		if (!wasPlaying) resumeIfPaused(cb);
		return true;
	}

	/** Plays a song of the queue, from anywhere (see {@link #playList}). */
	public static void playQueued(MediaSessionCallback cb, MusicTrackItem t) {
		markStarted();
		if (t.equals(getCurrentTrack(cb)) && (cb.getEngine() != null) && !(cb.getEngine() instanceof YoutubeStartEngine)) {
			resumeIfPaused(cb);
			return;
		}
		MainActivityDelegate a = playbackActivity();
		if (a != null) playTrack(a, t, 0);
		else startWithoutWindow(cb, t, 0);
	}

	/** Plays a song of the queue from {@code pos}: where it was left when the app was last closed. */
	public static void playQueuedFrom(MediaSessionCallback cb, MusicTrackItem t, long pos) {
		markStarted();
		MainActivityDelegate a = playbackActivity();
		if (a != null) playTrack(a, t, pos);
		else startWithoutWindow(cb, t, pos);
	}

	private static void resumeIfPaused(MediaSessionCallback cb) {
		if (cb.getPlaybackState().getState() == android.support.v4.media.session.PlaybackStateCompat.STATE_PAUSED) cb.goOn();
	}

	/** Plays {@code t} with no window of the app: from its file, or directly (see {@link #needsDirectStream}). */
	public static void startWithoutWindow(MediaSessionCallback cb, MusicTrackItem t, long pos) {
		DiagnosticLog.log(LogCat.MUSIC, "play without the app's window", "track=" + t, "id=" + t.getSourceId(), "pos=" + (pos / 1000) + 's');
		t.setStartPosition(pos);
		startRequest = new StartRequest(t, false);
		cb.playItem(t, pos);
	}

	/** See {@link YoutubeHooks#watchRadio}; -1 without the YouTube addon or a window. */
	public static int watchRadio(MediaSessionCallback cb, List<me.aap.fermata.spotify.SpotifyImportModel.Video> videos) {
		YoutubeHooks h = youtube;
		MainActivityDelegate a = playbackActivity();
		return ((h == null) || (a == null) || !isWatchingYoutube(cb)) ? -1 : h.watchRadio(a, videos);
	}

	/** See {@link YoutubeHooks#addRadioUpNext}. */
	public static int addRadioUpNext(List<me.aap.fermata.spotify.SpotifyImportModel.Video> videos) {
		YoutubeHooks h = youtube;
		return (h == null) ? 0 : h.addRadioUpNext(videos);
	}

	/** Remembers where the queue is while there is no window of the app (with one the Music addon does, see MusicAddon). */
	public static void savePosition(MediaSessionCallback cb, android.support.v4.media.session.PlaybackStateCompat state) {
		if (activity.get() != null) return;
		MusicTrackItem t = getCurrentTrack(cb);
		if (t != null) t.getParent().setCurrent(t, state.getPosition());
	}

	private record Start(List<? extends PlayableItem> items, int idx) {
		/** {@code pos} is of the song asked for ({@code want} of {@code all}): another one in its place starts at its beginning. */
		long pos(List<? extends PlayableItem> all, int want, long pos) {
			return ((want >= 0) && (want < all.size()) && (all.get(want) == items.get(idx))) ? pos : 0;
		}
	}

	/**
	 * What of {@code items} can be played now. No connection: only what is stored on the phone goes into the queue. It starts at
	 * the song asked for, or when that is not stored (a whole playlist played from its card), at the next downloaded one after
	 * it. Null, and the user told, when nothing is.
	 */
	@Nullable
	private static Start playable(List<? extends PlayableItem> items, int startIdx) {
		int want = Math.max(0, Math.min(startIdx, items.size() - 1));
		if (me.aap.fermata.util.NetworkState.isOnline()) return new Start(items, want);
		List<PlayableItem> kept = new ArrayList<>();
		PlayableItem from = null;
		for (int i = 0; i < items.size(); i++) {
			PlayableItem it = items.get(i);
			if (!me.aap.fermata.ytdl.OfflineFallback.isOffline(it)) continue;
			kept.add(it);
			if ((from == null) && (i >= want)) from = it;
		}
		if (kept.isEmpty()) {
			me.aap.fermata.util.NetworkState.toastUnavailable();
			return null;
		}
		if (from == null) from = kept.get(0);
		DiagnosticLog.log(LogCat.NETWORK, "offline: queue without undownloaded", "kept=" + kept.size(), "of=" + items.size());
		return new Start(kept, kept.indexOf(from));
	}

	public static void setYoutubeHooks(@Nullable YoutubeHooks hooks) {
		youtube = hooks;
	}

	/** Whether the YouTube addon is installed, i.e. its search / Up next can be opened. */
	public static boolean hasYoutube() {
		return youtube != null;
	}

	/** The next song is streamed: YouTube's page may get it ready while something else plays (see {@link YoutubeHooks#preload}). */
	public static void preloadYoutube(String videoId) {
		YoutubeHooks h = youtube;
		MainActivityDelegate a = playbackActivity();
		if ((h != null) && (a != null)) h.preload(a, videoId);
	}

	/** See {@link YoutubeHooks#openSearch}; a no-op without the YouTube addon. */
	public static void openYoutubeSearch(MainActivityDelegate a, boolean upNextOnly) {
		YoutubeHooks h = youtube;
		if (h != null) h.openSearch(a, upNextOnly);
	}

	/** See {@link YoutubeHooks#searchHistory}; empty without the YouTube addon. */
	public static List<String> youtubeSearchHistory() {
		YoutubeHooks h = youtube;
		return (h == null) ? new ArrayList<>() : h.searchHistory();
	}

	/** See {@link YoutubeHooks#openChannel}; a no-op without the YouTube addon. */
	public static void openYoutubeChannel(MainActivityDelegate a, String videoId) {
		YoutubeHooks h = youtube;
		if (h != null) h.openChannel(a, videoId);
	}

	/** See {@link YoutubeHooks#removeSearchHistory}; a no-op without the YouTube addon. */
	public static void removeYoutubeSearchHistory(String query) {
		YoutubeHooks h = youtube;
		if (h != null) h.removeSearchHistory(query);
	}

	/** See {@link YoutubeHooks#searchInPanel}; a no-op without the YouTube addon. */
	public static void searchYoutube(MainActivityDelegate a, String query) {
		YoutubeHooks h = youtube;
		if (h != null) h.searchInPanel(a, query);
	}

	/** See {@link YoutubeHooks#pageCaptions}; null without the YouTube addon or the app's window. */
	@Nullable
	public static String[] youtubePageCaptions(String videoId, String lang, boolean allowGenerated) {
		YoutubeHooks h = youtube;
		MainActivityDelegate a = playbackActivity();
		return ((h == null) || (a == null)) ? null : h.pageCaptions(a, videoId, lang, allowGenerated);
	}

	/** See {@link YoutubeHooks#playVideoInPlace}; false without the YouTube addon. */
	public static boolean playYoutubeInPlace(MainActivityDelegate from, String videoId,
																					 @Nullable String title) {
		YoutubeHooks h = youtube;
		return (h != null) && h.playVideoInPlace(from.getPlaybackDelegate(), videoId, title);
	}

	/** YouTube's equalizer and effects (see {@link YoutubeHooks#effects}), null without the YouTube addon. */
	@Nullable
	public static me.aap.fermata.media.engine.EffectsControls getYoutubeEffects() {
		YoutubeHooks h = youtube;
		return (h == null) ? null : h.effects();
	}

	/**
	 * Whether what {@code eng} plays has YouTube's effects: its page, and a YouTube song played from its file or directly, whose
	 * sound ExoPlayer processes with the very same settings. (Also with nothing playing.)
	 */
	public static boolean hasYoutubeEffects(@Nullable MediaEngine eng) {
		return (eng == null) || hasYoutubeEffects(eng, eng.getSource());
	}

	/** Same, for {@code i} in {@code eng}. */
	public static boolean hasYoutubeEffects(MediaEngine eng, @Nullable PlayableItem i) {
		int id = eng.getId();
		return (id == MediaPrefs.MEDIA_ENG_YT) || ((id == MediaPrefs.MEDIA_ENG_EXO) && (YtDownloads.videoIdOf(i) != null));
	}

	/** The effects that are heard in what plays: YouTube's, or Android's own; null for a player without any. */
	@Nullable
	public static me.aap.fermata.media.engine.EffectsControls effectsOf(MediaSessionCallback cb) {
		MediaEngine eng = cb.getEngine();
		if (hasYoutubeEffects(eng)) {
			me.aap.fermata.media.engine.EffectsControls yt = getYoutubeEffects();
			if ((yt != null) || (eng == null) || (eng.getId() == MediaPrefs.MEDIA_ENG_YT)) return yt;
		}
		if (!eng.supportsAudioEffects()) return null;
		try {
			return me.aap.fermata.media.engine.EffectsControls.of(cb, eng);
		} catch (RuntimeException ex) {
			return null;
		}
	}

	/** See {@link YoutubeHooks#openLink}; false without the YouTube addon. */
	public static boolean openYoutubeLink(MainActivityDelegate a, String videoId) {
		YoutubeHooks h = youtube;
		return (h != null) && h.openLink(a, videoId);
	}

	/** See {@link YoutubeHooks#playVideoQuietly}; false without the YouTube addon. */
	public static boolean playYoutubeQuietly(MainActivityDelegate from, String videoId,
																					 @Nullable String title) {
		YoutubeHooks h = youtube;
		return (h != null) && h.playVideoQuietly(from.getPlaybackDelegate(), videoId, title);
	}

	/** The YouTube page's current picture as a JPEG (see {@link YoutubeHooks#captureFrame}); null without the addon. */
	public static void youtubeFrame(MainActivityDelegate from, java.util.function.Consumer<byte[]> done) {
		YoutubeHooks h = youtube;
		if (h == null) done.accept(null);
		else h.captureFrame(from.getPlaybackDelegate(), done);
	}

	/** Shows the YouTube tab with its video fullscreen (a no-op without the YouTube addon). */
	public static void showYoutubeVideo(MainActivityDelegate from) {
		MainActivityDelegate a = from.getPlaybackDelegate(); // The car's while Android Auto is on.
		YoutubeHooks h = youtube;
		if ((h == null) || videoToCar(h, a.getMediaSessionCallback().getEngine())) return;
		h.showVideo(a);
	}

	/** The video plays in the phone's hidden page, not in the car's, which would show another one: it goes on there. */
	private static boolean videoToCar(YoutubeHooks h, @Nullable MediaEngine eng) {
		if (!h.isLeftOnPhone(eng)) return false;
		setYoutubeAudioMode(false);
		return h.moveToCar(eng);
	}

	/** {@code t}, playing in the phone's YouTube page until now, goes on in {@code a}'s (the car's). */
	public static void goOn(MainActivityDelegate a, MusicTrackItem t, long pos, boolean watch) {
		startTrack(a, t, pos, watch);
	}

	/** Where the YouTube page loader is to start {@code videoId}, see {@link #takeVideoStartPosition}. */
	public static void setVideoStartPosition(String videoId, long pos) {
		pendingVideoId = videoId;
		pendingVideoPos = pos;
	}

	/** Whether YouTube is playing as music: its video held at the lowest quality. */
	public static boolean isYoutubeAudioMode() {
		return youtubeAudioMode;
	}

	/**
	 * Whether {@code t}'s downloaded picture is to be watched: as its pending start asked, if it
	 * has one (see {@link #startRequest}), otherwise {@link #watchingLocal}.
	 */
	static boolean isWatchingLocal(MusicTrackItem t) {
		StartRequest r = startRequest;
		return ((r != null) && r.track.equals(t)) ? r.watch : watchingLocal;
	}

	private record StartRequest(MusicTrackItem track, boolean watch) {}

	/**
	 * {@code t}'s engine is being chosen: the start startTrack() asked for it takes effect now, and a
	 * request left by a start for another track is dropped.
	 */
	private static void applyStartRequest(MusicTrackItem t) {
		StartRequest r = startRequest;
		if (r == null) return;
		startRequest = null;
		if (!r.track.equals(t)) {
			DiagnosticLog.log(LogCat.MUSIC, "start request dropped", "for=" + r.track, "starting=" + t);
			return;
		}
		watchRequested = r.watch;
		watchingLocal = r.watch;
	}

	// While set (uptime ms), open() does not bring the Music tab up.
	private static long stayUntil;

	/**
	 * Settings > Home > "Switch to music when on Home": a YouTube video playing as video goes on as music (its video at the
	 * lowest quality, which saves data) without leaving Home. True when it switched.
	 */
	public static boolean switchToMusicQuietly(MainActivityDelegate a) {
		if (!isEnabled() || (getQueue(a) == null)) return false;
		MediaSessionCallback cb = a.getMediaSessionCallback();
		MediaEngine eng = cb.getEngine();
		if ((eng == null) || (eng.getId() != MediaPrefs.MEDIA_ENG_YT) || youtubeAudioMode || !cb.isPlaying()) return false;
		DiagnosticLog.log(LogCat.MUSIC, "home: video switched to music to save data");
		stayUntil = android.os.SystemClock.uptimeMillis() + 3000;
		playCurrentAsMusic(a);
		return true;
	}

	public static void setYoutubeAudioMode(boolean on) {
		if (youtubeAudioMode == on) return;
		youtubeAudioMode = on;
		DiagnosticLog.log(LogCat.MUSIC, "YouTube quality mode", "mode=" + (on ? "music (lowest video quality)" : "video"));
		MainActivityDelegate a = activity.get();
		YoutubeHooks h = youtube;
		if ((h != null) && (a != null)) h.applyQuality(a, a.getMediaSessionCallback().getEngine());
		// The Quality button and tile read the new quality as soon as the page has it.
		if (a != null) me.aap.fermata.ui.view.QualityIcon.changedSoon(a);
	}

	/**
	 * Used by the YouTube page loader: where a video started from the Music tab should start from,
	 * consumed by the first call for that video.
	 */
	public static long takeVideoStartPosition(String videoId) {
		if (!videoId.equals(pendingVideoId)) return 0;
		pendingVideoId = null;
		return pendingVideoPos;
	}

	/**
	 * Whether the YouTube queue track about to play is to be watched rather than listened to: "Video"
	 * was asked for, or YouTube is already out of music mode with its tab showing the video.
	 */
	private static boolean isWatchingVideo(@Nullable MediaEngine current) {
		if (watchRequested) return true;
		if (isShowingDownloadedVideo(current)) return true;
		if (youtubeAudioMode) return false;
		MainActivityDelegate a = playbackActivity();
		if (a == null) return false;
		ActivityFragment f = a.getActiveFragment();
		return (f != null) && (f.getFragmentId() == R.id.youtube_fragment);
	}

	/**
	 * Whether {@code item}, a YouTube song downloaded as sound only, goes on as a video, streamed: one is being watched now (or
	 * this one was asked for as a video), so the next one is watched too instead of falling back to the Music tab. Its file has
	 * no picture. With no connection, or the app out of sight (nobody watches), it plays from its file as music.
	 */
	public static boolean goesOnAsVideo(@Nullable PlayableItem item, @Nullable MediaEngine current) {
		String id = YtDownloads.videoIdOf(item);
		if ((id == null) || (youtube == null) || !YtOffline.useLocal(id) || YtDownloads.get().isVideoDownloaded(id)) return false;
		if (!me.aap.fermata.util.NetworkState.isOnline()) return false;
		MainActivityDelegate a = playbackActivity();
		if ((a == null) || a.getSupportFragmentManager().isStateSaved()) return false;
		StartRequest r = startRequest;
		if ((r != null) && r.track.equals(item)) return r.watch;
		// Tapped in the Music tab: music, whatever was watched before.
		ActivityFragment f = a.getActiveFragment();
		if ((f != null) && (f.getFragmentId() == R.id.music_addon)) return false;
		if (current == null) return false;
		return (current.getId() == MediaPrefs.MEDIA_ENG_YT) ? isWatchingVideo(current) : isShowingDownloadedVideo(current);
	}

	/**
	 * The first of Up next follows what YouTube's page plays, and it is on the phone. By itself it has no list to go on with: the
	 * Music queue was replaced by that one song. As music it joins the queue behind the song playing (true: it plays); over a video
	 * it is streamed (false: the page goes on, and takes it off Up next).
	 */
	public static boolean playUpNext(MediaSessionCallback cb, PlayableItem item) {
		YoutubeHooks h = youtube;
		String id = YtDownloads.videoIdOf(item);
		if ((h == null) || (id == null) || !h.isUpNext(id)) return false;
		MusicTrackItem t = getCurrentTrack(cb);
		boolean music = youtubeAudioMode && (t != null);
		DiagnosticLog.log(LogCat.MUSIC, "up next is downloaded", "id=" + id, "asMusic=" + music);
		if (music) {
			h.takeUpNext(id);
			playQueued(cb, t.getParent().addAfter(t, Collections.singletonList(item)).get(0));
			return true;
		}
		if (me.aap.fermata.util.NetworkState.isOnline()) YtOffline.forceStream(id);
		return false;
	}

	/** Has {@code item} streamed if it {@link #goesOnAsVideo}; true when it is. */
	public static boolean streamIfWatching(PlayableItem item, @Nullable MediaEngine current) {
		if (!goesOnAsVideo(item, current)) return false;
		String id = YtDownloads.videoIdOf(item);
		DiagnosticLog.log(LogCat.MUSIC, "goes on as video (streamed: the download is sound only)", "id=" + id);
		YtOffline.forceStream(id);
		return true;
	}

	/**
	 * The UI playback happens on: the car's while Android Auto runs the app (see
	 * {@link MainActivityDelegate#getPlaybackDelegate()}), whichever activity was created last. The
	 * phone's YouTube page silences anything it plays while the car's is the player, so a track
	 * started there never played: the loading circle stayed until the start timed out.
	 */
	@Nullable
	private static MainActivityDelegate playbackActivity() {
		MainActivityDelegate a = activity.get();
		return (a == null) ? null : a.getPlaybackDelegate();
	}

	static void activityCreated(MainActivityDelegate a) {
		activity = new WeakReference<>(a);
	}

	static void activityDestroyed(MainActivityDelegate a) {
		// Another one may still be there: the phone's after the car's, or the first of two.
		if (activity.get() == a) activity = new WeakReference<>(MainActivityDelegate.getUiDelegate());
	}

	/** {@code a} is in front, whichever was made last. */
	static void activityResumed(MainActivityDelegate a) {
		if (activity.get() != a) activity = new WeakReference<>(a);
	}

	/**
	 * The engine for a YouTube queue track: the YouTube player itself when it's already the one
	 * playing -- its prepare() moves the page to the track's video, crossfading like any other skip
	 * in its queue -- otherwise one that starts the video in it (see {@link YoutubeStartEngine}).
	 */
	static MediaEngine getYoutubeEngine(MusicTrackItem t, @Nullable MediaEngine current,
																			MediaEngine.Listener listener) {
		applyStartRequest(t);
		// Music unless the user switched to watching it (the Music tab's "Video"): then Next/Prev
		// through the queue keep showing video, at its usual quality, instead of dropping back to
		// the lowest one.
		// A downloaded video shown fullscreen counts as watching: the track after it, streamed, is a
		// video too (at its usual quality), shown in the YouTube tab.
		if (!isWatchingVideo(current)) {
			setYoutubeAudioMode(true);
		} else if (isShowingDownloadedVideo(current)) {
			// Out of the file's player and into YouTube's, at its usual quality.
			watchRequested = true;
			setYoutubeAudioMode(false);
		}
		watchingLocal = false;
		// Not a start still waiting for its video (a YoutubeStartEngine): reusing it only asked the
		// same page again, which is what left next/previous unable to get out of a start that stalled.
		if ((current != null) && (current.getId() == MediaPrefs.MEDIA_ENG_YT) &&
				!(current instanceof YoutubeStartEngine) && !t.hasStartPosition() && !isLeftOnPhone(current)) {
			DiagnosticLog.log(LogCat.MUSIC, "YouTube track on the playing YouTube player", "id=" + t.getVideoId());
			MainActivityDelegate a = playbackActivity();
			if (watchRequested && (a != null)) a.post(() -> a.showFragment(R.id.youtube_fragment));
			watchRequested = false;
			return current;
		}
		// The phone's page, with the car's to play: closed, it would go on until the other one is up.
		if (isLeftOnPhone(current)) current.yieldToLocal();
		return new YoutubeStartEngine(t, listener);
	}

	private static boolean isLeftOnPhone(@Nullable MediaEngine eng) {
		YoutubeHooks h = youtube;
		return (h != null) && (eng != null) && h.isLeftOnPhone(eng);
	}

	/** Whether {@code eng} is playing a downloaded video's file with its picture on screen. */
	private static boolean isShowingDownloadedVideo(@Nullable MediaEngine eng) {
		return (eng != null) && (eng.getId() != MediaPrefs.MEDIA_ENG_YT) &&
				(eng.getSource() instanceof MusicTrackItem t) && t.isVideo();
	}

	/**
	 * A downloaded track is about to play from its file on a non-YouTube engine: music, or -- if the
	 * player is in video mode (the YouTube tab watched, or a downloaded video shown) and the file
	 * has a picture -- video, fullscreen like the YouTube player's.
	 */
	static void startingDownloadedTrack(MusicTrackItem t, @Nullable MediaEngine current,
																			boolean hasPicture) {
		applyStartRequest(t);
		boolean requested = watchRequested;
		boolean watching = isWatchingVideo(current);
		MainActivityDelegate act = playbackActivity();
		ActivityFragment shown = (act == null) ? null : act.getActiveFragment();
		// Started from the Music tab (a track tapped there, or from a list while music mode is on): music,
		// whatever was watched before -- the fullscreen picture would come up over the tab itself.
		if (watching && !requested && (shown != null) && (shown.getFragmentId() == R.id.music_addon)) {
			watching = false;
		}
		watchRequested = false;
		watchingLocal = watching && hasPicture;
		if (watching && !hasPicture) {
			// A video was watched (YouTube's, or a downloaded one fullscreen) and this track has only
			// its sound: the Music tab, as for any track played as music. Left to itself, the watched
			// page's fullscreen just went away and the YouTube tab's page was what stayed on screen.
			boolean leave = showsVideoPage(act);
			DiagnosticLog.log(LogCat.MUSIC, "sound-only track after a watched video", "item=" + t, "toMusicTab=" + leave);
			setYoutubeAudioMode(true);
			MainActivityDelegate a = act;
			if (leave) a.post(() -> open(a));
			return;
		}
		if (!watching) {
			setYoutubeAudioMode(true);
			// Started as music: the fullscreen of a video before it is over.
			MainActivityDelegate a = act;
			BodyLayout b = (a == null) ? null : a.getBody();
			if ((b != null) && b.isVideoMode()) b.setMode(BodyLayout.Mode.FRAME);
			return;
		}
		MainActivityDelegate a = act;
		boolean showsVideo = (shown instanceof MainActivityFragment f) && f.isVideoModeSupported();
		BodyLayout b = (a == null) ? null : a.getBody();
		if (hasPicture && (b != null) && !b.isVideoMode()) {
			// From a tab that cannot show video (YouTube's, left a moment ago): through the Downloads tab,
			// as YtOffline#tryPlayLocal does, or the file would play with no picture on a page behind.
			if (!showsVideo) {
				a.fadeToBlackForLocalVideo();
				a.showFragment(R.id.downloads_addon);
			}
			b.setMode(BodyLayout.Mode.VIDEO);
		}
	}

	/**
	 * "Audio effects" while a downloaded YouTube video plays from its file: the YouTube equalizer's
	 * own screen, not Android's -- the same settings, which the native player applies to the file's
	 * sound (see FxDsp). False for anything else, and the usual effects screen opens.
	 */
	public static boolean showDownloadedEffects(MainActivityDelegate a) {
		YoutubeHooks h = youtube;
		MediaEngine eng = a.getMediaSessionCallback().getEngine();
		if ((h == null) || (eng == null) || (eng.getId() == MediaPrefs.MEDIA_ENG_YT)) return false;
		if (!YtOffline.isDownloadedYoutube(eng.getSource())) return false;
		me.aap.fermata.ui.view.SidePanels.effects(a);
		return true;
	}

	/** The YouTube page's own effects screen as a view, null when the YouTube addon is not there. */
	@Nullable
	public static android.view.View youtubeEffectsView(MainActivityDelegate a) {
		YoutubeHooks h = youtube;
		return (h == null) ? null : h.createEffectsView(a);
	}

	/** Called by {@link YoutubeStartEngine#showOwnAudioEffects}. */
	static boolean showYoutubeEffects() {
		MainActivityDelegate a = activity.get();
		if (a == null) return false;
		me.aap.fermata.ui.view.SidePanels.effects(a);
		return true;
	}

	/** Called by {@link YoutubeStartEngine#yieldToLocal}. */
	static void youtubeGivesWay() {
		YoutubeHooks h = youtube;
		MainActivityDelegate a = playbackActivity();
		if ((h != null) && (a != null)) h.giveWay(a);
	}

	/** Called by {@link YoutubeStartEngine#prepare}. */
	static boolean startYoutube(MusicTrackItem t, long pos) {
		YoutubeHooks h = youtube;
		MainActivityDelegate a = playbackActivity();
		if ((h == null) || (a == null)) return false;
		pendingVideoId = t.getVideoId();
		pendingVideoPos = pos;
		DiagnosticLog.log(LogCat.MUSIC, "YouTube track: starting in the YouTube player", "id=" + t.getVideoId(), "pos=" + (pos / 1000) + 's');
		boolean watch = watchRequested;
		watchRequested = false;
		// Through black from a video on screen, so neither the page loading nor the app's bars and
		// control panel (back as soon as the local video's fullscreen is left, which starting the page
		// does) are seen. Covered before play(): asked after it, the fullscreen was already gone and
		// there was no cover at all.
		boolean covered = watch && a.isVideoMode();
		if (covered) a.fadeToBlackForYoutube();
		if (!h.play(a, t)) {
			if (covered) a.liftVideoSwitchFade();
			return false;
		}
		// Showing the YouTube tab ends music mode (see YoutubeFragment#switchingFrom).
		if (watch) a.showFragment(R.id.youtube_fragment);
		return true;
	}

	public static boolean isEnabled() {
		return MusicAddon.get() != null;
	}

	@Nullable
	public static MusicQueue getQueue(MainActivityDelegate a) {
		MusicAddon addon = MusicAddon.get();
		return (addon == null) ? null : addon.getQueue(a.getLib());
	}

	/**
	 * The queue track playing right now, if any: the session's own item, or -- for YouTube, whose
	 * session item is its player's "current video" -- that player's queue item.
	 */
	@Nullable
	public static MusicTrackItem getCurrentTrack(MediaSessionCallback cb) {
		PlayableItem cur = cb.getCurrentItem();
		if (cur instanceof MusicTrackItem t) return t;
		MediaEngine eng = cb.getEngine();
		if ((eng == null) || (eng.getId() != MediaPrefs.MEDIA_ENG_YT)) return null;
		PlayableItem q = eng.getQueueItem();
		return (q instanceof MusicTrackItem t) ? t : null;
	}

	/** Shows the Music tab, leaving any video mode first. */
	public static void open(MainActivityDelegate a) {
		// Switching to music from Home on purpose (Settings > Home): the screen stays where it is.
		if (android.os.SystemClock.uptimeMillis() < stayUntil) return;
		a.exitVideoMode();
		a.showFragment(R.id.music_addon);
		BodyLayout b = a.getBody();
		if ((b != null) && !b.isFrameMode()) b.setMode(BodyLayout.Mode.FRAME);
	}

	/**
	 * "Play as music" for a library item: a playable item plays within its own list (a
	 * Favorites/Playlist entry starts the whole list from it, like tapping a song in an album);
	 * a browsable one (a playlist card) plays all of its tracks.
	 */
	public static void play(MainActivityDelegate a, Item item) {
		play(a, item, true);
	}

	/**
	 * See {@link #play(MainActivityDelegate, Item)}; {@code show}: whether to switch to the Music
	 * tab, or stay where the item was tapped (music mode is already on, the control panel shows
	 * what's playing).
	 */
	public static void play(MainActivityDelegate a, Item item, boolean show) {
		play(a, item, show, 0);
	}

	/** The same, a playable {@code item} from {@code pos}. */
	public static void play(MainActivityDelegate a, Item item, boolean show, long pos) {
		if (getQueue(a) == null) return;

		if (item instanceof PlayableItem pi) {
			siblings(pi).main().onSuccess(list -> {
				int idx = indexOfSame(list, pi);
				if (idx == -1) {
					list = Collections.singletonList(pi);
					idx = 0;
				}
				play(a, list, idx, show, pos);
			});
		} else if (item instanceof BrowsableItem bi) {
			bi.getPlayableChildren(true).main().onSuccess(list -> {
				if (list.isEmpty()) UiUtils.showToast(a.getContext(), R.string.music_nothing_to_play);
				else play(a, list, 0, show, 0);
			});
		}
	}

	/**
	 * Plays {@code item} (the one that was playing when the app last ran, say) as music, from
	 * {@code pos}, within its own list -- as "Play as music" does -- when the Music tab's play is
	 * pressed with nothing playing.
	 */
	public static void playAsMusic(MainActivityDelegate from, PlayableItem item, long pos) {
		MainActivityDelegate a = from.getPlaybackDelegate();
		MusicQueue q = getQueue(a);
		if (q == null) return;
		siblings(item).main().onSuccess(list -> {
			int idx = indexOfSame(list, item);
			List<? extends PlayableItem> items = list;
			if (idx == -1) {
				items = Collections.singletonList(item);
				idx = 0;
			}
			MusicTrackItem t = q.replace(items, idx).get(idx);
			DiagnosticLog.log(LogCat.MUSIC, "play last item as music", "item=" + item, "pos=" + (pos / 1000) + 's');
			playTrack(a, t, pos);
		});
	}

	/**
	 * "Video" for what plays on in the background (a local or downloaded video, the Music tab being
	 * showing): the video, fullscreen, from the tab it belongs to. The YouTube player's own is shown
	 * in its tab.
	 */
	public static void showCurrentVideo(MainActivityDelegate from) {
		MainActivityDelegate a = from.getPlaybackDelegate();
		MediaEngine eng = a.getMediaSessionCallback().getEngine();
		PlayableItem src = (eng == null) ? null : eng.getSource();
		if ((src == null) || !src.isVideo()) return;

		if (eng.getId() == MediaPrefs.MEDIA_ENG_YT) {
			showYoutubeVideo(a);
			return;
		}
		// A queue track belongs to the Music tab, which has no picture: its video is shown from the
		// list it came from, or Downloads.
		if (src instanceof MusicTrackItem) {
			switchToVideo(a);
			return;
		}

		a.goToItem(src);
		BodyLayout b = a.getBody();
		if ((b != null) && !b.isVideoMode()) b.setMode(BodyLayout.Mode.VIDEO);
		a.post(a::updateExtraFabsVisibility);
	}

	/**
	 * Plays a list of downloaded videos as the queue from {@code startIdx}, watched: fullscreen
	 * wherever the file has a picture, the next ones following on like a Favorites list does. The
	 * tab it is started from stays as it is, and is where leaving fullscreen goes back to.
	 */
	public static void playDownloadedVideos(MainActivityDelegate from,
																					List<? extends PlayableItem> items, int startIdx) {
		MainActivityDelegate a = from.getPlaybackDelegate();
		MusicQueue q = getQueue(a);
		if ((q == null) || items.isEmpty()) return;
		int first = Math.max(0, Math.min(startIdx, items.size() - 1));
		MusicTrackItem t = q.replace(items, first).get(first);
		BodyLayout b = a.getBody();

		if ((b == null) || !t.hasVideo()) {
			setYoutubeAudioMode(true);
			playTrack(a, t, 0);
			return;
		}

		DiagnosticLog.log(LogCat.MUSIC, "play downloaded videos", "first=" + t, "count=" + items.size());
		// Fullscreen first, and once: the engine is given the picture's surface only if it is there
		// when the engine is created (see BodyLayout#playLocalVideo).
		if (!b.isVideoMode()) {
			a.fadeToBlackForLocalVideo();
			b.setMode(BodyLayout.Mode.VIDEO);
		}
		VideoView vv = b.getVideoView();
		if (!vv.isSurfaceCreated() && !a.getMediaSessionCallback().hasCustomEngineProvider()) {
			vv.onSurfaceCreated(() -> startTrack(a, t, 0, true));
		} else {
			startTrack(a, t, 0, true);
		}
	}

	/** Whether the screen shows a video or YouTube's page: gone with the video, there something else has to be shown. */
	public static boolean showsVideoPage(@Nullable MainActivityDelegate a) {
		if (a == null) return false;
		ActivityFragment f = a.getActiveFragment();
		return a.isVideoMode() || ((f != null) && (f.getFragmentId() == R.id.youtube_fragment));
	}

	/**
	 * What is on the phone takes over from what streamed (a stalled connection, saving data): the user did not ask for another tab, so
	 * the one shown stays, unless it is the video that goes.
	 */
	public static void playInstead(MainActivityDelegate a, List<? extends PlayableItem> items, int startIdx) {
		boolean show = showsVideoPage(a);
		DiagnosticLog.log(LogCat.MUSIC, "stored songs take over", "count=" + items.size(), "toMusicTab=" + show);
		play(a, items, startIdx, show, 0);
	}

	/** Replaces the queue with {@code items} and plays from {@code startIdx}. */
	public static void play(MainActivityDelegate a, List<? extends PlayableItem> items,
													int startIdx) {
		play(a, items, startIdx, true, 0);
	}

	private static void play(MainActivityDelegate a, List<? extends PlayableItem> items,
													 int startIdx, boolean show, long pos) {
		markStarted();
		MusicQueue q = getQueue(a);
		if ((q == null) || items.isEmpty()) return;
		Start s = playable(items, startIdx);
		if (s == null) return;
		MusicTrackItem t = q.replace(s.items, s.idx).get(s.idx);
		if (show) open(a);
		MediaEngine eng = a.getMediaSessionCallback().getEngine();
		PlayableItem cur = (eng == null) ? null : eng.getSource();
		if ((cur == null) || !isSameMedia(eng, cur, t)) {
			playTrack(a, t, s.pos(items, startIdx, pos));
		} else if ((eng.getId() == MediaPrefs.MEDIA_ENG_YT) && t.isDownloaded()) {
			// YouTube's page has this very song, and so has the phone: from the file. Left with the page, a song that had stalled
			// there "played the downloaded copy" and stayed stuck, and so did every Play after it.
			DiagnosticLog.log(LogCat.MUSIC, "from YouTube's page to the file", "id=" + t.getVideoId(), "pos=" + pos);
			// (Watched, it would be streamed again: see MusicTrackItem#getMediaEngine.)
			setYoutubeAudioMode(true);
			if (pos > 0) playTrack(a, t, pos);
			else eng.getPosition().main().onCompletion((p, err) -> playTrack(a, t, (p == null) ? 0 : p));
		} else {
			continueAsMusic(a, eng, t);
		}
	}

	/**
	 * Moves what {@code eng} had queued to play next (YouTube's Up next, see
	 * {@link MediaEngine#takeUpNext()}) into {@code q}, in order, right after {@code after}.
	 */
	private static void moveUpNextIntoQueue(MusicQueue q, MediaEngine eng, MusicTrackItem after) {
		List<PlayableItem> up = eng.takeUpNext();
		if (!up.isEmpty()) q.addAfter(after, up);
	}

	/**
	 * Puts {@code item} into the music queue -- right after the track playing now ({@code next}) or
	 * at the end. False when no queue track is playing (nothing for it to follow) -- unless the
	 * Music tab is what's playing ({@link #isMusicModeActive}), when YouTube's player may just not
	 * be reporting its queue track at this very moment: then it goes after where the queue is (its
	 * saved current track), so it still shows up in the Music tab's queue rather than nowhere.
	 */
	public static boolean queueAfterCurrent(MainActivityDelegate a, PlayableItem item, boolean next) {
		MusicQueue q = getQueue(a);
		if (q == null) return false;
		MusicTrackItem cur = getCurrentTrack(a.getMediaSessionCallback());
		if (cur == null) {
			if (!isMusicModeActive(a)) return false;
			cur = q.getSavedCurrent();
		}
		List<PlayableItem> l = Collections.singletonList(item);
		if (next) q.addAfter(cur, l);
		else q.add(l);
		return true;
	}

	// Something has played since the app started: from then on the mode in use carries on, and
	// Settings > Playback's default no longer applies.
	private static boolean startedThisRun;

	/** Called whenever playback is started by the user, see {@link #tapPlaysAsMusic}. */
	public static void markStarted() {
		startedThisRun = true;
		me.aap.fermata.discover.RadioPlayer.get().dropStart("started something else");
	}

	/**
	 * Whether tapping a Favorites/Playlist entry plays it as music: the Music tab is what's playing
	 * (so the mode in use carries on), or nothing has played yet since the app started and
	 * Settings &gt; Playback asks for music by default. The item menu offers the other way round.
	 */
	public static boolean tapPlaysAsMusic(MainActivityDelegate a) {
		if (!isEnabled()) return false;
		if (isMusicModeActive(a)) return true;
		return !startedThisRun && a.getLib().getPrefs().getPlayAsMusicByDefaultPref();
	}

	/**
	 * Whether the Music tab is what's playing (or was, paused): a queue track is the session's item,
	 * or YouTube is playing as music. Tapping a Favorites/Playlist entry then plays it as music too.
	 */
	public static boolean isMusicModeActive(MainActivityDelegate a) {
		if (!isEnabled()) return false;
		MediaSessionCallback cb = a.getMediaSessionCallback();
		MediaEngine eng = cb.getEngine();
		if (eng == null) return false;
		// YouTube: its queue item stays the music track after "Video" -- only the quality says
		// whether it's being listened to or watched.
		if (eng.getId() == MediaPrefs.MEDIA_ENG_YT) return youtubeAudioMode;
		// A local file: switched to video, the session item is the file itself again.
		return cb.getCurrentItem() instanceof MusicTrackItem;
	}

	/**
	 * "Play next" for a track already in the queue: moves it right behind the one playing. False
	 * when no queue track is playing.
	 */
	public static boolean playNext(MainActivityDelegate a, MusicTrackItem t) {
		MusicQueue q = getQueue(a);
		MusicTrackItem cur = getCurrentTrack(a.getMediaSessionCallback());
		return (q != null) && (cur != null) && (t.getParent() == q) && q.moveAfter(cur, t);
	}

	/**
	 * The next queue track (in play order, after the one playing or where the queue left off) that
	 * doesn't need the internet: a file on the phone, not a YouTube video. Null if there's none.
	 */
	@Nullable
	private static MusicTrackItem nextOfflineTrack(MainActivityDelegate a) {
		return nextOfflineTrack(a.getMediaSessionCallback(), getQueue(a));
	}

	@Nullable
	private static MusicTrackItem nextOfflineTrack(MediaSessionCallback cb, @Nullable MusicQueue q) {
		if (q == null) return null;
		List<MusicTrackItem> order = q.getPlayOrder();
		if (order.isEmpty()) return null;
		MusicTrackItem cur = getCurrentTrack(cb);
		if (cur == null) cur = q.getSavedCurrent();
		int start = (cur == null) ? -1 : order.indexOf(cur);
		for (int i = 1, n = order.size(); i <= n; i++) {
			MusicTrackItem t = order.get(Math.floorMod(start + i, n));
			if (((t.getVideoId() == null) || YtDownloads.get().isDownloaded(t.getVideoId())) &&
					!t.equals(cur)) {
				return t;
			}
		}
		return null;
	}

	/**
	 * Whether something plays without the internet: a queue track, or any downloaded YouTube
	 * video (see {@link #playOfflineTrack}).
	 */
	public static boolean hasOfflineTrack(MainActivityDelegate a) {
		return (nextOfflineTrack(a) != null) || YtOffline.hasDownloaded();
	}

	/**
	 * Carries on with the next queue track that plays without the internet (see
	 * {@link #nextOfflineTrack}) -- the network dropped mid-stream. False if there's none.
	 */
	public static boolean playOfflineTrack(MainActivityDelegate a) {
		MusicTrackItem t = nextOfflineTrack(a);
		// Nothing offline in the queue: everything that was downloaded becomes the queue.
		if (t == null) return YtOffline.playAllDownloaded(a);
		List<MusicTrackItem> offline = offlineTracks(getQueue(a), t);
		playInstead(a, offline, Math.max(0, offline.indexOf(t)));
		return true;
	}

	/** The queue keeps only what plays offline, so Next never goes back to streaming YouTube. */
	private static List<MusicTrackItem> offlineTracks(MusicQueue q, MusicTrackItem from) {
		List<MusicTrackItem> offline = new ArrayList<>();
		for (MusicTrackItem i : q.getTracks()) {
			if ((i.getVideoId() == null) || YtDownloads.get().isDownloaded(i.getVideoId())) offline.add(i);
		}
		DiagnosticLog.log(LogCat.MUSIC, "playing offline: queue cut to offline tracks", "track=" + from, "kept=" + offline.size(), "of=" + q.size());
		return offline;
	}

	/** {@link #playOfflineTrack} with no window of the app (only Android Auto's own media screen). */
	public static boolean playOfflineWithoutWindow(MediaSessionCallback cb) {
		MusicAddon addon = MusicAddon.get();
		if (addon == null) return false;
		MusicQueue q = addon.getQueue(cb.getMediaLib());
		MusicTrackItem t = nextOfflineTrack(cb, q);
		if (t == null) return YtOffline.playAllDownloaded(cb);
		List<MusicTrackItem> offline = offlineTracks(q, t);
		return playList(cb, offline, Math.max(0, offline.indexOf(t)));
	}

	/** "Add into music queue" for a library item (all of a browsable item's tracks). */
	public static void addToQueue(MainActivityDelegate a, Item item) {
		MusicQueue q = getQueue(a);
		if (q == null) return;
		FutureSupplier<List<PlayableItem>> items;

		if (item instanceof PlayableItem pi) {
			items = completed(Collections.singletonList(pi));
		} else if (item instanceof BrowsableItem bi) {
			items = bi.getPlayableChildren(true);
		} else {
			return;
		}

		items.main().onSuccess(list -> {
			Context ctx = a.getContext();
			if (list.isEmpty()) {
				UiUtils.showToast(ctx, R.string.music_nothing_to_play);
				return;
			}
			// Watching a YouTube video (not music mode): "Add into queue" means that player's Up next.
			YoutubeHooks h = youtube;
			MediaEngine eng = a.getMediaSessionCallback().getEngine();
			if ((h != null) && !isMusicModeActive(a) && (eng != null) &&
					(eng.getId() == MediaPrefs.MEDIA_ENG_YT)) {
				int n = h.addToVideoQueue(a, list);
				DiagnosticLog.log(LogCat.MUSIC, "add into queue: YouTube Up next, not the Music queue", "added=" + n);
				if (n > 0) {
					UiUtils.showToast(ctx, ctx.getResources().getQuantityString(
							R.plurals.video_added_to_queue, n, n));
					return;
				} else if (n == 0) {
					me.aap.fermata.ui.view.TopToast.show(R.drawable.up_next, R.string.video_queue_nothing_added);
					return;
				}
			}
			// Right after the track playing now (or where the queue left off), not at the far end of
			// a long queue: what was just added is what the user wants to hear next.
			MusicTrackItem cur = getCurrentTrack(a.getMediaSessionCallback());
			if (cur == null) cur = q.getSavedCurrent();
			q.addAfter(cur, list);
			DiagnosticLog.log(LogCat.MUSIC, "add into queue: Music queue", "added=" + list.size(), "size=" + q.size());
			me.aap.fermata.ui.view.TopToast.show(R.drawable.up_next, ctx.getResources().getQuantityString(R.plurals.music_added_to_queue,
					list.size(), list.size()));
		});
	}

	/** Plays a queue track -- from the Music tab itself (a queue row, or play with nothing on). */
	public static void playTrack(MainActivityDelegate a, MusicTrackItem t, long pos) {
		startTrack(a, t, pos, false);
	}

	/**
	 * @param watch the track's picture is wanted ("Video", downloads played as videos): kept with
	 *              the track (see {@link #startRequest}) until its engine is chosen, so it never
	 *              outlives a start that did not happen
	 */
	private static void startTrack(MainActivityDelegate a, MusicTrackItem t, long pos, boolean watch) {
		MediaSessionCallback cb = a.getMediaSessionCallback();
		MediaEngine eng = cb.getEngine();
		DiagnosticLog.log(LogCat.MUSIC, "play", "track=" + t, "id=" + t.getSourceId(), "pos=" + (pos / 1000) + 's', "watch=" + watch);
		// The YouTube player's close() is deliberately inert: a local track taking over from it has
		// to silence its page explicitly.
		if ((t.getVideoId() == null) && (eng != null) && (eng.getId() == MediaPrefs.MEDIA_ENG_YT)) {
			eng.pause();
		}
		t.setStartPosition(pos);
		startRequest = new StartRequest(t, watch);
		cb.playItem(t, pos);
	}

	/**
	 * "Play as music" for whatever is playing right now -- the FAB action and the video control
	 * panel's Audio menu. The queue becomes a copy of the playing item's own list (Favorites, a
	 * playlist, its folder), in the same order and with its Shuffle/Repeat settings, so playback
	 * carries on through that list; being a copy, the queue can then be edited freely without
	 * touching the list itself. Only when the queue was last playing this very item (switched to
	 * video and back) is it kept as it is, so a queue the user put together isn't thrown away.
	 */
	public static void playCurrentAsMusic(MainActivityDelegate a) {
		MusicQueue q = getQueue(a);
		if (q == null) return;
		MediaSessionCallback cb = a.getMediaSessionCallback();
		MediaEngine eng = cb.getEngine();
		PlayableItem cur = (eng == null) ? null : eng.getSource();

		MusicTrackItem playing = getCurrentTrack(cb);
		if ((cur == null) || (playing != null)) {
			if (cur != null) {
				// Already a queue track (switched to video and back): its queue stays as it is, but
				// whatever was queued in the video player since goes in right after it.
				if (playing != null) moveUpNextIntoQueue(q, eng, playing);
				boolean yt = (eng.getId() == MediaPrefs.MEDIA_ENG_YT);
				// A song downloaded as sound only, watched streamed (switchToVideo): back to music it plays the file
				// again, from where the video is.
				if (yt && (playing != null) && isSoundOnlyStreamed(playing)) {
					open(a);
					backToFile(a, eng, playing);
					return;
				}
				boolean local = !yt && (playing != null) && playing.isDownloaded();
				setYoutubeAudioMode(yt || local);
				if (local) watchingLocal = false;
				open(a);
				// A downloaded video's file: the same engine goes on without the picture.
				if (local) continueAsMusic(a, eng, playing);
				return;
			}
			open(a);
			return;
		}

		PlayableItem qi = eng.getQueueItem();
		if (qi == null) qi = eng.getFavoritableItem();
		if (qi == null) {
			UiUtils.showToast(a.getContext(), R.string.music_cant_play_current);
			return;
		}

		PlayableItem item = qi;
		MusicTrackItem existing = q.getSavedCurrent();

		if ((existing != null) && existing.getSourceId().equals(MusicQueue.sourceIdOf(item))) {
			moveUpNextIntoQueue(q, eng, existing);
			open(a);
			continueAsMusic(a, eng, existing);
			return;
		}

		// Something from outside the list is playing (YouTube's Up next): keep the list, with this
		// video slotted in right after the entry it interrupted, so the queue carries on there.
		PlayableItem context = eng.getQueueContextItem();
		if ((context != null) && !context.getParent().isExternal()) {
			siblings(context).main().onSuccess(l -> {
				List<PlayableItem> list = new ArrayList<>(l);
				int ci = indexOfSame(list, context);
				int idx;
				if (ci == -1) {
					list = new ArrayList<>(Collections.singletonList(item));
					idx = 0;
				} else {
					idx = ci + 1;
					list.add(idx, item);
					q.copyModes(context.getParent().getPrefs());
				}
				list.addAll(idx + 1, eng.takeUpNext());
				MusicTrackItem t = q.replace(list, idx).get(idx);
				open(a);
				continueAsMusic(a, eng, t);
			});
			return;
		}

		boolean browsing = item.getParent().isExternal();
		FutureSupplier<List<PlayableItem>> list =
				browsing ? completed(Collections.singletonList(item)) : siblings(item);
		list.main().onSuccess(l -> {
			int idx = indexOfSame(l, item);
			List<PlayableItem> items = new ArrayList<>(l);
			if (idx == -1) {
				items = new ArrayList<>(Collections.singletonList(item));
				idx = 0;
			}
			// What was queued to play next (YouTube's Up next) comes right after this track, so the
			// Music tab's queue shows -- and plays -- exactly what the video player would have.
			items.addAll(idx + 1, eng.takeUpNext());
			// Modes first: with the list's Shuffle on, the new shuffled order starts from this track.
			if (!browsing) q.copyModes(item.getParent().getPrefs());
			MusicTrackItem t = q.replace(items, idx).get(idx);
			open(a);
			continueAsMusic(a, eng, t);
		});
	}

	/**
	 * Whether what plays now plays as music: a Music tab track, with YouTube in music mode (or a
	 * downloaded video's file without its picture). Same as the Music tab's Video button reads it.
	 */
	public static boolean isPlayingAsMusic(MediaSessionCallback cb) {
		MusicTrackItem t = getCurrentTrack(cb);
		if (t != null) {
			if (t.getVideoId() == null) return true;
			return t.isDownloaded() ? !t.isVideo() : isYoutubeAudioMode();
		}
		MediaEngine eng = cb.getEngine();
		return (eng != null) && (eng.getId() == MediaPrefs.MEDIA_ENG_YT) && isYoutubeAudioMode();
	}

	/** Whether {@link #toggleMusicVideo} would bring the video back (rather than play as music). */
	/**
	 * Whether the video of {@code t} can be shown now: with a connection always, without one only a file that has its picture
	 * (a video downloaded as sound only would have to be streamed).
	 */
	public static boolean canWatchNow(@Nullable MusicTrackItem t) {
		if (me.aap.fermata.util.NetworkState.isOnline()) return true;
		return (t != null) && t.isDownloaded() && t.hasVideo();
	}

	/** Tells the user why the video is not offered offline; true when it is blocked. */
	public static boolean watchBlocked(@Nullable MusicTrackItem t) {
		if (canWatchNow(t)) return false;
		me.aap.fermata.ui.view.TopToast.show(R.drawable.network_off, R.string.video_needs_network);
		return true;
	}

	public static boolean canSwitchToVideo(MediaSessionCallback cb) {
		if (!isPlayingAsMusic(cb)) return false;
		MusicTrackItem t = getCurrentTrack(cb);
		return (t == null) || t.hasVideo() || t.isAudioOnlyDownload();
	}

	/**
	 * The Play as music / video action: what plays as a video goes on as music (the Music tab), and
	 * a music track with a video goes back to its video, like the Music tab's Video button.
	 */
	public static void toggleMusicVideo(MainActivityDelegate a) {
		if (canSwitchToVideo(a.getMediaSessionCallback())) {
			watchCurrent(a);
		} else {
			playCurrentAsMusic(a);
		}
	}

	/**
	 * "Play as video" of {@code pi} (a list row's menu, Home's or a tab's), before it is handed to the video player. A video
	 * downloaded as sound only has no picture in its file (it would just play as music again), so it is streamed from
	 * YouTube instead, as the Music tab's Video button does: the song playing now as music goes on from where it is. True
	 * when this took care of it (or said why it can't: no connection), so the caller does nothing more.
	 */
	public static boolean prepareWatch(MainActivityDelegate a, PlayableItem pi) {
		String id = me.aap.fermata.ytdl.YtDownloads.videoIdOf(pi);
		if ((id == null) || !YtOffline.hasCopy(id) || me.aap.fermata.ytdl.YtDownloads.get().isVideoDownloaded(id)) {
			return false;
		}
		if (!me.aap.fermata.util.NetworkState.isOnline()) {
			me.aap.fermata.ui.view.TopToast.show(R.drawable.network_off, R.string.video_needs_network);
			return true;
		}
		MediaSessionCallback cb = a.getMediaSessionCallback();
		MusicTrackItem t = getCurrentTrack(cb);
		if ((t != null) && id.equals(t.getVideoId()) && canSwitchToVideo(cb)) {
			watchCurrent(a);
			return true;
		}
		DiagnosticLog.log(LogCat.MUSIC, "play as video: streamed, the download is sound only", "id=" + id);
		YtOffline.forceStream(id);
		return false;
	}

	/**
	 * The video of what plays as music (the caller has checked {@link #canSwitchToVideo}), through black, the same fade as
	 * the Music tab's Video button; offline, a song downloaded as sound only only says why it can't.
	 */
	public static void watchCurrent(MainActivityDelegate a) {
		if (watchBlocked(getCurrentTrack(a.getMediaSessionCallback()))) return;
		a.getPlaybackDelegate().fadeToBlackForVideo();
		switchToVideo(a);
	}

	/**
	 * Switches the music track that's playing now back to its video: YouTube's page is already
	 * playing it, so it's just a matter of showing it at its usual quality again; a local file
	 * gets its picture back on the same engine.
	 */
	public static void switchToVideo(MainActivityDelegate from) {
		// The video shows where it plays: the car's screen while Android Auto is connected.
		MainActivityDelegate a = from.getPlaybackDelegate();
		MediaSessionCallback cb = a.getMediaSessionCallback();
		MediaEngine eng = cb.getEngine();
		MusicTrackItem t = getCurrentTrack(cb);
		if (eng == null) return;
		boolean yt = (eng.getId() == MediaPrefs.MEDIA_ENG_YT);
		// YouTube in music mode may momentarily not report its queue track: still its video to show.
		if ((t == null) && !(yt && youtubeAudioMode)) return;
		if (watchBlocked(t)) return;

		if ((t != null) && (t.getVideoId() != null) && !yt) {
			// Downloaded as sound only: the video is streamed from YouTube (at the usual quality) from where the song
			// is; going back to music plays the file again (playCurrentAsMusic).
			if (!t.hasVideo()) {
				if (!t.isAudioOnlyDownload()) return;
				DiagnosticLog.log(LogCat.MUSIC, "switch to video (streamed: the download is sound only)", "id=" + t.getVideoId());
				streamVideo(a, cb, eng, t, true);
				return;
			}
			// Not downloaded: its sound is played directly (started with no window), and has no picture.
			if (!t.isDownloaded()) {
				DiagnosticLog.log(LogCat.MUSIC, "switch to video (streamed: only its sound was played directly)", "id=" + t.getVideoId());
				streamVideo(a, cb, eng, t, false);
				return;
			}
			// A downloaded video: its file has the picture, on the very same engine.
			DiagnosticLog.log(LogCat.MUSIC, "switch to video (downloaded)", "id=" + t.getVideoId());
			watchingLocal = true;
			// Out of the Music tab, which keeps the floating buttons and the control panel away: the
			// downloads list is where the picture is shown from, and where leaving fullscreen returns.
			if (a.showFragment(R.id.downloads_addon) == null) a.backToNavFragment();
			BodyLayout b = a.getBody();
			if ((b != null) && !b.isVideoMode()) b.setMode(BodyLayout.Mode.VIDEO);
			// The Music tab lets go of the floating buttons a moment later: they come with the video.
			a.post(a::updateExtraFabsVisibility);
			// Started again from where it is, picture on, rather than the same player switching its
			// picture track back on mid-play (switchItem): after that ExoPlayer raced through the rest
			// of the file (23 s to 177 s in 8 s in the log), its picture black, then skipped to the next
			// track. A fresh start with the picture on always plays; a local file is ready in ~0.1 s.
			// Once the picture's new surfaces are there: the engine gets them as it starts, as on a first
			// start.
			boolean[] started = {false};
			Runnable start = () -> {
				if (started[0]) return;
				started[0] = true;
				eng.getPosition().main().onSuccess(pos -> {
					if (cb.getEngine() != eng) return;
					startTrack(a, t, pos, true);
				});
			};
			VideoView vv = (b == null) ? null : b.getVideoView();
			if ((vv != null) && !cb.hasCustomEngineProvider()) {
				// New surfaces every time: a reused one could stay black (see VideoView#recreateSurfaces).
				vv.recreateSurfaces();
				vv.onSurfaceCreated(start);
				// Should the new surface not come, the track still starts (on whatever screen there is).
				a.getHandler().postDelayed(start, 1500);
			} else {
				start.run();
			}
			return;
		}

		if ((t == null) || (t.getVideoId() != null)) {
			DiagnosticLog.log(LogCat.MUSIC, "switch to video", "id=" + ((t != null) ? t.getVideoId() : "?"));
			YoutubeHooks h = youtube;
			if ((h != null) && videoToCar(h, eng)) return;
			setYoutubeAudioMode(false);
			if (h != null) h.showVideo(a);
			return;
		}

		PlayableItem src = t.getSource();
		if ((src == null) || !src.isVideo()) return;

		eng.getPosition().main().onSuccess(pos -> {
			a.goToItem(src);
			a.post(a::updateExtraFabsVisibility);
			// Same file on the same engine: it just gets its video surface back (the library tab
			// just shown supports video mode, and switches into it as soon as the item becomes a
			// video again). Otherwise re-prepare it at the current position.
			if (!cb.switchItem(src)) {
				src.getPrefs().setPositionPref(pos);
				cb.playItem(src, pos);
			}
		});
	}

	/** YouTube's page takes over from the sound played by {@code eng}, from where that is. */
	private static void streamVideo(MainActivityDelegate a, MediaSessionCallback cb, MediaEngine eng, MusicTrackItem t,
																	boolean force) {
		eng.getPosition().main().onSuccess(pos -> {
			if (cb.getEngine() != eng) return;
			if (force) YtOffline.forceStream(t.getVideoId());
			// Out of music mode before the page sets the video up: the quality is chosen then, and is
			// never switched on a playing video (it stayed at the lowest, 144p).
			setYoutubeAudioMode(false);
			startTrack(a, t, pos, true);
		});
	}

	/**
	 * "Video" for the queue track shown while nothing is playing (where the queue left off): starts
	 * it straight away as video, from where the queue left off.
	 */
	public static void watch(MainActivityDelegate from, MusicTrackItem t) {
		MainActivityDelegate a = from.getPlaybackDelegate(); // See switchToVideo().
		MusicQueue q = getQueue(a);
		long pos = ((q != null) && t.equals(q.getSavedCurrent())) ? q.getSavedPosition() : 0;
		if (watchBlocked(t)) return;
		DiagnosticLog.log(LogCat.MUSIC, "watch", "track=" + t, "pos=" + (pos / 1000) + 's');

		if (t.getVideoId() != null) {
			startTrack(a, t, pos, true);
			return;
		}

		t.prepareSource().main().onSuccess(v -> {
			PlayableItem src = t.getSource();
			if (src == null) return;
			a.goToItem(src);
			src.getPrefs().setPositionPref(pos);
			a.getMediaSessionCallback().playItem(src, pos);
		});
	}

	/**
	 * Carries on with the media {@code eng} is playing, as {@code t}: for YouTube, the page keeps
	 * playing -- only its quality drops and its queue becomes the music queue; for a local file, the
	 * same engine keeps playing it without its video (or re-prepares it at the same position).
	 */
	private static void continueAsMusic(MainActivityDelegate a, MediaEngine eng, MusicTrackItem t) {
		MediaSessionCallback cb = a.getMediaSessionCallback();

		if (eng.getId() == MediaPrefs.MEDIA_ENG_YT) {
			if (isSoundOnlyStreamed(t)) {
				backToFile(a, eng, t);
				return;
			}
			YoutubeHooks h = youtube;
			if (h != null) h.setQueueItem(t);
			setYoutubeAudioMode(true);
			DiagnosticLog.log(LogCat.MUSIC, "YouTube video continues as music", "id=" + t.getVideoId());
			return;
		}

		eng.getPosition().main().onSuccess(pos -> {
			if (cb.getEngine() != eng) return;
			if (!cb.switchItem(t)) playTrack(a, t, pos);
		});
	}

	/** Whether {@code t}, downloaded as sound only, is streamed because it is watched. */
	private static boolean isSoundOnlyStreamed(MusicTrackItem t) {
		return YtOffline.isForcedStream(t.getVideoId()) && t.isAudioOnlyDownload();
	}

	/** A song {@link #isSoundOnlyStreamed}, now to be listened to: from its file again, from where the video in {@code eng} is. */
	private static void backToFile(MainActivityDelegate a, MediaEngine eng, MusicTrackItem t) {
		MediaSessionCallback cb = a.getMediaSessionCallback();
		eng.getPosition().main().onSuccess(pos -> {
			if (cb.getEngine() != eng) return;
			long at = (pos == null) ? 0 : pos;
			DiagnosticLog.log(LogCat.MUSIC, "back to music: the downloaded copy", "id=" + t.getVideoId(), "pos=" + (at / 1000) + 's');
			YtOffline.clearForcedStream();
			t.getPrefs().setPositionPref(at);
			startTrack(a, t, at, false);
			// Music mode (the page's lowest quality) only once the file is the player: switched while the page
			// still played, the page reloaded its video for the new quality, saw it was downloaded now and handed
			// it to the file from where the reload started (the song began again).
			a.getHandler().postDelayed(() -> setYoutubeAudioMode(true), 1000);
		});
	}

	private static boolean isSameMedia(MediaEngine eng, PlayableItem cur, MusicTrackItem t) {
		if (cur instanceof MusicTrackItem ct) return t.getSourceId().equals(ct.getSourceId());

		if (t.getVideoId() != null) {
			if (eng.getId() != MediaPrefs.MEDIA_ENG_YT) return false;
			PlayableItem fav = eng.getFavoritableItem();
			return (fav != null) && t.getSourceId().equals(MusicQueue.sourceIdOf(fav));
		}

		PlayableItem src = t.getSource();
		return (src != null) && cur.getLocation().equals(src.getLocation());
	}

	private static FutureSupplier<List<PlayableItem>> siblings(PlayableItem i) {
		BrowsableItem p = i.getParent();
		return p.getPlayableChildren(false).map(l -> {
			if (l.isEmpty()) return Collections.singletonList(i);
			return new ArrayList<>(l);
		});
	}

	/**
	 * Where {@code i} is in its own list. By id first; then by the original id and the YouTube video id, because a
	 * Favorites / playlist entry that plays from its downloaded copy points at the file by then, and its id no longer
	 * matched: the queue was then made of that one song alone, and Next had nowhere to go.
	 */
	private static int indexOfSame(List<? extends PlayableItem> list, PlayableItem i) {
		String id = i.getId();
		for (int n = 0; n < list.size(); n++) {
			if (id.equals(list.get(n).getId())) return n;
		}
		String orig = i.getOrigId();
		if (orig != null) {
			for (int n = 0; n < list.size(); n++) {
				if (orig.equals(list.get(n).getOrigId())) return n;
			}
		}
		String vid = me.aap.fermata.ytdl.YtDownloads.videoIdOf(i);
		if (vid != null) {
			for (int n = 0; n < list.size(); n++) {
				if (vid.equals(me.aap.fermata.ytdl.YtDownloads.videoIdOf(list.get(n)))) return n;
			}
		}
		DiagnosticLog.log(LogCat.MUSIC, "item not found in its list: a queue of one", "item=" + i, "list=" + list.size());
		return -1;
	}
}
