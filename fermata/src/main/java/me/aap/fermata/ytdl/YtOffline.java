package me.aap.fermata.ytdl;

import androidx.annotation.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import me.aap.fermata.R;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.media.engine.MediaEngine;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.pref.MediaPrefs;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.view.TopToast;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.utils.vfs.VirtualResource;
import me.aap.utils.vfs.local.LocalFileSystem;

/**
 * Plays YouTube videos from their {@link YtDownloads downloaded} copy instead of streaming them.
 * <p>
 * The video items themselves ({@code YoutubeVideoItem}, and the Music tab's queue tracks) ask
 * {@link #useLocal} / {@link #getResource} whether to point at the file, so every way of reaching
 * them -- a tap, next/previous, the car, resuming -- ends up playing the file without each having
 * to know about downloads.
 */
public final class YtOffline {
	private YtOffline() {
	}

	private static final long FORCED_STREAM_MS = 15 * 60 * 1000L;
	@Nullable
	private static volatile String forcedStreamId;
	private static volatile long forcedStreamUntil;

	/**
	 * Plays {@code videoId} streamed from YouTube for a while although it is downloaded (so its page
	 * is there: quality, comments, ...). Ends when the time is up or {@link #clearForcedStream} says so,
	 * e.g. when the downloaded copy is played from the Downloads tab.
	 */
	public static void forceStream(@Nullable String videoId) {
		forcedStreamId = videoId;
		forcedStreamUntil = android.os.SystemClock.uptimeMillis() + FORCED_STREAM_MS;
	}

	/** {@code videoId} is still what is watched: if it was streamed on purpose it goes on so, however long it takes. */
	public static void keepForcedStream(@Nullable String videoId) {
		if ((videoId != null) && videoId.equals(forcedStreamId)) {
			forcedStreamUntil = android.os.SystemClock.uptimeMillis() + FORCED_STREAM_MS;
		}
	}

	public static void clearForcedStream() {
		forcedStreamId = null;
	}

	/** Whether {@code videoId} is being streamed although it is downloaded (see {@link #forceStream}). */
	public static boolean isForcedStream(@Nullable String videoId) {
		return (videoId != null) && videoId.equals(forcedStreamId) &&
				(android.os.SystemClock.uptimeMillis() < forcedStreamUntil);
	}

	/** Whether {@code videoId} has a downloaded file, whether or not it is streamed right now. */
	public static boolean hasCopy(@Nullable String videoId) {
		return YtDownloads.get().isDownloaded(videoId) && (YtDownloads.get().getFile(videoId) != null);
	}

	/**
	 * Whether {@code videoId} plays from its downloaded copy: always when there is one, so a video
	 * that was downloaded never uses the internet again -- the point of downloading it.
	 */
	public static boolean useLocal(@Nullable String videoId) {
		if ((videoId != null) && videoId.equals(forcedStreamId) &&
				(android.os.SystemClock.uptimeMillis() < forcedStreamUntil)) {
			return false;
		}
		// A file that has gone (deleted by hand, being fetched again) is no copy: the video is
		// streamed rather than handed to a player as the address of its watch page.
		return YtDownloads.get().isDownloaded(videoId) && (YtDownloads.get().getFile(videoId) != null);
	}

	/** The downloaded file of {@code videoId}, or null. */
	@Nullable
	public static VirtualResource getResource(@Nullable String videoId) {
		File f = YtDownloads.get().getFile(videoId);
		return (f == null) ? null : LocalFileSystem.getInstance().getFile(f);
	}

	/**
	 * Plays {@code item} from its downloaded copy if {@link #useLocal} says so. False if it isn't
	 * a downloaded video or should be streamed, so the caller carries on as usual.
	 */
	public static boolean tryPlayLocal(MainActivityDelegate a, PlayableItem item, long pos) {
		return tryPlayLocal(a, item, pos, true);
	}

	/** @param show whether a song with no picture brings the Music tab up, or the tab shown stays */
	private static boolean tryPlayLocal(MainActivityDelegate a, PlayableItem item, long pos, boolean show) {
		String id = YtDownloads.videoIdOf(item);
		if (!useLocal(id)) return false;
		YtDownloads.Entry e = YtDownloads.get().getEntry(id);
		DiagnosticLog.log(LogCat.YTDL, "playing the downloaded copy", "id=" + id, "pos=" + pos);
		silenceYoutubePage(a);
		if (pos > 0) item.getPrefs().setPositionPref(pos);

		if ((e != null) && e.video) {
			// The picture: fullscreen, like a local video. The item points at the file by now, see
			// the class comment.
			// From a tab that cannot show video (YouTube's, say): fullscreen over it would leave that
			// tab's bars and page behind it. Downloads is where a downloaded video plays from.
			if (!(a.getActiveFragment() instanceof me.aap.fermata.ui.fragment.MainActivityFragment f &&
					f.isVideoModeSupported())) {
				a.showFragment(R.id.downloads_addon);
			}
			a.getBody().playLocalVideo(item);
		} else if (MusicPlayer.isEnabled()) {
			// Just the sound: the Music tab, like a track.
			MusicPlayer.play(a, item, show, pos);
		} else {
			a.getMediaServiceBinder().playItem(item);
		}
		return true;
	}

