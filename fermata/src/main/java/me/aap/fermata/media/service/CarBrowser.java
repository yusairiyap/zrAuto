package me.aap.fermata.media.service;

import static android.support.v4.media.MediaBrowserCompat.MediaItem.FLAG_BROWSABLE;
import static android.support.v4.media.MediaBrowserCompat.MediaItem.FLAG_PLAYABLE;
import static androidx.media.utils.MediaConstants.*;
import static me.aap.utils.async.Completed.completed;
import static me.aap.utils.async.Completed.completedVoid;

import android.content.Context;
import android.content.res.Resources;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.support.v4.media.MediaBrowserCompat.MediaItem;
import android.support.v4.media.MediaDescriptionCompat;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.media.MediaBrowserServiceCompat.BrowserRoot;
import androidx.media.MediaBrowserServiceCompat.Result;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

import me.aap.fermata.R;
import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.addon.FermataAddon;
import me.aap.fermata.addon.MediaLibAddon;
import me.aap.fermata.addon.music.MusicAddon;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.addon.music.MusicQueue;
import me.aap.fermata.addon.music.MusicTrackItem;
import me.aap.fermata.discover.CarRow;
import me.aap.fermata.discover.Discover;
import me.aap.fermata.discover.DiscoverPrefs;
import me.aap.fermata.discover.LongPlays;
import me.aap.fermata.discover.Mood;
import me.aap.fermata.discover.NewReleases;
import me.aap.fermata.discover.PlayHistory;
import me.aap.fermata.discover.RadioPlayer;
import me.aap.fermata.discover.Song;
import me.aap.fermata.discover.Trending;
import me.aap.fermata.media.lib.DefaultMediaLib;
import me.aap.fermata.media.lib.ItemContainer;
import me.aap.fermata.media.lib.MediaLib.BrowsableItem;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.provider.CoverArt;
import me.aap.fermata.provider.FermataContentProvider;
import me.aap.fermata.provider.IconTile;
import me.aap.fermata.provider.StationArt;
import me.aap.fermata.spotify.SpotifyImportModel.Video;
import me.aap.fermata.spotify.YoutubeSearch;
import me.aap.fermata.ui.fragment.NavBarMediator;
import me.aap.fermata.ui.home.HomePins;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.fermata.util.NetworkState;
import me.aap.fermata.ytdl.YtDownloads;
import me.aap.utils.app.App;
import me.aap.utils.async.Async;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.pref.PreferenceStore.Pref;

/**
 * What Android Auto's own media screen shows of the app (the one its Now playing widget opens; the app's car screen is
 * another): four tabs, Home with rows of covers, Recents, Browse and Library. Android Auto draws it, bars and all; this only
 * says what is in it.
 * <p>
 * Every id starts with {@link #PREFIX}. A list is {@code car:<what>}, or {@code car:list/<library id>} for anything of the
 * library; what plays is {@code car:play/<list>/<key>}, so the song tapped plays with the list it was in behind it.
 */
final class CarBrowser {
	static final String PREFIX = "car:";
	private static final String ROOT = PREFIX + "root";
	private static final String HOME = PREFIX + "home";
	private static final String RECENT = PREFIX + "recent";
	private static final String BROWSE = PREFIX + "browse";
	private static final String LIBRARY = PREFIX + "library";
	private static final String NEW = PREFIX + "new";
	private static final String TRENDING = PREFIX + "trending";
	private static final String DOWNLOADS = PREFIX + "downloads";
	private static final String QUEUE = PREFIX + "queue";
	private static final String SEARCH = PREFIX + "search";
	private static final String LIST = PREFIX + "list/";
	/** The playlists, to add what plays to one of them. */
	private static final String ADD_TO = PREFIX + "addto";
	private static final String ADD_TO_ONE = PREFIX + "addto/";
	private static final String PLAY = PREFIX + "play/";
	/** The queue as it was left: whatever that is when it is tapped, not when the tile was made. */
	private static final String CONTINUE = PREFIX + "continue";
	private static final String SHUFFLE = PREFIX + "shuffle/";
	private static final String RADIO = PREFIX + "radio/";
	private static final String RADIO_CURRENT = "now";
	private static final String ACTION_RADIO = "me.aap.fermata.car.RADIO";
	private static final String ACTION_QUEUE = "me.aap.fermata.car.QUEUE";
	private static final Set<String> CARS = Set.of("com.google.android.projection.gearhead", "com.android.car.media",
			"com.android.car.carlauncher");
	private static final int LIST_ITEM = DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM;
	private static final int GRID_ITEM = DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM;
	private static final String DOWNLOADS_TAB = me.aap.fermata.ytdl.DownloadsAddon.class.getName();
	private static final int ROW_MAX = 8;
	private static final int LIST_MAX = 300;
	private static final long CHANGE_DELAY_MS = 1200;

	private static final int GREEN = 0xFF1E8E5A;
	private static final int BLUE = 0xFF3565C8;
	private static final int PINK = 0xFFC2406B;
	private static final int PURPLE = 0xFF7446C0;
	private static final int ORANGE = 0xFFCF6A2A;
	private static final int TEAL = 0xFF1C8290;
	private static final int GREY = 0xFF55606E;

