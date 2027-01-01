package me.aap.fermata.spotify;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.addon.VideoTitleCache;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.lib.MediaLib.Playlist;
import me.aap.fermata.spotify.SpotifyImportModel.Track;
import me.aap.fermata.spotify.SpotifyImportModel.Video;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.log.Log;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.pref.PreferenceStore.Pref;
import me.aap.utils.function.Supplier;

/**
 * Brings a local playlist up to date with the Spotify playlist of the same name (or the one it was
 * imported from): Spotify tracks that aren't in it are matched on YouTube and added at the top, in
 * their Spotify order: the new ones, and those removed from the local playlist since, with the
 * video they had. Tracks already there are left alone, and nothing is removed.
 * <p>
 * {@link Callback#onFound} chooses among them before anything is searched or added. Those the user
 * leaves out are remembered ({@link #SKIP}) and stay out until picked again.
 * <p>
 * Which Spotify tracks a playlist was given is remembered per Spotify playlist (see
 * {@link #remember}), recorded by the import too; which of them it still has is told by its songs'
 * originals, see {@link SpotifyOriginals.Presence}. A playlist imported before that was remembered
 * falls back to comparing titles.
 * <p>
 * Network work runs on a background thread; the callback is always called on the main thread.
 * Cancelling before the matches are written leaves the playlist untouched.
 */
public final class SpotifyPlaylistSync {
	private static final long SEARCH_DELAY_MS = 300;
	/** Flat {local playlist name, Spotify ref} pairs. */
	private static final Pref<Supplier<String[]>> SYNC_REFS = Pref.sa("SPOTIFY_SYNC_REFS");
	/** Followed by the Spotify ref: the tracks the user left out, see {@link #skipped}. */
	private static final String SKIP = "SPOTIFY_SYNC_SKIP_";
	private static final ExecutorService executor = Executors.newSingleThreadExecutor();

	private final Handler handler = new Handler(Looper.getMainLooper());
	private final AtomicBoolean cancelled = new AtomicBoolean();
	/** "Sync until current": stop matching, keep what is matched so far. */
	private final AtomicBoolean untilNow = new AtomicBoolean();
	private final Callback callback;
	private boolean writing;
	/** Between {@link Callback#onFound} and its answer: nothing runs that would notice a cancel. */
	private boolean choosing;
	/** Tracks the user left out before, that are still on Spotify. */
	private volatile int leftOut;

	public interface Callback {
		/** @param total 0 while the amount of work isn't known yet */
		void onProgress(String text, int done, int total);

		/** The chosen track being added now, {@code n} (from 1) of {@code total}. Main thread, before its progress. */
		default void onTrack(Track track, int n, int total) {
		}

		/**
		 * Main thread: the Spotify tracks the playlist doesn't have, in their Spotify order; never empty. Call one of {@code c}'s
		 * methods, now or later. By default all are added, but for those left out before, and those that may be there after all.
		 */
		default void onFound(List<Found> found, Choice c) {
			List<Found> add = new ArrayList<>(found.size());
			for (Found f : found) if ((f.kind != Found.LEFT_OUT) && f.sure) add.add(f);
			c.choose(add, Collections.emptyList());
		}

		void onFinished(Result result);
	}

	/** What to do about the tracks of {@link Callback#onFound}. Main thread. */
	public interface Choice {
		/** Adds {@code add}; {@code leaveOut} aren't added by any later sync either, unless picked. */
		void choose(Collection<Found> add, Collection<Found> leaveOut);

		void cancel();
	}

	/** A Spotify track the local playlist doesn't have. */
	public static final class Found {
		public static final int NEW = 0;
		/** The playlist had it. */
		public static final int REMOVED = 1;
		/** The user chose not to have it. */
		public static final int LEFT_OUT = 2;

		public final Track track;
		public final int kind;
		/** False for a removed one that a song whose track isn't known may be. */
		public final boolean sure;

		public Found(Track track, int kind, boolean sure) {
			this.track = track;
			this.kind = kind;
			this.sure = sure;
		}
	}

	/** A song a sync added. */
	public record Added(String videoId, Track track) {
	}

	public static final class Result {
		public static final int DONE = 0;
		public static final int UP_TO_DATE = 1;
		public static final int CANCELLED = 2;
		public static final int NOT_FOUND = 3;
		public static final int LOGIN_REQUIRED = 4;
		public static final int FAILED = 5;

