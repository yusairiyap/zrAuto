package me.aap.fermata.ui.home.widget;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import me.aap.fermata.R;
import me.aap.fermata.action.Action;
import me.aap.fermata.discover.DiscoverPrefs;
import me.aap.fermata.discover.Mood;
import me.aap.fermata.discover.RadioPlayer;
import me.aap.fermata.discover.Song;
import me.aap.fermata.ui.home.HomeHost;
import me.aap.fermata.ui.home.HomeOption;
import me.aap.fermata.ui.home.HomeWidgetType;
import me.aap.fermata.ui.view.TopToast;

/** Radio: from the song that plays, the stations started before, and moods. */
final class RadioWidget extends SongsWidget {
	/** The id of the station that plays, which is lit. */
	private String station;

	RadioWidget(HomeHost host, HomeWidgetType type) {
		super(host, type);
	}

	@Override
	protected List<HomeOption> getOptions() {
		List<HomeOption> l = new ArrayList<>();
		l.add(HomeOption.sw("now", ctx.getString(R.string.radio_from_playing), true));
		l.add(HomeOption.sw("recent", ctx.getString(R.string.radio_recent), true));
		l.add(HomeOption.shared(ctx.getString(R.string.radio_keep), () -> DiscoverPrefs.is(DiscoverPrefs.KEEP_STATIONS),
				on -> DiscoverPrefs.store().applyBooleanPref(DiscoverPrefs.KEEP_STATIONS, on)));
		l.add(HomeOption.sw("moods", ctx.getString(R.string.radio_moods), true));
		l.add(HomeOption.sw("genres", ctx.getString(R.string.radio_genres), true));
		l.addAll(super.getOptions());
		l.add(HomeOption.button(ctx.getString(R.string.home_opt_more_settings), () -> open(R.id.discover_fragment)));
		return l;
	}

	@Override
	protected List<Tile> tiles() {
		Song on = RadioPlayer.get().getPlaying(act().getMediaSessionCallback());
		station = (on == null) ? null : on.id;
		List<Song> kept = optBool("recent", true) ? RadioPlayer.get().list() : List.of();
		List<Tile> l = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		if (optBool("now", true)) {
			// While a station plays it is the lit one, and each of its songs is not one more to start.
			Song s = (on != null) ? on : Song.of(Action.getFavoritableItem(act()));
			boolean there = (on != null) && ((RadioPlayer.moodOf(on) != null) || kept.stream().anyMatch(k -> k.id.equals(on.id)));
			if (!there && (s != null) && (s.videoId() != null)) {
				seen.add(s.id);
				l.add(new Tile("now " + s.id, ctx.getString(R.string.radio_now), s.shownTitle(), s, true, null, -1, () -> startRadio(s), null));
			}
		}
		for (Song s : kept) {
			if ((RadioPlayer.moodOf(s) != null) || !seen.add(s.id)) continue;
			l.add(new Tile(s.id, s.shownTitle(), s.shownArtist(), s, true, null, -1, () -> startRadio(s), () -> showMenu(s)));
		}
		boolean genres = optBool("genres", true);
		// The genres the user plays most come before the moods, the others after them.
		List<Mood> known = genres ? RadioPlayer.get().genres(true) : List.of();
		if (known.size() > 4) known = known.subList(0, 4);
		for (Mood m : known) l.add(mood(m));
		if (optBool("moods", true)) for (Mood m : Mood.shown(false)) l.add(mood(m));
		if (genres) for (Mood m : RadioPlayer.get().genres(false)) if (!known.contains(m)) l.add(mood(m));
		return l;
	}

	private Tile mood(Mood m) {
		Song s = RadioPlayer.stationOf(m);
		// The key says which pictures are on it: with others it is drawn again.
		return new Tile(s.id + RadioPlayer.get().artOf(m), ctx.getString(m.title), null, s, true, null, -1, () -> startRadio(s), () -> showMenu(m));
	}

	@Override
	protected int stateOf(Tile t) {
		return t.song().id.equals(RadioPlayer.get().getLoading()) ? TileGlow.LOADING : t.song().id.equals(station) ? TileGlow.ON : TileGlow.OFF;
	}

	/** A mood or genre: hidden from here, or all of them looked through. */
	private void showMenu(Mood m) {
		Song s = RadioPlayer.stationOf(m);
		String name = ctx.getString(m.title);
		act().getContextMenu().show(b -> {
			b.setTitle(name);
			b.addItem(R.id.radio_start, R.drawable.radio, R.string.radio_start).setHandler(i -> {
				startRadio(s);
				return true;
			});
			b.addItem(R.id.radio_hide, R.drawable.set_visibility_off, ctx.getString(R.string.radio_hide, name)).setHandler(i -> {
				m.setShown(false);
				TopToast.show(m.icon, R.string.radio_hidden, name);
				return true;
			});
			b.addItem(R.id.radio_manage, R.drawable.set_tune, R.string.radio_manage).setHandler(i -> {
				open(R.id.discover_fragment);
				return true;
			});
		});
	}

	private void showMenu(Song s) {
		act().getContextMenu().show(b -> {
			b.setTitle(RadioPlayer.nameOf(ctx, s));
			b.addItem(R.id.radio_start, R.drawable.radio, R.string.radio_start).setHandler(i -> {
				startRadio(s);
				return true;
			});
			b.addItem(R.id.radio_forget, R.drawable.home_row_remove, R.string.radio_forget).setHandler(i -> {
				RadioPlayer.get().forget(s.id);
				return true;
			});
		});
	}

	@Override
	protected CharSequence emptyText() {
		return ctx.getString(R.string.radio_nothing_playing);
	}

	@Override
	protected void freshen() {
		if (optBool("moods", true) || optBool("genres", true)) RadioPlayer.get().loadArt(act().getLib());
	}

	@Override
	protected void listen(Runnable r, boolean on) {
		if (on) RadioPlayer.get().addListener(r);
		else RadioPlayer.get().removeListener(r);
	}
}