	private final FermataMediaService service;
	private final DefaultMediaLib lib;
	private final MediaSessionCallback cb;
	private final Handler handler = new Handler(Looper.getMainLooper());
	private final Set<String> changed = new HashSet<>();
	private final Runnable tellChanged = this::tellChanged;
	private final Runnable newReleasesListener = () -> changed(HOME, NEW);
	private final Runnable historyListener = () -> changed(HOME, RECENT);
	private final Runnable stationsListener = () -> changed(HOME, BROWSE);
	private final Runnable libraryListener = () -> changed(HOME, LIBRARY);
	private int playGen;
	private final Runnable playedListener = () -> changed(HOME, RECENT, LIBRARY, NEW, TRENDING, DOWNLOADS);
	private final YtDownloads.Listener downloadsListener = this::downloadsChanged;
	private int downloads = -1;
	private final PreferenceStore.Listener prefsListener = (s, prefs) -> prefsChanged(prefs);
	private final Random random = new Random();
	/** The videos of the last search, which are only known here. */
	private static final int FOUND_MAX = 150;
	/**
	 * What the last searches found, by id. Android Auto searches as one types, and the list on its screen may be of a search
	 * before the last one that was answered: what was tapped in it was not found.
	 */
	private final java.util.Map<String, Song> found = new java.util.LinkedHashMap<>(64, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(java.util.Map.Entry<String, Song> eldest) {
			return size() > FOUND_MAX;
		}
	};
	/** Whether a car asked for anything: nothing is told, or kept up to date, before that. */
	private boolean inUse;
	private boolean browseActions;

	CarBrowser(FermataMediaService service, DefaultMediaLib lib, MediaSessionCallback cb) {
		this.service = service;
		this.lib = lib;
		this.cb = cb;
		NewReleases.get().addListener(newReleasesListener);
		PlayHistory.get().addListener(historyListener);
		RadioPlayer.get().addListener(stationsListener);
		ItemContainer.addContentListener(libraryListener);
		YtDownloads.get().addListener(downloadsListener);
		LongPlays.get().addListener(playedListener);
		DiscoverPrefs.store().addBroadcastListener(prefsListener);
	}

	void close() {
		NewReleases.get().removeListener(newReleasesListener);
		PlayHistory.get().removeListener(historyListener);
		RadioPlayer.get().removeListener(stationsListener);
		ItemContainer.removeContentListener(libraryListener);
		YtDownloads.get().removeListener(downloadsListener);
		LongPlays.get().removeListener(playedListener);
		DiscoverPrefs.store().removeBroadcastListener(prefsListener);
		handler.removeCallbacksAndMessages(null);
	}

	/** Whether a car's screen shows these lists (rather than the library's own folders). */
	boolean isInUse() {
		return inUse && !DiscoverPrefs.is(DiscoverPrefs.CAR_CLASSIC);
	}

	static boolean isCarId(@Nullable String id) {
		return (id != null) && id.startsWith(PREFIX);
	}

	/** The root for {@code client}, or null when it is to have the library's own folders (not a car, or the user prefers them). */
	@Nullable
	BrowserRoot root(String client, @Nullable Bundle hints, Bundle extras) {
		if (!CARS.contains(client)) return null;
		cb.onCarConnected();
		if (DiscoverPrefs.is(DiscoverPrefs.CAR_CLASSIC)) return null;
		inUse = true;
		int limit = (hints == null) ? 0 : hints.getInt(BROWSER_ROOT_HINTS_KEY_CUSTOM_BROWSER_ACTION_LIMIT, 0);
		browseActions = limit > 0;
		if (browseActions) {
			ArrayList<Bundle> l = new ArrayList<>();
			l.add(action(ACTION_RADIO, R.string.radio_start, R.drawable.radio));
			l.add(action(ACTION_QUEUE, R.string.music_queue_add, R.drawable.queue_music));
			extras.putParcelableArrayList(BROWSER_SERVICE_EXTRAS_KEY_CUSTOM_BROWSER_ACTION_ROOT_LIST, l);
		}
		DiagnosticLog.log(LogCat.HOST, "media screen connected", "client=" + client, "actions=" + limit,
				"tabs=" + ((hints == null) ? -1 : hints.getInt(BROWSER_ROOT_HINTS_KEY_ROOT_CHILDREN_LIMIT, -1)));
		return new BrowserRoot(ROOT, extras);
	}

	private Bundle action(String id, @StringRes int label, @DrawableRes int icon) {
		Bundle b = new Bundle();
		b.putString(EXTRAS_KEY_CUSTOM_BROWSER_ACTION_ID, id);
		b.putString(EXTRAS_KEY_CUSTOM_BROWSER_ACTION_LABEL, str(label));
		b.putString(EXTRAS_KEY_CUSTOM_BROWSER_ACTION_ICON_URI, resourceUri(icon).toString());
		return b;
	}

	private Uri resourceUri(@DrawableRes int res) {
		Resources r = ctx().getResources();
		return new Uri.Builder().scheme(android.content.ContentResolver.SCHEME_ANDROID_RESOURCE)
				.authority(r.getResourcePackageName(res)).appendPath(r.getResourceTypeName(res))
				.appendPath(r.getResourceEntryName(res)).build();
	}

	// ---- Changes ----

	private void changed(String... ids) {
		if (!inUse) return;
		handler.post(() -> {
			Collections.addAll(changed, ids);
			// One telling for what changes together (an import, a list written item by item).
			handler.removeCallbacks(tellChanged);
			handler.postDelayed(tellChanged, CHANGE_DELAY_MS);
		});
	}

	/** Told twice a second while something downloads: only a song more or less on the phone changes a list. */
	private void downloadsChanged() {
		if (!inUse) return;
		int n = YtDownloads.get().getDownloaded().size();
		if (n == downloads) return;
		downloads = n;
		changed(HOME, RECENT, LIBRARY, NEW, TRENDING, QUEUE, DOWNLOADS);
	}

	private void tellChanged() {
		List<String> ids = new ArrayList<>(changed);
		changed.clear();
		for (String id : ids) service.notifyChildrenChanged(id);
	}