	/** Whether {@code item} is a YouTube video that plays from its downloaded copy. */
	public static boolean isDownloadedYoutube(@Nullable PlayableItem item) {
		return useLocal(YtDownloads.videoIdOf(item));
	}

	/**
	 * Same, from where the page's player is (the connection gave out, or the page went on with a video that is downloaded). The
	 * tab shown stays, unless it is the video that goes.
	 */
	public static void switchToDownloaded(MainActivityDelegate a, PlayableItem item, long pos) {
		if (!tryPlayLocal(a, item, pos, MusicPlayer.showsVideoPage(a))) {
			TopToast.show(R.drawable.download, R.string.ytdl_not_downloaded);
			return;
		}
		TopToast.show(R.drawable.download, R.string.ytdl_playing_offline_copy);
	}

	/** Whether there's any downloaded video to play. */
	public static boolean hasDownloaded() {
		return !YtDownloads.get().getDownloaded().isEmpty();
	}

	/**
	 * Plays everything that's been downloaded, in the order it was downloaded, as a queue: the
	 * "Play downloaded" button of the network warning. False if there's nothing.
	 */
	public static boolean playAllDownloaded(MainActivityDelegate a) {
		List<YtDownloads.Entry> list = YtDownloads.get().getDownloaded();
		if (list.isEmpty()) return false;
		DiagnosticLog.log(LogCat.YTDL, "playing all downloads", "count=" + list.size());

		List<PlayableItem> items = new ArrayList<>(list.size());
		resolve(a, list, 0, items);
		return true;
	}

	/** The same with no window of the app (only Android Auto's own media screen). */
	public static boolean playAllDownloaded(me.aap.fermata.media.service.MediaSessionCallback cb) {
		List<String> ids = new ArrayList<>();
		for (YtDownloads.Entry e : YtDownloads.get().getDownloaded()) ids.add(e.videoId);
		if (ids.isEmpty()) return false;
		DiagnosticLog.log(LogCat.YTDL, "playing all downloads", "count=" + ids.size());
		resolveIds(cb.getMediaLib(), ids, 0, new ArrayList<>(ids.size()), l -> {
			if (!l.isEmpty()) MusicPlayer.playList(cb, l, 0);
		});
		return true;
	}

	/**
	 * The library items of the downloaded videos {@code ids}, in that order (any that can't be
	 * resolved left out), handed to {@code done} on the main thread -- what a list of downloads is
	 * played as a queue from.
	 */
	public static void resolveAll(MainActivityDelegate a, List<String> ids,
																Consumer<List<PlayableItem>> done) {
		resolveIds(a.getLib(), ids, 0, new ArrayList<>(ids.size()), done);
	}

	private static void resolveIds(me.aap.fermata.media.lib.MediaLib lib, List<String> ids, int i,
																 List<PlayableItem> out, Consumer<List<PlayableItem>> done) {
		if (i == ids.size()) {
			done.accept(out);
			return;
		}

		lib.getItem(YtDownloads.ID_PREFIX + ids.get(i)).main().onCompletion((it, err) -> {
			if ((err == null) && (it instanceof PlayableItem pi)) out.add(pi);
			resolveIds(lib, ids, i + 1, out, done);
		});
	}

	private static void resolve(MainActivityDelegate a, List<YtDownloads.Entry> list, int i,
															List<PlayableItem> out) {
		if (i == list.size()) {
			if (out.isEmpty()) return;
			silenceYoutubePage(a);
			MusicPlayer.playInstead(a, out, 0);
			return;
		}

		a.getLib().getItem(YtDownloads.ID_PREFIX + list.get(i).videoId).main().onCompletion((it, err) -> {
			if ((err == null) && (it instanceof PlayableItem pi)) out.add(pi);
			resolve(a, list, i + 1, out);
		});
	}

	/** The YouTube page's player must be told to stop: its engine's close() leaves it playing. */
	private static void silenceYoutubePage(MainActivityDelegate a) {
		MediaEngine eng = a.getMediaSessionCallback().getEngine();
		if ((eng != null) && (eng.getId() == MediaPrefs.MEDIA_ENG_YT)) eng.yieldToLocal();
	}
}