		public final int status;
		public final int added;
		/** New Spotify tracks no YouTube video was found for; tried again on the next sync. */
		public final int missing;
		/** New Spotify tracks left unmatched because the sync was stopped early; the next sync does them. */
		public int remaining;
		@Nullable
		public final String error;
		/** Tracks on Spotify that the user left out. */
		public int leftOut;
		/** The songs that were added, as "title — artists", newest Spotify song first. */
		public final List<String> songs;
		/** The same, to pick among afterwards. */
		public List<Added> list = Collections.emptyList();

		Result(int status, int added, int missing, @Nullable String error) {
			this(status, added, missing, error, Collections.emptyList());
		}

		Result(int status, int added, int missing, @Nullable String error, List<String> songs) {
			this.status = status;
			this.added = added;
			this.missing = missing;
			this.error = error;
			this.songs = songs;
		}

		public String getMessage(Context ctx, String name) {
			return switch (status) {
				case DONE -> {
					String s = ctx.getResources().getQuantityString(R.plurals.spotify_sync_added, added, added);
					if (remaining > 0) s += " " + ctx.getString(R.string.spotify_sync_remaining, remaining);
					yield (missing > 0) ? s + " " + ctx.getString(R.string.spotify_sync_missing, missing) : s;
				}
				case UP_TO_DATE -> (remaining > 0) ?
						ctx.getString(R.string.spotify_sync_nothing_added) + " " +
								ctx.getString(R.string.spotify_sync_remaining, remaining) :
						(missing > 0) ?
						ctx.getString(R.string.spotify_sync_up_to_date) + " " +
								ctx.getString(R.string.spotify_sync_missing, missing) :
						ctx.getString(R.string.spotify_sync_up_to_date);
				case CANCELLED -> ctx.getString(R.string.spotify_sync_cancelled);
				case NOT_FOUND -> ctx.getString(R.string.spotify_sync_not_found, name);
				case LOGIN_REQUIRED -> ctx.getString(R.string.spotify_sync_login);
				default -> ctx.getString(R.string.spotify_sync_failed, String.valueOf(error));
			};
		}
	}

	private SpotifyPlaylistSync(Callback callback) {
		this.callback = callback;
	}

	/** Starts syncing {@code local}; see the class description. */
	public static SpotifyPlaylistSync start(MediaLib lib, Playlist local, Callback callback) {
		SpotifyPlaylistSync s = new SpotifyPlaylistSync(callback);
		s.run(lib, local);
		return s;
	}

	/** Stops as soon as possible; no effect once the matches are being written. */
	public void cancel() {
		if (writing) return;
		cancelled.set(true);
		handler.post(() -> {
			if (!choosing) return;
			choosing = false;
			finish(new Result(Result.CANCELLED, 0, 0, null));
		});
	}

	/**
	 * Stops matching new tracks on YouTube and adds the ones matched so far; the rest are left for
	 * the next sync. No effect once the matches are being written.
	 */
	public void syncUntilNow() {
		if (!writing) untilNow.set(true);
	}

	public boolean isCancellable() {
		return !writing && !cancelled.get();
	}

	private void run(MediaLib lib, Playlist local) {
		Context ctx = FermataApplication.get();
		String name = local.getName();
		progress(ctx.getString(R.string.spotify_sync_reading), 0, 0);

		local.getUnsortedChildren().main().onCompletion((children, err) -> {
			if (err != null) {
				finish(new Result(Result.FAILED, 0, 0, String.valueOf(err.getMessage())));
				return;
			}
			List<String> localNames = new ArrayList<>(children.size());
			// Files and the like: only their names tell what they are.
			List<String> otherNames = new ArrayList<>();
			for (Item i : children) {
				String n = i.getName().toLowerCase(Locale.ROOT);
				localNames.add(n);
				if (SpotifyOriginals.videoIdOf(i) == null) otherNames.add(n);
			}
			List<SpotifyOriginals.Song> songs = SpotifyOriginals.songsOf(children);
			String storedRef = refOf(name);
			Set<String> storedKeys = (storedRef == null) ? new LinkedHashSet<>() : keysOf(storedRef);
			executor.execute(() -> sync(ctx, lib, local, name, localNames, otherNames, songs, storedRef, storedKeys));
		});
	}