	private void prefsChanged(List<Pref<?>> prefs) {
		if (prefs.contains(DiscoverPrefs.CAR_LAST)) cb.onCarLastChanged();
		if (prefs.contains(DiscoverPrefs.CAR_BUTTONS)) App.get().run(cb::refreshButtons);
		if (prefs.contains(DiscoverPrefs.CAR_TAB_BROWSE) || prefs.contains(DiscoverPrefs.CAR_TAB_RECENT)) changed(ROOT);
		if (prefs.contains(DiscoverPrefs.CAR_ROWS) || prefs.contains(DiscoverPrefs.CAR_ROWS_HIDDEN)) changed(HOME);
		if (prefs.contains(DiscoverPrefs.CAR_ROWS_HIDDEN)) changed(BROWSE);
		if (prefs.contains(DiscoverPrefs.CAR_COVERS) || prefs.contains(DiscoverPrefs.CAR_ROWS_LIST)) changed(ROOT, HOME, BROWSE);
		if (NavBarMediator.isTabsPref(prefs)) changed(HOME, LIBRARY);
	}

	// ---- Lists ----

	void load(String id, Result<List<MediaItem>> result) {
		result.detach();
		// Asked for on a binder's thread at times; what follows reads the player and the library.
		App.get().run(() -> {
			FutureSupplier<List<MediaItem>> f;
			try {
				f = children(id);
			} catch (RuntimeException ex) {
				DiagnosticLog.e(LogCat.HOST, "media screen list failed", "id=" + id, ex);
				result.sendResult(new ArrayList<>());
				return;
			}
			f.main().onCompletion((l, err) -> {
				if (err != null) DiagnosticLog.w(LogCat.HOST, "media screen list failed", "id=" + id, err);
				List<MediaItem> r = (l == null) ? new ArrayList<>() : l;
				DiagnosticLog.d(LogCat.HOST, "media screen list", "id=" + id, "items=" + r.size());
				result.sendResult((r.size() > LIST_MAX) ? new ArrayList<>(r.subList(0, LIST_MAX)) : r);
			});
		});
	}

	private FutureSupplier<List<MediaItem>> children(String id) {
		switch (id) {
			case ROOT:
				return completed(tabs());
			case HOME:
				return home();
			case RECENT:
				return completed(recent());
			case BROWSE:
				return completed(browse());
			case LIBRARY:
				return library();
			case NEW:
				NewReleases.get().refresh(lib, false);
				return completed(songs(NEW, NewReleases.get().list(), null, true));
			case TRENDING:
				return Trending.load().map(l -> songs(TRENDING, l, null, false));
			case DOWNLOADS:
				return completed(withShuffle(DOWNLOADS, songs(DOWNLOADS, downloads(), null, false)));
			case QUEUE:
				return completed(queue());
			case ADD_TO:
				return playlistsToAddTo();
		}
		if (id.startsWith(LIST)) return list(id);
		return completed(new ArrayList<>());
	}

	private List<MediaItem> tabs() {
		List<MediaItem> l = new ArrayList<>(4);
		// Each row says how it looks (see #look); this is for a car that does not ask the items.
		boolean covers = false;
		for (CarRow r : CarRow.shown()) covers |= !r.isList();
		int style = covers ? GRID_ITEM : LIST_ITEM;
		l.add(tab(HOME, R.string.home, R.drawable.home_page, style));
		if (DiscoverPrefs.is(DiscoverPrefs.CAR_TAB_RECENT)) l.add(tab(RECENT, R.string.car_tab_recent, R.drawable.history, LIST_ITEM));
		if (DiscoverPrefs.is(DiscoverPrefs.CAR_TAB_BROWSE) && RadioPlayer.isAvailable())
			l.add(tab(BROWSE, R.string.car_tab_browse, R.drawable.search, style));
		l.add(tab(LIBRARY, R.string.car_tab_library, R.drawable.media_library, LIST_ITEM));
		return l;
	}

	/** The entries of {@code l} from {@code from} on look as the user wants {@code row} to: large covers, or a list. */
	private static void look(List<MediaItem> l, int from, CarRow row) {
		int style = row.isList() ? LIST_ITEM : GRID_ITEM;
		for (MediaItem i : l.subList(from, l.size())) {
			Bundle b = i.getDescription().getExtras();
			if (b != null) b.putInt(DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM, style);
		}
	}

	private MediaItem tab(String id, @StringRes int title, @DrawableRes int icon, int style) {
		MediaDescriptionCompat.Builder b = new MediaDescriptionCompat.Builder().setMediaId(id).setTitle(str(title))
				.setIconBitmap(IconTile.tab(ctx(), icon)).setExtras(styles(new Bundle(), style));
		return new MediaItem(b.build(), FLAG_BROWSABLE);
	}

	private static Bundle styles(Bundle b, int style) {
		b.putInt(DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, style);
		b.putInt(DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, style);
		return b;
	}

	private FutureSupplier<List<MediaItem>> home() {
		NewReleases.get().refresh(lib, false);
		return shortcuts(str(R.string.car_row_shortcuts)).map(shortcuts -> {
			List<MediaItem> l = new ArrayList<>();
			for (CarRow r : CarRow.shown()) {
				int from = l.size();
				switch (r) {
					case SHORTCUTS -> l.addAll(shortcuts);
					case NEW_RELEASES -> newReleases(l);
					case RECENT -> l.addAll(songs(RECENT, first(PlayHistory.get().recent(), ROW_MAX), str(R.string.recently_played), false));
					case STATIONS -> stations(l, str(R.string.radio_recent), ROW_MAX);
					case MOODS -> moods(l, str(R.string.radio_moods), Mood.shown(false), 6);
					case GENRES -> moods(l, str(R.string.radio_genres), RadioPlayer.get().genres(false), 6);
				}
				look(l, from, r);
			}
			return l;
		});
	}

