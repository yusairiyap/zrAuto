package me.aap.fermata.discover;

import static me.aap.utils.async.Completed.completedVoid;

import android.content.Context;
import android.net.ConnectivityManager;

import androidx.annotation.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.addon.FermataAddon;
import me.aap.fermata.addon.VideoTitleCache;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.addon.music.MusicTrackItem;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.lib.MediaLib.BrowsableItem;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.spotify.SpotifyImportModel.Video;
import me.aap.fermata.spotify.YoutubeChannel;
import me.aap.fermata.spotify.YoutubeMusic;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.fermata.util.NetworkState;
import me.aap.fermata.util.PlaybackCalm;
import me.aap.fermata.ytdl.YtDownloads;
import me.aap.utils.app.App;
import me.aap.utils.async.Async;
import me.aap.utils.async.FutureSupplier;

/**
 * "New releases for you": what the channels the user listens to most (from the play history, Favorites, the playlists and the
 * downloads) have put out in the last weeks, newest first. Looked for about twice a day, from each channel's public feed; the
 * list is kept, so it shows at once and without a connection. With nothing to go by yet, the new music videos YouTube Music features.
 */
public final class NewReleases extends SongStore {
	private static final String KEY_TIME = "time";
	private static final String KEY_GENERAL = "general";
	private static final String CHANNEL = "ch:";
	private static final long FRESH_MS = 12 * 3600_000L;
	private static final long RETRY_MS = 10 * 60_000L;
	private static final long MAX_AGE_MS = 35L * 24 * 3600_000L;
	private static final int MAX_ARTISTS = 25;
	private static final int PER_ARTIST = 2;
	private static final int MAX = 40;
	private static final Pattern NOT_A_SONG = Pattern.compile(
			"\\b(live (at|from|in|on|session)|reaction|teaser|trailer|interview|behind the scenes|making of|podcast|episode|" +
					"vlog|tutorial|unboxing|review|shorts|livestream|full album|karaoke)\\b|#shorts",
			Pattern.CASE_INSENSITIVE);
	private static final NewReleases instance = new NewReleases();
	private boolean loading;
	private long triedAt;

	private NewReleases() {
		super("new_releases");
	}

	public static NewReleases get() {
		return instance;
	}

	/** An artist the user listens to: how much, and one of their videos, which leads to the channel. */
	static final class Artist {
		final String name;
		final String videoId;
		int score;

		Artist(String name, String videoId) {
			this.name = name;
			this.videoId = videoId;
		}
	}

	public boolean isLoading() {
		return loading;
	}

	/** Whether the list is what YouTube Music features rather than picked from what the user listens to. */
	public boolean isGeneral() {
		return prefs().getBoolean(KEY_GENERAL, false);
	}

	/**
	 * Looks for new releases if it is time to, on a connection that allows it; {@code force}: the user asked. Called on the
	 * main thread; the listeners are told when it starts and when it is done.
	 */
	public void refresh(MediaLib lib, boolean force) {
		if (loading || !MusicPlayer.hasYoutube() || !NetworkState.isOnline()) return;
		if (!force) {
			long now = System.currentTimeMillis();
			long age = now - prefs().getLong(KEY_TIME, 0);
			if ((age >= 0) && (age < FRESH_MS)) return;
			if ((now - triedAt) < RETRY_MS) return;
			// The first list is worth its few hundred KB anywhere; after that it waits for Wi-Fi.
			if (!isEmpty() && DiscoverPrefs.is(DiscoverPrefs.NEW_WIFI_ONLY) && isMetered(lib.getContext())) return;
		}
		loading = true;
		triedAt = System.currentTimeMillis();
		changed();
		Map<String, Artist> artists = new HashMap<>();
		collect(lib, artists).onCompletion((v, err) -> App.get().getExecutor().submitTask(() -> {
			// Never while a song is starting: its page needs the connection and the CPU.
			if (!force) PlaybackCalm.awaitSteady(20_000);
			return load(best(artists), force);
		}).main().onCompletion((found, ex) -> {
			loading = false;
			if (ex != null) DiagnosticLog.w(LogCat.YT, "new releases failed", ex);
			changed();
		}));
	}

	private static boolean isMetered(Context ctx) {
		ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
		return (cm == null) || cm.isActiveNetworkMetered();
	}

	// ---- Whose ----

	private static FutureSupplier<Void> collect(MediaLib lib, Map<String, Artist> artists) {
		for (Song s : PlayHistory.get().list()) add(artists, s.videoId(), s.artist, Math.min(6, s.plays));
		for (YtDownloads.Entry e : YtDownloads.get().getDownloaded()) add(artists, e.videoId, e.artist, 1);
		// A failed read of one of them leaves the others to go by.
		return addAll(artists, lib.getFavorites(), 2)
				.then(v -> lib.getPlaylists().getUnsortedChildren())
				.then(l -> Async.forEach(i -> (i instanceof BrowsableItem b) ? addAll(artists, b, 1) : completedVoid(), new ArrayList<>(l)))
				.map(v -> (Void) null).ifFail(err -> null);
	}

