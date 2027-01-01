package me.aap.fermata.ytcaptions;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import java.io.IOException;
import java.util.Map;

import me.aap.fermata.R;
import me.aap.fermata.addon.VideoTitleCache;
import me.aap.fermata.discover.Song;
import me.aap.fermata.discover.SongName;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.fermata.util.NetworkState;
import me.aap.fermata.ytcaptions.YtCaptions.Result;
import me.aap.fermata.ytdl.YtDownloads;
import me.aap.utils.app.App;

/**
 * Where the lyrics come from: the captions of the YouTube video, or LRCLIB ({@link LrcLib}). Settings &gt; Lyrics has the one for all
 * songs ({@link MainActivityPrefs#LYRICS_SOURCE}), the lyrics' own menu another one for the song that plays, which is remembered.
 * The captions over fullscreen video have nothing to do with it: they are always YouTube's.
 */
public enum LyricsSource {
	/** Captions somebody wrote, else LRCLIB's, else the ones YouTube's speech recognition made (which mishears singing a lot). */
	AUTO(R.string.lyrics_source_auto),
	YOUTUBE(R.string.lyrics_source_youtube),
	LRCLIB(R.string.lyrics_source_lrclib);

	private static final int MAX = 500;
	@StringRes
	public final int title;

	LyricsSource(@StringRes int title) {
		this.title = title;
	}

	private static LyricsSource at(int i) {
		return ((i >= 0) && (i < values().length)) ? values()[i] : AUTO;
	}

	/** The one for all songs. */
	@NonNull
	public static LyricsSource general() {
		return at(MainActivityPrefs.get().getIntPref(MainActivityPrefs.LYRICS_SOURCE));
	}

	private static SharedPreferences chosen() {
		return App.get().getSharedPreferences("lyrics_source", Context.MODE_PRIVATE);
	}

	/** The one for the song {@code key} ({@link #keyOf}). */
	@NonNull
	public static LyricsSource of(@NonNull String key) {
		int i = chosen().getInt(key, -1);
		return (i < 0) ? general() : at(i);
	}

	/** {@code s} for this song only; what is for all songs anyway is not kept. */
	public static void choose(@NonNull String key, @NonNull LyricsSource s) {
		SharedPreferences p = chosen();
		SharedPreferences.Editor e = p.edit();
		if (s == general()) {
			e.remove(key);
		} else {
			Map<String, ?> all = p.getAll();
			// Nobody gets here by hand; any one goes.
			if (all.size() >= MAX) e.remove(all.keySet().iterator().next());
			e.putInt(key, s.ordinal());
		}
		e.apply();
	}

	/** What lyrics are kept under: the video's id, or the id of what plays from elsewhere. Null when nothing does. */
	@Nullable
	static String keyOf(@Nullable PlayableItem i) {
		String id = YtDownloads.videoIdOf(i);
		if (id != null) return id;
		Song s = ((i == null) || i.isStream()) ? null : Song.of(i);
		return (s == null) ? null : ("item:" + s.id);
	}

	static boolean isVideo(String key) {
		return !key.startsWith("item:");
	}

	/** The lyrics of a song from {@code src}. Blocking. {@code name}: null when it was not known yet what it is called. */
	static Result load(String key, @Nullable SongName name, LyricsSource src, String lang, boolean auto) throws IOException {
		boolean video = isVideo(key);
		IOException failed = null;
		Result yt = YtCaptions.NONE;
		if (video && (src != LRCLIB)) {
			try {
				yt = CaptionsHub.youtube(key, lang, auto);
			} catch (IOException ex) {
				if (src == YOUTUBE) throw ex;
				failed = ex;
			}
			if ((src == YOUTUBE) || (!yt.isEmpty() && (yt.track != null) && !yt.track.generated)) return yt;
		}
		// Only YouTube's wanted: nobody else is asked about a file either.
		if (src == YOUTUBE) return YtCaptions.NONE;
		if (!NetworkState.isOnline()) {
			if (yt.isEmpty() && (failed == null)) failed = new IOException("No connection");
		} else if ((name == null) && video && ((name = nameOf(key)) == null)) {
			// Not "no lyrics", which would be kept.
			if (yt.isEmpty() && (failed == null)) failed = new IOException("The title is not known yet");
		} else if (name != null) {
			try {
				Result r = LrcLib.load(name);
				// Words without times do not beat captions that follow the song.
				if (!r.isEmpty() && (r.timed || yt.isEmpty())) return YtCaptions.withExtras(key, r);
				if (yt.isEmpty()) failed = null;
			} catch (IOException ex) {
				DiagnosticLog.w(LogCat.CAPTIONS, "lrclib failed", "title=" + name.title(), ex);
				if (yt.isEmpty()) failed = ex;
			}
		}
		if (yt.isEmpty() && (failed != null)) throw failed;
		return yt;
	}

	/** The page tells a video's title a moment after it began. */
	@Nullable
	private static SongName nameOf(String videoId) {
		VideoTitleCache c = VideoTitleCache.get();
		if (c == null) return null;
		for (int i = 0; i < 5; i++) {
			String t = c.getCachedTitle(videoId);
			if ((t != null) && !t.isEmpty() && !t.equals(videoId)) {
				VideoTitleCache.VideoInfo v = c.getCachedVideoInfo(videoId);
				return SongName.of(t, (v == null) ? null : v.artist, (v == null) ? 0 : Math.max(0, v.durationMs));
			}
			try {
				Thread.sleep(1000);
			} catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
				return null;
			}
		}
		return null;
	}
}