	private void newReleases(List<MediaItem> to) {
		List<Song> s = NewReleases.get().list();
		if (s.isEmpty() || !MusicPlayer.isEnabled()) return;
		String group = str(NewReleases.get().isGeneral() ? R.string.new_music_videos : R.string.new_releases);
		to.addAll(songs(NEW, first(s, ROW_MAX - 1), group, true));
		if (s.size() >= ROW_MAX) {
			to.add(folder(NEW, str(R.string.car_see_all), null, IconTile.uri(R.drawable.new_releases, PURPLE), group, LIST_ITEM));
		}
	}

	/** What one goes back to most: the queue as it was left, Favorites, the downloads and the playlists, pinned ones first. */
	private FutureSupplier<List<MediaItem>> shortcuts(@Nullable String group) {
		List<MediaItem> l = new ArrayList<>();
		MusicQueue q = queueOf();
		if ((q != null) && !q.isEmpty()) {
			MusicTrackItem at = MusicPlayer.getCurrentTrack(cb);
			if (at == null) at = q.getSavedCurrent();
			if (at == null) at = q.getTrack(0);
			String name = q.getOrigin();
			if (at != null) {
				l.add(playable(CONTINUE, str(R.string.car_continue), (name == null) ? at.getName() : at.getName() + " · " + name,
						art(at.getVideoId(), R.drawable.play, GREEN), group, null));
			}
		}
		Set<String> hidden = NavBarMediator.getHiddenTabs(DiscoverPrefs.store());
		if (!hidden.contains("favorites")) {
			l.add(folder(listId(lib.getFavorites()), str(R.string.favorites), null, IconTile.uri(R.drawable.favorite_filled, PINK), group, LIST_ITEM));
		}
		if (!YtDownloads.get().getDownloaded().isEmpty() && !hidden.contains(DOWNLOADS_TAB)) {
			l.add(folder(DOWNLOADS, str(R.string.car_downloads), null, IconTile.uri(R.drawable.download_done, TEAL), group, LIST_ITEM));
		}
		if (hidden.contains("playlists")) return completed(l);
		return childrenOf(lib.getPlaylists()).then(children -> {
			List<Item> lists = new ArrayList<>(children);
			List<String> pins = HomePins.ids(DiscoverPrefs.store());
			Collections.sort(lists, (a, b) -> Integer.compare(pinOf(pins, a), pinOf(pins, b)));
			return Async.forEach(p -> {
				if (l.size() >= ROW_MAX) return null;
				return item(p, null, group).map(i -> {
					if (i != null) l.add(i);
					return (Void) null;
				});
			}, lists);
		}).map(v -> l).ifFail(err -> l);
	}

	private static FutureSupplier<List<Item>> childrenOf(BrowsableItem b) {
		return b.getChildren();
	}

	private static int pinOf(List<String> pins, Item i) {
		int n = pins.indexOf(i.getId());
		return (n == -1) ? Integer.MAX_VALUE : n;
	}

	private List<MediaItem> recent() {
		List<MediaItem> l = new ArrayList<>();
		Calendar c = Calendar.getInstance();
		c.set(Calendar.HOUR_OF_DAY, 0);
		c.set(Calendar.MINUTE, 0);
		c.set(Calendar.SECOND, 0);
		c.set(Calendar.MILLISECOND, 0);
		long today = c.getTimeInMillis();
		c.add(Calendar.DAY_OF_YEAR, -1);
		long yesterday = c.getTimeInMillis();
		c.add(Calendar.DAY_OF_YEAR, -5);
		long week = c.getTimeInMillis();
		for (Song s : first(PlayHistory.get().recent(), 100)) {
			int group = (s.time >= today) ? R.string.car_today : (s.time >= yesterday) ? R.string.car_yesterday :
					(s.time >= week) ? R.string.car_this_week : R.string.car_earlier;
			l.add(song(RECENT, s, str(group), false));
		}
		return l;
	}

	private List<MediaItem> browse() {
		List<MediaItem> l = new ArrayList<>();
		String music = str(R.string.car_browse_music);
		l.add(folder(NEW, str(NewReleases.get().isGeneral() ? R.string.new_music_videos : R.string.new_releases), null,
				IconTile.uri(R.drawable.new_releases, PURPLE), music, LIST_ITEM));
		l.add(folder(TRENDING, str(R.string.car_trending), null, IconTile.uri(R.drawable.trending, ORANGE), music, LIST_ITEM));
		look(l, 0, CarRow.NEW_RELEASES);
		int from = l.size();
		stations(l, str(R.string.radio_recent), Integer.MAX_VALUE);
		look(l, from, CarRow.STATIONS);
		// Switched off, they are nowhere on this screen, not only off the Home tab.
		List<CarRow> shown = CarRow.shown();
		from = l.size();
		if (shown.contains(CarRow.MOODS)) moods(l, str(R.string.radio_moods), Mood.shown(false), 20);
		look(l, from, CarRow.MOODS);
		from = l.size();
		if (shown.contains(CarRow.GENRES)) moods(l, str(R.string.radio_genres), RadioPlayer.get().genres(false), 20);
		look(l, from, CarRow.GENRES);
		return l;
	}

	/** The same as on Home's Radio card (RadioWidget#tiles): the radio of what plays, unless that is one of them, and the stations kept. */
	private void stations(List<MediaItem> to, @Nullable String group, int max) {
		if (!RadioPlayer.isAvailable()) return;
		List<Song> kept = RadioPlayer.get().list();
		Set<String> seen = new LinkedHashSet<>();
		int n = 0;
		Song on = RadioPlayer.get().getPlaying(cb);
		Song now = (on != null) ? on : Song.of(Discover.playing(cb));
		boolean there = (on != null) && ((RadioPlayer.moodOf(on) != null) || kept.stream().anyMatch(k -> k.id.equals(on.id)));
		if (!there && (now != null) && (now.videoId() != null)) {
			if (on != null) to.add(station(on, group));
			else to.add(playable(RADIO + RADIO_CURRENT, str(R.string.radio_from_playing), now.shownTitle(), StationArt.uri(now), group, null));
			seen.add(now.id);
			n++;
		}
		for (Song s : kept) {
			if (n >= max) return;
			// The moods have a row of their own.
			if ((RadioPlayer.moodOf(s) != null) || !seen.add(s.id)) continue;
			to.add(station(s, group));
			n++;
		}
	}

