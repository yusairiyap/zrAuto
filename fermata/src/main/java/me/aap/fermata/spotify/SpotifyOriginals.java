package me.aap.fermata.spotify;

import static me.aap.utils.async.Completed.completedNull;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;

import me.aap.fermata.addon.VideoTitleCache;
import me.aap.fermata.addon.VideoTitleCache.VideoInfo;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.lib.MediaLib.Playlist;
import me.aap.fermata.spotify.SpotifyImportModel.Track;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.fermata.util.NetworkState;
import me.aap.utils.app.App;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.function.Supplier;
import me.aap.utils.log.Log;
import me.aap.utils.pref.PreferenceStore.Pref;

/**
 * The Spotify track each YouTube video of an imported or synced playlist was found for: what the song is really called, whatever
 * its video's title says. Written by the import and the sync, carried over when the video is replaced, shown (and searched by) by
 * "Find alternatives".
 * <p>
 * Playlists imported before this was kept have none. Those are told from the Spotify playlist once it is read again (by any sync,
 * or by {@link #lookUp}), see {@link #match}: only where it is clear which track a video stands for, never a guess.
 */
public final class SpotifyOriginals {
	/** Flat {videoId, title, artists, album, durationMs, cover, uri} groups. The name's start puts it in a backup's Library part. */
	private static final Pref<Supplier<String[]>> STORE = Pref.sa("SPOTIFY_SYNC_SONGS");
	private static final int FIELDS = 7;
	/** The same without cover and uri, as a test build of 1.0.0 kept them. */
	private static final Pref<Supplier<String[]>> OLD_STORE = Pref.sa("SPOTIFY_SYNC_ORIGINALS");
	private static final int OLD_FIELDS = 5;
	/** Flat {videoId, key} pairs: tracks whose video is another track's too: one search found it for both. */
	private static final Pref<Supplier<String[]>> TWINS = Pref.sa("SPOTIFY_SYNC_TWINS");
	/** Never changed, only replaced. */
	@Nullable
	private static volatile Map<String, Track> originals;
	/** The Spotify playlists read by {@link #lookUp} since the app started: once each is enough. */
	private static final Set<String> asked = new HashSet<>();

	private SpotifyOriginals() {
	}

	/** The Spotify track {@code videoId} was found for; null if it isn't from Spotify, or not known. */
	@Nullable
	public static Track get(@Nullable String videoId) {
		return ((videoId == null) || videoId.isEmpty()) ? null : all().get(videoId);
	}

	/** {@code videoId} was chosen by the user as the video of {@code t}. */
	public static void set(String videoId, Track t) {
		Track known = get(videoId);
		// Still another one's too, in another playlist maybe.
		if ((known != null) && !SpotifyPlaylistSync.key(known).equals(SpotifyPlaylistSync.key(t))) {
			addTwin(videoId, SpotifyPlaylistSync.key(known));
		}
		save(Collections.singletonMap(videoId, t), true);
	}

	/** videoId to its track; what is known already stays. */
	static void add(Map<String, Track> found) {
		save(found, false);
		found.forEach((id, t) -> {
			String key = SpotifyPlaylistSync.key(t);
			if (!key.equals(SpotifyPlaylistSync.key(get(id)))) addTwin(id, key);
		});
	}

	private static Map<String, Track> all() {
		Map<String, Track> m = originals;
		if (m != null) return m;
		synchronized (SpotifyOriginals.class) {
			if ((m = originals) != null) return m;
			String[] a = SpotifyPrefs.store().getStringArrayPref(STORE);
			int fields = FIELDS;
			if (a.length == 0) {
				a = SpotifyPrefs.store().getStringArrayPref(OLD_STORE);
				fields = OLD_FIELDS;
			}
			m = new LinkedHashMap<>(a.length / 2);
			for (int i = 0; i <= a.length - fields; i += fields) {
				long dur;
				try {
					dur = Long.parseLong(a[i + 4]);
				} catch (NumberFormatException ex) {
					dur = -1;
				}
				Track t = new Track(a[i + 1], a[i + 2], dur);
				t.album = a[i + 3].isEmpty() ? null : a[i + 3];
				if (fields == FIELDS) {
					t.imageUrl = a[i + 5].isEmpty() ? null : a[i + 5];
					t.uri = a[i + 6].isEmpty() ? null : a[i + 6];
				}
				m.put(a[i], t);
			}
			return originals = m;
		}
	}

