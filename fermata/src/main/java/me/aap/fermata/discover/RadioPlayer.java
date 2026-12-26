package me.aap.fermata.discover;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import me.aap.fermata.R;
import me.aap.fermata.action.Action;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.addon.music.MusicQueue;
import me.aap.fermata.addon.music.MusicTrackItem;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.spotify.SpotifyImportModel.Video;
import me.aap.fermata.spotify.YoutubeMusic;
import me.aap.fermata.spotify.YoutubeSearch;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.view.TopToast;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.fermata.util.NetworkState;
import me.aap.utils.app.App;

/**
 * "Start radio": a song followed by songs that go with it, for as long as one listens. As music they are the Music queue, which
 * gets more songs whenever only a few are left; over a video that is being watched they are YouTube's Up next. The stations
 * started are remembered, to start again from Home or from Android Auto's media screen.
 */
public final class RadioPlayer extends SongStore {
	/** In front of a {@link Mood}'s name, for a remembered station that is not a song. */
	public static final String MOOD = "mood:";
	private static final String KEY_ACTIVE = "active";
	private static final String KEY_MORE = "more";
	private static final int MAX_RECENT = 20;
	private static final int FEW_LEFT = 5;
	private static final int KEEP_PLAYED = 60;
	private static final RadioPlayer instance = new RadioPlayer();
	private final Random random = new Random();
	private int generation;
	private boolean loadingMore;
	/** The station that fills Up next while its videos are watched. */
	@Nullable
	private VideoRadio watched;

	private static final class VideoRadio {
		final Set<String> seen = new HashSet<>();
		@Nullable
		String more;
		String last;
		boolean loading;
	}

	private RadioPlayer() {
		super("radio_stations");
	}

	public static RadioPlayer get() {
		return instance;
	}

	/** Whether radio can be offered: it plays YouTube songs in the Music queue. */
	public static boolean isAvailable() {
		return MusicPlayer.hasYoutube() && MusicPlayer.isEnabled();
	}

	/** What a station is called: "Song radio", or the mood's name. */
	public static String nameOf(Context ctx, Song station) {
		Mood m = moodOf(station);
		return (m != null) ? ctx.getString(m.title) : ctx.getString(R.string.radio_of, station.shownTitle());
	}

	@Nullable
	public static Mood moodOf(Song station) {
		return station.id.startsWith(MOOD) ? Mood.find(station.id.substring(MOOD.length())) : null;
	}

	public static Song stationOf(Mood m) {
		return new Song(MOOD + m.name(), m.name(), null, 0, 0);
	}

	public void forget(String id) {
		List<Song> l = list();
		if (l.removeIf(s -> s.id.equals(id))) save(l);
	}

	// ---- Starting ----

	/** The START_RADIO action: the radio of what plays now. */
	public static void startCurrent(MainActivityDelegate a) {
		Song s = Song.of(Action.getFavoritableItem(a));
		if ((s == null) || (s.videoId() == null)) TopToast.show(R.drawable.radio, R.string.radio_nothing_playing);
		else get().start(a.getMediaSessionCallback(), s);
	}

	public boolean start(MediaSessionCallback cb, PlayableItem i) {
		Song s = Song.of(i);
		return (s != null) && start(cb, s);
	}