	private MediaItem station(Song s, @Nullable String group) {
		String id = RADIO + Uri.encode(s.id) + '/' + Uri.encode(s.title) + '/' + Uri.encode((s.artist == null) ? "" : s.artist);
		return playable(id, RadioPlayer.nameOf(ctx(), s), s.shownArtist(), StationArt.uri(s), group, null);
	}

	private void moods(List<MediaItem> to, @Nullable String group, List<Mood> moods, int max) {
		if (!RadioPlayer.isAvailable()) return;
		RadioPlayer.get().loadArt(lib);
		int n = 0;
		for (Mood m : moods) {
			if (n++ >= max) return;
			Song s = RadioPlayer.stationOf(m);
			to.add(playable(RADIO + Uri.encode(s.id), str(m.title), null, StationArt.uri(s), group, null));
		}
	}

	private FutureSupplier<List<MediaItem>> library() {
		List<MediaItem> l = new ArrayList<>();
		// What the user has taken off the app's own bar is not here either.
		Set<String> hidden = NavBarMediator.getHiddenTabs(DiscoverPrefs.store());
		Resources r = ctx().getResources();
		if (!hidden.contains("favorites")) {
			l.add(folder(listId(lib.getFavorites()), str(R.string.favorites), null, IconTile.uri(R.drawable.favorite_filled, PINK), null, LIST_ITEM));
		}
		if (!hidden.contains("playlists")) {
			l.add(folder(listId(lib.getPlaylists()), str(R.string.playlists), null, IconTile.uri(R.drawable.playlist, BLUE), null, LIST_ITEM));
		}
		l.add(folder(ADD_TO, str(R.string.car_add_to), str(R.string.car_add_to_sub), IconTile.uri(R.drawable.playlist_add, PURPLE), null, LIST_ITEM));
		int downloads = YtDownloads.get().getDownloaded().size();
		if ((downloads > 0) && !hidden.contains(DOWNLOADS_TAB)) {
			l.add(folder(DOWNLOADS, str(R.string.car_downloads), r.getQuantityString(R.plurals.music_queue_size, downloads, downloads),
					IconTile.uri(R.drawable.download_done, TEAL), null, LIST_ITEM));
		}
		MusicQueue q = queueOf();
		if ((q != null) && !q.isEmpty()) {
			l.add(folder(QUEUE, str(R.string.music_queue), r.getQuantityString(R.plurals.music_queue_size, q.size(), q.size()),
					IconTile.uri(R.drawable.queue_music, GREEN), null, LIST_ITEM));
		}
		if (!hidden.contains("folders")) {
			l.add(folder(listId(lib.getFolders()), str(R.string.folders), null, IconTile.uri(me.aap.utils.R.drawable.folder, GREY), null, LIST_ITEM));
		}
		for (String name : NavBarMediator.getTabs(DiscoverPrefs.store())) {
			FermataAddon a = AddonManager.get().getAddon(name);
			// The queue has its row above, and the YouTube tab is a page with nothing to list.
			if (hidden.contains(name) || !(a instanceof MediaLibAddon m) || (a instanceof MusicAddon) || (a.getAddonId() == R.id.youtube_fragment)) continue;
			if (!(m.getRootItem(lib) instanceof BrowsableItem root)) continue;
			l.add(folder(listId(root), str(a.getInfo().addonName), null, IconTile.uri(a.getInfo().icon, ORANGE), null, LIST_ITEM));
		}
		return completed(l);
	}

	private FutureSupplier<List<MediaItem>> playlistsToAddTo() {
		return childrenOf(lib.getPlaylists()).map(children -> {
			List<MediaItem> l = new ArrayList<>();
			for (Item i : children) {
				if (i instanceof me.aap.fermata.media.lib.MediaLib.Playlist p) {
					l.add(playable(ADD_TO_ONE + Uri.encode(p.getId()), p.getName(), null, IconTile.uri(R.drawable.playlist_add, BLUE), null, null));
				}
			}
			return l;
		});
	}

	private void addTo(String id) {
		String pl = decode(id, ADD_TO_ONE);
		((me.aap.fermata.media.lib.MediaLib) lib).getPlaylists().getUnsortedChildren().main().onSuccess(l -> {
			for (Item i : l) {
				if (!i.getId().equals(pl) || !(i instanceof me.aap.fermata.media.lib.MediaLib.Playlist p)) continue;
				me.aap.fermata.discover.CarPlaylist.addPlaying(cb, p);
				return;
			}
		});
	}

	private List<Song> downloads() {
		List<Song> l = new ArrayList<>();
		for (YtDownloads.Entry e : YtDownloads.get().getDownloaded()) {
			l.add(new Song(YtDownloads.ID_PREFIX + e.videoId, (e.title == null) ? e.getDisplayTitle() : e.title, e.artist, 0, 0));
		}
		return l;
	}

	private List<MediaItem> queue() {
		List<MediaItem> l = new ArrayList<>();
		MusicQueue q = queueOf();
		if (q == null) return l;
		List<MusicTrackItem> order = q.getPlayOrder();
		// From the song playing on, so the list opens where the music is.
		int at = Math.max(0, order.indexOf(MusicPlayer.getCurrentTrack(cb)));
		for (MusicTrackItem t : order.subList(at, order.size())) {
			l.add(downloaded(playable(playId(QUEUE, t.getId()), t.getName(), t.getArtistName(), art(t.getVideoId(), R.drawable.music, GREY),
					null, null), t.getVideoId()));
		}
		return l;
	}

