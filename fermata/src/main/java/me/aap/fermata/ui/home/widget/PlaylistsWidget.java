package me.aap.fermata.ui.home.widget;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import me.aap.fermata.R;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.lib.MediaLib.Playlist;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.home.HomeHost;
import me.aap.fermata.ui.home.HomeOption;
import me.aap.fermata.ui.home.HomePins;
import me.aap.fermata.ui.home.HomePlay;
import me.aap.fermata.ui.home.HomeWidgetType;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.utils.app.App;
import me.aap.utils.async.FutureSupplier;

/**
 * The first playlists with their sizes; a tap opens one, its button plays it. A playlist holding the song that plays is
 * filled with the accent. Right after the app starts the playlist of the song last played is already open, with that song marked.
 */
final class PlaylistsWidget extends LibraryWidget {
	/**
	 * Kept for the life of the app, by the widget's id: Home makes a card again now and then (its layout read
	 * again), and a new card used to forget the playlist that was open in it and show all of them, with no back
	 * chip. Which playlist is open in each card, and the cards that already opened the last played song's
	 * playlist by themselves (backing out of it sticks).
	 */
	private static final java.util.Map<String, String> OPEN = new java.util.HashMap<>();
	private static final Set<String> OPENED_LAST = new HashSet<>();

	PlaylistsWidget(HomeHost host, HomeWidgetType type) {
		super(host, type);
	}

	@Override
	protected boolean supportsQueueOnPlay() {
		return true;
	}

	@Override
	protected boolean supportsFullWidth() {
		return true;
	}

	@Override
	protected boolean supportsMenu() {
		return true;
	}

	/**
	 * A drag handle and a remove button for the songs of an opened playlist, both off unless switched on. The playlists
	 * themselves are not changed from the card.
	 */
	@Override
	protected boolean supportsReorder() {
		return true;
	}

	@Override
	protected boolean handleByDefault() {
		return false;
	}

	@Override
	protected boolean supportsRemove() {
		return true;
	}

	@Override
	protected boolean removeByDefault() {
		return false;
	}

	@Override
	protected boolean rowsEditable() {
		return isDrilled();
	}

	/** The playlist whose songs are open in the card, and for each row of them its place in that playlist. */
	@Nullable
	private Playlist openPlaylist;
	private final List<Integer> songIndex = new ArrayList<>();

	@Override
	protected void onRemoved(int position, Row row) {
		if ((openPlaylist != null) && (row.art() instanceof PlayableItem p)) {
			openPlaylist.removeItems(Collections.singletonList(p));
		}
	}

	@Override
	protected void onReordered(int from, int to) {
		if ((openPlaylist == null) || (from >= songIndex.size()) || (to >= songIndex.size())) return;
		openPlaylist.moveItem(songIndex.get(from), songIndex.get(to));
	}

	@Override
	protected List<HomeOption> moreOptions() {
		List<HomeOption> l = new ArrayList<>();
		l.add(HomeOption.sw("openlast", ctx.getString(R.string.home_opt_open_playlist), true));
		return l;
	}

	@Override
	protected boolean supportsPins() {
		return true;
	}

	@Override
	protected boolean isPinnedRow(Row r) {
		return (r.art() instanceof Playlist pl) && HomePins.isPinned(act().getPrefs(), pl.getId());
	}

	@Override
	protected int tabId() {
		return R.id.playlists_fragment;
	}

	@Override
	protected boolean watchesPlaying() {
		return true;
	}

	@Override
	protected int emptyRes() {
		return R.string.home_playlists_empty;
	}

	@Override
	protected boolean marksPlayingOnTop() {
		return true;
	}

	/** Ids of the playlists that hold the playing song, as last worked out (the rows are drawn from this at once). */
	private Set<String> holding = new HashSet<>();
	/** What {@link #holding} was worked out for: the playing song(s) and the library's change count. */
	private String holdingKey = "";
	private boolean scanning;

	@Override
	protected void prepare(MainActivityDelegate a) {
		read(a);
	}

	/** The playlists, off the main thread: each one's name waits for its own file to be read. */
	private static FutureSupplier<List<Playlist>> read(MainActivityDelegate a) {
		me.aap.fermata.media.lib.MediaLib.Playlists library = a.getLib().getPlaylists();
		return App.get().execute(() -> {
			FutureSupplier<List<Playlist>> f = library.getChildren();
			List<Playlist> made = f.peek();
			if (made != null) for (Playlist pl : made) pl.getName();
			return f;
		}).then(f -> f);
	}