	/** Starts {@code station} (a song that is a YouTube video, or a mood). On the main thread. False, and the user told, if it can't. */
	public boolean start(MediaSessionCallback cb, Song station) {
		if (!isAvailable()) {
			TopToast.show(R.drawable.radio, R.string.radio_unavailable);
			return false;
		}
		if (!NetworkState.isOnline()) {
			TopToast.show(R.drawable.network_off, R.string.radio_needs_network);
			return false;
		}
		Mood mood = moodOf(station);
		Video song = station.video();
		if ((mood == null) && (song == null)) return false;
		int gen = ++generation;
		MediaLib lib = cb.getMediaLib();
		String name = nameOf(lib.getContext(), station);
		DiagnosticLog.log(LogCat.MUSIC, "radio: start", "station=" + station.id, "name=" + name);
		TopToast.show(R.drawable.radio, name, lib.getContext().getString(R.string.radio_starting), 0, null);
		boolean watching = (song != null) && MusicPlayer.isWatchingYoutube(cb);
		boolean alone = false;
		if (!watching && (song != null) && !MusicPlayer.isCurrentVideo(cb, song.videoId)) {
			// Nothing to wait for with the song itself: it starts now, the others join the queue behind it.
			play(cb, listOf(song), name);
			alone = true;
		}
		boolean queued = alone;
		String artist = ((mood != null) && DiscoverPrefs.is(DiscoverPrefs.MOODS_MINE)) ? someArtist() : null;
		if (!alone && !watching) cb.showLookingUp();
		App.get().getExecutor().submitTask(() -> {
			if (mood != null) return moodStation(mood, artist);
			return new Loaded(song, YoutubeMusic.radio(song.videoId));
		}).main().onCompletion((l, err) -> {
			if (gen != generation) return;
			if ((l == null) || (l.station.videos.isEmpty())) {
				if (err != null) DiagnosticLog.w(LogCat.MUSIC, "radio: failed", err, "station=" + station.id);
				TopToast.show(R.drawable.network_weak, R.string.radio_failed);
				cb.lookUpFailed(lib.getContext().getString(R.string.radio_failed));
				return;
			}
			List<Video> videos = fromSeed(l.seed, l.station.videos);
			DiagnosticLog.log(LogCat.MUSIC, "radio: loaded", "songs=" + videos.size(), "watching=" + watching, "more=" + (l.station.more != null));
			remember(station);
			if (watching && watch(cb, videos, l.station.more)) return;
			if (queued) append(lib, videos.subList(1, videos.size()), name);
			else play(cb, videos, name);
			SharedPreferences.Editor e = prefs().edit();
			if (l.station.more == null) e.remove(KEY_MORE);
			else e.putString(KEY_MORE, l.station.more);
			e.apply();
		});
		return true;
	}

	/** Plays the best YouTube has for what was asked for by voice or typed, and its radio after it. */
	public void startFound(MediaSessionCallback cb, String query) {
		if (!isAvailable() || !NetworkState.isOnline()) return;
		int gen = ++generation;
		cb.showLookingUp();
		App.get().getExecutor().submitTask(() -> YoutubeSearch.search(query, 5)).main().onCompletion((l, err) -> {
			if (gen != generation) return;
			DiagnosticLog.log(LogCat.MUSIC, "play from search", "found=" + ((l == null) ? -1 : l.size()));
			if ((l == null) || l.isEmpty()) cb.lookUpFailed(cb.getMediaLib().getContext().getString(R.string.radio_failed));
			else start(cb, Song.of(l.get(0), 0));
		});
	}

	private record Loaded(Video seed, YoutubeMusic.Station station) {}

	private static List<Video> listOf(Video v) {
		List<Video> l = new ArrayList<>(1);
		l.add(v);
		return l;
	}

	/** Songs for a mood: by one of the user's own artists where that was asked for, else what YouTube Music picks for it. */
	private Loaded moodStation(Mood m, @Nullable String artist) throws IOException {
		if (artist != null) {
			List<Video> l = new ArrayList<>();
			songs(artist + ' ' + m.query, l);
			if (!l.isEmpty()) return fromSearch(l);
		}
		YoutubeMusic.Station s = moodSongs(m);
		if (s != null) return new Loaded(s.videos.get(0), s);
		// The playlists are gone, then: a song that a search finds, and its radio.
		List<Video> l = new ArrayList<>();
		for (String more : new String[]{"", " official video"}) {
			if (l.isEmpty()) songs(m.query + more, l);
		}
		if (l.isEmpty()) throw new IOException("Nothing found for " + m.query);
		return fromSearch(l);
	}

	/** One of the first found, another one each time. */
	private Loaded fromSearch(List<Video> l) throws IOException {
		Video seed = l.get(random.nextInt(Math.min(10, l.size())));
		return new Loaded(seed, YoutubeMusic.radio(seed.videoId));
	}