	@Nullable
	private MusicQueue queueOf() {
		MusicAddon a = MusicAddon.get();
		return (a == null) ? null : a.getQueue(lib);
	}

	/** Anything of the library with something in it: a playlist, Favorites, a folder. */
	private FutureSupplier<List<MediaItem>> list(String id) {
		return lib.getItem(decode(id, LIST)).then(i -> {
			if (!(i instanceof BrowsableItem b)) return completed(new ArrayList<MediaItem>());
			List<MediaItem> l = new ArrayList<>();
			return b.getChildren().then(children -> {
				List<Item> c = new ArrayList<>(children);
				return Async.forEach(x -> {
					if (l.size() >= LIST_MAX) return null;
					return item(x, id, null).map(m -> {
						if (m != null) l.add(m);
						return (Void) null;
					});
				}, c);
			}).map(v -> withShuffle(id, l));
		});
	}

	private List<MediaItem> withShuffle(String list, List<MediaItem> l) {
		int songs = 0;
		for (MediaItem i : l) if (i.isPlayable()) songs++;
		if ((songs > 2) && MusicPlayer.isEnabled()) {
			l.add(0, playable(SHUFFLE + Uri.encode(list), str(R.string.shuffle), null, IconTile.uri(R.drawable.shuffle, GREEN), null, null));
		}
		return l;
	}

	// ---- Entries ----

	/** An item of the library as an entry of {@code list}; its picture, or a tile where it has none. */
	private FutureSupplier<MediaItem> item(Item i, @Nullable String list, @Nullable String group) {
		return i.getMediaDescription().map(d -> {
			String vid = (i instanceof PlayableItem p) ? YtDownloads.videoIdOf(p) : null;
			Uri art = d.getIconUri();
			boolean browsable = i instanceof BrowsableItem;
			if (vid != null) art = art(vid, R.drawable.music, GREY);
			else if ((art != null) && FermataContentProvider.isSupportedFileScheme(art.getScheme())) art = CoverArt.uri(art);
			else if (browsable) art = IconTile.uri(i.getIcon(), (i instanceof me.aap.fermata.media.lib.MediaLib.Playlist) ? BLUE : GREY);
			else art = IconTile.uri(((PlayableItem) i).isVideo() ? R.drawable.video : R.drawable.music, GREY);
			CharSequence title = (d.getTitle() == null) ? i.getName() : d.getTitle();
			if (browsable) return folder(listId(i), title, d.getSubtitle(), art, group, LIST_ITEM);
			CharSequence sub = d.getSubtitle();
			Song g = (vid == null) ? null : Song.of((PlayableItem) i);
			if (g != null) {
				// As in the other lists: the song and its artist, not the video's whole title.
				title = g.shownTitle();
				sub = g.shownArtist();
			} else {
				title = withoutNumber(title.toString(), i.getName());
			}
			return played(playable(playId((list == null) ? "" : list, i.getId()), title, sub, art, group, vid), songId((PlayableItem) i));
		}).ifFail(err -> null);
	}

	/** The mark of how far a long one was played, for what goes on from there when it is tapped. */
	private static MediaItem played(MediaItem m, @Nullable String songId) {
		LongPlays.Place p = LongPlays.get().find(songId);
		Bundle b = m.getDescription().getExtras();
		if ((p == null) || (b == null)) return m;
		b.putInt(DESCRIPTION_EXTRAS_KEY_COMPLETION_STATUS, DESCRIPTION_EXTRAS_VALUE_COMPLETION_STATUS_PARTIALLY_PLAYED);
		b.putDouble(DESCRIPTION_EXTRAS_KEY_COMPLETION_PERCENTAGE, p.part());
		return m;
	}

	/** The sign for a song that is on the phone. */
	private static MediaItem downloaded(MediaItem m, @Nullable String videoId) {
		Bundle b = m.getDescription().getExtras();
		if ((b != null) && YtDownloads.get().isDownloaded(videoId)) {
			b.putLong(MediaDescriptionCompat.EXTRA_DOWNLOAD_STATUS, MediaDescriptionCompat.STATUS_DOWNLOADED);
		}
		return m;
	}

	/** The library puts "3. " in front of a playlist's songs, unless that is the song's own name. */
	private static String withoutNumber(String title, String name) {
		int i = 0;
		while ((i < title.length()) && Character.isDigit(title.charAt(i))) i++;
		if ((i == 0) || !title.startsWith(". ", i) || name.startsWith(title.substring(0, i + 2))) return title;
		return title.substring(i + 2);
	}

	private List<MediaItem> songs(String list, List<Song> songs, @Nullable String group, boolean date) {
		List<MediaItem> l = new ArrayList<>(songs.size());
		for (Song s : songs) l.add(song(list, s, group, date));
		return l;
	}

	private MediaItem song(String list, Song s, @Nullable String group, boolean date) {
		String artist = s.shownArtist();
		if (date && !NewReleases.get().isGeneral() && (s.time > 0)) {
			CharSequence ago = android.text.format.DateUtils.getRelativeTimeSpanString(s.time, System.currentTimeMillis(),
					android.text.format.DateUtils.DAY_IN_MILLIS);
			artist = (artist == null) ? ago.toString() : artist + " · " + ago;
		}
		MediaItem m = playable(playId(list, s.id), s.shownTitle(), artist, art(s.videoId(), R.drawable.music, GREY), group, s.videoId());
		// What was searched for starts its radio, from the beginning.
		return SEARCH.equals(list) ? m : played(m, s.id);
	}

	private static Uri art(@Nullable String videoId, @DrawableRes int icon, int color) {
		if (videoId == null) return IconTile.uri(icon, color);
		return CoverArt.ofVideo(videoId);
	}