	private static FutureSupplier<Void> addAll(Map<String, Artist> artists, BrowsableItem list, int score) {
		return list.getUnsortedChildren().map(l -> {
			for (Item i : l) {
				if (!(i instanceof PlayableItem p)) continue;
				String id = YtDownloads.videoIdOf(p);
				if (id == null) continue;
				VideoTitleCache.VideoInfo vi = cached(id);
				if (vi != null) add(artists, id, vi.artist, score);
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

	static void add(Map<String, Artist> artists, @Nullable String videoId, @Nullable String artist, int score) {
		String name = MusicTrackItem.cleanArtist(artist);
		if ((videoId == null) || (name == null) || name.trim().isEmpty()) return;
		artists.computeIfAbsent(name.trim().toLowerCase(Locale.ROOT), k -> new Artist(name.trim(), videoId)).score += score;
	}

	static List<Artist> best(Map<String, Artist> artists) {
		List<Artist> l = new ArrayList<>(artists.values());
		Collections.sort(l, (a, b) -> (a.score != b.score) ? Integer.compare(b.score, a.score) : a.name.compareTo(b.name));
		return (l.size() > MAX_ARTISTS) ? new ArrayList<>(l.subList(0, MAX_ARTISTS)) : l;
	}

	// ---- What ----

	private Void load(List<Artist> artists, boolean force) throws IOException {
		long now = System.currentTimeMillis();
		List<YoutubeChannel.Release> found = new ArrayList<>();
		int failed = 0;
		for (Artist a : artists) {
			try {
				String ch = channelOf(a);
				if (ch != null) found.addAll(pick(YoutubeChannel.latest(ch), now));
			} catch (IOException ex) {
				// The connection is gone, or YouTube has had enough of it: not one after the other for all of them.
				if (++failed >= 4) break;
			}
			if (!force) PlaybackCalm.awaitSteady(20_000);
		}
		if (found.isEmpty() && (failed > 0) && !isEmpty()) throw new IOException("No feed answered");

		boolean general = found.isEmpty();
		List<Song> songs = new ArrayList<>();
		if (general) {
			for (Video v : YoutubeMusic.newVideos()) songs.add(Song.of(v, now));
		} else {
			Collections.sort(found, (a, b) -> Long.compare(b.published, a.published));
			Set<String> seen = new HashSet<>();
			for (YoutubeChannel.Release r : found) {
				// The same song from an artist's own channel and from their "- Topic" one.
				if (seen.add(sameSong(r.video))) songs.add(Song.of(r.video, r.published));
			}
		}
		if (songs.size() > MAX) songs = new ArrayList<>(songs.subList(0, MAX));
		DiagnosticLog.log(LogCat.YT, "new releases", "artists=" + artists.size(), "found=" + songs.size(), "failed=" + failed, "general=" + general);
		if (songs.isEmpty()) return null;
		prefs().edit().putLong(KEY_TIME, now).putBoolean(KEY_GENERAL, general).apply();
		save(songs);
		return null;
	}

	/** The artist's channel id: remembered, since it takes a request of its own and never changes. */
	@Nullable
	private String channelOf(Artist a) {
		String key = CHANNEL + a.name.toLowerCase(Locale.ROOT);
		String id = prefs().getString(key, null);
		if (id != null) return id.isEmpty() ? null : id;
		YoutubeChannel c = YoutubeChannel.ofVideo(a.videoId);
		if ((c == null) || (c.id == null)) return null;
		prefs().edit().putString(key, c.id).apply();
		return c.id;
	}

	/** The ones of a channel worth showing: recent, songs as far as their titles tell, and not a whole album of them. */
	static List<YoutubeChannel.Release> pick(List<YoutubeChannel.Release> latest, long now) {
		Map<String, YoutubeChannel.Release> l = new LinkedHashMap<>();
		for (YoutubeChannel.Release r : latest) {
			if ((now - r.published) > MAX_AGE_MS) continue;
			if (NOT_A_SONG.matcher(r.video.title).find()) continue;
			l.putIfAbsent(sameSong(r.video), r);
			if (l.size() >= PER_ARTIST) break;
		}
		return new ArrayList<>(l.values());
	}

	/** Equal for the versions of one song (its video, lyric video, audio, visualizer). */
	private static String sameSong(Video v) {
		String t = MusicTrackItem.titleWithoutArtist(v.title, v.channel);
		t = t.replaceAll("\\(.*?\\)|\\[.*?]", " ").toLowerCase(Locale.ROOT);
		t = t.replaceAll("\\b(official|lyrics?|music|video|audio|visuali[sz]er|mv|m/v|hd|4k)\\b", " ").replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
		return t.isEmpty() ? v.videoId : t;
	}
}