	@Override
	protected void fetch(MainActivityDelegate a, FetchDone done) {
		read(a).main().onCompletion((all, err) -> {
			List<Playlist> lists = (all == null) ? null : pinnedFirst(a, all);
			if (lists == null) {
				DiagnosticLog.w(LogCat.HOME, "playlists not read", err);
				focusRow = -1;
				done.done(new ArrayList<>(), 0);
				return;
			}
			// The rows are made and shown at once, with the playlists known to hold the playing song filled; looking through
			// the playlists for it (there can be hundreds) goes on behind, and redraws when it finds
			// something different. Waiting for it first left the card empty for as long.
			List<Row> rows = new ArrayList<>();
			int n = Math.min(lists.size(), 100);
			int first = -1;
			for (int i = 0; i < n; i++) {
				Playlist pl = lists.get(i);
				boolean now = holding.contains(pl.getId());
				if (now && (first < 0)) first = i;
				rows.add(new Row(pl.getName(), null, pl, () -> open(pl),
						() -> {
							HomePlay.list(a, pl);
							queueOnPlay();
						}, set -> pl.countItems().main().onSuccess(c -> {
					if (c != null) set.accept(ctx.getString(R.string.home_tracks, c));
				}), now));
			}
			focusRow = first;
			done.done(rows, lists.size());
			if (!reopen(lists)) openLast(lists, first);
			scanHolders(a, lists);
		});
	}

	/** The pinned playlists first (the newest pin on top), the rest in the library's order. */
	private static List<Playlist> pinnedFirst(MainActivityDelegate a, List<Playlist> all) {
		List<String> pins = HomePins.ids(a.getPrefs());
		if (pins.isEmpty()) return all;
		List<Playlist> out = new ArrayList<>(all.size());
		for (String id : pins) {
			for (Playlist pl : all) {
				if (id.equals(pl.getId())) {
					out.add(pl);
					break;
				}
			}
		}
		for (Playlist pl : all) {
			if (!pins.contains(pl.getId())) out.add(pl);
		}
		return out;
	}

	/** Right after the app starts the playlist of the last played song is opened, once per widget. */
	private void openLast(List<Playlist> lists, int first) {
		String key = getItem().id;
		if (OPENED_LAST.contains(key) || (first < 0) || !optBool("openlast", true) || isCompact()) return;
		OPENED_LAST.add(key);
		open(lists.get(first));
	}

	/** Opens a playlist in the card, remembered for a card made again (see {@link #OPEN}). */
	private void open(Playlist pl) {
		OPEN.put(getItem().id, pl.getId());
		openPlaylist = pl;
		drill(pl.getName(), (a2, d2) -> songs(pl, a2, d2));
	}

	/** The card was made again with a playlist open in it before: that playlist again. */
	private boolean reopen(List<Playlist> lists) {
		if (isDrilled()) return false;
		String id = OPEN.get(getItem().id);
		if (id == null) return false;
		for (Playlist pl : lists) {
			if (id.equals(pl.getId())) {
				open(pl);
				return true;
			}
		}
		// Deleted meanwhile.
		OPEN.remove(getItem().id);
		return false;
	}

	@Override
	protected void onBackOut() {
		OPEN.remove(getItem().id);
		// Gone back from: the playlist of the playing song does not open by itself after that.
		OPENED_LAST.add(getItem().id);
		openPlaylist = null;
		songIndex.clear();
	}

	/** Looks through the playlists, on a worker, for those holding the playing song, unless that is known already. */
	private void scanHolders(MainActivityDelegate a, List<Playlist> lists) {
		Set<String> ids = playingIds(a);
		List<String> sorted = new ArrayList<>(ids);
		java.util.Collections.sort(sorted);
		String key = sorted + "|" + me.aap.fermata.media.lib.ItemContainer.changeCount();
		if (scanning || key.equals(holdingKey)) return;
		if (ids.isEmpty()) {
			holdingKey = key;
			if (!holding.isEmpty()) {
				holding = new HashSet<>();
				refresh(true);
			}
			return;
		}
		scanning = true;
		// By the stored ids: making the songs of every playlist only to look for one kept the main thread busy for seconds.
		App.get().execute(() -> {
			Set<String> found = new HashSet<>();
			for (int i = 0, n = Math.min(lists.size(), 100); i < n; i++) {
				if (lists.get(i).containsAny(ids)) found.add(lists.get(i).getId());
			}
			return found;
		}).main().onCompletion((found, err) -> {
			scanning = false;
			// The card went off screen: nothing is concluded, the next read looks again.
			if ((found == null) || !isActive()) return;
			holdingKey = key;
			if (!found.equals(holding)) {
				holding = found;
				refresh(true);
			}
		});
	}

	/** The songs of an opened playlist: a tap plays one right here. */
	private void songs(Playlist pl, MainActivityDelegate a, FetchDone done) {
		pl.getUnsortedChildren().main().onCompletion((items, err) -> {
			List<Row> rows = new ArrayList<>();
			if (items == null) {
				DiagnosticLog.w(LogCat.HOME, "playlist not read", "id=" + pl.getId(), err);
				done.done(rows, 0);
				return;
			}
			int n = Math.min(items.size(), 300);
			Set<String> playing = playingIds(a);
			int at = -1;
			songIndex.clear();
			for (int i = 0; i < n; i++) {
				if (!(items.get(i) instanceof PlayableItem p)) continue;
				Runnable play = () -> {
					HomePlay.tapped(a, p);
					queueOnPlay();
				};
				boolean now = (at < 0) && playing.contains(p.getOrigId());
				if (now) at = rows.size();
				// A tap on the row plays it already: no play button inside an opened playlist (the list's own rows keep theirs).
				rows.add(songRow(p, play, null, now));
				songIndex.add(i);
			}
			focusRow = at;
			done.done(rows, items.size());
		});
	}
}
