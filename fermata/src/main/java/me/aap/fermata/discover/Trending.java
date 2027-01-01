package me.aap.fermata.discover;

import android.os.SystemClock;

import java.util.ArrayList;
import java.util.List;

import me.aap.fermata.spotify.SpotifyImportModel.Video;
import me.aap.fermata.spotify.YoutubeMusic;
import me.aap.utils.app.App;
import me.aap.utils.async.Completed;
import me.aap.utils.async.FutureSupplier;

/** What is trending in music on YouTube, asked for when it is looked at and kept for an hour. */
public final class Trending {
	private static final long FRESH_MS = 3600_000L;
	private static List<Song> songs = new ArrayList<>();
	private static long at;

	private Trending() {
	}

	public static synchronized List<Song> cached() {
		return new ArrayList<>(songs);
	}

	/** Completes on the main thread. */
	public static FutureSupplier<List<Song>> load() {
		return load(false);
	}

	/** {@code force}: asked for anew, however fresh the list is. */
	public static FutureSupplier<List<Song>> load(boolean force) {
		synchronized (Trending.class) {
			if (!force && !songs.isEmpty() && ((SystemClock.elapsedRealtime() - at) < FRESH_MS)) return Completed.completed(cached());
		}
		return App.get().getExecutor().submitTask(() -> {
			List<Song> l = new ArrayList<>();
			for (Video v : YoutubeMusic.trending()) l.add(Song.of(v, 0));
			synchronized (Trending.class) {
				if (!l.isEmpty()) {
					songs = l;
					at = SystemClock.elapsedRealtime();
				}
				return cached();
			}
		}).main();
	}
}