	private static synchronized void save(Map<String, Track> found, boolean replace) {
		Map<String, Track> m = null;
		for (Map.Entry<String, Track> e : found.entrySet()) {
			if (!replace && all().containsKey(e.getKey())) continue;
			if (m == null) m = new LinkedHashMap<>(all());
			// The last one is the video a track has now, see videoOf().
			m.remove(e.getKey());
			m.put(e.getKey(), e.getValue());
		}
		if (m == null) return;

		String[] a = new String[m.size() * FIELDS];
		int i = 0;
		for (Map.Entry<String, Track> e : m.entrySet()) {
			Track t = e.getValue();
			a[i++] = e.getKey();
			a[i++] = t.title;
			a[i++] = t.artists;
			a[i++] = (t.album == null) ? "" : t.album;
			a[i++] = String.valueOf(t.durationMs);
			a[i++] = (t.imageUrl == null) ? "" : t.imageUrl;
			a[i++] = (t.uri == null) ? "" : t.uri;
		}
		originals = m;
		SpotifyPrefs.store().applyStringArrayPref(STORE, a);
	}

	/** For tests: as after a start of the app. */
	static synchronized void forget() {
		originals = null;
		asked.clear();
	}

	/** The video a track had last (the one the user chose for it, if they did); null if it never had one. */
	@Nullable
	static String videoOf(String key) {
		String id = null;
		for (Map.Entry<String, Track> e : all().entrySet()) {
			if (key.equals(SpotifyPlaylistSync.key(e.getValue()))) id = e.getKey();
		}
		return id;
	}

	/** {@code videoId} is the video of the track {@code key} as well. */
	static synchronized void addTwin(String videoId, String key) {
		String[] a = SpotifyPrefs.store().getStringArrayPref(TWINS);
		for (int i = 0; i < a.length - 1; i += 2) if (a[i].equals(videoId) && a[i + 1].equals(key)) return;
		String[] b = Arrays.copyOf(a, a.length + 2);
		b[a.length] = videoId;
		b[a.length + 1] = key;
		SpotifyPrefs.store().applyStringArrayPref(TWINS, b);
	}

	/** The keys of the tracks {@link #addTwin} was called with for {@code videoId}. */
	static List<String> twinsOf(String videoId) {
		String[] a = SpotifyPrefs.store().getStringArrayPref(TWINS);
		List<String> keys = new ArrayList<>(1);
		for (int i = 0; i < a.length - 1; i += 2) if (a[i].equals(videoId)) keys.add(a[i + 1]);
		return keys;
	}

	/** Which tracks a local playlist has now, as far as its songs tell. */
	static final class Presence {
		private final Set<String> here = new HashSet<>();
		/** Tracks that had a video once, in this playlist or another. */
		private final Set<String> stored = new HashSet<>();
		/** Songs whose track isn't known. */
		private final List<S> open = new ArrayList<>();

		/** Call after {@link #learn}. */
		Presence(List<Song> songs) {
			Set<String> ids = new HashSet<>();
			for (Song s : songs) {
				ids.add(s.videoId());
				Track t = get(s.videoId());
				if (t == null) open.add(new S(s));
				else here.add(SpotifyPlaylistSync.key(t));
			}
			for (Track t : all().values()) stored.add(SpotifyPlaylistSync.key(t));
			String[] a = SpotifyPrefs.store().getStringArrayPref(TWINS);
			for (int i = 0; i < a.length - 1; i += 2) if (ids.contains(a[i])) here.add(a[i + 1]);
		}

		/** Whether the track with this {@link SpotifyPlaylistSync#key} is in the playlist for certain. */
		boolean isKnown(String key) {
			return here.contains(key);
		}

		/** Whether one of the playlist's unknown songs may well be {@code track}. */
		boolean mayHave(Track track) {
			if (open.isEmpty()) return false;
			T t = new T(track, false);
			for (S s : open) if (contains(s.title, t.core) || t.sameAlbum(s)) return true;
			return false;
		}

		/** For one that isn't: whether that is certain, with no unknown song left that could be it under quite another name. */
		boolean isSurelyGone(String key) {
			return open.isEmpty() || stored.contains(key);
		}
	}

	// ---- Songs from before the originals were kept ----

	/** A video of a local playlist, with what may tell its track. */
	record Song(String videoId, String title, @Nullable String channel, @Nullable String album) {
	}

