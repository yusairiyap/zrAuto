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
import me.aap.utils.async.Completed;
import me.aap.utils.async.FutureSupplier;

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
	/** The station the Music queue is, as a song is kept. */
	private static final String KEY_STATION = "station";
	/** In front of a mood's name: the videos whose pictures are on its cover. */
	private static final String KEY_ART = "art:";
	/** In front of a video's id: the genres it is of and the moods it suits, as far as YouTube Music told. */
	private static final String KEY_KIND = "kind:";
	private static final int ART = 4;
	private static final int MAX_RECENT = 20;
	private static final int FEW_LEFT = 5;
	private static final int KEEP_PLAYED = 60;
	private static final RadioPlayer instance = new RadioPlayer();
	private final Random random = new Random();
	private int generation;
	private boolean loadingMore;
	private boolean loadingArt;
	private long artTriedAt;
	private long artPause = 10 * 60_000L;
	/** What the user listens to, as it was found last. */
	@Nullable
	private volatile Taste taste;
	/** The id of the station whose songs are being looked for. */
	@Nullable
	private String loading;
	/** The station that fills Up next while its videos are watched. */
	@Nullable
	private VideoRadio watched;

	private static final class VideoRadio {
		final Set<String> seen = new HashSet<>();
		@Nullable
		String more;
		String last;
		boolean loading;
		Song station;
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

	/** The id of the station being started, whose songs are not there yet. The listeners are told when it changes. */
	@Nullable
	public String getLoading() {
		return loading;
	}

	private void setLoading(@Nullable String id) {
		if (java.util.Objects.equals(loading, id)) return;
		loading = id;
		changed();
	}

	/** The station that plays now, as music or watched; null when it is something else that does. */
	@Nullable
	public Song getPlaying(MediaSessionCallback cb) {
		if (MusicPlayer.isWatchingYoutube(cb)) return (watched == null) ? null : watched.station;
		if ((MusicPlayer.getCurrentTrack(cb) == null) || !prefs().getBoolean(KEY_ACTIVE, false)) return null;
		String s = prefs().getString(KEY_STATION, null);
		if (s == null) return null;
		try {
			return Song.fromJson(new org.json.JSONObject(s));
		} catch (org.json.JSONException ex) {
			return null;
		}
	}

	// ---- Covers of the moods ----

	/** The videos whose pictures make up {@code m}'s cover: of the songs it played last, or would play; none if not known yet. */
	public List<String> artOf(Mood m) {
		String s = prefs().getString(KEY_ART + m.name(), "");
		return s.isEmpty() ? List.of() : List.of(s.split(","));
	}

	private void setArt(Mood m, List<Video> videos) {
		StringBuilder b = new StringBuilder();
		int n = 0;
		for (Video v : videos) {
			if (n++ == ART) break;
			b.append((b.length() == 0) ? "" : ",").append(v.videoId);
		}
		if (n >= ART) prefs().edit().putString(KEY_ART + m.name(), b.toString()).apply();
	}

	/**
	 * Has the moods and genres that were never played get their covers, once, and learns which genres the songs listened to most
	 * are of, a few at a time; while nothing is starting to play. On the main thread.
	 */
	public void loadArt(MediaLib lib) {
		if (loadingArt || !isAvailable() || !NetworkState.isOnline()) return;
		if (!DiscoverPrefs.is(DiscoverPrefs.COVERS_MOBILE) && NewReleases.isMetered(lib.getContext())) return;
		long now = android.os.SystemClock.elapsedRealtime();
		if ((artTriedAt != 0) && ((now - artTriedAt) < artPause)) return;
		loadingArt = true;
		artTriedAt = now;
		tasteOf(lib).then(t -> App.get().getExecutor().submitTask(() -> {
			int failed = 0;
			int asked = 0;
			for (Taste.Liked s : t.songs.subList(0, Math.min(KINDS_OF, t.songs.size()))) {
				if ((failed >= 3) || (asked >= 8)) break;
				if (prefs().contains(KEY_KIND + s.videoId)) continue;
				asked++;
				calmly();
				try {
					setKinds(s.videoId, YoutubeMusic.radio(s.videoId).tags);
				} catch (IOException ex) {
					failed++;
				}
			}
			if (asked > 0) changed();
			int covers = 0;
			long told = 0;
			for (Mood m : Mood.values()) {
				if (failed >= 3) break;
				if (!m.isShown() || !artOf(m).isEmpty()) continue;
				covers++;
				calmly();
				try {
					List<Video> videos = own(m, t, 1);
					if (videos.size() < ART) videos = YoutubeMusic.playlist(m.playlists().get(0)).videos;
					// Played meanwhile: that says more.
					if (artOf(m).isEmpty()) setArt(m, videos);
					// (Each time all of a car's lists are read anew.)
					if ((android.os.SystemClock.elapsedRealtime() - told) > 10_000) {
						told = android.os.SystemClock.elapsedRealtime();
						changed();
					}
				} catch (IOException ex) {
					failed++;
				}
			}
			if (covers > 0) changed();
			DiagnosticLog.log(LogCat.MUSIC, "mood covers", "asked=" + covers, "songsLookedAt=" + asked, "failed=" + failed);
			return (failed == 0) && (asked < 8);
		})).main().onCompletion((done, err) -> {
			loadingArt = false;
			// Nothing left to ask for but the genres of what is played from now on.
			artPause = ((done != null) && done) ? (3 * 60 * 60_000L) : (10 * 60_000L);
			if (err != null) DiagnosticLog.w(LogCat.MUSIC, "mood covers failed", err);
		});
	}

	/** One request after the other with some time between them, not dozens at once: YouTube turns those away. Not on the main thread. */
	private static void calmly() {
		android.os.SystemClock.sleep(1500);
		me.aap.fermata.util.PlaybackCalm.awaitSteady(20_000);
	}

	// ---- What the user listens to ----

	private static final int KINDS_OF = 40;

	/** Nothing when the user wants the popular songs. */
	private FutureSupplier<Taste> tasteOf(MediaLib lib) {
		if (!DiscoverPrefs.is(DiscoverPrefs.MOODS_MINE)) return Completed.completed(Taste.NONE);
		return Taste.of(lib).map(t -> taste = t);
	}

	/** Without the library to ask: as it was found last, or what the play history tells. */
	private Taste lastTaste() {
		if (!DiscoverPrefs.is(DiscoverPrefs.MOODS_MINE)) return Taste.NONE;
		Taste t = taste;
		return (t != null) ? t : Taste.ofHistory();
	}

	private void setKinds(String videoId, List<String> tags) {
		StringBuilder b = new StringBuilder();
		for (Mood m : Mood.values()) {
			for (String t : tags) {
				if (!m.isTag(t)) continue;
				b.append((b.length() == 0) ? "" : ",").append(m.name());
				break;
			}
		}
		prefs().edit().putString(KEY_KIND + videoId, b.toString()).apply();
	}

	/** The play history was cleared: what was learnt from it goes too. */
	void forgetTaste() {
		taste = null;
		SharedPreferences.Editor e = prefs().edit();
		for (String k : prefs().getAll().keySet()) if (k.startsWith(KEY_KIND) || k.startsWith(KEY_ART)) e.remove(k);
		e.apply();
	}

	private boolean isKind(String videoId, Mood m) {
		return (',' + prefs().getString(KEY_KIND + videoId, "") + ',').contains(',' + m.name() + ',');
	}

	/** How good a song is to start {@code m} from: known to suit it, unknown, or known for something else (metal for Chill). */
	private double suits(String videoId, Mood m) {
		return isKind(videoId, m) ? 12 : prefs().getString(KEY_KIND + videoId, "").isEmpty() ? 1 : 0.2;
	}

	/** The genres that are not hidden, the ones of the songs played most first; {@code known}: only those. */
	public List<Mood> genres(boolean known) {
		List<Mood> all = Mood.shown(true);
		if (!DiscoverPrefs.is(DiscoverPrefs.MOODS_MINE)) return known ? List.of() : all;
		int[] score = new int[Mood.values().length];
		for (Song s : PlayHistory.get().list()) {
			String id = s.videoId();
			String kinds = (id == null) ? "" : prefs().getString(KEY_KIND + id, "");
			if (kinds.isEmpty()) continue;
			for (String k : kinds.split(",")) {
				Mood m = Mood.find(k);
				if ((m != null) && m.isGenre()) score[m.ordinal()] += 1 + Math.min(10, s.plays);
			}
		}
		if (known) all.removeIf(m -> score[m.ordinal()] == 0);
		all.sort((a, b) -> Integer.compare(score[b.ordinal()], score[a.ordinal()]));
		return all;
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
			needsNetwork(cb);
			return false;
		}
		Mood mood = moodOf(station);
		Video song = station.video();
		if ((mood == null) && (song == null)) return false;
		int gen = ++generation;
		pending = false;
		setLoading(station.id);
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
		// Only what has not started yet gives way to something else that is.
		pending = !alone;
		boolean onVideo = MusicPlayer.isWatchingYoutube(cb);
		if (!alone && !watching) cb.showLookingUp();
		FutureSupplier<Taste> liked = (mood == null) ? Completed.completed(Taste.NONE) : tasteOf(lib);
		liked.then(t -> App.get().getExecutor().submitTask(() -> {
			if (mood != null) return moodStation(mood, t);
			YoutubeMusic.Station s = YoutubeMusic.radio(song.videoId);
			if (!isPrivate()) setKinds(song.videoId, s.tags);
			return new Loaded(song, s);
		})).main().onCompletion((l, err) -> {
			if (gen != generation) return;
			// A video opened on YouTube's page meanwhile, which starts by itself.
			if (!queued && !onVideo && cb.isPlaying() && MusicPlayer.isWatchingYoutube(cb)) dropStart("video opened");
			if (gen != generation) return;
			pending = false;
			loading = null;
			if ((l == null) || (l.station.videos.isEmpty())) {
				if (err != null) DiagnosticLog.w(LogCat.MUSIC, "radio: failed", err, "station=" + station.id);
				changed();
				TopToast.show(R.drawable.network_weak, R.string.radio_failed);
				cb.lookUpFailed(lib.getContext().getString(R.string.radio_failed));
				return;
			}
			List<Video> videos = fromSeed(l.seed, l.station.videos);
			DiagnosticLog.log(LogCat.MUSIC, "radio: loaded", "songs=" + videos.size(), "watching=" + watching, "more=" + (l.station.more != null));
			if (mood != null) setArt(mood, videos);
			else if (DiscoverPrefs.is(DiscoverPrefs.KEEP_STATIONS) && !isPrivate()) remember(station);
			if (watching && watch(cb, videos, l.station.more, station)) {
				changed();
				return;
			}
			if (queued) append(lib, videos.subList(1, videos.size()), name);
			else play(cb, videos, name);
			SharedPreferences.Editor e = prefs().edit();
			if (l.station.more == null) e.remove(KEY_MORE);
			else e.putString(KEY_MORE, l.station.more);
			try {
				e.putString(KEY_STATION, station.toJson().toString());
			} catch (org.json.JSONException ex) {
				e.remove(KEY_STATION);
			}
			e.apply();
			changed();
		});
		return true;
	}

	/** Plays the best YouTube has for what was asked for by voice or typed, and its radio after it. */
	public void startFound(MediaSessionCallback cb, String query) {
		if (!isAvailable()) {
			cb.showLookingUp();
			cb.lookUpFailed(cb.getMediaLib().getContext().getString(R.string.radio_unavailable));
			return;
		}
		if (!NetworkState.isOnline()) {
			needsNetwork(cb);
			return;
		}
		int gen = ++generation;
		setLoading(null);
		cb.showLookingUp();
		pending = true;
		App.get().getExecutor().submitTask(() -> YoutubeSearch.search(query, 5)).main().onCompletion((l, err) -> {
			if (gen != generation) return;
			pending = false;
			DiagnosticLog.log(LogCat.MUSIC, "play from search", "found=" + ((l == null) ? -1 : l.size()));
			if ((l == null) || l.isEmpty()) cb.lookUpFailed(cb.getMediaLib().getContext().getString(R.string.radio_failed));
			else start(cb, Song.of(l.get(0), 0));
		});
	}

	/** Said where it can be seen: in the app, or on Android Auto's own media screen, which shows nothing of the app's. */
	private static void needsNetwork(MediaSessionCallback cb) {
		DiagnosticLog.log(LogCat.MUSIC, "radio: no connection");
		TopToast.show(R.drawable.network_off, R.string.radio_needs_network);
		cb.showLookingUp();
		cb.lookUpFailed(cb.getMediaLib().getContext().getString(R.string.radio_needs_network));
	}

	/** Something was asked for that has not started yet. */
	private boolean pending;

	/**
	 * The user started something else, paused or stopped: a station still loading does not come up over that. Not called when a
	 * list goes on by itself. On the main thread.
	 */
	public void dropStart(String why) {
		if (!pending) return;
		pending = false;
		generation++;
		DiagnosticLog.log(LogCat.MUSIC, "radio: start dropped", "why=" + why, "station=" + loading);
		setLoading(null);
	}

	private record Loaded(Video seed, YoutubeMusic.Station station) {}

	private static List<Video> listOf(Video v) {
		List<Video> l = new ArrayList<>(1);
		l.add(v);
		return l;
	}

	/** Songs for a mood or genre: made from what the user listens to ({@link #own}), or without any what YouTube Music picks. */
	private Loaded moodStation(Mood m, Taste t) throws IOException {
		List<Video> own = own(m, t, STATIONS);
		YoutubeMusic.Station s = null;
		// None, or too few to listen to: what is popular for the mood, with the user's own artists first.
		// To focus, songs one knows are not enough: there is some without words among them.
		if ((own.size() < MIN_OWN) || (m == Mood.FOCUS)) s = moodSongs(m);
		if (!own.isEmpty() || (s != null)) {
			List<Video> l = new ArrayList<>(own);
			if (s != null) l = mixed(l, s.videos);
			List<Video> theirs = new ArrayList<>();
			for (Video v : l) if ((theirs.size() < OWN_SONGS) && isBy(v, t.artists)) theirs.add(v);
			l = mixed(theirs, l);
			DiagnosticLog.log(LogCat.MUSIC, "radio: mood made", "mood=" + m.name(), "own=" + own.size(), "byOwnArtists=" + theirs.size(),
					"songs=" + l.size(), "liked=" + t.songs.size());
			// Going on, it is made anew, from other songs of the user.
			return new Loaded(l.get(0), new YoutubeMusic.Station(l, (s != null) ? s.more : (MOOD + m.name())));
		}
		// The playlists are gone, then: a song that a search finds, and its radio.
		List<Video> l = new ArrayList<>();
		for (String more : new String[]{"", " official video"}) {
			if (l.isEmpty()) songs(m.query + more, l);
		}
		if (l.isEmpty()) throw new IOException("Nothing found for " + m.query);
		return fromSearch(l);
	}

	private static final int STATIONS = 3;
	private static final int MIN_OWN = 15;

	/**
	 * Songs of the mood that go with what the user listens to: the radios of {@code stations} of their songs, others each time,
	 * tuned to the mood, taking turns. For a genre YouTube Music can't tune to, the plain radios of the ones known to be of it.
	 */
	private List<Video> own(Mood m, Taste t, int stations) {
		if (t.isEmpty()) return new ArrayList<>();
		boolean tune = m.codes.length != 0;
		if (!tune && !m.isGenre()) return new ArrayList<>();
		List<List<Video>> found = new ArrayList<>(stations);
		long start = android.os.SystemClock.elapsedRealtime();
		int failed = 0;
		for (Taste.Liked s : t.seeds(l -> suits(l.videoId, m), random, stations * 2 + 1)) {
			// One to wait for is enough where the connection is slow, and nobody waits long for none.
			long took = android.os.SystemClock.elapsedRealtime() - start;
			if ((found.size() == stations) || (failed == 2) || (took > (found.isEmpty() ? 6000 : 2500))) break;
			if (!tune && !isKind(s.videoId, m)) continue;
			// Known for something else: only for want of a better one.
			if (!found.isEmpty() && (suits(s.videoId, m) < 1)) continue;
			try {
				List<Video> l = tune ? YoutubeMusic.tuned(s.videoId, m.codes[random.nextInt(m.codes.length)]).videos : YoutubeMusic.radio(s.videoId).videos;
				l = new ArrayList<>(l);
				l.removeIf(v -> !isSong(v));
				if (l.size() < 5) continue;
				java.util.Collections.shuffle(l, random);
				found.add(l);
			} catch (IOException ex) {
				failed++;
				DiagnosticLog.w(LogCat.MUSIC, "radio: own mood failed", ex, "mood=" + m.name());
			}
		}
		return inTurns(found);
	}

	/** Not a mix of an hour, a clip of a few seconds, or something about a song. */
	static boolean isSong(Video v) {
		return ((v.durationMs <= 0) || ((v.durationMs >= 75_000) && (v.durationMs <= 9 * 60_000))) &&
				!NewReleases.NOT_A_SONG.matcher(v.title).find() && !NOT_THE_SONG.matcher(v.title).find();
	}

	private static final java.util.regex.Pattern NOT_THE_SONG = java.util.regex.Pattern.compile(
			"\\b(reversed?|backwards?|8d audio|ringtone|dance (practice|perform\\w*)|cover by|tik ?tok|mashup|nightcore|sped up|slowed)\\b",
			java.util.regex.Pattern.CASE_INSENSITIVE);

	/** The first of each, then the second of each, and so on; each song once. */
	static List<Video> inTurns(List<List<Video>> lists) {
		List<Video> all = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		boolean more = true;
		for (int i = 0; more; i++) {
			more = false;
			for (List<Video> l : lists) {
				if (i >= l.size()) continue;
				more = true;
				if (seen.add(l.get(i).videoId)) all.add(l.get(i));
			}
		}
		return all;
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

	private static final int OWN_SONGS = 6;

	/** Whether {@code v} is by one of {@code artists}, as far as its channel and title tell. */
	static boolean isBy(Video v, List<String> artists) {
		String ch = MusicTrackItem.cleanArtist(v.channel);
		String c = (ch == null) ? "" : ch.toLowerCase(java.util.Locale.ROOT);
		String t = ' ' + v.title.toLowerCase(java.util.Locale.ROOT) + ' ';
		for (String a : artists) {
			String n = a.trim().toLowerCase(java.util.Locale.ROOT);
			if (n.length() < 2) continue;
			if (c.equals(n) || c.startsWith(n + ',') || c.startsWith(n + " &") || c.equals(n + "vevo") || c.equals(n.replace(" ", "") + "vevo") ||
					c.equals(n + " official") || t.startsWith(' ' + n + " - ")) return true;
		}
		return false;
	}

	/** {@code own} among {@code others}: one, then two of the others, and so on; each song once. */
	static List<Video> mixed(List<Video> own, List<Video> others) {
		List<Video> l = new ArrayList<>(own.size() + others.size());
		Set<String> seen = new HashSet<>();
		for (Video v : own) seen.add(v.videoId);
		List<Video> rest = new ArrayList<>();
		for (Video v : others) if (seen.add(v.videoId)) rest.add(v);
		int r = 0;
		for (Video v : own) {
			l.add(v);
			for (int i = 0; (i < 2) && (r < rest.size()); i++) l.add(rest.get(r++));
		}
		l.addAll(rest.subList(r, rest.size()));
		return l;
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

	/** Nothing of what is played is kept then. */
	private static boolean isPrivate() {
		return me.aap.fermata.ui.activity.MainActivityPrefs.get().isPrivateModeEnabled();
	}

	private void remember(Song s) {
		save(withStation(list(), s, System.currentTimeMillis()));
	}

	/** A new one comes first; one started again stays where it is, or the covers would change places under the finger. */
	static List<Song> withStation(List<Song> old, Song s, long now) {
		Song n = new Song(s.id, s.title, s.artist, now, 1);
		List<Song> l = new ArrayList<>();
		boolean had = false;
		for (Song o : old) {
			// The moods are always there: earlier versions kept them here too.
			if (moodOf(o) != null) continue;
			boolean same = o.id.equals(s.id);
			had |= same;
			l.add(same ? n : o);
		}
		if (!had) l.add(0, n);
		return (l.size() > MAX_RECENT) ? new ArrayList<>(l.subList(0, MAX_RECENT)) : l;
	}

	// ---- Going on ----

	/** The Music queue was filled anew (or emptied): it only goes on as a radio if that is what it was filled with. */
	public void queueReplaced(boolean radio) {
		if (!radio) {
			pending = false;
			generation++;
			setLoading(null);
		}
		SharedPreferences p = prefs();
		if (!radio && !p.getBoolean(KEY_ACTIVE, false)) return;
		p.edit().putBoolean(KEY_ACTIVE, radio).remove(KEY_MORE).remove(KEY_STATION).apply();
		changed();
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
	private YoutubeMusic.Station more(@Nullable String token, String last, Set<String> have) throws IOException {
		Mood mood = ((token != null) && token.startsWith(MOOD)) ? Mood.find(token.substring(MOOD.length())) : null;
		if (mood != null) {
			YoutubeMusic.Station s = moodStation(mood, lastTaste()).station;
			List<Video> l = fresh(s.videos, have);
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

	private boolean watch(MediaSessionCallback cb, List<Video> videos, @Nullable String more, Song station) {
		int n = MusicPlayer.watchRadio(cb, videos);
		if (n < 0) return false;
		VideoRadio r = new VideoRadio();
		r.more = more;
		r.station = station;
		r.last = videos.get(videos.size() - 1).videoId;
		// Only as many as Up next takes; the rest of this part may come with a later one.
		for (int i = 0; i <= Math.min(n, videos.size() - 1); i++) r.seen.add(videos.get(i).videoId);
		watched = r;
		return true;
	}

	/** Up next was changed by hand (emptied, or filled with something else): it is no radio any more. */
	public void upNextReplaced() {
		if (watched == null) return;
		watched = null;
		changed();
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