	/** On the background thread. */
	private void sync(Context ctx, MediaLib lib, Playlist local, String name,
										List<String> localNames, List<String> otherNames, List<SpotifyOriginals.Song> songs,
										@Nullable String storedRef, Set<String> storedKeys) {
		guarded(name, () -> {
			String ref = (storedRef != null) ? storedRef : findRef(name);
			if (ref == null) {
				boolean account = SpotifyPrefs.isAccountSource() && SpotifyAuth.isLoggedIn();
				post(new Result(account ? Result.NOT_FOUND : Result.LOGIN_REQUIRED, 0, 0, null));
				return;
			}
			if (cancelled.get()) {
				post(new Result(Result.CANCELLED, 0, 0, null));
				return;
			}

			SpotifyImportModel.Playlist sp = new SpotifyImportModel.Playlist(ref);
			sp.name = name;
			Set<String> known = storedKeys;
			boolean liked = SpotifyApi.LIKED_SONGS.equals(ref);
			int likes = SpotifyPrefs.getLikesLimit();
			// Of the Liked Songs only the newest are wanted, but songs it was given stay wanted when newer ones push them down.
			if (liked) sp.limit = Math.max(likes, known.isEmpty() ? 0 : known.size() + 20);
			SpotifyClient.fetch(sp);

			// Imported before the tracks were remembered: tell by the titles instead.
			if (known.isEmpty()) {
				for (Track t : sp.tracks) if (hasTitle(localNames, t.title)) known.add(key(t));
			}
			// The whole list is here anyway: songs from before their originals were kept get them now.
			if (!known.isEmpty()) SpotifyOriginals.learn(sp.tracks, known, songs);

			List<Found> found = find(sp.tracks, known, skipped(ref), songs, otherNames, liked ? likes : Integer.MAX_VALUE);
			int n = 0;
			int back = 0;
			int unsure = 0;
			for (Found f : found) {
				if (f.kind == Found.LEFT_OUT) n++;
				else if (f.kind == Found.REMOVED) back++;
				if (!f.sure) unsure++;
			}
			leftOut = n;
			DiagnosticLog.log(LogCat.YT, "spotify sync compared", "tracks=" + sp.tracks.size(), "songs=" + songs.size(),
					"missing=" + found.size(), "removed=" + back, "unsure=" + unsure, "leftOut=" + n);

			handler.post(() -> {
				if (cancelled.get()) {
					finish(new Result(Result.CANCELLED, 0, 0, null));
					return;
				}
				saveKeys(ref, known);
				saveRef(name, ref);
				if (found.isEmpty()) {
					finish(new Result(Result.UP_TO_DATE, 0, 0, null));
					return;
				}
				choosing = true;
				callback.onFound(found, new Choice() {
					@Override
					public void choose(Collection<Found> add, Collection<Found> leaveOut) {
						if (!choosing) return;
						choosing = false;
						Set<String> skip = skipped(ref);
						for (Found f : leaveOut) skip.add(key(f.track));
						for (Found f : add) skip.remove(key(f.track));
						saveSkipped(ref, skip);
						int nLeftOut = 0;
						for (Found f : found) if (skip.contains(key(f.track))) nLeftOut++;
						leftOut = nLeftOut;
						if (add.isEmpty()) {
							finish(new Result(Result.UP_TO_DATE, 0, 0, null));
							return;
						}
						List<Found> list = new ArrayList<>(add);
						DiagnosticLog.log(LogCat.YT, "spotify sync adds", "songs=" + list.size(), "of=" + found.size());
						track(ctx, list.get(0).track, 1, list.size());
						executor.execute(() -> guarded(name, () -> resolve(ctx, lib, local, name, ref, known, list, songs)));
					}

					@Override
					public void cancel() {
						SpotifyPlaylistSync.this.cancel();
					}
				});
			});
		});
	}

