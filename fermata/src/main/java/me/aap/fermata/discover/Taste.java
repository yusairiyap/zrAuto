package me.aap.fermata.discover;

import static me.aap.utils.async.Completed.completedVoid;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.ToDoubleFunction;

import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.addon.FermataAddon;
import me.aap.fermata.addon.VideoTitleCache;
import me.aap.fermata.addon.music.MusicTrackItem;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.lib.MediaLib.BrowsableItem;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.ytdl.YtDownloads;
import me.aap.utils.async.Async;
import me.aap.utils.async.FutureSupplier;

/**
 * What the user listens to, from what is on the phone only: the YouTube songs they played (more often and lately counts more),
 * and the ones in Favorites, playlists and downloads. New releases, the moods and the genres go by it.
 */
final class Taste {
	static final Taste NONE = new Taste(new HashMap<>());
	private static final int MAX_ARTISTS = 30;
	private static final long LATELY_MS = 21L * 24 * 60 * 60_000;
	/** The songs, the ones listened to most first. */
	final List<Liked> songs;
	/** The names of their artists, most first. */
	final List<String> artists = new ArrayList<>();

	/** A song the user likes, and how much. */
	static final class Liked {
		final String videoId;
		@Nullable
		String artist;
		int score;

		Liked(String videoId, @Nullable String artist, int score) {
			this.videoId = videoId;
			this.artist = artist;
			this.score = score;
		}
	}

	interface Collector {
		void add(String videoId, @Nullable String artist, int score);
	}

	private Taste(Map<String, Liked> liked) {
		songs = new ArrayList<>(liked.values());
		Collections.sort(songs, (a, b) -> (a.score != b.score) ? Integer.compare(b.score, a.score) : a.videoId.compareTo(b.videoId));
		Map<String, Integer> scores = new HashMap<>();
		Map<String, String> names = new HashMap<>();
		for (Liked l : songs) {
			if (l.artist == null) continue;
			String key = l.artist.toLowerCase(Locale.ROOT);
			names.putIfAbsent(key, l.artist);
			scores.merge(key, l.score, Integer::sum);
		}
		List<String> keys = new ArrayList<>(scores.keySet());
		Collections.sort(keys, (a, b) -> scores.get(a).equals(scores.get(b)) ? a.compareTo(b) : Integer.compare(scores.get(b), scores.get(a)));
		for (String k : keys) if (artists.size() < MAX_ARTISTS) artists.add(names.get(k));
	}

	/** Asks for all of it. On the main thread; never fails. */
	static FutureSupplier<Taste> of(MediaLib lib) {
		Map<String, Liked> liked = new HashMap<>();
		return collect(lib, collector(liked)).map(v -> withLately(liked)).ifFail(err -> withLately(liked));
	}

	/** What the play history alone tells, at once. */
	static Taste ofHistory() {
		Map<String, Liked> liked = new HashMap<>();
		history(collector(liked));
		return withLately(liked);
	}

	private static Collector collector(Map<String, Liked> to) {
		return (id, artist, score) -> {
			String name = MusicTrackItem.cleanArtist(artist);
			if (name != null) name = name.trim();
			Liked l = to.get(id);
			if (l == null) to.put(id, new Liked(id, ((name == null) || name.isEmpty()) ? null : name, score));
			else {
				l.score += score;
				if ((l.artist == null) && (name != null) && !name.isEmpty()) l.artist = name;
			}
		};
	}

	/** What is listened to these days counts twice. */
	private static Taste withLately(Map<String, Liked> liked) {
		long since = System.currentTimeMillis() - LATELY_MS;
		for (Song s : PlayHistory.get().list()) {
			Liked l = (Math.abs(s.time) < since) ? null : liked.get(String.valueOf(s.videoId()));
			if (l != null) l.score *= 2;
		}
		return new Taste(liked);
	}

	boolean isEmpty() {
		return songs.isEmpty();
	}

	/**
	 * {@code max} songs to make a station from, others each time: the more a song is listened to the likelier, times what
	 * {@code fits} says of it. As many artists as can be: a station of one is what a song's own radio is for.
	 */
	List<Liked> seeds(ToDoubleFunction<Liked> fits, Random random, int max) {
		Map<Liked, Double> at = new HashMap<>();
		// Weighted, without putting back: the highest u^(1/w) are drawn.
		for (Liked l : songs) at.put(l, Math.pow(random.nextDouble(), 1d / (Math.max(1, l.score) * fits.applyAsDouble(l))));
		List<Liked> all = new ArrayList<>(songs);
		Collections.sort(all, (a, b) -> Double.compare(at.get(b), at.get(a)));
		List<Liked> l = new ArrayList<>(max);
		List<Liked> again = new ArrayList<>();
		Set<String> had = new HashSet<>();
		for (Liked s : all) {
			if (l.size() == max) break;
			if ((s.artist == null) || had.add(s.artist.toLowerCase(Locale.ROOT))) l.add(s);
			else again.add(s);
		}
		for (Liked s : again) if (l.size() < max) l.add(s);
		return l;
	}

	// ---- Where from ----

	private static void history(Collector to) {
		for (Song s : PlayHistory.get().list()) if (s.videoId() != null) to.add(s.videoId(), s.artist, Math.min(6, s.plays));
	}

	/** Tells {@code to} every song the user has, once for each place it is in. Never fails. */
	static FutureSupplier<Void> collect(MediaLib lib, Collector to) {
		history(to);
		for (YtDownloads.Entry e : YtDownloads.get().getDownloaded()) if (e.videoId != null) to.add(e.videoId, e.artist, 1);
		// A failed read of one of them leaves the others to go by.
		return addAll(to, lib.getFavorites(), 2)
				.then(v -> lib.getPlaylists().getUnsortedChildren())
				.then(l -> Async.forEach(i -> (i instanceof BrowsableItem b) ? addAll(to, b, 1) : completedVoid(), new ArrayList<>(l)))
				.map(v -> (Void) null).ifFail(err -> null);
	}

	private static FutureSupplier<Void> addAll(Collector to, BrowsableItem list, int score) {
		return list.getUnsortedChildren().map(l -> {
			for (Item i : l) {
				if (!(i instanceof PlayableItem p)) continue;
				String id = YtDownloads.videoIdOf(p);
				if (id == null) continue;
				VideoTitleCache.VideoInfo vi = cached(id);
				to.add(id, (vi == null) ? null : vi.artist, score);
			}
			return (Void) null;
		}).ifFail(err -> null);
	}

	@Nullable
	private static VideoTitleCache.VideoInfo cached(String videoId) {
		for (FermataAddon a : AddonManager.get().getAddons()) {
			if (a instanceof VideoTitleCache c) return c.getCachedVideoInfo(videoId);
		}
		return null;
	}
}