	/** The songs of one of {@code m}'s playlists; null if none answers. When they have all played, the next one's follow. */
	@Nullable
	private static YoutubeMusic.Station moodSongs(Mood m) {
		int tries = 0;
		for (String id : m.playlists()) {
			if (++tries > 3) break;
			try {
				YoutubeMusic.Station s = YoutubeMusic.playlist(id);
				if (s.videos.size() < 5) continue;
				return new YoutubeMusic.Station(s.videos, (s.more != null) ? s.more : (MOOD + m.name()));
			} catch (IOException ex) {
				DiagnosticLog.w(LogCat.MUSIC, "mood playlist failed", ex, "mood=" + m.name(), "playlist=" + id);
			}
		}
		return null;
	}

	private static void songs(String query, List<Video> to) throws IOException {
		for (Video v : YoutubeSearch.search(query, 20)) {
			if ((v.durationMs >= 90_000) && (v.durationMs <= 8 * 60_000)) to.add(v);
		}
	}

	/** One of the artists played most, another one each time; null with nothing played yet. */
	@Nullable
	private String someArtist() {
		java.util.Map<String, Integer> plays = new java.util.HashMap<>();
		for (Song s : PlayHistory.get().list()) {
			String a = s.shownArtist();
			if ((a != null) && !a.isEmpty()) plays.merge(a, Math.max(1, s.plays), Integer::sum);
		}
		List<String> l = new ArrayList<>(plays.keySet());
		if (l.isEmpty()) return null;
		l.sort((a, b) -> Integer.compare(plays.get(b), plays.get(a)));
		return l.get(random.nextInt(Math.min(10, l.size())));
	}

	/** The station's songs with the one it is made from first, once. */
	static List<Video> fromSeed(Video seed, List<Video> station) {
		List<Video> l = new ArrayList<>(station.size() + 1);
		l.add(seed);
		for (Video v : station) {
			if (!v.videoId.equals(seed.videoId)) l.add(v);
			// The station knows its artist and length better than the menu it was started from.
			else l.set(0, v);
		}
		return l;
	}

	private void play(MediaSessionCallback cb, List<Video> videos, String name) {
		MusicQueue q = queue(cb.getMediaLib());
		// A radio goes on by itself: repeating its first songs is not what was asked for.
		if (q != null) {
			q.getPrefs().setRepeatPref(false);
			q.getPrefs().setRepeatItemPref(null);
		}
		MusicPlayer.playList(cb, VideoItem.list(cb.getMediaLib(), videos, name, true), 0);
	}

	private void append(MediaLib lib, List<Video> videos, String name) {
		MusicQueue q = queue(lib);
		// Something else was played meanwhile.
		if ((q == null) || !prefs().getBoolean(KEY_ACTIVE, false)) return;
		q.add(VideoItem.list(lib, fresh(videos, idsOf(q)), name, true));
	}

	private void remember(Song s) {
		List<Song> l = new ArrayList<>();
		l.add(new Song(s.id, s.title, s.artist, System.currentTimeMillis(), 1));
		for (Song o : list()) {
			if (!o.id.equals(s.id) && (l.size() < MAX_RECENT)) l.add(o);
		}
		save(l);
	}

	// ---- Going on ----

	/** The Music queue was filled anew (or emptied): it only goes on as a radio if that is what it was filled with. */
	public void queueReplaced(boolean radio) {
		if (!radio) generation++;
		SharedPreferences p = prefs();
		if (!radio && !p.getBoolean(KEY_ACTIVE, false)) return;
		p.edit().putBoolean(KEY_ACTIVE, radio).remove(KEY_MORE).apply();
	}

	/** A queue song plays: with only a few left behind it, the station's next ones are fetched. */
	void playing(MusicTrackItem t) {
		if (loadingMore || !prefs().getBoolean(KEY_ACTIVE, false) || !NetworkState.isOnline()) return;
		MusicQueue q = t.getParent();
		if (q.getPrefs().getRepeatPref()) return;
		int at = q.indexInPlayOrder(t);
		int size = q.size();
		// One song: the station itself is still on its way.
		if ((at == -1) || (size < 2) || ((size - 1 - at) >= FEW_LEFT)) return;
		String last = q.getTrack(size - 1).getVideoId();
		if (last == null) last = t.getVideoId();
		if (last == null) return;
		String from = last;
		String token = prefs().getString(KEY_MORE, null);
		Set<String> have = idsOf(q);
		int gen = generation;
		loadingMore = true;
		App.get().getExecutor().submitTask(() -> more(token, from, have)).main().onCompletion((s, err) -> {
			loadingMore = false;
			if ((gen != generation) || !prefs().getBoolean(KEY_ACTIVE, false)) return;
			if (s == null) {
				DiagnosticLog.w(LogCat.MUSIC, "radio: no more songs", err);
				return;
			}
			DiagnosticLog.log(LogCat.MUSIC, "radio: more songs", "added=" + s.videos.size(), "queue=" + size);
			String name = q.getOrigin();
			q.addTrimmed(VideoItem.list(q.getLib(), s.videos, (name == null) ? "" : name, true), t, KEEP_PLAYED);
			if (s.more != null) prefs().edit().putString(KEY_MORE, s.more).apply();
			else prefs().edit().remove(KEY_MORE).apply();
		});
	}