	/**
	 * What of {@code tracks} isn't in the local playlist.
	 *
	 * @param known    the tracks it was given; one that turns out to be there is added
	 * @param skip     the ones the user left out
	 * @param songs    its videos, {@link SpotifyOriginals#learn}ed
	 * @param others   the names of what else is in it, lower case
	 * @param maxNew   only this many of the first tracks count as new
	 */
	static List<Found> find(List<Track> tracks, Set<String> known, Set<String> skip, List<SpotifyOriginals.Song> songs,
													List<String> others, int maxNew) {
		SpotifyOriginals.Presence here = new SpotifyOriginals.Presence(songs);
		List<Found> found = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		for (int i = 0; i < tracks.size(); i++) {
			Track t = tracks.get(i);
			String key = key(t);
			if (!seen.add(key)) continue;
			if (here.isKnown(key)) {
				known.add(key);
			} else if (known.contains(key)) {
				if (here.mayHave(t) || hasTitle(others, t.title)) continue;
				if (skip.contains(key)) found.add(new Found(t, Found.LEFT_OUT, true));
				else found.add(new Found(t, Found.REMOVED, here.isSurelyGone(key)));
			} else if (skip.contains(key)) {
				found.add(new Found(t, Found.LEFT_OUT, true));
			} else if (i < maxNew) {
				found.add(new Found(t, Found.NEW, true));
			}
		}
		return found;
	}

	/** On the background thread: finds the chosen tracks' videos and has them written. */
	private void resolve(Context ctx, MediaLib lib, Playlist local, String name, String ref, Set<String> known,
											 List<Found> added, List<SpotifyOriginals.Song> songs) throws InterruptedException {
		Set<String> localIds = new HashSet<>();
		for (SpotifyOriginals.Song s : songs) localIds.add(s.videoId());
		List<Video> videos = new ArrayList<>(added.size());
		Map<String, Track> byVideo = new HashMap<>();
		// Tracks whose video is there already.
		Map<Track, String> there = new LinkedHashMap<>();
		int missing = 0;

		int left = 0;
		for (int i = 0; i < added.size(); i++) {
			if (cancelled.get()) {
				post(new Result(Result.CANCELLED, 0, 0, null));
				return;
			}
			if (untilNow.get()) {
				left = added.size() - i;
				break;
			}
			Track t = added.get(i).track;
			if (i > 0) track(ctx, t, i + 1, added.size());
			// Back as it was, with the video it had.
			Video v = (added.get(i).kind == Found.NEW) ? null : earlierVideo(t);
			boolean searched = v == null;
			if (searched) {
				List<Video> found = null;
				try {
					found = YoutubeSearch.searchTrack(t, 3);
				} catch (Exception ex) {
					Log.e(ex, "Spotify sync: YouTube search failed: ", t.searchQuery());
					DiagnosticLog.w(LogCat.YT, "spotify sync: search failed", "error=" + ex);
				}
				v = ((found == null) || found.isEmpty()) ? null : found.get(0);
			}
			if (v == null) {
				missing++;
			} else if (localIds.contains(v.videoId) || byVideo.containsKey(v.videoId)) {
				there.put(t, v.videoId);
				DiagnosticLog.log(LogCat.YT, "spotify sync: there already", "id=" + v.videoId, "track=" + t.displayName());
			} else {
				videos.add(v);
				byVideo.put(v.videoId, t);
			}
			if (searched && (i < added.size() - 1)) Thread.sleep(SEARCH_DELAY_MS);
		}

		int nMissing = missing;
		int nLeft = left;
		handler.post(() -> write(ctx, lib, local, name, ref, known, videos, byVideo, there, nMissing, nLeft));
	}

	@Nullable
	private static Video earlierVideo(Track t) {
		String id = SpotifyOriginals.videoOf(key(t));
		VideoTitleCache cache = (id == null) ? null : VideoTitleCache.get();
		String title = (cache == null) ? null : cache.getCachedTitle(id);
		if ((title == null) || title.isEmpty()) return null;
		VideoTitleCache.VideoInfo vi = cache.getCachedVideoInfo(id);
		return new Video(id, title, (vi == null) ? null : vi.artist, null, (vi == null) ? -1 : vi.durationMs);
	}

	private interface Work {
		void run() throws Exception;
	}