	private MediaItem folder(String id, CharSequence title, @Nullable CharSequence sub, Uri art, @Nullable String group, int style) {
		Bundle b = styles(new Bundle(), style);
		if (group != null) b.putString(DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, group);
		return new MediaItem(new MediaDescriptionCompat.Builder().setMediaId(id).setTitle(title).setSubtitle(sub).setIconUri(art)
				.setExtras(b).build(), FLAG_BROWSABLE);
	}

	/** @param videoId a YouTube song's, which can start a radio and join the queue; null for nothing of the kind */
	private MediaItem playable(String id, CharSequence title, @Nullable CharSequence sub, Uri art, @Nullable String group,
														 @Nullable String videoId) {
		Bundle b = new Bundle();
		if (group != null) b.putString(DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, group);
		if (browseActions && (videoId != null) && RadioPlayer.isAvailable()) {
			ArrayList<String> l = new ArrayList<>(2);
			l.add(ACTION_RADIO);
			l.add(ACTION_QUEUE);
			b.putStringArrayList(DESCRIPTION_EXTRAS_KEY_CUSTOM_BROWSER_ACTION_ID_LIST, l);
		}
		return downloaded(new MediaItem(new MediaDescriptionCompat.Builder().setMediaId(id).setTitle(title).setSubtitle(sub).setIconUri(art)
				.setExtras(b).build(), FLAG_PLAYABLE), videoId);
	}

	private static String listId(Item i) {
		return LIST + Uri.encode(i.getId());
	}

	private static String playId(String list, String key) {
		return PLAY + Uri.encode(list) + '/' + Uri.encode(key);
	}

	private static String decode(String id, String prefix) {
		return Uri.decode(id.substring(prefix.length()));
	}

	// ---- Playing ----

	/** Plays what was tapped (its {@code id} is one of this class's). */
	void play(String id) {
		int gen = ++playGen;
		DiagnosticLog.log(LogCat.HOST, "media screen play", "id=" + id);
		if (CONTINUE.equals(id)) {
			continueQueue();
		} else if (id.startsWith(ADD_TO_ONE)) {
			addTo(id);
		} else if (id.startsWith(RADIO)) {
			radio(id);
		} else if (id.startsWith(SHUFFLE)) {
			String list = decode(id, SHUFFLE);
			itemsOf(list).main().onSuccess(l -> {
				if (l.isEmpty() || (gen != playGen)) return;
				MusicQueue q = queueOf();
				if (q != null) q.getPrefs().setShufflePref(true);
				playList(l, random.nextInt(l.size()), 0);
			});
		} else if (id.startsWith(PLAY)) {
			String[] p = id.substring(PLAY.length()).split("/", 2);
			if (p.length == 2) play(Uri.decode(p[0]), Uri.decode(p[1]));
		}
	}

	private void radio(String id) {
		String[] p = id.substring(RADIO.length()).split("/", 3);
		Song s;
		if (RADIO_CURRENT.equals(p[0])) {
			s = Song.of(Discover.playing(cb));
		} else {
			String artist = (p.length > 2) ? Uri.decode(p[2]) : "";
			s = new Song(Uri.decode(p[0]), (p.length > 1) ? Uri.decode(p[1]) : p[0], artist.isEmpty() ? null : artist, 0, 0);
		}
		if (s != null) RadioPlayer.get().start(cb, s);
	}

	/** The queue goes on with the song it was left at, from where that song was left. */
	private void continueQueue() {
		MusicQueue q = queueOf();
		if ((q == null) || q.isEmpty()) return;
		MusicTrackItem cur = MusicPlayer.getCurrentTrack(cb);
		if (cur != null) {
			MusicPlayer.playQueued(cb, cur);
			return;
		}
		MusicTrackItem t = q.getSavedCurrent();
		DiagnosticLog.log(LogCat.HOST, "media screen continue", "saved=" + t, "pos=" + (q.getSavedPosition() / 1000) + 's', "queue=" + q.size());
		if (t != null) MusicPlayer.playQueuedFrom(cb, t, q.getSavedPosition());
		else MusicPlayer.playQueued(cb, q.getPlayOrder().get(0));
	}

	private void play(String list, String key) {
		if (QUEUE.equals(list)) {
			MusicQueue q = queueOf();
			if (q == null) return;
			for (MusicTrackItem t : q.getTracks()) {
				if (!t.getId().equals(key)) continue;
				MusicPlayer.playQueued(cb, t);
				return;
			}
			return;
		}
		// A song found by a search has nothing of its own behind it: its radio.
		if (SEARCH.equals(list)) {
			playFound(key);
			return;
		}
		int gen = playGen;
		itemsOf(list).main().onCompletion((l, err) -> {
			// Something else was tapped while this list was looked up.
			if (gen != playGen) return;
			int idx = -1;
			for (int i = 0; (l != null) && (i < l.size()); i++) {
				PlayableItem p = l.get(i);
				if (key.equals(p.getId()) || key.equals(p.getOrigId())) {
					idx = i;
					break;
				}
			}
			if ((idx != -1) && MusicPlayer.isEnabled() && !(l.get(idx) instanceof me.aap.fermata.media.lib.MediaLib.StreamItem)) {
				// A long one goes on from where its mark says.
				LongPlays.Place at = LongPlays.get().find(songId(l.get(idx)));
				playList(l, idx, (at == null) ? 0 : at.pos());
			} else {
				// Not in its list any more, a channel, or no Music addon: by itself, as the library plays it.
				cb.onPlayFromMediaId(key, null);
			}
		});
	}