	/** The next songs of a station that are not in {@code have}; when it has run dry, the radio of its last song. */
	private static YoutubeMusic.Station more(@Nullable String token, String last, Set<String> have) throws IOException {
		Mood mood = ((token != null) && token.startsWith(MOOD)) ? Mood.find(token.substring(MOOD.length())) : null;
		if (mood != null) {
			YoutubeMusic.Station s = moodSongs(mood);
			List<Video> l = (s == null) ? List.of() : fresh(s.videos, have);
			if (l.size() >= FEW_LEFT) return new YoutubeMusic.Station(l, s.more);
		} else if (token != null) {
			try {
				YoutubeMusic.Station s = YoutubeMusic.more(token);
				List<Video> l = fresh(s.videos, have);
				if (l.size() >= FEW_LEFT) return new YoutubeMusic.Station(l, s.more);
			} catch (IOException ignore) {
				// An old token (the app was closed for a day): started over from the last song.
			}
		}
		YoutubeMusic.Station s = YoutubeMusic.radio(last);
		return new YoutubeMusic.Station(fresh(s.videos, have), s.more);
	}

	static List<Video> fresh(List<Video> videos, Set<String> have) {
		List<Video> l = new ArrayList<>(videos.size());
		for (Video v : videos) if (!have.contains(v.videoId)) l.add(v);
		return l;
	}

	private static Set<String> idsOf(MusicQueue q) {
		Set<String> ids = new HashSet<>();
		for (MusicTrackItem t : q.getTracks()) if (t.getVideoId() != null) ids.add(t.getVideoId());
		return ids;
	}

	@Nullable
	private static MusicQueue queue(MediaLib lib) {
		var a = me.aap.fermata.addon.music.MusicAddon.get();
		return (a == null) ? null : a.getQueue(lib);
	}

	// ---- Watched ----

	private boolean watch(MediaSessionCallback cb, List<Video> videos, @Nullable String more) {
		int n = MusicPlayer.watchRadio(cb, videos);
		if (n < 0) return false;
		VideoRadio r = new VideoRadio();
		r.more = more;
		r.last = videos.get(videos.size() - 1).videoId;
		// Only as many as Up next takes; the rest of this part may come with a later one.
		for (int i = 0; i <= Math.min(n, videos.size() - 1); i++) r.seen.add(videos.get(i).videoId);
		watched = r;
		return true;
	}

	/** Up next was changed by hand (emptied, or filled with something else): it is no radio any more. */
	public void upNextReplaced() {
		watched = null;
	}

	/** A video was taken from Up next, {@code left} are still in it. */
	public void upNextTaken(int left) {
		VideoRadio r = watched;
		if ((r == null) || r.loading || (left >= FEW_LEFT) || !NetworkState.isOnline()) return;
		r.loading = true;
		Set<String> have = new HashSet<>(r.seen);
		App.get().getExecutor().submitTask(() -> more(r.more, r.last, have)).main().onCompletion((s, err) -> {
			r.loading = false;
			if ((watched != r) || (s == null) || s.videos.isEmpty()) return;
			int n = MusicPlayer.addRadioUpNext(s.videos);
			DiagnosticLog.log(LogCat.MUSIC, "radio: more videos", "added=" + n);
			for (int i = 0; i < Math.min(n, s.videos.size()); i++) r.seen.add(s.videos.get(i).videoId);
			r.more = s.more;
			if (n > 0) r.last = s.videos.get(Math.min(n, s.videos.size()) - 1).videoId;
		});
	}
}