	private void guarded(String name, Work work) {
		try {
			work.run();
		} catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			post(new Result(Result.CANCELLED, 0, 0, null));
		} catch (SpotifyAuth.AuthException ex) {
			post(new Result(Result.LOGIN_REQUIRED, 0, 0, null));
		} catch (Exception ex) {
			Log.e(ex, "Spotify sync failed: ", name);
			String msg = (ex.getMessage() != null) ? ex.getMessage() : ex.toString();
			post(new Result(Result.FAILED, 0, 0, msg));
		}
	}

	/** On the main thread. */
	private void write(Context ctx, MediaLib lib, Playlist local, String name, String ref,
										 Set<String> known, List<Video> videos, Map<String, Track> byVideo,
										 Map<Track, String> there, int missing, int remaining) {
		if (cancelled.get()) {
			finish(new Result(Result.CANCELLED, 0, 0, null));
			return;
		}
		if (!there.isEmpty()) {
			there.forEach((t, id) -> {
				Track other = byVideo.containsKey(id) ? byVideo.get(id) : SpotifyOriginals.get(id);
				if (other == null) SpotifyOriginals.add(Collections.singletonMap(id, t));
				else SpotifyOriginals.addTwin(id, key(t));
				known.add(key(t));
			});
			saveKeys(ref, known);
		}

		if (videos.isEmpty()) {
			Result r = new Result(Result.UP_TO_DATE, 0, missing, null);
			r.remaining = remaining;
			finish(r);
			return;
		}

		writing = true;
		progress(ctx.getString(R.string.spotify_sync_saving), 0, 0);
		SpotifyPlaylistWriter.Entry e = new SpotifyPlaylistWriter.Entry(name, videos, byVideo, ref);
		SpotifyPlaylistWriter.writeInto(lib, local, e).main().onCompletion((n, err) -> {
			if (err != null) {
				Log.e(err, "Spotify sync: failed to write ", name);
				String msg = (err.getMessage() != null) ? err.getMessage() : err.toString();
				finish(new Result(Result.FAILED, 0, 0, msg));
			} else {
				List<String> songs = new ArrayList<>(videos.size());
				List<Added> list = new ArrayList<>(videos.size());
				for (Video v : videos) {
					Track t = byVideo.get(v.videoId);
					songs.add((t != null) ? t.displayName() : v.title);
					if (t != null) list.add(new Added(v.videoId, t));
				}
				Result r = new Result(Result.DONE, (n != null) ? n : 0, missing, null, songs);
				r.remaining = remaining;
				r.list = list;
				finish(r);
			}
		});
	}

	/** Main thread: takes {@code songs} a sync added out of {@code local} again, and keeps later syncs from adding them. */
	public static FutureSupplier<Void> leaveOut(Playlist local, Collection<Added> songs) {
		String ref = refOf(local.getName());
		Set<String> ids = new HashSet<>();
		Set<String> keys = new LinkedHashSet<>();
		for (Added s : songs) {
			ids.add(s.videoId());
			keys.add(key(s.track()));
			keys.addAll(SpotifyOriginals.twinsOf(s.videoId()));
		}
		if (ref != null) {
			Set<String> skip = skipped(ref);
			skip.addAll(keys);
			saveSkipped(ref, skip);
		}
		return local.getUnsortedChildren().main().then(children -> {
			List<PlayableItem> items = new ArrayList<>(ids.size());
			for (Item i : children) {
				if ((i instanceof PlayableItem pi) && ids.contains(SpotifyOriginals.videoIdOf(i))) items.add(pi);
			}
			return local.removeItems(items);
		});
	}

	/** On the background thread: the signed-in user's playlist of that name, if any. */
	@Nullable
	private static String findRef(String name) throws Exception {
		if (!SpotifyPrefs.isAccountSource() || !SpotifyAuth.isLoggedIn()) return null;
		for (SpotifyApi.PlaylistInfo pi : SpotifyApi.listMyPlaylists()) {
			if (SpotifyPlaylistWriter.sanitizeName(pi.name).equalsIgnoreCase(name)) return pi.ref;
		}
		return null;
	}

	private static boolean hasTitle(List<String> localNames, String title) {
		String t = title.toLowerCase(Locale.ROOT).trim();
		// Too short to tell anything apart by.
		if (t.length() < 4) return false;
		for (String n : localNames) {
			if (n.contains(t)) return true;
		}
		return false;
	}

	private void track(Context ctx, Track t, int n, int total) {
		handler.post(() -> {
			if (!cancelled.get()) callback.onTrack(t, n, total);
		});
		progress(ctx.getString(R.string.spotify_sync_finding, n, total, t.displayName()), n - 1, total);
	}

	private void progress(String text, int done, int total) {
		handler.post(() -> {
			if (!cancelled.get() || writing) callback.onProgress(text, done, total);
		});
	}

	private void post(Result r) {
		handler.post(() -> finish(r));
	}

	private void finish(Result r) {
		writing = false;
		r.leftOut = leftOut;
		DiagnosticLog.log(LogCat.YT, "spotify sync finished", "status=" + (cancelled.get() ? "cancelled" : r.status), "added=" + r.added,
				"notFound=" + r.missing, "remaining=" + r.remaining, "error=" + r.error);
		callback.onFinished(cancelled.get() && (r.status != Result.DONE) ?
				new Result(Result.CANCELLED, 0, 0, null) : r);
	}

	// ---- What's already synced ----

	static String key(Track t) {
		return (t.title.trim() + '|' + t.firstArtist()).toLowerCase(Locale.ROOT);
	}

	private static Pref<Supplier<String[]>> keysPref(String ref) {
		return Pref.sa("SPOTIFY_SYNC_KEYS_" + ref.replace('/', '_'));
	}

	/** Called by the import, and by the sync itself, for the tracks just written. Main thread. */
	static void remember(SpotifyPlaylistWriter.Entry e) {
		if (e.ref == null) return;
		Set<String> keys = keysOf(e.ref);
		Set<String> skip = skipped(e.ref);
		boolean unskip = false;
		for (Track t : e.tracks.values()) {
			keys.add(key(t));
			unskip |= skip.remove(key(t));
		}
		saveKeys(e.ref, keys);
		if (unskip) saveSkipped(e.ref, skip);
		saveRef(SpotifyPlaylistWriter.sanitizeName(e.name), e.ref);
	}

	/** The tracks (their {@link #key}s) the local playlist made from {@code ref} was given. */
	static Set<String> keysOf(String ref) {
		return new LinkedHashSet<>(Arrays.asList(SpotifyPrefs.store().getStringArrayPref(keysPref(ref))));
	}

	/** The tracks (their {@link #key}s) of {@code ref} the user doesn't want in the local playlist. */
	static Set<String> skipped(String ref) {
		return new LinkedHashSet<>(Arrays.asList(SpotifyPrefs.store().getStringArrayPref(skipPref(ref))));
	}

	private static void saveSkipped(String ref, Set<String> keys) {
		if (keys.equals(skipped(ref))) return;
		SpotifyPrefs.store().applyStringArrayPref(skipPref(ref), keys.toArray(new String[0]));
	}

	private static Pref<Supplier<String[]>> skipPref(String ref) {
		return Pref.sa(SKIP + ref.replace('/', '_'));
	}

	/** The Spotify playlist the local playlist {@code name} was imported from or synced with; null if none. */
	@Nullable
	static String refOf(String name) {
		String ref = getRef(name);
		// The Liked Songs playlist always syncs from Liked Songs.
		return ((ref == null) && SpotifyApi.LIKED_PLAYLIST_NAME.equals(name)) ? SpotifyApi.LIKED_SONGS : ref;
	}

	private static void saveKeys(String ref, Set<String> keys) {
		SpotifyPrefs.store().applyStringArrayPref(keysPref(ref), keys.toArray(new String[0]));
	}

	@Nullable
	private static String getRef(String name) {
		String[] a = SpotifyPrefs.store().getStringArrayPref(SYNC_REFS);
		for (int i = 0; i < a.length - 1; i += 2) {
			if (a[i].equals(name)) return a[i + 1];
		}
		return null;
	}

	private static void saveRef(String name, String ref) {
		PreferenceStore store = SpotifyPrefs.store();
		String[] a = store.getStringArrayPref(SYNC_REFS);
		List<String> l = new ArrayList<>(a.length + 2);
		for (int i = 0; i < a.length - 1; i += 2) {
			if (a[i].equals(name)) continue;
			l.add(a[i]);
			l.add(a[i + 1]);
		}
		l.add(name);
		l.add(ref);
		store.applyStringArrayPref(SYNC_REFS, l.toArray(new String[0]));
	}
}