	private void playFound(String key) {
		Song s = found.get(key);
		if (s != null) {
			RadioPlayer.get().start(cb, s);
			return;
		}
		String id = key.startsWith(YtDownloads.ID_PREFIX) ? key.substring(YtDownloads.ID_PREFIX.length()) : "";
		if (id.isEmpty()) return;
		// Found before the app was started again: what it is called is asked for first.
		DiagnosticLog.log(LogCat.HOST, "media screen search result looked up", "id=" + id);
		int gen = playGen;
		cb.showLookingUp();
		App.get().getExecutor().submitTask(() -> YoutubeSearch.lookUpById(id)).main().onCompletion((v, err) -> {
			if (gen == playGen) RadioPlayer.get().start(cb, (v != null) ? Song.of(v, 0) : new Song(key, id, null, 0, 0));
		});
	}

	@Nullable
	private static String songId(PlayableItem i) {
		Song s = Song.of(i);
		return (s == null) ? null : s.id;
	}

	private void playList(List<PlayableItem> l, int idx, long pos) {
		if (!MusicPlayer.playList(cb, l, idx, pos)) cb.onPlayFromMediaId(l.get(idx).getId(), null);
	}

	private FutureSupplier<List<PlayableItem>> itemsOf(String list) {
		switch (list) {
			case NEW:
				return Discover.items(lib, NewReleases.get().list(), str(R.string.new_releases));
			case RECENT:
				return Discover.items(lib, PlayHistory.get().recent(), str(R.string.recently_played));
			case DOWNLOADS:
				return Discover.items(lib, downloads(), str(R.string.car_downloads));
			case TRENDING:
				return Trending.load().then(l -> Discover.items(lib, l, str(R.string.car_trending)));
		}
		if (!list.startsWith(LIST)) return completed(new ArrayList<>());
		return lib.getItem(decode(list, LIST)).then(i -> (i instanceof BrowsableItem b) ? b.getPlayableChildren(false) : completed(new ArrayList<>()));
	}

	/** A button of an entry (Start radio, Add to queue). */
	void action(String action, @Nullable Bundle extras, Result<Bundle> result) {
		String id = (extras == null) ? null : extras.getString(EXTRAS_KEY_CUSTOM_BROWSER_ACTION_MEDIA_ITEM_ID);
		String[] p = ((id == null) || !id.startsWith(PLAY)) ? new String[0] : id.substring(PLAY.length()).split("/", 2);
		if (p.length != 2) {
			result.sendError(null);
			return;
		}
		result.detach();
		String key = Uri.decode(p[1]);
		String list = Uri.decode(p[0]);
		App.get().run(() -> (SEARCH.equals(list) ? completed(Discover.itemsNow(lib, new ArrayList<>(found.values()), "")) : itemsOf(list)).main().onCompletion((l, err) -> {
			PlayableItem item = null;
			for (int i = 0; (l != null) && (i < l.size()) && (item == null); i++) {
				if (key.equals(l.get(i).getId()) || key.equals(l.get(i).getOrigId())) item = l.get(i);
			}
			Bundle b = new Bundle();
			if (item == null) {
				result.sendError(b);
			} else if (ACTION_RADIO.equals(action)) {
				RadioPlayer.get().start(cb, item);
				b.putString(EXTRAS_KEY_CUSTOM_BROWSER_ACTION_RESULT_SHOW_PLAYING_ITEM, "");
				result.sendResult(b);
			} else {
				MusicQueue q = queueOf();
				if (q != null) {
					MusicTrackItem at = MusicPlayer.getCurrentTrack(cb);
					q.addAfter((at == null) ? q.getSavedCurrent() : at, Collections.singletonList(item));
				}
				b.putString(EXTRAS_KEY_CUSTOM_BROWSER_ACTION_RESULT_MESSAGE, str(R.string.car_queued));
				result.sendResult(b);
			}
		}));
	}

	// ---- Search ----

	/** The library's playlists and played songs that match, then YouTube's videos. */
	void search(String query, Result<List<MediaItem>> result) {
		result.detach();
		App.get().run(() -> {
			String q = query.trim().toLowerCase(Locale.ROOT);
			List<MediaItem> l = new ArrayList<>();
			childrenOf(lib.getPlaylists()).then(children -> Async.forEach(x -> {
				if (!x.getName().toLowerCase(Locale.ROOT).contains(q)) return completedVoid();
				return item(x, null, str(R.string.playlists)).map(m -> {
					if (m != null) l.add(m);
					return (Void) null;
				});
			}, new ArrayList<Item>(children))).main().onCompletion((v, err) -> {
				int n = 0;
				for (Song s : PlayHistory.get().recent()) {
					if (!(s.title + ' ' + s.artist).toLowerCase(Locale.ROOT).contains(q)) continue;
					l.add(song(RECENT, s, str(R.string.recently_played), false));
					if (++n >= 5) break;
				}
				if (!RadioPlayer.isAvailable() || !NetworkState.isOnline()) {
					result.sendResult(l);
					return;
				}
				App.get().getExecutor().submitTask(() -> YoutubeSearch.search(query, 15)).main().onCompletion((videos, ex) -> {
					if (videos != null) {
						List<Song> f = new ArrayList<>();
						for (Video vd : videos) f.add(Song.of(vd, 0));
						for (Song s : f) found.put(s.id, s);
						l.addAll(songs(SEARCH, f, str(R.string.youtube), false));
					}
					DiagnosticLog.log(LogCat.HOST, "media screen search", "found=" + l.size(), "failed=" + (ex != null));
					result.sendResult(l);
				});
			});
		});
	}

	// ---- Bits ----

	private static <T> List<T> first(List<T> l, int n) {
		return (l.size() > n) ? new ArrayList<>(l.subList(0, n)) : l;
	}

	private Context ctx() {
		return lib.getContext();
	}

	@NonNull
	private String str(@StringRes int id) {
		return ctx().getString(id);
	}
}