	/** The YouTube video an entry of a playlist is; null for anything else. */
	@Nullable
	static String videoIdOf(Item i) {
		String id = (i instanceof PlayableItem pi) ? pi.getOrigId() : null;
		return ((id == null) || !id.startsWith(VideoTitleCache.YOUTUBE_ID_PREFIX)) ? null :
				id.substring(VideoTitleCache.YOUTUBE_ID_PREFIX.length());
	}

	/** Main thread: the YouTube videos among a playlist's {@code children}. */
	static List<Song> songsOf(Collection<? extends Item> children) {
		VideoTitleCache cache = VideoTitleCache.get();
		List<Song> songs = new ArrayList<>(children.size());
		for (Item i : children) {
			String id = videoIdOf(i);
			if (id == null) continue;
			// The album is only ever Spotify's: YouTube doesn't tell one.
			VideoInfo vi = (cache == null) ? null : cache.getCachedVideoInfo(id);
			songs.add(new Song(id, i.getName(), (vi == null) ? null : vi.artist, (vi == null) ? null : vi.album));
		}
		return songs;
	}

	/** Whether {@link #lookUp} may find something for a song of {@code local}. */
	public static boolean canLookUp(Playlist local) {
		String ref = SpotifyPlaylistSync.refOf(local.getName());
		return (ref != null) && !asked.contains(ref) && NetworkState.isOnline();
	}

	/**
	 * Main thread: reads the Spotify playlist {@code local} was made from once more and keeps the original of every song of it that
	 * can be told. Gives the one of {@code videoId}, or null.
	 */
	@NonNull
	public static FutureSupplier<Track> lookUp(Playlist local, String videoId) {
		String ref = SpotifyPlaylistSync.refOf(local.getName());
		if ((ref == null) || !asked.add(ref)) return completedNull();
		Set<String> keys = SpotifyPlaylistSync.keysOf(ref);

		return local.getUnsortedChildren().main().then(children -> {
			List<Song> songs = songsOf(children);
			return App.get().getExecutor().submitTask(() -> {
				SpotifyImportModel.Playlist sp = new SpotifyImportModel.Playlist(ref);
				// Liked Songs are read newest first: as far back as this playlist can go.
				sp.limit = Math.max(SpotifyPrefs.getLikesLimit(), songs.size() + 50);
				SpotifyClient.fetch(sp);
				learn(sp.tracks, keys, songs);
				return get(videoId);
			});
		}).main().onFailure(err -> {
			Log.e(err, "Failed to look up the originals of ", ref);
			asked.remove(ref);
		});
	}

	/**
	 * Keeps the originals of those {@code songs} that have none yet and can be told.
	 *
	 * @param tracks the Spotify playlist as it is now
	 * @param keys   the tracks the local playlist was given (see {@link SpotifyPlaylistSync#key}), empty if that isn't known
	 */
	static void learn(List<Track> tracks, Set<String> keys, List<Song> songs) {
		List<Song> open = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		Map<String, String> noCover = new HashMap<>();
		for (Song s : songs) {
			Track t = get(s.videoId());
			if (t == null) {
				open.add(s);
				continue;
			}
			String k = SpotifyPlaylistSync.key(t);
			seen.add(k);
			if ((t.imageUrl == null) && (t.uri == null)) noCover.put(k, s.videoId());
		}
		// Known from before the covers were kept.
		if (!noCover.isEmpty()) {
			Map<String, Track> covers = new LinkedHashMap<>();
			for (Track t : tracks) {
				String id = noCover.get(SpotifyPlaylistSync.key(t));
				if ((id != null) && ((t.imageUrl != null) || (t.uri != null))) covers.put(id, t);
			}
			save(covers, true);
		}
		if (open.isEmpty()) return;

		List<Track> left = new ArrayList<>();
		for (Track t : tracks) {
			String k = SpotifyPlaylistSync.key(t);
			if ((keys.isEmpty() || keys.contains(k)) && seen.add(k)) left.add(t);
		}
		// Given to the local playlist once, but no longer in the Spotify one (or past what was read of it): their videos must not
		// be taken for another track's.
		List<Track> gone = new ArrayList<>();
		for (String k : keys) {
			int i = k.lastIndexOf('|');
			if ((i > 0) && seen.add(k)) gone.add(new Track(k.substring(0, i), k.substring(i + 1), -1));
		}

		Map<String, Track> found = match(left, gone, open);
		DiagnosticLog.log(LogCat.YT, "spotify originals told", "found=" + found.size(), "songs=" + open.size(),
				"tracks=" + left.size(), "gone=" + gone.size());
		add(found);
	}

	/** {@code songs}' tracks, by video id: the surest signs first, and only where one song and one track are left for each other. */
	static Map<String, Track> match(List<Track> tracks, List<Track> gone, List<Song> songs) {
		List<T> ts = new ArrayList<>(tracks.size() + gone.size());
		for (Track t : tracks) ts.add(new T(t, false));
		for (Track t : gone) ts.add(new T(t, true));
		// "Stay - Remix" picks its video before "Stay", which fits that one as well.
		ts.sort((a, b) -> Integer.compare(b.full.length(), a.full.length()));
		List<S> ss = new ArrayList<>(songs.size());
		for (Song s : songs) ss.add(new S(s));

		Map<String, Track> found = new LinkedHashMap<>();
		take(found, ts, ss, false, (t, s) -> contains(s.title, t.full) && s.isBy(t));
		take(found, ts, ss, false, (t, s) -> contains(s.title, t.core) && s.isBy(t));
		take(found, ts, ss, true, (t, s) -> contains(s.title, t.core) && t.sameAlbum(s));
		// The right song by someone else (a cover, a lyrics channel): too short a title says nothing.
		take(found, ts, ss, true, (t, s) -> (t.core.length() >= 4) && contains(s.title, t.core));
		// Another song altogether: the album kept with the video still is the track's, unless a track that isn't there to compare with
		// may be the one.
		for (T t : ts) if (t.gone) return found;
		take(found, ts, ss, true, (t, s) -> t.sameAlbum(s));
		return found;
	}

	private static void take(Map<String, Track> found, List<T> tracks, List<S> songs, boolean mutual, BiPredicate<T, S> fits) {
		for (Iterator<T> it = tracks.iterator(); it.hasNext(); ) {
			T t = it.next();
			S one = null;
			int n = 0;
			for (S s : songs) {
				if (!fits.test(t, s)) continue;
				one = s;
				if (++n > 1) break;
			}
			if (n != 1) continue;
			if (mutual) {
				int m = 0;
				for (T o : tracks) if (fits.test(o, one)) m++;
				if (m > 1) continue;
			}
			it.remove();
			songs.remove(one);
			if (!t.gone) found.put(one.id, t.track);
		}
	}

	/** A track, ready to compare. */
	private static final class T {
		final Track track;
		final boolean gone;
		final String full;
		/** Without "(feat. ...)", " - Remastered 2011" and the like, which a video's title seldom has. */
		final String core;
		final String artist;
		final String album;

		T(Track t, boolean gone) {
			track = t;
			this.gone = gone;
			full = plain(t.title);
			String c = plain(t.title.replaceAll("\\([^)]*\\)|\\[[^]]*]", " ").replaceFirst(" - .*$", ""));
			core = c.isEmpty() ? full : c;
			artist = plain(t.firstArtist());
			album = plain(t.album);
		}

		boolean sameAlbum(S s) {
			return !album.isEmpty() && album.equals(s.album);
		}
	}

	/** A song, ready to compare. */
	private static final class S {
		final String id;
		final String title;
		final String channel;
		final String album;

		S(Song s) {
			id = s.videoId();
			title = plain(s.title());
			channel = plain(s.channel());
			album = plain(s.album());
		}

		boolean isBy(T t) {
			if (t.artist.isEmpty()) return false;
			if (contains(title, t.artist) || contains(channel, t.artist)) return true;
			// "EdSheeranVEVO"
			String a = t.artist.replace(" ", "");
			return (a.length() >= 4) && channel.replace(" ", "").contains(a);
		}
	}

	/** Lower case words of letters and digits with one space between, without accents. */
	static String plain(@Nullable String s) {
		if (s == null) return "";
		return Normalizer.normalize(s, Normalizer.Form.NFKD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT)
				.replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
	}

	/** Whether the {@link #plain} text has the words in it; in scripts written without spaces, anywhere. */
	private static boolean contains(String text, String words) {
		if (words.isEmpty()) return false;
		if ((' ' + text + ' ').contains(' ' + words + ' ')) return true;
		return (words.codePointAt(0) >= 0x0E00) && (words.length() >= 2) && text.contains(words);
	}
}
